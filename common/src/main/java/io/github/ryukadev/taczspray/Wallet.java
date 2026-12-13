package io.github.ryukadev.taczspray;

/**
 * Balances in a player's record: credits and pigment, by key. Every change checks before it changes, so a take that
 * would go below 0 takes nothing, and a deposit already entered (the same source and batch) is not entered again.
 */
public final class Wallet {
    public static final String CREDITS = "credits";
    public static final String PIGMENT = "pigment";

    private Wallet() {
    }

    public static boolean currency(String key) {
        return CREDITS.equals(key) || PIGMENT.equals(key);
    }

    /** With {@code amount} more (capped at the most a balance holds). */
    public static UnlockRecord add(UnlockRecord r, String currency, long amount) {
        check(currency, amount);
        return r.withBalance(currency, Math.min(UnlockRecord.MOST, r.balance(currency) + amount));
    }

    /** With {@code amount} less, or null when the balance is short (and nothing is taken). */
    public static UnlockRecord take(UnlockRecord r, String currency, long amount) {
        check(currency, amount);
        long has = r.balance(currency);
        return has < amount ? null : r.withBalance(currency, has - amount);
    }

    public static UnlockRecord set(UnlockRecord r, String currency, long amount) {
        check(currency, amount);
        return r.withBalance(currency, Math.min(UnlockRecord.MOST, amount));
    }

    /**
     * A deposit of {@code amount} credits from {@code source} (a scoreboard objective) in batch {@code batch}; null when
     * that batch from that source was already entered. The owner numbers the batches (one per clearing of the source),
     * so a world rolled back to before a clearing cannot enter the same scores twice.
     */
    public static UnlockRecord deposit(UnlockRecord r, String source, long batch, long amount) {
        Long last = r.batches().get(source);
        if (last != null && last == batch) {
            return null;
        }
        return add(r, CREDITS, amount).withBatch(source, batch);
    }

    private static void check(String currency, long amount) {
        if (!currency(currency)) {
            throw new IllegalArgumentException("no currency " + currency);
        }
        if (amount < 0 || amount > UnlockRecord.MOST) {
            throw new IllegalArgumentException("amount " + amount);
        }
    }
}
