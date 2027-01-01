package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A task done inside another has an outcome and a time of its own, whatever came of it. */
class ComposeServiceTest {
    private static final long WORK_NANOS = 2_000_000L;

    private static ComposeService.Task task(RuntimeException end) {
        return new ComposeService.Task() {
            @Override
            void run(ComposeWorker worker, Composer.Laps laps) {
                long until = System.nanoTime() + WORK_NANOS;
                while (System.nanoTime() < until) {
                    Thread.onSpinWait();
                }
                if (end != null) {
                    throw end;
                }
            }
        };
    }

    private static void check(RuntimeException end, ComposeService.Outcome expected) {
        ComposeService.Task inner = task(end);
        ComposeService.within(inner, null, seg -> {
        });
        assertEquals(expected, inner.outcome);
        assertTrue(inner.nanos >= WORK_NANOS, inner.nanos + " ns");
    }

    /** A task that goes on until what it asks within itself stops it, {@code before} it asks the first time. */
    private static ComposeService.Task goesOn(Runnable before) {
        return new ComposeService.Task() {
            @Override
            void run(ComposeWorker worker, Composer.Laps laps) {
                before.run();
                long until = System.nanoTime() + 10_000_000_000L;
                while (System.nanoTime() < until) {
                    laps.wanted();
                }
            }
        };
    }

    private static ComposeService.Outcome outcome(ComposeService service, ComposeService.Task task) {
        service.hand(task);
        long until = System.nanoTime() + 20_000_000_000L;
        while (task.progress < 2 && System.nanoTime() < until) {
            Thread.onSpinWait();
        }
        assertEquals(2, task.progress, "it is done");
        return task.outcome;
    }

    /** Within a part too a task stops once it is cancelled, once a reload begins, and as the game shuts down. */
    @Test
    void aTaskStopsWithinAPart() {
        ComposeService service = new ComposeService();
        ComposeService.Task[] task = new ComposeService.Task[1];
        task[0] = goesOn(() -> task[0].cancel = true);
        assertEquals(ComposeService.Outcome.STOPPED, outcome(service, task[0]));
        ResourceEpoch epoch = ComposeFiles.epoch();
        try {
            assertEquals(ComposeService.Outcome.STOPPED, outcome(service, goesOn(epoch::reloadBegins)));
        } finally {
            epoch.swapped();
            epoch.reloadDone();
        }
        assertEquals(ComposeService.Outcome.STOPPED, outcome(service, goesOn(service::stop)));
    }

    @Test
    void timedWhateverCameOfIt() {
        check(null, ComposeService.Outcome.DONE);
        check(new ComposeFiles.Swapping("a test"), ComposeService.Outcome.SWAPPED);
        check(new ComposeService.NoRoom(new IllegalStateException("a test")), ComposeService.Outcome.MEMORY);
        check(new IllegalArgumentException("a test"), ComposeService.Outcome.FAILED);
    }
}
