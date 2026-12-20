package io.github.ryukadev.taczspray.client;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * When to try again what could not be done just now for a reason that says nothing of the thing itself (the game's
 * resources could not be read): after a second, then five, then every thirty, until it is done or forgotten. Kept
 * apart from what failed for good, which is not tried again. One thread only.
 */
public final class Backoff<K> {
    /** How long to wait after each try that could not be done, the last one from then on. */
    static final long[] WAIT_MS = {1000, 5000, 30000};

    private record Tries(int count, long again) {
    }

    private final Map<K, Tries> tries = new HashMap<>();

    /** Whether {@code what} is still to wait at {@code now}. */
    public boolean waiting(K what, long now) {
        Tries t = tries.get(what);
        return t != null && now < t.again();
    }

    /** {@code what} could not be done at {@code now}: when it may be tried again. */
    public long failed(K what, long now) {
        Tries before = tries.get(what);
        int count = before == null ? 0 : before.count();
        long again = now + WAIT_MS[Math.min(count, WAIT_MS.length - 1)];
        tries.put(what, new Tries(count + 1, again));
        return again;
    }

    /** {@code what} was done, or need not be any more. */
    public void done(K what) {
        tries.remove(what);
    }

    public void removeIf(Predicate<K> which) {
        tries.keySet().removeIf(which);
    }

    public void clear() {
        tries.clear();
    }

    public int size() {
        return tries.size();
    }
}
