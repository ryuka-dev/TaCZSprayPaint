package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Collections;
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
    public static final UnlockPools NONE = new UnlockPools(Map.of(), Set.of(), null);

    /** A pool, and whether its duplicates may give pigment. */
    public record Entry(UnlockPool pool, boolean refunds) {
    }

    private final Map<String, Entry> pools;
    private final Set<String> empty;
    @Nullable
    private final String missingPlainSeries;

    private UnlockPools(Map<String, Entry> pools, Set<String> empty, @Nullable String missingPlainSeries) {
        this.pools = Collections.unmodifiableMap(new LinkedHashMap<>(pools));
        this.empty = Set.copyOf(empty);
        this.missingPlainSeries = missingPlainSeries;
    }

    /** Problems are told to {@code problems}, one sentence each: a pool that could be farmed, a pity that never acts. */
    public static UnlockPools build(FinishOffer offer, UnlockRules rules, Consumer<String> problems) {
        Map<String, Entry> pools = new LinkedHashMap<>();
        Set<String> empty = new HashSet<>();
        FinishTable table = offer.table();
        if (offer.plain().pool() != null) {
            add(pools, empty, UnlockPool.of(UnlockPool.PLAIN, table, offer.plain().pool(), problems), rules,
                    problems);
        }
        offer.series().forEach((id, series) -> add(pools, empty,
                UnlockPool.of(UnlockPool.seriesKey(id), table, series.pool(), problems), rules, problems));
        Entry plain = pools.get(UnlockPool.PLAIN);
        if (plain != null && plain.refunds()) {
            double base = FarmCheck.pigmentPerCredit(plain.pool(), rules);
            pools.values().forEach(e -> {
                double here = FarmCheck.pigmentPerCredit(e.pool(), rules);
                if (e.refunds() && base > 0 && here > base * 2) {
                    problems.accept(String.format(Locale.ROOT, "pool %s gives %.1f times the pigment per credit the "
                            + "plain pool does (once every pattern is had)", e.pool().key(), here / base));
                }
            });
        }
        return new UnlockPools(pools, empty, offer.plain().missingSeries());
    }

    private static void add(Map<String, Entry> pools, Set<String> empty, UnlockPool pool, UnlockRules rules,
                            Consumer<String> problems) {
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
        pools.put(pool.key(), new Entry(pool, FarmCheck.refunds(pool, rules, problems)));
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

    /** The series plain cans are set to draw from when it is not on this server, or null. */
    @Nullable
    public String missingPlainSeries() {
        return missingPlainSeries;
    }

    public Map<String, Entry> all() {
        return pools;
    }
}
