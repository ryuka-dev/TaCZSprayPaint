package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;

import javax.annotation.Nullable;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The regions a pack ships with ({@link BakedRegions}) before this machine's own ({@link RegionCache}), and any region
 * before any refusal, which is asked for after ({@link RegionService}): what one of the two has wrong never hides what
 * the other has right. Written to this machine's alone. What the pack has is not copied there; only a region it has
 * with layout keys of another version is, once they are worked out again, and is taken from there from then on.
 */
public final class LayeredCache implements RegionStore {
    private final BakedRegions pack;
    private final RegionCache own;
    /** Regions the pack has too, taken from this machine's own cache, which has their keys as they are now. */
    private final Set<String> ownKeyed = ConcurrentHashMap.newKeySet();

    public LayeredCache(BakedRegions pack, RegionCache own) {
        this.pack = pack;
        this.own = own;
    }

    @Override
    @Nullable
    public RegionGenerator.Bins get(String key) {
        RegionGenerator.Bins shipped = pack.get(key);
        if (shipped == null) {
            return own.get(key);
        }
        if (shipped.layout() == null) {
            RegionGenerator.Bins keyed = own.get(key);
            if (keyed != null && keyed.layout() != null) {
                ownKeyed.add(key);
                return keyed;
            }
        }
        ownKeyed.remove(key);
        return shipped;
    }

    @Override
    @Nullable
    public String failed(String key) {
        String shipped = pack.failed(key);
        return shipped != null ? shipped : own.failed(key);
    }

    @Override
    public long kept(String key) {
        if (pack.holds(key)) {
            return 0;
        }
        long bytes = own.kept(key);
        return bytes < 0 && pack.failed(key) != null ? 0 : bytes;
    }

    @Override
    public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
        return own.put(key, bins, between);
    }

    @Override
    public boolean fail(String key, String reason) {
        return own.fail(key, reason);
    }

    @Override
    public void drop(String key) {
        if (shipped(key)) {
            pack.ignore(key);
        } else {
            own.drop(key);
            ownKeyed.remove(key);
        }
    }

    @Override
    public boolean shipped(String key) {
        return pack.holds(key) && !ownKeyed.contains(key);
    }

    @Override
    public boolean usable() {
        return own.usable();
    }
}
