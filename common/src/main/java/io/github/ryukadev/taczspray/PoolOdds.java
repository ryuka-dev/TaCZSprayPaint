package io.github.ryukadev.taczspray;

/**
 * The odds of an unlock-mode pool with its pity, worked out exactly (no simulation): the pity counter is a chain that
 * goes up by one on each draw below the pity grade and back to 0 on one at or above it, and the last count forces one.
 * Used for {@code /taczspray odds} and to check a pool cannot be farmed ({@link FarmCheck}).
 */
public final class PoolOdds {
    private final double[] normal;
    private final double[] forced;
    /** Whether the pity can do anything here: it is on, and the pool has a pattern at or above its grade. */
    private final boolean pity;
    private final int draws;
    /** In the long run, the chance of each grade per draw. */
    private final double[] longRun;

    public PoolOdds(UnlockPool pool, UnlockRules.Pity pity) {
        normal = new double[Finish.GRADES];
        double total = 0;
        for (int g = 1; g <= Finish.GRADES; g++) {
            normal[g - 1] = pool.weight(g);
            total += normal[g - 1];
        }
        if (!(total > 0)) {
            throw new IllegalArgumentException("pool " + pool.key() + " has nothing to draw");
        }
        double high = 0;
        forced = new double[Finish.GRADES];
        for (int g = 1; g <= Finish.GRADES; g++) {
            normal[g - 1] /= total;
            if (g >= pity.grade()) {
                forced[g - 1] = normal[g - 1];
                high += normal[g - 1];
            }
        }
        this.pity = pity.on() && high > 0;
        this.draws = pity.draws();
        if (this.pity) {
            for (int g = 0; g < Finish.GRADES; g++) {
                forced[g] /= high;
            }
        }
        // the counter's long-run distribution: P(c) ~ (1 - h)^c for c below draws, h the chance of a hit when not
        // forced; the forced draw is the last count
        longRun = new double[Finish.GRADES];
        if (!this.pity) {
            System.arraycopy(normal, 0, longRun, 0, Finish.GRADES);
        } else {
            double miss = 1 - high;
            double weightNormal = 0;
            double stay = 1;
            for (int c = 0; c < draws - 1; c++) {
                weightNormal += stay;
                stay *= miss;
            }
            double weightForced = stay;
            double sum = weightNormal + weightForced;
            for (int g = 0; g < Finish.GRADES; g++) {
                longRun[g] = (weightNormal * normal[g] + weightForced * forced[g]) / sum;
            }
        }
    }

    /** The chance of each grade on a draw the pity does not force. */
    public double[] normal() {
        return normal.clone();
    }

    /** The chance of each grade on the next draw, for a player whose counter in this pool is at {@code counter}. */
    public double[] next(int counter) {
        return (pity && counter >= draws - 1 ? forced : normal).clone();
    }

    /** Whether the pity does anything in this pool. */
    public boolean pity() {
        return pity;
    }

    /** Whether this draw is the forced one. */
    public boolean forces(int counter) {
        return pity && counter >= draws - 1;
    }

    /** In the long run, the chance of each grade per draw (pity included). */
    public double[] longRun() {
        return longRun.clone();
    }

    /**
     * What a draw paid with credits gives back, at most, once every pattern of the pool is had (every draw a
     * duplicate): a draw the pity does not force, since a forced one gives no pigment ({@link UnlockDraw}).
     */
    public double refundPerDraw(UnlockRules rules) {
        double e = 0;
        for (int g = 1; g <= Finish.GRADES; g++) {
            e += normal[g - 1] * rules.pigment().get(g - 1);
        }
        return e;
    }
}
