package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A client's request from its bytes to the answer, with the loader's half played by a stand-in. */
class UnlockRequestsTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    private static final String GUN = "tacz:ak47";
    private static final UnlockFacts FACTS = new UnlockFacts(Map.of(GUN, "rifle"), Set.of(GUN), Set.of("rifle"),
            TestTables.of(Map.of("walnut", Set.of(GUN)), Map.of(), Map.of(GUN, "rifle")));

    /** The loader's half: a record in memory, and what each action gives. */
    private static final class Stand implements UnlockRequests.Server {
        UnlockRecord record = UnlockRecord.empty(ME).unlock("walnut");
        boolean unlock = true;
        boolean writable = true;
        UnlockOutcome next = new UnlockOutcome.Rerolled();
        boolean fails;
        final List<String> did = new ArrayList<>();

        Stand() {
        }

        Stand(UnlockOutcome next) {
            this.next = next;
        }

        @Override
        public boolean unlockMode() {
            return unlock;
        }

        @Override
        public UnlockFacts facts() {
            return FACTS;
        }

        @Override
        public boolean change(UnaryOperator<UnlockRecord> change) {
            if (writable) {
                record = change.apply(record);
            }
            return writable;
        }

        @Override
        public UnlockOutcome draw(boolean ten, String pool, long seen) {
            did.add("draw " + ten + " " + pool + " at " + seen);
            if (fails) {
                throw new IllegalStateException("a hook threw");
            }
            return next;
        }

        @Override
        public UnlockOutcome toCredits(long pigment, long seen) {
            did.add("credits " + pigment + " for " + seen);
            return next;
        }

        @Override
        public UnlockOutcome toPattern(String look, long seen) {
            did.add("pattern " + look + " at " + seen);
            return next;
        }

        @Override
        public UnlockOutcome reroll() {
            did.add("reroll");
            return next;
        }
    }

    private final List<String> logged = new ArrayList<>();
    private final UnlockRequests.Log log = new UnlockRequests.Log() {
        @Override
        public void warn(String line) {
            logged.add(line);
        }

        @Override
        public void error(String line, RuntimeException e) {
            logged.add(line + ": " + e.getMessage());
        }
    };

    private Optional<UnlockWire.Reply> ask(UnlockRequests r, Stand s, UnlockWire.Request q, int tick) {
        return r.handle(ME, UnlockWire.encode(q), tick, s, log);
    }

    /** Through the wire, as the client gets it. */
    private static UnlockWire.Reply sent(Optional<UnlockWire.Reply> reply) {
        return UnlockWire.decodeReply(UnlockWire.encode(reply.orElseThrow()));
    }

    @Test
    void bytesThatAreNoRequestCostATokenAndAreNotAnswered() {
        UnlockRequests r = new UnlockRequests();
        Stand s = new Stand();
        for (int i = 0; i < UnlockRequests.CAPACITY; i++) {
            assertEquals(Optional.empty(), r.handle(ME, new byte[] {1, 99}, 0, s, log));
        }
        assertEquals(UnlockWire.Status.LIMITED, ask(r, s, new UnlockWire.Reroll(1), 0).orElseThrow().status());
        assertEquals(3, logged.size(), "a few lines, then held back");
        assertEquals(List.of(), s.did);
    }

    @Test
    void aDrawCountsTwice() {
        UnlockRequests r = new UnlockRequests();
        Stand s = new Stand();
        s.next = new UnlockOutcome.Drawn("plain", List.of(new UnlockDraw.Pull("walnut", 2, true, 0, false,
                UnlockDraw.Applied.NONE)), 100);
        for (int i = 0; i < UnlockRequests.CAPACITY / UnlockRequests.DRAW_COST; i++) {
            assertEquals(UnlockWire.Status.DONE, ask(r, s, new UnlockWire.Draw(i, true, "plain", 900), 0).orElseThrow()
                    .status());
        }
        assertEquals(UnlockWire.Status.LIMITED, ask(r, s, new UnlockWire.Draw(9, false, "plain", 100), 0).orElseThrow()
                .status());
        assertEquals(UnlockWire.Status.LIMITED, ask(r, s, new UnlockWire.Draw(9, false, "plain", 100),
                UnlockRequests.REFILL).orElseThrow().status(), "one back is not enough for a draw");
        assertEquals(UnlockWire.Status.DONE, ask(r, s, new UnlockWire.Reroll(10), UnlockRequests.REFILL)
                .orElseThrow().status(), "but is for anything else");
        assertEquals("draw true plain at 900", s.did.get(0));
        r.forget(ME);
        assertEquals(UnlockWire.Status.DONE, ask(r, s, new UnlockWire.Draw(11, false, "series.minerals", 50),
                UnlockRequests.REFILL).orElseThrow().status(), "a player who left and came back starts full");
    }

    @Test
    void sprayModeAndARecordThatCannotChangeAreSaidSo() {
        UnlockRequests r = new UnlockRequests();
        Stand s = new Stand();
        s.unlock = false;
        UnlockWire.Reply no = ask(r, s, new UnlockWire.Reroll(1), 0).orElseThrow();
        assertEquals(UnlockWire.Status.REFUSED, no.status());
        assertEquals("taczspray.unlock.spray_mode", no.reason());
        assertEquals(List.of(), s.did);
        s.unlock = true;
        s.writable = false;
        assertEquals(UnlockWire.Status.UNAVAILABLE, ask(r, s, new UnlockWire.Choose(2, UnlockWire.Layer.GUN, GUN,
                new UnlockRecord.Look("walnut")), 0).orElseThrow().status());
        s.next = new UnlockOutcome.Unavailable();
        assertEquals(UnlockWire.Status.UNAVAILABLE, ask(r, s, new UnlockWire.Reroll(3), 0).orElseThrow().status());
    }

    @Test
    void choicesAreCheckedAndKeptOrRefused() {
        UnlockRequests r = new UnlockRequests();
        Stand s = new Stand();
        assertEquals(UnlockWire.Status.DONE, ask(r, s, new UnlockWire.Choose(1, UnlockWire.Layer.GUN, GUN,
                new UnlockRecord.Look("walnut")), 0).orElseThrow().status());
        assertEquals(new UnlockRecord.Look("walnut"), s.record.guns().get(GUN));
        UnlockWire.Reply no = ask(r, s, new UnlockWire.Choose(2, UnlockWire.Layer.GUN, "tacz:gone",
                new UnlockRecord.Look("walnut")), 0).orElseThrow();
        assertEquals(UnlockWire.Status.REFUSED, no.status());
        assertEquals(RequestCheck.Reason.NO_GUN.key(), no.reason());
        assertEquals(2, no.nonce());
        assertEquals(UnlockWire.Status.DONE, ask(r, s, new UnlockWire.Favorites(3, List.of("walnut")), 0)
                .orElseThrow().status());
        assertEquals(List.of("walnut"), s.record.favorites());
    }

    @Test
    void eachOutcomeComesBackAsTheClientNeedsIt() {
        UnlockRequests r = new UnlockRequests();
        Stand s = new Stand();
        s.next = new UnlockOutcome.Exchanged(1, 1, null, UnlockDraw.Applied.NONE);
        UnlockWire.Reply credits = sent(ask(r, s, new UnlockWire.ExchangeCredits(1, 1, 10), 0));
        assertEquals(List.of(new UnlockOutcome.Num(1), new UnlockOutcome.Num(1)), credits.args(),
                "the same number twice");
        s.next = new UnlockOutcome.Exchanged(30, 0, "walnut", UnlockDraw.Applied.EVERY_GUN);
        assertEquals(List.of(new UnlockOutcome.Num(30), new UnlockOutcome.Num(0), new UnlockOutcome.Look("walnut"),
                new UnlockOutcome.Num(1)),
                sent(ask(r, s, new UnlockWire.ExchangePattern(2, "walnut", 30), 0)).args());
        String series = "s".repeat(64);
        s.next = new UnlockOutcome.Refused("taczspray.unlock.no_pool", List.of(new UnlockOutcome.Text(series)));
        UnlockWire.Reply noPool = sent(ask(r, s, new UnlockWire.Draw(3, false, UnlockPool.seriesKey(series), 7), 0));
        assertEquals(List.of(new UnlockOutcome.Text(series)), noPool.args(), "a series id comes back whole");
        assertEquals("draw false series." + series + " at 7", s.did.get(s.did.size() - 1));
        s.next = new UnlockOutcome.Refused("taczspray.unlock.too_few", List.of(new UnlockOutcome.Num(100),
                new UnlockOutcome.Currency("credits"), new UnlockOutcome.Num(7)));
        assertEquals(List.of(new UnlockOutcome.Num(100), new UnlockOutcome.Currency("credits"),
                new UnlockOutcome.Num(7)), sent(ask(r, s, new UnlockWire.Draw(4, false, "plain", 100), 0)).args());
        s.next = new UnlockOutcome.Drawn("plain", List.of(new UnlockDraw.Pull("walnut", 3, false, 12, false,
                UnlockDraw.Applied.NONE), new UnlockDraw.Pull("amethyst", 5, true, 0, true,
                UnlockDraw.Applied.ITS_GUN)), 900);
        UnlockWire.Reply drawn = sent(ask(r, s, new UnlockWire.Draw(5, true, "plain", 900), 0));
        assertEquals(List.of(new UnlockOutcome.Num(900)), drawn.args());
        assertEquals(List.of(new UnlockWire.Pull("walnut", 3, false, false, UnlockDraw.Applied.NONE, 12),
                new UnlockWire.Pull("amethyst", 5, true, true, UnlockDraw.Applied.ITS_GUN, 0)), drawn.pulls());
        assertTrue(s.did.contains("credits 1 for 10") && s.did.contains("pattern walnut at 30"), s.did.toString());
        s.next = UnlockOutcome.PRICE_CHANGED;
        UnlockWire.Reply changed = sent(ask(r, new Stand(s.next), new UnlockWire.Reroll(6), 0));
        assertEquals(UnlockWire.Status.REFUSED, changed.status());
        assertEquals("taczspray.unlock.price_changed", changed.reason());
    }

    @Test
    void aRequestThatThrowsIsStillAnswered() {
        UnlockRequests r = new UnlockRequests();
        Stand s = new Stand();
        s.fails = true;
        UnlockWire.Reply reply = ask(r, s, new UnlockWire.Draw(7, false, "plain", 100), 0).orElseThrow();
        assertEquals(UnlockWire.Status.UNAVAILABLE, reply.status());
        assertEquals(7, reply.nonce());
        assertEquals(1, logged.size());
        assertTrue(logged.get(0).contains("a hook threw"), logged.get(0));
        for (int i = 0; i < 3; i++) {
            ask(r, s, new UnlockWire.Draw(8, false, "plain", 100), 0);
        }
        assertEquals(3, logged.size(), "held to a few lines");
    }

    /** Whoever shows an answer, or what a can gave, reads the new state then: it is there first. */
    @Test
    void whatChangedGoesBeforeWhatIsSaidOfIt() {
        List<String> sent = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        assertTrue(UnlockRequests.tell(() -> sent.add("own data and view"), () -> new byte[]{1},
                b -> sent.add("message " + b.length), e -> failed.add(e.getMessage())));
        assertEquals(List.of("own data and view", "message 1"), sent);
        assertEquals(List.of(), failed);
        assertFalse(UnlockRequests.tell(() -> { }, () -> {
            throw new IllegalArgumentException("does not encode");
        }, b -> sent.add("never"), e -> failed.add(e.getMessage())));
        assertEquals(List.of("does not encode"), failed);
        assertEquals(2, sent.size());
    }

    /** The client spends nothing while it waits: an answer that never came would hold it until it left. */
    @Test
    void anAnswerThatCannotBeSentIsStillAnAnswer() {
        List<UnlockWire.Reply> sent = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        UnlockWire.Reply done = new UnlockWire.Reply(12, UnlockWire.Status.DONE, "", List.of(), List.of());
        UnlockRequests.answer(done, () -> { }, b -> sent.add(UnlockWire.decodeReply(b)), e -> failed.add("" + e));
        assertEquals(List.of(done), sent);
        sent.clear();
        UnlockRequests.answer(done, () -> {
            throw new IllegalStateException("a view that does not encode");
        }, b -> sent.add(UnlockWire.decodeReply(b)), e -> failed.add(e.getMessage()));
        assertEquals(1, sent.size());
        assertEquals(12, sent.get(0).nonce());
        assertEquals(UnlockWire.Status.UNAVAILABLE, sent.get(0).status(), "it may have been done: the state says");
        assertEquals(List.of("a view that does not encode"), failed);
        // nor can anything be sent: said twice, and the server goes on
        failed.clear();
        UnlockRequests.answer(done, () -> { }, b -> {
            throw new IllegalStateException("the connection fails");
        }, e -> failed.add(e.getMessage()));
        assertEquals(List.of("the connection fails", "the connection fails"), failed);
    }

    @Test
    void textThatCannotBeSentIsMadePrintable() {
        assertEquals("caf? ?", UnlockRequests.sendable("café \n"));
        assertEquals(96, UnlockRequests.sendable("x".repeat(200)).length());
    }
}
