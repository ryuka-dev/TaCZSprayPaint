package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * How a row of the draw log was paid for, or what started it: the {@code pay} column. The caller that knows says it
 * (the item, the command, the API); nothing guesses it afterwards.
 */
public enum Payment {
    /** A plain spray can. */
    CAN,
    /** A plain spray can case (ten at once). */
    CASE,
    /** A can labelled with a series. */
    SERIES_CAN,
    /** A case labelled with a series. */
    SERIES_CASE,
    /** A can labelled with one finish. */
    LOOK_CAN,
    /** A case labelled with one finish (spray mode; unlock mode refuses it). */
    LOOK_CASE,
    /** One draw paid with paint credits. */
    CREDITS,
    /** Ten draws paid with paint credits. */
    CREDITS_TEN,
    /** Pigment exchanged, for credits or for a chosen pattern. */
    PIGMENT,
    /** An admin's command (or a command an owner's template ran). */
    ADMIN,
    /** Another mod, through {@code UnlockBalances}. */
    API,
    /** {@code /taczspray deposit}: one summary row for each deposit. */
    DEPOSIT,
    /** The pigment a draw's duplicates gave, as it was actually added. */
    REFUND,
    /** Paint remover. */
    REMOVER,
    /** Nothing was paid here (picking one of a ten that was paid already). */
    NONE;

    /** The word in the file. */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** A can or a case: an item the player used up (unless in creative mode). */
    public boolean item() {
        return this == CAN || this == CASE || this == SERIES_CAN || this == SERIES_CASE || this == LOOK_CAN
                || this == LOOK_CASE || this == REMOVER;
    }

    /** The payment of a can or a case: plain, labelled with a series, or with one finish. */
    public static Payment ofCan(boolean caseOfTen, boolean series, boolean look) {
        if (look) {
            return caseOfTen ? LOOK_CASE : LOOK_CAN;
        }
        if (series) {
            return caseOfTen ? SERIES_CASE : SERIES_CAN;
        }
        return caseOfTen ? CASE : CAN;
    }

    /** The payment a file's word names; null for none this version knows. */
    @Nullable
    public static Payment of(String code) {
        for (Payment p : values()) {
            if (p.code().equals(code)) {
                return p;
            }
        }
        return null;
    }
}
