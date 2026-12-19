package io.github.ryukadev.taczspray.client.perf;

import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The counting that is always on allocates nothing while it is fed: what is measured on the render thread every frame
 * and every composition must not add garbage of its own. (What the loaders read to feed it is kept to plain reads of
 * values; that side is not covered here.)
 */
class PerfAllocationTest {
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    @Test
    void feedingAllocatesNothing() {
        Meter m = new Meter();
        SwapLog log = new SwapLog(256, System::nanoTime);
        long f = SwapLog.finishKey("a", "b", 0.3, 1, 2);
        Object[] refs = {new SwapLogTest.Stack("tacz:ak47", f), new SwapLogTest.Stack("tacz:m4a1", f),
                new SwapLogTest.Stack(null, 0)};
        String[] guns = {"tacz:ak47", "tacz:m4a1", null};
        long[] window = new long[3];
        // warmed up first, so that what the JIT and class loading allocate is not counted
        run(m, log, refs, guns, f, window, 200_000);
        long before = THREADS.getCurrentThreadAllocatedBytes();
        run(m, log, refs, guns, f, window, 1_000_000);
        long after = THREADS.getCurrentThreadAllocatedBytes();
        assertEquals(0, after - before);
    }

    @Test
    void watchingOthersAllocatesNothingOnceTheyAreKnown() {
        SwapLog log = new SwapLog(256, System::nanoTime);
        OtherHands hands = new OtherHands(log, System::nanoTime);
        long f = SwapLog.finishKey("a", "b", 0.3, 1, 2);
        Object[] refs = {new SwapLogTest.Stack("tacz:ak47", f), new SwapLogTest.Stack("tacz:m4a1", f),
                new SwapLogTest.Stack(null, 0)};
        Object[] who = {new Object(), new Object(), new Object()};
        // warmed up first; each thing is met (and its record made) here
        others(hands, who, refs, 200_000);
        long before = THREADS.getCurrentThreadAllocatedBytes();
        others(hands, who, refs, 1_000_000);
        long after = THREADS.getCurrentThreadAllocatedBytes();
        assertEquals(0, after - before);
    }

    private static void others(OtherHands hands, Object[] who, Object[] refs, int n) {
        for (int i = 0; i < n; i++) {
            hands.frame();
            for (int w = 0; w < who.length; w++) {
                // mostly steady; now and then another gun
                Object ref = refs[((i / 11) + w) % 3];
                hands.observe(who[w], ref, SwapLogTest.HAND);
                if (hands.waiting()) {
                    hands.drawn(who[w], ref, (i & 3) == 0, (i & 7) == 1);
                }
            }
        }
    }

    private static void run(Meter m, SwapLog log, Object[] refs, String[] guns, long f, long[] window, int n) {
        long t = 0;
        for (int i = 0; i < n; i++) {
            t = m.lap(Meter.Seg.READ, t);
            m.add(Meter.Seg.COMPOSE, i);
            if ((i & 1) == 0) {
                m.waited(Meter.Wait.GAP);
            } else {
                m.served();
            }
            m.lastWait();
            int k = (i / 7) % 3;
            log.observe(k, refs[k], SwapLogTest.HAND);
            if (log.waiting()) {
                log.drawn(guns[k], f, (i & 3) == 0, false);
            }
            m.frame();
            if (i % 1000 == 0) {
                m.takeWindow(window);
            }
        }
    }
}
