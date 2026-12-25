package io.github.ryukadev.taczspray;

/** What a player's answer to a ten-draw comes to: one of the ten, or none of them where the owner allows that. */
public enum TenChoice {
    /** The gun gets the one named. */
    PICK,
    /** The gun stays as it was, and the ten are gone. */
    KEEP,
    /** The same was asked where it is not allowed: nothing changes, and the ten wait on. */
    MAY_NOT_KEEP;

    /** Whether the ten may be turned down as a whole: the owner's setting, and only where cans paint guns. */
    public static boolean mayKeep(Mode mode, boolean setting) {
        return setting && mode == Mode.SPRAY;
    }

    /** @param index which of the {@code size}; the one after the last is none of them */
    public static TenChoice of(int index, int size, boolean mayKeep) {
        if (index < 0 || index > size) {
            throw new IllegalArgumentException("pick " + index + " of " + size);
        }
        return index < size ? PICK : mayKeep ? KEEP : MAY_NOT_KEEP;
    }
}
