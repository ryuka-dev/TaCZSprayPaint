package io.github.ryukadev.taczspray.client;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * When to try again what could not be done just now for a reason that says nothing of the thing itself (the game's
 * resources would not give a file): after a second, then five, then thirty, as the region service tries a gun's files
 * again ({@link io.github.ryukadev.taczspray.client.region.RegionService}). One that gives up then says so once more
 * and forgets it, for the caller to keep it as failed until the resources change; one that does not keeps trying
 * every thirty seconds. Kept apart from what failed for good. One thread only.
 */
public final class Backoff<K> {
    /** How long to wait after each try that could not be done; past the last, given up or waited as the last. */
    static final long[] WAIT_MS = {1000, 5000, 30000};
    /** What has not been asked for again this long after it could have been tried is forgotten ({@link #tidy}). */
    static final long IDLE_MS = 60_000;

    private record Tries(int count, long again) {
    }

    private final Map<K, Tries> tries = new HashMap<>();
    private final boolean givesUp;

    /** @param givesUp whether, tried as often as {@link #WAIT_MS} has waits, it is given up */
    public Backoff(boolean givesUp) {
        this.givesUp = givesUp;
    }

    /** Whether {@code what} is still to wait at {@code now}. */
    public boolean waiting(K what, long now) {
        Tries t = tries.get(what);
        return t != null && now < t.again();
    }

    /** Whether {@code what} could not be done once at least, and is not done or forgotten since. */
    public boolean tried(K what) {
        return tries.containsKey(what);
    }

    /**
     * {@code what} could not be done at {@code now}.
     *
     * @return when it may be tried again; -1 when it is given up (forgotten here: the caller keeps it as failed)
     */
    public long failed(K what, long now) {
        Tries before = tries.get(what);
        int count = before == null ? 0 : before.count();
        if (givesUp && count >= WAIT_MS.length) {
            tries.remove(what);
            return -1;
        }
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

    /** Forgets what could have been tried again a while ago and was not asked for since: it is no longer wanted. */
    public void tidy(long now) {
        tries.values().removeIf(t -> t.again() < now - IDLE_MS);
    }

    public void clear() {
        tries.clear();
    }

    public int size() {
        return tries.size();
    }
}
