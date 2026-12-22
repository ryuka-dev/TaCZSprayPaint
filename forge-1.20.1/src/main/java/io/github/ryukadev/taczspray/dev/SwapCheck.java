package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.perf.SwapLog;
import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.swapcheck=true}: in a singleplayer world
 * (a copy: it changes the player's hotbar), changes the gun in the hand the ways a player and a server do, each with a
 * known kind and outcome, and checks that {@link SwapLog} recorded exactly those; and that {@code /taczspray perf} runs
 * on the client (its lines are in the log) while {@code /taczspray give} and {@code /taczspray choose} still reach the
 * server. Lines start
 * {@code [swaps]}, verdicts {@code [check]}; then it quits. Not part of the mod's behaviour.
 */
public final class SwapCheck {
    private static final int SETTLE = 60;
    private static final int STEP = 40;
    /**
     * How far the time from a change to its showing may be from TaCZ's put-away time. TaCZ keeps the old gun 50 ms
     * past the put-away and notices the new slot on a client tick, so the window is never shorter than the put-away
     * (but for a frame's rounding). Past that: TaCZ before 1.1.8 sets the hand's height itself, so a tick and the 50 ms
     * (measured 33 to 65 ms more on 1.1.6); from 1.1.8 the game's own hand still lowers and rises to the new item, 0.4
     * of the way a tick, so up to three ticks more (measured 77 to 139 ms on 1.1.8, 1.2.0 and NeoForge).
     */
    private static final long EARLY_MS = 20;

    private static long lateMs() {
        String tacz = TaczRelease.version();
        return tacz.startsWith("1.1.6") || tacz.startsWith("1.1.7") ? 120 : 210;
    }
    private static final String[] GUNS = {"tacz:ak47", "tacz:m4a1", "tacz:deagle", "tacz:hk_mp5a5", "tacz:glock_17",
            "tacz:aug", "tacz:m700", "tacz:scar_l", "tacz:rpg7", "tacz:m870"};

    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private final List<Expected> expected = new ArrayList<>();
    /** The guns in hotbar slots 1 to 6 and the one given into a slot later, by slot (index 0 is slot 1). */
    private final String[] guns = new String[8];
    private int ticks = -1;
    /**
     * {@code -Dtaczspray.swapcheck.fresh=true}: one more step, a gun never carried before given into the hand, so that
     * nothing asked for its region ahead (with the cache cold, it is worked out then). Its outcome is logged, not judged.
     */
    private final boolean fresh = Boolean.getBoolean("taczspray.swapcheck.fresh");
    private int recordedBefore;

    /** What a step should have recorded: its kind (null: any) and its outcome; the put-away to check, in ms, or -1. */
    private record Expected(String step, SwapLog.Kind kind, SwapLog.Outcome outcome, long putAwayMs) {
    }

    private SwapCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean("taczspray.swapcheck");
    }

    public static void start() {
        SwapCheck check = new SwapCheck();
        MinecraftForge.EVENT_BUS.addListener(check::tick);
        MinecraftForge.EVENT_BUS.addListener(check::chat);
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        if (ticks == SETTLE) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = false;
            onServer(mc, this::setUp);
            return;
        }
        int at = ticks - SETTLE;
        if (at <= 0 || at % STEP != 0) {
            if (at == 5 * STEP + 1) {
                // straight after the last press: TaCZ never draws the gun swapped past
                press(mc, 5);
            }
            return;
        }
        int n = at / STEP;
        if (fresh && n == 11) {
            // slot 6 is in the hand (index 5): a gun none of the slots held, given into it
            onServer(mc, player -> player.getInventory().setItem(5, painted(guns[7])));
            expected.add(new Expected("a gun never carried, given into the hand", SwapLog.Kind.W3, null, -1));
            return;
        }
        if (fresh && n > 11) {
            n--;
        }
        switch (n) {
            // the empty slot 9, so that the first change below is from an empty hand
            case 1 -> press(mc, 9);
            case 2 -> {
                recordedBefore = (int) SwapLog.RENDER.written();
                press(mc, 1);
                expected.add(new Expected("from an empty hand", SwapLog.Kind.W2, SwapLog.Outcome.PAINTED_AT_ONCE, -1));
            }
            case 3 -> {
                press(mc, 2);
                expected.add(new Expected("another slot", SwapLog.Kind.W1, SwapLog.Outcome.PAINTED_AT_ONCE,
                        putAwayMs(guns[0])));
            }
            case 4 -> {
                press(mc, 3);
                expected.add(new Expected("again", SwapLog.Kind.W1, SwapLog.Outcome.PAINTED_AT_ONCE,
                        putAwayMs(guns[1])));
            }
            case 5 -> {
                press(mc, 4);
                expected.add(new Expected("swapped past", SwapLog.Kind.W1, SwapLog.Outcome.SKIPPED, -1));
                // slot 5 a tick later (above): its kind depends on how far slot 4 got
                expected.add(new Expected("after a quick swap", null, SwapLog.Outcome.PAINTED_AT_ONCE, -1));
            }
            case 6 -> {
                // a gun given straight into the slot in the hand: slot 5 is index 4
                onServer(mc, player -> player.getInventory().setItem(4, painted(guns[6])));
                expected.add(new Expected("given into the hand", SwapLog.Kind.W3, SwapLog.Outcome.PAINTED_AT_ONCE,
                        -1));
            }
            case 7 -> {
                // the same gun handed back, as on firing: no change
                onServer(mc, player -> player.getInventory().setItem(4, player.getInventory().getItem(4).copy()));
            }
            case 8 -> {
                press(mc, 7);
                expected.add(new Expected("a finish that cannot be drawn", SwapLog.Kind.W1,
                        SwapLog.Outcome.UNSUPPORTED, -1));
            }
            // something else, then a gun from it
            case 9 -> press(mc, 8);
            case 10 -> {
                press(mc, 6);
                expected.add(new Expected("from something else", SwapLog.Kind.W2, SwapLog.Outcome.PAINTED_AT_ONCE,
                        -1));
            }
            case 11 -> verify();
            case 12 -> commands(mc);
            case 13 -> {
                // that perf ran on the client is read from the log by the script: its lines start [perf]
                checks.check("give reached the server", count(mc) > cansBefore, cansBefore + " cans, now " + count(mc));
                // with no ten-pull in either hand the server says so: that line coming back is choose having reached it
                checks.check("choose reached the server", choseAnswered, "no answer to /taczspray choose");
                checks.summary();
                TaczSpray.LOG.info("[swaps] done");
                mc.stop();
            }
            default -> {
            }
        }
    }

    /** Slots 1 to 6 painted guns, 7 a gun whose finish does not exist, 8 a stick, 9 empty; slot 9 selected. */
    private void setUp(ServerPlayer player) {
        List<String> there = new ArrayList<>();
        for (String g : GUNS) {
            if (DevGuns.exists(g) && FinishTables.current().roll(g, () -> 0.5).isPresent()) {
                there.add(g);
            }
        }
        for (int k = 0; k < 6; k++) {
            guns[k] = there.get(k % there.size());
        }
        // the one given into slot 5 later is another gun than the one there
        guns[6] = there.stream().filter(g -> !g.equals(guns[4])).findFirst().orElseThrow();
        // the fresh step's gun: none of the others (the guns here are fewer than the list, so there is one)
        guns[7] = there.stream().filter(g -> java.util.Arrays.stream(guns, 0, 7).noneMatch(g::equals)).findFirst()
                .orElse(null);
        if (fresh && guns[7] == null) {
            throw new IllegalStateException("swapcheck.fresh: every gun is in a slot already");
        }
        // neighbours differ, so that each change is to another gun
        var inv = player.getInventory();
        for (int k = 0; k < 9; k++) {
            inv.setItem(k, ItemStack.EMPTY);
        }
        for (int k = 0; k < 6; k++) {
            inv.setItem(k, painted(guns[k]));
        }
        ItemStack broken = DevGuns.make(guns[0]);
        FinishTag.write(new Finish("selftest_no_such_finish", "selftest_no_such_finish", 1, 1, 0.1, 1, 1), broken);
        inv.setItem(6, broken);
        inv.setItem(7, new ItemStack(Items.STICK));
        // /taczspray give needs an operator: the world may not allow commands
        player.getServer().getPlayerList().op(player.getGameProfile());
        TaczSpray.LOG.info("[swaps] guns {}", String.join(", ", there));
    }

    private static ItemStack painted(String gun) {
        ItemStack stack = DevGuns.make(gun);
        FinishTag.write(finish(gun), stack);
        return stack;
    }

    /** The finish this check gives this gun: the same each time. */
    private static Finish finish(String gun) {
        return FinishTables.current().roll(gun, new Random(gun.hashCode())::nextDouble).orElseThrow();
    }

    /** Presses the number key for hotbar slot {@code n} (1 to 9), as the player would. */
    private static void press(Minecraft mc, int n) {
        InputConstants.Key key = mc.options.keyHotbarSlots[n - 1].getKey();
        KeyMapping.click(key);
    }

    private static long putAwayMs(String gun) {
        return TimelessAPI.getCommonGunIndex(ResourceLocation.tryParse(gun))
                .map(i -> (long) (i.getGunData().getPutAwayTime() * 1000)).orElse(-1L);
    }

    private void verify() {
        SwapLog log = SwapLog.RENDER;
        int from = recordedBefore - (int) (log.written() - log.size());
        int got = log.size() - from;
        // how many frames a gun is plain goes by how many units its texture is made in: told apart by that
        Map<Integer, long[]> byUnits = new TreeMap<>();
        for (int k = 0; k < log.size(); k++) {
            int units = log.outcome(k) == SwapLog.Outcome.UNSUPPORTED ? 0
                    : FinishTextures.instance().units(finish(log.gun(k)).id());
            boolean shown = log.shownAt(k) >= 0;
            TaczSpray.LOG.info("[swaps] {} {} {} {} known->shown {} ms, plain {} frames, {} ms, made in {} units", k,
                    log.kind(k), log.outcome(k), log.gun(k),
                    shown ? (log.shownAt(k) - log.knownAt(k)) / 1_000_000 : -1, log.plainFrames(k),
                    shown ? (log.doneAt(k) - log.shownAt(k)) / 1_000_000 : -1, units);
            if (shown && units > 0) {
                // {changes, plain frames in all, at most, ms in all, at most}
                long[] of = byUnits.computeIfAbsent(units, u -> new long[5]);
                long ms = (log.doneAt(k) - log.shownAt(k)) / 1_000_000;
                of[0]++;
                of[1] += log.plainFrames(k);
                of[2] = Math.max(of[2], log.plainFrames(k));
                of[3] += ms;
                of[4] = Math.max(of[4], ms);
            }
        }
        byUnits.forEach((units, of) -> TaczSpray.LOG.info(
                "[swaps] made in {} units: {} changes shown, plain {} frames on average, {} at most; {} ms, {} at most",
                units, of[0], String.format("%.1f", of[1] / (double) of[0]), of[2], of[3] / of[0], of[4]));
        checks.check("changes recorded", got == expected.size(), got + ", expected " + expected.size());
        for (int i = 0; i < Math.min(got, expected.size()); i++) {
            Expected e = expected.get(i);
            int k = from + i;
            boolean kind = e.kind() == null || e.kind() == log.kind(k);
            boolean outcome = e.outcome() == null || e.outcome() == log.outcome(k);
            checks.check(e.step(), kind && outcome, log.kind(k) + " " + log.outcome(k) + ", expected "
                    + (e.kind() == null ? "any" : e.kind()) + " " + (e.outcome() == null ? "any" : e.outcome()));
            if (e.putAwayMs() >= 0) {
                long window = (log.shownAt(k) - log.knownAt(k)) / 1_000_000;
                // what the window takes beyond TaCZ's put-away, logged every time: the bounds are to come from these
                TaczSpray.LOG.info("[swaps] window {} ms, put-away {} ms, beyond it {} ms", window, e.putAwayMs(),
                        window - e.putAwayMs());
                checks.check(e.step() + ": window is the put-away",
                        window >= e.putAwayMs() - EARLY_MS && window <= e.putAwayMs() + lateMs(),
                        window + " ms, TaCZ puts the gun away in " + e.putAwayMs() + " ms");
            }
        }
    }

    private int cansBefore;
    private boolean choseAnswered;

    /** The server's answer to {@code /taczspray choose} with nothing to choose from. */
    private void chat(ClientChatReceivedEvent.System event) {
        if (event.getMessage().getContents() instanceof TranslatableContents t
                && t.getKey().equals("taczspray.command.no_pending")) {
            choseAnswered = true;
        }
    }

    /** The client's own {@code /taczspray perf}, and two of the server's under the same name. */
    private void commands(Minecraft mc) {
        cansBefore = count(mc);
        mc.player.connection.sendCommand("taczspray perf");
        mc.player.connection.sendCommand("taczspray give @s");
        mc.player.connection.sendCommand("taczspray choose");
    }

    private static int count(Minecraft mc) {
        int n = 0;
        var inv = mc.player.getInventory();
        for (int k = 0; k < inv.getContainerSize(); k++) {
            if (inv.getItem(k).is(ModItems.SPRAY_CAN.get())) {
                n += inv.getItem(k).getCount();
            }
        }
        return n;
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            TaczSpray.LOG.error("[swaps] needs a singleplayer world");
            return;
        }
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                work.accept(player);
            }
        });
    }
}
