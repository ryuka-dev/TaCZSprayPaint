package io.github.ryukadev.taczspray.region;

/**
 * The work one region takes, counted as it is done: each kind of step by how many times it is taken, weighed by
 * about what it costs ({@link Kind#weight}, a unit being about a nanosecond on a fast processor, with or without
 * fused multiply-add: weighed by the slower of the two). The count decides two
 * things, the same on every machine and every run, as it depends only on the gun's files: where the
 * {@link RegionCheckpoint} is called (every {@link #STEP} units), and when a gun is refused for taking too much
 * ({@link RegionLimits#WORK}), which is a {@link BadModelException} like any other refusal.
 *
 * <p>Where a loop's length is known before it starts, {@link #expect} refuses it then, so that a file that would take
 * hours is refused at once rather than after.
 *
 * <p>One region, one thread.
 */
public final class RegionWork {
    /**
     * Units between two checkpoints: about 0.6 ms on a fast processor for the default gun packs. A unit is a fit to the
     * typical gun; a model too large for the processor's caches takes up to about ten times as long a unit in places
     * (measured: up to 120 ns a pair of faces compared), so the stretches are kept short enough for that too.
     */
    static final long STEP = 1_000_000;

    /** The kinds of steps, each with its weight in units. */
    public enum Kind {
        /** A character of a model or animation file gone through by one pass of reading it (four passes in all). */
        PARSE(7),
        /** A cube of a model read into faces. */
        CUBE(800),
        /** A texture pixel decoded. */
        DECODE(4),
        /**
         * A byte of the texture file gone over: checked (each chunk's sum), or inflated from its image data; a chunk
         * counts as {@link #CHUNK} more.
         */
        PNG(2),
        /** A pixel of a face's rectangle counted or set aside (who uses it, how opaque a face is). */
        SPAN(13),
        /** A pixel of a painted face's rectangle looked at for marking. */
        PIXEL(250),
        /** A least squares solved ({@link Gelsd32}). */
        SOLVE(150),
        /** A least squares passed over: the point is certainly off the face ({@link FaceBounds}). */
        BOX(20),
        /** Two faces looked at together (in one plane, crossing, close). */
        PAIR(15),
        /** A point tested against a crossing face ({@code near}). */
        NEAR(25),
        /** An orientation test or a point weighed while the hull is built; a corner triple of a facet. */
        HULL(35),
        /** A facet's normal worked out exactly (in big decimals), its corners being too close to call in doubles. */
        EXACT(20000),
        /** A texel against a plane of the hull. */
        EXPOSURE(22),
        /**
         * A point of a far face against a near face, as looking at every near face takes. Counted, and weighed, so for
         * the faces {@link NearestFace} passes over too: the most this can take is that, and which guns are refused for
         * taking too much must not change with how soon the face is found.
         */
        LOD(25),
        /** A texel put in order and written. */
        TEXEL(100),
        /** A texel gone over once more: gathered, joined with another level's, numbered, written. */
        PASS(30),
        /**
         * A slot of a table with one for each texel of the texture, made (cleared) at once: counted before it is made,
         * so a checkpoint can come before a large one.
         */
        CELL(1);

        /** The bytes a PNG chunk counts as besides its body. */
        static final int CHUNK = 64;

        final int weight;

        Kind(int weight) {
            this.weight = weight;
        }
    }

    /** Refused for taking more work than a region may. */
    public static final class TooMuch extends BadModelException {
        TooMuch(String why) {
            super(why);
        }
    }

    private final RegionCheckpoint checkpoint;
    private final long limit;
    private final long[] counts = new long[Kind.values().length];
    private long done;
    private long next = STEP;
    private long pixels;

    /** With the limit every region is held to. */
    public RegionWork(RegionCheckpoint checkpoint) {
        this(checkpoint, RegionLimits.WORK);
    }

    RegionWork(RegionCheckpoint checkpoint, long limit) {
        this.checkpoint = checkpoint;
        this.limit = limit;
    }

    /** A meter that never pauses, for a single generation outside a worker (tests, tools). */
    public static RegionWork unpaused() {
        return new RegionWork(RegionCheckpoint.NONE);
    }

    /**
     * {@code n} steps of a kind done: counted, refused past the limit, and the checkpoint called when a step's worth
     * of units has passed since the last.
     *
     * @throws TooMuch past {@link RegionLimits#WORK}
     */
    public void add(Kind kind, long n) {
        if (n < 0) {
            throw new IllegalArgumentException(n + " steps");   // the caller's fault, never the gun's
        }
        // done + n * weight > limit, without overflowing
        if (n > (limit - done) / kind.weight) {
            throw new TooMuch("more work than a region may take (" + kind.name().toLowerCase(java.util.Locale.ROOT)
                    + ")");
        }
        counts[kind.ordinal()] += n;
        done += n * kind.weight;
        if (done >= next) {
            next = done + STEP;
            checkpoint.reached();
        }
    }

    /**
     * {@code n} steps of a kind are about to be taken: refused now if they would go past the limit. Counts nothing;
     * the loop adds them as it goes.
     *
     * @throws TooMuch when they would go past {@link RegionLimits#WORK}
     */
    public void expect(Kind kind, long n) {
        if (n < 0) {
            throw new IllegalArgumentException(n + " steps");
        }
        if (n > (limit - done) / kind.weight) {
            throw new TooMuch("more work than a region may take (" + kind.name().toLowerCase(java.util.Locale.ROOT)
                    + ", " + n + " before starting)");
        }
    }

    /**
     * The checkpoint called now, counting nothing: between pieces of what is done once over a large model and not
     * counted. Where it is called, too, depends only on the gun's files.
     */
    public void pause() {
        checkpoint.reached();
    }

    /**
     * A marking is about to look at {@code n} pixels: refused past {@link RegionLimits#MARK_PIXELS} for the marking or
     * {@link RegionLimits#REGION_PIXELS} for the region's markings together, then told to the checkpoint
     * ({@link RegionCheckpoint#marking}), which may wait for the memory they take. Counts no work.
     *
     * @throws TooMuch past either limit
     */
    public void marking(long n) {
        if (n < 0) {
            throw new IllegalArgumentException(n + " pixels");
        }
        if (n > RegionLimits.MARK_PIXELS) {
            throw new TooMuch("more than " + RegionLimits.MARK_PIXELS + " pixels to mark at once (" + n + ")");
        }
        if (n > RegionLimits.REGION_PIXELS - pixels) {
            throw new TooMuch("more than " + RegionLimits.REGION_PIXELS + " pixels to mark in one region ("
                    + (pixels + n) + ")");
        }
        pixels += n;
        checkpoint.marking(n);
    }

    /** The pixels the region's markings have looked at so far ({@link #marking}). */
    public long pixels() {
        return pixels;
    }

    /** The units done so far. */
    public long done() {
        return done;
    }

    /** How many steps of a kind were taken. */
    public long count(Kind kind) {
        return counts[kind.ordinal()];
    }
}
