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
 * Run 2 checks the record has 5 credits, and the inventory the stick and no diamond. Not part of the mod's behaviour.
 */
public final class CrashCheck {
    public static final String PROPERTY = "taczspray.crashcheck";
    private static final int SETTLE = 100;
    private int ticks = -1;

    private CrashCheck() {
    }

    public static int run() {
        return Integer.getInteger(PROPERTY, 0);
    }

    public static void start() {
        MinecraftForge.EVENT_BUS.addListener(new CrashCheck()::tick);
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
        if (run() == 1) {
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
                    server.getPlayerList().saveAll();
                    TaczSpray.LOG.info("[crash] 7 more credits and a diamond, players saved, level.dat not; killing "
                            + "the process");
                    Runtime.getRuntime().halt(3);
                }
                default -> {
                }
            }
        } else if (run() == 2 && ticks == SETTLE) {
            Checks checks = new Checks(TaczSpray.LOG::info);
            UnlockRecord r = UnlockStore.get(player.getUUID());
            int sticks = player.getInventory().countItem(Items.STICK);
            int diamonds = player.getInventory().countItem(Items.DIAMOND);
            checks.check("the record rolled back with the inventory",
                    r.balance("credits") == 5 && sticks == 1 && diamonds == 0,
                    "credits " + r.balance("credits") + ", sticks " + sticks + ", diamonds " + diamonds);
            checks.summary();
            // the whole game, the client of a single-player world too: nothing is left to save
            Runtime.getRuntime().halt(0);
        }
    }
}
