package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunExtentsTest {
    private static final String GUN = "pack:gun";
    private static final GunExtent SIZE = new GunExtent(-1, 1, 0, 1, 0, 1, null);

    /** Does what it is given when it is told to. */
    private static final class Later extends AbstractExecutorService {
        private final Queue<Runnable> work = new ArrayDeque<>();

        @Override
        public void execute(Runnable r) {
            work.add(r);
        }

        void go() {
            work.remove().run();
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }

    private final Later work = new Later();
    private final GunExtents guns = new GunExtents(work);

    @Test
    void aGunIsMeasuredOnce() {
        assertTrue(guns.due(GUN, 0));
        assertFalse(guns.known(GUN));
        guns.measure(GUN, () -> SIZE, 0);
        assertFalse(guns.known(GUN));
        assertFalse(guns.due(GUN, 99_999));
        work.go();
        assertTrue(guns.known(GUN));
        assertSame(SIZE, guns.of(GUN));
        assertFalse(guns.due(GUN, 99_999));
        assertTrue(guns.due("pack:other", 0));
        guns.forget();
        assertFalse(guns.known(GUN));
        assertTrue(guns.due(GUN, 99_999));
    }

    /** What stands in for a gun of no size does not go away each time the gun is measured again. */
    @Test
    void aGunOfNoSizeHasNoneUntilItIsKnownOtherwise() {
        guns.measure(GUN, () -> null, 0);
        assertFalse(guns.known(GUN));
        work.go();
        for (long now = GunExtents.AGAIN_MS; now <= 3 * GunExtents.AGAIN_MS; now += GunExtents.AGAIN_MS) {
            assertTrue(guns.known(GUN));
            assertNull(guns.of(GUN));
            assertFalse(guns.due(GUN, now - 1));
            assertTrue(guns.due(GUN, now));
            GunExtent then = now == 3 * GunExtents.AGAIN_MS ? SIZE : null;
            guns.measure(GUN, () -> then, now);
            assertTrue(guns.known(GUN));
            assertNull(guns.of(GUN));
            assertFalse(guns.due(GUN, 99_999));
            work.go();
        }
        assertTrue(guns.known(GUN));
        assertSame(SIZE, guns.of(GUN));
    }

    @Test
    void aGunThatCannotBeMeasuredHasNoSize() {
        guns.measure(GUN, () -> {
            throw new IllegalStateException("on purpose");
        }, 0);
        work.go();
        assertTrue(guns.known(GUN));
        assertNull(guns.of(GUN));
        assertFalse(guns.due(GUN, GunExtents.AGAIN_MS - 1));
        assertTrue(guns.due(GUN, GunExtents.AGAIN_MS));
    }
}
