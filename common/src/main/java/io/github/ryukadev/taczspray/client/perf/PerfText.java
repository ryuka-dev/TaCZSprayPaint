package io.github.ryukadev.taczspray.client.perf;

import io.github.ryukadev.taczspray.client.region.BakedRegions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * The lines {@code /taczspray perf} shows, in English only: they are pasted into reports and read by scripts, and the
 * documentation explains each. At most nine of the meter's, then the regions' and what is under way.
 */
public final class PerfText {
    /**
     * JVM options shown by name, never by their whole text: values that are paths (heap dumps, logs, recordings) and
     * {@code -D} properties are left out.
     */
    private static final Set<String> FLAG_NAMES = Set.of("UseG1GC", "UseZGC", "ZGenerational", "UseShenandoahGC",
            "UseParallelGC", "UseSerialGC", "UseFMA", "UseLargePages", "AlwaysPreTouch", "UseStringDeduplication",
            "UnlockExperimentalVMOptions", "ActiveProcessorCount", "MaxGCPauseMillis", "ParallelGCThreads",
            "ConcGCThreads", "G1NewSizePercent", "G1ReservePercent", "G1HeapRegionSize", "G1MixedGCCountTarget",
            "MaxRAMPercentage", "InitialRAMPercentage", "MaxTenuringThreshold", "SoftRefLRUPolicyMSPerMB");

    private PerfText() {
    }

    /**
     * Of the JVM's options, those that say how it was set up, without anything that could be a path or a name:
     * {@code -Xmx}, {@code -Xms}, {@code -Xss} and {@code -Xmn} with their sizes, and {@code -XX:} options of a known
     * name whose value is a sign or a number.
     */
    public static String flags(List<String> arguments) {
        List<String> kept = new ArrayList<>();
        for (String a : arguments) {
            if (a.matches("-X(mx|ms|ss|mn)\\d+[kKmMgGtT]?")) {
                kept.add(a);
            } else if (a.matches("-XX:[+-]\\w+") && FLAG_NAMES.contains(a.substring(5))) {
                kept.add(a);
            } else if (a.matches("-XX:\\w+=\\d+[kKmMgG]?") && FLAG_NAMES.contains(a.substring(4, a.indexOf('=')))) {
                kept.add(a);
            }
        }
        return kept.isEmpty() ? "none" : String.join(" ", kept);
    }

    /**
     * What waits to be composed, and what is under way, now.
     *
     * @param reads       finishes waiting to be read
     * @param textures    textures waiting to be composed
     * @param handed      of either, handed to composing and not back
     * @param uploading   textures composed and not all uploaded
     * @param uploadBytes about how much those take
     */
    public record Queue(int reads, int textures, int handed, int uploading, long uploadBytes) {
    }

    /**
     * The composing's line: what is under way now, and of the player's own changes of gun those whose paint was made
     * before, those whose paint could have been there and was not ({@link SwapLog#missed}); of those shown plain, in
     * time or not, those whose paint was made more than a frame later than it could have been
     * ({@link SwapLog#lateBy}), and those whose paint was not made at all by the time they were closed
     * ({@link SwapLog#unmade}).
     */
    public static String underWay(Queue q, SwapLog swaps) {
        int n = 0;
        int ahead = 0;
        int could = 0;
        int missed = 0;
        int late = 0;
        int unmade = 0;
        int putOff = 0;
        for (int k = 0; k < swaps.size(); k++) {
            if (!swaps.judged(k)) {
                continue;
            }
            n++;
            ahead += swaps.ahead(k) ? 1 : 0;
            could += swaps.could(k) ? 1 : 0;
            missed += swaps.missed(k) ? 1 : 0;
            late += swaps.lateBy(k) > 1 ? 1 : 0;
            unmade += swaps.unmade(k) ? 1 : 0;
            putOff += swaps.putOff(k) ? 1 : 0;
        }
        return "under way: " + q.reads() + " finishes to read, " + q.textures() + " textures to compose, " + q.handed()
                + " handed over, " + q.uploading() + " to upload (" + (q.uploadBytes() >> 20) + " MB); swaps shown: "
                + n + ", " + ahead + " composed before, " + could + " could be painted at once, of those " + missed
                + " were not; " + late + " made to wait, " + unmade + " never painted, " + putOff
                + " put off for memory or a file";
    }

