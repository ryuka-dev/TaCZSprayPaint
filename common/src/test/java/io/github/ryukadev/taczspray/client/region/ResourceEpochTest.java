package io.github.ryukadev.taczspray.client.region;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceEpochTest {
    @Test
    void aReadIsSoundOnlyWithinOneSettledEpoch() {
        ResourceEpoch r = new ResourceEpoch();
        long e = r.settled(() -> true);
        assertTrue(r.sound(e));
        r.reloadBegins();
        assertFalse(r.sound(e), "the packs are being closed");
        assertTrue(r.reloading());
        r.swapped();
        assertFalse(r.sound(e), "other packs now");
        long after = r.settled(() -> true);
        assertTrue(r.sound(after));
        assertTrue(r.reloading(), "the reload's other work goes on");
        r.reloadDone();
        assertFalse(r.reloading());
        assertTrue(r.sound(after), "the end of a reload does not change what is read");
    }

    @Test
    void overlappingReloadsAndOnesThatFail() {
        ResourceEpoch r = new ResourceEpoch();
        r.reloadBegins();   // the render thread's
        r.reloadBegins();   // the server's, at once
        r.swapped();
        assertEquals(-1, r.settled(() -> false), "still swapping: no epoch to read in");
        r.swapFailed();
        long e = r.settled(() -> true);
        assertTrue(r.sound(e));
        r.reloadDone();
        assertFalse(r.reloading());
        // a hook firing once too often does not leave it below nought
        r.reloadDone();
        r.swapped();
        r.reloadBegins();
        assertFalse(r.sound(e));
        r.swapped();
        assertTrue(r.sound(r.settled(() -> true)));
    }

    @Test
    void closedNothingIsSound() {
        ResourceEpoch r = new ResourceEpoch();
        long e = r.settled(() -> true);
        r.close();
        assertFalse(r.sound(e));
        assertEquals(-1, r.settled(() -> true));
        assertTrue(r.closed());
    }
}
