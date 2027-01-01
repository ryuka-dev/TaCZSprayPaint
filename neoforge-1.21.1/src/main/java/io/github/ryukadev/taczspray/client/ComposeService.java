package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;

import javax.annotation.Nullable;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;

/**
 * Where composing is done: on a thread of its own ({@code taczspray-compose}), or, with {@link #INLINE}, on the
 * render thread at the moment a task is handed over. Either way the same {@link ComposeWorker} does the same work on
 * the same inputs, so that the pixels are the same.
 *
 * <p>The render thread hands over {@link Task}s and takes back the done ones; it never waits for the thread. The
 * thread takes the tasks in turn, does each, writes all it has to say into the task and then puts it among the done
 * ({@link ConcurrentLinkedQueue}: what the thread wrote before is seen by whoever takes it). Nothing else passes
 * between them but each task's {@link Task#cancel} and the generation forgotten ({@link #forgotten}).
 *
 * <p>Like the region service's threads: a daemon, never interrupted (an interrupt closes a zipped pack's channel for
 * every reader); stopped by a flag when the game shuts down, the task under way stopping at its next checkpoint.
 */
final class ComposeService {
    /**
     * Development: no thread; each task is done on the render thread as it is handed over (at most one texture a
     * frame), with the same work on the same inputs. For comparing what the thread composes with what is composed in
     * line, and for the composing stub.
     */
    static final boolean INLINE = Boolean.getBoolean("taczspray.dev.composeInline") || FinishTextures.COMPOSE_STUB;
    /** Development: how long composing is held after each of its parts, for a check to come in the middle of it. */
    static volatile int heldMs;
    /** How long a checkpoint waits between looks while the resources are being reloaded. */
    private static final long RELOAD_POLL_NANOS = 20_000_000L;
    /** How long the thread rests between looks when it has nothing to do. */
    private static final long IDLE_NANOS = 250_000_000L;

    /** What a task came to. */
    enum Outcome {
        /** Done: what it is of is in the task. */
        DONE,
        /** The resources would not give a file just now: done again later, nothing kept. */
        UNAVAILABLE,
        /**
         * The packs were swapped while it was done, or since what it was given was read: done again (what it was
         * given read again), not counted as a try.
         */
        SWAPPED,
        /** There was not memory enough: done again later, nothing kept. */
        MEMORY,
        /** Stopped (cancelled, of a generation forgotten since, or the game shuts down): nothing of it is used. */
        STOPPED,
        /** Given up for something wanted more: done again after it, not counted as a try. */
        GAVE_WAY,
        /** What it was given made it fail ({@link Task#cause}): not done again until it is forgotten. */
        FAILED
    }

    /** A piece of composing's work, and what it came to. Written by the thread until it is done, then never again. */
    abstract static class Task {
        /** The render thread no longer wants it: stopped at the next checkpoint, and dropped when it comes back. */
        volatile boolean cancel;
        /** How much what it is of is wanted, as the render thread last knew: whose turn is next goes by it. */
        volatile ComposeQueue.Rank rank = ComposeQueue.Rank.AHEAD;
        /** Whether it may be given up, once, for something handed over since that is wanted more. */
        boolean givesWay;
        /** Written by the thread before the task is put among the done. */
        Outcome outcome;
        @Nullable
        Throwable cause;
        /** What composing had to say, in order. */
        final Composer.Warnings said = new Composer.Warnings();
        /** Each part's time ({@link Meter.Seg}), in nanoseconds, and whether it was timed; the whole too. */
        final long[] parts = new long[Meter.Seg.values().length];
        final boolean[] timed = new boolean[parts.length];
        long nanos;
        /** {@link System#nanoTime} as it was begun; what it took is {@link #nanos}. */
        long began;
        /** Development: how far it is, for {@link FinishTextures#underWay}: 0 not begun, 1 begun, 2 done. */
        volatile int progress;
        /** The resource epoch it read in ({@link ComposeWorker#epoch}); -1 when it read nothing. */
        long epoch = -1;

        /** The work itself, on the thread (or in line). */
        abstract void run(ComposeWorker worker, Composer.Laps laps);

        /** What it takes up to the moment it is put among the done, off the heap, given back when it is dropped. */
        void close() {
        }
    }

    private final ComposeWorker worker = new ComposeWorker();
    private final Queue<Task> inbox = new ConcurrentLinkedQueue<>();
    private final Queue<Task> done = new ConcurrentLinkedQueue<>();
    /** The latest generation forgotten, for the thread to drop what it keeps of earlier ones while it rests. */
    private volatile long forgotten;
    private long forgottenSeen;
    private volatile boolean stopped;
    /** The game shuts down: nobody takes back what is done from here on. */
    private volatile boolean closing;
    @Nullable
    private Thread thread;

