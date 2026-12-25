package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRules;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The server's rules of unlock mode and its pools, and what the screens ask of the two together. */
public record Rules(UnlockRules rules, UnlockPools pools) {
    /** How a look a player does not have can be had. */
    public enum Way {
        /** Chosen, for pigment. */
        PIGMENT,
        /** Only drawn, with credits (and from cans of its pool). */
        DRAW,
        /** Only from cans. */
        CAN,
        /** No pool here has it. */
        NONE
    }

    public Rules {
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(pools, "pools");
    }

    /** What a chosen look costs in pigment; 0 when it cannot be chosen. */
    public long price(String look) {
        if (!rules.patternExchange()) {
            return 0;
        }
        UnlockPool from = choosableFrom(look);
        return from == null ? 0 : rules.patternPrice(from.gradeOf(look));
    }

    public Way way(String look) {
        if (price(look) > 0) {
            return Way.PIGMENT;
        }
        Way way = Way.NONE;
        for (UnlockPools.Entry e : pools.all().values()) {
            if (e.pool().gradeOf(look) > 0) {
                if (e.prices() != null) {
                    return Way.DRAW;
                }
                way = Way.CAN;
            }
        }
        return way;
    }

    /** The pools credits draw from, the plain one first. */
    public List<UnlockPools.Entry> open() {
        List<UnlockPools.Entry> out = new ArrayList<>();
        UnlockPools.Entry plain = pools.plain();
        if (plain != null && plain.prices() != null) {
            out.add(plain);
        }
        pools.all().values().stream().filter(e -> e != plain && e.prices() != null).forEach(out::add);
        return out;
    }

    /** Whether duplicates of draws from the pool, paid with credits, give pigment. */
    public boolean refunds(UnlockPools.Entry pool) {
        return rules.duplicates() && pool.refunds() && rules.pigment().stream().anyMatch(p -> p > 0);
    }

    public boolean trades() {
        return rules.creditsExchange() && rules.creditsPercent() > 0;
    }

    /** Where a look is chosen from: the plain pool, else the first series credits draw from. */
    @Nullable
    private UnlockPool choosableFrom(String look) {
        for (UnlockPools.Entry e : open()) {
            if (e.pool().gradeOf(look) > 0) {
                return e.pool();
            }
        }
        return null;
    }
}
