package io.github.ryukadev.taczspray.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunDrawEvent;
import com.tacz.guns.api.item.IGun;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.ReleaseFamily;
import io.github.ryukadev.taczspray.ShippedPaintings;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.LookState;
import io.github.ryukadev.taczspray.client.perf.Frames;
import io.github.ryukadev.taczspray.client.perf.Making;
import io.github.ryukadev.taczspray.client.compat.Shaders;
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

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.swapcheck=true}: in a singleplayer world
 * (a copy: it changes the player's hotbar), changes the gun in the hand the ways a player and a server do, each with a
 * known kind and outcome, and checks that {@link SwapLog} recorded exactly those; and that {@code /taczspray perf} runs
 * on the client (its lines are in the log) while {@code /taczspray give} and {@code /taczspray choose} still reach the
 * server; and, last, that no frame stops for the first gun with each of the mod's own painted finishes. Lines start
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
    /** The gun in the hand as it is handed back changed. */
    private ItemStack handedBack;
    /** The guns in hotbar slots 1 to 6 and the one given into a slot later, by slot (index 0 is slot 1). */
    private final String[] guns = new String[8];
    private int ticks = -1;
    /**
     * {@code -Dtaczspray.swapcheck.fresh=true}: one more step, a gun never carried before given into the hand, so that
     * nothing asked for its region ahead (with the cache cold, it is worked out then). Its outcome is logged, not judged.
     */
    private final boolean fresh = Boolean.getBoolean("taczspray.swapcheck.fresh");
    private int recordedBefore;
    /** Whether a shader pack was on at first, and how far switching it off and on has got. */
    private boolean shaders;
    private int switches;

    /** The steps after the first twelve: by then nothing of them is left to come. */
    private static final int BURST = 12;
    /** The crowd's first guns have five steps to be painted. */
    private static final int CROWD_CHANGES = BURST + 7;
    private static final String NEW = "a finish never made, given into the hand";
    /** So many others, all of them painted by default ({@code painted_held_guns}). */
    private static final int CROWD = 32;
    private final List<RemotePlayer> crowd = new ArrayList<>();
    private long crowdPlain;
    /** The hotbar slots pressed one after another; the last is after others in the hotbar, and holds a gun of its own. */
    private static final int[] QUICK = {1, 2, 3, 5, 4};
    private static final String LAST = "the last of quick presses, none composed";
    /** Changes to guns that had been in the hotbar a while: composed before they were taken in hand. */
    private static final List<String> AHEAD = List.of("from an empty hand", "another slot", "again",
            "from something else");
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
    /** Of what is only described ({@link LookState}): a gun nobody carries or draws, asked about all along. */
    private ItemStack never;
    /** What was said of it when that was first something else than that nothing is made for it, and in which step. */
    @Nullable
    private String neverMoved;
    /** The gun given into the hand with a finish never made ({@link #NEW}), and what was said of it, in order. */
    private ItemStack watched;
    private final List<LookState> said = new ArrayList<>();
    /**
     * That gun once another took its place: nobody carries or draws it, its finish is read and its region found, and
     * its texture kept, then let go of. Asked about all along, it is neither kept as in use nor made again.
     */
    private ItemStack left;
    private int leftAs;
    private boolean letGo;
    private final List<LookState> saidLeft = new ArrayList<>();
    private long othersBefore;
    /** The longest a frame may take: a stop anyone sees is longer. */
    private static final double LONGEST_MS = 50;
    /** Every frame of a step in which one of the mod's own painted finishes is first taken in hand. */
    private final Frames frames = new Frames(20_000);
    private List<ShippedPaintings.Entry> paintings = List.of();
    private int paintingMade;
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
            } else {
                check.frames.frame(System.nanoTime());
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
            shaders = Shaders.inUse() && !FinishTextures.instance().composesInLine();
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
        if (n >= CROWD_CHANGES + 5 && shaders) {
            if (switches < 4) {
                switchShaders(mc, switches++);
                return;
            }
            n -= 4;
        }
        if (n >= CROWD_CHANGES + 6) {
            painting(mc, n - (CROWD_CHANGES + 6));
            return;
        }
        switch (n) {
            // the empty slot 9, so that the first change below is from an empty hand
            case 1 -> {
                press(mc, 9);
                // not one made as the player joined, with whatever they carried from before
                never = unmade(mc, guns[0]);
                states(mc);
            }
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
                // the same gun handed back, a round fewer or more in it, as on firing: no change. (One that is alike
                // in everything is not sent at all.)
                handedBack = mc.player.getMainHandItem();
                onServer(mc, player -> {
                    ItemStack gun = player.getInventory().getItem(4).copy();
                    IGun of = IGun.getIGunOrNull(gun);
                    of.setCurrentAmmoCount(gun, of.getCurrentAmmoCount(gun) + 1);
                    player.getInventory().setItem(4, gun);
                });
            }
            case 8 -> {
                ItemStack now = mc.player.getMainHandItem();
                checks.check("the same gun was handed back, as another stack", now != handedBack
                        && finishId(now).equals(finishId(handedBack)), now == handedBack ? "it was never sent" : "sent");
                handedBack = null;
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
                watched = unmade(mc, guns[0]);
                left = watched.copy();
                give(mc, watched.copy());
                expected.add(new Expected(NEW, SwapLog.Kind.W3, null, -1));
            }
            case BURST + 2 -> crowd(mc);
            // all of them at once, and with that a gun given into the player's hand: theirs must not keep it waiting
            case CROWD_CHANGES -> {
                crowdPlain = crowd.stream().filter(p -> !FinishTextures.instance().painted(p.getMainHandItem()))
                        .count();
                othersBefore = SwapLog.OTHERS.written();
                changeCrowd(mc, 1);
                leftAs = FinishTextures.instance().madeAs(finishId(left));
                // its finish is known, on the gun in slot 3, and only its texture is to be composed
                ItemStack worn = painted(guns[2]);
                Finish as = finish(guns[2]);
                FinishTag.write(new Finish(as.id(), as.look(), as.grade(), 1, as.wear() * 0.5 + 0.01, 1, 1), worn);
                give(mc, worn);
                // one on the thread that is all but done or has given way once, and one done and not uploaded yet
                given(mc, "known, given into the hand as " + CROWD + " others change", as.id(), 2);
            }
            case CROWD_CHANGES + 2 -> {
                changeCrowd(mc, 2);
                boolean idle = FinishTextures.instance().idle(finishId(left));
                boolean there = FinishTextures.instance().state(left, Holder.NONE) == LookState.READY;
                // asked about every frame for longer than one drawn counts as in use
                checks.check("asking about a gun does not keep its texture in use", leftAs > 0 && there && idle,
                        leftAs <= 0 ? "it was never made" : there ? "it counts as drawn of late"
                                : "it was let go of already: nothing to tell by");
                FinishTextures.instance().letGo(finishId(left));
                saidLeft.clear();
                letGo = true;
                ItemStack unknown = unmade(mc, guns[1]);
                give(mc, unknown);
                // read in two turns and composed in a third
                given(mc, "never made, given into the hand as " + CROWD + " others change", idOf(mc, unknown), 4);
            }
            case CROWD_CHANGES + 4 -> verifyCrowd();
            case CROWD_CHANGES + 5 -> {
                commands(mc);
                // the painted finishes below are as in a game just started: nothing is kept of any
                FinishTextures.instance().forget();
            }
            default -> {
            }
        }
    }

    /**
     * The last steps: each of the mod's own painted finishes taken in hand for the first time, its folder of pictures
     * not read before, as when a player joins with such a gun in hand. No frame may stop for it, and the render thread
     * may not ask for the pictures.
     */
    private void painting(Minecraft mc, int k) {
        ShippedPaintings all = Paintings.shipped();
        if (k == 0) {
            // that perf ran on the client is read from the log by the script: its lines start [perf]
            checks.check("give reached the server", count(mc) > cansBefore, cansBefore + " cans, now " + count(mc));
            // with no ten-pull in either hand the server says so: that line coming back is choose having reached it
            checks.check("choose reached the server", choseAnswered, "no answer to /taczspray choose");
            paintings = List.copyOf(all.entries());
            boolean before = ReleaseFamily.compare(TaczRelease.version(), ShippedPaintings.SINCE) < 0;
            checks.check("the mod's own painted finishes are there", paintings.isEmpty() == before, paintings.size()
                    + " on TaCZ " + TaczRelease.version());
            List<String> not = paintings.stream().map(ShippedPaintings.Entry::look).filter(l -> !all.read(l)).toList();
            Set<String> readers = all.takeReaders();
            if (!before) {
                checks.check("they were read ahead, and not on the render thread", not.isEmpty() && onlyOthers(readers),
                        "read on " + readers + (not.isEmpty() ? "" : ", not read: " + not));
            }
        } else {
            ShippedPaintings.Entry e = paintings.get(k - 1);
            Finish held = FinishTextures.finishOf(mc.player.getMainHandItem(), Holder.NONE);
            Frames.Stretch took = frames.end();
            Set<String> readers = all.takeReaders();
            int as = held == null ? 0 : FinishTextures.instance().madeAs(held.id());
            SwapLog log = SwapLog.RENDER;
            TaczSpray.LOG.info("[swaps] first {} in hand: {}; plain {} frames", e.look(), took,
                    log.size() == 0 ? -1 : log.plainFrames(log.size() - 1));
            boolean there = held != null && held.look().equals(e.look()) && as > paintingMade;
            checks.check(e.look() + " first in hand: painted", there, there ? "made" : (held == null ? "nothing"
                    : held.id()) + " in hand, made as " + as + ", before it " + paintingMade);
            checks.check(e.look() + " first in hand: no frame over " + (int) LONGEST_MS + " ms",
                    there && took.within(LONGEST_MS, STEP), took);
            checks.check(e.look() + " first in hand: its pictures read, not on the render thread", all.read(e.look())
                    && onlyOthers(readers), "asked for on " + readers);
        }
        if (k == paintings.size()) {
            checks.summary();
            TaczSpray.LOG.info("[swaps] done");
            mc.stop();
            return;
        }
        ShippedPaintings.Entry e = paintings.get(k);
        ItemStack gun = DevGuns.make(e.gun());
        FinishTag.write(FinishTables.current().roll(e.gun(), FinishTable.Pool.of(e.look()), () -> 0.5).orElseThrow(),
                gun);
        all.forget(e.look());
        paintingMade = FinishTextures.instance().madeCount();
        frames.begin(System.nanoTime());
        give(mc, gun);
    }

    /** Composing in line, the render thread is where everything is read, as it is meant to be. */
    private static boolean onlyOthers(Set<String> readers) {
        return FinishTextures.instance().composesInLine() || !readers.isEmpty()
                && !readers.contains(Thread.currentThread().getName());
    }

    /** Slots 1 to 6 painted guns, 7 a gun whose finish does not exist, 8 a stick, all else empty; slot 9 selected. */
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
        // all of it: a painted gun left in the other hand by an earlier check is made ready too
        inv.clearContent();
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
            other.getInventory().setItem(0, ofCrowd(mc, guns[k % 6], 100 + k));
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
    private void changeCrowd(Minecraft mc, int time) {
        for (int k = 0; k < CROWD; k++) {
            crowd.get(k).getInventory().setItem(0, ofCrowd(mc, guns[(k + time) % 6], 100 + 100 * time + k));
        }
    }

    /** Never the finish of a gun that is only asked about ({@link #never}, {@link #left}): it would be made for them. */
    private ItemStack ofCrowd(Minecraft mc, String gun, int number) {
        for (int k = 0; k < 100; k++) {
            ItemStack stack = painted(gun, number + 1000 * k);
            if (!idOf(mc, stack).equals(idOf(mc, never)) && !idOf(mc, stack).equals(idOf(mc, left))) {
                return stack;
            }
        }
        throw new IllegalStateException("no other finish for " + gun);
    }

    /** This gun with a finish not made so far, nor on anyone of the crowd. */
    private ItemStack unmade(Minecraft mc, String gun) {
        for (int number = 1; number < 200; number++) {
            ItemStack stack = painted(gun, number);
            String id = idOf(mc, stack);
            if (FinishTextures.instance().madeAs(id) == 0
                    && (never == null || !id.equals(idOf(mc, never)))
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

    /** What is said of guns that are only described: known of each by now, the hotbar carried a while. */
    private void states(Minecraft mc) {
        Holder own = Holder.own(mc.player.getUUID());
        FinishTextures textures = FinishTextures.instance();
        boolean inLine = textures.composesInLine();
        for (int k = 0; k < 6; k++) {
            LookState s = textures.state(mc.player.getInventory().getItem(k), own);
            // in line nothing is made before it is drawn, nor asked for
            checks.check("said of the painted gun in slot " + (k + 1), s == LookState.READY || inLine
                    && s == LookState.IDLE, s.toString());
        }
        checks.check("said of a gun without a finish", textures.state(DevGuns.make(guns[0]), own) == LookState.NONE,
                textures.state(DevGuns.make(guns[0]), own).toString());
        LookState broken = textures.state(mc.player.getInventory().getItem(6), own);
        checks.check("said of a finish that cannot be drawn", broken == LookState.UNSUPPORTED || inLine
                && broken == LookState.IDLE, broken.toString());
    }

    /**
     * Started with a shader pack on that draws with specular maps: turned off, then, with nothing made before left, on
     * again. The carried guns are made for it each time, though but one of them is drawn and none taken in hand.
     */
    private void switchShaders(Minecraft mc, int time) {
        if (time == 1 || time == 3) {
            Holder own = Holder.own(mc.player.getUUID());
            boolean on = time == 3;
            checks.check("the shader pack was turned " + (on ? "on" : "off"), Shaders.wantMaps() == on, "it was not");
            StringBuilder not = new StringBuilder();
            for (int k = 0; k < 6; k++) {
                LookState s = FinishTextures.instance().state(mc.player.getInventory().getItem(k), own);
                if (s != LookState.READY) {
                    not.append(" slot ").append(k + 1).append(' ').append(s);
                }
            }
            checks.check("carried guns made anew with the shader pack " + (on ? "on" : "off"), not.isEmpty(),
                    not.toString());
        }
        switch (time) {
            case 0 -> ComposeLife.Iris.shaders(false);
            case 1 -> FinishTextures.instance().forget();
            case 2 -> ComposeLife.Iris.shaders(true);
            default -> {
            }
        }
    }

    /** What was said of the gun given with a finish never made, and of the one nobody ever carried. */
    private void saidOf() {
        boolean inLine = FinishTextures.instance().composesInLine();
        checks.check(NEW + ": said to be prepared, then ready", said.equals(inLine
                ? List.of(LookState.IDLE, LookState.READY)
                : List.of(LookState.IDLE, LookState.PREPARING, LookState.READY)), said.toString());
        int made = FinishTextures.instance().madeAs(finishId(never));
        checks.check("asking about a gun has nothing made for it", neverMoved == null && made == 0,
                finishId(never) + ": " + neverMoved + ", made as " + made);
        checks.check("asking about a gun whose texture was let go of does not have it made again", letGo
                && saidLeft.equals(List.of(LookState.IDLE))
                && FinishTextures.instance().madeAs(finishId(left)) == leftAs, saidLeft.toString());
    }

    private static String finishId(ItemStack gun) {
        return FinishTextures.finishOf(gun, Holder.NONE).id();
    }

    private void verifyCrowd() {
        saidOf();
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
        if (never != null && mc.player != null && neverMoved == null) {
            LookState now = FinishTextures.instance().state(never, Holder.NONE);
            neverMoved = now == LookState.IDLE ? null : now + " in step " + (ticks - SETTLE) / STEP;
        }
        if (leftAs > 0 && mc.player != null) {
            LookState now = FinishTextures.instance().state(left, Holder.NONE);
            if (saidLeft.isEmpty() || saidLeft.get(saidLeft.size() - 1) != now) {
                saidLeft.add(now);
            }
        }
        if (watched != null && mc.player != null) {
            LookState now = FinishTextures.instance().state(watched, Holder.own(mc.player.getUUID()));
            if (said.isEmpty() || said.get(said.size() - 1) != now) {
                said.add(now);
            }
            if (now == LookState.READY) {
                watched = null;
            }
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

    /** Whether its paint was made before, or could have been in time, and how its making went. */
    private static String inTime(SwapLog log, int k) {
        Making m = log.making(k);
        if (m == null || log.shownAt(k) < 0) {
            return "its paint " + (m == null ? "was not made" : "was made") + (log.shownAt(k) < 0 ? ", not shown" : "");
        }
        return (log.ahead(k) ? "composed before" : log.putOff(k) ? "put off" : log.could(k) ? "in time"
                : "not in time") + (log.missed(k) ? ", missed (" + log.waitedFor(k) + ")" : "") + ": "
                + (log.couldAt(k) < 0 ? "no telling when it could be made" : "it could be made "
                + (log.couldAt(k) - log.shownAt(k)) / 1_000_000 + " ms from when it was shown") + ", "
                + m.work() / 1_000_000 + " ms of work, made " + log.lateBy(k) + " frames later than that";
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
            TaczSpray.LOG.info("[swaps] {} {} {} {} known->shown {} ms, plain {} frames, {} ms, made in {} units; {}", k,
                    log.kind(k), log.outcome(k), log.gun(k),
                    shown ? (log.shownAt(k) - log.knownAt(k)) / 1_000_000 : -1, log.plainFrames(k),
                    shown ? (log.doneAt(k) - log.shownAt(k)) / 1_000_000 : -1, units, inTime(log, k));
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
        if (!FinishTextures.instance().composesInLine()) {
            int could = 0;
            int missed = 0;
            int unmade = 0;
            for (int k = from; k < log.size(); k++) {
                could += log.could(k) ? 1 : 0;
                missed += log.missed(k) ? 1 : 0;
                unmade += log.unmade(k) ? 1 : 0;
            }
            checks.check("none was shown and never painted", unmade == 0, unmade + " were");
            checks.check("what could be painted at once was", could > 0 && missed == 0, missed + " of " + could
                    + " were not");
        }
        for (int i = 0; i < Math.min(got, expected.size()); i++) {
            Expected e = expected.get(i);
            int k = from + i;
            boolean kind = e.kind() == null || e.kind() == log.kind(k);
            boolean outcome = e.outcome() == null || e.outcome() == log.outcome(k);
            checks.check(e.step(), kind && outcome, log.kind(k) + " " + log.outcome(k) + ", expected "
                    + (e.kind() == null ? "any" : e.kind()) + " " + (e.outcome() == null ? "any" : e.outcome()));
            if (AHEAD.contains(e.step()) && !FinishTextures.instance().composesInLine()) {
                checks.check(e.step() + ": composed before", log.ahead(k), inTime(log, k));
            }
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
