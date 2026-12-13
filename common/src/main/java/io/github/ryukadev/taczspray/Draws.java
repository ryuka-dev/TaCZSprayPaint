package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * The one place finishes are rolled for a draw: a can (one) or a case (ten). Both loaders' cans call
 * it, so a later draw that is paid differently rolls the same way and from the same random numbers.
 */
public final class Draws {
    private Draws() {
    }

    /**
     * Rolls {@code count} finishes for this gun from the pool, one after another from the same random numbers. A roll
     * that comes out empty (table not loaded, gun has no finish in the pool) is skipped, so the list is shorter than
     * {@code count} exactly when the draw cannot be made; the caller refuses it then.
     */
    public static List<Finish> roll(FinishTable table, String gun, FinishTable.Pool pool, int count,
                                    DoubleSupplier random) {
        List<Finish> rolled = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            table.roll(gun, pool, random).ifPresent(rolled::add);
        }
        return rolled;
    }
}
