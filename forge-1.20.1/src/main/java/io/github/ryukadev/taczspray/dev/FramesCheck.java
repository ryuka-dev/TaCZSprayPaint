package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.ShippedPaintings;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.client.DrawsGuns;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.FinishesScreen;
import io.github.ryukadev.taczspray.client.GunTextures;
import io.github.ryukadev.taczspray.client.HeldKeys;
import io.github.ryukadev.taczspray.client.UnlockResultScreen;
import io.github.ryukadev.taczspray.client.perf.Frames;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.ui.Approved;
import io.github.ryukadev.taczspray.client.ui.Node;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.glfw.GLFW;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the screens of unlock mode cost, off unless the game is started with {@code -Dtaczspray.dev.screenFrames=<name>}
 * ({@code selftest.sh <version> screenframes}, once with the regions kept and once with {@code REGION_CACHE=cold}):
 * <ul>
 * <li>each page the first time it is opened, a hundred cells previewed one after another, the pages turned, the screen
 * closed, and what draws give shown: no frame over {@value #MOST_MS} ms, whatever it was;
 * <li>nobody touching it, {@value #STILL} frames of each page: nothing worked out again, nothing laid out again;
 * <li>of every frame: one gun drawn at the most and {@value ScreenCounts#TEXTURES} textures made, nothing composed on
 * the render thread, no hand-painted finish read there;
 * <li>the gun in the hand has its paint in the very first frame after the screen is closed;
 * <li>what each page itself takes of a frame, nobody touching it: no more than the game's own inventory of creative
 * mode takes in the same place, {@value #PAIRS} stretches of each taken in turn.
 * </ul>
 * What a frame takes against a screen with nothing but the same gun is told too, and judged by nothing.
 * With no limit on the frames a second, or what a frame costs would be hidden. Not part of the mod's behaviour.
 *
 * <p>TaCZ builds a gun's models the first time it is carried or drawn, on a thread of its own. To tell its share from
 * the screens', {@code <name>} {@code alone} does only this: the guns of the hand-painted finishes carried for the first
 * time, with no screen open and nothing painted; then the ten draws that show those guns, their models built by then.
 */
public final class FramesCheck extends ScreenScript {
    public static final String PROPERTY = "taczspray.dev.screenFrames";
    private static final String ALONE = "alone";
    private static final double MOST_MS = 50;
    /** Frames after something was opened, turned or closed. */
    private static final int FIRST = 60;
    /** ... and ticks: without a limit, so many frames are soon over, and the pictures come after them. */
    private static final int FIRST_TICKS = 20;
    private static final int STILL = 600;
    private static final int CELLS = 100;
    private static final int PAIRS = 3;

    private final Frames frames = new Frames(60_000);
    /** What drawing the open screen took of each frame: its clock only runs meanwhile. */
    private final Frames own = new Frames(60_000);
    private long ownClock;
    private long drawingSince;
    private long guns = -1;
    private long textures;
    private long mostGuns;
    private long mostTextures;
    /** What the first frame drawn after the screen closed had in the hand; null until it was drawn. */
    private String firstInHand;
    private boolean closing;

    private FramesCheck() {
        super("screenframes", 25);
    }

    public static boolean enabled() {
        return !System.getProperty(PROPERTY, "").isEmpty();
    }

    public static void begin() {
        FramesCheck check = new FramesCheck();
        check.listen();
        check.start();
    }

    private void listen() {
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Render.Pre e) -> drawingSince = System.nanoTime());
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Render.Post e) -> {
            ownClock += System.nanoTime() - drawingSince;
            own.frame(ownClock);
        });
    }

    @Override
    protected void frameStarts(long now) {
        frames.frame(now);
        long g = ScreenCounts.guns();
        long t = ScreenCounts.textures();
        if (guns >= 0) {
            mostGuns = Math.max(mostGuns, g - guns);
            mostTextures = Math.max(mostTextures, t - textures);
        }
        guns = g;
        textures = t;
    }

    @Override
    protected void frameDrawn() {
        if (closing && mc.screen == null) {
            closing = false;
            GunTextures.Seen seen = GunTextures.seen();
            firstInHand = seen == null ? "not drawn" : seen.drawn() ? "painted" : seen.toString();
        }
    }

    @Override
    protected void check() throws Exception {
        if (!unlockMode()) {
            return;
        }
        String render = on(() -> Thread.currentThread().getName());
        int limit = mc.options.framerateLimit().get();
        boolean vsync = mc.options.enableVsync().get();
        HeldKeys.source(keys::isDown);
        try {
            act(() -> {
                DevWindow.size(960, 540, 2);
                // in a corner, where nothing is
                mouse.move(0, 0);
                mc.options.framerateLimit().set(260);
                mc.options.enableVsync().set(false);
            });
            if (System.getProperty(PROPERTY).equals(ALONE)) {
                alone();
                return;
            }
            Approved.Server pictures = approved();
            Approved first = pictures.picture("01");
            var uuid = on(() -> mc.player.getUUID());
            player(r -> first.before(uuid).withBalance(Wallet.CREDITS, 9000), first.carried(), Map.of());
            log("regions {}", System.getProperty(PROPERTY));
            if (!System.getProperty(PROPERTY).equals("cold")) {
                checks.check("what is carried is painted to begin with", pictures(), "still waited for");
            }
            act(() -> {
                mc.getToasts().clear();
                Paintings.shipped().takeReaders();
            });
            long inLine = on(() -> Meter.RENDER.count(Meter.Seg.READ_IN_LINE));

            stretch("the screen opened for the first time", FIRST, () -> act(() -> keys.press(GLFW.GLFW_KEY_U)));
            act(this::shown);
            stretch("the guns for the first time", FIRST, this::turn);
            stretch("the draws for the first time", FIRST, this::turn);
            act(this::turned);
            stretch("the pages turned", FIRST, () -> {
                for (int k = 0; k < 12; k++) {
                    turn();
                    ticks(4);
                }
            });
            ticks(10);
            cells(first.carried());
            still();
            closed();
            results();
            againstTheGames();
            against();

            checks.check("no frame draws more than one gun in the screen", mostGuns == 1, mostGuns);
            checks.check("no frame makes more than " + ScreenCounts.TEXTURES + " textures", mostTextures >= 1
                    && mostTextures <= ScreenCounts.TEXTURES, mostTextures);
            checks.check("nothing is composed on the render thread", on(() -> !FinishTextures.instance().composesInLine()
                    && Meter.RENDER.count(Meter.Seg.READ_IN_LINE) == inLine), "");
            Set<String> readers = on(() -> Paintings.shipped().takeReaders());
            checks.check("no hand-painted finish is read on the render thread", !readers.contains(render), readers);
        } finally {
            HeldKeys.source(null);
            act(() -> {
                keys.releaseAll();
                mc.options.framerateLimit().set(limit);
                mc.options.enableVsync().set(vsync);
            });
        }
    }

    private void alone() throws Exception {
        List<String> guns = Paintings.shipped().entries().stream().map(ShippedPaintings.Entry::gun).distinct().toList();
        var uuid = on(() -> mc.player.getUUID());
        UnlockRecord none = UnlockRecord.empty(uuid).withBalance(Wallet.CREDITS, 9000);
        player(r -> none, List.of(), Map.of());
        ticks(100);
        stretch("nothing carried", FIRST, () -> ticks(60));
        stretch(guns.size() + " guns carried for the first time, no screen, no paint", FIRST, () -> {
            player(r -> none, guns, Map.of());
            ticks(100);
        });
        ticks(60);
        paintedTen();
    }

    private interface Doing {
        void run() throws Exception;
    }

    /** The frames from before something is done on: so many after it at the least, and a second's ticks. */
    private void stretch(String what, int least, Doing doing) throws Exception {
        Frames.Stretch s = taken(least, doing);
        log("{}: {}", what, s);
        checks.check(what + ": no frame over " + (int) MOST_MS + " ms", s.within(MOST_MS, least), s);
    }

    private Frames.Stretch taken(int least, Doing doing) throws Exception {
        act(() -> {
            frames.begin(System.nanoTime());
            ownClock = 0;
            own.begin(0);
        });
        doing.run();
        int done = on(frames::taken);
        ticks(FIRST_TICKS);
        until(() -> frames.taken() >= done + least, 600);
        return on(frames::end);
    }

    /** Ctrl and Tab: the next page. */
    private void turn() throws Exception {
        act(() -> keys.press(GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_LEFT_CONTROL));
    }

    /** Whether the page open last is still to be told from the first: the draws, that is. */
    private void turned() {
        if (shown().scene().node("draw:ten") == null) {
            throw new IllegalStateException("the keys do not turn the pages");
        }
    }

    /** Each cell gone to and previewed, one a tick; the guns carried one after another until there were enough. */
    private void cells(List<String> guns) throws Exception {
        turn();
        ticks(10);
        int[] done = {0};
        stretch(CELLS + " cells previewed one after another", FIRST, () -> {
            for (String gun : guns) {
                if (done[0] > 0) {
                    focus("tab:guns");
                    act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
                    focus("gun:" + gun);
                    act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
                    focus("tab:looks");
                    act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
                }
                List<String> cells = on(() -> shown().scene().nodes().stream().filter(n -> n.role() == Node.Role.CELL
                        && n.key().startsWith("look:")).map(Node::key).toList());
                for (String cell : cells) {
                    if (done[0] == CELLS) {
                        return;
                    }
                    focus(cell);
                    act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
                    done[0]++;
                }
            }
        });
        checks.check("so many cells there were", done[0] == CELLS, done[0]);
    }

    private void still() throws Exception {
        act(() -> keys.press(GLFW.GLFW_KEY_ESCAPE));
        for (String page : List.of("looks", "guns", "draws")) {
            checks.check(page + ": every picture comes", pictures(), "still waited for");
            ticks(10);
            long explained = on(ScreenCounts::explained);
            long laidOut = on(ScreenCounts::laidOut);
            Frames.Stretch s = taken(STILL, () -> ticks(20));
            long e = on(ScreenCounts::explained) - explained;
            long l = on(ScreenCounts::laidOut) - laidOut;
            log("{} untouched: {}; the screen itself {}", page, s, on(own::end));
            checks.check(page + ", nobody touching it for " + STILL + " frames: nothing worked out or laid out again",
                    s.count() >= STILL && e == 0 && l == 0, s.count() + " frames, worked out " + e + ", laid out " + l);
            turn();
            ticks(10);
        }
    }

    private void closed() throws Exception {
        act(() -> {
            GunTextures.note(true);
            firstInHand = null;
        });
        ticks(2);
        stretch("the screen closed", FIRST, () -> act(() -> {
            // what is noted from here on is the next frame's
            GunTextures.note(true);
            closing = true;
            keys.press(GLFW.GLFW_KEY_U);
        }));
        String first = on(() -> firstInHand);
        checks.check("the gun in the hand has its paint in the first frame after", "painted".equals(first), first);
        act(() -> GunTextures.note(false));
    }

    /** What draws give: one by its reel; ten turned over one after another, and each of them looked at. */
    private void results() throws Exception {
        result("one", UnlockPool.PLAIN, false);
        result("ten", UnlockPool.PLAIN, true);
        paintedTen();
    }

    private void paintedTen() throws Exception {
        List<String> painted = Paintings.shipped().entries().stream().map(ShippedPaintings.Entry::look).toList();
        if (painted.isEmpty()) {
            log("this TaCZ has none of the mod's own painted finishes");
            return;
        }
        // each made for a gun of its own, which was not on a screen before: the most there is to load for ten
        String pool = series("painted", painted, 0, 0, 0, 0, 1);
        reloaded();
        result("ten painted by hand", pool, true);
    }

    /**
     * The server's reload, which only this check needs, has TaCZ make the models other mods may take of its own packs'
     * guns, and those of the guns carried, anew: some gigabytes in a few seconds. Waits a time well past that, then until
     * the collector has been over what it left twice, or the stretch that comes next would be charged with the copying.
     * The guns drawn in it that are not carried have the models TaCZ draws them by still to be built.
     */
    private void reloaded() throws Exception {
        ticks(100);
        long before = collections();
        if (!until(() -> collections() >= before + 2, 1200)) {
            throw new IllegalStateException("the collector has not run twice in a minute");
        }
    }

    /** Of the young generation, where a collector tells them apart: those copy what is new, a mark's pauses do not. */
    private static long collections() {
        var all = ManagementFactory.getGarbageCollectorMXBeans();
        var young = all.stream().filter(g -> g.getName().contains("Young")).toList();
        return (young.isEmpty() ? all : young).stream().mapToLong(g -> g.getCollectionCount()).sum();
    }

    private void result(String what, String pool, boolean ten) throws Exception {
        act(() -> mc.setScreen(null));
        open();
        click("tab:draw");
        click("pool:" + pool);
        stretch(what + " drawn, up to what it was", FIRST, () -> {
            click(ten ? "draw:ten" : "draw:one");
            if (!until(() -> mc.screen instanceof UnlockResultScreen r && r.state() != null, REEL)) {
                throw new IllegalStateException("what was drawn is never told: open is " + on(() -> mc.screen));
            }
        });
        if (ten) {
            stretch(what + ", each looked at", FIRST, () -> {
                for (int k = 0; k < 10; k++) {
                    String pull = "pull:" + k;
                    act(() -> click(((UnlockResultScreen) mc.screen).scene().node(pull), 0));
                    ticks(4);
                }
            });
        }
        stretch(what + ", closed", FIRST, () -> act(() -> keys.press(GLFW.GLFW_KEY_ESCAPE)));
        checks.check(what + ": closed", on(() -> !(mc.screen instanceof UnlockResultScreen)), "it is open still");
    }

    /** Nothing but the gun the screen shows, as the screen draws it. */
    private static final class Bare extends Screen implements DrawsGuns {
        private final FinishesScreen of;
        private final Op.Gun gun;

        Bare(FinishesScreen of) {
            super(Component.empty());
            this.of = of;
            this.gun = (Op.Gun) of.scene().under().stream().filter(Op.Gun.class::isInstance).findFirst().orElseThrow();
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            of.gun(g, gun);
        }
    }

    /**
     * Each page against a full screen of the game's own, with nobody touching either: only what drawing the screen takes,
     * as the world behind them is the same. They are taken in turn, and the first round is for the game to warm up on.
     */
    private void againstTheGames() throws Exception {
        List<String> pages = List.of("tab:looks", "tab:guns", "tab:draw");
        List<Frames.Stretch> games = new ArrayList<>();
        Map<String, List<Frames.Stretch>> ours = new LinkedHashMap<>();
        for (int k = 0; k <= PAIRS; k++) {
            boolean counts = k > 0;
            act(() -> mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(),
                    false)));
            // it turns itself into the survival one where the player is not in creative mode
            Frames.Stretch game = ofItself("the game's", CreativeModeInventoryScreen.class);
            if (counts) {
                games.add(game);
            }
            act(() -> mc.setScreen(null));
            open();
            for (String page : pages) {
                click(page);
                act(() -> mouse.move(0, 0));
                checks.check(page + ": every picture is there before it is compared", pictures(), "still waited for");
                Frames.Stretch own = ofItself(page, FinishesScreen.class);
                if (counts) {
                    ours.computeIfAbsent(page, p -> new ArrayList<>()).add(own);
                }
            }
            act(() -> mc.setScreen(null));
        }
        double most = Frames.middle(games);
        ours.forEach((page, all) -> {
            String what = String.format(Locale.ROOT, "%.3f ms against %.3f", Frames.middle(all), most);
            log("{} itself, the middle of {}: {}", page, all.size(), what);
            checks.check(page + " takes no more of a frame than the game's creative inventory", all.size() == PAIRS
                    && Frames.middle(all) <= most, what);
        });
    }

    /** What the open screen itself takes of each frame; it is to be that one from the first to the last. */
    private Frames.Stretch ofItself(String what, Class<? extends Screen> is) throws Exception {
        ticks(40);
        Screen before = on(() -> mc.screen);
        taken(STILL, () -> ticks(20));
        Frames.Stretch s = on(own::end);
        log("{} untouched, itself {}", what, s);
        if (!is.isInstance(before) || on(() -> mc.screen) != before) {
            throw new IllegalStateException("open was " + before + ", then " + on(() -> mc.screen) + ", not a "
                    + is.getSimpleName());
        }
        return s;
    }

    private void against() throws Exception {
        // back from what was drawn the screen is open, which the key would close, and at the draws
        act(() -> mc.setScreen(null));
        open();
        click("tab:looks");
        ticks(10);
        FinishesScreen screen = on(this::shown);
        checks.check("before it is compared every picture is there", pictures(), "still waited for");
        List<Frames.Stretch> with = new ArrayList<>();
        List<Frames.Stretch> without = new ArrayList<>();
        for (int k = 0; k < PAIRS; k++) {
            act(() -> mc.setScreen(new Bare(screen)));
            ticks(40);
            without.add(taken(STILL, () -> ticks(20)));
            log("the gun alone, {}: {}", k + 1, without.get(k));
            act(() -> mc.setScreen(screen));
            ticks(40);
            with.add(taken(STILL, () -> ticks(20)));
            log("the screen, {}: {}; the screen itself {}", k + 1, with.get(k), on(own::end));
        }
        for (Frames.Against a : Frames.against(with, without)) {
            log("for scale, the screen against the gun alone: {}", a);
        }
        act(() -> mc.setScreen(null));
    }
}
