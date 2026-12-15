package io.github.ryukadev.taczspray.drawlog;

import java.util.Map;
import java.util.TreeMap;

/**
 * Sums of draw log rows, for {@code log stats}: payments by how they were paid, results by grade, credits and pigment
 * in and out. A row's status can change after it was counted ({@link DrawLogJudge}), so rows are added and taken away
 * again ({@code sign}).
 */
public final class Tally {
    /** Payments, by {@link Payment#code()} ({@link #payment}). */
    public final Map<String, Long> payments = new TreeMap<>();
    /** Payments with an item that was not used up (creative mode). */
    public long free;
    /** Results of draws by grade (index 1 to 5; 0 for none given). */
    public final long[] grades = new long[6];
    /** Results the pity forced. */
    public long pity;
    /** Results new to the player (unlock mode). */
    public long fresh;
    public long creditsSpent;
    public long creditsDeposited;
    /** Credits pigment was exchanged for. */
    public long creditsExchanged;
    /** Credits an admin, a template or another mod added, or took. */
    public long creditsAdded;
    public long creditsTaken;
    public long pigmentRefunded;
    public long pigmentSpent;
    public long pigmentAdded;
    public long pigmentTaken;
    /** Rows. */
    public long rows;

    public void add(Row row, int sign) {
        Kind kind = row.kind();
        if (kind == null || !kind.result()) {
            return;
        }
        rows += sign;
        Payment pay = row.pay();
        if (payment(row) && pay != null) {
            payments.merge(pay.code(), (long) sign, Long::sum);
            if (row.flag(DrawLogFormat.FREE)) {
                free += sign;
            }
        }
        if (kind == Kind.DRAW) {
            int g = (int) row.number(DrawLogFormat.GRADE, 0);
            grades[g >= 1 && g <= 5 ? g : 0] += sign;
            if (row.flag(DrawLogFormat.PITY)) {
                pity += sign;
            }
            if (row.flag(DrawLogFormat.NEW)) {
                fresh += sign;
            }
        }
        long credits = row.number(DrawLogFormat.CREDITS, 0);
        long pigment = row.number(DrawLogFormat.PIGMENT, 0);
        switch (kind) {
            case DEPOSIT -> creditsDeposited += sign * Math.max(0, credits);
            case REFUND -> pigmentRefunded += sign * Math.max(0, pigment);
            case BALANCE -> {
                if (credits > 0) {
                    creditsAdded += sign * credits;
                } else {
                    creditsTaken -= sign * credits;
                }
                if (pigment > 0) {
                    pigmentAdded += sign * pigment;
                } else {
                    pigmentTaken -= sign * pigment;
                }
            }
            default -> {
                // a draw's or an exchange's: what it cost, and credits an exchange gave
                if (credits < 0) {
                    creditsSpent -= sign * credits;
                }
                if (pigment < 0) {
                    pigmentSpent -= sign * pigment;
                }
                if (kind == Kind.EXCHANGE && credits > 0) {
                    creditsExchanged += sign * credits;
                }
            }
        }
    }

    /**
     * Whether a row counts as one payment: a draw's first result (a ten is one), an exchange, a deposit, and an
     * admin's or another mod's change once (its first row). Not the pigment a draw's duplicates gave (that draw's), a
     * pick from a ten (paid with the case), paint remover, or cans given.
     */
    public static boolean payment(Row row) {
        Kind kind = row.kind();
        if (kind == null) {
            return false;
        }
        return switch (kind) {
            case DRAW -> row.number(DrawLogFormat.SLOT, 0) == 0;
            case EXCHANGE, DEPOSIT -> true;
            case BALANCE, UNLOCK, LOCK -> row.get(DrawLogFormat.REF).equals(row.get(DrawLogFormat.SEQ));
            default -> false;
        };
    }

    /** All payments. */
    public long paymentCount() {
        long n = 0;
        for (long v : payments.values()) {
            n += v;
        }
        return n;
    }
}
