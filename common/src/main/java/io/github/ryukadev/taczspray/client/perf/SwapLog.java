package io.github.ryukadev.taczspray.client.perf;

import java.util.function.LongSupplier;

/**
 * Every time the gun in the player's own hand changed to one with a finish, how long until it was first drawn in first
 * person and how many of those frames showed it without its paint. Fed by the render thread: the hand as each frame
 * starts ({@link #observe}), and each first-person drawing of the gun's full-detail model ({@link #drawn}). Kept in a
 * ring of fixed size, of plain arrays: nothing is allocated while it is fed. For {@code /taczspray perf} and the
 * measuring tools; nothing reads it to decide anything.
 *
 * <p>A change is <em>known</em> the frame the hand holds another gun (another slot, or another gun in the same slot);
 * the same gun handed back by the server, as on firing, is no change. It is <em>shown</em> the first frame its
 * full-detail model is drawn in first person, which is after the old gun has been put away. Each such frame drawn
 * without the paint is a plain frame, until the paint is on. Its kind:
 * <ul>
 * <li>{@link Kind#W1}: another slot, the old one a gun, and at least {@value #W1_MS} ms between known and shown (the
 * old gun's put-away; the shortest of TaCZ's own guns is over 250 ms, and an empty hand, or a mod that swaps at once,
 * gives a few frames);</li>
 * <li>{@link Kind#W2}: another slot otherwise;</li>
 * <li>{@link Kind#W3}: the same slot, another gun: given straight into the hand.</li>
 * </ul>
 * Guns in others' hands ({@link Kind#W4}) are watched by {@link OtherHands}, which records them in a log of their own
 * ({@link #OTHERS}): a crowd changing guns would push the player's own out of this one.
 */
public final class SwapLog {
    /** Reads what a stack in the hand is: only when the hand changed, so that a steady frame reads nothing. */
    public interface Hand {
        /** Its gun's id as the stack carries it, or null when it is no gun. */
        String gunId(Object stack);

        /** A number standing for its finish ({@link #finishKey}), 0 when it has none. */
        long finishKey(Object stack);
    }

    public static final long W1_MS = 150;
    /** Frames after which a change not yet painted (or not yet shown) is closed. */
    public static final int GIVE_UP = 600;

    public enum Kind { W1, W2, W3, W4 }

    public enum Outcome {
        /** Painted the first frame it was shown. */
        PAINTED_AT_ONCE,
        /** Painted after some plain frames. */
        PAINTED_LATER,
        /** Still plain {@value #GIVE_UP} frames after it was shown. */
        NEVER_PAINTED,
        /** Its finish cannot be drawn (no data, another texture size, a picture that fails). */
        UNSUPPORTED,
        /** Another change came before it was shown: TaCZ does not draw a gun swapped past. */
        SKIPPED,
        /** Another change came while it was shown plain. */
        CUT_SHORT,
        /** Not drawn in first person within {@value #GIVE_UP} frames (a third-person camera, a screen open). */
        UNSEEN,
        /** On someone else, drawn beyond the player's limit of guns on others: plain by choice, not graded. */
        BEYOND_LIMIT
    }

    private static final Kind[] KINDS = Kind.values();
    private static final Outcome[] OUTCOMES = Outcome.values();
    private static final long MS = 1_000_000L;

    /**
     * The render thread's. Keeps the last 256 changes, or, with {@code -Dtaczspray.dev.swaplog=<file>}, 65536 (a
     * measuring tool writes them out).
     */
    public static final SwapLog RENDER = new SwapLog(System.getProperty("taczspray.dev.swaplog") == null ? 256 : 65536,
            System::nanoTime);
    /** The render thread's, for guns in others' hands ({@link OtherHands}): as many, apart from the player's own. */
    public static final SwapLog OTHERS = new SwapLog(System.getProperty("taczspray.dev.swaplog") == null ? 256 : 65536,
            System::nanoTime);

    private final int capacity;
    private final LongSupplier clock;
    private final long[] known;
    private final long[] shown;
    private final long[] done;
    private final int[] plain;
    private final byte[] kind;
    private final byte[] outcome;
    private final String[] gun;
    /** How many have been recorded in all; the newest is at {@code (written - 1) % capacity}. */
    private long written;

    private long frame;
    private boolean started;
    private int lastSlot;
    private Object lastRef;
    private String lastGun;
    private long lastFinish;

    private boolean open;
    private boolean pSlot;
    private boolean pOldGun;
    private String pGun;
    private long pFinish;
    private long pKnown;
    private long pKnownFrame;
    private long pShown;
    private long pShownFrame;
    private long pLastDrawn;
    private int pPlain;

    /** @param clock {@link System#nanoTime}, or a test's */
    public SwapLog(int capacity, LongSupplier clock) {
        this.capacity = capacity;
        this.clock = clock;
        known = new long[capacity];
        shown = new long[capacity];
        done = new long[capacity];
        plain = new int[capacity];
        kind = new byte[capacity];
        outcome = new byte[capacity];
        gun = new String[capacity];
    }

