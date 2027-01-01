package io.github.ryukadev.taczspray.client.perf;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FramesTest {
    private static final long MS = 1_000_000;

    /** A stretch of frames that took so many milliseconds each. */
    private static Frames.Stretch stretch(double... ms) {
        Frames frames = new Frames(1000);
        long now = 77;
        frames.begin(now);
        for (double m : ms) {
            frames.frame(now += (long) (m * MS));
        }
        return frames.end();
    }

    @Test
    void whatIsDoneAfterItBeganIsInTheFirstFrame() {
        Frames frames = new Frames(10);
        frames.frame(5 * MS);
        frames.begin(10 * MS);
        frames.frame(80 * MS);
        frames.frame(90 * MS);
        assertEquals(2, frames.taken());
        Frames.Stretch s = frames.end();
        assertEquals(70, s.max());
        assertFalse(s.within(50, 2));
        // nothing is taken between stretches
        frames.frame(500 * MS);
        assertEquals(0, frames.taken());
    }

    @Test
    void oneFrameTooLongIsTold() {
        assertTrue(stretch(5, 50, 5).within(50, 3));
        assertFalse(stretch(5, 50.1, 5).within(50, 3));
    }

    @Test
    void aStretchNotTakenWholeIsNotWithinAnything() {
        assertFalse(stretch().within(50, 1));
        assertFalse(stretch(5, 5).within(50, 3));
        Frames few = new Frames(2);
        few.begin(0);
        for (int k = 1; k <= 3; k++) {
            few.frame(k * MS);
        }
        Frames.Stretch s = few.end();
        assertEquals(1, s.lost());
        assertFalse(s.within(50, 2));
    }

    /** A slow frame is told apart from one the collector made slow; it is too long all the same. */
    @Test
    void whatTheCollectorTookInTheLongestFrameIsTold() {
        long[] taken = {1000};
        Frames frames = new Frames(10, () -> taken[0]);
        frames.begin(0);
        taken[0] += 7;
        frames.frame(10 * MS);
        taken[0] += 38;
        frames.frame(70 * MS);
        frames.frame(75 * MS);
        taken[0] += 5;
        frames.frame(85 * MS);
        Frames.Stretch s = frames.end();
        assertEquals(50, s.collected());
        assertEquals(38, s.inLongest());
        assertFalse(s.within(50, 4));
        // of the next stretch, none
        frames.begin(100 * MS);
        frames.frame(103 * MS);
        assertEquals(0, frames.end().inLongest());
    }

    @Test
    void against() {
        List<Frames.Stretch> without = List.of(stretch(10, 10, 10), stretch(10.4, 10.4, 10.4), stretch(9.6, 9.6, 9.6));
        // a tenth of 10 ms is more than the 0.8 ms they are apart
        assertTrue(all(Frames.against(List.of(stretch(10.9, 10.9, 10.9)), without)));
        assertFalse(all(Frames.against(List.of(stretch(11.1, 11.1, 11.1)), without)));
        // the same middle, and one frame in the hundred slow
        assertFalse(all(Frames.against(List.of(stretch(10, 10, 14)), without)));
        List<Frames.Stretch> apart = List.of(stretch(8, 8, 8), stretch(12, 12, 12));
        assertTrue(all(Frames.against(List.of(stretch(13.9, 13.9, 13.9)), apart)));
        assertFalse(all(Frames.against(List.of(stretch(14.1, 14.1, 14.1)), apart)));
    }

    @Test
    void nothingMeasuredIsNotWithinAnything() {
        assertFalse(all(Frames.against(List.of(), List.of(stretch(1)))));
        assertFalse(all(Frames.against(List.of(stretch(1)), List.of())));
        assertFalse(all(Frames.against(List.of(stretch()), List.of(stretch(1)))));
    }

    private static boolean all(List<Frames.Against> of) {
        return of.stream().allMatch(Frames.Against::ok);
    }

    @Test
    void theMiddleOfStretchesIsThatOfTheMiddleOne() {
        assertEquals(2, Frames.middle(List.of(stretch(9, 9, 9), stretch(1, 2, 30), stretch(1, 1, 1))));
        assertEquals(3, Frames.middle(List.of(stretch(3))));
        // nothing measured is within nothing
        assertTrue(Double.isNaN(Frames.middle(List.of())));
        assertTrue(Double.isNaN(Frames.middle(List.of(stretch(1), stretch()))));
        assertFalse(Frames.middle(List.of()) <= 1);
    }
}
