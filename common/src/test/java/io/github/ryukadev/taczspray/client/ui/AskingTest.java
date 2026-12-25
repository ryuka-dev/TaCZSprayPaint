package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockWire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AskingTest {
    private final Asking asking = new Asking();
    private final List<byte[]> sent = new ArrayList<>();

    private static UnlockWire.Draw draw(int nonce) {
        return new UnlockWire.Draw(nonce, false, "plain", 10);
    }

    private static UnlockWire.Reply reply(int nonce, UnlockWire.Status status) {
        return new UnlockWire.Reply(nonce, status, "", List.of(), List.of());
    }

    @Test
    void nothingElseIsPaidForWhileOneIsUnderWay() {
        assertTrue(asking.ask(draw(5), 0, sent::add));
        assertFalse(asking.ask(draw(6), 1, sent::add));
        assertEquals(1, sent.size());
        assertArrayEquals(UnlockWire.encode(draw(5)), sent.get(0));
        UnlockWire.Reply done = reply(5, UnlockWire.Status.DONE);
        asking.answered(5, done);
        assertNull(asking.waiting());
        Asking.Result r = asking.take();
        assertEquals(draw(5), r.asked());
        assertSame(done, r.reply());
        assertFalse(r.unknown());
        assertNull(asking.take(), "told once");
        assertTrue(asking.ask(draw(7), 2, sent::add));
    }

    /** The server may have done it and be slow to say so: asking again would pay again. */
    @Test
    void timeDoesNotEndTheWait() {
        asking.ask(draw(5), 100, sent::add);
        assertFalse(asking.slow(100 + Asking.SLOW - 1));
        assertTrue(asking.slow(100 + Asking.SLOW));
        assertFalse(asking.ask(draw(6), 100 + 1000 * Asking.SLOW, sent::add));
        assertEquals(draw(5), asking.waiting());
        assertEquals(1, sent.size());
    }

    @Test
    void anAnswerToSomethingAskedLaterMeansItsOwnWillNotCome() {
        asking.ask(draw(5), 0, sent::add);
        asking.answered(4, reply(4, UnlockWire.Status.DONE));
        assertEquals(draw(5), asking.waiting(), "an answer to something before it says nothing");
        asking.answered(6, reply(6, UnlockWire.Status.DONE));
        Asking.Result r = asking.take();
        assertNull(r.reply(), "that one is not its answer");
        assertTrue(r.unknown());
        assertNull(asking.waiting());
    }

    @Test
    void anAnswerThatDoesNotReadEndsItToo() {
        asking.ask(draw(5), 0, sent::add);
        byte[] bytes = UnlockWire.encode(reply(5, UnlockWire.Status.DONE));
        bytes[bytes.length - 1] = 99;
        assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeReply(bytes));
        asking.answered(UnlockWire.answeredNonce(bytes).orElseThrow(), null);
        assertTrue(asking.take().unknown());
        assertTrue(UnlockWire.answeredNonce(new byte[0]).isEmpty());
    }

    @Test
    void whatTheServerCouldNotSayIsNotKnown() {
        asking.ask(draw(5), 0, sent::add);
        asking.answered(5, reply(5, UnlockWire.Status.UNAVAILABLE));
        assertTrue(asking.take().unknown(), "it may have been done");
        asking.ask(draw(6), 0, sent::add);
        asking.answered(6, reply(6, UnlockWire.Status.LIMITED));
        assertFalse(asking.take().unknown(), "it was not");
        assertEquals(2, sent.size(), "and is not asked again by itself");
    }

    /** No answer comes to what was never sent. */
    @Test
    void whatCannotBeSentIsNotWaitedFor() {
        UnlockWire.Request no = new UnlockWire.Favorites(5, java.util.Collections.nCopies(5000, "gold"));
        assertThrows(IllegalArgumentException.class, () -> asking.ask(no, 0, sent::add));
        assertNull(asking.waiting());
        assertTrue(asking.ask(draw(6), 0, sent::add));
    }

    @Test
    void theEndOfTheConnectionEndsItWithoutAResult() {
        asking.ask(draw(5), 0, sent::add);
        asking.clear();
        assertNull(asking.waiting());
        assertNull(asking.take());
        asking.ask(draw(6), 0, sent::add);
        asking.answered(6, reply(6, UnlockWire.Status.DONE));
        asking.clear();
        assertNull(asking.take(), "nor is one told of the last connection");
    }
}
