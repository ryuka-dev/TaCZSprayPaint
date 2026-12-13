package io.github.ryukadev.taczspray;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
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
 * inventory. When the player joins, a record whose stamp is not the one their file has is replaced by the version that
 * has it (the one before, or a save cut short), when there is one.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class UnlockStore {
    /** Where the stamp is kept in the player's own data. */
    static final String STAMP = TaczSpray.MOD_ID + ":stamp";

    private static final class Slot {
        UnlockRecord record;
        final boolean writable;
        boolean dirty;
        /** The stamp of the file as read or last written. */
        long written;
        /** The stamp the next write gives: above {@code written} once the player changed it while on. */
        long next;

        Slot(RecordFiles.Read read) {
            this.record = read.record();
            this.writable = read.writable();
            this.written = read.stamp();
            this.next = read.stamp();
        }
    }

    private static MinecraftServer server;
    private static RecordFiles files;
    private static final Map<UUID, Slot> SLOTS = new HashMap<>();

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
        UnlockRecord next = change.apply(slot.record);
        if (!next.player().equals(player)) {
            throw new IllegalArgumentException("a change gave " + next.player() + "'s record for " + player);
        }
        if (!next.equals(slot.record)) {
            slot.record = next;
            slot.dirty = true;
            ServerPlayer on = server.getPlayerList().getPlayer(player);
            if (on != null) {
                if (slot.next == slot.written) {
                    slot.next = slot.written + 1;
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
        return SLOTS.computeIfAbsent(player, p -> new Slot(files.read(p)));
    }

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        server = event.getServer();
        files = new RecordFiles(server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("players")
                .normalize(), TaczSpray.LOG::error);
        SLOTS.clear();
    }

    /**
     * The player's file is read: when the record's stamp is not the one it has, take the version of the record that
     * has it (a crash fell between the two saves).
     */
    @SubscribeEvent
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (files == null || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Slot slot = slot(player.getUUID());
        long theirs = player.getPersistentData().getLong(STAMP);
        if (slot == null || !slot.writable || slot.next == theirs) {
            return;
        }
        UUID id = player.getUUID();
        Optional<RecordFiles.Read> match = files.withStamp(id, theirs);
        if (match.isPresent()) {
            TaczSpray.LOG.warn("{}'s unlock record was saved further than their inventory (stamp {}, theirs {}): took "
                    + "the version that goes with it, from {}{}", id, slot.next, theirs, match.get().from(),
                    slot.dirty ? "; changes made while they were away are dropped with it" : "");
            Slot again = new Slot(match.get());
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

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        for (Map.Entry<UUID, Slot> e : SLOTS.entrySet()) {
            if (e.getValue().dirty) {
                TaczSpray.LOG.error("{}'s unlock record changed after the world last saved; that change is lost",
                        e.getKey());
            }
        }
        SLOTS.clear();
        files = null;
        server = null;
    }

    private static void write(Slot slot) {
        if (!slot.dirty || !slot.writable) {
            return;
        }
        try {
            files.write(slot.record, slot.next);
            slot.written = slot.next;
            slot.dirty = false;
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not write {}'s unlock record (tried again at the next save): {}",
                    slot.record.player(), e.toString());
        }
    }
}
