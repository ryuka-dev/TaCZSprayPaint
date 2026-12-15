package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.util.Locale;

/** What a row of the draw log is: the {@code kind} column. Results say what a player got; markers say what was saved. */
public enum Kind {
    // --- results: one row each

    /** One pattern a payment gave (unlock mode: unlocked or a duplicate; spray mode: the finish sprayed on). */
    DRAW(true),
    /** Pigment exchanged for credits, or for a chosen pattern. */
    EXCHANGE(true),
    /** The pigment a draw's duplicates gave, as added (a second step, after the draw). */
    REFUND(true),
    /** A balance an admin, a template or another mod changed. */
    BALANCE(true),
    /** A pattern an admin unlocked (or all of a pool's). */
    UNLOCK(true),
    /** A pattern an admin locked. */
    LOCK(true),
    /** One {@code /taczspray deposit}, summed: the objective, the batch, how many players, the credits. */
    DEPOSIT(true),
    /** One of a ten picked, onto the gun. */
    PICK(true),
    /** A finish taken off with paint remover. */
    STRIP(true),
    /** Cans or cases {@code /taczspray give} gave a player. */
    GIVE(true),

    // --- markers

    /** The server started: the run the rows after it belong to ({@code run} is this row's {@code seq}). */
    START(false),
    /** The server stopped (its world save, when it worked, is the {@link #SAVE} before this). */
    STOP(false),
    /** Written as the server starts: the run before did not stop (it was killed); nothing it had not saved is kept. */
    CRASH(false),
    /**
     * A full world save began ({@code note} {@code upto=<seq>}: the rows up to that one are in it). Killed before its
     * {@link #SAVE}, the server may or may not have written level.dat: those rows cannot be told.
     */
    SAVING(false),
    /**
     * A full world save finished, level.dat and all ({@code note} {@code upto=<seq>}: only rows up to that one are in
     * it). Written at the end of the first tick after the save returned, or as the server closes the overworld after
     * saving it on the way down.
     */
    SAVE(false),
    /** A player's own file ({@code note} {@code inv}) or unlock record ({@code note} {@code rec}) was written. */
    SAVED(false),
    /** A player's unlock record did not go with their own data and no version of it did: kept as it was. */
    MISMATCH(false),
    /** A player's unlock record changed and could not be written before the server stopped: the change is lost. */
    DROPPED(false),
    /** Rows that could not be written while the log could not be (their {@code seq} were used): {@code note} says which. */
    GAP(false);

    private final boolean result;

    Kind(boolean result) {
        this.result = result;
    }

    /** A row about something a player got or lost, rather than a marker. */
    public boolean result() {
        return result;
    }

    /** A marker about one player ({@code uuid}), rather than the whole server. */
    public boolean playerMarker() {
        return this == SAVED || this == MISMATCH || this == DROPPED;
    }

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    public static Kind of(String code) {
        for (Kind k : values()) {
            if (k.code().equals(code)) {
                return k;
            }
        }
        return null;
    }
}
