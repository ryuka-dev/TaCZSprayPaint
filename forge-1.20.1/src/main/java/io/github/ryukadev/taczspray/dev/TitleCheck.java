package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.perf.PerfText;
import io.github.ryukadev.taczspray.client.region.AheadGate;
import io.github.ryukadev.taczspray.client.region.HeapWatch;
import io.github.ryukadev.taczspray.client.region.RegionService.AheadStats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.util.Locale;

/**
 * Times what working regions out on the title screen costs the world opened after it; off unless the game is started
 * with {@code -Dtaczspray.titlecheck=<seconds>} and {@code -Dtaczspray.titlecheck.world=<save>}: stays on the title
 * screen so long, opens the world as the list of worlds does, and logs how long it took until the world was drawn, how
 * long the work took to stand still once the title screen was left, and how much was done after it did, which is to be
 * nothing. With {@code -Dtaczspray.titlecheck.half=true} the world is opened while a region is being worked out, up to
 * a minute later; on a computer with few processors none is half way in the world. Then the game closes. Not part of the mod's behaviour.
 */
public final class TitleCheck {
    private static final String PROPERTY = "taczspray.titlecheck";
    /** What to wait for a region to be half way, once the time is up. */
    private static final long HALF_NANOS = 60_000_000_000L;
    /** Ticks in the world before the game closes: what stands still is looked at a while. */
    private static final int AFTER = 100;
    /** What standing still may take at most, on a fast computer. */
    private static final double MOST_MS = 50;

    private final long seconds = Long.getLong(PROPERTY, 0);
    private final String world = System.getProperty(PROPERTY + ".world", "");
    private final boolean half = Boolean.getBoolean(PROPERTY + ".half");
    private final HeapWatch heap = new HeapWatch();
    private long titleAt;
    private volatile long openedAt;
    private volatile long drawnAt;
    private boolean working;
    private int stops;
    private long made;
    private int ticks;
    /** When the work was first seen to stand still, and how much was done by then: the watching thread's. */
    private volatile long stillAt;
    private volatile long workThen;
    private long workDrawn;

    private TitleCheck() {
    }

    public static boolean enabled() {
        return Long.getLong(PROPERTY, 0) > 0;
    }

    public static void start() {
        TitleCheck c = new TitleCheck();
        if (c.world.isEmpty()) {
            throw new IllegalStateException("-D" + PROPERTY + ".world=<save> is missing");
        }
        MinecraftForge.EVENT_BUS.addListener(c::tick);
        MinecraftForge.EVENT_BUS.addListener(c::frame);
        log("{} s on the title screen, then \"{}\"{}", c.seconds, c.world, c.half ? ", with a region half way" : "");
    }

    private static void log(String message, Object... args) {
        TaczSpray.LOG.info("[titlecheck] " + message, args);
    }

    private void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (drawnAt != 0) {
            if (++ticks == AFTER) {
                report();
                mc.stop();
            }
            return;
        }
        if (openedAt != 0) {
            return;
        }
        long now = System.nanoTime();
        if (!(mc.screen instanceof TitleScreen) || mc.getOverlay() != null) {
            titleAt = 0;
            return;
        }
        if (titleAt == 0) {
            titleAt = now;
            log("on the title screen");
        }
        long over = now - titleAt - seconds * 1_000_000_000L;
        AheadStats s = ClientRegions.aheadStats();
        working = s != null && s.working();
        if (over < 0 || half && !working && over < HALF_NANOS) {
            return;
        }
        log("before the world: {}", PerfText.ahead(s));
        stops = s == null ? 0 : s.stops();
        made = s == null ? 0 : s.made();
        openedAt = System.nanoTime();
        Thread watch = new Thread(this::watch, "taczspray-titlecheck");
        watch.setDaemon(true);
        watch.start();
        // as the list of worlds does before: loadLevel reads the world's data packs with the screen before still there
        mc.forceSetScreen(new GenericDirtMessageScreen(Component.translatable("selectWorld.data_read")));
        mc.createWorldOpenFlows().loadLevel(new TitleScreen(), world);
    }

    /** Beside the game, which ticks no more until the world is there. */
    private void watch() {
        while (stillAt == 0) {
            AheadStats s = ClientRegions.aheadStats();
            if (s == null || !s.working()) {
                workThen = s == null ? 0 : s.work();
                stillAt = System.nanoTime();
                return;
            }
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || openedAt == 0 || drawnAt != 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // the pause menu comes up by itself in a window without the focus
        if (mc.level != null && mc.player != null && mc.getOverlay() == null
                && (mc.screen == null || mc.screen instanceof PauseScreen)) {
            drawnAt = System.nanoTime();
            AheadStats s = ClientRegions.aheadStats();
            workDrawn = s == null ? 0 : s.work();
        }
    }

    private void report() {
        AheadStats s = ClientRegions.aheadStats();
        log("in the world: {}", PerfText.ahead(s));
        boolean stopped = s == null || s.stops() > stops;
        double longest = s == null ? 0 : s.stopMost() / 1e6;
        long after = workDrawn - workThen;
        // one that was only being written may be written to the end
        boolean gone = !working || !AheadGate.few(Runtime.getRuntime().availableProcessors())
                || s != null && s.threads() == 0 && (s.dropped() > 0 || s.made() > made);
        boolean right = stillAt != 0 && after == 0 && (!working || stopped && longest <= MOST_MS) && gone;
        log("{}", String.format(Locale.ROOT, "%s: world_ms=%.0f half_way=%s seen_still_ms=%.1f longest_stop_ms=%.1f "
                        + "work_after=%d dropped=%d made=%d kept=%d heap_mb=%d", right ? "PASS" : "FAIL",
                (drawnAt - openedAt) / 1e6, working, (stillAt - openedAt) / 1e6, longest, after,
                s == null ? 0 : s.dropped(), s == null ? 0 : s.made(), s == null ? 0 : s.kept(),
                heap.afterCollection() >> 20));
    }
}
