package io.github.ryukadev.taczspray.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunDrawEvent;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.perf.SwapLog;
import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.LogicalSide;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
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

    /** The steps after the first twelve: by then nothing of them is left to come. */
    private static final int BURST = 12;
    /** The crowd's first guns have five steps to be painted. */
    private static final int CROWD_CHANGES = BURST + 7;
    private static final String NEW = "a finish never made, given into the hand";
    /** As many others as are painted by default ({@code painted_held_guns}). */
    private static final int CROWD = 32;
    private final List<RemotePlayer> crowd = new ArrayList<>();
    private long crowdPlain;
    /** The hotbar slots pressed one after another; the last is after others in the hotbar, and holds a gun of its own. */
    private static final int[] QUICK = {1, 2, 3, 5, 4};
    private static final String LAST = "the last of quick presses, none composed";
    /** Whose turn it was: how many other textures were made while this one, in the hand, was still to be. */
    private final List<Turn> turns = new ArrayList<>();

    private static final class Turn {
        final String step;
        final String finish;
        /** As many as may be: those already being made as it was asked for. */
        final int most;
        /** What it is known by to have come into the hand; null when it is there. */
        ItemStack before;
        /** Textures made before it was in the hand, and what else waited then; -1 while it is not. */
        int from = -1;
        int waiting;

        Turn(String step, String finish, int most) {
            this.step = step;
            this.finish = finish;
            this.most = most;
        }
    }
    private long othersBefore;
    /** TaCZ's own word that a gun was drawn, and how many of those the mod's look at each frame's start had not seen. */
    private int draws;
    private int compared;
    private int missed;
    private ItemStack drawn;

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
        MinecraftForge.EVENT_BUS.addListener(check::draw);
        MinecraftForge.EVENT_BUS.addListener((TickEvent.RenderTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) {
                check.frame();
            }
        });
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
            int past = at - (BURST + freshSteps()) * STEP;
            if (past > 0 && past < 5) {
                press(mc, QUICK[past]);
            } else if (past == 5) {
                // the last is in hand, the way there not over: from nothing composed, whose is composed first
                turns.add(new Turn(LAST, finish(guns[QUICK[4] - 1]).id(), 1));
                FinishTextures.instance().forget();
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
            case BURST -> {
                // five slots pressed a tick apart (above), and all forgotten as the last is in hand
                expected.clear();
                recordedBefore = (int) SwapLog.RENDER.written();
                for (int k = 0; k < 4; k++) {
                    expected.add(new Expected("pressed past " + QUICK[k], null, SwapLog.Outcome.SKIPPED, -1));
                }
                expected.add(new Expected(LAST, null, SwapLog.Outcome.PAINTED_AT_ONCE, -1));
                press(mc, QUICK[0]);
            }
            case BURST + 1 -> {
                // a gun with a finish no gun here had
                give(mc, painted(guns[0], 1));
                expected.add(new Expected(NEW, SwapLog.Kind.W3, null, -1));
            }
            case BURST + 2 -> crowd(mc);
            // all of them at once, and with that a gun given into the player's hand: theirs must not keep it waiting
            case CROWD_CHANGES -> {
                crowdPlain = crowd.stream().filter(p -> !FinishTextures.instance().painted(p.getMainHandItem()))
                        .count();
                othersBefore = SwapLog.OTHERS.written();
                changeCrowd(1);
                // its finish is known, on the gun in slot 3, and only its texture is to be composed
                ItemStack worn = painted(guns[2]);
                Finish as = finish(guns[2]);
                FinishTag.write(new Finish(as.id(), as.look(), as.grade(), 1, as.wear() * 0.5 + 0.01, 1, 1), worn);
                give(mc, worn);
                // one on the thread that is all but done or has given way once, and one done and not uploaded yet
                given(mc, "known, given into the hand as " + CROWD + " others change", as.id(), 2);
            }
            case CROWD_CHANGES + 2 -> {
                changeCrowd(2);
                ItemStack unknown = unmade(mc, guns[1]);
                give(mc, unknown);
                // read in two turns and composed in a third
                given(mc, "never made, given into the hand as " + CROWD + " others change", idOf(mc, unknown), 4);
            }
            case CROWD_CHANGES + 4 -> verifyCrowd();
            case CROWD_CHANGES + 5 -> commands(mc);
            case CROWD_CHANGES + 6 -> {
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

    /** By how many steps the ones after the first twelve come later. */
    private int freshSteps() {
        return fresh ? 1 : 0;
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

    /** The painted gun with another finish than {@link #finish} gives it: another for each number. */
    private static ItemStack painted(String gun, int number) {
        ItemStack stack = DevGuns.make(gun);
        String usual = finish(gun).id();
        Random random = new Random(31L * gun.hashCode() + number);
        for (int k = 0; k < 100; k++) {
            Finish other = FinishTables.current().roll(gun, random::nextDouble).orElseThrow();
            if (!other.id().equals(usual)) {
                FinishTag.write(other, stack);
                return stack;
            }
        }
        throw new IllegalStateException("only one finish for " + gun);
    }

    /** Others on this client alone, in front of the player, each with a gun in hand. */
    private void crowd(Minecraft mc) {
        mc.player.setYRot(0);
        mc.player.setXRot(0);
        for (int k = 0; k < CROWD; k++) {
            RemotePlayer other = new RemotePlayer(mc.level, new GameProfile(
                    UUID.nameUUIDFromBytes(("swaps" + k).getBytes()), "Swaps" + k));
            other.moveTo(mc.player.getX() + (k % 8 - 3.5) * (1 + 0.25 * (k / 8)), mc.player.getY(),
                    mc.player.getZ() + 5 + 1.5 * (k / 8), 180f, 0f);
            other.setYHeadRot(180f);
            other.setYBodyRot(180f);
            other.getInventory().setItem(0, painted(guns[k % 6], 100 + k));
            other.getInventory().selected = 0;
            mc.level.addPlayer(-5252 - k, other);
            crowd.add(other);
        }
    }

    /** Puts a gun into the slot in the player's hand, on the server. */
    private static void give(Minecraft mc, ItemStack gun) {
        int slot = mc.player.getInventory().selected;
        onServer(mc, player -> player.getInventory().setItem(slot, gun));
    }

    /** Another gun in each one's hand, and no other on them: one on their back would take a place among the nearest. */
    private void changeCrowd(int time) {
        for (int k = 0; k < CROWD; k++) {
            crowd.get(k).getInventory().setItem(0, painted(guns[(k + time) % 6], 100 + 100 * time + k));
        }
    }

    /** This gun with a finish not made so far, nor on anyone of the crowd. */
    private ItemStack unmade(Minecraft mc, String gun) {
        for (int number = 1; number < 200; number++) {
            ItemStack stack = painted(gun, number);
            String id = idOf(mc, stack);
            if (FinishTextures.instance().madeAs(id) == 0
                    && crowd.stream().noneMatch(p -> id.equals(idOf(mc, p.getMainHandItem())))) {
                return stack;
            }
        }
        throw new IllegalStateException("every finish of " + gun + " was made already");
    }

    private static String idOf(Minecraft mc, ItemStack gun) {
        return FinishTextures.finishOf(gun, Holder.own(mc.player.getUUID())).id();
    }

    /**
     * What was given just now is to be composed soon after it is there ({@link #frame}), and not after the crowd's:
     * neither the heap held for theirs nor what of theirs is to be read may keep it from being handed over. (That what
     * is in the hand goes before the rest of the hotbar is what the quick presses tell: here it is the nearest too.)
     */
    private void given(Minecraft mc, String step, String finish, int most) {
        expected.add(new Expected(step, SwapLog.Kind.W3, null, -1));
        Turn t = new Turn(step, finish, most);
        t.before = mc.player.getMainHandItem();
        turns.add(t);
    }

    private void verifyCrowd() {
        verify();
        SwapLog own = SwapLog.RENDER;
        // the gun given into the hand: painted before it is done being drawn
        int at = recordedBefore - (int) (own.written() - own.size()) + 5;
        boolean there = at < own.size() && own.shownAt(at) >= 0;
        long late = there ? (own.doneAt(at) - own.shownAt(at)) / 1_000_000 : -1;
        checks.check(NEW + ": painted while it is drawn", there && late <= drawMs(own.gun(at))
                && (own.outcome(at) == SwapLog.Outcome.PAINTED_AT_ONCE || own.outcome(at)
                == SwapLog.Outcome.PAINTED_LATER), late + " ms, "
                + (there ? own.plainFrames(at) + " frames; it is drawn in " + drawMs(own.gun(at)) + " ms" : "not shown"));
        // composed in line there is no order to it, nor is the hand looked at as a frame starts
        boolean inLine = FinishTextures.instance().composesInLine();
        for (Turn t : turns) {
            int as = FinishTextures.instance().madeAs(t.finish);
            if (inLine) {
                checks.check(t.step + ": made", t.from >= 0 && as > t.from, t.from < 0 ? "it never came"
                        : "it was not made");
                continue;
            }
            int others = as - t.from - 1;
            checks.check(t.step + ": not kept waiting by the others", t.from >= 0 && as > t.from && others <= t.most
                    && t.waiting >= 4, others + " others made before it, of " + t.waiting + " under way or waiting"
                    + (t.from < 0 ? "; it never came" : as <= t.from ? "; it was not made" : ""));
            TaczSpray.LOG.info("[swaps] {}: {} others made before it, {} under way or waiting as it came", t.step,
                    others, t.waiting);
        }
        SwapLog log = SwapLog.OTHERS;
        int recorded = 0;
        int atOnce = 0;
        int inDraw = 0;
        int painted = 0;
        List<Integer> frames = new ArrayList<>();
        List<Long> ms = new ArrayList<>();
        for (int k = (int) (othersBefore - (log.written() - log.size())); k < log.size(); k++) {
            recorded++;
            SwapLog.Outcome outcome = log.outcome(k);
            if (outcome != SwapLog.Outcome.PAINTED_AT_ONCE && outcome != SwapLog.Outcome.PAINTED_LATER) {
                TaczSpray.LOG.info("[swaps] of the crowd: {} {}", log.gun(k), outcome);
                continue;
            }
            painted++;
            long after = (log.doneAt(k) - log.shownAt(k)) / 1_000_000;
            atOnce += outcome == SwapLog.Outcome.PAINTED_AT_ONCE ? 1 : 0;
            inDraw += after <= drawMs(log.gun(k)) ? 1 : 0;
            frames.add(log.plainFrames(k));
            ms.add(after);
        }
        frames.sort(null);
        ms.sort(null);
        // how long the last of so many has to wait is recorded, not judged
        TaczSpray.LOG.info("[swaps] {} changes of others, " + CROWD + " at once: {} painted at once, {} while drawn; plain {} frames in "
                        + "the middle, {} at most; {} ms, {} at most", recorded, atOnce, inDraw,
                painted == 0 ? -1 : frames.get(painted / 2), painted == 0 ? -1 : frames.get(painted - 1),
                painted == 0 ? -1 : ms.get(painted / 2), painted == 0 ? -1 : ms.get(painted - 1));
        checks.check("the crowd had its first paint", crowdPlain == 0, crowdPlain + " of " + CROWD + " plain");
        checks.check("the crowd's changes all painted", recorded == 2 * CROWD && painted == recorded,
                painted + " painted of " + recorded + " recorded, " + 2 * CROWD + " changed");
        checks.check("every gun TaCZ drew was seen in hand", inLine || compared > 0 && missed == 0, missed + " of " + compared
                + " (TaCZ drew " + draws + ")");
        crowd.forEach(RemotePlayer::discard);
    }

    private static long drawMs(String gun) {
        return TimelessAPI.getCommonGunIndex(ResourceLocation.tryParse(gun))
                .map(i -> (long) (i.getGunData().getDrawTime() * 1000)).orElse(-1L);
    }

    private void draw(GunDrawEvent event) {
        if (event.getLogicalSide() == LogicalSide.CLIENT && event.getEntity() == Minecraft.getInstance().player) {
            draws++;
            drawn = event.getCurrentGunItem();
        }
    }

    /** As a frame ends: the gun TaCZ said was drawn is the one the mod saw in hand as it started, if it still is. */
    private void frame() {
        Minecraft mc = Minecraft.getInstance();
        if (drawn != null && mc.player != null) {
            if (mc.player.getMainHandItem() == drawn) {
                compared++;
                missed += FinishTextures.instance().sawInHand(drawn) ? 0 : 1;
            }
            drawn = null;
        }
        for (Turn t : turns) {
            if (t.from < 0 && mc.player != null && mc.player.getMainHandItem() != t.before) {
                t.from = FinishTextures.instance().madeCount();
                t.waiting = FinishTextures.instance().underWay().size();
            }
        }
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
