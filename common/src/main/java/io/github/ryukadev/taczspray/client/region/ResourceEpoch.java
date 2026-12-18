package io.github.ryukadev.taczspray.client.region;

import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Whether what was read from the game's resources since a moment is still what they hold: the client's resource
 * manager swaps its packs on every resource reload (F3+T, the resource pack screen, the language, a server's pack,
 * a gun pack reloaded), closing the old packs before the new ones are in place, on whichever thread asked for the
 * reload (the server's thread, for a gun pack reloaded by command). A read is sound when it began and ended in one
 * epoch with no swap under way.
 *
 * <p>The loaders' hooks call {@link #reloadBegins} where the swap starts, {@link #swapFailed} where it throws, {@link
 * #swapped} once the new packs are in place, {@link #reloadDone} when the whole reload is over and {@link #close} when
 * the game shuts down. The hooks may run on any thread: they only count. What is right never rests on the epoch alone
 * (what is kept on disk is keyed by the bytes read, and a gun is bound to its key only within an epoch); a hook that
 * fires late costs a read done again, not a wrong region.
 */
public final class ResourceEpoch {
    private final AtomicLong epoch = new AtomicLong();
    /** Swaps begun and not yet in place: two reloads may overlap (the render thread's and the server's). */
    private final AtomicInteger swapping = new AtomicInteger();
    /** Reloads begun and not yet done: work that takes memory waits these out. */
    private final AtomicInteger reloading = new AtomicInteger();
    private volatile boolean closed;

    /** A reload starts: before the old packs are closed. */
    public void reloadBegins() {
        swapping.incrementAndGet();
        reloading.incrementAndGet();
        epoch.incrementAndGet();
    }

    /** The swap threw before the new packs were in place: the reload is over, failed. */
    public void swapFailed() {
        epoch.incrementAndGet();
        decrement(swapping);
        decrement(reloading);
    }

    /** The new packs are in place (the reload's other work goes on). */
    public void swapped() {
        epoch.incrementAndGet();
        decrement(swapping);
    }

    /** The whole reload is over, done or failed. */
    public void reloadDone() {
        decrement(reloading);
    }

    /** The game shuts down: nothing read from now on is sound. */
    public void close() {
        closed = true;
        epoch.incrementAndGet();
    }

    public boolean closed() {
        return closed;
    }

    /** A reload is under way: work that takes much memory should wait. */
    public boolean reloading() {
        return reloading.get() > 0;
    }

    /** New packs are being put in place: whatever is read now may come from packs being closed. */
    public boolean swapping() {
        return swapping.get() > 0;
    }

    /** The epoch now, as a {@link #sound} check compares. */
    public long now() {
        return epoch.get();
    }

    /**
     * The epoch to read in, once no swap is under way: waits (parking, never interrupted) while one is, as long as
     * {@code keepWaiting} says.
     *
     * @return the epoch; or -1 when closed or told to stop waiting
     */
    public long settled(java.util.function.BooleanSupplier keepWaiting) {
        while (true) {
            if (closed || !keepWaiting.getAsBoolean()) {
                return -1;
            }
            long e = epoch.get();
            if (swapping.get() == 0 && epoch.get() == e) {
                return e;
            }
            // a stray interrupt would make every park return at once: never carried on (nothing interrupts on purpose)
            Thread.interrupted();
            LockSupport.parkNanos(20_000_000L);
        }
    }

    /** What was read since {@link #settled} gave {@code e} is still what the resources hold. */
    public boolean sound(long e) {
        VarHandle.acquireFence();
        return e >= 0 && !closed && swapping.get() == 0 && epoch.get() == e;
    }

    private static void decrement(AtomicInteger n) {
        // never below nought: a hook that fires out of step (another mod calling it twice) costs only a read again
        n.getAndUpdate(v -> Math.max(0, v - 1));
    }
}