    /**
     * @param header     the mod's version and where it runs
     * @param machine    the computer: processor, threads, heap, Java, garbage collector, options
     * @param graphics   the graphics card, shader pack, frame limit
     * @param textures   the textures kept now
     * @param drawSeconds how long a gun takes to be drawn out (TaCZ's draw time), by gun id; NaN when unknown
     */
    /** The region service's line: what it read, found and generated, and what waits. */
    public static String regions(@javax.annotation.Nullable io.github.ryukadev.taczspray.client.region.RegionService.Stats s) {
        if (s == null) {
            return "regions: not started";
        }
        return "regions: " + s.known() + " asked for, " + s.waiting() + " waiting; read " + s.reads() + " ("
                + s.readsAgain() + " again after a reload, " + s.unread() + " not given by the resources), "
                + s.shipped() + " from " + BakedRegions.NAME + ", " + s.cached() + " from this computer's cache, "
                + s.generated() + " worked out, " + s.refused() + " refused, " + s.givenUp() + " given way";
    }

    /** The line of the regions a pack ships with: what the file is, or why it is not used. */
    public static String baked(@javax.annotation.Nullable BakedRegions.State s) {
        if (s == null || s.about() == null && s.unused() == null) {
            return BakedRegions.NAME + ": none";
        }
        if (s.unused() != null) {
            return BakedRegions.NAME + ": not used: " + s.unused();
        }
        return BakedRegions.NAME + ": " + s.entries() + " entries, " + (s.bytes() + (1 << 19) >> 20) + " MB, "
                + s.about() + "; " + s.bad() + " do not read, " + s.refused() + " refusals used";
    }

    /** The line of what the region service did before anything asked for it, and how quickly it stood still. */
    public static String ahead(
            @javax.annotation.Nullable io.github.ryukadev.taczspray.client.region.RegionService.AheadStats s) {
        if (s == null) {
            return "worked out ahead: nothing";
        }
        String now = s.working() ? "working" : s.threads() > 0 ? "standing still" : "idle";
        return "worked out ahead: " + now + " (gate " + s.gate().name().toLowerCase(Locale.ROOT) + "), " + s.guns()
                + " guns, " + s.toLook() + " to look at, " + s.toMake() + " regions to work out; " + s.kept()
                + " found on disk, " + s.made() + " worked out, " + s.refused() + " refused, " + s.dropped()
                + " given up (" + s.skipped() + " for good)" + (s.full() ? ", disk share used up" : "") + "; stopped "
                + s.stops() + " times, median " + f1(s.stopMid() / 1e6) + " ms, longest " + f1(s.stopMost() / 1e6)
                + " ms; work " + s.work() + (s.rounds() == 0 ? "" : "; " + s.rounds() + " rounds")
                + (s.titleOnly() ? "; on the title screen only, as this computer has few processors" : "")
                + (s.halted() == null ? "" : "; no more in this game: " + s.halted());
    }

