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
    /**
     * The pixels one marking may look at, counted before it starts (so before it takes the memory): each painted face's
     * rectangle on the texture, a pixel under many faces counted once for each. The most measured is about 0.87
     * million; past this the faces are stacked over one another many times, which only a made-up gun does.
     */
    public static final int MARK_PIXELS = 1 << 21;
    /**
     * The pixels the markings of one region may look at together (near model, far model, each of the longer
     * magazines' levels): the most measured is about 1.1 million.
     */
    public static final int REGION_PIXELS = 3 << 20;
    /**
     * The values one JSON file may hold, counted before it is read into a tree (see {@link GunInputs}): the most
     * measured is about 97 thousand.
     */
    public static final int FILE_VALUES = 1 << 18;
    /** The values the JSON files of one gun may hold together: the most measured is about 206 thousand. */
    public static final int GUN_VALUES = 1 << 19;

    private RegionLimits() {
    }
}
