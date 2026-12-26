package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The pools unlock-mode draws come from on this server, worked out with the rules whenever the finishes or the rules
 * load: the plain pool (plain cans, credits) and one for each series, each with whether its duplicates give pigment
 * ({@link FarmCheck}). A pool with no pattern to draw is left out, and told to the owner; {@link #empty} still knows
 * it, so a can of it says the series has nothing to draw instead of that it is gone.
 */
public final class UnlockPools {
    /** Words the commands use where a pool's name goes. */
    public static final Set<String> RESERVED = Set.of("plain", "ten", "admin", "export", "all");
    public static final UnlockPools NONE = new UnlockPools(Map.of(), Set.of(), null, Map.of());

    /**
     * A pool, whether its duplicates may give pigment, and what drawing from it costs in credits.
     *
     * @param prices null when credits do not draw from it (a series whose file names no price)
     */
    public record Entry(UnlockPool pool, boolean refunds, @Nullable Series.Prices prices) {
    }

    private final Map<String, Entry> pools;
    private final Set<String> empty;
    @Nullable
    private final String missingPlainSeries;
    private final Map<String, String> bound;
    private final Map<String, Choosable> choosable;
    /** Every look of a pool, to whether credits draw from one that has it. */
    private final Map<String, Boolean> given;

    /** Where a look can be had for pigment: the pool, and the look's grade in it, which its price goes by. */
    public record Choosable(UnlockPool pool, int grade) {
    }

    private UnlockPools(Map<String, Entry> pools, Set<String> empty, @Nullable String missingPlainSeries,
                        Map<String, String> bound) {
        this.pools = Collections.unmodifiableMap(new LinkedHashMap<>(pools));
        this.empty = Set.copyOf(empty);
        this.missingPlainSeries = missingPlainSeries;
        this.bound = Map.copyOf(bound);
        // once over the pools: asked for each look of a page, on pools a server may have sent
        Map<String, Choosable> from = new HashMap<>();
        Entry plain = this.pools.get(UnlockPool.PLAIN);
        if (plain != null) {
            choosable(from, plain.pool());
        }
        this.pools.values().stream().filter(e -> e.prices() != null).forEach(e -> choosable(from, e.pool()));
        this.choosable = Collections.unmodifiableMap(from);
        Map<String, Boolean> given = new HashMap<>();
        this.pools.values().forEach(e -> e.pool().looks().values().forEach(looks -> looks.forEach(look ->
                given.merge(look, e.prices() != null, Boolean::logicalOr))));
        this.given = given;
    }

    /** Whether any pool has the look: a can may give it. */
    public boolean gives(String look) {
        return given.containsKey(look);
    }

    /** Whether a draw paid with credits may give it. */
    public boolean creditsGive(String look) {
        return given.getOrDefault(look, false);
    }

    private static void choosable(Map<String, Choosable> from, UnlockPool pool) {
        pool.looks().forEach((grade, looks) -> looks.forEach(look -> from.putIfAbsent(look,
                new Choosable(pool, grade))));
    }

    /**
     * The pools as a server said they are ({@link RulesWire}, which checked them): nothing is worked out again.
     *
     * @param plainEmpty    the plain pool is there and has nothing to draw
     * @param noPlainSeries the plain pool is to be a series the server does not have
     */
    static UnlockPools received(Map<String, Entry> pools, boolean plainEmpty, boolean noPlainSeries,
                                Map<String, String> bound) {
        return new UnlockPools(pools, plainEmpty ? Set.of(UnlockPool.PLAIN) : Set.of(), noPlainSeries ? "" : null,
                bound);
    }

    /** Problems are told to {@code problems}, one sentence each: a pool that could be farmed, a pity that never acts. */
    public static UnlockPools build(FinishOffer offer, UnlockRules rules, Consumer<String> problems) {
        Map<String, Entry> pools = new LinkedHashMap<>();
        Set<String> empty = new HashSet<>();
        FinishTable table = offer.table();
        if (offer.plain().pool() != null) {
            add(pools, empty, UnlockPool.of(UnlockPool.PLAIN, table, offer.plain().pool(), problems), rules,
                    new Series.Prices(rules.price(), rules.tenPrice()), problems);
        }
        offer.series().forEach((id, series) -> add(pools, empty,
                UnlockPool.of(UnlockPool.seriesKey(id), table, series.pool(), problems), rules, series.credits(),
                problems));
        offer.series().forEach((id, series) -> {
            if (series.credits() != null) {
                UnlockRules.checkTen("series " + id + ": credits", series.credits().price(),
                        series.credits().tenPrice(), problems);
            }
        });
        for (String id : offer.series().keySet()) {
            if (RESERVED.contains(id)) {
                problems.accept("series " + id + ": /taczspray draw and odds read \"" + id + "\" as their own word, so "
                        + "players cannot pick this series there; rename the file");
            }
        }
        Entry plain = pools.get(UnlockPool.PLAIN);
        if (plain != null && plain.refunds()) {
            double base = perCredit(plain, rules);
            pools.values().forEach(e -> {
                double here = perCredit(e, rules);
                if (e.refunds() && e.prices() != null && base > 0 && here > base * 2) {
                    double cheapest = Math.min(e.prices().price(), e.prices().tenPrice() / 10.0);
                    problems.accept(String.format(Locale.ROOT, "pool %s gives %.1f times the pigment per credit the "
                            + "plain pool does (once every pattern is had); at %.0f credits a draw it would give twice "
                            + "as much", e.pool().key(), here / base, Math.ceil(cheapest * here / (base * 2))));
                }
            });
        }
        return new UnlockPools(pools, empty, offer.plain().missingSeries(), UnlockPool.bound(table));
    }

    /** Pigment per credit once everything is had, at the pool's own prices (the cheaper of one and a tenth of ten). */
    private static double perCredit(Entry e, UnlockRules rules) {
        if (!rules.duplicates() || e.prices() == null) {
            return 0;
        }
        return new PoolOdds(e.pool(), rules.pity()).refundPerDraw(rules)
                / Math.min(e.prices().price(), e.prices().tenPrice() / 10.0);
    }

    private static void add(Map<String, Entry> pools, Set<String> empty, UnlockPool pool, UnlockRules rules,
                            @Nullable Series.Prices prices, Consumer<String> problems) {
        if (pool.size() == 0) {
            empty.add(pool.key());
            problems.accept("pool " + pool.key() + " has nothing to draw: the grade weights leave out every pattern "
                    + "in it");
            return;
        }
        if (rules.pity().on() && !new PoolOdds(pool, rules.pity()).pity()) {
            problems.accept("pool " + pool.key() + " has no pattern of grade " + rules.pity().grade()
                    + " or better: its pity never does anything");
        }
        // pigment comes only from draws paid with credits: a pool credits cannot draw from is checked at the global
        // prices (its duplicates give nothing anyway)
        Series.Prices at = prices != null ? prices : new Series.Prices(rules.price(), rules.tenPrice());
        pools.put(pool.key(), new Entry(pool, FarmCheck.refunds(pool, rules, at.price(), at.tenPrice(), problems),
                prices));
    }

    @Nullable
    public Entry plain() {
        return pools.get(UnlockPool.PLAIN);
    }

    @Nullable
    public Entry series(String id) {
        return pools.get(UnlockPool.seriesKey(id));
    }

    /** Whether the pool {@code key} is on this server but has nothing to draw. */
    public boolean empty(String key) {
        return empty.contains(key);
    }

    /**
     * The series plain cans are set to draw from when it is not on this server, or null. A client is told only that
     * there is one: "" there.
     */
    @Nullable
    public String missingPlainSeries() {
        return missingPlainSeries;
    }

    public Map<String, Entry> all() {
        return pools;
    }

    /**
     * Where a look can be had for pigment: the plain pool, else the first series credits can draw from; null when none.
     * Whether pigment buys looks at all, and whether this grade has a price, is the rules' to say.
     */
    @Nullable
    public Choosable choosableFrom(String look) {
        return choosable.get(look);
    }

    /** The looks of the whole finish table that are on one gun only, to that gun, in a pool here or not. */
    public Map<String, String> bound() {
        return bound;
    }
}
