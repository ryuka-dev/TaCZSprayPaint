package io.github.ryukadev.taczspray;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class UnlockStore {
    private static final class Slot {
        UnlockRecord record;
        final boolean writable;
        boolean dirty;

        Slot(RecordFiles.Read read) {
            this.record = read.record();
            this.writable = read.writable();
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
            files.write(slot.record);
            slot.dirty = false;
        } catch (IOException e) {
            TaczSpray.LOG.error("Could not write {}'s unlock record (tried again at the next save): {}",
                    slot.record.player(), e.toString());
        }
    }
}
