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

    /** Why a deposit was not entered. */
    public enum Refusal {
        /** This batch from this source, or a later one, was entered already. */
        SEEN,
        /** A batch number or an amount below 0. */
        NEGATIVE
    }

    public sealed interface Deposit permits Entered, Refused {
    }

    public record Entered(UnlockRecord record) implements Deposit {
    }

    /** @param last the batch last entered from that source (for the message) */
    public record Refused(Refusal why, long last) implements Deposit {
    }

    /**
     * A deposit of {@code amount} credits from {@code source} (a scoreboard objective) in batch {@code batch}. The owner
     * numbers the batches, one more for each clearing of the source, and a batch is entered only when its number is
     * above the last one entered from that source: a world rolled back to before a clearing cannot enter the same
     * scores again, however many clearings back. Starting the numbers again means a new source name.
     */
    public static Deposit deposit(UnlockRecord r, String source, long batch, long amount) {
        Long last = r.batches().get(source);
        if (batch < 0 || amount < 0) {
            return new Refused(Refusal.NEGATIVE, last == null ? -1 : last);
        }
        if (last != null && batch <= last) {
            return new Refused(Refusal.SEEN, last);
        }
        return new Entered(add(r, CREDITS, Math.min(amount, UnlockRecord.MOST)).withBatch(source, batch));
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
