package io.github.ryukadev.taczspray.client.perf;

/**
 * What this mod's own work on one thread has cost: how many times each kind of work ran, its time in all and at most,
 * the frames it fell in, and why a gun that should have been painted was drawn with its own texture. Always on, and
 * kept cheap enough to be: plain {@code long} fields and arrays, written by one thread only ({@link #RENDER} today; a
 * thread of its own gets an instance of its own), no allocation, and {@link System#nanoTime} only around work that
 * takes milliseconds. Nothing reads it to decide anything: it is for {@code /taczspray perf} and the measuring tools.
 *
 * <p>A piece of work is timed by laps: {@code long t = System.nanoTime(); ... t = meter.lap(Seg.READ, t); ...}, each
 * lap one call of the clock, its end the next one's start.
 */
public final class Meter {
    /** The kinds of timed work. Those {@link #inFrame} count towards the frame's total; the parts of one do not. */
    public enum Seg {
        /**
         * A texture composed, whole: the sum of the parts below and whatever fell between them. On {@link #ELSEWHERE},
         * composed on its own thread; on {@link #RENDER}, made a texture of the game's (composed there too only in
         * line).
         */
        COMPOSE(true),
        /** Reading the finish's data and the gun's own texture. */
        READ(false),
        /** Where each texel's paint goes and how worn it is. */
        PREPARE(false),
        /** The gun's texture drawn up to the size the paint needs. */
        DRAW_UP(false),
        /** The paint laid on, with what shows through and what is glass. */
        PAINT(false),
        /** The pixels put into the game's images. */
        IMAGE(false),
        /** The images made textures of the game's: given to the graphics card and registered; its shapes' too. */
        UPLOAD(false),
        /** What else the texture brings: where its glass shows, what it needs to move. */
        EXTRAS(false),
        /** Under a shader pack, the texture's specular map made of the gun's own and the paint. */
        SPECULAR(false),
        /** A moving finish painted again. */
        REPAINT(true),
        /** A moving finish's painted box given to the graphics card again. */
        REPAINT_UPLOAD(true),
        /** A painted gun's maps handed to the shader mod, the first time it is drawn under a shader pack. */
        PBR(true),
        /** Of that, the gun's own normal map read and uploaded, where it has one. */
        NORMAL(false),
        /**
         * Reading or composing whose result could not be used: the resources would not give a file, or were swapped
         * meanwhile. Tried again later.
         */
        DROPPED(true),
        /**
         * A unit of a composed texture made the game's in a frame before the one it was registered in (its making, a
         * band of rows, its glass, its shapes); the last one is counted with {@link #COMPOSE}.
         */
        UNIT(true),
        /**
         * Development, composing in line: a finish read on the render thread, apart from any texture composed. Unlike
         * {@link #READ} it is time of the frame it fell in.
         */
        READ_IN_LINE(true),
        /**
         * As a frame starts: looking at what is carried, taking back what was composed and handing over what is next.
         * Every frame has it, so it is not counted among the frames with work in them.
         */
        TURN(false),
        /** Between frames, textures copied into the pages they share. */
        PAGE(true);

        final boolean inFrame;

        Seg(boolean inFrame) {
            this.inFrame = inFrame;
        }
    }

    /** Why a gun that has a finish was drawn with its own texture. */
    public enum Wait {
        /** Another texture was composed too lately; this one waits its turn. */
        GAP,
        /** The textures kept take all the bytes there are. */
        BUDGET,
        /** The finish cannot be drawn on this gun (no data, a texture of another size, a picture that fails). */
        FAILED,
        /**
         * The gun turned out to have no finish. (Asks from another thread are not counted: the meter is the render
         * thread's.)
         */
        NONE,
        /** The gun's region is being worked out (or its files read); the gun is drawn as it is meanwhile. */
        PENDING,
        /** Its texture is being composed elsewhere, or waits its turn to be; the gun is drawn as it is meanwhile. */
        COMPOSING
    }

    private static final int SEGS = Seg.values().length;
    /** {@code values()} copies its array each call. */
    private static final Wait[] WAITS = Wait.values();
    private static final Seg[] SEG_VALUES = Seg.values();
    private static final long MS = 1_000_000L;

    /** The render thread's. */
    public static final Meter RENDER = new Meter();
    /**
     * Composing done off the render thread, each texture's parts and whole counted by the render thread as it comes
     * back ({@link #composedElsewhere}); {@link #RENDER}'s table lists it after its own rows, and its reset starts it
     * afresh. Its frames are never counted: none of it is in a frame.
     */
    public static final Meter ELSEWHERE = new Meter();

