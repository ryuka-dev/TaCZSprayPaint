package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * refused. The pity counts per pool, whatever pays; a draw at or above its grade sets it back to 0. A duplicate from
 * the draw the pity forces gives no pigment: cans could bring a pool's count to its last draw and credits pay for that
 * one alone, turning cans into pigment.
 */
public final class UnlockDraw {
    private UnlockDraw() {
    }

    /** For {@code seen} where nobody was shown a price first (a command, a can): any price is right. */
    public static final long UNSEEN = -1;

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
        /** It costs something else now than the player was shown. */
        PRICE_CHANGED,
        /** Not enough credits. */
        CREDITS,
        /** The player's record holds no more (unlocked looks, or pools with a pity count). */
        FULL
    }

    /** What a look just unlocked was put on, by {@link #place}. */
    public enum Applied {
        /** On nothing: the choices the player has stay. */
        NONE,
        /** On every gun. */
        EVERY_GUN,
        /** On the one gun it is for. */
        ITS_GUN
    }

    /**
     * One pattern a draw gave.
     *
     * @param fresh   whether the player did not have it before this draw
     * @param pigment what the duplicate gave (0 for a new pattern)
     * @param forced  whether the pity forced its grade
     * @param applied what unlocking it put it on (nothing for one the player had)
     */
    public record Pull(String look, int grade, boolean fresh, long pigment, boolean forced, Applied applied) {
        public Pull {
            if (applied != Applied.NONE && !fresh) {
                throw new IllegalArgumentException("a look the player had is put on nothing");
            }
        }

        /** The same with other pigment, for a duplicate other mods had their say on. */
        public Pull withPigment(long pigment) {
            return new Pull(look, grade, fresh, pigment, forced, applied);
        }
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
     * @param bound   the looks bound to one gun, to that gun: the whole table's ({@link UnlockPools#bound}), not the
     *                pool's, since what the player has already may come from another
     * @param count   1 or 10 (any count from 1 works; the price is {@code price} for 1, {@code ten_price} for 10, and
     *                {@code price} each otherwise)
     * @param refunds whether the pool's duplicates give pigment at all ({@link FarmCheck})
     * @param random  two numbers per pattern drawn, each from 0 to 1 (1 left out): the grade, then the pattern
     *                within it; one outside is taken as the nearest end
     */
    public static Result draw(UnlockRecord record, UnlockPool pool, Map<String, String> bound, UnlockRules rules,
                              int count, Payment payment, boolean refunds, DoubleSupplier random) {
        return draw(record, pool, bound, rules, rules.price(), rules.tenPrice(), count, UNSEEN, payment, refunds, true,
                random);
    }

    /**
     * The same at a pool's own prices ({@code price} for one, {@code tenPrice} for ten); with {@code payPigment}
     * false the pigment each pull gives is in the pulls but not yet in the record, for the caller to add (after
     * telling other mods, which may change it).
     *
     * @param seen what the player was shown it costs, or {@link #UNSEEN}: prices change with a reload, and nobody pays
     *             one they were not shown
     */
    public static Result draw(UnlockRecord record, UnlockPool pool, Map<String, String> bound, UnlockRules rules,
                              long price, long tenPrice, int count, long seen, Payment payment, boolean refunds,
                              boolean payPigment, DoubleSupplier random) {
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
        // every pull could be new, and the pool may need a count of its own: refuse what the record could not hold
        if (record.unlocked().size() + (long) count > UnlockRecord.MAX_UNLOCKED
                || !record.pity().containsKey(pool.key()) && record.pity().size() >= UnlockRecord.MAX_KEYS) {
            return new Refused(Refusal.FULL);
        }
        long cost = 0;
        UnlockRecord r = record;
        if (payment == Payment.CREDITS) {
            cost = count == 10 ? tenPrice : price * count;
            if (seen != UNSEEN && seen != cost) {
                return new Refused(Refusal.PRICE_CHANGED);
            }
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
                    chance = odds.normal();
                    forced = false;
                    for (int g = 1; g <= Finish.GRADES; g++) {
                        if (newIn(pool, g, had) == 0) {
                            chance[g - 1] = 0;
                        }
                    }
                }
            }
            int grade = pick(chance, unit(random.getAsDouble()));
            if (grade < 1) {
                throw new IllegalStateException("nothing to draw from pool " + pool.key());
            }
            List<String> candidates = pool.looks().get(grade);
            if (!rules.duplicates()) {
                candidates = candidates.stream().filter(l -> !had.contains(l)).toList();
            }
            String look = candidates.get((int) (unit(random.getAsDouble()) * candidates.size()));
            boolean fresh = had.add(look);
            long pigment = !fresh && !forced && payment == Payment.CREDITS && refunds
                    ? rules.pigment().get(grade - 1) : 0;
            Applied applied = Applied.NONE;
            if (fresh) {
                UnlockRecord unlocked = r.unlock(look);
                r = place(unlocked, look, bound);
                applied = applied(unlocked, r);
            }
            pulls.add(new Pull(look, grade, fresh, pigment, forced, applied));
            counter = grade >= rules.pity().grade() ? 0 : counter + 1;
            if (pigment > 0 && payPigment) {
                r = r.withBalance("pigment", Math.min(UnlockRecord.MOST, r.balance("pigment") + pigment));
            }
        }
        // a pity that cannot do anything here (off, or no pattern of its grade) does not count, but keeps the count it
        // had for when it can again
        if (odds.pity()) {
            r = r.withPity(pool.key(), counter);
        }
        return new Done(r, pulls, cost);
    }

    /**
     * A pattern just unlocked ({@code r} has it) is put where it shows, so the first unlock is seen at once: one bound to
     * a gun in that gun's choice when the gun has none; the player's first one that is not bound as the choice for
     * every gun (the first unlock, or the first after unlocks that were each bound to a gun). A player who chose to see
     * the guns as they are later is not overruled. A player whose guns' choices are full gets none for this gun.
     *
     * @param bound the looks bound to one gun, to that gun, of the whole table: a pool knows only its own, and would
     *              take a bound look another pool gave for the player's first one for every gun
     */
    public static UnlockRecord place(UnlockRecord r, String look, Map<String, String> bound) {
        String gun = bound.get(look);
        if (gun != null) {
            return r.guns().containsKey(gun) || r.guns().size() >= UnlockRecord.MAX_GUNS ? r
                    : r.withGun(gun, new UnlockRecord.Look(look));
        }
        boolean first = r.unlocked().stream().allMatch(l -> l.equals(look) || bound.containsKey(l));
        return r.fallback() != null || !first ? r : r.withFallback(new UnlockRecord.Look(look));
    }

    /** What {@link #place} did, from the record it was given and the one it gave. */
    static Applied applied(UnlockRecord before, UnlockRecord after) {
        if (!Objects.equals(before.fallback(), after.fallback())) {
            return Applied.EVERY_GUN;
        }
        return before.guns().size() == after.guns().size() ? Applied.NONE : Applied.ITS_GUN;
    }

    /** The same, what is bound taken from {@code every}: a pool of every look of the table, at any grade. */
    public static UnlockRecord place(UnlockRecord r, String look, UnlockPool every) {
        return place(r, look, every.boundGuns());
    }

    /** A random number as a draw takes it: from 0 to just under 1 (NaN as 0). */
    static double unit(double x) {
        return x > 0 ? Math.min(x, Math.nextDown(1.0)) : 0;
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
