package io.github.ryukadev.taczspray.client.perf;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwapLogTest {
    static final long MS = 1_000_000L;
    static final long F1 = SwapLog.finishKey("pattern", "pattern", 0.2, 3, 4);
    static final long F2 = SwapLog.finishKey("other", "other", 0.5, 1, 2);

    /** A stack in the hand: compared by identity, read through {@link #HAND}. */
    record Stack(String gun, long finish) {
    }

    static final SwapLog.Hand HAND = new SwapLog.Hand() {
        @Override
        public String gunId(Object stack) {
            return ((Stack) stack).gun();
        }

        @Override
        public long finishKey(Object stack) {
            return ((Stack) stack).finish();
        }
    };

    /** A log on a clock the test sets. */
    static final class Clocked {
        long now;
        int reads;
        final SwapLog log;

        Clocked(int capacity) {
            log = new SwapLog(capacity, () -> {
                reads++;
                return now;
            });
        }

        /** One frame at {@code ms}: the hand as it starts. */
        void frame(long ms, int slot, Stack hand) {
            now = ms * MS;
            log.observe(slot, hand, HAND);
        }

        void drawn(long ms, String gun, long finish, boolean painted, boolean unsupported) {
            now = ms * MS;
            log.drawn(gun, finish, painted, unsupported);
        }
    }

    @Test
    void firstSightIsNoChange() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        assertFalse(c.log.waiting());
        assertEquals(0, c.log.size());
    }

    @Test
    void anotherPlayerIsAFirstSightAndDropsWhatWasOpen() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        c.frame(16, 1, new Stack("tacz:m4a1", F2));
        assertTrue(c.log.waiting());
        // the world is left with the change open; in the next one another painted gun is in another slot
        c.log.forget();
        assertFalse(c.log.waiting());
        c.frame(5000, 2, new Stack("tacz:awp", F1));
        assertFalse(c.log.waiting());
        assertEquals(0, c.log.size());
        c.frame(5016, 3, new Stack("tacz:ak47", F2));
        assertTrue(c.log.waiting());
    }

    @Test
    void aSteadyHandReadsNeitherTheStackNorTheClock() {
        Clocked c = new Clocked(8);
        Stack held = new Stack("tacz:ak47", F1);
        c.frame(0, 0, held);
        int reads = c.reads;
        for (int f = 1; f < 100; f++) {
            c.frame(f, 0, held);
        }
        assertEquals(reads, c.reads);
    }

    @Test
    void anotherSlotAfterAPutAwayIsW1AndPaintedAtOnceIsGradeA() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        Stack m4 = new Stack("tacz:m4a1", F2);
        c.frame(16, 1, m4);
        assertTrue(c.log.waiting());
        // the old gun is drawn being put away: not this change
        c.drawn(20, "tacz:ak47", F1, true, false);
        c.frame(400, 1, m4);
        c.drawn(401, "tacz:m4a1", F2, true, false);
        SwapLog log = c.log;
        assertFalse(log.waiting());
        assertEquals(1, log.size());
        assertEquals(SwapLog.Kind.W1, log.kind(0));
        assertEquals(SwapLog.Outcome.PAINTED_AT_ONCE, log.outcome(0));
        assertEquals(0, log.plainFrames(0));
        assertEquals(16 * MS, log.knownAt(0));
        assertEquals(401 * MS, log.shownAt(0));
    }

    @Test
    void plainFramesAreCountedOncePerFrame() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack(null, 0));
        Stack m4 = new Stack("tacz:m4a1", F2);
        c.frame(16, 1, m4);
        c.drawn(17, "tacz:m4a1", F2, false, false);
        c.drawn(18, "tacz:m4a1", F2, false, false);
        c.frame(32, 1, m4);
        c.drawn(33, "tacz:m4a1", F2, false, false);
        c.frame(48, 1, m4);
        c.drawn(49, "tacz:m4a1", F2, true, false);
        assertEquals(SwapLog.Outcome.PAINTED_LATER, c.log.outcome(0));
        assertEquals(2, c.log.plainFrames(0));
        // from an empty hand: W2 whatever the window
        assertEquals(SwapLog.Kind.W2, c.log.kind(0));
    }

    @Test
    void aQuickSwapFromAGunIsW2() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        Stack m4 = new Stack("tacz:m4a1", F2);
        c.frame(16, 1, m4);
        c.frame(66, 1, m4);
        c.drawn(66, "tacz:m4a1", F2, true, false);
        assertEquals(SwapLog.Kind.W2, c.log.kind(0));
    }

    @Test
    void aGunGivenIntoTheSameSlotIsW3AndTheSameGunHandedBackIsNoChange() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        // fired: the server hands back another stack of the same gun
        c.frame(16, 0, new Stack("tacz:ak47", F1));
        assertFalse(c.log.waiting());
        c.frame(32, 0, new Stack("tacz:m4a1", F2));
        c.drawn(33, "tacz:m4a1", F2, true, false);
        assertEquals(1, c.log.size());
        assertEquals(SwapLog.Kind.W3, c.log.kind(0));
    }

    @Test
    void swappedPastIsSkippedAndCutShortWhenChangedWhilePlain() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        c.frame(16, 1, new Stack("tacz:m4a1", F2));
        c.frame(32, 2, new Stack("tacz:ak47", F2));
        c.drawn(33, "tacz:ak47", F2, false, false);
        c.frame(48, 3, new Stack("tacz:m4a1", F1));
        assertEquals(SwapLog.Outcome.SKIPPED, c.log.outcome(0));
        assertEquals(SwapLog.Outcome.CUT_SHORT, c.log.outcome(1));
        assertTrue(c.log.waiting());
    }

    @Test
    void unsupportedAndGivenUp() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack(null, 0));
        c.frame(16, 1, new Stack("tacz:m4a1", F2));
        c.drawn(17, "tacz:m4a1", F2, false, true);
        assertEquals(SwapLog.Outcome.UNSUPPORTED, c.log.outcome(0));
        Stack ak = new Stack("tacz:ak47", F1);
        c.frame(32, 2, ak);
        for (int f = 0; f <= SwapLog.GIVE_UP; f++) {
            c.frame(48 + f, 2, ak);
        }
        assertEquals(SwapLog.Outcome.UNSEEN, c.log.outcome(1));
        Stack m4 = new Stack("tacz:m4a1", F2);
        c.frame(2000, 3, m4);
        for (int f = 0; f <= SwapLog.GIVE_UP + 1; f++) {
            c.drawn(2001 + f, "tacz:m4a1", F2, false, false);
            c.frame(2001 + f, 3, m4);
        }
        assertEquals(SwapLog.Outcome.NEVER_PAINTED, c.log.outcome(2));
    }

    @Test
    void theRingKeepsTheNewest() {
        Clocked c = new Clocked(4);
        c.frame(0, 0, new Stack(null, 0));
        for (int i = 1; i <= 6; i++) {
            c.frame(i * 100L, i % 9, new Stack("tacz:gun" + i, F1));
            c.drawn(i * 100L, "tacz:gun" + i, F1, true, false);
        }
        assertEquals(4, c.log.size());
        assertEquals(6, c.log.written());
        assertEquals("tacz:gun3", c.log.gun(0));
        assertEquals("tacz:gun6", c.log.gun(3));
    }

    @Test
    void finishKeyIsNeverZeroAndTellsFinishesApart() {
        assertTrue(F1 != 0 && F2 != 0 && F1 != F2);
        assertEquals(F1, SwapLog.finishKey("pattern", "pattern", 0.2, 3, 4));
    }

    /** A change from slot 0 known at 1000 ms, its frames 10 ms each, shown at {@code shown}, painted at the frame at done. */
    private static SwapLog changed(Making making, long shown, long painted, Meter.Wait why) {
        Clocked c = new Clocked(8);
        c.log.makings(finish -> finish == F2 ? making : null);
        c.frame(990, 0, new Stack("tacz:ak47", F1));
        Stack m4 = new Stack("tacz:m4a1", F2);
        for (long at = 1000; at <= painted; at += 10) {
            c.frame(at, 1, m4);
            if (at >= shown) {
                c.log.drawn("tacz:m4a1", F2, at == painted, false, at == painted ? null : why);
            }
        }
        assertEquals(1, c.log.size());
        return c.log;
    }

    @Test
    void madeBeforeItWasKnownIsAhead() {
        SwapLog log = changed(MakingTest.of(5, 900, 1, false, 10, 2, 13, 2, 850, 20), 1300, 1300, null);
        assertTrue(log.ahead(0));
        assertTrue(log.could(0));
        assertFalse(log.missed(0));
    }

    @Test
    void whatCouldBeMadeInTimeAndWasNotIsMissed() {
        // 18 ms to compose and 300 to do it in; begun after 290
        SwapLog log = changed(MakingTest.of(5, 1320, 1, false, 10, 2, 13, 2, 1290, 18), 1300, 1320,
                Meter.Wait.COMPOSING);
        assertFalse(log.ahead(0));
        assertEquals(1020 * MS, log.couldAt(0));
        assertTrue(log.could(0));
        assertTrue(log.missed(0));
        assertEquals(30, log.lateBy(0));
        assertFalse(log.unmade(0));
        assertFalse(log.putOff(0));
        assertEquals(Meter.Wait.COMPOSING, log.waitedFor(0));
        // the same painted in time
        SwapLog there = changed(MakingTest.of(5, 1290, 1, false, 10, 2, 13, 2, 1260, 18), 1300, 1300, null);
        assertTrue(there.could(0));
        assertFalse(there.missed(0));
        assertEquals(0, there.lateBy(0), "nobody saw it was");
        // one frame late is missed too
        SwapLog close = changed(MakingTest.of(5, 1030, 1, false, 10, 2, 13, 2, 1012, 17), 1020, 1030,
                Meter.Wait.COMPOSING);
        assertTrue(close.missed(0));
        assertEquals(1, close.lateBy(0));
    }

    @Test
    void framesOfAnyLengthAreGoneBy() {
        // one of 80 ms and two of 5, and it first in turn all along: taken back at 1110, shown at 1090
        Making first = MakingTest.of(5, 1110, 1, false, 10, 2, 1000, 2, 1080, 25);
        Clocked c = new Clocked(8);
        c.log.makings(finish -> finish == F2 ? first : null);
        c.frame(990, 0, new Stack("tacz:ak47", F1));
        Stack m4 = new Stack("tacz:m4a1", F2);
        for (long at : new long[]{1000, 1080, 1085, 1090, 1110}) {
            c.frame(at, 1, m4);
            if (at >= 1090) {
                c.log.drawn("tacz:m4a1", F2, at == 1110, false, null);
            }
        }
        assertEquals(SwapLog.Outcome.PAINTED_LATER, c.log.outcome(0));
        assertFalse(c.log.could(0));
        assertEquals(1110 * MS, c.log.couldAt(0));
        assertEquals(0, c.log.lateBy(0));
        // given into the hand and shown in the same frame: nothing can be composed within one
        SwapLog same = changed(MakingTest.of(5, 1010, 1, false, 10, 2, 13, 2, 1001, 5), 1000, 1010,
                Meter.Wait.COMPOSING);
        assertFalse(same.missed(0));
        assertEquals(0, same.lateBy(0));
    }

    @Test
    void paintedAtOnceCouldBe() {
        assertTrue(changed(null, 1010, 1010, null).could(0));
        assertFalse(changed(null, 1010, 1010, null).missed(0));
    }

    @Test
    void whatCouldNotBeInTimeIsNotMissed() {
        // given into the hand: shown the next frame
        SwapLog log = changed(MakingTest.of(5, 1020, 1, false, 10, 2, 13, 2, 1001, 18), 1010, 1020,
                Meter.Wait.COMPOSING);
        assertFalse(log.could(0));
        assertFalse(log.missed(0));
        assertEquals(0, log.lateBy(0));
        // its region was found only then
        assertFalse(changed(MakingTest.of(1295, 1340, 1, false, 10, 2, 1300, 2, 1310, 20), 1300, 1340,
                Meter.Wait.PENDING).could(0));
        // it could not have been in time, and lay waiting for three seconds all the same
        SwapLog long0 = changed(MakingTest.of(5, 4020, 1, false, 10, 2, 13, 2, 4001, 18), 1010, 4020,
                Meter.Wait.COMPOSING);
        assertFalse(long0.missed(0));
        assertEquals(300, long0.lateBy(0));
    }

    @Test
    void whatWasPutOffIsToldApart() {
        // no memory for it
        Making late = MakingTest.of(5, 1320, 1, false, 10, 2, 13, 2, 1290, 18);
        SwapLog short0 = changed(late, 1300, 1320, Meter.Wait.BUDGET);
        assertFalse(short0.could(0));
        assertTrue(short0.putOff(0));
        assertEquals(0, short0.lateBy(0));
        // its files not given at first
        SwapLog again = changed(MakingTest.putOff(late, 1308), 1300, 1320, Meter.Wait.PENDING);
        assertFalse(again.missed(0));
        assertTrue(again.putOff(0));
        // put off once, long before it was taken in hand: no reason to be plain, made before or not
        SwapLog long0 = changed(MakingTest.putOff(late, 15), 1300, 1320, Meter.Wait.COMPOSING);
        assertTrue(long0.missed(0));
        assertFalse(long0.putOff(0));
        SwapLog before = changed(MakingTest.putOff(MakingTest.of(5, 900, 1, false, 10, 2, 13, 2, 850, 20), 870), 1300,
                1320, Meter.Wait.COMPOSING);
        assertTrue(before.missed(0));
        assertFalse(before.putOff(0));
        assertEquals(0, before.lateBy(0), "it was there: late is not what it was");
    }

    @Test
    void shownAndNeverPaintedIsToldApart() {
        Clocked c = new Clocked(8);
        c.frame(0, 0, new Stack("tacz:ak47", F1));
        Stack m4 = new Stack("tacz:m4a1", F2);
        // plain for sixty frames, then another gun
        for (int k = 1; k <= 60; k++) {
            c.frame(10L * k, 1, m4);
            c.drawn(10L * k, "tacz:m4a1", F2, false, false);
        }
        // and that one plain until it is given up on
        Stack aug = new Stack("tacz:aug", F1);
        for (int k = 61; c.log.written() < 2; k++) {
            c.frame(10L * k, 2, aug);
            c.drawn(10L * k, "tacz:aug", F1, false, false);
        }
        assertEquals(SwapLog.Outcome.CUT_SHORT, c.log.outcome(0));
        assertEquals(SwapLog.Outcome.NEVER_PAINTED, c.log.outcome(1));
        for (int k = 0; k < 2; k++) {
            assertTrue(c.log.unmade(k));
            assertFalse(c.log.could(k));
            assertEquals(-1, c.log.couldAt(k));
        }
        assertTrue(PerfText.underWay(new PerfText.Queue(0, 0, 0, 0, 0), c.log).contains(", 2 never painted, 0 put off"));
        // one that cannot be drawn is not among them
        c.frame(9990, 3, new Stack("tacz:awp", F2));
        c.drawn(9990, "tacz:awp", F2, false, true);
        assertEquals(SwapLog.Outcome.UNSUPPORTED, c.log.outcome(2));
        assertFalse(c.log.unmade(2));
    }

    @Test
    void anothersChangeTellsNothingOfItsMaking() {
        Clocked c = new Clocked(2);
        c.log.makings(finish -> MakingTest.of(5, 0, 1, false, 10, 2, 13, 2, 850, 20));
        c.log.record(SwapLog.Kind.W4, 0, 1, 2, 1, "tacz:ak47", SwapLog.Outcome.PAINTED_LATER);
        assertFalse(c.log.ahead(0));
        assertFalse(c.log.could(0));
    }
}
