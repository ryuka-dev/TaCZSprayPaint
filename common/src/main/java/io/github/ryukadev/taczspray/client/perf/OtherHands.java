package io.github.ryukadev.taczspray.client.perf;

import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;

/**
 * Every time the gun in another's main hand (another player's, as this client draws them) changed to one with a
 * finish for them, how long until it was first drawn and how many of those drawings showed it without its paint:
 * {@link SwapLog.Kind#W4}, recorded in a {@link SwapLog} of its own ({@link SwapLog#OTHERS}). The same rules as the
 * player's own hand there, by thing rather than by slot: a change is known the frame the hand holds another gun, the
 * same gun handed back (on firing) is no change, and it is shown the first frame the gun is drawn on them (any model,
 * any way). A gun drawn beyond the player's limit of guns on others is plain by the player's choice: the change ends
 * there, {@link SwapLog.Outcome#BEYOND_LIMIT}, and is not graded. The first look at a thing is no change.
 *
 * <p>At most {@value #MOST} things are watched at once, held weakly; more are not watched. Render thread only; for
 * {@code /taczspray perf} and the measuring tools, nothing reads it to decide anything.
 */
public final class OtherHands {
    public static final int MOST = 64;

    private static final class Watched {
        Object lastRef;
        String lastGun;
        long lastFinish;
        boolean open;
        String pGun;
        long pKnown;
        long pKnownFrame;
        long pShown;
        long pShownFrame;
        long pLastDrawn;
        int pPlain;
    }

    private final SwapLog log;
    private final LongSupplier clock;
    private final Map<Object, Watched> watched = new WeakHashMap<>();
    private long frame;
    /** How many changes are open; one whose thing was let go of while open keeps it above 0, which only costs calls. */
    private int open;

    /** @param clock {@link System#nanoTime}, or a test's */
    public OtherHands(SwapLog log, LongSupplier clock) {
        this.log = log;
        this.clock = clock;
    }

    /** A frame starts, before the hands are observed. */
    public void frame() {
        frame++;
    }

    /**
     * As a frame starts: what this thing's main hand holds. The stack is read only when it is another one.
     *
     * @param who the thing, by identity of the map's keys ({@code equals} of the caller's type)
     * @param ref the stack in its main hand, by identity
     */
    public void observe(Object who, Object ref, SwapLog.Hand hand) {
        Watched w = watched.get(who);
        if (w == null) {
            if (watched.size() >= MOST) {
                return;
            }
            w = new Watched();
            w.lastRef = ref;
            w.lastGun = hand.gunId(ref);
            w.lastFinish = hand.finishKey(ref);
            watched.put(who, w);
            return;
        }
        if (ref == w.lastRef) {
            if (w.open) {
                giveUp(w);
            }
            return;
        }
        w.lastRef = ref;
        String gunId = hand.gunId(ref);
        long finish = hand.finishKey(ref);
        if (Objects.equals(gunId, w.lastGun) && finish == w.lastFinish) {
            // the same gun handed back, as on firing
            if (w.open) {
                giveUp(w);
            }
            return;
        }
        w.lastGun = gunId;
        w.lastFinish = finish;
        long now = clock.getAsLong();
        if (w.open) {
            close(w, w.pShown < 0 ? SwapLog.Outcome.SKIPPED : SwapLog.Outcome.CUT_SHORT, now);
        }
        if (gunId != null && finish != 0) {
            w.open = true;
            open++;
            w.pGun = gunId;
            w.pKnown = now;
            w.pKnownFrame = frame;
            w.pShown = -1;
            w.pShownFrame = -1;
            w.pLastDrawn = -1;
            w.pPlain = 0;
        }
    }

    /**
     * A gun was drawn on this thing; it counts when it is the stack last observed in its main hand.
     *
     * @param painted     with its paint
     * @param beyondLimit beyond the player's limit of guns on others (so plain)
     */
    public void drawn(Object who, Object ref, boolean painted, boolean beyondLimit) {
        Watched w = watched.get(who);
        if (w == null || !w.open || ref != w.lastRef || w.pLastDrawn == frame) {
            return;
        }
        w.pLastDrawn = frame;
        long now = clock.getAsLong();
        if (w.pShown < 0) {
            w.pShown = now;
            w.pShownFrame = frame;
        }
        if (beyondLimit) {
            close(w, SwapLog.Outcome.BEYOND_LIMIT, now);
        } else if (painted) {
            close(w, w.pPlain == 0 ? SwapLog.Outcome.PAINTED_AT_ONCE : SwapLog.Outcome.PAINTED_LATER, now);
        } else {
            w.pPlain++;
        }
    }

    /** Whether any change is waiting to be shown or painted: only then is {@link #drawn} worth its caller's call. */
    public boolean waiting() {
        return open > 0;
    }

    /** Forgets every thing watched, dropping changes still open (another world, a rejoin). */
    public void forget() {
        watched.clear();
        open = 0;
    }

    private void giveUp(Watched w) {
        if (w.pShown < 0 ? frame - w.pKnownFrame > SwapLog.GIVE_UP : frame - w.pShownFrame > SwapLog.GIVE_UP) {
            close(w, w.pShown < 0 ? SwapLog.Outcome.UNSEEN : SwapLog.Outcome.NEVER_PAINTED, clock.getAsLong());
        }
    }

    private void close(Watched w, SwapLog.Outcome how, long now) {
        w.open = false;
        open--;
        log.record(SwapLog.Kind.W4, w.pKnown, w.pShown, now, w.pPlain, w.pGun, how);
    }
}
