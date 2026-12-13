package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleSupplier;

/**
 * An unlock-mode draw, one or ten at once, from one pool: worked out in full on a copy of the player's record, so a
 * draw that is refused, or a payment that falls short, changes nothing (the caller keeps the record only on
 * {@link Done}). The one function every way of drawing goes through: a spray can, a case, a series can, credits.
 *
 * <p>What comes out is new, always ({@code wear_min}, pattern and wear number 0): a draw unlocks a pattern for the
 * player, it does not make a gun. A pattern they already have is a duplicate; when the draw was paid with credits a
 * duplicate gives pigment by its grade (a can's never does), unless the pool's refunds are off ({@link FarmCheck}).
 * With {@code duplicates = false} a draw gives only patterns the player lacks, and one that needs more than are left is
 * refused. The pity counts per pool; a draw at or above its grade sets it back to 0.
 */
public final class UnlockDraw {
    private UnlockDraw() {
    }

    /** How a draw is paid. */
    public enum Payment {
        /** With credits, at the pool's price; duplicates give pigment. */
        CREDITS,
        /** With an item the caller takes away (a can, a case); duplicates give nothing. */
        ITEM
    }

    /** Why a draw did not happen. */
    public enum Refusal {
        /** The pool has nothing to draw. */
        EMPTY,
        /** {@code duplicates = false} and fewer new patterns are left than the draw gives. */
        NOTHING_NEW,
        /** Not enough credits. */
        CREDITS
    }

    /**
     * One pattern a draw gave.
     *
     * @param fresh   whether the player did not have it before this draw
     * @param pigment what the duplicate gave (0 for a new pattern)
     * @param forced  whether the pity forced its grade
     */
    public record Pull(String look, int grade, boolean fresh, long pigment, boolean forced) {
    }

    public sealed interface Result permits Done, Refused {
    }

    /**
     * @param record the player's record after the draw, to keep
     * @param cost   credits taken (0 when paid with an item)
     */
    public record Done(UnlockRecord record, List<Pull> pulls, long cost) implements Result {
        public Done {
            pulls = List.copyOf(pulls);
        }

        public long pigment() {
            return pulls.stream().mapToLong(Pull::pigment).sum();
        }
    }

    public record Refused(Refusal why) implements Result {
    }

    /**
     * @param count   1 or 10 (any count from 1 works; the price is {@code price} for 1, {@code ten_price} for 10, and
     *                {@code price} each otherwise)
     * @param refunds whether the pool's duplicates give pigment at all ({@link FarmCheck})
     * @param random  two numbers per pattern drawn: the grade, then the pattern within it
     */
    public static Result draw(UnlockRecord record, UnlockPool pool, UnlockRules rules, int count, Payment payment,
                              boolean refunds, DoubleSupplier random) {
        if (count < 1) {
            throw new IllegalArgumentException("count " + count);
        }
        if (pool.size() == 0) {
            return new Refused(Refusal.EMPTY);
        }
        Set<String> had = new LinkedHashSet<>(record.unlocked());
        if (!rules.duplicates() && newLeft(pool, had) < count) {
            return new Refused(Refusal.NOTHING_NEW);
        }
        long cost = 0;
        UnlockRecord r = record;
        if (payment == Payment.CREDITS) {
            cost = count == 10 ? rules.tenPrice() : rules.price() * count;
            if (r.balance("credits") < cost) {
                return new Refused(Refusal.CREDITS);
            }
            r = r.withBalance("credits", r.balance("credits") - cost);
        }
        PoolOdds odds = new PoolOdds(pool, rules.pity());
        int counter = r.pity(pool.key());
        List<Pull> pulls = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            boolean forced = odds.forces(counter);
            double[] chance = odds.next(counter);
            if (!rules.duplicates()) {
                // only grades with something new left
                for (int g = 1; g <= Finish.GRADES; g++) {
                    if (newIn(pool, g, had) == 0) {
                        chance[g - 1] = 0;
                    }
                }
                if (sum(chance) <= 0) {
                    // the pity's grades are all had: the draw goes on without it
                    chance = odds.next(0);
                    forced = false;
                    for (int g = 1; g <= Finish.GRADES; g++) {
                        if (newIn(pool, g, had) == 0) {
                            chance[g - 1] = 0;
                        }
                    }
                }
            }
            int grade = pick(chance, random.getAsDouble());
            List<String> candidates = pool.looks().get(grade);
            if (!rules.duplicates()) {
                candidates = candidates.stream().filter(l -> !had.contains(l)).toList();
            }
            String look = candidates.get(Math.min(candidates.size() - 1, (int) (random.getAsDouble() * candidates.size())));
            boolean fresh = had.add(look);
            long pigment = !fresh && payment == Payment.CREDITS && refunds ? rules.pigment().get(grade - 1) : 0;
            pulls.add(new Pull(look, grade, fresh, pigment, forced));
            counter = grade >= rules.pity().grade() ? 0 : counter + 1;
            if (fresh) {
                r = place(r.unlock(look), look, pool);
            }
            if (pigment > 0) {
                r = r.withBalance("pigment", Math.min(UnlockRecord.MOST, r.balance("pigment") + pigment));
            }
        }
        // a pity that cannot do anything here does not count either
        r = r.withPity(pool.key(), odds.pity() ? counter : 0);
        return new Done(r, pulls, cost);
    }

    /**
     * A pattern unlocked where nothing was chosen yet is put where it shows: one bound to a gun in that gun's choice,
     * any other as the choice for every gun.
     */
    static UnlockRecord place(UnlockRecord r, String look, UnlockPool pool) {
        String gun = pool.boundGuns().get(look);
        if (gun != null) {
            return r.guns().containsKey(gun) ? r : r.withGun(gun, new UnlockRecord.Look(look));
        }
        return r.fallback() != null ? r : r.withFallback(new UnlockRecord.Look(look));
    }

    static int newLeft(UnlockPool pool, Set<String> had) {
        int n = 0;
        for (int g = 1; g <= Finish.GRADES; g++) {
            n += newIn(pool, g, had);
        }
        return n;
    }

    private static int newIn(UnlockPool pool, int grade, Set<String> had) {
        List<String> looks = pool.looks().get(grade);
        if (looks == null || !(pool.weight(grade) > 0)) {
            return 0;
        }
        int n = 0;
        for (String l : looks) {
            n += had.contains(l) ? 0 : 1;
        }
        return n;
    }

    private static double sum(double[] w) {
        double t = 0;
        for (double x : w) {
            t += x;
        }
        return t;
    }

    /** A grade by the chances, the same walk the spray mode's roll takes. */
    static int pick(double[] chance, double random) {
        double left = random * sum(chance);
        int last = -1;
        for (int g = 1; g <= chance.length; g++) {
            if (!(chance[g - 1] > 0)) {
                continue;
            }
            last = g;
            left -= chance[g - 1];
            if (left < 0) {
                return g;
            }
        }
        return last;
    }
}