    public static List<String> lines(Meter m, SwapLog swaps, SwapLog others, String header, String machine,
                                     String graphics, String textures, ToDoubleFunction<String> drawSeconds,
                                     long now) {
        List<String> out = new ArrayList<>();
        double seconds = (now - m.since()) / 1e9;
        out.add(header + "; counting for " + f1(seconds) + " s, " + m.frames() + " frames");
        out.add("machine: " + machine);
        out.add("graphics: " + graphics);
        out.add("textures: " + textures + "; painted guns drawn plain: " + m.waits(Meter.Wait.COMPOSING)
                + " times being composed, " + m.waits(Meter.Wait.GAP) + " waiting their turn, "
                + m.waits(Meter.Wait.BUDGET) + " waiting for memory, " + m.waits(Meter.Wait.FAILED)
                + " with a finish that cannot be drawn, " + m.waits(Meter.Wait.PENDING) + " waiting for their region");
        // on the render thread: textures made the game's (composed there too only in line); composing's own thread
        // is the line after
        out.add("made textures: " + m.count(Meter.Seg.COMPOSE) + ", mean " + mean(m, Meter.Seg.COMPOSE) + " ms, max "
                + ms(m.mostNanos(Meter.Seg.COMPOSE)) + " ms; mean ms: read " + mean(m, Meter.Seg.READ) + ", prepare "
                + mean(m, Meter.Seg.PREPARE) + ", draw up " + mean(m, Meter.Seg.DRAW_UP) + ", paint "
                + mean(m, Meter.Seg.PAINT) + ", image " + mean(m, Meter.Seg.IMAGE) + ", upload "
                + mean(m, Meter.Seg.UPLOAD) + ", extras " + mean(m, Meter.Seg.EXTRAS)
                + (m.count(Meter.Seg.SPECULAR) == 0 ? "" : ", specular map " + mean(m, Meter.Seg.SPECULAR)) + "; dropped "
                + m.count(Meter.Seg.DROPPED) + "; units before the last " + m.count(Meter.Seg.UNIT) + ", mean "
                + mean(m, Meter.Seg.UNIT) + " ms, max " + ms(m.mostNanos(Meter.Seg.UNIT)) + " ms"
                + (m.count(Meter.Seg.READ_IN_LINE) == 0 ? "" : "; read in line " + m.count(Meter.Seg.READ_IN_LINE)
                + ", mean " + mean(m, Meter.Seg.READ_IN_LINE) + " ms"));
        if (m == Meter.RENDER) {
            Meter e = Meter.ELSEWHERE;
            out.add("composing thread: composed " + e.count(Meter.Seg.COMPOSE) + ", mean " + mean(e, Meter.Seg.COMPOSE)
                    + " ms, max " + ms(e.mostNanos(Meter.Seg.COMPOSE)) + " ms; mean ms: read " + mean(e, Meter.Seg.READ)
                    + ", prepare " + mean(e, Meter.Seg.PREPARE) + ", draw up " + mean(e, Meter.Seg.DRAW_UP)
                    + ", paint " + mean(e, Meter.Seg.PAINT) + ", image " + mean(e, Meter.Seg.IMAGE)
                    + ", specular map " + mean(e, Meter.Seg.SPECULAR) + "; dropped "
                    + e.count(Meter.Seg.DROPPED) + ", mean " + mean(e, Meter.Seg.DROPPED) + " ms");
        }
        out.add("moving: " + m.count(Meter.Seg.REPAINT) + " repaints (" + perSecond(m.count(Meter.Seg.REPAINT), seconds)
                + "/s), mean " + mean(m, Meter.Seg.REPAINT) + " ms; " + m.count(Meter.Seg.REPAINT_UPLOAD)
                + " uploads, mean " + mean(m, Meter.Seg.REPAINT_UPLOAD) + " ms; shader maps handed over: "
                + m.count(Meter.Seg.PBR) + ", max " + ms(m.mostNanos(Meter.Seg.PBR)) + " ms, normal maps read: "
                + m.count(Meter.Seg.NORMAL) + ", max " + ms(m.mostNanos(Meter.Seg.NORMAL)) + " ms");
        if (m.count(Meter.Seg.TURN) > 0) {
            out.add("each frame's turn: mean " + mean(m, Meter.Seg.TURN) + " ms, max "
                    + ms(m.mostNanos(Meter.Seg.TURN)) + " ms");
        }
        if (m.sharedCount() > 0) {
            out.add("drawn from textures they share: " + m.sharedCount() + " of " + m.servedCount()
                    + "; copied into them in " + m.count(Meter.Seg.PAGE) + " ticks, mean "
                    + mean(m, Meter.Seg.PAGE) + " ms, max " + ms(m.mostNanos(Meter.Seg.PAGE)) + " ms");
        }
        long busy = m.busyFrames();
        out.add("render thread: timed work in " + busy + " of " + m.frames() + " frames, mean "
                + (busy == 0 ? "0" : ms(m.busyNanos() / busy)) + " ms, worst " + ms(m.worstFrameNanos())
                + " ms; frames over 2/5/16 ms: " + m.framesOver(2) + "/" + m.framesOver(5) + "/" + m.framesOver(16));
        out.add(swapLine(swaps, drawSeconds) + othersPart(others, drawSeconds));
        return out;
    }

