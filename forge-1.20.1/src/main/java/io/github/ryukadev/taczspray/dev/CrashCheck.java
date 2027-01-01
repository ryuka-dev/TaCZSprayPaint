package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.List;

/**
 * Whether a crash rolls a player's unlock record back together with their inventory, off unless the game is started
 * with {@code -Dtaczspray.crashcheck=1} or {@code =2} (selftest.sh crash runs both). Run 1, with the first player on:
 * empties their credits and inventory and saves; gives 5 credits and a stick and saves; gives 7 more credits and a
 * diamond, saves the players only (their files and records, as the first step of a world save does) and kills the
 * process: for a single-player host, whose inventory is read from level.dat, that is a crash between the two saves.
 * Run 2 checks the record has 5 credits, and the inventory the stick and no diamond. Run 3, in place of run 2 after a
 * run 1: as the server starts, before the host joins, gives the host 100 credits and writes their record at once, as a
 * deposit to a player who is not on does; then checks 105 credits, the stick and no diamond (the change made while they
 * were away goes onto the version of the record that goes with their inventory, and does not push that version out).
 * Run 4, on its own: a player who is not the host and not on, whose own file (playerdata) goes with the version of their
 * record before the current one; the record read must be that version, and a change written while they are away must
 * not push the current one's stamp back into use; and another whose file is damaged. Run 5, after a run 1 and before a
 * run 2: a change once the record was taken back, the players saved and the process killed before level.dat (run 2
 * must still find the version taken back). A kill "in a full save" is in the overworld's save, after the players and
 * their records were written and before level.dat. Run 6, in a fresh copy (then run 2): two /reloads, each saving the
 * players but not level.dat, with a change before each, then a kill. Run 7, in a fresh copy (then run 2): a full save
 * while the levels do not save (as a backup mod does), which writes level.dat but fires no level save, then a kill.
 * Run 8, in a fresh copy (then run 2): the host leaves without a pause, so the server stops after they were removed.
 * Each kill run writes what run 2 must find. Not part of the mod's behaviour.
 */
public final class CrashCheck {
    public static final String PROPERTY = "taczspray.crashcheck";
    private static final int SETTLE = 100;
    private int ticks = -1;
    private boolean killInSave;

    private CrashCheck() {
    }

    public static int run() {
        return Integer.getInteger(PROPERTY, 0);
    }