    private final long[] count = new long[SEGS];
    private final long[] total = new long[SEGS];
    private final long[] most = new long[SEGS];
    private final long[] waits = new long[WAITS.length];
    /** The parts of the composition under way, counted as one each when it ends ({@link #composed}). */
    private final long[] pending = new long[SEGS];
    private final boolean[] touched = new boolean[SEGS];
    private long served;
    /** Of the guns drawn, how many from a page their texture shares with others. */
    private long shared;
    /** What the last ask was told: the ordinal of a {@link Wait}, or -1 when it got a texture. */
    private int lastWait = -1;

    private long frames;
    private long frameNanos;
    private long busyFrames;
    private long busyNanos;
    private long worstFrame;
    private long over2;
    private long over5;
    private long over16;
    private long since = System.nanoTime();

    /** One window of {@link Seg#COMPOSE}, for whoever takes it ({@link #takeWindow}); unaffected by {@link #reset}. */
    private long windowCount;
    private long windowNanos;
    private long windowMost;

    /** Counts {@code nanos} of this work. */
    public void add(Seg seg, long nanos) {
        int s = seg.ordinal();
        count[s]++;
        total[s] += nanos;
        if (nanos > most[s]) {
            most[s] = nanos;
        }
        if (seg.inFrame) {
            frameNanos += nanos;
        }
        if (seg == Seg.COMPOSE) {
            windowCount++;
            windowNanos += nanos;
            if (nanos > windowMost) {
                windowMost = nanos;
            }
        }
    }

    /** Counts the time from {@code start} to now as this work, and returns now: the next lap's start. */
    public long lap(Seg seg, long start) {
        long now = System.nanoTime();
        add(seg, now - start);
        return now;
    }

    /** A composition starts: returns its start, for {@link #part} and {@link #composed}. */
    public long begin() {
        java.util.Arrays.fill(pending, 0);
        java.util.Arrays.fill(touched, false);
        return System.nanoTime();
    }

    /**
     * The time from {@code start} to now is part of the composition under way, as this work (a part may come in more
     * than one piece); returns now, the next part's start.
     */
    public long part(Seg seg, long start) {
        long now = System.nanoTime();
        pending[seg.ordinal()] += now - start;
        touched[seg.ordinal()] = true;
        return now;
    }

    /** The composition that began at {@code start} is over: it and each of its parts are counted once. */
    public void composed(long start) {
        long now = System.nanoTime();
        for (int s = 0; s < SEGS; s++) {
            if (touched[s]) {
                add(SEG_VALUES[s], pending[s]);
                touched[s] = false;
                pending[s] = 0;
            }
        }
        add(Seg.COMPOSE, now - start);
    }

    /**
     * A texture composed elsewhere came back: its parts as they were timed there ({@code parts} in nanoseconds, where
     * {@code timed}), and the whole.
     */
    public void composedElsewhere(long[] parts, boolean[] timed, long nanos) {
        for (int s = 0; s < SEGS; s++) {
            if (timed[s]) {
                add(SEG_VALUES[s], parts[s]);
            }
        }
        add(Seg.COMPOSE, nanos);
    }

    /**
     * The composition that began at {@code start} is over, and was composed earlier on this thread as one task
     * ({@code parts}, {@code timed}, {@code nanos} as for {@link #composedElsewhere}): counted as one composition, its
     * parts with this one's.
     */
    public void composed(long start, long[] parts, boolean[] timed, long nanos) {
        for (int s = 0; s < SEGS; s++) {
            if (timed[s]) {
                pending[s] += parts[s];
                touched[s] = true;
            }
        }
        long now = System.nanoTime();
        for (int s = 0; s < SEGS; s++) {
            if (touched[s]) {
                add(SEG_VALUES[s], pending[s]);
                touched[s] = false;
                pending[s] = 0;
            }
        }
        add(Seg.COMPOSE, nanos + now - start);
    }

    /** A gun with a finish was drawn with its own texture, for this reason. */
    public void waited(Wait why) {
        waits[why.ordinal()]++;
        lastWait = why.ordinal();
    }

    /** A gun with a finish was given its texture. */
    public void served() {
        served++;
        lastWait = -1;
    }

    /** A gun was drawn from a page its texture shares with others. */
    public void shared() {
        shared++;
    }

    /** How many guns were drawn from a page their texture shares with others. */
    public long sharedCount() {
        return shared;
    }

