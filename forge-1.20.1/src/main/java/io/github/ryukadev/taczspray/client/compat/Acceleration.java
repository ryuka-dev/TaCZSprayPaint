package io.github.ryukadev.taczspray.client.compat;

import com.tacz.guns.compat.ar.ARCompat;
import io.github.ryukadev.taczspray.TaczSpray;

/**
 * Switches TaCZ's accelerated drawing off for one gun. With the Accelerated Rendering mod, TaCZ (1.1.7 and later)
 * hands a gun's parts over to be drawn later, all together; glass and an item inside a gun have to come after the
 * gun, so a gun that has them is drawn the plain way, at once.
 *
 * <p>The only class that touches TaCZ's hookup to that mod, which TaCZ before 1.1.7 does not have. TaCZ's own
 * methods do nothing when the mod is not there.
 */
public final class Acceleration {
    private static final String COMPAT = "com.tacz.guns.compat.ar.ARCompat";
    /** Null until first asked. */
    private static Boolean there;

    private Acceleration() {
    }

    /**
     * Switches accelerated drawing off until {@link #back}.
     *
     * @return whether it was switched off, and so has to be switched back
     */
    public static boolean off() {
        if (!there()) {
            return false;
        }
        try {
            Switch.off();
            return true;
        } catch (LinkageError | RuntimeException e) {
            there = false;
            TaczSpray.LOG.warn("Could not switch TaCZ's accelerated drawing off; with the Accelerated Rendering mod, "
                    + "glass on guns may be drawn out of order", e);
            return false;
        }
    }

    /** Undoes one {@link #off}. */
    public static void back() {
        try {
            Switch.back();
        } catch (LinkageError | RuntimeException e) {
            there = false;
        }
    }

    private static boolean there() {
        if (there == null) {
            try {
                Class.forName(COMPAT, false, Acceleration.class.getClassLoader());
                there = true;
            } catch (ClassNotFoundException | LinkageError e) {
                there = false;
            }
        }
        return there;
    }

    /** Separate, so that nothing of TaCZ's hookup is resolved before it is known to be there. */
    private static final class Switch {
        static void off() {
            ARCompat.disableAcceleration();
        }

        static void back() {
            ARCompat.resetAcceleration();
        }
    }
}
