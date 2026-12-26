package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * What a client asks of unlock mode, from the bytes it sent to the answer: read, held to the rate limit, checked and
 * done through the {@link Server} the loader gives, answered with a status. Every request that reads is answered,
 * even when doing it throws. The loader sends the answer. The server thread's.
 *
 * <p>A request that throws is answered {@code UNAVAILABLE}, which then does not always mean nothing was done: an
 * action can throw after its change to the record was made (a draw paid for and its looks unlocked, then something
 * after it failed). What was done still reaches the client, through the player's own data and view, which go ahead of
 * the answer. A screen that gets {@code UNAVAILABLE} reads the state from there before offering the same again.
 */
public final class UnlockRequests {
    /** Requests: ten at once, one more each second (20 ticks). A draw counts twice. */
    public static final int CAPACITY = 10;
    public static final int REFILL = 20;
    /** What a request may cost: a draw twice what anything else does. */
    public static final int DRAW_COST = 2;

    /** The loader's half: the player's record and the actions, as the commands have them. */
    public interface Server {
        boolean unlockMode();

        UnlockFacts facts();

        /** {@code UnlockStore.change} of the asking player's record; false when it cannot be changed now. */
        boolean change(UnaryOperator<UnlockRecord> change);

        /** @param pool the pool's key; @param seen the price the player was shown, here and below */
        UnlockOutcome draw(boolean ten, String pool, long seen);

        UnlockOutcome toCredits(long pigment, long seen);

        UnlockOutcome toPattern(String look, long seen);

        UnlockOutcome reroll();
    }

    /** Where lines about a player's requests go; already held to a few a minute for each player. */
    public interface Log {
        void warn(String line);

        /** Something went wrong in doing a request: the player is answered all the same. */
        void error(String line, RuntimeException e);
    }

    private final RateLimit requests = new RateLimit(CAPACITY, REFILL);
    /** Lines in the log about one player's requests: a few, then one a minute. */
    private final RateLimit logged = new RateLimit(3, 1200);

    /**
     * The answer to the bytes {@code player} sent at {@code tick}; empty when there is none to give (bytes that are
     * no request carry no number to answer to).
     */
    public Optional<UnlockWire.Reply> handle(UUID player, byte[] bytes, int tick, Server server, Log log) {
        UnlockWire.Request q;
        try {
            if (bytes.length > UnlockWire.MOST_REQUEST) {
                throw new UnlockWire.Bad("a request of " + bytes.length + " bytes");
            }
            q = UnlockWire.decodeRequest(bytes);
        } catch (UnlockWire.Bad e) {
            requests.take(player, 1, tick);
            log(player, tick, log, "a request that does not read: " + e.getMessage());
            return Optional.empty();
        }
        if (!requests.take(player, q instanceof UnlockWire.Draw ? DRAW_COST : 1, tick)) {
            return Optional.of(status(q.nonce(), UnlockWire.Status.LIMITED));
        }
        if (!server.unlockMode()) {
            return Optional.of(new UnlockWire.Reply(q.nonce(), UnlockWire.Status.REFUSED, "taczspray.unlock.spray_mode",
                    List.of(), List.of()));
        }
        try {
            return Optional.of(answer(player, q, tick, server, log));
        } catch (RuntimeException e) {
            // another mod's hook, a command the owner set, a change made while the record was being changed: the
            // client is answered anyway, or it waits for an answer that never comes
            if (logged.take(player, 1, tick)) {
                log.error(player + "'s request " + q.getClass().getSimpleName() + " failed", e);
            }
            return Optional.of(status(q.nonce(), UnlockWire.Status.UNAVAILABLE));
        }
    }

    private UnlockWire.Reply answer(UUID player, UnlockWire.Request q, int tick, Server server, Log log) {
        if (q instanceof UnlockWire.Choose || q instanceof UnlockWire.Favorites) {
            RequestCheck.Outcome[] checked = new RequestCheck.Outcome[1];
            UnlockFacts facts = server.facts();
            boolean done = server.change(r -> {
                checked[0] = RequestCheck.apply(r, q, facts);
                return checked[0] instanceof RequestCheck.Changed c ? c.record() : r;
            });
            if (!done) {
                return status(q.nonce(), UnlockWire.Status.UNAVAILABLE);
            }
            if (checked[0] instanceof RequestCheck.Refused no) {
                if (no.why() == RequestCheck.Reason.INVALID) {
                    log(player, tick, log, "a choice the record did not take (a check is missing): " + no.detail());
                }
                return new UnlockWire.Reply(q.nonce(), UnlockWire.Status.REFUSED, no.why().key(), List.of(), List.of());
            }
            return status(q.nonce(), UnlockWire.Status.DONE);
        }
        UnlockOutcome outcome;
        if (q instanceof UnlockWire.Reroll) {
            outcome = server.reroll();
        } else if (q instanceof UnlockWire.ExchangeCredits e) {
            outcome = server.toCredits(e.pigment(), e.seen());
        } else if (q instanceof UnlockWire.ExchangePattern e) {
            outcome = server.toPattern(e.look(), e.seen());
        } else {
            UnlockWire.Draw d = (UnlockWire.Draw) q;
            outcome = server.draw(d.ten(), d.pool(), d.seen());
        }
        return reply(q.nonce(), outcome);
    }

