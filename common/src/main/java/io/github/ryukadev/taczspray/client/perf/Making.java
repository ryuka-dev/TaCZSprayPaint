package io.github.ryukadev.taczspray.client.perf;

/**
 * How a gun's painted full-detail texture came to be, as it was made: for {@link SwapLog} to tell whether it could have
 * been there when the gun was shown. Times are {@link System#nanoTime}'s. Nothing is decided by it.
 *
 * @param regionAt    when the region it paints was found; -1 where not known
 * @param madeAt      when it was made a texture of the game's
 * @param units       how many frames uploading it took
 * @param began       when each step last began, by {@link #HEAD}, {@link #DESCRIBE}, {@link #COMPOSE}; -1 for one there
 *                    was not
 * @param took        how long each step took
 * @param together    composed straight after its finish was read, without going back to the render thread between
 * @param putOffUntil when the last step was done that had been put off, for want of memory or of a file the game's
 *                    resources would not give, and tried again later; -1 when none was
 */
public record Making(long regionAt, long madeAt, int units, long[] began, long[] took, boolean together,
                     long putOffUntil) {
    /** What its finish's files say of the region it paints was read. */
    public static final int HEAD = 0;
    /** The rest of its finish was read. */
    public static final int DESCRIBE = 1;
    /** It was composed. */
    public static final int COMPOSE = 2;
    public static final int STEPS = 3;
    /**
     * What handing something over takes beside the work: a step that would be done less than this before a frame starts
     * is taken to miss it.
     */
    static final long HAND_OVER = 1_000_000L;

    /** Whether it was made before then. */
    public boolean by(long then) {
        return madeAt <= then;
    }

    /**
     * The frame it would have been made in, had it been first in turn from the first of these on. What was left of it
     * then is worked at between frames: handed over as one starts, taken back as the first one after it is done starts.
     * The first part of it is uploaded in the frame it is taken back in for the last time, each other part a frame
     * later. A region found meanwhile is noticed as the next frame starts.
     *
     * @param starts when each frame started, from the one its gun was known in
     * @param n      how many there are
     * @return its place among those; {@code n} for later than all of them
     */
    public int couldBeMade(long[] starts, int n) {
        long from = Math.max(starts[0], regionAt);
        int at = first(starts, 0, n, from);
        long turn = 0;
        for (int i = 0; i < STEPS; i++) {
            long end = began[i] + took[i];
            if (began[i] < 0 || end <= from) {
                continue;
            }
            if (i != COMPOSE || !together) {
                at = back(starts, at, n, turn);
                turn = 0;
            }
            turn += Math.min(took[i], end - from);
        }
        return Math.min(n, back(starts, at, n, turn) + units - 1);
    }

    /** The frame that takes back what was handed over in this one. */
    private static int back(long[] starts, int at, int n, long took) {
        return took == 0 || at >= n ? at : first(starts, at + 1, n, starts[at] + took + HAND_OVER);
    }

    /** The first frame from this one on that started then or later. */
    private static int first(long[] starts, int k, int n, long then) {
        int at = k;
        while (at < n && starts[at] < then) {
            at++;
        }
        return at;
    }

    /** How long its steps took together. */
    public long work() {
        long n = 0;
        for (long t : took) {
            n += t;
        }
        return n;
    }
}
