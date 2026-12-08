package io.github.ryukadev.taczspray;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.ToIntFunction;

/**
 * Messages waiting to go out to players, a measured amount each tick. A server's painted finishes can be megabytes to
 * every player who joins, and all of it put on a connection at once holds up whatever the game sends after it.
 *
 * <p>Each player has a line of their own, in the order the messages were given. Whoever owns the outbox ticks it,
 * and drops a player's line when they leave. One thread only.
 *
 * @param <P> whatever names a player
 * @param <M> a message
 */
public final class Outbox<P, M> {
    /** About how many bytes go to one player in a tick: 640 kB a second. */
    public static final int BYTES_A_TICK = 32_000;

    private record Waiting<M>(M message, int bytes) {
    }

    private static final class Line<M> {
        final ArrayDeque<Waiting<M>> waiting = new ArrayDeque<>();
        /** Bytes sent ahead of the measure, to be let pass before more is sent. */
        long ahead;
    }

    private final int bytesATick;
    private final Map<P, Line<M>> lines = new HashMap<>();

    public Outbox() {
        this(BYTES_A_TICK);
    }

    public Outbox(int bytesATick) {
        if (bytesATick < 1) {
            throw new IllegalArgumentException("at least a byte a tick");
        }
        this.bytesATick = bytesATick;
    }

    /**
     * Puts these messages in the player's line in place of whatever still waited there: they are the whole of what
     * the player is to be told now, and the rest of an older telling would only be thrown away on arrival.
     */
    public void put(P player, List<? extends M> messages, ToIntFunction<? super M> bytes) {
        Line<M> line = lines.computeIfAbsent(player, p -> new Line<>());
        line.waiting.clear();
        for (M message : messages) {
            line.waiting.add(new Waiting<>(message, Math.max(1, bytes.applyAsInt(message))));
        }
    }

    /** The player left: nothing more goes to them. */
    public void drop(P player) {
        lines.remove(player);
    }

    public void clear() {
        lines.clear();
    }

    /** How many messages still wait for the player. */
    public int waiting(P player) {
        Line<M> line = lines.get(player);
        return line == null ? 0 : line.waiting.size();
    }

    /**
     * A tick: each player is sent the next messages in their line until the tick's measure is used. A message larger
     * than the measure goes whole and the ticks after it make up for it.
     */
    public void tick(BiConsumer<? super P, ? super M> send) {
        Iterator<Map.Entry<P, Line<M>>> all = lines.entrySet().iterator();
        while (all.hasNext()) {
            Map.Entry<P, Line<M>> entry = all.next();
            Line<M> line = entry.getValue();
            line.ahead = Math.max(0, line.ahead - bytesATick);
            while (!line.waiting.isEmpty() && line.ahead < bytesATick) {
                Waiting<M> next = line.waiting.poll();
                line.ahead += next.bytes();
                send.accept(entry.getKey(), next.message());
            }
            if (line.waiting.isEmpty() && line.ahead == 0) {
                all.remove();
            }
        }
    }
}
