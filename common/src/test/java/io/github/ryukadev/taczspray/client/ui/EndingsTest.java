package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockWire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndingsTest {
    private final Asking asking = new Asking();
    private final Wishes wishes = new Wishes();
    private final List<String> told = new ArrayList<>();
    private final Endings endings = new Endings(asking, wishes, r -> told.add("chat " + r.asked().nonce()));
    private int nonce;

    private final class Shown implements Endings.Screen {
        private final String name;
        private boolean closes;

        private Shown(String name) {
            this.name = name;
        }

        @Override
        public void ended(Asking.Result result) {
            told.add(name + " " + result.asked().nonce());
            if (closes) {
                endings.closed(this);
            }
        }

        @Override
        public void ended(Wishes.Outcome outcome) {
            told.add(name + " " + outcome.target());
        }
    }

    private static UnlockWire.Reply done(int nonce) {
        return new UnlockWire.Reply(nonce, UnlockWire.Status.DONE, "", List.of(), List.of());
    }

    private boolean spend() {
        return asking.ask(new UnlockWire.Draw(++nonce, false, UnlockPool.PLAIN, 10), 0, b -> { });
    }

    /** One that spends and one that does not, both answered. */
    private void both() {
        assertTrue(spend());
        asking.answered(nonce, done(nonce));
        wishes.reroll();
        UnlockWire.Request q = wishes.next(0, UnlockWire.Config.NONE, () -> ++nonce);
        wishes.answered(q.nonce(), done(q.nonce()), 0);
    }

    @Test
    void theOpenScreenIsToldOnce() {
        Shown screen = new Shown("screen");
        endings.opened(screen);
        endings.opened(screen);
        both();
        assertEquals(List.of(), told, "not before the tick");
        endings.tick();
        endings.tick();
        assertEquals(List.of("screen 1", "screen REROLL"), told);
    }

    /** What ended while no screen was open would be read as what the player just did. */
    @Test
    void aScreenOpenedLaterIsToldNothingOld() {
        both();
        endings.tick();
        assertEquals(List.of("chat 1"), told, "what was spent is said; how a choice ended shows");
        endings.opened(new Shown("screen"));
        endings.tick();
        assertEquals(List.of("chat 1"), told);
    }

    @Test
    void aScreenThatClosedIsToldNothingAndDoesNotTakeTheNextOnesPlace() {
        Shown first = new Shown("first");
        Shown second = new Shown("second");
        endings.opened(first);
        endings.opened(second);
        endings.closed(first);
        both();
        endings.tick();
        assertEquals(List.of("second 1", "second REROLL"), told);
        told.clear();
        second.closes = true;
        both();
        endings.tick();
        assertEquals(List.of("second 3"), told, "it closed over the first");
    }

    /** Between an answer and the tick that tells of it, another request would put its own in its place. */
    @Test
    void nothingIsPaidForUntilTheLastResultIsTold() {
        endings.opened(new Shown("screen"));
        assertTrue(spend());
        asking.answered(nonce, done(nonce));
        assertFalse(spend());
        endings.tick();
        assertTrue(spend());
        assertEquals(List.of("screen 1"), told);
    }
}
