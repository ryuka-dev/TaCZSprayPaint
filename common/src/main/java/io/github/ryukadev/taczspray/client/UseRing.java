package io.github.ryukadev.taczspray.client;

/**
 * The ring around the crosshair while a can, a case or paint remover is held in use: how far round it is, and what it
 * does once the use is over. Let go too early, it stays a while, empties, and says that use has to be held.
 *
 * <p>Whoever has seen a use through since the game began is told no more: the ring only goes, unless they let go early
 * twice within {@link #SOON}. Kept in memory only.
 *
 * <p>Times are the game's ticks, with the part of one a frame is at. That the time is up is not that it worked: the
 * server says so ({@link #answered}), and until it does the ring waits, still and all but full ({@link #OPEN}), for {@link #WAIT}
 * at most.
 *
 * <p>Asked every frame, it makes no objects: {@link #look} leaves what is to be drawn in the fields beside it.
 */
public final class UseRing {
    /** Steps once round. */
    public static final int CELLS = 60;
    /**
     * The picture ({@code textures/gui/spray_ring.png}, drawn by {@code tools/ring.py}): cells this many pixels wide and
     * high, this many to a row. What makes the part not lit clear, laid over the ring, is after the ring's own.
     */
    public static final int SIDE = 23;
    public static final int ACROSS = 11;
    /** What is lit as soon as use is pressed: enough to be seen by who only taps. */
    static final int FIRST = CELLS / 12;
    /** As far as it goes by itself. The rest is the server's to close, which counts its own ticks: a gap to be seen. */
    static final int OPEN = CELLS - 4;
    /** Letting go early again this soon says so again, to those who know. */
    static final int SOON = 300;
    static final int WAIT = 20;
    private static final double WAIT_OUT = 5;
    private static final double DONE_STAY = 2;
    private static final double DONE_OUT = 3;
    private static final double BRIEF_OUT = 2.4;
    private static final double WORD_IN = 1.6;
    /** The lit part stays before it runs back: it takes the eye that long to get there. */
    private static final double EARLY_STAY = 6;
    private static final double EARLY_BACK = 7;
    private static final double EARLY_KEEP = 38;
    private static final double EARLY_OUT = 6;
    /** The game presses a key held down again within four ticks. */
    private static final double BROKEN_KEEP = 6;
    /** Pressed again while it still says so: the word stays this long, then goes over as long again. */
    private static final double AGAIN = 6;

    private enum State {
        NONE,
        /** In use. */
        HOLDING,
        /** The game ended the use though it is still held, and will begin it again. */
        BROKEN,
        /** Held long enough; the server has not said what came of it. */
        WAITING,
        /** Let go early, and says so. */
        EARLY,
        /** Let go early by someone who knows: it only goes. */
        BRIEF,
        /** It worked. */
        DONE
    }

    private State state = State.NONE;
    /** The use going on is not shown any more, however long it goes on. */
    private boolean spent;
    private boolean knows;
    private double lastEarly = Double.NEGATIVE_INFINITY;
    /** Ticks done of the use last told of. */
    private int last;
    /** When the use began, and how long it takes. */
    private double start;
    private double length = 1;
    /** When the state began, for those after a use. */
    private double since;
    /** When it was last looked at. What the server says comes between two ticks, after frames later than the last. */
    private double seen = Double.NEGATIVE_INFINITY;
    /** How far round it was when let go. */
    private double reached;
    /** How much of the word was there when the state began. */
    private float carried;

    private int cell;
    private float alpha;
    private float strong;
    private float word;

    /** Whether there is anything to ask {@link #look} about. */
    public boolean shows() {
        return state != State.NONE;
    }

    /**
     * A tick of the player's own use: this many of so many ticks were done before it.
     *
     * @param seen whether the ring may show; if not, this use is not shown any more
     */
    public void used(double now, int done, int of, boolean seen) {
        if (done <= last) {
            // another use: the end of one is not told when what was used is gone from the hand
            spent = false;
        }
        last = done;
        if (!seen) {
            state = State.NONE;
            spent = true;
        }
        if (spent) {
            return;
        }
        if (state != State.HOLDING) {
            carry(now);
            state = State.HOLDING;
        }
        start = now - done;
        length = Math.max(1, of);
    }

    /** Use was let go of with this many ticks left. */
    public void released(double now, int left) {
        if (state != State.HOLDING) {
            return;
        }
        if (left <= 0) {
            // the server may have seen it through, or not: it says
            wait(start + length, OPEN);
            return;
        }
        early(now);
    }

    private void early(double now) {
        reached = along(now);
        carry(now);
        state = !knows || now - lastEarly < SOON ? State.EARLY : State.BRIEF;
        since = now;
        lastEarly = now;
    }

    /** The server says the time is up; not what came of it. */
    public void timeUp(double now) {
        if (state == State.HOLDING || state == State.WAITING) {
            wait(Math.max(now, seen), CELLS);
        }
    }

    private void wait(double from, int at) {
        state = State.WAITING;
        since = from;
        reached = at;
    }

