package io.github.ryukadev.taczspray;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a player is told on joining about the economy: where finishes are set (the first time in unlock mode), that the
 * prices changed since they last saw them, that the world went back to unlock mode, or that it is in spray mode now. The record keeps the mode they last saw and the price
 * list's fingerprint, so each is told once.
 */
public final class JoinHints {
    /** The key that opens the player's finishes, named in {@link Hint#FIRST}. */
    public static final String FINISHES_KEY = "key.taczspray.finishes";

    private JoinHints() {
    }

    public enum Hint {
        NONE,
        /** Takes one argument, the key ({@link #FINISHES_KEY}). */
        FIRST,
        PRICES_CHANGED,
        BACK_TO_UNLOCK,
        NOW_SPRAY;

        public String key() {
            return "taczspray.unlock.join." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** @param record the record as it is to be kept (the mode seen, and in unlock mode the prices seen) */
    public record Result(Hint hint, UnlockRecord record) {
    }

    /** @param prices the price list's {@link #fingerprint} (only used in unlock mode) */
    public static Result on(UnlockRecord r, Mode mode, String prices) {
        boolean has = !r.unlocked().isEmpty() || !r.balances().isEmpty();
        if (mode == Mode.UNLOCK) {
            Hint hint = Hint.NONE;
            if (UnlockRecord.SEEN_SPRAY.equals(r.seen())) {
                // "what you unlocked is still here" says nothing to someone who had nothing
                hint = has ? Hint.BACK_TO_UNLOCK : Hint.NONE;
            } else if (r.seen().isEmpty()) {
                // whatever they have: credits deposited before they first joined are no reason to say nothing
                hint = Hint.FIRST;
            } else if (UnlockRecord.SEEN_UNLOCK.equals(r.seen()) && !r.prices().isEmpty()
                    && !r.prices().equals(prices)) {
                hint = Hint.PRICES_CHANGED;
            }
            return new Result(hint, r.withSeen(UnlockRecord.SEEN_UNLOCK).withPrices(prices));
        }
        // a spray-mode world keeps no record of who played: only one from unlock mode is marked, and only someone who
        // has something from it is told it is kept
        if (!UnlockRecord.SEEN_UNLOCK.equals(r.seen())) {
            return new Result(Hint.NONE, r);
        }
        return new Result(has ? Hint.NOW_SPRAY : Hint.NONE, r.withSeen(UnlockRecord.SEEN_SPRAY));
    }

    /**
     * The price list as a player would notice a change in it: what draws cost in each pool that credits draw from,
     * what duplicates give and whether each pool gives it, the exchanges and the pity. Never empty.
     */
    public static String fingerprint(UnlockRules rules, UnlockPools pools) {
        StringBuilder b = new StringBuilder("v1");
        b.append("|draw ").append(rules.price()).append(' ').append(rules.tenPrice());
        b.append("|duplicates ").append(rules.duplicates());
        b.append("|pity ").append(rules.pity().on()).append(' ').append(rules.pity().grade()).append(' ')
                .append(rules.pity().draws());
        b.append("|pigment ").append(rules.pigment());
        b.append("|to credits ").append(rules.creditsExchange()).append(' ').append(rules.creditsPercent());
        b.append("|to patterns ").append(rules.patternExchange()).append(' ').append(rules.patternPrices());
        Map<String, UnlockPools.Entry> sorted = new TreeMap<>(pools.all());
        sorted.forEach((key, e) -> {
            b.append("|pool ").append(key).append(' ').append(e.refunds());
            if (e.prices() != null) {
                b.append(' ').append(e.prices().price()).append(' ').append(e.prices().tenPrice());
            }
        });
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java", e);
        }
    }
}
