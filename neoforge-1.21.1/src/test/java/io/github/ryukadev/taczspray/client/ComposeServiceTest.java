package io.github.ryukadev.taczspray.client;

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

    @Test
    void timedWhateverCameOfIt() {
        check(null, ComposeService.Outcome.DONE);
        check(new ComposeFiles.Swapping("a test"), ComposeService.Outcome.SWAPPED);
        check(new ComposeService.NoRoom(new IllegalStateException("a test")), ComposeService.Outcome.MEMORY);
        check(new IllegalArgumentException("a test"), ComposeService.Outcome.FAILED);
    }
}
