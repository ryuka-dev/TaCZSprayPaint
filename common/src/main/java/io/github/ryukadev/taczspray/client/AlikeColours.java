package io.github.ryukadev.taczspray.client;

import java.util.Arrays;

/**
 * Of a number of colours, how many each has within reach of it: no further from it than that in red, in green and in
 * blue. The same colour is weighed once however often it is there, and past a few different ones a colour is not held
 * against every other, so that it takes about as long as there are colours and not as their square: around one spot of
 * a gun with very small texels there are thousands.
 */
final class AlikeColours {
    /** So many different colours are held against one another; with more, {@link #sweep} is quicker. */
    static final int FEW = 128;

    private final int reach;
    private int count;
    private int[] rgb = new int[64];
    private int[] times = new int[64];
    private int[] alike = new int[64];
    /** Where a colour is among them, plus one; open addressing, at most half full. */
    private int[] slots = new int[128];
    private int[] where = new int[64];
    /** Of the colours the sweep is among: how many there are of each green and blue, summed as a Fenwick tree is. */
    private int[] tree;
    private int[] byRed = new int[64];

    AlikeColours(int reach) {
        this.reach = reach;
    }

    void clear() {
        for (int i = 0; i < count; i++) {
            slots[where[i]] = 0;
        }
        count = 0;
    }

    /** One more colour; its number among the different ones. */
    int add(int argb) {
        int c = argb & 0xFFFFFF;
        int at = slot(c);
        if (slots[at] == 0) {
            if (2 * (count + 1) > slots.length) {
                grow();
                at = slot(c);
            }
            rgb[count] = c;
            times[count] = 0;
            where[count] = at;
            slots[at] = ++count;
        }
        times[slots[at] - 1]++;
        return slots[at] - 1;
    }

    /** How long {@link #weigh} takes, in pairs of colours held against each other. */
    long takes() {
        return (long) count * Math.min(count, FEW);
    }

    /** Works out {@link #alike} of all that were added. */
    void weigh() {
        if (count > FEW) {
            sweep();
            return;
        }
        for (int a = 0; a < count; a++) {
            int with = 0;
            for (int b = 0; b < count; b++) {
                if (near(rgb[a] >> 16, rgb[b] >> 16) && near(rgb[a] >> 8 & 0xFF, rgb[b] >> 8 & 0xFF)
                        && near(rgb[a] & 0xFF, rgb[b] & 0xFF)) {
                    with += times[b];
                }
            }
            alike[a] = with;
        }
    }

    /** How many of all that were added lie within reach of that one of the different colours, itself among them. */
    int alike(int number) {
        return alike[number];
    }

    private boolean near(int a, int b) {
        return Math.abs(a - b) <= reach;
    }

    /** The colours in the order of their red: those within reach in red are in the tree, and it counts the rest. */
    private void sweep() {
        if (tree == null) {
            tree = new int[257 * 257];
        }
        int[] from = new int[257];
        for (int i = 0; i < count; i++) {
            from[(rgb[i] >> 16) + 1]++;
        }
        for (int r = 0; r < 256; r++) {
            from[r + 1] += from[r];
        }
        int[] next = from.clone();
        for (int i = 0; i < count; i++) {
            byRed[next[rgb[i] >> 16]++] = i;
        }
        int in = 0;
        int out = 0;
        for (int r = 0; r < 256; r++) {
            while (in < from[Math.min(255, r + reach) + 1]) {
                put(byRed[in++], 1);
            }
            while (out < from[Math.max(0, r - reach)]) {
                put(byRed[out++], -1);
            }
            for (int i = from[r]; i < from[r + 1]; i++) {
                int c = rgb[byRed[i]];
                int g = c >> 8 & 0xFF;
                int b = c & 0xFF;
                int g0 = Math.max(0, g - reach);
                int g1 = Math.min(255, g + reach) + 1;
                int b0 = Math.max(0, b - reach);
                int b1 = Math.min(255, b + reach) + 1;
                alike[byRed[i]] = below(g1, b1) - below(g0, b1) - below(g1, b0) + below(g0, b0);
            }
        }
        while (out < in) {
            put(byRed[out++], -1);   // empty again for the next
        }
    }

    private void put(int number, int sign) {
        int by = sign * times[number];
        for (int g = (rgb[number] >> 8 & 0xFF) + 1; g <= 256; g += g & -g) {
            for (int b = (rgb[number] & 0xFF) + 1; b <= 256; b += b & -b) {
                tree[g * 257 + b] += by;
            }
        }
    }

    /** How many in the tree have a green below {@code green} and a blue below {@code blue}. */
    private int below(int green, int blue) {
        int sum = 0;
        for (int g = green; g > 0; g -= g & -g) {
            for (int b = blue; b > 0; b -= b & -b) {
                sum += tree[g * 257 + b];
            }
        }
        return sum;
    }

    /**
     * Where a colour is looked for first among so many slots, a power of two: by the high bits of the product, which
     * all of the colour's go into. Its red is in none of the low sixteen.
     */
    static int first(int c, int slots) {
        return c * 0x9E3779B1 >>> Integer.numberOfLeadingZeros(slots) + 1;
    }

    private int slot(int c) {
        int at = first(c, slots.length);
        while (slots[at] != 0 && rgb[slots[at] - 1] != c) {
            at = at + 1 & slots.length - 1;
        }
        return at;
    }

    private void grow() {
        rgb = Arrays.copyOf(rgb, rgb.length * 2);
        times = Arrays.copyOf(times, rgb.length);
        alike = new int[rgb.length];
        byRed = new int[rgb.length];
        where = new int[rgb.length];
        slots = new int[slots.length * 2];
        for (int i = 0; i < count; i++) {
            where[i] = slot(rgb[i]);
            slots[where[i]] = i + 1;
        }
    }
}
