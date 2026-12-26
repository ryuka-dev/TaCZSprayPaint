package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.ModLog;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * How large the guns are that screens draw. A gun's corners are caught where it is drawn; what they come to is worked
 * out on a thread of its own, one gun after the other. Asked and told on the render thread only.
 *
 * <p>A model that drew nothing has no size, but may only not have been loaded yet: it is measured again after a while.
 * Until the answer to that is there the last one stands, or what a screen shows in the gun's place would come and go.
 */
public final class GunExtents {
    private static final int MOST = 512;
    static final long AGAIN_MS = 1000;

    /**
     * A gun measured, or being measured.
     *
     * @param extent empty for a gun of no size
     * @param none   it had no size when it was measured before this
     */
    private record Measured(Future<Optional<GunExtent>> extent, long since, boolean none) {
    }

    private final Map<String, Measured> measured = new HashMap<>();
    private final ExecutorService work;

    public GunExtents() {
        this(thread());
    }

    GunExtents(ExecutorService work) {
        this.work = work;
    }

    /** Its one thread ends when there was nothing to do for a while. */
    private static ExecutorService thread() {
        ThreadPoolExecutor out = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "taczspray-extents");
            t.setDaemon(true);
            return t;
        });
        out.allowCoreThreadTimeOut(true);
        return out;
    }

    /** Forgets the measured guns, and what is still being worked out. */
    public void forget() {
        measured.clear();
    }

    /** Whether it is known how large the gun is, or that it has no size. */
    public boolean known(String gun) {
        Measured m = measured.get(gun);
        return m != null && (m.none || m.extent.isDone());
    }

    /** How large a gun is of which that is {@link #known}; null for one of no size. */
    @Nullable
    public GunExtent of(String gun) {
        Measured m = measured.get(gun);
        if (!m.extent.isDone()) {
            return null;
        }
        try {
            return m.extent.get().orElse(null);
        } catch (ExecutionException e) {
            ModLog.LOG.warn("Could not tell how large the gun {} is", gun, e);
            measured.put(gun, new Measured(CompletableFuture.completedFuture(Optional.empty()), m.since, true));
            return null;
        } catch (InterruptedException e) {
            throw new AssertionError("it is done", e);
        }
    }

    /** Whether the gun is to be measured now: it never was, or had no size a while ago. */
    public boolean due(String gun, long now) {
        Measured m = measured.get(gun);
        return m == null || m.extent.isDone() && of(gun) == null && now - m.since >= AGAIN_MS;
    }

    /** @param extent from the corners it was drawn with; null when it has no size. Called on the thread for that. */
    public void measure(String gun, Supplier<GunExtent> extent, long now) {
        boolean none = known(gun) && of(gun) == null;
        if (measured.size() >= MOST) {
            measured.clear();
        }
        measured.put(gun, new Measured(work.submit(() -> Optional.ofNullable(extent.get())), now, none));
    }
}
