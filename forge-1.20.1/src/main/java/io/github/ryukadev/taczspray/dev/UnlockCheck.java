package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.Set;

/**
 * The items in an unlock-mode world, off unless the game is started with {@code -Dtaczspray.unlockcheck=true}
 * ({@code selftest.sh <version> unlock}, in a fresh copy of the world). With the first player on, in survival: a plain
 * can unlocks one finish with no gun in hand and is used up; a case ten; a can of one finish unlocks it, and a second
 * one is refused and kept; a series can draws from its series; a can used with a gun in the off hand leaves the gun
 * as it was; the remover only strips the gun. Logs a verdict for each and ends the game. Not part of the mod's
 * behaviour.
 */
public final class UnlockCheck {
    public static final String PROPERTY = "taczspray.unlockcheck";
    /** The series selftest.sh writes into the owner's folder. */
    private static final String SERIES = "selftest_metal";
    private static final int SETTLE = 100;
    private static final int WAIT = 600;
    private static int waited;
    private int ticks = -1;

    private UnlockCheck() {
    }

    public static boolean on() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        MinecraftForge.EVENT_BUS.addListener(new UnlockCheck()::tick);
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
        // the client takes the catalog on its own thread, behind whatever it does on joining (TaCZ reloads its gun
        // packs then): waited for, up to WAIT, and how long it took said
        boolean clientKnows = !FMLEnvironment.dist.isClient() || ClientSide.mode() == Mode.UNLOCK;
        waited = ticks;
        if (ticks < SETTLE || players.isEmpty() || (!clientKnows && ticks < WAIT)) {
            return;
        }
        if (ticks > WAIT + 1) {
            return;
        }
        ticks = WAIT + 2;
        ServerPlayer player = players.get(0);
        TaczSpray.LOG.info("[unlock] checking {} ticks after the player came", waited);
        Checks checks = new Checks(TaczSpray.LOG::info);
        try {
            run(player, checks);
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("[unlock] the check threw", e);
            checks.check("the check ran through", false, e);
        }
        checks.summary();
        // the whole game, the client of a single-player world too
        Runtime.getRuntime().halt(0);
    }

    private static void run(ServerPlayer player, Checks checks) {
        checks.check("world mode", WorldMode.current() == Mode.UNLOCK, WorldMode.current());
        if (FMLEnvironment.dist.isClient()) {
            Mode seen = ClientSide.mode();
            checks.check("the client knows the mode", seen == Mode.UNLOCK, seen);
        }
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        UnlockStore.change(player.getUUID(), r -> UnlockRecord.empty(player.getUUID()));

        // a plain can, nothing in the off hand
        ItemStack can = use(player, ModItems.SPRAY_CAN.get(), null, null);
        UnlockRecord r = UnlockStore.get(player.getUUID());
        // shown at once: as every gun's choice, or (a finish painted for one gun) that gun's
        checks.check("a plain can unlocks one", can.isEmpty() && r.unlocked().size() == 1
                && (r.fallback() instanceof UnlockRecord.Look || r.guns().size() == 1), r);

        // a case: ten at once, all kept
        int before = r.unlocked().size();
        ItemStack cases = use(player, ModItems.SPRAY_CASE.get(), null, null);
        r = UnlockStore.get(player.getUUID());
        int got = r.unlocked().size() - before;
        checks.check("a case draws ten", cases.isEmpty() && got >= 1 && got <= 10, "new " + got + ", cases left "
                + cases.getCount());

        // a can of one finish, not had yet; then another of the same
        UnlockPools.Entry plain = FinishTables.pools().plain();
        String look = plain == null ? null : plain.pool().looks().values().stream().flatMap(List::stream)
                .filter(l -> !UnlockStore.get(player.getUUID()).has(l)).findFirst().orElse(null);
        checks.check("a finish left to unlock", look != null, look);
        if (look != null) {
            ItemStack one = use(player, ModItems.SPRAY_CAN.get(), CanLabel.ofLook(look), null);
            boolean had = UnlockStore.get(player.getUUID()).has(look);
            UnlockRecord kept = UnlockStore.get(player.getUUID());
            ItemStack again = use(player, ModItems.SPRAY_CAN.get(), CanLabel.ofLook(look), null);
            checks.check("a can of one finish unlocks it, and is kept when it is had", one.isEmpty() && had
                    && again.getCount() == 1 && UnlockStore.get(player.getUUID()).equals(kept),
                    "first left " + one.getCount() + ", second left " + again.getCount());
        }

        // a series can draws from its series
        UnlockPools.Entry series = FinishTables.pools().series(SERIES);
        checks.check("the series is a pool", series != null, FinishTables.pools().all().keySet());
        if (series != null) {
            Set<String> had = Set.copyOf(UnlockStore.get(player.getUUID()).unlocked());
            int pity = UnlockStore.get(player.getUUID()).pity(series.pool().key());
            ItemStack s = use(player, ModItems.SPRAY_CAN.get(), CanLabel.ofSeries(SERIES), null);
            UnlockRecord after = UnlockStore.get(player.getUUID());
            boolean fromSeries = after.unlocked().stream().filter(l -> !had.contains(l)).allMatch(series.pool()::has);
            checks.check("a series can draws from its series", s.isEmpty() && fromSeries
                    && (after.unlocked().size() > had.size() || after.pity(series.pool().key()) != pity), after);
        }

        // a gun in the off hand is left as it is
        ItemStack gun = DevGuns.make("tacz:ak47");
        ItemStack withGun = use(player, ModItems.SPRAY_CAN.get(), null, gun);
        checks.check("a can leaves the gun in hand as it is", withGun.isEmpty()
                && FinishTag.of(player.getOffhandItem()) == null, FinishTag.of(player.getOffhandItem()));

        // the remover strips the gun and nothing else
        ItemStack painted = DevGuns.make("tacz:ak47");
        Finish finish = FinishTables.current().roll("tacz:ak47", player.getRandom()::nextDouble).orElseThrow();
        FinishTag.write(finish, painted);
        UnlockRecord beforeRemover = UnlockStore.get(player.getUUID());
        ItemStack remover = use(player, ModItems.PAINT_REMOVER.get(), null, painted);
        checks.check("the remover only strips the gun", remover.isEmpty()
                && FinishTag.of(player.getOffhandItem()) == null
                && UnlockStore.get(player.getUUID()).equals(beforeRemover), FinishTag.of(player.getOffhandItem()));
        TaczSpray.LOG.info("[unlock] the record at the end: {}", UnlockStore.get(player.getUUID()));
    }

    /** One of {@code item} in the main hand (labelled when given), {@code gun} in the off hand: used up. */
    private static ItemStack use(ServerPlayer player, Item item, CanLabel label, ItemStack gun) {
        ItemStack stack = new ItemStack(item);
        if (label != null) {
            label.writeTo(stack);
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.setItemInHand(InteractionHand.OFF_HAND, gun == null ? ItemStack.EMPTY : gun);
        stack.getItem().finishUsingItem(stack, player.level(), player);
        return player.getMainHandItem();
    }

    /** Kept apart so a dedicated server never loads the client's classes. */
    private static final class ClientSide {
        static Mode mode() {
            return io.github.ryukadev.taczspray.client.ClientCatalog.mode();
        }
    }
}
