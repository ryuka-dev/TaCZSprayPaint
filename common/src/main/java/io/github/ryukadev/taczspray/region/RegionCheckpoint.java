package io.github.ryukadev.taczspray.region;

/**
 * Where a region being generated can be paused or given up: {@link #reached} is called between pieces of the work, by
 * the amount of work done ({@link RegionWork}), not by the clock, so that the places are the same on every machine and
 * nothing generated depends on whether or how long it was paused. A piece is some 2 ms on a fast processor, about 10 ms
 * on a slow one without the fused multiply-add instruction.
 *
 * <p>The checkpoint only decides whether to go on: it may return at once, wait (the region stays where it is, to go on
 * later), or throw {@link Stopped} to give the region up. It must not touch the region's inputs.
 */
@FunctionalInterface
public interface RegionCheckpoint {
    /** Never pauses or stops. */
    RegionCheckpoint NONE = () -> {
    };

    /**
     * @throws Stopped to give up the region being generated
     */
    void reached();

    /**
     * A marking of {@code pixels} pixels is about to start, which takes memory for each: the checkpoint may wait until
     * there is room, or throw {@link Stopped}. Like {@link #reached}, it is called at the same places on every machine
     * and must not touch the region's inputs. Pixels told stay taken until the region is over.
     *
     * @throws Stopped to give up the region being generated
     */
    default void marking(long pixels) {
    }

    /**
     * A region given up at a checkpoint: not a fault of the gun's files (unlike {@link BadModelException}), and the
     * same inputs may be generated again.
     */
    final class Stopped extends RuntimeException {
        public Stopped() {
            super("stopped at a checkpoint", null, false, false);
        }
    }
}
