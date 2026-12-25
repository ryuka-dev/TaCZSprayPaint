package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Unlock mode's rules and pools as a client is told them, with the catalog: what draws and exchanges cost, the pity,
 * what duplicates give, the currencies' names, and what each pool holds and weighs. What the client works out from them
 * ({@link OddsView}, prices on a page) it only shows; the server goes by its own.
 *
 * <p>Not sent: which looks are on one gun only, which the table beside it says ({@link LookTable#bound}), and whether
 * cans can be crafted, which the client's own recipes say.
 */
public final class RulesWire {
    /** The bytes at most: what a server owner writes comes to some tens of KiB. */
    public static final int MOST_BYTES = 192 * 1024;
    private static final int VERSION = 1;
    /** The plain pool and every series a catalog may name. */
    private static final int MOST_POOLS = 257;
    static final int MOST_NAMES = 64;

    private static final int DUPLICATES = 1;
    private static final int PITY = 2;
    private static final int CREDITS_EXCHANGE = 4;
    private static final int PATTERN_EXCHANGE = 8;

    private static final int REFUNDS = 1;
    private static final int PRICED = 2;

    private static final int PLAIN_THERE = 0;
    private static final int PLAIN_EMPTY = 1;
    private static final int PLAIN_NO_SERIES = 2;

    /**
     * What a client was told. The rules' {@code craftCans} is not among it (always false here), nor the names of
     * pools that have nothing to draw, but for the plain pool.
     */
    public record Rules(UnlockRules rules, UnlockPools pools) {
    }

    private RulesWire() {
    }

    /** More than {@link #MOST_BYTES} for a table of tens of thousands of looks: the caller's to see to. */
    public static byte[] encode(UnlockRules rules, UnlockPools pools) {
        UnlockWire.Out o = new UnlockWire.Out();
        o.raw(VERSION);
        o.raw((rules.duplicates() ? DUPLICATES : 0) | (rules.pity().on() ? PITY : 0)
                | (rules.creditsExchange() ? CREDITS_EXCHANGE : 0) | (rules.patternExchange() ? PATTERN_EXCHANGE : 0));
        o.varLong(rules.price());
        o.varLong(rules.tenPrice());
        o.raw(rules.pity().grade());
        o.varInt(rules.pity().draws());
        rules.pigment().forEach(o::varLong);
        rules.patternPrices().forEach(o::varLong);
        o.varLong(rules.creditsPercent());
        names(o, rules.creditsNames());
        names(o, rules.pigmentNames());
        // each look once, in order, and the pools by its place there
        Map<String, Integer> at = new TreeMap<>();
        pools.all().values().forEach(e -> e.pool().looks().values().forEach(l -> l.forEach(look -> at.put(look, 0))));
        List<String> looks = new ArrayList<>(at.keySet());
        for (int i = 0; i < looks.size(); i++) {
            at.put(looks.get(i), i);
        }
        o.list(looks);
        o.varInt(pools.all().size());
        for (UnlockPools.Entry e : pools.all().values()) {
            o.text(e.pool().key());
            o.raw((e.refunds() ? REFUNDS : 0) | (e.prices() != null ? PRICED : 0));
            if (e.prices() != null) {
                o.varLong(e.prices().price());
                o.varLong(e.prices().tenPrice());
            }
            for (double w : e.pool().weights()) {
                o.dbl(w);
            }
            for (int g = 1; g <= Finish.GRADES; g++) {
                List<String> of = e.pool().looks().getOrDefault(g, List.of());
                o.varInt(of.size());
                // how many are passed over to each: a pool's looks are in order, so this is never less than 0
                int next = 0;
                for (String look : of) {
                    o.varInt(at.get(look) - next);
                    next = at.get(look) + 1;
                }
            }
        }
        o.raw(pools.plain() != null ? PLAIN_THERE : pools.missingPlainSeries() != null ? PLAIN_NO_SERIES : PLAIN_EMPTY);
        return o.bytes();
    }

    /** The first ones when there are more than are sent, the one for every other language always among them. */
    private static void names(UnlockWire.Out o, Map<String, String> names) {
        List<String> languages = new ArrayList<>(names.keySet());
        if (languages.remove("*")) {
            languages.add(0, "*");
        }
        languages = languages.subList(0, Math.min(languages.size(), MOST_NAMES));
        o.varInt(languages.size());
        for (String language : languages) {
            o.text(language);
            o.utf8(names.get(language));
        }
    }

    /**
     * What a server sent. Outside input: gives a value or throws {@link UnlockWire.Bad}, holds no more than its bytes
     * say, and anything it gives can be asked its odds.
     *
     * @param bound the looks on one gun only, to that gun, as the table that came with it has them
     */
    public static Rules decode(byte[] bytes, Map<String, String> bound) {
        if (bytes.length > MOST_BYTES) {
            throw new UnlockWire.Bad("too long");
        }
        try {
            return read(new UnlockWire.In(bytes), bound);
        } catch (IllegalArgumentException e) {
            // what the rules, a pool and a price refuse of themselves
            throw new UnlockWire.Bad(e.getMessage());
        }
    }

    private static Rules read(UnlockWire.In in, Map<String, String> bound) {
        int version = in.raw();
        if (version != VERSION) {
            throw new UnlockWire.Bad("version " + version);
        }
        int switches = in.raw();
        if ((switches & ~(DUPLICATES | PITY | CREDITS_EXCHANGE | PATTERN_EXCHANGE)) != 0) {
            throw new UnlockWire.Bad("unknown switches");
        }
        long price = in.varLong(1, UnlockRules.MOST);
        long tenPrice = in.varLong(1, UnlockRules.MOST);
        UnlockRules.Pity pity = new UnlockRules.Pity((switches & PITY) != 0, in.raw(), in.varInt(1, 10_000));
        List<Long> pigment = amounts(in);
        List<Long> patternPrices = amounts(in);
        long percent = in.varLong(0, 1000);
        UnlockRules rules = new UnlockRules(false, (switches & DUPLICATES) != 0, price, tenPrice, pity, pigment,
                (switches & CREDITS_EXCHANGE) != 0, percent, (switches & PATTERN_EXCHANGE) != 0, patternPrices,
                names(in), names(in));
        List<String> looks = in.list(UnlockRecord.LOOK, UnlockWire.MOST_TABLE_LOOKS);
        for (int i = 1; i < looks.size(); i++) {
            if (looks.get(i - 1).compareTo(looks.get(i)) >= 0) {
                throw new UnlockWire.Bad("looks out of order");
            }
        }
        // a pool is at least its key, its flags, five weights and five counts
        int count = in.count(MOST_POOLS, 52);
        Map<String, UnlockPools.Entry> pools = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            UnlockPools.Entry e = pool(in, looks, bound, rules);
            if (pools.put(e.pool().key(), e) != null) {
                throw new UnlockWire.Bad("a pool twice");
            }
        }
        int plain = in.raw();
        if (plain > PLAIN_NO_SERIES || (plain == PLAIN_THERE) != pools.containsKey(UnlockPool.PLAIN)) {
            throw new UnlockWire.Bad("the plain pool is not as said");
        }
        in.end();
        return new Rules(rules, UnlockPools.received(pools, plain == PLAIN_EMPTY, plain == PLAIN_NO_SERIES, bound));
    }

    private static List<Long> amounts(UnlockWire.In in) {
        List<Long> amounts = new ArrayList<>(Finish.GRADES);
        for (int g = 0; g < Finish.GRADES; g++) {
            amounts.add(in.varLong(0, UnlockRules.MOST));
        }
        return amounts;
    }

    /** What the settings file could have given, checked as its names are. */
    private static Map<String, String> names(UnlockWire.In in) {
        Map<String, String> names = new LinkedHashMap<>();
        for (int n = in.count(MOST_NAMES, 3); n > 0; n--) {
            String language = in.text(UnlockRules.LANGUAGE);
            String name = in.utf8(UnlockRules.LONGEST_NAME * 4);
            if (name.isBlank() || name.codePointCount(0, name.length()) > UnlockRules.LONGEST_NAME
                    || !UnlockRules.printable(name)) {
                throw new UnlockWire.Bad("a name that is not allowed");
            }
            if (names.put(language, name) != null) {
                throw new UnlockWire.Bad("a language twice");
            }
        }
        return names;
    }

    private static UnlockPools.Entry pool(UnlockWire.In in, List<String> looks, Map<String, String> bound,
                                          UnlockRules rules) {
        String key = in.text(UnlockRecord.KEY);
        boolean plain = key.equals(UnlockPool.PLAIN);
        String series = UnlockPool.seriesKey("");
        if (!plain && !(key.startsWith(series) && Series.ID.matcher(key.substring(series.length())).matches())) {
            throw new UnlockWire.Bad("no pool's key");
        }
        int flags = in.raw();
        if ((flags & ~(REFUNDS | PRICED)) != 0) {
            throw new UnlockWire.Bad("unknown flags");
        }
        Series.Prices prices = (flags & PRICED) == 0 ? null
                : new Series.Prices(in.varLong(1, UnlockRules.MOST), in.varLong(1, UnlockRules.MOST));
        if (plain && !new Series.Prices(rules.price(), rules.tenPrice()).equals(prices)) {
            throw new UnlockWire.Bad("the plain pool at a price of its own");
        }
        double[] weights = new double[Finish.GRADES];
        for (int g = 0; g < weights.length; g++) {
            weights[g] = in.weight();
        }
        Map<Integer, List<String>> byGrade = new TreeMap<>();
        Map<String, String> onOne = new LinkedHashMap<>();
        BitSet had = new BitSet();
        double total = 0;
        for (int g = 1; g <= Finish.GRADES; g++) {
            int n = in.count(looks.size(), 1);
            List<String> of = new ArrayList<>(n);
            int next = 0;
            for (int i = 0; i < n; i++) {
                int at = next + in.varInt(0, UnlockWire.MOST_TABLE_LOOKS);
                if (at >= looks.size() || had.get(at)) {
                    throw new UnlockWire.Bad("a look that is not there, or at two grades");
                }
                had.set(at);
                next = at + 1;
                String look = looks.get(at);
                of.add(look);
                String gun = bound.get(look);
                if (gun != null) {
                    onOne.put(look, gun);
                }
            }
            if (n > 0) {
                byGrade.put(g, of);
                total += weights[g - 1];
            }
        }
        // no odds can be worked out otherwise (PoolOdds)
        if (!(total > 0 && total <= Double.MAX_VALUE)) {
            throw new UnlockWire.Bad("a pool with nothing to draw");
        }
        return new UnlockPools.Entry(new UnlockPool(key, byGrade, weights, onOne), (flags & REFUNDS) != 0, prices);
    }
}