    /**
     * As a frame starts: what the hand holds. Only the slot and the stack's identity are compared; the stack is read,
     * and the clock asked, only when one of them changed, or when a change is closed.
     *
     * @param slot the selected hotbar slot
     * @param ref  the stack in it, by identity
     */
    public void observe(int slot, Object ref, Hand hand) {
        frame++;
        if (started && slot == lastSlot && ref == lastRef) {
            if (open) {
                giveUp();
            }
            return;
        }
        String gunId = hand.gunId(ref);
        long finish = hand.finishKey(ref);
        boolean slotChanged = !started || slot != lastSlot;
        boolean same = gunId == null ? lastGun == null : gunId.equals(lastGun);
        same &= finish == lastFinish;
        lastRef = ref;
        if (started && !slotChanged && same) {
            // the same gun handed back, as on firing
            if (open) {
                giveUp();
            }
            return;
        }
        boolean first = !started;
        boolean oldGun = lastGun != null;
        started = true;
        lastSlot = slot;
        lastGun = gunId;
        lastFinish = finish;
        long now = clock.getAsLong();
        if (open) {
            close(pShown < 0 ? Outcome.SKIPPED : Outcome.CUT_SHORT, now);
        }
        if (!first && gunId != null && finish != 0) {
            open = true;
            pSlot = slotChanged;
            pOldGun = oldGun;
            pGun = gunId;
            pFinish = finish;
            pKnown = now;
            pKnownFrame = frame;
            pShown = -1;
            pShownFrame = -1;
            pLastDrawn = -1;
            pPlain = 0;
        }
    }

    /** Whether a change is waiting to be shown or painted: only then is {@link #drawn} worth its caller's reading. */
    public boolean waiting() {
        return open;
    }

    /**
     * The full-detail model of a gun was drawn in first person.
     *
     * @param painted     with its paint
     * @param unsupported its finish cannot be drawn
     */
    public void drawn(String gunId, long finish, boolean painted, boolean unsupported) {
        if (!open || pLastDrawn == frame || finish != pFinish || gunId == null || !gunId.equals(pGun)) {
            // drawn again this frame, or the old gun being put away
            return;
        }
        pLastDrawn = frame;
        long now = clock.getAsLong();
        if (pShown < 0) {
            pShown = now;
            pShownFrame = frame;
        }
        if (unsupported) {
            close(Outcome.UNSUPPORTED, now);
        } else if (painted) {
            close(pPlain == 0 ? Outcome.PAINTED_AT_ONCE : Outcome.PAINTED_LATER, now);
        } else {
            pPlain++;
        }
    }

    private void giveUp() {
        if (pShown < 0 ? frame - pKnownFrame > GIVE_UP : frame - pShownFrame > GIVE_UP) {
            close(pShown < 0 ? Outcome.UNSEEN : Outcome.NEVER_PAINTED, clock.getAsLong());
        }
    }

    private void close(Outcome how, long now) {
        open = false;
        Kind k;
        if (!pSlot) {
            k = Kind.W3;
        } else if (pOldGun && (pShown < 0 || pShown - pKnown >= W1_MS * MS)) {
            k = Kind.W1;
        } else {
            k = Kind.W2;
        }
        record(k, pKnown, pShown, now, pPlain, pGun, how);
    }

    /** Keeps a closed change: the player's own, or another's ({@link OtherHands}). */
    void record(Kind k, long knownAt, long shownAt, long doneAt, int plainFrames, String gunId, Outcome how) {
        int i = (int) (written % capacity);
        written++;
        known[i] = knownAt;
        shown[i] = shownAt;
        done[i] = doneAt;
        plain[i] = plainFrames;
        outcome[i] = (byte) how.ordinal();
        gun[i] = gunId;
        kind[i] = (byte) k.ordinal();
    }

    /**
     * Forgets the hand as it was, and drops a change still open without recording it: the next frame is read as the
     * first. For when the player is another object (another world, a rejoin, a respawn).
     */
    public void forget() {
        started = false;
        open = false;
        lastRef = null;
        lastGun = null;
    }

    /** Forgets every change recorded (not the hand as it is). */
    public void reset() {
        written = 0;
        java.util.Arrays.fill(gun, null);
    }

    /** How many changes are kept, at most the capacity. */
    public int size() {
        return (int) Math.min(written, capacity);
    }

    /** How many changes were recorded since the last reset, kept or not. */
    public long written() {
        return written;
    }

    private int at(int k) {
        if (k < 0 || k >= size()) {
            throw new IndexOutOfBoundsException(k);
        }
        return (int) ((written - size() + k) % capacity);
    }

    /** The k-th kept change, oldest first. */
    public Kind kind(int k) {
        return KINDS[kind[at(k)]];
    }

    public Outcome outcome(int k) {
        return OUTCOMES[outcome[at(k)]];
    }

    public String gun(int k) {
        return gun[at(k)];
    }

    public int plainFrames(int k) {
        return plain[at(k)];
    }

    /** {@link System#nanoTime} when the change was known. */
    public long knownAt(int k) {
        return known[at(k)];
    }

    /** When it was first shown, or -1 when it never was. */
    public long shownAt(int k) {
        return shown[at(k)];
    }

    /** When it was closed: painted, given up on, or cut short. */
    public long doneAt(int k) {
        return done[at(k)];
    }

    /**
     * A number standing for a finish, made of its values without allocating: equal finishes give equal numbers, and
     * no finish is never 0.
     */
    public static long finishKey(String id, String look, double wear, int patternNo, int wearNo) {
        long h = 1125899906842597L;
        h = 31 * h + (id == null ? 0 : id.hashCode());
        h = 31 * h + (look == null ? 0 : look.hashCode());
        h = 31 * h + Double.doubleToLongBits(wear);
        h = 31 * h + patternNo;
        h = 31 * h + wearNo;
        return h == 0 ? 1 : h;
    }
}