    /**
     * Tells a player what something they did came to: what it changed first ({@code ahead}: their own data and view),
     * then the message, so that whoever shows it finds the new state there. False, and told to {@code failed}, when
     * that threw: what was done is done, and the caller says so another way.
     */
    public static boolean tell(Runnable ahead, Supplier<byte[]> message, Consumer<byte[]> send,
                               Consumer<RuntimeException> failed) {
        try {
            byte[] bytes = message.get();
            ahead.run();
            send.accept(bytes);
            return true;
        } catch (RuntimeException e) {
            failed.accept(e);
            return false;
        }
    }

    /**
     * Answers a request ({@link #tell}). One whose answer fails is answered {@code UNAVAILABLE}, as one that failed to
     * be done is: the client waits for its answer and spends nothing meanwhile. It is not done again. Never throws:
     * when that cannot be sent either, it is told to {@code failed} as well.
     */
    public static void answer(UnlockWire.Reply reply, Runnable ahead, Consumer<byte[]> send,
                              Consumer<RuntimeException> failed) {
        if (!tell(ahead, () -> UnlockWire.encode(reply), send, failed)) {
            UnlockWire.Reply unknown = status(reply.nonce(), UnlockWire.Status.UNAVAILABLE);
            tell(() -> { }, () -> UnlockWire.encode(unknown), send, failed);
        }
    }

    /**
     * An action's outcome as an answer: names go as ids and numbers for the client to word. A draw's argument is its
     * cost; an exchange's are the pigment and the credits, and for a pattern the look unlocked and what it was put on
     * ({@link UnlockDraw.Applied}, by its place there).
     */
    public static UnlockWire.Reply reply(int nonce, UnlockOutcome o) {
        if (o instanceof UnlockOutcome.Drawn d) {
            return new UnlockWire.Reply(nonce, UnlockWire.Status.DONE, "", List.of(new UnlockOutcome.Num(d.cost())),
                    pulls(d.pulls()));
        }
        if (o instanceof UnlockOutcome.Exchanged e) {
            List<UnlockOutcome.Arg> args = new ArrayList<>(List.of(new UnlockOutcome.Num(e.pigment()),
                    new UnlockOutcome.Num(e.credits())));
            if (e.look() != null) {
                args.add(new UnlockOutcome.Look(e.look()));
                args.add(new UnlockOutcome.Num(e.applied().ordinal()));
            }
            return new UnlockWire.Reply(nonce, UnlockWire.Status.DONE, "", args, List.of());
        }
        if (o instanceof UnlockOutcome.Rerolled) {
            return status(nonce, UnlockWire.Status.DONE);
        }
        if (o instanceof UnlockOutcome.Refused no) {
            List<UnlockOutcome.Arg> args = new ArrayList<>();
            for (UnlockOutcome.Arg a : no.args()) {
                args.add(a instanceof UnlockOutcome.Text t ? new UnlockOutcome.Text(sendable(t.text())) : a);
            }
            return new UnlockWire.Reply(nonce, UnlockWire.Status.REFUSED, no.key(), args, List.of());
        }
        return status(nonce, UnlockWire.Status.UNAVAILABLE);
    }

    /** What a draw gave, as a client is told it. */
    public static List<UnlockWire.Pull> pulls(List<UnlockDraw.Pull> pulls) {
        return pulls.stream().map(p -> new UnlockWire.Pull(p.look(), p.grade(), p.fresh(), p.forced(), p.applied(),
                p.pigment())).toList();
    }

    /** Text as a reply can carry it: what the player sent is ids, which pass whole; anything else is made printable. */
    static String sendable(String s) {
        String printable = s.replaceAll("[^ -~]", "?");
        return printable.length() > 96 ? printable.substring(0, 96) : printable;
    }

    private static UnlockWire.Reply status(int nonce, UnlockWire.Status status) {
        return new UnlockWire.Reply(nonce, status, "", List.of(), List.of());
    }

    private void log(UUID player, int tick, Log log, String what) {
        if (logged.take(player, 1, tick)) {
            log.warn(player + " sent " + what);
        }
    }

    /** The player left: their limits go with them. */
    public void forget(UUID player) {
        requests.forget(player);
        logged.forget(player);
    }

    public void clear() {
        requests.clear();
        logged.clear();
    }
}
