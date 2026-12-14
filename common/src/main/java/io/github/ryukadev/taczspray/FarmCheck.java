package io.github.ryukadev.taczspray;

import java.util.function.Consumer;

/**
 * Whether a pool's duplicates may give pigment: once a player has every pattern, every draw is a duplicate, and its
 * pigment, turned into credits, must stay well under what the draw cost, or credits would grow by drawing. Checked when
 * the rules load, with the owner's own pity (the long-run odds include it): for one draw and for ten,
 * {@code expected pigment x credits per pigment x draws < price x 0.8}. A pool that fails has its refunds turned off
 * (only that pool; the rest of the rules stay). With the pigment-to-credits exchange off nothing can be farmed. The
 * draw the pity forces gives no pigment, so every draw paid with credits, whenever it falls among cans, gives back at
 * most what a draw the pity does not force does: that is what is checked, and the pity does not change it.
 */
public final class FarmCheck {
    /** At most this share of a draw's price may come back. */
    public static final double MARGIN = 0.8;

    private FarmCheck() {
    }

    /**
     * Credits one pigment is worth through the exchange, or 0 when the exchange is off. The exchange's rate, the same
     * for every pool: a pool with a price of its own is checked against that price with this rate.
     */
    public static double creditsPerPigment(UnlockRules rules) {
        return rules.creditsExchange() ? rules.price() * rules.creditsPercent() / 100.0 : 0;
    }

    /**
     * Whether the pool's refunds may stay on; a pool that fails is told to {@code problems} with the numbers.
     */
    public static boolean refunds(UnlockPool pool, UnlockRules rules, Consumer<String> problems) {
        return refunds(pool, rules, rules.price(), rules.tenPrice(), problems);
    }

    /**
     * The same for a pool whose draws cost {@code price} and {@code tenPrice} (a series' own prices); pigment is worth
     * what the rules' exchange says.
     */
    public static boolean refunds(UnlockPool pool, UnlockRules rules, long price, long tenPrice,
                                  Consumer<String> problems) {
        if (pool.size() == 0 || !rules.duplicates()) {
            return true;
        }
        double back = new PoolOdds(pool, rules.pity()).refundPerDraw(rules) * creditsPerPigment(rules);
        boolean one = back < price * MARGIN;
        boolean ten = back * 10 < tenPrice * MARGIN;
        if (!one || !ten) {
            problems.accept(String.format(java.util.Locale.ROOT, "pool %s: once every pattern is had, a draw gives back "
                    + "%.2f credits' worth of pigment on average (%.2f for ten), more than %.0f%% of the price (%d, %d "
                    + "for ten); its duplicates give no pigment until the prices, pigment or pity are changed",
                    pool.key(), back, back * 10, MARGIN * 100, price, tenPrice));
            return false;
        }
        return true;
    }

    /**
     * Pigment a credit buys in the long run, drawing from this pool (for the warning when a cheap pool gives far more
     * pigment per credit than the plain one).
     */
    public static double pigmentPerCredit(UnlockPool pool, UnlockRules rules) {
        if (!rules.duplicates()) {
            return 0;
        }
        // at the cheaper of a single draw and a tenth of ten
        return new PoolOdds(pool, rules.pity()).refundPerDraw(rules) / Math.min(rules.price(), rules.tenPrice() / 10.0);
    }
}
