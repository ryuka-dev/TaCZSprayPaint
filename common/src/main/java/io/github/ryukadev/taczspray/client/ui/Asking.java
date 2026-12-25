package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * The one request this client may have under way that spends something (a draw, an exchange): while it waits for its
 * answer no other is sent, so that a click made twice, or made again because nothing seemed to happen, does not pay
 * twice.
 *
 * <p>What ends the wait: its own answer; an answer to anything asked after it, since the server answers in the order it
 * is asked, so that its own will not come any more; and the end of the connection ({@link #clear}). Time does not: a
 * server slow to answer may have done it already, and asking again would pay again. The client's game thread's.
 */
public final class Asking {
    /** Ticks after which a screen says that the server has not answered yet. */
    public static final int SLOW = 200;

    /**
     * How a request ended.
     *
     * @param asked what was asked, with the price the player saw
     * @param reply the server's answer; null when none came that could be read. What it came to is then only to be
     *              seen in the player's own data ({@code UnlockProjection#mine}), which is sent ahead of an answer; so
     *              it is for {@code UNAVAILABLE}, which may come after the request was done
     */
    public record Result(UnlockWire.Request asked, @Nullable UnlockWire.Reply reply) {
        /** Whether what it came to can be told from the player's own data alone. */
        public boolean unknown() {
            return reply == null || reply.status() == UnlockWire.Status.UNAVAILABLE;
        }
    }

    @Nullable
    private UnlockWire.Request waiting;
    private int since;
    @Nullable
    private Result result;

    /**
     * Sends a request, unless one is under way, or how the last one ended is not told yet (it is within the tick).
     *
     * @param send given the bytes. They are made before the wait begins: a request that cannot be sent throws here and
     *             leaves nothing waiting for an answer that would never come
     * @return whether it was sent
     */
    public boolean ask(UnlockWire.Request request, int tick, Consumer<byte[]> send) {
        if (waiting != null || result != null) {
            return false;
        }
        byte[] bytes = UnlockWire.encode(request);
        waiting = request;
        since = tick;
        send.accept(bytes);
        return true;
    }

    /** What is under way; null for nothing. */
    @Nullable
    public UnlockWire.Request waiting() {
        return waiting;
    }

    /** Whether what is under way has gone unanswered for so long that a screen should say so. */
    public boolean slow(int tick) {
        return waiting != null && tick - since >= SLOW;
    }

    /**
     * An answer came to the request of that number, whichever it was.
     *
     * @param reply null when it could not be read past its number
     */
    public void answered(int nonce, @Nullable UnlockWire.Reply reply) {
        if (waiting == null || nonce < waiting.nonce()) {
            return;
        }
        result = new Result(waiting, nonce == waiting.nonce() ? reply : null);
        waiting = null;
    }

    /** How the last one ended, once: {@link Endings} tells it. Null while it is under way, and once it was taken. */
    @Nullable
    Result take() {
        Result r = result;
        result = null;
        return r;
    }

    /** The connection ended, or the server is in spray mode: no answer will come, and none is shown. */
    public void clear() {
        waiting = null;
        result = null;
    }
}
