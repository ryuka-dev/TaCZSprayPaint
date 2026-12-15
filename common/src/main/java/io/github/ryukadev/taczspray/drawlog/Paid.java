package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;

/**
 * How a change of a player's record came about, as its caller knows it, for the draw log: how it was paid, who started
 * it ({@link DrawLogFormat#BY}), whether the item was left (creative mode), a note (another mod's cause), and the
 * payment it goes with ({@link DrawLogFormat#REF}: a refund, its draw's).
 */
public record Paid(Payment pay, String by, boolean free, @Nullable String note, @Nullable String ref) {
    /** Something the player did themselves. */
    public static Paid player(Payment pay) {
        return new Paid(pay, DrawRows.PLAYER, false, null, null);
    }

    /** An item the player used, left in creative mode when {@code free}. */
    public static Paid item(Payment pay, boolean free) {
        return new Paid(pay, DrawRows.PLAYER, free, null, null);
    }

    /** An admin's command, by the command source's name. */
    public static Paid admin(String source) {
        return new Paid(Payment.ADMIN, DrawRows.command(source), false, null, null);
    }

    /** Another mod, with the cause it gave. */
    public static Paid api(String cause) {
        return new Paid(Payment.API, DrawRows.API, false, cause, null);
    }

    /** A deposit (summed in a row of its own, not one row a player). */
    public static Paid deposit(String source) {
        return new Paid(Payment.DEPOSIT, DrawRows.command(source), false, null, null);
    }

    /** The pigment a draw's duplicates gave, with that draw's {@code ref}. */
    public static Paid refund(@Nullable String ref) {
        return new Paid(Payment.REFUND, DrawRows.PLAYER, false, null, ref);
    }

    /** The same, started by one of the owner's command templates. */
    public Paid byTemplate() {
        return new Paid(pay, DrawRows.TEMPLATE, free, note, ref);
    }
}