    /** Starts the thread, the first time a task is handed over (never with {@link #INLINE}). */
    private void start() {
        if (thread != null || INLINE || stopped) {
            return;
        }
        Thread t = new Thread(this::loop, "taczspray-compose");
        t.setDaemon(true);
        // below the render thread's, above the region threads'
        t.setPriority(Thread.NORM_PRIORITY - 1);
        thread = t;
        t.start();
    }

    /** Hands a task over: done on the thread, or now with {@link #INLINE}. Render thread. */
    void hand(Task task) {
        if (stopped) {
            task.outcome = Outcome.STOPPED;
            done.add(task);
            return;
        }
        if (INLINE) {
            try {
                doTask(task);
            } catch (Throwable t) {
                // the task was given back as stopped: composing stops, as the thread would, not the drawing
                failed(t);
            }
            return;
        }
        start();
        inbox.add(task);
        if (stopped) {
            // the thread stopped as it was handed over, perhaps after it gave back what it had: given back here
            giveBack();
            return;
        }
        LockSupport.unpark(thread);
    }

    /** Takes a task back that was handed over and is not begun yet: false when it is, or is done. Render thread. */
    boolean takeBack(Task task) {
        return inbox.remove(task);
    }

    /** What was handed over and never begun, given back as stopped for the render thread to drop. */
    private void giveBack() {
        for (Task left; (left = inbox.poll()) != null; ) {
            left.outcome = Outcome.STOPPED;
            done.add(left);
        }
    }

    /**
     * A task done inside another, on the same thread and checkpoints (the outer one's): its outcome is its own, as
     * {@link #doTask} would give it, and so is its time. Anything that is not the finish's own fault nor a want of
     * memory goes on up, the inner task's images closed.
     */
    static void within(Task task, ComposeWorker worker, Composer.Laps laps) {
        long start = System.nanoTime();
        task.began = start;
        try {
            task.run(worker, laps);
            task.outcome = Outcome.DONE;
        } catch (Composer.Stop e) {
            task.outcome = e == Composer.Stop.GIVE_WAY ? Outcome.GAVE_WAY : Outcome.STOPPED;
        } catch (ComposeWorker.Stale e) {
            task.outcome = Outcome.STOPPED;
        } catch (ResourceUnavailable e) {
            task.outcome = Outcome.UNAVAILABLE;
            task.cause = e;
        } catch (ComposeFiles.Swapping e) {
            task.outcome = Outcome.SWAPPED;
            task.cause = e;
        } catch (OutOfMemoryError | NoRoom e) {
            task.outcome = Outcome.MEMORY;
            task.cause = e;
        } catch (RuntimeException | StackOverflowError e) {
            task.outcome = Outcome.FAILED;
            task.cause = e;
        } catch (Throwable t) {
            task.outcome = Outcome.STOPPED;
            task.close();
            throw t;
        }
        task.nanos = System.nanoTime() - start;
        if (task.outcome != Outcome.DONE) {
            task.close();
        }
    }

    /**
     * The game's images said there was not memory enough off the heap for them ({@code NativeImage} throws an
     * {@link IllegalStateException}): told apart from any other {@code IllegalStateException}, which is a fault.
     */
    static final class NoRoom extends RuntimeException {
        NoRoom(RuntimeException cause) {
            super("no memory for an image: " + cause.getMessage(), cause);
        }
    }

    /**
     * The worker itself, for work done in line on the render thread outside a task (the composing stub's estimates):
     * only with {@link #INLINE}, where the render thread is the worker's one thread.
     */
    ComposeWorker inLine() {
        if (!INLINE) {
            throw new IllegalStateException("composing is done on its own thread");
        }
        return worker;
    }

    /** The next task done, or null. Render thread. */
    @Nullable
    Task take() {
        return done.poll();
    }

    /** Everything up to this generation was forgotten: what the worker keeps goes, when it next rests. */
    void forgotten(long generation) {
        forgotten = generation;
        if (INLINE) {
            worker.forgotten(generation);
            forgottenSeen = generation;
        } else if (thread != null) {
            LockSupport.unpark(thread);
        }
    }

    /**
     * Stops for good: the task under way stops at its next checkpoint, those not begun are never done. Never waits,
     * never interrupts. Render thread, as the game shuts down.
     */
    void stop() {
        closing = true;
        stopped = true;
        Thread t = thread;
        if (t != null) {
            LockSupport.unpark(t);
        }
    }

    boolean stopped() {
        return stopped;
    }

    /**
     * Whatever escaped a task's own handling: composing stops for the rest of the game, said once; the render thread
     * sees it stopped and hands over nothing more.
     */
    private void failed(Throwable t) {
        TaczSpray.LOG.error("Painted guns are no longer composed: composing stopped", t);
        stopped = true;
    }

