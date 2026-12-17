package io.github.ryukadev.taczspray.region;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;

/**
 * Something for each texel of a texture, kept in the order the texels were first given one: what a
 * {@code LinkedHashMap} keyed by {@code y * width + x} does (a value put again for a texel takes the old one's place, not
 * a new one), without its growing. A map of a million texels grows by rehashing all of them in one go, tens of
 * milliseconds that no checkpoint can come between. This holds a slot per texel of the texture, in pages made when a
 * texel of theirs is first given something (each counted as {@link RegionWork.Kind#CELL}s; a page is small enough to
 * be made as an ordinary object, where one table for a 2048 by 2048 texture was a 16 MB one), and a list of the texels
 * in order that grows by copying numbers.
 */
final class TexelGrid<T> {
    private static final int PAGE_BITS = 14;
    private static final int PAGE = 1 << PAGE_BITS;
    private final Object[][] pages;
    private final RegionWork work;
    private int[] order = new int[16];
    private int size;

    TexelGrid(int width, int height, RegionWork work) {
        long cells = (long) width * height;
        if (width <= 0 || height <= 0 || cells > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("a " + width + " by " + height + " texture");
        }
        pages = new Object[(int) ((cells + PAGE - 1) >> PAGE_BITS)][];
        this.work = work;
    }

    @SuppressWarnings("unchecked")
    T get(int key) {
        Object[] page = pages[key >>> PAGE_BITS];
        return page == null ? null : (T) page[key & (PAGE - 1)];
    }

    /** As {@code Map.put}: a texel given something for the first time goes at the end. */
    void put(int key, T value) {
        Object[] page = pages[key >>> PAGE_BITS];
        if (page == null) {
            work.add(RegionWork.Kind.CELL, PAGE);
            page = pages[key >>> PAGE_BITS] = new Object[PAGE];
        }
        int at = key & (PAGE - 1);
        if (page[at] == null) {
            if (size == order.length) {
                order = Arrays.copyOf(order, Math.max(16, size + (size >> 1)));
            }
            order[size++] = key;
        }
        page[at] = value;
    }

    /** As {@code Map.putIfAbsent}. */
    void putIfAbsent(int key, T value) {
        if (get(key) == null) {
            put(key, value);
        }
    }

    int size() {
        return size;
    }

    boolean isEmpty() {
        return size == 0;
    }

    /** What each texel holds, in the order they were first given something; a view, read as the grid changes. */
    List<T> values() {
        return new AbstractList<>() {
            @Override
            @SuppressWarnings("unchecked")
            public T get(int i) {
                int key = order[i];
                return (T) pages[key >>> PAGE_BITS][key & (PAGE - 1)];
            }

            @Override
            public int size() {
                return size;
            }
        };
    }
}
