package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What could not be done just now is tried again after one, five, then every thirty seconds, until done. */
class BackoffTest {
    @Test
    void waitsLongerEachTimeUpToThirtySeconds() {
        Backoff<String> b = new Backoff<>();
        assertFalse(b.waiting("a", 0));
        assertEquals(1000, b.failed("a", 0));
        assertTrue(b.waiting("a", 999));
        assertFalse(b.waiting("a", 1000));
        assertEquals(6000, b.failed("a", 1000));
        assertEquals(36000, b.failed("a", 6000));
        assertEquals(66000, b.failed("a", 36000));
        assertFalse(b.waiting("b", 1), "one thing's waiting is its own");
    }

    @Test
    void doneOrForgottenStartsAfresh() {
        Backoff<String> b = new Backoff<>();
        b.failed("a", 0);
        b.failed("a", 1000);
        b.done("a");
        assertFalse(b.waiting("a", 1001));
        assertEquals(2001, b.failed("a", 1001));
        b.failed("x_custom", 0);
        b.removeIf(k -> k.startsWith("x"));
        assertFalse(b.waiting("x_custom", 1));
        assertEquals(1, b.size());
        b.clear();
        assertEquals(0, b.size());
    }
}
