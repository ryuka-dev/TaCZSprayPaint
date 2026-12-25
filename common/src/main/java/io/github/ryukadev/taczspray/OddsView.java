package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * What {@code /taczspray odds} says about a pool, worked out exactly with {@link PoolOdds}: each grade's chance on a
 * draw the pity does not force and in the long run (pity included), every pattern's (a grade's chance shared by its
 * patterns, since a grade's patterns are drawn alike), and for one player how many are missing, the chance the next
 * draw is new and how many draws the pity is away. For admins also what a duplicate gives back and where an exchange
 * the owner adds of their own would start to lose: what the mod checks itself ({@link FarmCheck}).
 *
 * @param base     each grade's chance on a draw the pity does not force
 * @param longRun  each grade's chance per draw in the long run, pity included (the same as base without a pity)
 * @param looks    every pattern of the pool, rarest grade first
 * @param personal the player's line, or null when asked without one
 * @param admin    the numbers for admins, or null when not asked for
 */
public record OddsView(String pool, int size, boolean pity, int pityGrade, int pityDraws, double[] base,
                       double[] longRun, List<LookChance> looks, @Nullable Personal personal, @Nullable Admin admin) {

    /** @param gun the one gun the pattern is for, or null */
    public record LookChance(String look, int grade, double base, double longRun, @Nullable String gun) {
    }

    /**
     * @param missing   patterns of the pool the player does not have
     * @param nextNew   the chance the next draw (as one paid with credits would be) gives one of them
     * @param untilPity draws until the pity gives one at its grade at the latest, counting that one; 0 without a pity
     */
    public record Personal(int missing, double nextNew, int untilPity) {
    }

    /**
     * @param refunds         whether duplicates from this pool give pigment (the farm check left it on)
     * @param pigmentPerDraw  pigment a draw paid with credits gives back on average once every pattern is had
     * @param creditsPerDraw  the same as credits, through the pigment-to-credits exchange (0 when that is off)
     * @param limit           what the farm check lets come back per draw at most: {@link FarmCheck#MARGIN} of the
     *                        cheaper of a single draw and a tenth of ten
     * @param breakEven       credits a pigment may be worth, in an exchange the owner adds of their own, before a
     *                        draw gives back more than {@code limit}; infinite when a draw gives no pigment
     * @param least           with refunds off, the prices that would turn them on ({@link FarmCheck#least}); null when
     *                        they are on, or when no price would
     */
    public record Admin(boolean refunds, double pigmentPerDraw, double creditsPerDraw, double limit, double breakEven,
                        @Nullable FarmCheck.Least least) {
    }

    public static OddsView of(UnlockPool pool, UnlockRules rules, boolean refunds, @Nullable UnlockRecord player,
                              boolean admin) {
        return of(pool, rules, rules.price(), rules.tenPrice(), refunds, player, admin);
    }

    /** At a pool's own prices ({@code price} for a draw, {@code tenPrice} for ten). */
    public static OddsView of(UnlockPool pool, UnlockRules rules, long price, long tenPrice, boolean refunds,
                              @Nullable UnlockRecord player, boolean admin) {
        return player == null ? of(pool, rules, price, tenPrice, refunds, false, 0, look -> false, admin)
                : of(pool, rules, price, tenPrice, refunds, true, player.pity(pool.key()), player::has, admin);
    }

    /**
     * For a player known only by what counts here, as a client knows its own.
     *
     * @param counter draws from this pool since its pity last came
     * @param has     the looks they have
     */
    public static OddsView of(UnlockPool pool, UnlockRules rules, long price, long tenPrice, boolean refunds,
                              int counter, Predicate<String> has) {
        return of(pool, rules, price, tenPrice, refunds, true, counter, has, false);
    }

    private static OddsView of(UnlockPool pool, UnlockRules rules, long price, long tenPrice, boolean refunds,
                               boolean player, int counter, Predicate<String> has, boolean admin) {
        PoolOdds odds = new PoolOdds(pool, rules.pity());
        double[] base = odds.normal();
        double[] longRun = odds.longRun();
        List<LookChance> looks = new ArrayList<>();
        for (int g = Finish.GRADES; g >= 1; g--) {
            List<String> in = pool.looks().getOrDefault(g, List.of());
            for (String look : in) {
                looks.add(new LookChance(look, g, base[g - 1] / in.size(), longRun[g - 1] / in.size(),
                        pool.boundGuns().get(look)));
            }
        }
        Personal personal = player ? personal(pool, rules, odds, counter, has) : null;
        Admin numbers = null;
        if (admin) {
            double pigment = refunds && rules.duplicates() ? odds.refundPerDraw(rules) : 0;
            double limit = FarmCheck.MARGIN * Math.min(price, tenPrice / 10.0);
            numbers = new Admin(refunds, pigment, pigment * FarmCheck.creditsPerPigment(rules), limit,
                    pigment > 0 ? limit / pigment : Double.POSITIVE_INFINITY,
                    refunds ? null : FarmCheck.least(pool, rules));
        }
        return new OddsView(pool.key(), pool.size(), odds.pity(), rules.pity().grade(), rules.pity().draws(), base,
                longRun, looks, personal, numbers);
    }

    private static Personal personal(UnlockPool pool, UnlockRules rules, PoolOdds odds, int counter,
                                     Predicate<String> has) {
        int missing = 0;
        double nextNew = 0;
        double[] next = odds.next(counter);
        for (int g = 1; g <= Finish.GRADES; g++) {
            List<String> in = pool.looks().getOrDefault(g, List.of());
            long had = in.stream().filter(has).count();
            missing += in.size() - (int) had;
            if (!in.isEmpty()) {
                nextNew += next[g - 1] * (in.size() - had) / in.size();
            }
        }
        if (!rules.duplicates()) {
            // only new ones are drawn while there are any
            nextNew = missing > 0 ? 1 : 0;
        }
        return new Personal(missing, nextNew, odds.pity() ? Math.max(1, rules.pity().draws() - counter) : 0);
    }
}
