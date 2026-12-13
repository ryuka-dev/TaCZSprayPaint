package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * In which order a gun's look is decided, the first that has one winning: a painting open in the studio for that kind
 * of gun, then the finish on the gun itself, then (in unlock mode, for a gun someone is holding) what that player
 * chose to see on it, else none (the gun as TaCZ draws it). A finish sprayed on a gun always wins over a player's
 * choice; a gun nobody holds (on the ground, in a frame, on a display block) has no player to choose for it.
 * Each step is asked only when the ones before it gave nothing.
 */
public final class LookOrder {
    /** The world's mode, as far as the order cares. */
    public enum Mode {
        /** Cans paint guns; nobody's choice is ever asked. */
        SPRAY,
        /** Players unlock patterns and choose what their guns show. */
        UNLOCK
    }

    private LookOrder() {
    }

    /**
     * @param preview   the studio's painting for this kind of gun; gives null when none is open for it
     * @param onGun     the finish on the gun; gives null when it has none
     * @param hasHolder whether a player is holding the gun as it is drawn
     * @param holders   what the holder chose for it; gives null when nothing
     */
    @Nullable
    public static <T> T resolve(Mode mode, Supplier<T> preview, Supplier<T> onGun, boolean hasHolder,
                                Supplier<T> holders) {
        T look = preview.get();
        if (look != null) {
            return look;
        }
        look = onGun.get();
        if (look != null) {
            return look;
        }
        return mode == Mode.UNLOCK && hasHolder ? holders.get() : null;
    }
}
