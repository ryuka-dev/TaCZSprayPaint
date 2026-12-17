package io.github.ryukadev.taczspray.region;

/**
 * How much one region may take, past which the gun is refused (a {@link BadModelException}): set from the default gun
 * packs and third-party packs measured, with room above the largest of them. Counted in work done
 * ({@link RegionWork}), never in time, so that a gun is refused on every machine alike or on none.
 */
public final class RegionLimits {
    /**
     * The work of one region (its near model, far model and longer magazines together), in {@link RegionWork} units:
     * about 100 s on a fast processor. The largest of the default packs takes about 2.7e9, the largest third-party gun
     * measured about 2.3e10.
     */
    public static final long WORK = 100_000_000_000L;
    /**
     * The texels one marking may paint: memory, some hundreds of bytes each while it lasts. The most measured is about
     * 1.1 million.
     */
    public static final int TEXELS = 1 << 21;

    private RegionLimits() {
    }
}
