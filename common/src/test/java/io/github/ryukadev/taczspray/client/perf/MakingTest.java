package io.github.ryukadev.taczspray.client.perf;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MakingTest {
    static final long MS = 1_000_000L;

    /** Times in ms: head, describe, compose, each {begun, took}, a step there was not begun at -1. */
    static Making of(long region, long made, int units, boolean together, long... steps) {
        long[] began = new long[Making.STEPS];
        long[] took = new long[Making.STEPS];
        for (int i = 0; i < Making.STEPS; i++) {
            began[i] = steps[2 * i] < 0 ? -1 : steps[2 * i] * MS;
            took[i] = steps[2 * i + 1] * MS;
        }
        return new Making(region < 0 ? -1 : region * MS, made * MS, units, began, took, together, -1);
    }

    static Making putOff(Making m, long until) {
        return new Making(m.regionAt(), m.madeAt(), m.units(), m.began(), m.took(), m.together(), until * MS);
    }

    /** The frame it could be made in, of thirty of 10 ms each from 1000 on. */
    private static int could(Making m) {
        long[] starts = new long[30];
        for (int k = 0; k < starts.length; k++) {
            starts[k] = (1000 + 10L * k) * MS;
        }
        return m.couldBeMade(starts, starts.length);
    }

    private static int could(Making m, long... starts) {
        long[] at = new long[starts.length];
        for (int k = 0; k < at.length; k++) {
            at[k] = starts[k] * MS;
        }
        return m.couldBeMade(at, at.length);
    }

    @Test
    void composedAloneTakesItsTimeAndAFrameForEachOtherUnit() {
        // read long before; composed for 18 ms, uploaded in 3, the first as it is taken back
        Making m = of(5, 1100, 3, false, 10, 2, 13, 2, 1050, 18);
        assertEquals(2 + 2, could(m));
        assertEquals(22 * MS, m.work());
        assertFalse(m.by(1000 * MS));
        assertTrue(m.by(1100 * MS));
        // done as a frame starts is too late for it: handing it over takes something too
        assertEquals(3, could(of(5, 1100, 1, false, 10, 2, 13, 2, 1050, 20)));
    }

    @Test
    void readAfterwardsTooEachHandingOverWaitsForAFrame() {
        // head: a frame; the rest with the composing in one, 23 ms: three
        assertEquals(1 + 3, could(of(5, 1040, 1, true, 1000, 2, 1010, 3, 1013, 20)));
        // composed on its own after being read: a frame, a frame, two
        assertEquals(1 + 1 + 2, could(of(5, 1040, 1, false, 1000, 2, 1010, 3, 1020, 18)));
    }

    @Test
    void whatWasDoneOrBegunBeforeCountsForWhatWasLeftOfIt() {
        // composing since 990: 8 ms of it were left at 1000
        Making m = of(5, 1030, 2, false, 10, 2, 13, 2, 990, 18);
        assertEquals(1 + 1, could(m));
        // composed, only uploading was left: its first part at once
        assertEquals(1, could(m, 1015, 1025, 1035));
        // made before: the first frame has it
        assertEquals(0, could(of(5, 900, 1, false, 10, 2, 13, 2, 850, 20)));
    }

    @Test
    void aRegionFoundMeanwhileIsWhenItBegins() {
        // the head read at once, the region there 95 ms later, noticed as the next frame starts
        assertEquals(10 + 3, could(of(1095, 1300, 1, true, 1001, 2, 1110, 3, 1113, 20)));
    }

    @Test
    void itGoesByTheFramesThereWere() {
        // 27 ms of it, handed over as a frame of 80 ms starts: there at the next
        Making m = of(5, 1100, 1, true, 10, 2, 1000, 2, 1002, 25);
        assertEquals(1, could(m, 1000, 1080, 1085, 1090));
        // the same once short ones come first
        assertEquals(3, could(m, 1000, 1005, 1010, 1090));
        // later than all there were
        assertEquals(3, could(m, 1000, 1005, 1010));
        // read in the first, 80 ms long, and composed after: the frame of 110 takes it back, not that of 1090
        Making twice = of(5, 1110, 1, false, 10, 2, 1000, 2, 1080, 25);
        assertEquals(4, could(twice, 1000, 1080, 1085, 1090, 1110));
    }
}
