package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Moment;
import io.github.ryukadev.taczspray.Reactions;

import javax.annotation.Nullable;

/**
 * The clocks a finish's time lines play on, one for each {@link Moment}: started when the thing happens to a gun,
 * read by whatever draws that gun. One gun at a time, the one in the player's own hand.
 *
 * <p>Once begun a time line plays to its end, whatever becomes of what began it. A moment that comes again while its
 * time line still plays changes nothing.
 *
 * @param <S> what tells one gun's finish from another's
 */
public final class MomentClock<S> {
    private static final Moment[] MOMENTS = Moment.values();

    @Nullable
    private S subject;
    private final boolean[] on = new boolean[MOMENTS.length];
    private final long[] began = new long[MOMENTS.length];
    private final long[] lasts = new long[MOMENTS.length];

    /**
     * A moment came.
     *
     * @param seconds how long the subject's time line for it plays
     * @return whether its clock was started, which it is not while its time line still plays
     */
    public boolean began(S subject, Moment moment, double seconds, long nowMillis) {
        if (!subject.equals(this.subject)) {
            stop();
            this.subject = subject;
        }
        int i = moment.ordinal();
        if (on[i] && nowMillis - began[i] <= lasts[i]) {
            return false;
        }
        on[i] = true;
        began[i] = nowMillis;
        lasts[i] = Math.round(seconds * 1000);
        return true;
    }

    /** Seconds since a moment came to the subject; NaN when its time line for it is not playing. */
    public double seconds(S subject, Moment moment, long nowMillis) {
        int i = moment.ordinal();
        if (!subject.equals(this.subject) || !on[i]) {
            return Double.NaN;
        }
        long passed = nowMillis - began[i];
        if (passed < 0 || passed > lasts[i]) {
            return Double.NaN;
        }
        return passed / 1000.0;
    }

    /** Everything that is playing for the subject just now. */
    public Reactions.Playing playing(S subject, long nowMillis) {
        if (!subject.equals(this.subject)) {
            return Reactions.Playing.NOTHING;
        }
        Reactions.Playing playing = null;
        for (Moment m : MOMENTS) {
            double seconds = seconds(subject, m, nowMillis);
            if (!Double.isNaN(seconds)) {
                playing = (playing == null ? new Reactions.Playing() : playing).with(m, seconds, began[m.ordinal()]);
            }
        }
        return playing == null ? Reactions.Playing.NOTHING : playing;
    }

    /** The gun is no longer the one in hand: nothing plays. */
    public void stop() {
        subject = null;
        java.util.Arrays.fill(on, false);
    }
}