    /** What the last ask was told: null when it got its texture. */
    public Wait lastWait() {
        return lastWait < 0 ? null : WAITS[lastWait];
    }

    /** At the boundary between two frames: the frame that ended is counted. */
    public void frame() {
        frames++;
        long f = frameNanos;
        if (f > 0) {
            busyFrames++;
            busyNanos += f;
            if (f > worstFrame) {
                worstFrame = f;
            }
            if (f > 2 * MS) {
                over2++;
            }
            if (f > 5 * MS) {
                over5++;
            }
            if (f > 16 * MS) {
                over16++;
            }
            frameNanos = 0;
        }
    }

    /**
     * Hands over {@link Seg#COMPOSE} since the last call: {@code out[0]} times, {@code out[1]} nanoseconds in all,
     * {@code out[2]} at most; then starts another window. For the one diagnostic that has always reported so.
     */
    public void takeWindow(long[] out) {
        out[0] = windowCount;
        out[1] = windowNanos;
        out[2] = windowMost;
        windowCount = 0;
        windowNanos = 0;
        windowMost = 0;
    }

    /** Starts counting afresh (all but the window {@link #takeWindow} hands over). */
    public void reset() {
        java.util.Arrays.fill(count, 0);
        java.util.Arrays.fill(total, 0);
        java.util.Arrays.fill(most, 0);
        java.util.Arrays.fill(waits, 0);
        served = 0;
        shared = 0;
        frames = 0;
        frameNanos = 0;
        busyFrames = 0;
        busyNanos = 0;
        worstFrame = 0;
        over2 = 0;
        over5 = 0;
        over16 = 0;
        since = System.nanoTime();
        if (this == RENDER) {
            ELSEWHERE.reset();
        }
    }

    public long count(Seg seg) {
        return count[seg.ordinal()];
    }

    public long totalNanos(Seg seg) {
        return total[seg.ordinal()];
    }

    public long mostNanos(Seg seg) {
        return most[seg.ordinal()];
    }

    public long waits(Wait why) {
        return waits[why.ordinal()];
    }

    /** How many times a gun with a finish was given its texture. */
    public long servedCount() {
        return served;
    }

    public long frames() {
        return frames;
    }

    /** Frames in which any of this mod's timed work fell. */
    public long busyFrames() {
        return busyFrames;
    }

    /** The timed work of {@link #busyFrames} in all. */
    public long busyNanos() {
        return busyNanos;
    }

    /** The most timed work in any one frame. */
    public long worstFrameNanos() {
        return worstFrame;
    }

    /** How many frames had more than 2, 5 and 16 ms of timed work. */
    public long framesOver(int ms) {
        return switch (ms) {
            case 2 -> over2;
            case 5 -> over5;
            case 16 -> over16;
            default -> throw new IllegalArgumentException("2, 5 or 16, not " + ms);
        };
    }

    /**
     * Every kind of work as a table (segment, count, total and most in ns), then the frames, each reason a gun waited
     * ({@code wait_<reason>}) and the textures served, as counts; for the measuring tools.
     */
    public String table() {
        StringBuilder out = new StringBuilder("segment\tcount\ttotal_ns\tmax_ns\n");
        for (Seg seg : SEG_VALUES) {
            out.append(seg).append('\t').append(count(seg)).append('\t').append(totalNanos(seg)).append('\t')
                    .append(mostNanos(seg)).append('\n');
        }
        out.append("frames\t").append(frames).append("\t").append(busyNanos).append('\t').append(worstFrame)
                .append('\n');
        // after the segments, in the same four columns (readers that take every row as a segment read these too):
        // how often a gun was drawn as it is and why, and how often it was given its texture
        for (Wait why : WAITS) {
            out.append("wait_").append(why).append('\t').append(waits[why.ordinal()]).append("\t0\t0\n");
        }
        out.append("served\t").append(served).append("\t0\t0\n");
        out.append("shared\t").append(shared).append("\t0\t0\n");
        if (this == RENDER) {
            // composing done elsewhere, after everything of the render thread's
            for (Seg seg : SEG_VALUES) {
                if (ELSEWHERE.count(seg) > 0) {
                    out.append("elsewhere_").append(seg).append('\t').append(ELSEWHERE.count(seg)).append('\t')
                            .append(ELSEWHERE.totalNanos(seg)).append('\t').append(ELSEWHERE.mostNanos(seg))
                            .append('\n');
                }
            }
        }
        return out.toString();
    }

    /** When counting started. */
    public long since() {
        return since;
    }
}