    /**
     * The changes of gun in the player's own hand, by kind (W1 to W3; anything else in the log is not counted): how
     * many, and of those painted how soon.
     */
    static String swapLine(SwapLog swaps, ToDoubleFunction<String> drawSeconds) {
        int[][] grades = new int[SwapLog.Kind.values().length][3];
        int unsupported = 0;
        int other = 0;
        int[] plains = new int[swaps.size()];
        int counted = 0;
        int n = 0;
        for (int k = 0; k < swaps.size(); k++) {
            if (swaps.kind(k) == SwapLog.Kind.W4) {
                continue;
            }
            n++;
            SwapLog.Outcome o = swaps.outcome(k);
            int w = swaps.kind(k).ordinal();
            switch (o) {
                case PAINTED_AT_ONCE -> grades[w][0]++;
                case PAINTED_LATER, NEVER_PAINTED -> {
                    double draw = drawSeconds.applyAsDouble(swaps.gun(k));
                    boolean inDraw = o == SwapLog.Outcome.PAINTED_LATER && !Double.isNaN(draw)
                            && swaps.doneAt(k) - swaps.shownAt(k) <= draw * 1e9;
                    grades[w][inDraw ? 1 : 2]++;
                }
                case UNSUPPORTED -> unsupported++;
                default -> other++;
            }
            if (o == SwapLog.Outcome.PAINTED_AT_ONCE || o == SwapLog.Outcome.PAINTED_LATER
                    || o == SwapLog.Outcome.NEVER_PAINTED) {
                plains[counted++] = swaps.plainFrames(k);
            }
        }
        StringBuilder s = new StringBuilder("swaps (last " + n + "): ");
        for (SwapLog.Kind w : new SwapLog.Kind[]{SwapLog.Kind.W1, SwapLog.Kind.W2, SwapLog.Kind.W3}) {
            int[] g = grades[w.ordinal()];
            s.append(w).append(' ').append(g[0]).append('/').append(g[1]).append('/').append(g[2]).append(" (A/B/C), ");
        }
        int[] sorted = Arrays.copyOf(plains, counted);
        Arrays.sort(sorted);
        s.append("plain frames median ").append(counted == 0 ? 0 : sorted[counted / 2]).append(" max ")
                .append(counted == 0 ? 0 : sorted[counted - 1]).append("; unsupported ").append(unsupported)
                .append(", not judged ").append(other);
        return s.toString();
    }

    /**
     * The changes of gun in others' main hands (W4): graded as the player's own, and those drawn beyond the player's
     * limit of guns on others apart.
     */
    static String othersPart(SwapLog others, ToDoubleFunction<String> drawSeconds) {
        int[] g = new int[3];
        int beyond = 0;
        int n = 0;
        for (int k = 0; k < others.size(); k++) {
            if (others.kind(k) != SwapLog.Kind.W4) {
                continue;
            }
            n++;
            SwapLog.Outcome o = others.outcome(k);
            switch (o) {
                case PAINTED_AT_ONCE -> g[0]++;
                case PAINTED_LATER, NEVER_PAINTED -> {
                    double draw = drawSeconds.applyAsDouble(others.gun(k));
                    boolean inDraw = o == SwapLog.Outcome.PAINTED_LATER && !Double.isNaN(draw)
                            && others.doneAt(k) - others.shownAt(k) <= draw * 1e9;
                    g[inDraw ? 1 : 2]++;
                }
                case BEYOND_LIMIT -> beyond++;
                default -> { }
            }
        }
        return "; others (last " + n + "): W4 " + g[0] + "/" + g[1] + "/" + g[2] + " (A/B/C), beyond the limit "
                + beyond;
    }

    private static String mean(Meter m, Meter.Seg seg) {
        long c = m.count(seg);
        return c == 0 ? "0" : ms(m.totalNanos(seg) / c);
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.2f", nanos / 1e6);
    }

    private static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String perSecond(long n, double seconds) {
        return seconds <= 0 ? "0" : f1(n / seconds);
    }
}
