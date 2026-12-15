package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;

/**
 * How a change of a player's record came about, as its caller knows it, for the draw log: how it was paid, who started
 * it ({@link DrawLogFormat#BY}), whether the item was left (creative mode), and a note (another mod's cause).
 */
public record Paid(Payment pay, String by, boolean free, @Nullable String note) {
    /** Something the player did themselves. */
    public static Paid player(Payment pay) {
        return new Paid(pay, DrawRows.PLAYER, false, null);
    }

    /** An item the player used, left in creative mode when {@code free}. */
    public static Paid item(Payment pay, boolean free) {
        return new Paid(pay, DrawRows.PLAYER, free, null);
    }

    /** An admin's command, by the command source's name. */
    public static Paid admin(String source) {
        return new Paid(Payment.ADMIN, source, false, null);
    }

    /** Another mod, with the cause it gave. */
    public static Paid api(String cause) {
        return new Paid(Payment.API, DrawRows.API, false, cause);
    }

    /** A deposit (summed in a row of its own, not one row a player). */
    public static Paid deposit(String source) {
        return new Paid(Payment.DEPOSIT, source, false, null);
    }

    /** The same, started by one of the owner's command templates. */
    public Paid byTemplate() {
        return new Paid(pay, DrawRows.TEMPLATE, free, note);
    }
}
