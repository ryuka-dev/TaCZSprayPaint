package io.github.ryukadev.taczspray.client;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * The room in one square page of textures, given out in squares whose side is a power of two: a free square is cut in
 * four until one is as small as asked for, and four free quarters become one square again. Which is given depends only
 * on what was taken and given back before. Not thread safe.
 */
public final class PageRoom {
    /** No room of that size left. */
    public static final int NONE = -1;

    private final int size;
    private final int least;
    /** The free squares by how many times the page was halved to get them, each as {@link #at}. */
    private final List<TreeSet<Integer>> free = new ArrayList<>();
    private int taken;

    /**
     * @param size  the page's side
     * @param least the smallest square given out; a smaller one asked for takes one of these
     */
    public PageRoom(int size, int least) {
        if (Integer.bitCount(size) != 1 || Integer.bitCount(least) != 1 || least > size || size > 1 << 15) {
            throw new IllegalArgumentException(size + " by " + least);
        }
        this.size = size;
        this.least = least;
        for (int side = size; side >= least; side >>= 1) {
            free.add(new TreeSet<>());
        }
        free.get(0).add(at(0, 0));
    }

    private static int at(int x, int y) {
        return y << 16 | x;
    }

    /** The x of what {@link #take} gave. */
    public static int x(int at) {
        return at & 0xFFFF;
    }

    public static int y(int at) {
        return at >>> 16;
    }

    /** How many times the page is halved for a square that holds {@code width} by {@code height}; -1 for one too large. */
    private int level(int width, int height) {
        int longer = Math.max(width, height);
        if (width <= 0 || height <= 0 || longer > size) {
            return -1;
        }
        int level = free.size() - 1;
        while (size >> level < longer) {
            level--;
        }
        return level;
    }

    /** Takes a square that holds {@code width} by {@code height}; {@link #NONE} when there is no room for one. */
    public int take(int width, int height) {
        int wanted = level(width, height);
        int from = wanted;
        while (from >= 0 && free.get(from).isEmpty()) {
            from--;
        }
        if (from < 0) {
            return NONE;
        }
        int at = free.get(from).pollFirst();
        for (; from < wanted; from++) {
            int half = size >> from + 1;
            int x = x(at);
            int y = y(at);
            TreeSet<Integer> quarters = free.get(from + 1);
            quarters.add(at(x + half, y));
            quarters.add(at(x, y + half));
            quarters.add(at(x + half, y + half));
        }
        taken++;
        return at;
    }

    /** Gives back what {@link #take} gave for {@code width} by {@code height}. */
    public void give(int at, int width, int height) {
        int level = level(width, height);
        if (level < 0 || taken == 0 || !free.get(level).add(at)) {
            throw new IllegalStateException("not taken: " + x(at) + ", " + y(at) + " for " + width + "x" + height);
        }
        taken--;
        while (level > 0) {
            int side = size >> level;
            int x = x(at) & -(side << 1);
            int y = y(at) & -(side << 1);
            List<Integer> quarters = List.of(at(x, y), at(x + side, y), at(x, y + side), at(x + side, y + side));
            TreeSet<Integer> of = free.get(level);
            if (!of.containsAll(quarters)) {
                return;
            }
            quarters.forEach(of::remove);
            at = at(x, y);
            free.get(--level).add(at);
        }
    }

    /** Whether nothing is taken. */
    public boolean empty() {
        return taken == 0;
    }
}