    /** The task handed over whose turn it is: the most wanted, of those the first handed over. Null for none. */
    @Nullable
    private Task mostWanted() {
        while (true) {
            Task best = null;
            ComposeQueue.Rank bestRank = null;
            for (Task t : inbox) {
                ComposeQueue.Rank rank = t.rank;
                if (best == null || rank.compareTo(bestRank) < 0) {
                    best = t;
                    bestRank = rank;
                }
            }
            if (best == null || inbox.remove(best)) {
                return best;
            }
            // taken back meanwhile (it stopped as it was handed over): looked again
        }
    }

    /** Whether something waits that this task is given up for. */
    private boolean givesWay(Task task) {
        if (!task.givesWay || inbox.isEmpty()) {
            return false;
        }
        ComposeQueue.Rank rank = task.rank;
        for (Task t : inbox) {
            if (!t.cancel && rank.givesWayTo(t.rank)) {
                return true;
            }
        }
        return false;
    }

    private void loop() {
        try {
            while (!stopped) {
                Task task = mostWanted();
                if (task == null) {
                    long f = forgotten;
                    if (f != forgottenSeen) {
                        worker.forgotten(f);
                        forgottenSeen = f;
                    }
                    LockSupport.parkNanos(this, IDLE_NANOS);
                    continue;
                }
                doTask(task);
            }
        } catch (Throwable t) {
            failed(t);
        }
        stopped = true;
        giveBack();
        if (closing) {
            // the render thread took back what was done as it stopped this; what was done since is let go of here
            for (Task late; (late = done.poll()) != null; ) {
                late.close();
            }
        }
    }

    private void doTask(Task task) {
        long start = System.nanoTime();
        task.began = start;
        task.progress = 1;
        Laps laps = new Laps(task, start);
        try {
            // a reload under way is waited out before anything is read or held
            laps.begin();
            within(task, worker, laps);
        } catch (Composer.Stop e) {
            task.outcome = Outcome.STOPPED;
        } catch (Throwable t) {
            // not of the finish: the task is given back stopped, its images closed, and the thread stops
            task.outcome = Outcome.STOPPED;
            task.close();
            task.nanos = System.nanoTime() - start;
            task.progress = 2;
            done.add(task);
            throw t;
        }
        if (task.epoch == -1) {
            task.epoch = worker.epoch();
        }
        // the whole, a reload waited out before it began included
        task.began = start;
        task.nanos = System.nanoTime() - start;
        task.progress = 2;
        done.add(task);
    }

    /**
     * Times a task's parts into the task, and between parts, and within a long one, is where it stops (cancelled, the
     * game shutting down, a resource reload begun). Never touches what is being composed.
     */
    private final class Laps implements Composer.Laps {
        private final Task task;
        private long at;

        Laps(Task task, long start) {
            this.task = task;
            this.at = start;
        }

        @Override
        public void lap(Meter.Seg seg) {
            long now = System.nanoTime();
            task.parts[seg.ordinal()] += now - at;
            task.timed[seg.ordinal()] = true;
            for (long until = now + heldMs * 1_000_000L; heldMs > 0 && System.nanoTime() < until; ) {
                LockSupport.parkNanos(1_000_000L);
                wanted();
            }
            // with the paint on, little is left to do: given up then, all of it would be done again for nothing
            checkpoint(seg != Meter.Seg.PAINT && seg != Meter.Seg.IMAGE && seg != Meter.Seg.SPECULAR
                    && seg != Meter.Seg.EXTRAS);
            at = System.nanoTime();
        }

        /**
         * Before the task begins, holding nothing yet: a reload takes memory of its own and swaps the packs being
         * read, so it is waited out.
         */
        void begin() {
            stopIfUnwanted();
            if (INLINE) {
                return;
            }
            while (ComposeFiles.epoch().reloading()) {
                Thread.interrupted();
                LockSupport.parkNanos(RELOAD_POLL_NANOS);
                stopIfUnwanted();
            }
        }

        /**
         * Between parts: stopped as {@link #wanted} says, and given up, once, for what is wanted more.
         */
        private void checkpoint(boolean givesWay) {
            wanted();
            if (givesWay && givesWay(task)) {
                throw Composer.Stop.GIVE_WAY;
            }
        }

        /**
         * Stopped when unwanted, and when a reload began meanwhile, as what it works out would not be used after it;
         * nothing held through the reload.
         */
        @Override
        public void wanted() {
            stopIfUnwanted();
            if (!INLINE && ComposeFiles.epoch().reloading()) {
                throw Composer.Stop.NOW;
            }
        }

        private void stopIfUnwanted() {
            if (task.cancel || stopped) {
                throw Composer.Stop.NOW;
            }
        }
    }
}
