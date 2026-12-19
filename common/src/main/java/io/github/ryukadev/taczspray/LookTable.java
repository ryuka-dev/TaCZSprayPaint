package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Which looks of the server's finish table go on which guns, and what a client needs to draw one it picks there: each
 * gun's type, whether a look is bound to one gun, its grade, and the finish it is on each gun (its id and the wear it
 * starts at). Worked out on the server from the finish table ({@link #of}) and sent with the catalog as it is
 * ({@link UnlockWire#encodeTable}): the server checks requests against the same value the clients pick from.
 *
 * <p>A look's finish on a gun is {@code <gun's path>_<look>} at the look's own starting wear, as nearly every one is;
 * one that is not (a data pack may name a finish as it likes, an owner's finish may start at another wear) is kept as
 * an {@link Odd} for that gun. Every finish this gives can be made: its id and look are finish names, its grade and wear
 * in range. A value that would break that is refused whole ({@link IllegalArgumentException}).
 */
public final class LookTable {
    public static final LookTable NONE = new LookTable(Map.of(), Map.of());

    /**
     * One look of the table.
     *
     * @param guns    the guns it goes on
     * @param bound   it is bound to its one gun (a finish painted for that gun): only that gun's own choice may show it
     * @param grade   1 to 5
     * @param wearMin the wear its finish starts at, on every gun but the odd ones
     * @param odd     the guns its finish is not the usual one on
     */
    public record Entry(Set<String> guns, boolean bound, int grade, double wearMin, Map<String, Odd> odd) {
        public Entry {
            guns = Collections.unmodifiableSet(new LinkedHashSet<>(guns));
            if (bound && guns.size() != 1) {
                throw new IllegalArgumentException("a bound look on " + guns.size() + " guns");
            }
            if (grade < 1 || grade > Finish.GRADES) {
                throw new IllegalArgumentException("grade " + grade);
            }
            checkWear(wearMin);
            for (Map.Entry<String, Odd> o : odd.entrySet()) {
                if (!guns.contains(o.getKey())) {
                    throw new IllegalArgumentException("an odd finish on a gun the look is not on");
                }
            }
            odd = Collections.unmodifiableMap(new LinkedHashMap<>(odd));
        }
    }

    /** A look's finish on one gun, when it is not {@code <gun's path>_<look>} at the look's starting wear. */
    public record Odd(String id, double wearMin) {
        public Odd {
            if (!Finish.NAME.matcher(id).matches()) {
                throw new IllegalArgumentException("finish id " + UnlockRecord.quote(id));
            }
            checkWear(wearMin);
        }
    }

    private final Map<String, String> typeOf;
    private final Map<String, Entry> looks;
    private final Map<String, Set<String>> gunsOfLook;
    private final Map<String, String> bound;
    private final Map<String, Set<String>> looksOn;

    /**
     * @param typeOf each gun of the table that has a type, to it (no other guns)
     * @param looks  each look, by name
     */
    public LookTable(Map<String, String> typeOf, Map<String, Entry> looks) {
        Map<String, Entry> l = new LinkedHashMap<>();
        Map<String, Set<String>> gunsOf = new LinkedHashMap<>();
        Map<String, String> b = new LinkedHashMap<>();
        Map<String, Set<String>> on = new HashMap<>();
        looks.forEach((look, e) -> {
            if (!UnlockRecord.LOOK.matcher(look).matches() || !Finish.NAME.matcher(look).matches()) {
                throw new IllegalArgumentException("look " + UnlockRecord.quote(look));
            }
            Map<String, Odd> odd = new LinkedHashMap<>();
            for (String gun : e.guns()) {
                if (!UnlockRecord.GUN.matcher(gun).matches()) {
                    throw new IllegalArgumentException("gun " + UnlockRecord.quote(gun));
                }
                Odd o = e.odd().get(gun);
                // one the same as the usual is no odd one: kept out, so that equal tables are equal values
                if (o != null && !(o.id().equals(usualId(gun, look)) && same(o.wearMin(), e.wearMin()))) {
                    odd.put(gun, o);
                } else if (!Finish.NAME.matcher(usualId(gun, look)).matches()) {
                    throw new IllegalArgumentException("finish id " + UnlockRecord.quote(usualId(gun, look)));
                }
                on.computeIfAbsent(gun, x -> new LinkedHashSet<>()).add(look);
            }
            Entry kept = new Entry(e.guns(), e.bound(), e.grade(), e.wearMin(), odd);
            l.put(look, kept);
            gunsOf.put(look, kept.guns());
            if (kept.bound()) {
                b.put(look, kept.guns().iterator().next());
            }
        });
        typeOf.forEach((gun, type) -> {
            if (!on.containsKey(gun)) {
                throw new IllegalArgumentException("a type for gun " + UnlockRecord.quote(gun) + ", not in the table");
            }
            if (type == null || !UnlockRecord.TYPE.matcher(type).matches()) {
                throw new IllegalArgumentException("gun type " + UnlockRecord.quote(String.valueOf(type)));
            }
        });
        on.replaceAll((gun, s) -> Collections.unmodifiableSet(s));
        this.typeOf = Collections.unmodifiableMap(new LinkedHashMap<>(typeOf));
        this.looks = Collections.unmodifiableMap(l);
        this.gunsOfLook = Collections.unmodifiableMap(gunsOf);
        this.bound = Collections.unmodifiableMap(b);
        this.looksOn = on;
    }

    /**
     * The table from the finish table: each look on the guns it has rows for, of those a record can hold (a row for any
     * other gun or look is left out); a look's grade the lowest of its rows; a look whose rows are all on one gun
     * (counting every row, as a can of one finish does) is bound to it; the finish of a look on a gun the first row of
     * the two; a look's starting wear the one most of its guns have (the lowest of those as many).
     *
     * @param serverGuns the server's guns to their types, as {@link UnlockFacts} has them: of these, the table's
     */
    public static LookTable of(FinishTable table, Map<String, String> serverGuns) {
        Map<String, Map<String, FinishTable.Entry>> rows = new TreeMap<>();
        Map<String, Integer> grade = new HashMap<>();
        for (FinishTable.Entry e : table.entries()) {
            // a finish of the table has a finish's name and look (FinishTable checks): a record must hold them too
            if (UnlockRecord.GUN.matcher(e.gun()).matches() && UnlockRecord.LOOK.matcher(e.look()).matches()
                    && Finish.NAME.matcher(e.look()).matches() && Finish.NAME.matcher(e.id()).matches()) {
                rows.computeIfAbsent(e.look(), x -> new TreeMap<>()).putIfAbsent(e.gun(), e);
                grade.merge(e.look(), e.grade(), Math::min);
            }
        }
        Map<String, String> bound = UnlockPool.of("look", table, new FinishTable.Pool(null, ANY_GRADE), p -> { })
                .boundGuns();
        Map<String, Entry> looks = new LinkedHashMap<>();
        Set<String> guns = new TreeSet<>();
        rows.forEach((look, byGun) -> {
            double usual = mostCommonWear(byGun.values());
            Map<String, Odd> odd = new LinkedHashMap<>();
            byGun.forEach((gun, e) -> {
                if (!e.id().equals(usualId(gun, look)) || !same(e.wearMin(), usual)) {
                    odd.put(gun, new Odd(e.id(), e.wearMin()));
                }
            });
            String to = bound.get(look);
            looks.put(look, new Entry(byGun.keySet(), to != null && byGun.size() == 1 && byGun.containsKey(to),
                    grade.get(look), usual, odd));
            guns.addAll(byGun.keySet());
        });
        Map<String, String> typeOf = new TreeMap<>();
        for (String gun : guns) {
            String type = serverGuns.get(gun);
            if (type != null && UnlockRecord.TYPE.matcher(type).matches()) {
                typeOf.put(gun, type);
            }
        }
        return new LookTable(typeOf, looks);
    }

    private static final double[] ANY_GRADE = {1, 1, 1, 1, 1};

    private static double mostCommonWear(Iterable<FinishTable.Entry> rows) {
        Map<Long, Integer> count = new TreeMap<>();
        for (FinishTable.Entry e : rows) {
            count.merge(Double.doubleToLongBits(e.wearMin()), 1, Integer::sum);
        }
        double best = 0;
        int most = 0;
        for (Map.Entry<Long, Integer> c : count.entrySet()) {
            double w = Double.longBitsToDouble(c.getKey());
            if (c.getValue() > most || c.getValue() == most && w < best) {
                best = w;
                most = c.getValue();
            }
        }
        return best;
    }

    /** {@code <gun's path>_<look>}: the id the finish of a look on a gun has unless the table says otherwise. */
    public static String usualId(String gun, String look) {
        return gun.substring(gun.indexOf(':') + 1) + "_" + look;
    }

    private static boolean same(double a, double b) {
        return Double.doubleToLongBits(a) == Double.doubleToLongBits(b);
    }

    private static void checkWear(double wear) {
        if (!(wear >= 0 && wear <= 1)) {
            throw new IllegalArgumentException("wear " + wear);
        }
    }

    // --- what clients ask

    /** Each look, by name. */
    public Map<String, Entry> looks() {
        return looks;
    }

    /** Each gun of the table that has a type, to it. */
    public Map<String, String> typeOf() {
        return typeOf;
    }

    /** The gun's type; null when it has none, or is not in the table. */
    @Nullable
    public String typeOf(String gun) {
        return typeOf.get(gun);
    }

    /** Every look to the guns it goes on. */
    public Map<String, Set<String>> gunsOfLook() {
        return gunsOfLook;
    }

    /** A look bound to one gun, to that gun. */
    public Map<String, String> bound() {
        return bound;
    }

    public boolean bound(String look) {
        return bound.containsKey(look);
    }

    public boolean inTable(String look) {
        return looks.containsKey(look);
    }

    /** Whether the table has {@code look} on {@code gun}. */
    public boolean on(String look, String gun) {
        Entry e = looks.get(look);
        return e != null && e.guns().contains(gun);
    }

    /** The looks on a gun; none for a gun not in the table. */
    public Set<String> looksOn(String gun) {
        return looksOn.getOrDefault(gun, Set.of());
    }

    /** The id of the look's finish on the gun; only for a look that is {@link #on} it. */
    public String id(String look, String gun) {
        Odd o = looks.get(look).odd().get(gun);
        return o != null ? o.id() : usualId(gun, look);
    }

    /** The wear the look's finish starts at on the gun; only for a look that is {@link #on} it. */
    public double wearMin(String look, String gun) {
        Entry e = looks.get(look);
        Odd o = e.odd().get(gun);
        return o != null ? o.wearMin() : e.wearMin();
    }

    /** The look's grade; only for a look in the table. */
    public int grade(String look) {
        return looks.get(look).grade();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LookTable t && typeOf.equals(t.typeOf) && looks.equals(t.looks);
    }

    @Override
    public int hashCode() {
        return typeOf.hashCode() * 31 + looks.hashCode();
    }

    @Override
    public String toString() {
        return "LookTable[" + looks.size() + " looks on " + looksOn.size() + " guns]";
    }
}
