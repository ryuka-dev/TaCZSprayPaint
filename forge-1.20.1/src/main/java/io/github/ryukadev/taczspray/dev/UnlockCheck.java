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
import io.github.ryukadev.taczspray.UnlockSync;
import io.github.ryukadev.taczspray.Mirror;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.WorldScores;
import io.github.ryukadev.taczspray.api.FinishUnlockedEvent;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The items in an unlock-mode world, off unless the game is started with {@code -Dtaczspray.unlockcheck=true}
 * ({@code selftest.sh <version> unlock}, in a fresh copy of the world). With the first player on, in survival: a plain
 * can unlocks one finish with no gun in hand and is used up; a case ten; a can of one finish unlocks it, and a second
 * one is refused and kept; a series can draws from its series; a can used with a gun in the off hand leaves the gun
 * as it was; the remover only strips the gun; a can whose result cannot be sent is used up and told of in the chat. In
 * a single-player game the choices are then checked as first person draws them ({@link LayerCheck}). Logs a verdict for
 * each and ends the game. Not part of the mod's behaviour.
 */
public final class UnlockCheck {
    public static final String PROPERTY = "taczspray.unlockcheck";
    /** The series selftest.sh writes into the owner's folder. */
    private static final String SERIES = "selftest_metal";
    private static final int SETTLE = 100;
    private static final int WAIT = 600;
    private static int waited;
    private int ticks = -1;
    /** The choices drawn ({@link LayerCheck}), once the items are checked; null before and after. */
    private LayerCheck layers;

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
        if (layers != null) {
            if (layers.tick(server)) {
                layers = null;
            }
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
        if (FMLEnvironment.dist.isClient()) {
            // the choices as first person draws them; then requests and views between the client and the server, then
            // a death and a save; it ends the game
            layers = new LayerCheck(player, checks, () -> SyncCheck.after(player, checks));
            return;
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
        UnlockStore.change(player.getUUID(), r -> UnlockRecord.empty(player.getUUID())
                .withName(player.getGameProfile().getName()));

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
        unsent(player, checks);
        commands(player, checks);
        TaczSpray.LOG.info("[unlock] the record at the end: {}", UnlockStore.get(player.getUUID()));
    }

    /** A can whose result cannot be sent has done its work: it is used up, and the chat says what it gave. */
    private static void unsent(ServerPlayer player, Checks checks) {
        UnlockRecord before = UnlockStore.get(player.getUUID());
        ServerGamePacketListenerImpl connection = player.connection;
        List<String> said = new ArrayList<>();
        ItemStack can;
        try {
            withoutPayloads(player, said);
            can = use(player, ModItems.SPRAY_CAN.get(), null, null);
        } finally {
            player.connection = connection;
        }
        // what could not be sent then goes out now, as it does to a player who joins
        UnlockSync.joined(new PlayerEvent.PlayerLoggedInEvent(player));
        checks.check("a can whose result cannot be sent is used up, and the chat says what it gave", can.isEmpty()
                && !UnlockStore.get(player.getUUID()).equals(before) && said.size() == 1
                && (said.contains("taczspray.message.unlocked") || said.contains("taczspray.message.duplicate")),
                "cans left " + can.getCount() + ", said " + said);
    }

    private static void said(Packet<?> packet, List<String> said) {
        if (packet instanceof ClientboundSystemChatPacket chat
                && chat.content().getContents() instanceof TranslatableContents text) {
            said.add(text.getKey());
        }
    }

    /** Until it is put back, the player's connection takes what it is given, but for a mod's messages. */
    private static void withoutPayloads(ServerPlayer player, List<String> said) {
        // the mod's channel sends through the connection itself, not through the listener
        Connection none = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
                if (packet instanceof ClientboundCustomPayloadPacket) {
                    throw new IllegalStateException("not sent, for the check");
                }
                said(packet, said);
            }
        };
        player.connection = new ServerGamePacketListenerImpl(player.server, none, player);
    }

    /** Unlock mode's commands, run as an admin would: balances, deposits, a draw paid with credits, the mirror. */
    private static void commands(ServerPlayer player, Checks checks) {
        MinecraftServer server = player.getServer();
        String name = player.getGameProfile().getName();
        java.util.UUID id = player.getUUID();
        WorldScores scores = new WorldScores(server.getScoreboard());
        int[] unlockedEvents = {0};
        MinecraftForge.EVENT_BUS.addListener((FinishUnlockedEvent e) -> {
            if (e.getPlayerId().equals(id)) {
                unlockedEvents[0]++;
            }
        });
        int[] lockedEvents = {0};
        MinecraftForge.EVENT_BUS.addListener((io.github.ryukadev.taczspray.api.FinishLockedEvent e) -> {
            if (e.getPlayerId().equals(id)) {
                lockedEvents[0]++;
            }
        });
        cmd(server, "taczspray credits set " + name + " 500");
        checks.check("credits set", UnlockStore.get(id).balance(Wallet.CREDITS) == 500
                && Integer.valueOf(500).equals(scores.get(name, Mirror.CREDITS)), UnlockStore.get(id));
        cmd(server, "scoreboard objectives add tsp_r dummy");
        cmd(server, "execute store result score #r tsp_r run taczspray credits get " + name);
        checks.check("credits get reads back", Integer.valueOf(500).equals(scores.get("#r", "tsp_r")),
                scores.get("#r", "tsp_r"));

        cmd(server, "scoreboard objectives add tsp_in dummy");
        cmd(server, "scoreboard players set " + name + " tsp_in 30");
        cmd(server, "scoreboard players set Nobody_Here tsp_in 30");
        cmd(server, "taczspray deposit * tsp_in 1:2");
        checks.check("a deposit enters what it takes", UnlockStore.get(id).balance(Wallet.CREDITS) == 560
                && Integer.valueOf(0).equals(scores.get(name, "tsp_in"))
                && Integer.valueOf(30).equals(scores.get("Nobody_Here", "tsp_in"))
                && Integer.valueOf(1).equals(scores.get("tsp_in", Mirror.BATCH)),
                UnlockStore.get(id).balance(Wallet.CREDITS) + " " + scores.get(name, "tsp_in"));
        cmd(server, "scoreboard players set " + name + " tsp_in 10");
        cmd(server, "taczspray deposit " + name + " tsp_in");
        checks.check("the next batch is entered", UnlockStore.get(id).balance(Wallet.CREDITS) == 570
                && Integer.valueOf(2).equals(scores.get("tsp_in", Mirror.BATCH))
                && UnlockStore.get(id).batches().get("tsp_in") == 2L, UnlockStore.get(id).batches());

        // the counter set back by hand: every batch from it would be one seen, so refused
        cmd(server, "scoreboard players set tsp_in " + Mirror.BATCH + " 1");
        cmd(server, "scoreboard players set " + name + " tsp_in 10");
        cmd(server, "taczspray deposit " + name + " tsp_in");
        checks.check("a counter set behind the last batch is refused",
                UnlockStore.get(id).balance(Wallet.CREDITS) == 570
                        && Integer.valueOf(10).equals(scores.get(name, "tsp_in")), scores.get(name, "tsp_in"));

        // a world rolled back to before batch 2: the counter and this world's sources say 1, the record has 2
        UnlockStore.depositSources().put("tsp_in", 1L);
        cmd(server, "taczspray deposit " + name + " tsp_in");
        checks.check("a batch entered before is taken, not entered again",
                UnlockStore.get(id).balance(Wallet.CREDITS) == 570
                        && Integer.valueOf(0).equals(scores.get(name, "tsp_in")), UnlockStore.get(id));

        // the counter wiped: refused, nothing taken
        cmd(server, "scoreboard players reset tsp_in " + Mirror.BATCH);
        cmd(server, "scoreboard players set " + name + " tsp_in 10");
        cmd(server, "taczspray deposit " + name + " tsp_in");
        checks.check("a deposit with its counter gone is refused", UnlockStore.get(id).balance(Wallet.CREDITS) == 570
                && Integer.valueOf(10).equals(scores.get(name, "tsp_in")), scores.get(name, "tsp_in"));

        cmd(server, "scoreboard objectives add tsp_lvl level");
        cmd(server, "taczspray deposit " + name + " tsp_lvl");
        cmd(server, "taczspray deposit " + name + " " + Mirror.CREDITS);
        checks.check("read-only and the mod's own objectives are refused",
                UnlockStore.get(id).balance(Wallet.CREDITS) == 570, UnlockStore.get(id).balance(Wallet.CREDITS));

        cmd(server, "execute store success score #ok tsp_r run taczspray credits take " + name + " 100000");
        checks.check("a take that is short takes nothing, and fails", UnlockStore.get(id).balance(Wallet.CREDITS) == 570
                        && Integer.valueOf(0).equals(scores.get("#ok", "tsp_r")),
                UnlockStore.get(id).balance(Wallet.CREDITS) + " success " + scores.get("#ok", "tsp_r"));
        cmd(server, "execute store success score #ok tsp_r run taczspray credits take " + name + " 0");
        checks.check("a take that is met succeeds", Integer.valueOf(1).equals(scores.get("#ok", "tsp_r")),
                scores.get("#ok", "tsp_r"));
        cmd(server, "execute store success score #ok tsp_r run taczspray credits add Nobody_Here 5");
        checks.check("a named holder that is no player fails the command, and nothing moves",
                Integer.valueOf(0).equals(scores.get("#ok", "tsp_r"))
                        && UnlockStore.get(id).balance(Wallet.CREDITS) == 570, scores.get("#ok", "tsp_r"));

        // the mirror is a copy: changed by hand, written over at the next change
        cmd(server, "scoreboard players set " + name + " " + Mirror.CREDITS + " 1");
        cmd(server, "taczspray credits add " + name + " 30");
        checks.check("the mirror is written over", Integer.valueOf(600).equals(scores.get(name, Mirror.CREDITS)),
                scores.get(name, Mirror.CREDITS));

        int had = UnlockStore.get(id).unlocked().size();
        int events = unlockedEvents[0];
        cmd(server, "execute as " + name + " run taczspray draw");
        UnlockRecord after = UnlockStore.get(id);
        long price = FinishTables.unlock().price();
        boolean fresh = after.unlocked().size() == had + 1;
        checks.check("a draw paid with credits", after.balance(Wallet.CREDITS) == 600 - price
                && (fresh ? unlockedEvents[0] == events + 1 : after.balance(Wallet.PIGMENT) >= 0),
                after.balance(Wallet.CREDITS) + ", events " + (unlockedEvents[0] - events));
        // ten draws: some repeat, so pigment comes back; the scoreboard shows the record as it ends
        cmd(server, "taczspray credits add " + name + " " + 10 * FinishTables.unlock().tenPrice());
        cmd(server, "execute as " + name + " run taczspray draw ten");
        cmd(server, "execute as " + name + " run taczspray draw ten");
        checks.check("the pigment shown is the record's after refunds",
                Integer.valueOf((int) UnlockStore.get(id).balance(Wallet.PIGMENT)).equals(scores.get(name, Mirror.PIGMENT))
                        && Integer.valueOf((int) UnlockStore.get(id).balance(Wallet.CREDITS))
                        .equals(scores.get(name, Mirror.CREDITS)),
                UnlockStore.get(id).balance(Wallet.PIGMENT) + " shown " + scores.get(name, Mirror.PIGMENT));
        after = UnlockStore.get(id);

        cmd(server, "taczspray lock " + name + " " + after.unlocked().iterator().next());
        checks.check("lock takes a finish away, and says so", !UnlockStore.get(id).has(after.unlocked().iterator().next())
                && lockedEvents[0] == 1, UnlockStore.get(id).unlocked().size() + " events " + lockedEvents[0]);
    }

    private static void cmd(MinecraftServer server, String command) {
        TaczSpray.LOG.info("[unlock] /{}", command);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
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
