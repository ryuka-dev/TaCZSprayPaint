package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;

import javax.annotation.Nullable;

/**
 * The regions a pack ships with ({@link BakedRegions}) before this machine's own ({@link RegionCache}), and any region
 * before any refusal, which is asked for after ({@link RegionService}): what one of the two has wrong never hides what
 * the other has right. Written to this machine's alone, and nothing the pack has is copied there: what is kept there
 * was worked out here, which a bake takes for granted ({@link RegionBake}).
 */
public final class LayeredCache implements RegionStore {
    private final BakedRegions pack;
    private final RegionCache own;

    public LayeredCache(BakedRegions pack, RegionCache own) {
        this.pack = pack;
        this.own = own;
    }

    @Override
    @Nullable
    public RegionGenerator.Bins get(String key) {
        RegionGenerator.Bins shipped = pack.get(key);
        return shipped != null ? shipped : own.get(key);
    }

    /** One the pack ships with says so: whoever wonders at a plain gun would look for the reason on this machine. */
    @Override
    @Nullable
    public String failed(String key) {
        String shipped = pack.failed(key);
        return shipped != null ? BakedRegions.NAME + " says: " + shipped : own.failed(key);
    }

    @Override
    public long kept(String key) {
        if (pack.holds(key)) {
            return 0;
        }
        long bytes = own.kept(key);
        return bytes < 0 && pack.refuses(key) ? 0 : bytes;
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
        }
    }

    @Override
    public void skip(String key) {
        if (shipped(key)) {
            pack.skip(key);
        } else {
            own.skip(key);
        }
    }

    @Override
    public boolean shipped(String key) {
        return pack.holds(key);
    }

    @Override
    public boolean usable() {
        return own.usable();
    }
}
