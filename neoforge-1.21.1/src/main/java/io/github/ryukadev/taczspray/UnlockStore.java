package io.github.ryukadev.taczspray;

import com.mojang.authlib.GameProfile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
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
import java.util.OptionalLong;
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
        /** A change of this record is running (a change made from inside it would be lost when it returns). */
        boolean changing;

        Slot(RecordFiles.Read read) {
            this.record = read.record();
            this.writable = read.writable();
            this.written = read.stamp();
            this.next = read.stamp();
            this.ceiling = read.ceiling();
        }
    }

    private static MinecraftServer server;
    private static RecordFiles files;
    private static final Map<UUID, Slot> SLOTS = new HashMap<>();
    private static NameIndex names = new NameIndex();
    private static Map<String, Long> sources = new java.util.LinkedHashMap<>();
    private static boolean sourcesDirty;
    private static Path sourcesFile;
    /** The name a player had before the one they joined with now, until {@link #previousName} is asked. */
    private static final Map<UUID, String> PREVIOUS = new HashMap<>();
    private static boolean namesDirty;
    private static Path namesFile;

    private UnlockStore() {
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
        Slot slot = new Slot(files.read(player));
        if (!slot.writable) {
            return slot;
        }
        OptionalLong saved = savedStamp(player);
        if (saved.isEmpty()) {
            return slot;
        }
        long theirs = saved.getAsLong();
        slot.checked = theirs;
        if (slot.next == theirs) {
            return slot;
        }
        Optional<RecordFiles.Read> match = files.withStamp(player, theirs);
        ServerPlayer on = server.getPlayerList().getPlayer(player);
        if (match.isPresent()) {
            TaczSpray.LOG.warn("{}'s unlock record was saved further than their own data (stamp {}, theirs {}): took the "
                    + "version that goes with it, from {}", player, slot.next, theirs, match.get().from());
            Slot again = new Slot(match.get());
            again.checked = theirs;
            again.ceiling = Math.max(again.ceiling, slot.ceiling);
            // what was ahead is written over at the next write, as Minecraft writes over its own file
            again.dirty = true;
            return again;
        }
        TaczSpray.LOG.error("{}'s unlock record (stamp {}) does not go with their own data (stamp {}) and no version of it "
                + "does: keeping the record as it is", player, slot.next, theirs);
        if (on != null) {
            on.getPersistentData().putLong(STAMP, slot.next);
        }
        return slot;
    }

    /** The stamp in the player's own data, as it is loaded or will be; empty when that cannot be read now. */
    private static OptionalLong savedStamp(UUID player) {
        ServerPlayer on = server.getPlayerList().getPlayer(player);
        if (on != null) {
            return OptionalLong.of(on.getPersistentData().getLong(STAMP));
        }
        CompoundTag data = savedData(player);
        return data == null ? OptionalLong.empty() : OptionalLong.of(data.getCompound(PERSISTENT).getLong(STAMP));
    }

    /**
     * The player's data as Minecraft loads it when they join (PlayerList.load): a single-player host's from level.dat
     * when it has one, anyone else's from their file. Null when there is none or it cannot be read now.
     */
    @Nullable
    private static CompoundTag savedData(UUID player) {
        GameProfile host = server.getSingleplayerProfile();
        if (!server.isDedicatedServer() && host != null && player.equals(host.getId())) {
            CompoundTag tag = server.getWorldData().getLoadedPlayerTag();
            if (tag != null) {
                return tag;
            }
        }
        Path dir = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        for (String suffix : PLAYER_FILES) {
            Path file = dir.resolve(player + suffix);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            try {
                return readPlayerFile(file);
            } catch (IOException | RuntimeException e) {
                TaczSpray.LOG.warn("Could not read {} to match {}'s unlock record with it (matched as they join): {}",
                        file, player, e.toString());
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        server = event.getServer();
        files = new RecordFiles(server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("players")
                .normalize(), TaczSpray.LOG::error);
        SLOTS.clear();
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
        Slot slot = slot(player.getUUID());
        if (slot == null) {
            return;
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
            // a spray-mode world keeps no record of who played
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
    }

    private static void matchStamp(ServerPlayer player, Slot slot) {
        long theirs = player.getPersistentData().getLong(STAMP);
        UUID id = player.getUUID();
        Optional<RecordFiles.Read> match = files.withStamp(id, theirs);
        if (match.isPresent()) {
            TaczSpray.LOG.warn("{}'s unlock record was saved further than their inventory (stamp {}, theirs {}): took "
                    + "the version that goes with it, from {}{}", id, slot.next, theirs, match.get().from(),
                    slot.dirty ? "; changes made while they were away are dropped with it" : "");
            Slot again = new Slot(match.get());
            again.checked = theirs;
            again.ceiling = Math.max(again.ceiling, slot.ceiling);
            // what was ahead is written over at the next save, as Minecraft writes over its own file
            again.dirty = true;
            SLOTS.put(id, again);
        } else {
            TaczSpray.LOG.error("{}'s unlock record (stamp {}) does not go with their inventory (stamp {}) and no "
                    + "version of it does: keeping the record as it is", id, slot.next, theirs);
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

    /** Minecraft wrote this player's file: write their record with it. */
    @SubscribeEvent
    public static void playerSaved(PlayerEvent.SaveToFile event) {
        Slot slot = files == null ? null : SLOTS.get(UUID.fromString(event.getPlayerUUID()));
        if (slot != null) {
            write(slot);
        }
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
            }
        }
        SLOTS.clear();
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
            files.write(slot.record, slot.next);
            slot.written = slot.next;
            slot.ceiling = Math.max(slot.ceiling, slot.next);
            slot.dirty = false;
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not write {}'s unlock record (tried again at the next save): {}",
                    slot.record.player(), e.toString());
        }
    }
}
