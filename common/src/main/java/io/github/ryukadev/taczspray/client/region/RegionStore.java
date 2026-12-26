package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;

import javax.annotation.Nullable;

/**
 * Where regions, and the refusals of files that make none, are kept under their keys ({@link RegionCache#key}): a
 * key stands for everything a region is made from, so what is kept under it is that region whoever worked it out.
 * Asked on the region threads, never on the render thread: every question may read the disk.
 */
public interface RegionStore {
    /** The region kept under {@code key}, or null when there is none that reads. */
    @Nullable
    RegionGenerator.Bins get(String key);

    /** The reason the generator refused the files under {@code key}, kept under these limits; or null. */
    @Nullable
    String failed(String key);

    /**
     * How many bytes of this machine's own cache what is kept under {@code key} takes, a region or a refusal, without
     * reading the region: 0 for what came with the pack, which takes none of it; -1 for nothing kept. A region found so
     * counts as used. What it holds may still turn out not to read, or be gone when it is asked for.
     */
    long kept(String key);

    /** Keeps a region under {@code key}; false when it could not be written, and so is not kept. */
    default boolean put(String key, RegionGenerator.Bins bins) {
        return put(key, bins, RegionCheckpoint.NONE);
    }

    /**
     * As {@link #put(String, RegionGenerator.Bins)}, for a region worked out while nobody waits for it: {@code
     * between} is reached after each piece of packing it, and may wait there or throw {@link
     * RegionCheckpoint.Stopped}, which goes on to the caller, nothing kept.
     */
    boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between);

    /** Keeps the generator's refusal of the files themselves under {@code key}; false when it could not be written. */
    boolean fail(String key, String reason);

    /** Drops the region {@link #get} gave for {@code key}: what it holds turned out not to be one. */
    void drop(String key);

    /**
     * Memory ran out over the region {@link #get} gave for {@code key}, or would have: it is not read again while the
     * game runs. Nothing says it is not one, so it is not dropped, and another game may read it.
     */
    default void skip(String key) {
    }

    /** Whether the region {@link #get} gives for {@code key} came with the pack and is not this machine's own. */
    default boolean shipped(String key) {
        return false;
    }

    /** False when nothing can be kept here. */
    boolean usable();
}
