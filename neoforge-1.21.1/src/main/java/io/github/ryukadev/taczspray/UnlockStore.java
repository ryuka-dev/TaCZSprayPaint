package io.github.ryukadev.taczspray;

import com.mojang.authlib.GameProfile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * The one owner of the players' unlock records, on the server thread. A record is read when first asked for, and
 * written when Minecraft writes that player's own file ({@code SaveToFile}, only after that write succeeded), so a
 * crash rolls a record back together with the inventory. A change made while the player is offline (a deposit, an
 * admin's command) is written when the world saves. Files: {@link RecordFiles}, in {@code <world>/taczspray/players/}.
 *
 * <p>The two files are not written in one step, and a crash can fall between them (a single-player host's inventory is
 * kept in level.dat, written after everything else), so they are matched by a stamp: a change made while the player
 * is on raises the stamp the record's next write gets, and puts it in the player's own data, saved with their
 * inventory. When a record is first read, a record whose stamp is not the one the player's own data has is replaced by
 * the version that has it (the one before, or a save cut short), when there is one: before anything changes it, so a
 * change made while the player is away (a deposit) goes onto that version. The player's own data is the loaded player
 * when they are on, else what Minecraft will load when they join (a single-player host's from level.dat, anyone else's
 * from their file); when it cannot be read, the stamps are matched as they join. A raised stamp is above every stamp the
 * player's files have had, so after a version was taken back no later stamp matches the version given up.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class UnlockStore {
    /** Where the stamp is kept in the player's own data. */
    static final String STAMP = TaczSpray.MOD_ID + ":stamp";
    /** Where NeoForge saves an entity's persistent data in its tag (Entity.saveWithoutId). */
    private static final String PERSISTENT = "NeoForgeData";
    /** The files PlayerDataStorage.load reads a player from, in order. */
    private static final List<String> PLAYER_FILES = List.of(".dat", ".dat_old");

    private static final class Slot {
        UnlockRecord record;
        final boolean writable;
        boolean dirty;
        /** The stamp of the file as read or last written. */
        long written;
        /** The stamp the next write gives: above {@code written} once the player changed it while on. */
        long next;
        /** The highest stamp any of the player's files has had (a raised stamp goes above it). */
        long ceiling;
        /** The stamp of the player's own data the versions were matched against when first read; null when not known. */
        @Nullable
        Long checked;
        /**
         * Read-only until the player joins: their own data is there but could not be read, so a change now might go
         * onto a version that is given up when they join.
         */
        boolean untilJoin;
        /** A version taken back that is not yet written over the one given up: written first, with its stamp. */
        @Nullable
        UnlockRecord restore;
        long restoreStamp;
        /** A change of this record is running (a change made from inside it would be lost when it returns). */
        boolean changing;

        Slot(RecordFiles.Read read) {
            this(read, read.writable());
        }

        Slot(RecordFiles.Read read, boolean writable) {
            this.record = read.record();
            this.writable = writable;
            this.written = read.stamp();
            this.next = read.stamp();
            this.ceiling = read.ceiling();
        }
    }

    private static MinecraftServer server;
    private static RecordFiles files;
    private static final Map<UUID, Slot> SLOTS = new HashMap<>();
    /** Told the player whose record changed (after the change). Server thread only. */
    private static final List<java.util.function.Consumer<UUID>> LISTENERS = new java.util.ArrayList<>();
    private static NameIndex names = new NameIndex();
    private static Map<String, Long> sources = new java.util.LinkedHashMap<>();
    private static boolean sourcesDirty;
    private static Path sourcesFile;
    /** The name a player had before the one they joined with now, until {@link #previousName} is asked. */
    private static final Map<UUID, String> PREVIOUS = new HashMap<>();
    private static boolean namesDirty;
    private static Path namesFile;
    /** What each player's own file had, as read this run while they were not on (read once); cleared as they join. */
    private static final Map<UUID, Saved> SAVED = new HashMap<>();
    /** Players whose record was found not to go with their own data this run (told once). */
    private static final java.util.Set<UUID> TOLD = new java.util.HashSet<>();

    /** A stamp read from a player's own data (null: no data), or that data is there but could not be read. */
    private record Saved(@Nullable Long stamp, boolean unreadable) {
        static final Saved NONE = new Saved(null, false);
    }

    private UnlockStore() {
    }

    /** {@code listener} is told the player each time a record changes; for the whole game (register once). */
    public static void listen(java.util.function.Consumer<UUID> listener) {
        LISTENERS.add(listener);
    }

    /** The player's record (read now if it was not yet); an empty one when no world is running. */
    public static UnlockRecord get(UUID player) {
        Slot slot = slot(player);
        return slot == null ? UnlockRecord.empty(player) : slot.record;
    }

    /**
     * Changes the player's record: {@code change} gets the record as it is and gives the new one (or throws, and
     * nothing changes). Empty when it cannot be changed: no world running, or the record is read-only this run.
     */
    public static Optional<UnlockRecord> change(UUID player, UnaryOperator<UnlockRecord> change) {
        Slot slot = slot(player);
        if (slot == null || !slot.writable) {
            return Optional.empty();
        }
        if (slot.changing) {
            throw new IllegalStateException(player + "'s unlock record is being changed already");
        }
        UnlockRecord next;
        slot.changing = true;
        try {
            next = change.apply(slot.record);
        } finally {
            slot.changing = false;
        }
        if (!next.player().equals(player)) {
            throw new IllegalArgumentException("a change gave " + next.player() + "'s record for " + player);
        }
        if (!next.equals(slot.record)) {
            slot.record = next;
            slot.dirty = true;
            ServerPlayer on = server.getPlayerList().getPlayer(player);
            if (on != null) {
                if (slot.next == slot.written) {
                    slot.next = Math.max(slot.written, slot.ceiling) + 1;
                }
                on.getPersistentData().putLong(STAMP, slot.next);
            }
            // only once the change is whole, stamp and all: a listener that throws cannot leave it half done
            for (java.util.function.Consumer<UUID> l : LISTENERS) {
                try {
                    l.accept(player);
                } catch (RuntimeException e) {
                    TaczSpray.LOG.error("A listener to {}'s unlock record threw", player, e);
                }
            }
        }
        return Optional.of(next);
    }

    private static Slot slot(UUID player) {
        if (files == null) {
            return null;
        }
        if (!server.isSameThread()) {
            throw new IllegalStateException("unlock records are the server thread's");
        }
        return SLOTS.computeIfAbsent(player, UnlockStore::open);
    }

    /** Reads the player's record and takes the version that goes with their own data, when that is known now. */
    private static Slot open(UUID player) {
        RecordFiles.Read read = files.read(player);
        Slot slot = new Slot(read);
        if (!slot.writable) {
            return slot;
        }
        Saved saved = savedStamp(player);
        if (saved.unreadable()) {
            Slot held = new Slot(read, false);
            held.untilJoin = true;
            return held;
        }
        if (saved.stamp() == null) {
            return slot;
        }
        long theirs = saved.stamp();
        slot.checked = theirs;
        if (slot.next == theirs) {
            return slot;
        }
        Optional<RecordFiles.Read> match = files.withStamp(player, theirs);
        if (match.isPresent()) {
            TaczSpray.LOG.warn("{}'s unlock record was saved further than their own data (stamp {}, theirs {}): took the "
                    + "version that goes with it, from {}", player, slot.next, theirs, match.get().from());
            return restored(slot, match.get(), theirs);
        }
        if (TOLD.add(player)) {
            TaczSpray.LOG.error("{}'s unlock record (stamp {}) does not go with their own data (stamp {}) and no version of "
                    + "it does: keeping the record as it is", player, slot.next, theirs);
            DrawLog.mismatch(player);
        }
        ServerPlayer on = server.getPlayerList().getPlayer(player);
        if (on != null) {
            on.getPersistentData().putLong(STAMP, slot.next);
        }
        return slot;
    }

    /**
     * The version {@code match} taken back in place of {@code from}, and written now with its stamp: the version given
     * up becomes the one before, and the write of a stamp raised later cannot push the version taken back out of the
     * files (a crash then would find nothing that goes with the player's data). If it cannot be written now, it is
     * written first at the next write.
     */
    private static Slot restored(Slot from, RecordFiles.Read match, long theirs) {
        Slot again = new Slot(match);
        again.checked = theirs;
        again.ceiling = Math.max(again.ceiling, from.ceiling);
        again.dirty = true;
        again.restore = match.record();
        again.restoreStamp = match.stamp();
        write(again);
        return again;
    }

    /** The stamp in the player's own data, as it is loaded or will be. */
    private static Saved savedStamp(UUID player) {
        ServerPlayer on = server.getPlayerList().getPlayer(player);
        if (on != null) {
            return new Saved(on.getPersistentData().getLong(STAMP), false);
        }
        CompoundTag host = hostData(player);
        if (host != null) {
            return new Saved(host.getCompound(PERSISTENT).getLong(STAMP), false);
        }
        return SAVED.computeIfAbsent(player, UnlockStore::readSaved);
    }

    /**
     * A single-player host's data as Minecraft loads it when they join (PlayerList.load): the copy kept as they were
     * last saved this run (what the next level.dat gets), else level.dat's as the world was opened. Null for anyone
     * else, or a host without it (their file is read, as Minecraft does).
     */
    @Nullable
    private static CompoundTag hostData(UUID player) {
        if (!isHost(player)) {
            return null;
        }
        CompoundTag kept = server.getPlayerList().getSingleplayerData();
        return kept != null ? kept : server.getWorldData().getLoadedPlayerTag();
    }

    /** The stamp in the player's file as PlayerDataStorage.load reads it. */
    private static Saved readSaved(UUID player) {
        Path dir = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        boolean unreadable = false;
        for (String suffix : PLAYER_FILES) {
            Path file = dir.resolve(player + suffix);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            try {
                return new Saved(readPlayerFile(file).getCompound(PERSISTENT).getLong(STAMP), false);
            } catch (IOException | RuntimeException e) {
                TaczSpray.LOG.warn("Could not read {} to match {}'s unlock record with it: {}", file, player,
                        e.toString());
                unreadable = true;
            }
        }
        if (unreadable) {
            TaczSpray.LOG.warn("{}'s unlock record cannot be changed until they join", player);
            return new Saved(null, true);
        }
        return Saved.NONE;
    }

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        server = event.getServer();
        files = new RecordFiles(server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("players")
                .normalize(), TaczSpray.LOG::error);
        SLOTS.clear();
        SAVED.clear();
        TOLD.clear();
        namesFile = server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("players")
                .resolve("names.tsv").normalize();
        names = new NameIndex();
        namesDirty = false;
        sourcesFile = namesFile.getParent().getParent().resolve("deposits.tsv");
        sources = new java.util.LinkedHashMap<>();
        sourcesDirty = false;
        if (Files.isRegularFile(sourcesFile)) {
            try {
                sources = new java.util.LinkedHashMap<>(Deposits.parseKnown(Files.readString(sourcesFile,
                        StandardCharsets.UTF_8)));
            } catch (IOException | RuntimeException e) {
                TaczSpray.LOG.error("Could not read {}: {}", sourcesFile, e.toString());
                setAside(sourcesFile);
            }
        }
        if (Files.isRegularFile(namesFile)) {
            try {
                names = NameIndex.parse(Files.readString(namesFile, StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                TaczSpray.LOG.error("Could not read {} (players who are not on are found by name again as they "
                        + "join): {}", namesFile, e.toString());
                setAside(namesFile);
            }
        }
    }

    /** Whether this world has a record of the player (read already, or in a file). */
    public static boolean exists(UUID player) {
        if (files == null) {
            return false;
        }
        Slot slot = SLOTS.get(player);
        return slot != null || Files.exists(files.file(player));
    }

    /** The player's record when it can be changed now; empty when not (no world, or read-only this run). */
    public static Optional<UnlockRecord> editable(UUID player) {
        Slot slot = slot(player);
        return slot != null && slot.writable ? Optional.of(slot.record) : Optional.empty();
    }

    /**
     * This world's deposit sources and the last batch given from each (kept in {@code deposits.tsv}, only to tell a
     * counter that went missing from one never there). Changed by {@link Deposits#apply}; call
     * {@link #depositSourcesChanged} after.
     */
    public static Map<String, Long> depositSources() {
        return sources;
    }

    /**
     * Marks the sources for the next save. Not written now: they must roll back with the scoreboard, so that a world
     * restored after a crash has its counters and this file agree (the players written since find the batch seen).
     */
    public static void depositSourcesChanged() {
        sourcesDirty = true;
    }

    /**
     * Writes a player's record now, not at the next save: for a player who is not on, whose record has no file of
     * theirs to be saved with (a deposit, which also changes the scoreboard, saved before them).
     */
    public static void writeNow(UUID player) {
        Slot slot = files == null ? null : SLOTS.get(player);
        if (slot != null) {
            write(slot);
        }
    }

    /** The name the player had before this join, once (null when the same or not known). */
    @Nullable
    public static String previousName(UUID player) {
        return PREVIOUS.remove(player);
    }

    /** The names this world's players had when they last joined (for finding a player who is not on). */
    public static NameIndex names() {
        return names;
    }

    /**
     * The player's file is read: when the record's stamp is not the one it has, take the version of the record that
     * has it (a crash fell between the two saves).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (files == null || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        SAVED.remove(player.getUUID());
        TOLD.remove(player.getUUID());
        Slot slot = slot(player.getUUID());
        if (slot == null) {
            return;
        }
        if (slot.untilJoin) {
            // read again, against the player now loaded
            SLOTS.remove(player.getUUID());
            slot = slot(player.getUUID());
        }
        long theirs = player.getPersistentData().getLong(STAMP);
        if (slot.writable && slot.next != theirs) {
            if (slot.checked != null && slot.checked == theirs) {
                // matched against this stamp when first read, and no version had it (logged then)
                player.getPersistentData().putLong(STAMP, slot.next);
            } else {
                matchStamp(player, slot);
            }
        }
        if (WorldMode.current() != Mode.UNLOCK) {
            // a spray-mode world keeps no record of who played (only one from unlock mode is marked as seen)
            hint(player, SLOTS.get(player.getUUID()), Mode.SPRAY, "");
            return;
        }
        // only now: a change made before the stamps were matched would raise the stamp first
        String name = player.getGameProfile().getName();
        NameIndex.Entry had = names.get(player.getUUID());
        if (had != null && !had.name().equals(name)) {
            PREVIOUS.put(player.getUUID(), had.name());
        }
        names.put(player.getUUID(), name, System.currentTimeMillis());
        namesDirty = true;
        if (!UnlockRecord.cleanName(name).equals(get(player.getUUID()).name())) {
            change(player.getUUID(), r -> r.withName(name));
        }
        hint(player, SLOTS.get(player.getUUID()), Mode.UNLOCK,
                JoinHints.fingerprint(FinishTables.unlock(), FinishTables.pools()));
    }

    /**
     * Tells a player joining where finishes are set, the first time, or what changed since they last played (the mode,
     * the prices), and keeps what they saw. Not when the record is read-only this run: it could not keep that they were
     * told, and they would be told each time.
     */
    private static void hint(ServerPlayer player, @Nullable Slot slot, Mode mode, String prices) {
        if (slot == null || !slot.writable) {
            return;
        }
        JoinHints.Hint[] hint = {JoinHints.Hint.NONE};
        change(player.getUUID(), r -> {
            JoinHints.Result result = JoinHints.on(r, mode, prices);
            hint[0] = result.hint();
            return result.record();
        });
        if (hint[0] != JoinHints.Hint.NONE) {
            player.sendSystemMessage(hint[0] == JoinHints.Hint.FIRST
                    ? Component.translatable(hint[0].key(), Component.keybind(JoinHints.FINISHES_KEY))
                    : Component.translatable(hint[0].key()));
        }
    }

    private static void matchStamp(ServerPlayer player, Slot slot) {
        long theirs = player.getPersistentData().getLong(STAMP);
        UUID id = player.getUUID();
        Optional<RecordFiles.Read> match = files.withStamp(id, theirs);
        if (match.isPresent()) {
            TaczSpray.LOG.warn("{}'s unlock record was saved further than their inventory (stamp {}, theirs {}): took "
                    + "the version that goes with it, from {}{}", id, slot.next, theirs, match.get().from(),
                    slot.dirty ? "; changes made while they were away are dropped with it" : "");
            SLOTS.put(id, restored(slot, match.get(), theirs));
        } else {
            TaczSpray.LOG.error("{}'s unlock record (stamp {}) does not go with their inventory (stamp {}) and no "
                    + "version of it does: keeping the record as it is", id, slot.next, theirs);
            DrawLog.mismatch(id);
            player.getPersistentData().putLong(STAMP, slot.next);
        }
    }

    /** Respawning makes a new player object: the stamp goes with them. */
    @SubscribeEvent
    public static void cloned(PlayerEvent.Clone event) {
        if (event.getOriginal().getPersistentData().contains(STAMP)) {
            event.getEntity().getPersistentData().putLong(STAMP, event.getOriginal().getPersistentData().getLong(STAMP));
        }
    }

    /**
     * Minecraft wrote this player's file: write their record with it. A single-player host's inventory is kept in
     * level.dat, which only a full save (an autosave, pausing, the server stopping) writes after the players; a save of
     * the players alone (/reload, a mod or a backup tool calling it) would write the host's record ahead of it, twice
     * with two stamps, and a crash then finds no version that goes with level.dat. So the host's record is written only
     * in a full save, or as the host leaves (the server stops after them, writing level.dat); else it waits for the
     * next full save.
     */
    @SubscribeEvent
    public static void playerSaved(PlayerEvent.SaveToFile event) {
        UUID id = UUID.fromString(event.getPlayerUUID());
        Slot slot = files == null ? null : SLOTS.get(id);
        if (slot == null) {
            return;
        }
        if (isHost(id) && !server.isCurrentlySaving()
                && !(event.getEntity() instanceof ServerPlayer p && p.hasDisconnected())) {
            return;
        }
        write(slot);
    }

    private static boolean isHost(UUID player) {
        GameProfile host = server.getSingleplayerProfile();
        return !server.isDedicatedServer() && host != null && player.equals(host.getId());
    }

    /** The world saved: write the records of players who are not on (those online were written with their files). */
    @SubscribeEvent
    public static void worldSaved(LevelEvent.Save event) {
        if (files == null || !(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        writeNames();
        writeSources();
        for (Iterator<Map.Entry<UUID, Slot>> it = SLOTS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Slot> e = it.next();
            if (server.getPlayerList().getPlayer(e.getKey()) == null) {
                write(e.getValue());
                if (!e.getValue().dirty) {
                    it.remove();
                }
            }
        }
    }

    /** A file that could not be read is kept, beside it, rather than written over with what this run knows. */
    private static void setAside(Path file) {
        Path aside = file.resolveSibling(file.getFileName() + ".unreadable-" + System.currentTimeMillis());
        try {
            Files.move(file, aside);
            TaczSpray.LOG.error("Kept it as {}", aside);
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not keep it aside either: {}", e.toString());
        }
    }

    private static void writeNames() {
        if (!namesDirty || namesFile == null) {
            return;
        }
        try {
            Files.createDirectories(namesFile.getParent());
            Path temp = namesFile.resolveSibling("names.tsv.tmp");
            Files.writeString(temp, names.format(), StandardCharsets.UTF_8);
            Files.move(temp, namesFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            namesDirty = false;
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not write {} (tried again at the next save): {}", namesFile, e.toString());
        }
    }

    private static void writeSources() {
        if (!sourcesDirty || sourcesFile == null) {
            return;
        }
        try {
            Files.createDirectories(sourcesFile.getParent());
            Path temp = sourcesFile.resolveSibling("deposits.tsv.tmp");
            Files.writeString(temp, Deposits.formatKnown(sources), StandardCharsets.UTF_8);
            Files.move(temp, sourcesFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            sourcesDirty = false;
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not write {} (tried again at the next save): {}", sourcesFile, e.toString());
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        for (Map.Entry<UUID, Slot> e : SLOTS.entrySet()) {
            if (e.getValue().dirty) {
                TaczSpray.LOG.error("{}'s unlock record changed after the world last saved; that change is lost",
                        e.getKey());
                DrawLog.dropped(e.getKey());
            }
        }
        SLOTS.clear();
        SAVED.clear();
        TOLD.clear();
        names = new NameIndex();
        PREVIOUS.clear();
        namesFile = null;
        sources = new java.util.LinkedHashMap<>();
        sourcesFile = null;
        files = null;
        server = null;
    }

    private static CompoundTag readPlayerFile(Path file) throws IOException {
        return NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
    }

    private static void write(Slot slot) {
        if (!slot.dirty || !slot.writable) {
            return;
        }
        try {
            if (slot.restore != null && !(slot.restoreStamp == slot.next && slot.restore.equals(slot.record))) {
                files.write(slot.restore, slot.restoreStamp);
            }
            slot.restore = null;
            files.write(slot.record, slot.next);
            slot.written = slot.next;
            slot.ceiling = Math.max(slot.ceiling, slot.next);
            slot.dirty = false;
            DrawLog.recordWritten(slot.record.player());
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not write {}'s unlock record (tried again at the next save): {}",
                    slot.record.player(), e.toString());
        }
    }
}