    public static void start() {
        CrashCheck check = new CrashCheck();
        MinecraftForge.EVENT_BUS.addListener(check::tick);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.level.LevelEvent.Save e) -> check.saved(e));
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> {
            if (run() == 8) {
                TaczSpray.LOG.info("[crash] the server stopped after the host left");
                Runtime.getRuntime().halt(0);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartedEvent e) ->
                check.started(e.getServer()));
    }

    private void started(MinecraftServer server) {
        if (run() == 4) {
            playerFile(server);
            return;
        }
        if (run() != 3 || server.getSingleplayerProfile() == null) {
            return;
        }
        java.util.UUID host = server.getSingleplayerProfile().getId();
        UnlockStore.change(host, r -> r.withBalance("credits", r.balance("credits") + 100));
        UnlockStore.writeNow(host);
        TaczSpray.LOG.info("[crash] 100 credits to the host before they joined, written now: {}", UnlockStore.get(host));
    }

    private void saved(net.minecraftforge.event.level.LevelEvent.Save event) {
        if (killInSave && event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                && level.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
            TaczSpray.LOG.info("[crash] in the overworld's save, before level.dat: killing the process");
            Runtime.getRuntime().halt(3);
        }
    }

    /** A full save killed before level.dat: the players and their records are written, the world's own data not. */
    private void killInFullSave(MinecraftServer server) {
        killInSave = true;
        server.saveEverything(false, true, true);
        throw new IllegalStateException("the full save did not reach the overworld");
    }

    /** What run 2 (or 3, plus 100 credits) must find: credits, sticks, diamonds. */
    private static void want(MinecraftServer server, long credits, int sticks, int diamonds) {
        try {
            java.nio.file.Files.writeString(wantFile(server), credits + " " + sticks + " " + diamonds);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static long[] wanted(MinecraftServer server) {
        try {
            java.nio.file.Path file = wantFile(server);
            if (!java.nio.file.Files.exists(file)) {
                return new long[]{5, 1, 0};
            }
            String[] s = java.nio.file.Files.readString(file).trim().split(" ");
            return new long[]{Long.parseLong(s[0]), Long.parseLong(s[1]), Long.parseLong(s[2])};
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static java.nio.file.Path wantFile(MinecraftServer server) {
        return server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("taczspray-crashcheck-want.txt");
    }

    private static void reload(MinecraftServer server) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
    }

    private static void playerFile(MinecraftServer server) {
        Checks checks = new Checks(TaczSpray.LOG::info);
        java.util.UUID away = java.util.UUID.fromString("00000000-0000-4000-8000-00000000c4a5");
        java.nio.file.Path world = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        io.github.ryukadev.taczspray.RecordFiles files = new io.github.ryukadev.taczspray.RecordFiles(
                world.resolve(TaczSpray.MOD_ID).resolve("players").normalize(), TaczSpray.LOG::error);
        try {
            files.write(UnlockRecord.empty(away).withBalance("credits", 5), 6);
            files.write(UnlockRecord.empty(away).withBalance("credits", 12), 7);
            net.minecraft.nbt.CompoundTag persistent = new net.minecraft.nbt.CompoundTag();
            persistent.putLong(TaczSpray.MOD_ID + ":stamp", 6);
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            tag.put("ForgeData", persistent);
            java.nio.file.Path dat = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                    .resolve(away + ".dat");
            java.nio.file.Files.createDirectories(dat.getParent());
            net.minecraft.nbt.NbtIo.writeCompressed(tag, dat.toFile());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        long read = UnlockStore.get(away).balance("credits");
        checks.check("a player's record read while they are away is the version their own file goes with",
                read == 5, "credits " + read + " (want 5)");
        UnlockStore.change(away, r -> r.withBalance("credits", r.balance("credits") + 100));
        UnlockStore.writeNow(away);
        io.github.ryukadev.taczspray.RecordFiles.Read now = files.read(away);
        boolean kept = files.withStamp(away, 7).map(r -> r.record().balance("credits") == 12).orElse(false);
        checks.check("the change went onto that version, written with its stamp, the version given up kept beside it",
                now.stamp() == 6 && now.record().balance("credits") == 105 && kept && now.ceiling() == 7,
                "stamp " + now.stamp() + ", credits " + now.record().balance("credits") + ", ceiling " + now.ceiling()
                        + ", stamp 7 kept " + kept);
        // the same, but the player's own file damaged: 1.20.1 has no .dat_old to fall back on, so the record is read-only until they join
        java.util.UUID damaged = java.util.UUID.fromString("00000000-0000-4000-8000-00000000c4a6");
        try {
            files.write(UnlockRecord.empty(damaged).withBalance("credits", 5), 6);
            files.write(UnlockRecord.empty(damaged).withBalance("credits", 12), 7);
            net.minecraft.nbt.CompoundTag persistent = new net.minecraft.nbt.CompoundTag();
            persistent.putLong(TaczSpray.MOD_ID + ":stamp", 6);
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            tag.put("ForgeData", persistent);
            java.nio.file.Path dat = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                    .resolve(damaged + ".dat_old");
            net.minecraft.nbt.NbtIo.writeCompressed(tag, dat.toFile());
            java.nio.file.Files.writeString(dat.resolveSibling(damaged + ".dat"), "not a player file");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        boolean editable = UnlockStore.editable(damaged).isPresent();
        long credits = UnlockStore.get(damaged).balance("credits");
        checks.check("a player whose file cannot be read has a record that cannot be changed until they join",
                !editable, "editable " + editable + ", credits " + credits);
        checks.summary();
        Runtime.getRuntime().halt(0);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (event.phase != TickEvent.Phase.END || server == null) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (ticks < 0 && players.isEmpty()) {
            return;
        }
        ticks++;
        if (players.isEmpty()) {
            return;
        }
        ServerPlayer player = players.get(0);
        if (run() == 1 || run() == 6 || run() == 7 || run() == 8) {
            switch (ticks) {
                case SETTLE -> {
                    UnlockStore.change(player.getUUID(), r -> r.withBalance("credits", 0));
                    player.getInventory().clearContent();
                    server.saveEverything(false, true, true);
                    TaczSpray.LOG.info("[crash] emptied and saved");
                }
                case SETTLE + 10 -> {
                    UnlockStore.change(player.getUUID(), r -> r.withBalance("credits", r.balance("credits") + 5));
                    player.getInventory().add(new ItemStack(Items.STICK));
                    server.saveEverything(false, true, true);
                    TaczSpray.LOG.info("[crash] 5 credits and a stick, saved: {}", UnlockStore.get(player.getUUID()));
                }
                case SETTLE + 20 -> {
                    UnlockStore.change(player.getUUID(), r -> r.withBalance("credits", r.balance("credits") + 7));
                    player.getInventory().add(new ItemStack(Items.DIAMOND));
                    switch (run()) {
                        case 1 -> {
                            want(server, 5, 1, 0);
                            TaczSpray.LOG.info("[crash] 7 more credits and a diamond, a full save killed before "
                                    + "level.dat");
                            killInFullSave(server);
                        }
                        case 6 -> {
                            reload(server);
                            TaczSpray.LOG.info("[crash] 7 more credits and a diamond, /reload");
                        }
                        case 7 -> {
                            want(server, 12, 1, 1);
                            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                                level.noSave = true;
                            }
                            server.saveEverything(true, false, false);
                            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                                level.noSave = false;
                            }
                            TaczSpray.LOG.info("[crash] 7 more credits and a diamond, a full save while the levels do "
                                    + "not save; killing the process");
                            Runtime.getRuntime().halt(3);
                        }
                        default -> {
                            want(server, 12, 1, 1);
                            TaczSpray.LOG.info("[crash] 7 more credits and a diamond, the host leaves");
                            player.connection.disconnect(net.minecraft.network.chat.Component.literal("crash check"));
                        }
                    }
                }
                case SETTLE + 60 -> {
                    if (run() == 6) {
                        UnlockStore.change(player.getUUID(), r -> r.withBalance("credits", r.balance("credits") + 11));
                        player.getInventory().add(new ItemStack(Items.GOLD_INGOT));
                        reload(server);
                        TaczSpray.LOG.info("[crash] 11 more credits and a gold ingot, /reload again");
                    }
                }
                case SETTLE + 100 -> {
                    if (run() == 6) {
                        want(server, 5, 1, 0);
                        TaczSpray.LOG.info("[crash] killing the process after two /reloads: {}",
                                UnlockStore.get(player.getUUID()));
                        Runtime.getRuntime().halt(3);
                    }
                }
                default -> {
                }
            }
        } else if (run() == 5 && ticks == SETTLE) {
            // after a run 1: the record was taken back to the version that goes with the inventory as the world opened;
            // a change now, its players saved and the process killed again before level.dat: run 2 must still find it
            Checks checks = new Checks(TaczSpray.LOG::info);
            UnlockStore.change(player.getUUID(), r -> r.withBalance("credits", r.balance("credits") + 20));
            player.getInventory().add(new ItemStack(Items.GOLD_INGOT));
            long stamp = player.getPersistentData().getLong(TaczSpray.MOD_ID + ":stamp");
            long highest = new io.github.ryukadev.taczspray.RecordFiles(server.getWorldPath(
                    net.minecraft.world.level.storage.LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("players")
                    .normalize(), s -> { }).read(player.getUUID()).ceiling();
            checks.check("a raised stamp is above every stamp the record's files have", stamp > highest,
                    "stamp " + stamp + ", highest in the files " + highest);
            checks.summary();
            TaczSpray.LOG.info("[crash] 20 more credits and a gold ingot, a full save killed before level.dat");
            killInFullSave(server);
        } else if ((run() == 2 || run() == 3) && ticks == SETTLE) {
            Checks checks = new Checks(TaczSpray.LOG::info);
            UnlockRecord r = UnlockStore.get(player.getUUID());
            int sticks = player.getInventory().countItem(Items.STICK);
            int diamonds = player.getInventory().countItem(Items.DIAMOND);
            long[] wanted = wanted(server);
            long want = wanted[0] + (run() == 3 ? 100 : 0);
            checks.check(run() == 3 ? "the change made before the host joined went onto the version that goes with "
                            + "their inventory" : "the record rolled back with the inventory",
                    r.balance("credits") == want && sticks == wanted[1] && diamonds == wanted[2],
                    "credits " + r.balance("credits") + " (want " + want + "), sticks " + sticks + " (want "
                            + wanted[1] + "), diamonds " + diamonds + " (want " + wanted[2] + ")");
            checks.summary();
            // the whole game, the client of a single-player world too: nothing is left to save
            Runtime.getRuntime().halt(0);
        }
    }
}
