package io.github.ryukadev.taczspray.region;

/**
 * Which number each texel of a texture was given, for the texels that have one. A slot per texel, in pages made when a
 * texel of theirs is first given a number (each counted as {@link RegionWork.Kind#CELL}s; a page is small enough to be
 * made as an ordinary object, where one table for a 2048 by 2048 texture was a 16 MB one). A map of a million texels
 * grows by rehashing all of them in one go, tens of milliseconds that no checkpoint can come between.
 */
final class TexelGrid {
    private static final int PAGE_BITS = 14;
    private static final int PAGE = 1 << PAGE_BITS;
    /** Each texel's number plus one; 0 for none. */
    private final int[][] pages;
    private final RegionWork work;

    TexelGrid(int width, int height, RegionWork work) {
        long cells = (long) width * height;
        if (width <= 0 || height <= 0 || cells > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("a " + width + " by " + height + " texture");
        }
        pages = new int[(int) ((cells + PAGE - 1) >> PAGE_BITS)][];
        this.work = work;
    }

    /** The number of the texel at {@code place} ({@code y * width + x}), or -1. */
    int get(int place) {
        int[] page = pages[place >>> PAGE_BITS];
        return page == null ? -1 : page[place & (PAGE - 1)] - 1;
    }

    /** Gives a texel that has none yet its number. */
    void put(int place, int number) {
        int[] page = pages[place >>> PAGE_BITS];
        if (page == null) {
            work.add(RegionWork.Kind.CELL, PAGE);
            page = pages[place >>> PAGE_BITS] = new int[PAGE];
        }
        if (page[place & (PAGE - 1)] != 0) {
            throw new IllegalStateException("the texel at " + place + " has a number");
        }
        page[place & (PAGE - 1)] = number + 1;
    }
}
