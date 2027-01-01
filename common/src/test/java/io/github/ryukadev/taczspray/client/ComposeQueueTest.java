package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.ComposeQueue.Rank;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whose turn it is to be composed. */
class ComposeQueueTest {
    private final ComposeQueue<String> queue = new ComposeQueue<>();

    private String next(long now) {
        List<String> order = queue.order(now);
        return order.isEmpty() ? null : order.get(0);
    }

    private List<String> drain(long now) {
        List<String> out = new ArrayList<>();
        for (String k; (k = next(now)) != null; ) {
            queue.handed(k, k);
            out.add(k);
        }
        return out;
    }

    @Test
    void theMostWantedFirstThenTheNearerThenTheFirstAsked() {
        queue.ask("frame far", Rank.WORLD, 100, 0);
        queue.ask("frame near", Rank.WORLD, 1, 0);
        queue.ask("other", Rank.OTHERS_HELD, 400, 0);
        queue.carry("pack a", Rank.PACK);
        queue.carry("pack b", Rank.PACK);
        queue.carry("hotbar", Rank.HOTBAR);
        queue.ask("hand", Rank.HAND, 0, 0);
        queue.ask("screen", Rank.SCREEN, 0, 0);
        assertEquals(List.of("screen", "hand", "hotbar", "pack a", "pack b", "other", "frame near", "frame far"),
                drain(0));
    }

    @Test
    void askedInTwoPlacesItIsOneItemWantedAsWhereItIsWantedMost() {
        assertTrue(queue.ask("a", Rank.WORLD, 9, 0));
        assertFalse(queue.ask("a", Rank.HAND, 0, 0));
        assertEquals(1, queue.size());
        assertEquals(Rank.HAND, queue.rank("a", 0));
        // the hand let it go long ago; the frame still shows it
        queue.ask("a", Rank.WORLD, 9, 5000);
        assertEquals(Rank.WORLD, queue.rank("a", 5000));
    }

    @Test
    void whatIsNotAskedForAgainIsDroppedAndWhatIsCarriedIsNot() {
        queue.ask("gone", Rank.OTHERS_HELD, 0, 0);
        queue.carry("carried", Rank.PACK);
        assertEquals("carried", next(1001));
        assertFalse(queue.has("gone"));
        assertEquals("carried", next(1_000_000));
        queue.putDown();
        assertNull(next(1_000_000));
        assertEquals(0, queue.size());
    }

    @Test
    void swappedPastItGoesBackToWhereItIsCarried() {
        queue.ask("first", Rank.HAND, 0, 0);
        queue.carry("first", Rank.HAND);
        queue.carry("second", Rank.HOTBAR);
        // the next slot is taken in hand before the first was begun
        queue.putDown();
        queue.carryOn("first", Rank.HOTBAR);
        queue.carryOn("second", Rank.HAND);
        queue.carryOn("made already", Rank.HOTBAR);
        assertEquals(Rank.HOTBAR, queue.rank("first", 10));
        assertEquals(List.of("second", "first"), drain(10));
        assertEquals(2, queue.size());
    }

    @Test
    void handedOverItWaitsNoMoreUntilItComesBackAndOnlyFromWhatItWasHandedAs() {
        queue.carry("a", Rank.PACK);
        Object old = new Object();
        Object task = new Object();
        queue.handed("a", task);
        assertNull(next(0));
        assertTrue(queue.has("a"));
        assertFalse(queue.back("a", old, true));
        assertNull(next(0), "a task forgotten since says nothing of it");
        assertFalse(queue.gaveWay("a"));
        assertEquals(task, queue.task("a"));
        assertTrue(queue.back("a", task, true));
        assertNull(queue.task("a"));
        assertEquals("a", next(0));
        assertTrue(queue.gaveWay("a"));
    }

    @Test
    void onlyWhatIsNotLookedAtGivesWayAndOnlyToThePlayersOwn() {
        assertFalse(Rank.SCREEN.givesWayTo(Rank.SCREEN));
        assertFalse(Rank.HAND.givesWayTo(Rank.SCREEN));
        assertTrue(Rank.HOTBAR.givesWayTo(Rank.HAND));
        assertFalse(Rank.HOTBAR.givesWayTo(Rank.HOTBAR));
        assertTrue(Rank.PACK.givesWayTo(Rank.HOTBAR));
        assertTrue(Rank.WORLD.givesWayTo(Rank.HOTBAR));
        assertFalse(Rank.WORLD.givesWayTo(Rank.PACK));
        assertFalse(Rank.WORLD.givesWayTo(Rank.OTHERS_HELD));
    }

    @Test
    void theNearestOfThoseAskingAtOnceCounts() {
        queue.ask("a", Rank.WORLD, 50, 0);
        queue.ask("b", Rank.WORLD, 20, 0);
        queue.ask("a", Rank.WORLD, 10, 0);
        assertEquals("a", next(0));
        // it moved away
        queue.ask("a", Rank.WORLD, 90, 16);
        queue.ask("b", Rank.WORLD, 20, 16);
        assertEquals("b", next(16));
    }

    @Test
    void handedOverAndSwappedPastItIsNotInTheHandsAnyMore() {
        queue.ask("past", Rank.HAND, 0, 0);
        queue.carry("past", Rank.HAND);
        queue.handed("past", new Object());
        queue.putDown();
        queue.carryOn("past", Rank.HOTBAR);
        assertEquals(Rank.HOTBAR, queue.rank("past", 10), "what is in the hands now goes before it");
    }

    @Test
    void whatIsDrawnTooIsNotOnlyCarried() {
        queue.carry("a", Rank.HOTBAR);
        assertTrue(queue.onlyCarried("a", 0));
        queue.ask("a", Rank.HOTBAR, 0, 100);
        assertFalse(queue.onlyCarried("a", 200));
        assertTrue(queue.onlyCarried("a", 5000), "not drawn of late");
        assertFalse(queue.onlyCarried("nowhere", 0));
    }
}
