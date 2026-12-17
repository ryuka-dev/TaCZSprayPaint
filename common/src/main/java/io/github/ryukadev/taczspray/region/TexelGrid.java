package io.github.ryukadev.taczspray.region;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;

/**
 * Something for each texel of a texture, kept in the order the texels were first given one: what a
 * {@code LinkedHashMap} keyed by {@code y * width + x} does (a value put again for a texel takes the old one's place, not
 * a new one), without its growing. A map of a million texels grows by rehashing all of them in one go, tens of
 * milliseconds that no checkpoint can come between; this holds one slot per texel of the texture, made at once (as
 * {@link PaintRegion} already does for what it counts per texel), and a list of the texels in order that grows by
 * copying numbers.
 */
final class TexelGrid<T> {
    private final Object[] cell;
    private int[] order = new int[16];
    private int size;

    TexelGrid(int width, int height) {
        cell = new Object[Math.multiplyExact(width, height)];
    }

    @SuppressWarnings("unchecked")
    T get(int key) {
        return (T) cell[key];
    }

    /** As {@code Map.put}: a texel given something for the first time goes at the end. */
    void put(int key, T value) {
        if (cell[key] == null) {
            if (size == order.length) {
                order = Arrays.copyOf(order, Math.max(16, size + (size >> 1)));
            }
            order[size++] = key;
        }
        cell[key] = value;
    }

    /** As {@code Map.putIfAbsent}. */
    void putIfAbsent(int key, T value) {
        if (cell[key] == null) {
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
                return (T) cell[order[i]];
            }

            @Override
            public int size() {
                return size;
            }
        };
    }
}
