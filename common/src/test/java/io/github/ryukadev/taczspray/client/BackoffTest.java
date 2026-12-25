package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What could not be done just now is tried again after one, five and thirty seconds; then given up, or every thirty. */
class BackoffTest {
    @Test
    void givesUpAfterThreeWaitsAndSaysSoOnce() {
        Backoff<String> b = new Backoff<>(true);
        assertFalse(b.waiting("a", 0));
        assertEquals(1000, b.failed("a", 0));
        assertTrue(b.waiting("a", 999));
        assertFalse(b.waiting("a", 1000));
        assertEquals(6000, b.failed("a", 1000));
        assertEquals(36000, b.failed("a", 6000));
        assertEquals(-1, b.failed("a", 36000), "the fourth failure gives it up");
        assertFalse(b.waiting("a", 36001));
        assertEquals(0, b.size(), "given up, it is the caller's to keep as failed");
        assertFalse(b.waiting("b", 1), "one thing's waiting is its own");
    }

    @Test
    void oneThatDoesNotGiveUpWaitsThirtySecondsOnAndOn() {
        Backoff<String> b = new Backoff<>(false);
        b.failed("a", 0);
        b.failed("a", 1000);
        b.failed("a", 6000);
        assertEquals(66000, b.failed("a", 36000));
        assertEquals(96000, b.failed("a", 66000));
    }

    @Test
    void doneForgottenOrIdleStartsAfresh() {
        Backoff<String> b = new Backoff<>(true);
        b.failed("a", 0);
        b.failed("a", 1000);
        assertTrue(b.tried("a"), "past its wait too");
        b.done("a");
        assertFalse(b.tried("a"));
        assertFalse(b.waiting("a", 1001));
        assertEquals(2001, b.failed("a", 1001));
        b.failed("x_custom", 0);
        b.removeIf(k -> k.startsWith("x"));
        assertFalse(b.waiting("x_custom", 1));
        assertEquals(1, b.size());
        b.tidy(2001 + Backoff.IDLE_MS);
        assertEquals(1, b.size(), "not idle long enough yet");
        b.tidy(2002 + Backoff.IDLE_MS);
        assertEquals(0, b.size());
    }
}
