package io.github.ryukadev.taczspray;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A token bucket for each player's requests: a full bucket holds {@code capacity}, and one token comes back every
 * {@code refill} ticks. The caller gives the tick, so the limit is the same whatever the clock does. The server
 * thread's.
 */
public final class RateLimit {
    private final int capacity;
    private final int refill;
    private final Map<UUID, long[]> buckets = new HashMap<>();

    public RateLimit(int capacity, int refill) {
        if (capacity < 1 || refill < 1) {
            throw new IllegalArgumentException("capacity " + capacity + ", refill " + refill);
        }
        this.capacity = capacity;
        this.refill = refill;
    }

    /** Takes {@code cost} tokens if the player has them; false (and nothing taken) when not. */
    public boolean take(UUID player, int cost, long tick) {
        // {tokens, the tick they were counted at}
        long[] b = buckets.computeIfAbsent(player, p -> new long[]{capacity, tick});
        long back = Math.max(0, tick - b[1]) / refill;
        if (back > 0) {
            b[0] = Math.min(capacity, b[0] + back);
            b[1] += back * refill;
        }
        if (b[0] >= capacity) {
            b[1] = Math.max(b[1], tick);
        }
        if (b[0] < cost) {
            return false;
        }
        b[0] -= cost;
        return true;
    }

    public void forget(UUID player) {
        buckets.remove(player);
    }

    public void clear() {
        buckets.clear();
    }
}
