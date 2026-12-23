package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
 * <p>The server's guns the finish table has no rows for (another gun pack's, or ones TaCZ has added since) are in it
 * too, as {@link #packGuns}: each {@link Entry#onPackGuns} look goes on every one of them, at the look's own grade and
 * starting wear. They are told once and not look by look, since a server may have a thousand; what such a finish is
 * called is each client's own business ({@link io.github.ryukadev.taczspray.client.GunKeyTable}), so it has no id here.
 *
 * <p>A look's finish on a gun of the table is {@code <gun's path>_<look>} at the look's own starting wear, as nearly
 * every one is; one that is not (a data pack may name a finish as it likes, an owner's finish may start at another
 * wear) is kept as an {@link Odd} for that gun. Every finish this gives can be made: its id and look are finish names,
 * its grade and wear in range. A value that would break that is refused whole ({@link IllegalArgumentException}).
 */
public final class LookTable {
    public static final LookTable NONE = new LookTable(Map.of(), Map.of());
    /** At most this many guns without rows are taken, in the order of their names; the rest have no looks. */
    public static final int MOST_PACK_GUNS = 4096;
    /** And their names together are at most this long, so that they leave the table its room in the catalog. */
    public static final int PACK_GUN_CHARS = 256 << 10;
    /** The longest name of a look that goes on such guns: what a client calls the finish has to fit a finish's name. */
    public static final int PACK_LOOK = 48;

