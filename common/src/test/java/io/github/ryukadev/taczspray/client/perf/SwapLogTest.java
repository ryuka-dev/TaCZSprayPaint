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
}