    /**
     * The use is over, however it ended; the last to be told of it. From afar the end of a tap reaches the client while
     * use is pressed again already, and ends that one too, with nothing else told of it.
     *
     * @param there whether what was used is still in hand and in view
     * @param held  whether use is still held: the ring stands still until the game begins it again
     */
    public void stopped(double now, boolean there, boolean held) {
        if (state == State.HOLDING) {
            now = Math.max(now, seen);
            if (!there) {
                state = State.NONE;
            } else if (now - start >= length) {
                wait(start + length, OPEN);
            } else if (held) {
                carry(now);
                reached = along(now);
                since = now;
                state = State.BROKEN;
            } else {
                early(now);
            }
        }
        spent = false;
    }

    /** Whether a use going on is shown. */
    public boolean holding() {
        return state == State.HOLDING;
    }

    /** Whether the game ended the use though it was held: that it is let go of now is not told ({@link #letGo}). */
    public boolean broken() {
        return state == State.BROKEN;
    }

    /** Let go of before the game began it again. */
    public void letGo(double now) {
        if (state == State.BROKEN && now - since >= BROKEN_KEEP) {
            // nobody looked meanwhile
            state = State.NONE;
        } else if (state == State.BROKEN) {
            now = Math.max(now, since);
            double at = reached;
            early(now);
            reached = at;
        }
    }

    /**
     * The server says what came of it. A use it turned down is not shown again before it is over.
     *
     * @param same whether it says so of what is used now; from afar it may be of what was in hand before
     */
    public void answered(double now, boolean worked, boolean same) {
        if (worked) {
            knows = true;
            lastEarly = Double.NEGATIVE_INFINITY;
        }
        if (state == State.NONE || !same) {
            return;
        }
        if (!worked) {
            gone();
            return;
        }
        spent |= state == State.HOLDING;
        state = State.DONE;
        since = Math.max(now, seen);
    }

    /** What it was for is no longer in view or in hand: nothing is left of it, nor will be until the next use. */
    public void gone() {
        spent |= state == State.HOLDING;
        state = State.NONE;
    }

    /** Another player object (respawned, another world): a use of the last one's is not told to be over. */
    public void forget() {
        state = State.NONE;
        spent = false;
        last = 0;
    }

    /** Whether it is waiting for the use to end or for the server: what is in hand may be used up by then. */
    public boolean settling() {
        return state == State.WAITING || state == State.DONE;
    }

    /** Whether what came of a use that is over may still be told: another begun now could be one too many. */
    public boolean awaits(double now) {
        return state == State.WAITING && now - since < WAIT + WAIT_OUT;
    }

    /** What is to be drawn now; false for nothing. */
    public boolean look(double now) {
        seen = now;
        alpha = 1;
        strong = 0;
        word = 0;
        double t = now - since;
        switch (state) {
            case NONE -> {
                return false;
            }
            case HOLDING -> {
                cell = (int) Math.round(along(now));
                alpha = out(now - start - length - WAIT, WAIT_OUT);
                word = carried * out(now - start - AGAIN, AGAIN);
                strong = word;
            }
            case BROKEN -> {
                cell = (int) Math.round(reached);
                alpha = t < BROKEN_KEEP ? 1 : 0;
                word = carried;
                strong = carried;
            }
            case WAITING -> {
                cell = (int) reached;
                alpha = out(t - WAIT, WAIT_OUT);
            }
            case EARLY -> {
                double back = ramp((t - EARLY_STAY) / EARLY_BACK);
                cell = (int) Math.round(reached * (1 - back * back * (3 - 2 * back)));
                alpha = out(t - EARLY_KEEP, EARLY_OUT);
                strong = Math.max(carried, ramp(t / WORD_IN));
                word = strong * alpha;
            }
            case BRIEF -> {
                cell = (int) Math.round(reached);
                alpha = out(t, BRIEF_OUT);
                strong = carried;
                word = carried * alpha;
            }
            case DONE -> {
                cell = CELLS;
                alpha = out(t - DONE_STAY, DONE_OUT);
            }
        }
        if (alpha <= 0) {
            gone();
        }
        return alpha > 0;
    }

    /** Steps lit, 0 to {@link #CELLS}. */
    public int cell() {
        return cell;
    }

    public float alpha() {
        return alpha;
    }

    /** How far the part not lit is from faint (0) to clear (1). */
    public float strong() {
        return strong;
    }

    /** How much of the word is there, the ring's own fading in it. */
    public float word() {
        return word;
    }

    /** Where in the picture the ring with so many steps lit is, or what makes the rest of it clear. */
    public static int across(int cell, boolean strong) {
        return index(cell, strong) % ACROSS * SIDE;
    }

    public static int down(int cell, boolean strong) {
        return index(cell, strong) / ACROSS * SIDE;
    }

    private static int index(int cell, boolean strong) {
        return strong ? CELLS + 1 + Math.min(cell, CELLS - 1) : cell;
    }

    private void carry(double now) {
        carried = look(now) ? word : 0;
    }

    private double along(double now) {
        return FIRST + (OPEN - FIRST) * ramp((now - start) / length);
    }

    private static float out(double t, double over) {
        return 1 - ramp(t / over);
    }

    private static float ramp(double x) {
        return (float) Math.max(0, Math.min(1, x));
    }
}