    /**
     * One look of the table.
     *
     * @param guns    the guns it goes on
     * @param bound   it is bound to its one gun (a finish painted for that gun): only that gun's own layer may name
     *                it, while a random pick in any layer takes it on that gun like any other look
     * @param grade   1 to 5
     * @param wearMin the wear its finish starts at, on every gun but the odd ones
     * @param odd     the guns its finish is not the usual one on
     * @param onPackGuns whether it also goes on every one of the table's {@link #packGuns}: never a bound one
     */
    public record Entry(Set<String> guns, boolean bound, int grade, double wearMin, Map<String, Odd> odd,
                        boolean onPackGuns) {
        /** A look of the table's own guns only. */
        public Entry(Set<String> guns, boolean bound, int grade, double wearMin, Map<String, Odd> odd) {
            this(guns, bound, grade, wearMin, odd, false);
        }

        public Entry {
            guns = LookTable.guns(guns);
            if (bound && guns.size() != 1) {
                throw new IllegalArgumentException("a bound look on " + guns.size() + " guns");
            }
            if (bound && onPackGuns) {
                throw new IllegalArgumentException("a bound look on other guns");
            }
            if (grade < 1 || grade > Finish.GRADES) {
                throw new IllegalArgumentException("grade " + grade);
            }
            checkWear(wearMin);
            wearMin = plain(wearMin);
            for (Map.Entry<String, Odd> o : odd.entrySet()) {
                if (!guns.contains(o.getKey())) {
                    throw new IllegalArgumentException("an odd finish on a gun the look is not on");
                }
            }
            odd = odd.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(odd));
        }
    }

    /**
     * The guns of a look, as an {@link Entry} holds them: unchangeable, in the order given. A set that is one already is
     * taken as it is, not copied, so that the looks on every gun of a table share one, and an entry made again from
     * another keeps its set: a table's size is then its guns and looks, not every look on every gun over again.
     */
    public static Set<String> guns(Collection<String> guns) {
        return guns instanceof GunSet held ? held : new GunSet(guns);
    }

    private static final class GunSet extends AbstractSet<String> {
        private final Set<String> guns;
        private int hash;

        GunSet(Collection<String> guns) {
            this.guns = Collections.unmodifiableSet(new LinkedHashSet<>(guns));
        }

        @Override
        public Iterator<String> iterator() {
            return guns.iterator();
        }

        @Override
        public int size() {
            return guns.size();
        }

        @Override
        public boolean contains(Object o) {
            return guns.contains(o);
        }

        @Override
        public int hashCode() {
            int h = hash;
            if (h == 0) {
                h = guns.hashCode();
                hash = h;
            }
            return h;
        }
    }

    /** A look's finish on one gun, when it is not {@code <gun's path>_<look>} at the look's starting wear. */
    public record Odd(String id, double wearMin) {
        public Odd {
            if (!Finish.NAME.matcher(id).matches()) {
                throw new IllegalArgumentException("finish id " + UnlockRecord.quote(id));
            }
            checkWear(wearMin);
            wearMin = plain(wearMin);
        }
    }

    /** A gun of the table while it is made: how long a look's name its usual finish id has room for, and its looks. */
    private static final class Slot {
        final int room;
        final Set<String> looks = new LinkedHashSet<>();

        Slot(String gun) {
            if (!UnlockRecord.GUN.matcher(gun).matches()) {
                throw new IllegalArgumentException("gun " + UnlockRecord.quote(gun));
            }
            room = roomForLook(gun);
        }
    }

    private final Map<String, String> typeOf;
    private final Map<String, Entry> looks;
    private final Map<String, Set<String>> gunsOfLook;
    private final Map<String, String> bound;
    private final Map<String, Set<String>> looksOn;
    private final Set<String> packGuns;
    private final Set<String> packLooks;
    private final long pairs;

    /**
     * Each gun and each look is checked once, and each look on a gun is only told whether the look's name fits its usual
     * finish id ({@link #roomForLook}). Nothing here limits how many looks on guns there are: the server's own table
     * may have any number, and what a client takes in is held to {@link UnlockWire#MOST_TABLE_PAIRS} before it is made.
     *
     * @param typeOf each gun of the table that has a type, to it (no other guns)
     * @param looks  each look, by name
     */
    public LookTable(Map<String, String> typeOf, Map<String, Entry> looks) {
        this(typeOf, looks, Set.of());
    }

    /** @param packGuns the guns no look has a row for that the looks marked for them go on */
    public LookTable(Map<String, String> typeOf, Map<String, Entry> looks, Set<String> packGuns) {
        Map<String, Entry> l = new LinkedHashMap<>();
        Map<String, Set<String>> gunsOf = new LinkedHashMap<>();
        Map<String, String> b = new LinkedHashMap<>();
        Map<String, Slot> slots = new HashMap<>();
        Set<String> onPack = new LinkedHashSet<>();
        long[] count = {0};
        looks.forEach((look, e) -> {
            if (!UnlockRecord.LOOK.matcher(look).matches() || !Finish.NAME.matcher(look).matches()) {
                throw new IllegalArgumentException("look " + UnlockRecord.quote(look));
            }
            Map<String, Odd> odd = e.odd();
            for (String gun : e.guns()) {
                Slot slot = slots.computeIfAbsent(gun, Slot::new);
                Odd o = odd.get(gun);
                // one the same as the usual is no odd one: kept out, so that equal tables are equal values
                if (o != null && o.id().equals(usualId(gun, look)) && same(o.wearMin(), e.wearMin())) {
                    if (odd == e.odd()) {
                        odd = new LinkedHashMap<>(odd);
                    }
                    odd.remove(gun);
                    o = null;
                }
                if (o == null && look.length() > slot.room) {
                    throw new IllegalArgumentException("finish id " + UnlockRecord.quote(usualId(gun, look)));
                }
                slot.looks.add(look);
            }
            count[0] += e.guns().size();
            // made again only when an odd finish was left out; its guns are taken as they are, not copied
            Entry kept = odd == e.odd() ? e
                    : new Entry(e.guns(), e.bound(), e.grade(), e.wearMin(), odd, e.onPackGuns());
            if (kept.onPackGuns()) {
                if (look.length() > PACK_LOOK) {
                    throw new IllegalArgumentException("look " + UnlockRecord.quote(look) + " on other guns");
                }
                onPack.add(look);
            }
            l.put(look, kept);
            gunsOf.put(look, kept.guns());
            if (kept.bound()) {
                b.put(look, kept.guns().iterator().next());
            }
        });
        if (packGuns.size() > MOST_PACK_GUNS) {
            throw new IllegalArgumentException(packGuns.size() + " guns without rows");
        }
        for (String gun : packGuns) {
            if (!UnlockRecord.GUN.matcher(gun).matches() || slots.containsKey(gun)) {
                throw new IllegalArgumentException("gun " + UnlockRecord.quote(gun) + " as one without rows");
            }
        }
        typeOf.forEach((gun, type) -> {
            if (!slots.containsKey(gun) && !packGuns.contains(gun)) {
                throw new IllegalArgumentException("a type for gun " + UnlockRecord.quote(gun) + ", not in the table");
            }
            if (type == null || !UnlockRecord.TYPE.matcher(type).matches()) {
                throw new IllegalArgumentException("gun type " + UnlockRecord.quote(String.valueOf(type)));
            }
        });
        Map<String, Set<String>> on = new HashMap<>(slots.size() * 4 / 3 + 1);
        slots.forEach((gun, s) -> on.put(gun, Collections.unmodifiableSet(s.looks)));
        this.pairs = count[0];
        this.typeOf = Collections.unmodifiableMap(new LinkedHashMap<>(typeOf));
        this.looks = Collections.unmodifiableMap(l);
        this.gunsOfLook = Collections.unmodifiableMap(gunsOf);
        this.bound = Collections.unmodifiableMap(b);
        this.looksOn = on;
        this.packGuns = Collections.unmodifiableSet(new LinkedHashSet<>(packGuns));
        this.packLooks = Collections.unmodifiableSet(onPack);
    }

    /**
     * The table from the finish table: each look on the guns it has rows for, of those a record can hold (a row for any
     * other gun or look is left out); a look's grade the lowest of its rows (of every row, where a pool counts only
     * the rows it draws from: the two differ only for a look a data pack gives several grades, which a pool reports);
     * a look whose rows are all on one gun (counting every row, as a can of one finish does) is bound to it; the finish
     * of a look on a gun the first row of the two; a look's starting wear the one most of its guns have (the lowest of
     * those as many).
     *
     * @param serverGuns the server's guns to their types, as {@link UnlockFacts} has them: of these, the table's
     */
    public static LookTable of(FinishTable table, Map<String, String> serverGuns) {
        return of(table, serverGuns, serverGuns.keySet(), Set.of());
    }

    /**
     * {@link #of(FinishTable, Map)}, with the server's guns the table has no rows for.
     *
     * @param guns      the server's guns those may be among, with a type or without; one no record could hold is
     *                  passed over
     * @param packLooks the looks that may go on those without rows ({@link PackPatterns#looks}): of these, the ones the
     *                  table has on more than one gun and whose name is no longer than {@link #PACK_LOOK}
     */
    public static LookTable of(FinishTable table, Map<String, String> serverGuns, Set<String> guns,
                               Set<String> packLooks) {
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
        Set<String> onTable = new TreeSet<>();
        boolean[] anyOnPack = {false};
        rows.forEach((look, byGun) -> {
            double usual = mostCommonWear(byGun.values());
            Map<String, Odd> odd = new LinkedHashMap<>();
            byGun.forEach((gun, e) -> {
                if (!e.id().equals(usualId(gun, look)) || !same(plain(e.wearMin()), usual)) {
                    odd.put(gun, new Odd(e.id(), e.wearMin()));
                }
            });
            String to = bound.get(look);
            boolean isBound = to != null && byGun.size() == 1 && byGun.containsKey(to);
            boolean onPack = !isBound && packLooks.contains(look) && look.length() <= PACK_LOOK;
            looks.put(look, new Entry(byGun.keySet(), isBound, grade.get(look), usual, odd, onPack));
            onTable.addAll(byGun.keySet());
            anyOnPack[0] |= onPack;
        });
        // a gun whose every row was left out has rows all the same: it is not one of those
        Set<String> packGuns = anyOnPack[0] ? packGuns(guns, table.guns()) : Set.of();
        Map<String, String> typeOf = new TreeMap<>();
        for (Set<String> some : List.of(onTable, packGuns)) {
            for (String gun : some) {
                String type = serverGuns.get(gun);
                if (type != null && UnlockRecord.TYPE.matcher(type).matches()) {
                    typeOf.put(gun, type);
                }
            }
        }
        return new LookTable(typeOf, looks, packGuns);
    }

    /** The guns not on the table, in the order of their names, as many as are taken. */
    private static Set<String> packGuns(Set<String> guns, Set<String> onTable) {
        Set<String> out = new LinkedHashSet<>();
        int chars = 0;
        for (String gun : new TreeSet<>(guns)) {
            if (onTable.contains(gun) || !UnlockRecord.GUN.matcher(gun).matches()) {
                continue;
            }
            chars += gun.length();
            if (out.size() == MOST_PACK_GUNS || chars > PACK_GUN_CHARS) {
                break;
            }
            out.add(gun);
        }
        return out;
    }

    private static final double[] ANY_GRADE = {1, 1, 1, 1, 1};

    private static double mostCommonWear(Iterable<FinishTable.Entry> rows) {
        Map<Long, Integer> count = new TreeMap<>();
        for (FinishTable.Entry e : rows) {
            count.merge(Double.doubleToLongBits(plain(e.wearMin())), 1, Integer::sum);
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

    /**
     * The longest name of a look ({@link Finish#NAME}) the gun's usual finish id ({@link #usualId}) has room for: the id
     * is a finish name exactly when its path is one, and the path, the {@code _} and the look's name are no longer than
     * a finish name may be. Less than 1 when there is no room, or the path has letters a finish name cannot hold.
     */
    static int roomForLook(String gun) {
        int from = gun.indexOf(':') + 1;
        for (int i = from; i < gun.length(); i++) {
            char c = gun.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_')) {
                return 0;
            }
        }
        return Finish.NAME_LENGTH - 1 - (gun.length() - from);
    }

    /** {@code -0.0} as {@code 0.0}: the same wear, kept as one value so that equal tables are equal and encode alike. */
    private static double plain(double wear) {
        return wear + 0.0;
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

    /**
     * The server's guns no look has a row for: every look marked {@link Entry#onPackGuns} goes on each of them, and
     * {@link #looksOn}, {@link #on} and {@link #wearMin} say so.
     */
    public Set<String> packGuns() {
        return packGuns;
    }

    /** This table with none of the {@link #packGuns}: where the whole is more than a message holds. */
    public LookTable withoutPackGuns() {
        if (packGuns.isEmpty()) {
            return this;
        }
        Map<String, String> types = new LinkedHashMap<>(typeOf);
        types.keySet().removeAll(packGuns);
        return new LookTable(types, looks);
    }

    /** The looks that go on {@link #packGuns}. */
    public Set<String> packLooks() {
        return packLooks;
    }

    /** Every look to the guns it has a finish of its own on ({@link #packGuns} are not listed look by look). */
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
        return e != null && (e.guns().contains(gun) || e.onPackGuns() && packGuns.contains(gun));
    }

    /** The looks on a gun; none for a gun not in the table. */
    public Set<String> looksOn(String gun) {
        Set<String> on = looksOn.get(gun);
        return on != null ? on : packGuns.contains(gun) ? packLooks : Set.of();
    }

    /**
     * The id of the look's finish on the gun; only for a look that is {@link #on} it. Null on one of {@link #packGuns}:
     * a client names those finishes itself.
     */
    @Nullable
    public String id(String look, String gun) {
        if (packGuns.contains(gun)) {
            return null;
        }
        Odd o = looks.get(look).odd().get(gun);
        return o != null ? o.id() : usualId(gun, look);
    }

    /** The wear the look's finish starts at on the gun; only for a look that is {@link #on} it. */
    public double wearMin(String look, String gun) {
        Entry e = looks.get(look);
        Odd o = e.odd().get(gun);
        return o != null ? o.wearMin() : e.wearMin();
    }

    /** How many looks on guns the table has: every look's own guns, summed. */
    public long pairs() {
        return pairs;
    }

    /** The look's grade; only for a look in the table. */
    public int grade(String look) {
        return looks.get(look).grade();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LookTable t && typeOf.equals(t.typeOf) && looks.equals(t.looks)
                && packGuns.equals(t.packGuns);
    }

    @Override
    public int hashCode() {
        return (typeOf.hashCode() * 31 + looks.hashCode()) * 31 + packGuns.hashCode();
    }

    @Override
    public String toString() {
        return "LookTable[" + looks.size() + " looks on " + looksOn.size() + " guns, " + packLooks.size() + " on "
                + packGuns.size() + " more]";
    }
}
