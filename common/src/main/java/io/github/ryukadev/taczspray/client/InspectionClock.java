package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;

/**
 * The clock a finish's {@code on_inspect} time line plays on: started when an inspection of a gun begins, read by
 * whatever draws that gun. One gun at a time, the one in the player's own hand.
 *
 * <p>Once begun a time line plays to its end, whatever becomes of the inspection, and beginning again meanwhile
 * changes nothing: its motions end where they began, and cut short or begun anew they would jump.
 *
 * @param <S> what tells one gun's finish from another's
 */
public final class InspectionClock<S> {
    @Nullable
    private S subject;
    private long began;
    private long lasts;

    /**
     * An inspection began.
     *
     * @param seconds how long the subject's time line plays
     * @return whether the clock was started, which it is not while the same subject's time line still plays
     */
    public boolean began(S subject, double seconds, long nowMillis) {
        if (subject.equals(this.subject) && nowMillis - began <= lasts) {
            return false;
        }
        this.subject = subject;
        this.began = nowMillis;
        this.lasts = Math.round(seconds * 1000);
        return true;
    }

    /** Seconds since the subject's inspection began; NaN when its time line is not playing. */
    public double seconds(S subject, long nowMillis) {
        if (!subject.equals(this.subject)) {
            return Double.NaN;
        }
        long passed = nowMillis - began;
        if (passed < 0 || passed > lasts) {
            return Double.NaN;
        }
        return passed / 1000.0;
    }

    /** The gun is no longer the one in hand: nothing plays. */
    public void stop() {
        subject = null;
    }
}
