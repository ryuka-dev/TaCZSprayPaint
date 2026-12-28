package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Picture;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Composes one gun's skin texture: the gun's own texture with the skin's pattern painted on, worn down to this gun's
 * wear, its pattern and its scratches placed by this gun's numbers.
 *
 * <p><b>Line for line the same as {@code tools/skins/skinalgo.py}</b>, which is the reference: the generator draws its
 * previews with it, and {@code skingen.py --fixture} writes the test case this class must match pixel for pixel. Change
 * one, change the other and write the fixture again. Every random number comes from {@link #h32}, never from a JDK
 * random source; sine and cosine are {@link StrictMath}'s.
 *
 * <p>Pure: no game types, so it is tested off the game. Colours are packed ARGB.
 */
public final class SkinAlgo {
    static final int TAG_PATTERN = 1;
    static final int TAG_WEAR = 2;
    static final int TAG_GRIME = 3;
    static final int TAG_CELL = 4;
    static final int TAG_OFFSET = 5;
    static final double CELL = 1.0;

    private SkinAlgo() {
    }

    static int fmix(int h) {
        h ^= h >>> 16;
        h *= 0x85EBCA6B;
        h ^= h >>> 13;
        h *= 0xC2B2AE35;
        h ^= h >>> 16;
        return h;
    }

    static int h32(int... xs) {
        int h = 0x811C9DC5;
        for (int x : xs) {
            h = fold(h, x);
        }
        return h;
    }

    // the same for three, four and six numbers, without an array for them each time (the noise takes eight a sample)
    static int h32(int a, int b, int c) {
        return fold(fold(fold(0x811C9DC5, a), b), c);
    }

    static int h32(int a, int b, int c, int d) {
        return fold(h32(a, b, c), d);
    }

    static int h32(int a, int b, int c, int d, int e, int f) {
        return fold(fold(fold(h32(a, b, c), d), e), f);
    }

    private static int fold(int h, int x) {
        return fmix(h ^ fmix(x + 0x9E3779B9));
    }

    static double unit(int h) {
        return (h & 0xFFFFFFFFL) / 4294967296.0;
    }

    /** FNV-1a 32 over UTF-8: a skin id as a number. */
    public static int strHash(String s) {
        int h = 0x811C9DC5;
        for (byte b : s.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            h ^= b & 0xFF;
            h *= 0x01000193;
        }
        return h;
    }

    /**
     * Smooth noise, 0 to 1, over cells of one size. Samples come many to a cell, so what the corners of the last cell
     * asked for are worth is kept; it is the cell's alone, so keeping it changes nothing.
     */
    static final class Noise {
        private final int seed;
        private final double cell;
        private final double[] corner = new double[8];
        private boolean any;
        private int atX;
        private int atY;
        private int atZ;

        Noise(int seed, double cell) {
            this.seed = seed;
            this.cell = cell;
        }

        double at(double x, double y, double z) {
            double g0 = x / cell, g1 = y / cell, g2 = z / cell;
            double i0 = Math.floor(g0), i1 = Math.floor(g1), i2 = Math.floor(g2);
            double f0 = g0 - i0, f1 = g1 - i1, f2 = g2 - i2;
            f0 = f0 * f0 * (3 - 2 * f0);
            f1 = f1 * f1 * (3 - 2 * f1);
            f2 = f2 * f2 * (3 - 2 * f2);
            int a = (int) i0, b = (int) i1, c = (int) i2;
            double[] of = corner;
            if (!any || a != atX || b != atY || c != atZ) {
                for (int k = 0; k < 8; k++) {
                    of[k] = unit(h32(seed, a + (k >> 2), b + (k >> 1 & 1), c + (k & 1)));
                }
                any = true;
                atX = a;
                atY = b;
                atZ = c;
            }
            double x0 = 1 - f0, y0 = 1 - f1, z0 = 1 - f2;
            // from the left, each weight's product too: the order the sum is made in is part of what it comes to
            return x0 * y0 * z0 * of[0] + x0 * y0 * f2 * of[1] + x0 * f1 * z0 * of[2] + x0 * f1 * f2 * of[3]
                    + f0 * y0 * z0 * of[4] + f0 * y0 * f2 * of[5] + f0 * f1 * z0 * of[6] + f0 * f1 * f2 * of[7];
        }
    }

    private static final int[] PLANE_X = {1, 2};
    private static final int[] PLANE_Y = {0, 2};
    private static final int[] PLANE_Z = {0, 1};

    /**
     * The two axes of the plane a texel is projected on (its axis is the normal's largest). The same array each time:
     * read it, never write it.
     */
    static int[] plane(int axis) {
        return switch (axis) {
            case 0 -> PLANE_X;
            case 1 -> PLANE_Y;
            default -> PLANE_Z;
        };
    }

    /** Pattern number to an offset in tiles and a number of quarter turns; 0 moves nothing. */
    static int[] placement(int skin, int patternNo, int size) {
        if (patternNo == 0) {
            return new int[]{0, 0, 0};
        }
        return new int[]{Integer.remainderUnsigned(h32(skin, TAG_PATTERN, patternNo, 0), size),
                Integer.remainderUnsigned(h32(skin, TAG_PATTERN, patternNo, 1), size),
                Integer.remainderUnsigned(h32(skin, TAG_PATTERN, patternNo, 2), 4)};
    }

    /**
     * The arrays a composition works in and drops before it returns, kept for the next one on the same thread: each
     * grows to the largest asked for, so it may be longer than what is in it, and none of them is ever handed out of
     * this class; past {@link #KEPT} samples they go after the composition ({@link #settle}), and all go with new
     * resources ({@link #clear}). One belongs to one thread; a fresh one costs what the arrays cost before.
     */
    public static final class Work {
        private double[] lums = new double[0];
        private double[] raw = new double[0];
        private double[] ordered = new double[0];
        private int[] ranks = new int[0];
        private int[] dirt = new int[0];
        private int[] colours = new int[0];
        /** The standing sample a rank starts at, for each rank from 1 to 255 that any sample reaches. */
        final double[] thresholds = new double[255];
        /** The drawers values from 0 to {@value #DRAWERS_TO} are dealt into, each so wide. */
        static final int DRAWERS_TO = 4;
        static final int DRAWERS_A_UNIT = 1 << 10;
        static final int DRAWERS = DRAWERS_TO * DRAWERS_A_UNIT;
        /** Where each drawer's values start among those dealt, and two uses of a number for each drawer. */
        final int[] start = new int[DRAWERS + 1];
        final int[] next = new int[DRAWERS + 1];
        /** Above how many samples the arrays are not kept past the composition that needed them. */
        static final int KEPT = 1 << 20;

        /** After a composition: lets go of any array grown past {@link #KEPT} (a rare large gun keeps nothing). */
        public void settle() {
            if (lums.length > KEPT) {
                lums = new double[0];
            }
            if (raw.length > KEPT) {
                raw = new double[0];
            }
            if (ordered.length > KEPT) {
                ordered = new double[0];
            }
            if (ranks.length > KEPT) {
                ranks = new int[0];
            }
            if (dirt.length > KEPT) {
                dirt = new int[0];
            }
            if (colours.length > KEPT) {
                colours = new int[0];
            }
        }

        /** Lets go of every array (new resources, another world). */
        public void clear() {
            lums = new double[0];
            raw = new double[0];
            ordered = new double[0];
            ranks = new int[0];
            dirt = new int[0];
            colours = new int[0];
        }

        /** How many samples each kept array holds at most, for a test. */
        int capacity() {
            return Math.max(Math.max(Math.max(lums.length, raw.length), Math.max(ordered.length, ranks.length)),
                    Math.max(dirt.length, colours.length));
        }

        double[] lums(int n) {
            return lums.length >= n ? lums : (lums = new double[n]);
        }

        double[] raw(int n) {
            return raw.length >= n ? raw : (raw = new double[n]);
        }

        double[] ordered(int n) {
            return ordered.length >= n ? ordered : (ordered = new double[n]);
        }

        int[] ranks(int n) {
            return ranks.length >= n ? ranks : (ranks = new int[n]);
        }

        int[] dirt(int n) {
            return dirt.length >= n ? dirt : (dirt = new int[n]);
        }

        int[] colours(int n) {
            return colours.length >= n ? colours : (colours = new int[n]);
        }

        /** The ranks {@link #wearRanks(SkinTexels.Samples, double, int, int, Work)} put last, the first count. */
        int[] ranks() {
            return ranks;
        }

        /** The grime it put last, the first count. */
        int[] dirt() {
            return dirt;
        }
    }

    /** How many scratches a cell has, by the low two bits of its hash. */
    private static final int[] SCRATCHES = {0, 1, 1, 2};

    /** Scratches on the projection plane: 0-2 per cell, their length, angle and order set by the wear number. */
    static final class Scratches {
        private final int skin;
        private final int wearNo;
        private final double width;
        final double[] offset = new double[3];
        /**
         * The cells' scratches worked out so far, by key, in open addressing: a cell's scratches are its key's alone,
         * so keeping them changes nothing. A slot is free while its lines are null (a key may be 0).
         */
        private long[] keys = new long[1 << 10];
        private double[][][] lines = new double[1 << 10][][];
        private int kept;
        /**
         * The cells whose scratches are kept at most; past it the rest of the gun has none. The most a gun measured
         * takes is about 5000.
         */
        static final int MOST = 1 << 17;
        private static final double[][] NONE = {};
        /** How much farther than half its width a scratch is still looked at: far more than rounding is ever off by. */
        private static final double MARGIN = 1e-6;
        /** What {@link #near} holds of a scratch: its line, its order, then the box nothing outside of lies on it. */
        private static final int STRIDE = 9;
        /** The scratches of a cell and those round it, the cells last asked for: samples come many to a cell. */
        private final double[] near = new double[9 * 2 * STRIDE];
        private int nearEnd = -1;
        private int nearAxis;
        private int nearI;
        private int nearJ;

        Scratches(int skin, int wearNo, double width) {
            this.skin = skin;
            this.wearNo = wearNo;
            this.width = width;
            if (wearNo != 0) {
                for (int k = 0; k < 3; k++) {
                    offset[k] = unit(h32(skin, TAG_OFFSET, wearNo, k)) * 64;
                }
            }
        }

        int kept() {
            return kept;
        }

        /** @param along the way the scratches mostly run in this plane, or NaN where they run every way */
        private double[][] cell(int axis, int i, int j, double along) {
            // mixed (a one-to-one map, so no two cells share a key), and the slot taken from the high bits
            long key = (((long) axis << 62) | (((long) i & 0x7FFFFFFFL) << 31) | ((long) j & 0x7FFFFFFFL))
                    * 0x9E3779B97F4A7C15L;
            int mask = keys.length - 1;
            int slot = (int) (key >>> 40) & mask;
            for (double[][] l; (l = lines[slot]) != null; slot = (slot + 1) & mask) {
                if (keys[slot] == key) {
                    return l;
                }
            }
            if (kept >= MOST) {
                return NONE;
            }
            int base = h32(skin, TAG_CELL, wearNo, axis, i, j);
            int count = SCRATCHES[base & 3];
            double[][] made = new double[count][];
            for (int k = 0; k < count; k++) {
                double cx = (i + unit(h32(base, k, 0))) * CELL;
                double cy = (j + unit(h32(base, k, 1))) * CELL;
                double ang = !Double.isNaN(along) && unit(h32(base, k, 2)) < 0.6
                        ? along + (unit(h32(base, k, 3)) * 0.7 - 0.35)
                        : unit(h32(base, k, 3)) * Math.PI;
                double half = 0.15 + unit(h32(base, k, 4)) * 0.55;
                double dx = StrictMath.cos(ang) * half, dy = StrictMath.sin(ang) * half;
                made[k] = new double[]{cx - dx, cy - dy, cx + dx, cy + dy, unit(h32(base, k, 5))};
            }
            keys[slot] = key;
            lines[slot] = made;
            if (++kept * 2 > keys.length) {
                grow();
            }
            return made;
        }

        private void grow() {
            long[] oldKeys = keys;
            double[][][] oldLines = lines;
            keys = new long[oldKeys.length * 2];
            lines = new double[oldLines.length * 2][][];
            int mask = keys.length - 1;
            for (int s = 0; s < oldKeys.length; s++) {
                if (oldLines[s] != null) {
                    int slot = (int) (oldKeys[s] >>> 40) & mask;
                    while (lines[slot] != null) {
                        slot = (slot + 1) & mask;
                    }
                    keys[slot] = oldKeys[s];
                    lines[slot] = oldLines[s];
                }
            }
        }

        /** Which scratch the shifted position lies on, as its order (0..1); -1 when on none. */
        double order(double qx, double qy, double qz, int axis) {
            // the plane's two axes as plane(axis) gives them; the scratches run mostly along z where z is one of them
            double x, y, along;
            switch (axis) {
                case 0 -> {
                    x = qy;
                    y = qz;
                    along = Math.PI / 2;
                }
                case 1 -> {
                    x = qx;
                    y = qz;
                    along = Math.PI / 2;
                }
                default -> {
                    x = qx;
                    y = qy;
                    along = Double.NaN;
                }
            }
            int ci = (int) Math.floor(x / CELL), cj = (int) Math.floor(y / CELL);
            if (nearEnd < 0 || ci != nearI || cj != nearJ || axis != nearAxis) {
                gather(axis, ci, cj, along);
            }
            double[] l = near;
            double best = -1;
            for (int s = 0; s < nearEnd; s += STRIDE) {
                if (x < l[s + 5] || x > l[s + 6] || y < l[s + 7] || y > l[s + 8] || best >= 0 && l[s + 4] >= best) {
                    continue;
                }
                double vx = l[s + 2] - l[s], vy = l[s + 3] - l[s + 1];
                double u = Math.max(0.0, Math.min(1.0, ((x - l[s]) * vx + (y - l[s + 1]) * vy) / (vx * vx + vy * vy)));
                double ex = x - l[s] - u * vx, ey = y - l[s + 1] - u * vy;
                if (Math.sqrt(ex * ex + ey * ey) <= width / 2) {
                    best = l[s + 4];
                }
            }
            return best;
        }

        /** Puts the scratches of this cell and the eight round it into {@link #near}. */
        private void gather(int axis, int ci, int cj, double along) {
            double reach = width / 2 + MARGIN;
            int end = 0;
            for (int i = ci - 1; i <= ci + 1; i++) {
                for (int j = cj - 1; j <= cj + 1; j++) {
                    for (double[] l : cell(axis, i, j, along)) {
                        System.arraycopy(l, 0, near, end, 5);
                        near[end + 5] = Math.min(l[0], l[2]) - reach;
                        near[end + 6] = Math.max(l[0], l[2]) + reach;
                        near[end + 7] = Math.min(l[1], l[3]) - reach;
                        near[end + 8] = Math.max(l[1], l[3]) + reach;
                        end += STRIDE;
                    }
                }
            }
            nearEnd = end;
            nearAxis = axis;
            nearI = ci;
            nearJ = cj;
        }
    }

    /**
     * Each sample's place in the order the paint comes off (0..255) and its grime (0..255): scratches first, the exposed
     * ones first, then the exposed parts in patches (by how exposed the whole gun is there, not by each small
     * block's edges); grime gathers where it is not exposed. {@code sampleSize} sets the scratches' width. The order
     * is the standing samples' ({@link SkinTexels.Samples#standing}); one of a part that shows only at times takes
     * the place it would have among them, so that joining such parts on wears the rest of the gun no differently.
     */
    static int[][] wearRanks(SkinTexels.Samples t, double sampleSize, int skin, int wearNo) {
        Work work = new Work();
        wearRanks(t, sampleSize, skin, wearNo, work);
        return new int[][]{Arrays.copyOf(work.ranks(), t.count), Arrays.copyOf(work.dirt(), t.count)};
    }

    /**
     * The same into {@code work}'s {@link Work#ranks()} and {@link Work#dirt()}, the first {@code t.count} of each
     * (they may be longer). The ranks come from 255 thresholds rather than from each sample's place among all the
     * standing ones: a sample's place {@code lb} (how many standing samples are below it) makes its rank
     * {@code (int) min(255, 255 lb / span)}, which never falls as {@code lb} grows; so the rank is how many of the
     * levels 1 to 255 it reaches, and it reaches level r just when the {@code L_r}-th lowest standing sample is below
     * it, {@code L_r} being the least place with a rank of r or more. Below is {@code <} throughout, as before, so
     * that -0.0 and 0.0 are one place and a NaN is below nothing and has nothing below it.
     */
    static void wearRanks(SkinTexels.Samples t, double sampleSize, int skin, int wearNo, Work work) {
        Scratches scratches = new Scratches(skin, wearNo, Math.max(0.06, sampleSize));
        int seed = h32(skin, TAG_GRIME, wearNo);
        Noise broad = new Noise(seed, 1.5);
        Noise fine = new Noise(seed, 0.5);
        Noise grime = new Noise(seed, 3.0);
        int n = t.count;
        double[] raw = work.raw(n);
        int[] dirt = work.dirt(n);
        for (int k = 0; k < n; k++) {
            double e = t.exposure[k] / 255.0;
            double qx = t.pos(k, 0) + scratches.offset[0];
            double qy = t.pos(k, 1) + scratches.offset[1];
            double qz = t.pos(k, 2) + scratches.offset[2];
            double o = scratches.order(qx, qy, qz, t.axis[k]);
            if (o >= 0) {
                raw[k] = 2 + (1 - o) * (0.4 + 0.6 * e);
            } else {
                raw[k] = 0.6 * e + 0.4 * (0.6 * broad.at(qx, qy, qz) + 0.4 * fine.at(qx, qy, qz));
            }
            dirt[k] = (int) (255 * grime.at(qx + 100, qy + 100, qz + 100) * (1 - 0.6 * e));
        }
        ranks(raw, n, t.standing, work);
    }

    /**
     * Each of the first {@code n} values' rank, 0 to 255, by how many of the first {@code standing} are below it, into
     * {@code work}'s {@link Work#ranks()}: see {@link #wearRanks(SkinTexels.Samples, double, int, int, Work)}.
     */
    static void ranks(double[] raw, int n, int standing, Work work) {
        if (!drawers(raw, n, standing, work)) {
            sorted(raw, n, standing, work);
        }
    }

    /**
     * The ranks without sorting the samples: they are dealt into drawers by value (a drawer's are all below the next
     * one's), and only the drawers a threshold is in are sorted. What the wear order gives is from 0 to 3; for values
     * out of the drawers' range, or none, or more standing than there are, it does nothing and gives false.
     */
    private static boolean drawers(double[] raw, int n, int standing, Work work) {
        if (standing > n || standing == 0) {
            return false;
        }
        int[] start = work.start;
        Arrays.fill(start, 0);
        for (int k = 0; k < n; k++) {
            // false for NaN too
            if (!(raw[k] >= 0 && raw[k] < Work.DRAWERS_TO)) {
                return false;
            }
            if (k < standing) {
                start[drawer(raw[k]) + 1]++;
            }
        }
        for (int d = 0; d < Work.DRAWERS; d++) {
            start[d + 1] += start[d];
        }
        double[] dealt = work.ordered(standing);
        int[] next = work.next;
        System.arraycopy(start, 0, next, 0, Work.DRAWERS);
        for (int k = 0; k < standing; k++) {
            dealt[next[drawer(raw[k])]++] = raw[k];
        }
        // as in sorted(), a threshold's drawer put in order the first time one is in it; first: how many thresholds are
        // in the drawers before
        int[] first = next;
        int span = Math.max(1, standing - 1);
        double[] thresholds = work.thresholds;
        int level = 1;
        int d = 0;
        first[0] = 0;
        boolean inOrder = false;
        for (int lb = 1; lb <= standing && level <= 255; lb++) {
            int rank = (int) Math.min(255, 255.0 * lb / span);
            if (level > rank) {
                continue;
            }
            for (; start[d + 1] < lb; inOrder = false) {
                first[++d] = level - 1;
            }
            if (!inOrder) {
                Arrays.sort(dealt, start[d], start[d + 1]);
                inOrder = true;
            }
            for (; level <= rank; level++) {
                thresholds[level - 1] = dealt[lb - 1];
            }
        }
        int levels = level - 1;
        while (d < Work.DRAWERS) {
            first[++d] = levels;
        }
        int[] ranks = work.ranks(n);
        for (int k = 0; k < n; k++) {
            int in = drawer(raw[k]);
            int from = first[in];
            ranks[k] = first[in + 1] == from ? from : lowerBound(thresholds, from, first[in + 1], raw[k]);
        }
        return true;
    }

    private static int drawer(double v) {
        return (int) (v * Work.DRAWERS_A_UNIT);
    }

    /** The ranks by sorting the samples, whatever their values. */
    private static void sorted(double[] raw, int n, int standing, Work work) {
        double[] ordered = work.ordered(standing);
        // as Arrays.copyOf(raw, standing) would have it, zeros past the samples
        System.arraycopy(raw, 0, ordered, 0, Math.min(n, standing));
        if (standing > n) {
            Arrays.fill(ordered, n, standing, 0.0);
        }
        Arrays.sort(ordered, 0, standing);
        int span = Math.max(1, standing - 1);
        double[] thresholds = work.thresholds;
        int level = 1;
        for (int lb = 1; lb <= standing && level <= 255; lb++) {
            int rank = (int) Math.min(255, 255.0 * lb / span);
            for (; level <= rank; level++) {
                thresholds[level - 1] = ordered[lb - 1];
            }
        }
        int levels = level - 1;
        int[] ranks = work.ranks(n);
        for (int k = 0; k < n; k++) {
            ranks[k] = lowerBound(thresholds, 0, levels, raw[k]);
        }
    }

    /**
     * How many of a sorted array are below {@code v}, when all before {@code from} are and none from {@code to} on is.
     */
    private static int lowerBound(double[] sorted, int from, int to, double v) {
        int lo = from, hi = to;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted[mid] < v) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** How much of the paint is off at this wear: slowly at first, faster later. */
    static double chippedShare(double wear) {
        return 0.6 * wear * wear;
    }

    /** How readily a painted picture's paint comes off where its painter marked nothing: not at all. */
    public static final int HOLDS = 0;
    /** The readiness at which a picture's paint comes off as a pattern's does. */
    public static final int AS_A_PATTERN = 128;

    /**
     * Whether a picture's paint is off a sample.
     *
     * @param rank      the sample's place in the order paint comes off, 0 to 255
     * @param readiness how readily the painter said it comes off there, 0 to 255: never at {@link #HOLDS}, as a
     *                  pattern's at {@link #AS_A_PATTERN}, and at twice that as though the gun were twice as worn, so
     *                  that all of it is gone from a badly worn gun
     */
    static boolean pictureChipped(int rank, double wear, int readiness) {
        if (readiness == HOLDS || wear <= 0) {
            return false;
        }
        return rank / 255.0 >= 1 - Math.min(1, chippedShare(wear * readiness / AS_A_PATTERN));
    }

    static double luminance(int argb) {
        return (0.299 * ((argb >> 16) & 0xFF) + 0.587 * ((argb >> 8) & 0xFF) + 0.114 * (argb & 0xFF)) / 255;
    }

    /**
     * The gun's texture with this skin on it.
     *
     * @param base    the gun's own texture, ARGB, row by row, {@code width} wide (not changed)
     * @param tile    the pattern, RGB, row by row, {@code size} wide
     * @param skin    {@link #strHash} of the skin id
     * @return a new texture; only the painted texels differ from {@code base}
     */
    public static int[] compose(int[] base, int width, SkinTexels t, int[] tile, int size, double pixel, int skin,
                                double wear, int patternNo, int wearNo) {
        return compose(base, width, t, tile, size, pixel, skin, wear, patternNo, wearNo, List.of(), 0, false);
    }

    /** The gun's own texture drawn up n times, each texel to an n×n block (nearest), ARGB row by row. */
    public static int[] drawUp(int[] base, int width, int height, int n) {
        int[] out = new int[width * n * height * n];
        for (int y = 0; y < height * n; y++) {
            for (int x = 0; x < width * n; x++) {
                out[y * width * n + x] = base[(y / n) * width + x / n];
            }
        }
        return out;
    }

    /**
     * The same at a moment {@code time} (seconds) of a moving skin's effects (the generator's skinalgo.compose with anim and t),
     * the pattern projected from the side when {@code side} (skinalgo.compose's projection "side").
     */
    public static int[] compose(int[] base, int width, SkinTexels t, int[] tile, int size, double pixel, int skin,
                                double wear, int patternNo, int wearNo, List<Effect> anim, double time, boolean side) {
        SkinTexels.Samples samples = t.expand();
        Prepared p = prepare(base, width, samples, t.texelSize / t.scale, size, pixel, skin, wear, patternNo, wearNo, side);
        int[] out = drawUp(base, width, t.height, t.scale);
        paint(p, tile, size, anim.isEmpty() ? null : new Frame(anim, time, p.zmin, p.zmax), out);
        return out;
    }

    /**
     * What stays the same from frame to frame of one gun's skin: for each painted texel where it goes, what is under
     * the paint there (the gun's own colour, or a picture's second layer over it), whether the paint is off, the
     * shading taken from the gun, the grime, the pattern cell before any flow, and its height along the gun (for the
     * sweep). A still skin is painted from it once; a moving one each time it moves, without working out the wear again.
     */
    public static final class Prepared {
        final int n;
        final int[] at;
        /**
         * What shows where the paint is off, and through paint that is thin: the gun's own colour, with the picture's
         * {@link #under second layer} laid over it where that shows. Its alpha is always the gun's own.
         */
        final int[] base;
        final boolean[] hidden;
        final boolean[] chipped;
        final double[] shade;
        final double[] grime;
        final int[] i;
        final int[] j;
        final int turns;
        final double[] z;
        final double zmin;
        final double zmax;
        /**
         * A painted picture's colour for each texel, ARGB, its alpha how much of the gun's own colour it covers; null
         * for a pattern, which is looked up in its tile instead.
         */
        final int[] colour;
        /**
         * With a picture, how each texel looks lit, ARGB, alpha 0 for one that looks as painted; null when none is
         * ever lit.
         */
        int[] lit;
        /**
         * With a picture, which tile each texel takes (1 for the first, 0 for none), how bright (as
         * {@link Picture.Pixels#shade}), and which of the picture's pixels it is, to find the tile's colour there;
         * null when the picture has no tiles.
         */
        byte[] tiling;
        byte[] tilingShade;
        int[] tilingAt;
        /**
         * With a picture, where its second layer shows: the paint is off, and there is one under it. Null when it does
         * so nowhere.
         */
        @Nullable
        boolean[] under;

        Prepared(int n, int turns) {
            this(n, turns, false);
        }

        Prepared(int n, int turns, boolean picture) {
            this.colour = picture ? new int[n] : null;
            this.n = n;
            this.at = new int[n];
            this.base = new int[n];
            this.hidden = new boolean[n];
            this.chipped = new boolean[n];
            this.shade = new double[n];
            this.grime = new double[n];
            this.i = new int[n];
            this.j = new int[n];
            this.turns = turns;
            this.z = new double[n];
            this.zmin = 0;
            this.zmax = 0;
        }

        private Prepared(Prepared p, double zmin, double zmax) {
            this.colour = p.colour;
            this.lit = p.lit;
            this.tiling = p.tiling;
            this.tilingShade = p.tilingShade;
            this.tilingAt = p.tilingAt;
            this.under = p.under;
            this.n = p.n;
            this.at = p.at;
            this.base = p.base;
            this.hidden = p.hidden;
            this.chipped = p.chipped;
            this.shade = p.shade;
            this.grime = p.grime;
            this.i = p.i;
            this.j = p.j;
            this.turns = p.turns;
            this.z = p.z;
            this.zmin = zmin;
            this.zmax = zmax;
        }
    }

    /** The axis whose plane a side projection takes the pattern in: the gun lies along z, its sides face x. */
    static final int SIDE = 0;

    /**
     * @param side the pattern projected once from the gun's side and only shifted, never turned, by the pattern number:
     *             for patterns with a direction (stripes, waves, tartan), which otherwise turn from face to face. The
     *             scratches and the grime keep each face's own axis.
     */
    public static Prepared prepare(int[] base, int width, SkinTexels.Samples t, double sampleSize, int size, double pixel,
                                   int skin, double wear, int patternNo, int wearNo, boolean side) {
        return prepare(base, width, t, sampleSize, size, pixel, skin, wear, patternNo, wearNo, side, new Work());
    }

    /** The same with the arrays it works in and drops taken from {@code work}. */
    public static Prepared prepare(int[] base, int width, SkinTexels.Samples t, double sampleSize, int size, double pixel,
                                   int skin, double wear, int patternNo, int wearNo, boolean side, Work work) {
        int n = t.count;
        double[] lums = work.lums(n);
        for (int k = 0; k < n; k++) {
            lums[k] = luminance(base[t.texel[k]]);
        }
        Arrays.sort(lums, 0, n);
        double mid = n > 0 ? lums[n / 2] : 0.0;
        if (mid == 0) {
            mid = 1e-3;
        }
        int[] place = placement(skin, patternNo, size);
        wearRanks(t, sampleSize, skin, wearNo, work);
        int[] ranks = work.ranks();
        int[] dirt = work.dirt();
        double threshold = 1 - chippedShare(wear);
        Prepared p = new Prepared(n, side ? 0 : place[2]);
        double zmin = n > 0 ? Double.MAX_VALUE : 0;
        double zmax = n > 0 ? -Double.MAX_VALUE : 0;
        for (int k = 0; k < n; k++) {
            int b = base[t.texel[k]];
            p.at[k] = t.at[k];
            p.hidden[k] = t.hidden[k];
            p.base[k] = b;
            p.chipped[k] = ranks[k] / 255.0 >= threshold;
            p.shade[k] = t.shared[k] ? 1.0 : Math.max(0.7, Math.min(1.15, 0.75 + 0.25 * luminance(b) / mid));
            p.grime[k] = 1 - 0.25 * wear * (0.4 + 1.2 * dirt[k] / 255);
            int[] ab = plane(side ? SIDE : t.axis[k]);
            p.i[k] = (int) Math.floor(t.pos(k, ab[0]) / pixel) + place[0];
            p.j[k] = (int) Math.floor(t.pos(k, ab[1]) / pixel) + place[1];
            p.z[k] = t.pos(k, 2);
            zmin = Math.min(zmin, p.z[k]);
            zmax = Math.max(zmax, p.z[k]);
        }
        return new Prepared(p, zmin, zmax);
    }

    /**
     * The colour a painted picture has at a place on the drawn-up texture, ARGB, alpha 0 where nothing was painted.
     * The picture is as large as the drawn-up texture or a whole number of times smaller.
     *
     * @param width        the drawn-up texture's width
     * @param pictureWidth the picture's
     */
    static int pictureAt(int[] picture, int pictureWidth, int width, int at) {
        return picture[pictureIndex(pictureWidth, width, at)];
    }

    /** Which of the picture's pixels lies at a place on the drawn-up texture. */
    private static int pictureIndex(int pictureWidth, int width, int at) {
        int step = width / pictureWidth;
        return (at / width / step) * pictureWidth + (at % width) / step;
    }

    /** @throws IllegalArgumentException when the picture's pixels are not whole pieces of the drawn-up texture's */
    private static void fits(SkinTexels.Samples t, int[] picture, int pictureWidth) {
        if (pictureWidth < 1 || t.width % pictureWidth != 0 || picture.length % pictureWidth != 0) {
            throw new IllegalArgumentException("a picture " + pictureWidth + " wide does not fit a texture drawn up to "
                    + t.width);
        }
    }

    /**
     * Whether a sample lies hidden under a face that the picture paints there. It is then drawn see-through, as under
     * a pattern, so that only the face over it shows: two faces in one plane painted differently would flicker.
     */
    private static boolean underPaint(SkinTexels.Samples t, int[] picture, int pictureWidth, int k) {
        return t.hidden[k] && t.from[k] != t.at[k]
                && pictureAt(picture, pictureWidth, t.width, t.from[k]) >>> 24 != 0;
    }

    /**
     * What the picture shows at each sample: the colour painted at the sample's own place, as the painter saw it on
     * the model, or the colour over it where the sample is {@link #underPaint hidden under paint}. Bare is alpha 0.
     */
    private static int[] pictureColours(SkinTexels.Samples t, int[] picture, int pictureWidth, Work work) {
        int[] colours = work.colours(t.count);
        for (int k = 0; k < t.count; k++) {
            colours[k] = pictureAt(picture, pictureWidth, t.width,
                    underPaint(t, picture, pictureWidth, k) ? t.from[k] : t.at[k]);
        }
        return colours;
    }

    /**
     * The same as {@link #prepare} for a painted picture in place of a pattern: every sample takes the picture's colour
     * at its own place on the texture, as it was painted and as the painter saw it on the model, without the gun's
     * shading; samples the picture leaves bare are left out, so the gun's own texture stays there. Only a sample
     * hidden under a face the picture paints is see-through, as under a pattern. A worn gun's paint is dirtied as a
     * pattern's is, but comes off only where the painter said it does ({@code readiness}), in the order a pattern's
     * would. This part has no counterpart in {@code skinalgo.py}: the generator makes patterns only.
     *
     * @param t            the samples, split as finely as the texture is drawn up
     * @param picture      the picture, ARGB, row by row, {@code pictureWidth} wide; alpha 0 where nothing is painted
     * @param readiness    how readily the paint comes off, a byte for each of the picture's pixels (see
     *                     {@link #pictureChipped}); null when it comes off nowhere
     */
    public static Prepared preparePicture(int[] base, SkinTexels.Samples t, double sampleSize, int[] picture,
                                          int pictureWidth, byte[] readiness, int skin, double wear, int wearNo) {
        return preparePicture(base, t, sampleSize, picture, pictureWidth, readiness, null, skin, wear, wearNo);
    }

    /**
     * The same for a picture some of whose pixels look otherwise when lit.
     *
     * @param lit how each of the picture's pixels looks lit, ARGB, alpha 0 where it looks as painted; or null
     */
    public static Prepared preparePicture(int[] base, SkinTexels.Samples t, double sampleSize, int[] picture,
                                          int pictureWidth, byte[] readiness, @Nullable int[] lit, int skin,
                                          double wear, int wearNo) {
        return preparePicture(base, t, sampleSize, picture, pictureWidth, readiness, lit, null, null, skin, wear,
                wearNo);
    }

    /**
     * The same for a picture some of whose pixels take tiles.
     *
     * @param tiling which tile each of the picture's pixels takes, as {@link Picture.Pixels#tiling}; or null
     * @param shade  how bright, as {@link Picture.Pixels#shade}; null with {@code tiling}
     */
    public static Prepared preparePicture(int[] base, SkinTexels.Samples t, double sampleSize, int[] picture,
                                          int pictureWidth, byte[] readiness, @Nullable int[] lit,
                                          @Nullable byte[] tiling, @Nullable byte[] shade, int skin, double wear,
                                          int wearNo) {
        return preparePicture(base, t, sampleSize, picture, pictureWidth, readiness, null, lit, tiling, shade, skin,
                wear, wearNo, false, new Work());
    }

    /**
     * The same for a picture with a second layer, with the arrays it works in and drops taken from {@code work}.
     * Where the paint is off, that layer is seen in place of the gun: it is laid over the gun's own colour, and is
     * dirtied as that is. It is still: no effect, no light and no tile of the paint's reaches it.
     *
     * @param under  the second layer at each of the picture's pixels, ARGB, alpha 0 where the gun shows; or null
     * @param peeled whether all paint that may come off is off, however little the gun is worn
     */
    public static Prepared preparePicture(int[] base, SkinTexels.Samples t, double sampleSize, int[] picture,
                                          int pictureWidth, @Nullable byte[] readiness, @Nullable int[] under,
                                          @Nullable int[] lit, @Nullable byte[] tiling, @Nullable byte[] shade,
                                          int skin, double wear, int wearNo, boolean peeled, Work work) {
        fits(t, picture, pictureWidth);
        if ((tiling == null) != (shade == null) || (tiling != null
                && (tiling.length != picture.length || shade.length != picture.length))) {
            throw new IllegalArgumentException("the picture's tiles are not the picture's size");
        }
        if (lit != null && lit.length != picture.length) {
            throw new IllegalArgumentException("the picture's lit colours are not the picture's size");
        }
        if (readiness != null && readiness.length != picture.length) {
            throw new IllegalArgumentException("the picture's wear is not the picture's size");
        }
        if (under != null && under.length != picture.length) {
            throw new IllegalArgumentException("the picture's second layer is not the picture's size");
        }
        wearRanks(t, sampleSize, skin, wearNo, work);
        int[] ranks = work.ranks();
        int[] dirt = work.dirt();
        int[] colours = pictureColours(t, picture, pictureWidth, work);
        int n = 0;
        for (int k = 0; k < t.count; k++) {
            if (colours[k] >>> 24 != 0) {
                n++;
            }
        }
        Prepared p = new Prepared(n, 0, true);
        p.lit = lit == null ? null : new int[n];
        p.tiling = tiling == null ? null : new byte[n];
        p.tilingShade = tiling == null ? null : new byte[n];
        p.tilingAt = tiling == null ? null : new int[n];
        double zmin = n > 0 ? Double.MAX_VALUE : 0;
        double zmax = n > 0 ? -Double.MAX_VALUE : 0;
        int m = 0;
        for (int k = 0; k < t.count; k++) {
            int colour = colours[k];
            if (colour >>> 24 == 0) {
                continue;
            }
            p.at[m] = t.at[k];
            p.hidden[m] = underPaint(t, picture, pictureWidth, k);
            p.base[m] = base[t.texel[k]];
            if (readiness != null) {
                int at = pictureIndex(pictureWidth, t.width, p.hidden[m] ? t.from[k] : t.at[k]);
                int ready = readiness[at] & 0xFF;
                // with no wear at all a picture is whole (a pattern loses its one last-ranked sample even then)
                p.chipped[m] = peeled ? ready != HOLDS : pictureChipped(ranks[k], wear, ready);
                if (p.chipped[m] && under != null && under[at] >>> 24 != 0) {
                    p.base[m] = over(under[at], p.base[m]);
                    if (p.under == null) {
                        p.under = new boolean[n];
                    }
                    p.under[m] = true;
                }
            }
            p.shade[m] = 1.0;
            p.grime[m] = 1 - 0.25 * wear * (0.4 + 1.2 * dirt[k] / 255);
            p.colour[m] = colour;
            if (lit != null) {
                p.lit[m] = lit[pictureIndex(pictureWidth, t.width, p.hidden[m] ? t.from[k] : t.at[k])];
            }
            if (tiling != null) {
                int at = pictureIndex(pictureWidth, t.width, p.hidden[m] ? t.from[k] : t.at[k]);
                p.tiling[m] = tiling[at];
                p.tilingShade[m] = shade[at];
                p.tilingAt[m] = at;
            }
            p.z[m] = t.pos(k, 2);
            zmin = Math.min(zmin, p.z[m]);
            zmax = Math.max(zmax, p.z[m]);
            m++;
        }
        return new Prepared(p, zmin, zmax);
    }

    /** A colour laid over another as thickly as its alpha says; the alpha is the lower one's. */
    private static int over(int colour, int base) {
        int a = colour >>> 24;
        int r = (((colour >> 16) & 0xFF) * a + ((base >> 16) & 0xFF) * (255 - a)) / 255;
        int g = (((colour >> 8) & 0xFF) * a + ((base >> 8) & 0xFF) * (255 - a)) / 255;
        int b = ((colour & 0xFF) * a + (base & 0xFF) * (255 - a)) / 255;
        return (base & 0xFF000000) | r << 16 | g << 8 | b;
    }

    /**
     * What a picture paints outside the texels this mod has data for (parts it knows nothing of): each such place on
     * the drawn-up texture and its colour, the picture's laid over the gun's own, which keeps its alpha. These neither
     * wear nor move with an effect.
     *
     * @param base   the gun's own texture, ARGB, {@code t.width / t.scale} wide
     * @return {places, colours}
     */
    public static int[][] loosePaint(int[] base, SkinTexels.Samples t, int[] picture, int pictureWidth) {
        fits(t, picture, pictureWidth);
        int width = t.width;
        int step = width / pictureWidth;
        int n = t.scale;
        java.util.BitSet known = new java.util.BitSet();
        for (int k = 0; k < t.count; k++) {
            known.set(t.at[k]);
        }
        int[] places = new int[16];
        int[] colours = new int[16];
        int count = 0;
        for (int i = 0; i < picture.length; i++) {
            int c = picture[i];
            if (c >>> 24 == 0) {
                continue;
            }
            int x0 = (i % pictureWidth) * step;
            int y0 = (i / pictureWidth) * step;
            for (int y = y0; y < y0 + step; y++) {
                for (int x = x0; x < x0 + step; x++) {
                    int at = y * width + x;
                    if (known.get(at)) {
                        continue;
                    }
                    if (count == places.length) {
                        places = Arrays.copyOf(places, count * 2);
                        colours = Arrays.copyOf(colours, count * 2);
                    }
                    places[count] = at;
                    colours[count++] = over(c, base[(y / n) * (width / n) + x / n]);
                }
            }
        }
        return new int[][]{Arrays.copyOf(places, count), Arrays.copyOf(colours, count)};
    }

    /** How far apart, in model units, a far sample and a near one may be for the near one's colour to be taken. */
    static final double FAR_REACH = 3.0;
    /** The side of the cells the near samples are sorted into to be found by place: a few samples wide. */
    private static final double FAR_CELL = 0.5;
    /** How much further off a bare near sample counts than a painted one at the very same place. */
    private static final double FAR_BARE = 1e-6;
    /**
     * How much further off, squared, a near sample on a face turned another way counts: a model unit, so that the
     * other side of a thin part, or the inside of a hollow one, is never taken for the side looked at.
     */
    private static final double FAR_TURNED = 1.0;
    /** How many far samples around the closest near one the paint most of them have is looked for in. */
    private static final double FAR_AROUND = 1.5;
    /**
     * How much carrying one picture may take: what {@link Ring#take} counts, some nanoseconds each. A painter's picture
     * takes at most 7e9 on any gun measured, and one whose every pixel is of another colour 6e10, both on guns whose
     * texels are a hundred times smaller than others'. What takes more would keep the one thread that composes from
     * every other gun.
     */
    static final long FAR_MOST = 1L << 37;
    /** What a cell looked in, a run of samples passed over and one weighed take, next to a pair of colours compared. */
    private static final int FAR_CELL_TAKES = 16;
    private static final int FAR_RUN_TAKES = 4;
    private static final int FAR_WEIGHED_TAKES = 4 * Cell.RUN;
    /** How much is taken, at most, between two times it is asked whether the picture is wanted still: milliseconds. */
    static final int FAR_ASKED = 1 << 20;
    /**
     * How far apart, in any one of red, green and blue, two colours may be and still count as the same paint: the
     * shading and grain a painter puts within one paint stay below it, two paints side by side do not.
     */
    private static final int FAR_ALIKE = 40;

    /** A picture is not carried to the low-detail model: the gun's samples lie too thick there ({@link #FAR_MOST}). */
    public static final class TooThick extends RuntimeException {
        TooThick() {
            super("the gun's painted pixels lie too thick on one another to carry the picture to its low-detail model");
        }
    }

    /**
     * A picture carried to the low-detail model.
     *
     * @param argb      for the far texture drawn up, row by row, alpha 0 where bare
     * @param readiness how readily the paint comes off, a byte for each of those pixels; null when nowhere
     * @param under     what shows where it has, ARGB for each of those pixels, alpha 0 where the gun does: from the
     *                  same place of the picture as {@code readiness}; null when the picture has no second layer
     */
    public record Carried(int[] argb, @Nullable byte[] readiness, @Nullable int[] under) {
    }

    /**
     * A picture painted on the full-detail model, carried to the low-detail one, whose texture is another and laid
     * out differently. The two models stand in the same place, so each far sample looks at the near samples around
     * it: those on faces turned the way its own is, when there are any within a model unit, and of the ones about as
     * close as the closest, the colour most of them have. The low-detail model is another shape, and the one closest
     * sample would bring a line or an edge of the painting to where it does not belong. Of faces lying on one another,
     * which share their place, a painted one is taken. A far sample with nothing near it stays bare.
     *
     * @param near          the full-detail model's samples, split as finely as {@code picture}'s texture is drawn up
     * @param readiness     how readily the paint comes off, a byte for each of the picture's pixels; or null
     * @param under         the second layer at each of the picture's pixels, alpha 0 where there is none; or null
     * @param far           the low-detail model's samples
     * @param farSampleSize a far sample's side on the model
     * @param wanted        run again and again as it goes, some milliseconds apart at most: throws to have it given up,
     *                      and what it throws comes out of this
     * @return the picture for the far texture drawn up {@code far.scale} times, {@code far.width} wide and
     *         {@code farHeight} high
     * @throws TooThick when it takes more than {@link #FAR_MOST}
     */
    public static Carried farPicture(SkinTexels.Samples near, int[] picture, int pictureWidth,
                                     @Nullable byte[] readiness, @Nullable int[] under, SkinTexels.Samples far,
                                     int farHeight, double farSampleSize, Runnable wanted) {
        return farPicture(near, picture, pictureWidth, readiness, under, far, farHeight, farSampleSize, wanted,
                FAR_MOST);
    }

    static Carried farPicture(SkinTexels.Samples near, int[] picture, int pictureWidth, @Nullable byte[] readiness,
                              @Nullable int[] under, SkinTexels.Samples far, int farHeight, double farSampleSize,
                              Runnable wanted, long most) {
        fits(near, picture, pictureWidth);
        if (readiness != null && readiness.length != picture.length) {
            throw new IllegalArgumentException("the picture's wear is not the picture's size");
        }
        if (under != null && under.length != picture.length) {
            throw new IllegalArgumentException("the picture's second layer is not the picture's size");
        }
        int[] out = new int[far.width * farHeight];
        byte[] outReadiness = readiness == null ? null : new byte[out.length];
        // without marks the paint comes off nowhere, and nothing is ever seen of what is under it
        int[] outUnder = readiness == null || under == null ? null : new int[out.length];
        if (near.count == 0 || far.count == 0) {
            return new Carried(out, outReadiness, outUnder);
        }
        int[] colours = pictureColours(near, picture, pictureWidth, new Work());
        // the near samples by the cell they lie in
        Map<Long, Cell> cells = new HashMap<>();
        long[] keys = new long[near.count];
        for (int k = 0; k < near.count; k++) {
            keys[k] = cell(near.pos(k, 0), near.pos(k, 1), near.pos(k, 2));
            cells.computeIfAbsent(keys[k], key -> new Cell()).count++;
        }
        for (int k = 0; k < near.count; k++) {
            cells.get(keys[k]).add(k, near);
        }
        int reach = (int) Math.ceil(FAR_REACH / FAR_CELL);
        double around = FAR_AROUND * farSampleSize;
        Ring ring = new Ring(most, wanted);
        for (int k = 0; k < far.count; k++) {
            wanted.run();
            double x = far.pos(k, 0);
            double y = far.pos(k, 1);
            double z = far.pos(k, 2);
            int cx = (int) Math.floor(x / FAR_CELL);
            int cy = (int) Math.floor(y / FAR_CELL);
            int cz = (int) Math.floor(z / FAR_CELL);
            int best = -1;
            double bestD = FAR_REACH * FAR_REACH;
            // the closest in its own cell: which of the others there is no need to weigh goes by it
            Cell its = cells.get(cellKey(cx, cy, cz));
            ring.looked(its);
            int own = -1;
            double ownD = bestD;
            for (int run = 0; its != null && run < its.runs(); run++) {
                if (its.apart(run, x, y, z) > ownD) {
                    continue;
                }
                ring.weighed();
                for (int e = its.start(run); e < its.start(run + 1); e++) {
                    double d = farDistance(near, colours, its.at[e], far, k, x, y, z);
                    if (d < ownD) {
                        ownD = d;
                        own = its.at[e];
                    }
                }
            }
            // the cells next to it first; further ones only when nothing that close was found (whatever lies outside
            // r cells is more than r cells away)
            for (int r = 1; r <= reach && (best < 0
                    || bestD > (r - 1) * FAR_CELL * (r - 1) * FAR_CELL); r++) {
                for (int i = -r; i <= r; i++) {
                    for (int j = -r; j <= r; j++) {
                        for (int l = -r; l <= r; l++) {
                            if (r > 1 && Math.abs(i) < r && Math.abs(j) < r && Math.abs(l) < r) {
                                continue;   // looked at already
                            }
                            if (i == 0 && j == 0 && l == 0) {
                                // only now: of two as close, the first come to is taken
                                if (ownD < bestD) {
                                    bestD = ownD;
                                    best = own;
                                }
                                continue;
                            }
                            Cell cell = cells.get(cellKey(cx + i, cy + j, cz + l));
                            ring.looked(cell);
                            for (int run = 0; cell != null && run < cell.runs(); run++) {
                                if (cell.apart(run, x, y, z) > Math.min(bestD, ownD)) {
                                    continue;
                                }
                                ring.weighed();
                                for (int e = cell.start(run); e < cell.start(run + 1); e++) {
                                    double d = farDistance(near, colours, cell.at[e], far, k, x, y, z);
                                    if (d < bestD) {
                                        bestD = d;
                                        best = cell.at[e];
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (best < 0) {
                continue;
            }
            if (colours[best] >>> 24 != 0) {
                best = commonest(near, colours, cells, far, k, best, around, ring);
            }
            out[far.at[k]] = colours[best];
            if (outReadiness != null && colours[best] >>> 24 != 0) {
                int at = pictureIndex(pictureWidth, near.width,
                        underPaint(near, picture, pictureWidth, best) ? near.from[best] : near.at[best]);
                outReadiness[far.at[k]] = readiness[at];
                if (outUnder != null) {
                    outUnder[far.at[k]] = under[at];
                }
            }
        }
        return new Carried(out, outReadiness, outUnder);
    }

    /**
     * Where a picture's paint comes off, and what shows there.
     *
     * @param readiness as {@link Carried#readiness}; null when nowhere
     * @param under     as {@link Carried#under}; null when only the gun does
     */
    public record Worn(@Nullable byte[] readiness, @Nullable int[] under) {
    }

    /**
     * Marks made for a texture drawn up finely, for the same texture drawn up less: each coarser place takes the
     * strongest mark of the finer ones in it, and what is under the paint from where that mark is. Of marks as strong
     * the first with a second layer is taken, or the first.
     *
     * @param marks a byte for each place, {@code width} wide
     * @param under the second layer at each place, alpha 0 where there is none; or null
     * @param step  how many times coarser, a whole number of times
     * @return the same for each coarser place, without marks when there are none
     */
    public static Worn coarser(@Nullable byte[] marks, @Nullable int[] under, int width, int step) {
        if (marks == null || step == 1) {
            return new Worn(marks, marks == null ? null : under);
        }
        if (under != null && under.length != marks.length) {
            throw new IllegalArgumentException("a second layer and its marks are not of one size");
        }
        if (step < 1 || width % step != 0 || marks.length % width != 0 || (marks.length / width) % step != 0) {
            throw new IllegalArgumentException("marks " + width + " wide are not " + step + " times a texture");
        }
        int w = width / step;
        byte[] out = new byte[w * (marks.length / width / step)];
        int[] outUnder = under == null ? null : new int[out.length];
        for (int i = 0; i < marks.length; i++) {
            int at = (i / width / step) * w + (i % width) / step;
            int mark = marks[i] & 0xFF;
            int most = out[at] & 0xFF;
            if (mark > most) {
                out[at] = marks[i];
                if (under != null) {
                    outUnder[at] = under[i];
                }
            } else if (under != null && mark != 0 && mark == most && outUnder[at] >>> 24 == 0) {
                outUnder[at] = under[i];
            }
        }
        return new Worn(out, outUnder);
    }

    /**
     * How far, squared, a near sample counts as being from a far one: further when its face is turned another way, and
     * when nothing is painted there.
     */
    private static double farDistance(SkinTexels.Samples near, int[] colours, int m, SkinTexels.Samples far, int k,
                                      double x, double y, double z) {
        double dx = near.pos(m, 0) - x;
        double dy = near.pos(m, 1) - y;
        double dz = near.pos(m, 2) - z;
        boolean alike = near.axis[m] == far.axis[k] && near.turned[m] == far.turned[k];
        return dx * dx + dy * dy + dz * dz + (alike ? 0 : FAR_TURNED) + (colours[m] >>> 24 == 0 ? FAR_BARE : 0);
    }

    /**
     * The near samples of one cell in the order they come in, which is by row of the texture: so a run of them one
     * after another lies close together, and one box about it tells whether there is any need to weigh them.
     */
    private static final class Cell {
        static final int RUN = 64;
        int count;
        int[] at;
        /** Of each run: the least x, y and z, then the most. */
        private double[] boxes;
        private int added;

        /** Called {@link #count} times, which is final by then. */
        void add(int sample, SkinTexels.Samples near) {
            if (at == null) {
                at = new int[count];
                boxes = new double[runs() * 6];
            }
            int box = added / RUN * 6;
            for (int axis = 0; axis < 3; axis++) {
                double p = near.pos(sample, axis);
                boolean first = added % RUN == 0;
                boxes[box + axis] = first ? p : Math.min(boxes[box + axis], p);
                boxes[box + 3 + axis] = first ? p : Math.max(boxes[box + 3 + axis], p);
            }
            at[added++] = sample;
        }

        int runs() {
            return (count + RUN - 1) / RUN;
        }

        int start(int run) {
            return Math.min(run * RUN, count);
        }

        /**
         * How far, squared, the box about that run is from a place: worked out as the distance to a sample is, step by
         * step from numbers no larger, so that rounding never makes it more than that of any in the run.
         */
        double apart(int run, double x, double y, double z) {
            double dx = out(run * 6, x);
            double dy = out(run * 6 + 1, y);
            double dz = out(run * 6 + 2, z);
            return dx * dx + dy * dy + dz * dz;
        }

        private double out(int box, double at) {
            return Math.max(0, Math.max(boxes[box] - at, at - boxes[box + 3]));
        }
    }

    /**
     * Of the painted near samples about as close to a far one as the closest ({@code best}), within {@code around}
     * of its distance and turned as it is, the closest of those in the paint most of them are in. Colours within
     * {@link #FAR_ALIKE} of one another count as one paint, so a paint that is shaded is not outvoted, shade by shade,
     * by a flat one that covers less.
     */
    private static int commonest(SkinTexels.Samples near, int[] colours, Map<Long, Cell> cells,
                                 SkinTexels.Samples far, int k, int best, double around, Ring ring) {
        double x = far.pos(k, 0);
        double y = far.pos(k, 1);
        double z = far.pos(k, 2);
        boolean bestAlike = near.axis[best] == far.axis[k] && near.turned[best] == far.turned[k];
        double dx = near.pos(best, 0) - x;
        double dy = near.pos(best, 1) - y;
        double dz = near.pos(best, 2) - z;
        double limit = Math.sqrt(dx * dx + dy * dy + dz * dz) + around;
        double limit2 = limit * limit;
        int r = (int) Math.ceil(limit / FAR_CELL);
        int cx = (int) Math.floor(x / FAR_CELL);
        int cy = (int) Math.floor(y / FAR_CELL);
        int cz = (int) Math.floor(z / FAR_CELL);
        ring.count = 0;
        for (int i = -r; i <= r; i++) {
            for (int j = -r; j <= r; j++) {
                for (int l = -r; l <= r; l++) {
                    Cell cell = cells.get(cellKey(cx + i, cy + j, cz + l));
                    ring.looked(cell);
                    for (int run = 0; cell != null && run < cell.runs(); run++) {
                        if (cell.apart(run, x, y, z) > limit2) {
                            continue;
                        }
                        ring.weighed();
                        for (int e = cell.start(run); e < cell.start(run + 1); e++) {
                            int m = cell.at[e];
                            if (colours[m] >>> 24 == 0 || near.hidden[m]
                                    || (near.axis[m] == far.axis[k] && near.turned[m] == far.turned[k]) != bestAlike) {
                                continue;
                            }
                            double ex = near.pos(m, 0) - x;
                            double ey = near.pos(m, 1) - y;
                            double ez = near.pos(m, 2) - z;
                            double d = ex * ex + ey * ey + ez * ez;
                            if (d <= limit2) {
                                ring.add(m, d);
                            }
                        }
                    }
                }
            }
        }
        AlikeColours paints = ring.paints;
        paints.clear();
        for (int a = 0; a < ring.count; a++) {
            ring.paint[a] = paints.add(colours[ring.at[a]]);
        }
        ring.take(paints.takes());
        paints.weigh();
        // the sample with the most others in its paint stands for that paint; of two with as many, the closer
        int centre = -1;
        int most = 0;
        for (int a = 0; a < ring.count; a++) {
            int with = paints.alike(ring.paint[a]);
            if (with > most || (with == most && ring.far[a] < ring.far[centre])) {
                most = with;
                centre = a;
            }
        }
        if (centre < 0) {
            return best;
        }
        int pick = centre;
        for (int a = 0; a < ring.count; a++) {
            if (ring.far[a] < ring.far[pick] && alike(colours[ring.at[centre]], colours[ring.at[a]])) {
                pick = a;
            }
        }
        return ring.at[pick];
    }

    private static boolean alike(int a, int b) {
        return Math.abs((a >> 16 & 0xFF) - (b >> 16 & 0xFF)) <= FAR_ALIKE
                && Math.abs((a >> 8 & 0xFF) - (b >> 8 & 0xFF)) <= FAR_ALIKE
                && Math.abs((a & 0xFF) - (b & 0xFF)) <= FAR_ALIKE;
    }

    /**
     * The near samples weighed for one far sample, and how far, squared, each is from it; and what carrying the whole
     * picture may take still.
     */
    private static final class Ring {
        int[] at = new int[64];
        double[] far = new double[64];
        /** The number of each one's colour among the different ones ({@link #paints}). */
        int[] paint = new int[64];
        final AlikeColours paints = new AlikeColours(FAR_ALIKE);
        int count;
        private long left;
        private final Runnable wanted;
        /** What may be taken before it is asked again. */
        private long unasked = FAR_ASKED;

        Ring(long most, Runnable wanted) {
            left = most;
            this.wanted = wanted;
        }

        /** A cell was looked for, and its runs of samples, when it has any, are gone through. */
        void looked(@Nullable Cell cell) {
            take(FAR_CELL_TAKES + (cell == null ? 0 : (long) cell.runs() * FAR_RUN_TAKES));
        }

        /** The samples of a run are each held against the far one. */
        void weighed() {
            take(FAR_WEIGHED_TAKES);
        }

        void take(long more) {
            unasked -= more;
            if (unasked < 0) {
                // one far sample alone may take minutes
                unasked = FAR_ASKED;
                wanted.run();
            }
            left -= more;
            if (left < 0) {
                throw new TooThick();
            }
        }

        void add(int sample, double distance) {
            if (count == at.length) {
                at = Arrays.copyOf(at, count * 2);
                far = Arrays.copyOf(far, count * 2);
                paint = new int[count * 2];
            }
            at[count] = sample;
            far[count++] = distance;
        }
    }

    private static long cell(double x, double y, double z) {
        return cellKey((int) Math.floor(x / FAR_CELL), (int) Math.floor(y / FAR_CELL), (int) Math.floor(z / FAR_CELL));
    }

    private static long cellKey(int i, int j, int l) {
        return ((long) (i & 0x1FFFFF) << 42) | ((long) (j & 0x1FFFFF) << 21) | (l & 0x1FFFFF);
    }

    /**
     * Paints the prepared samples into {@code out} (the gun's texture drawn up n times, ARGB), still ({@code frame} null)
     * or at a frame.
     */
    public static void paint(Prepared p, int[] tile, int size, Frame frame, int[] out) {
        paint(p, tile, size, frame, 0, out);
    }

    /**
     * The same with a picture's paint lit so far: each texel that looks otherwise lit is between its painted colour
     * and its lit one.
     *
     * @param lit 0 for the paint as painted to 1 for all of its lit colours
     */
    public static void paint(Prepared p, int[] tile, int size, Frame frame, double lit, int[] out) {
        paint(p, tile, size, frame, lit, null, out);
    }

    /**
     * The same with a picture's tiles at a frame each: each texel that takes one takes its colour there, darkened by
     * its mark, and keeps its painted alpha. A tile without a frame (or all of them, with {@code tilings} null) shows
     * as painted.
     */
    public static void paint(Prepared p, int[] tile, int size, Frame frame, double lit,
                             @Nullable TilingFrames.Frame[] tilings, int[] out) {
        double[] rgb = new double[3];
        for (int k = 0; k < p.n; k++) {
            paintOne(p, k, tile, size, frame, lit, tilings, rgb, out);
        }
    }

    /**
     * The same for some of the prepared samples only, those {@code only} lists ({@link TilingMotion#texels}): the rest
     * of {@code out} is left as it is.
     */
    public static void paint(Prepared p, int[] tile, int size, Frame frame, double lit,
                             @Nullable TilingFrames.Frame[] tilings, int[] only, int[] out) {
        double[] rgb = new double[3];
        for (int k : only) {
            paintOne(p, k, tile, size, frame, lit, tilings, rgb, out);
        }
    }

    private static void paintOne(Prepared p, int k, int[] tile, int size, Frame frame, double lit,
                                 @Nullable TilingFrames.Frame[] tilings, double[] rgb, int[] out) {
        int flow = frame == null ? 0 : frame.flow;
        if (p.hidden[k]) {
            // under its owner, facing the same way: see-through, so only the owner is drawn there and the two never
            // fight for the same place
            out[p.at[k]] = 0;
            return;
        }
        int b = p.base[k];
        int r;
        int g;
        int bl;
        if (p.chipped[k]) {
            r = (b >> 16) & 0xFF;
            g = (b >> 8) & 0xFF;
            bl = b & 0xFF;
        } else {
            int pc;
            if (p.colour != null) {
                pc = p.colour[k];
                int which = p.tiling == null ? 0 : p.tiling[k] & 0xFF;
                if (which != 0 && tilings != null && which <= tilings.length && tilings[which - 1] != null) {
                    int c = tilings[which - 1].at(p.tilingAt[k]);
                    // where the tile's frame is see-through the paint shows as painted
                    if (c >>> 24 != 0) {
                        pc = (pc & 0xFF000000) | TilingFrames.shaded(c, p.tilingShade[k] & 0xFF);
                    }
                }
                if (lit > 0 && p.lit != null && p.lit[k] >>> 24 != 0) {
                    pc = Picture.mix(pc, p.lit[k], lit);
                }
            } else {
                int i = p.i[k];
                int j = p.j[k] + flow;
                for (int turn = 0; turn < p.turns; turn++) {
                    int ni = j;
                    j = -i - 1;
                    i = ni;
                }
                pc = tile[Math.floorMod(j, size) * size + Math.floorMod(i, size)];
            }
            double kk = p.shade[k];
            if (frame == null) {
                r = Math.min(255, (int) (((pc >> 16) & 0xFF) * kk));
                g = Math.min(255, (int) (((pc >> 8) & 0xFF) * kk));
                bl = Math.min(255, (int) ((pc & 0xFF) * kk));
            } else {
                rgb[0] = ((pc >> 16) & 0xFF) * kk;
                rgb[1] = ((pc >> 8) & 0xFF) * kk;
                rgb[2] = (pc & 0xFF) * kk;
                frame.apply(rgb, p.z[k]);
                r = channel(rgb[0]);
                g = channel(rgb[1]);
                bl = channel(rgb[2]);
            }
            if (p.colour != null) {
                // thin paint lets the gun's own colour through
                int a = pc >>> 24;
                if (a < 255) {
                    r = (r * a + ((b >> 16) & 0xFF) * (255 - a)) / 255;
                    g = (g * a + ((b >> 8) & 0xFF) * (255 - a)) / 255;
                    bl = (bl * a + (b & 0xFF) * (255 - a)) / 255;
                }
            }
        }
        double grime = p.grime[k];
        out[p.at[k]] = (b & 0xFF000000) | ((int) (r * grime) << 16) | ((int) (g * grime) << 8) | (int) (bl * grime);
    }

    static int channel(double v) {
        return Math.max(0, Math.min(255, (int) v));
    }

    /**
     * One effect of a moving skin, as the skin's {@code skin.json} lists it under {@code anim}: {@code flow}
     * (speed, cells a second), {@code pulse} (period, amount), {@code hue} (period, degrees), {@code sweep} (period,
     * width in model units, strength). Unused fields are 0.
     */
    public record Effect(String type, double speed, double period, double amount, double degrees, double width,
                         double strength) {
        public Effect {
            boolean ok = switch (type) {
                case "flow" -> Double.isFinite(speed);
                case "pulse" -> period > 0 && amount >= 0 && amount <= 2;
                case "hue" -> period > 0 && Math.abs(degrees) <= 180;
                case "sweep" -> period > 0 && width > 0 && strength >= 0 && strength <= 1;
                default -> false;
            };
            if (!ok) {
                throw new IllegalArgumentException("bad skin effect " + type);
            }
        }
    }

    /** A moving skin at one moment: worked out once a frame, then applied to each texel (skinalgo.Frame). */
    public static final class Frame {
        final int flow;
        final boolean pulse;
        final double pulseWeight;
        final double dim;
        final boolean hue;
        final double cos;
        final double sin;
        final boolean sweep;
        final double sweepAt;
        final double sweepWidth;
        final double sweepStrength;
        /** What an inspection adds: the whole gun brighter by this much, 0 for none. */
        final double glow;
        /** And a band of light across the gun here; NaN for none. */
        final double bandAt;

        /** How wide the band of light of an inspection is to either side, in model units, and how strong. */
        public static final double BAND_WIDTH = 3;
        public static final double BAND_STRENGTH = 0.75;

        public Frame(List<Effect> anim, double time, double zmin, double zmax) {
            this(anim, time, zmin, zmax, 0, Double.NaN);
        }

        /**
         * @param glow how much brighter the gun is for being inspected, 0 to 1
         * @param band where the light of an inspection lies along the gun, 0 at one end and 1 at the other; NaN
         *             for none
         */
        public Frame(List<Effect> anim, double time, double zmin, double zmax, double glow, double band) {
            this.glow = Math.max(0, Math.min(1, glow));
            this.bandAt = Double.isNaN(band) ? Double.NaN : zmin + band * (zmax - zmin);
            int flow = 0;
            boolean pulse = false;
            double pw = 0;
            double dim = 1;
            boolean hue = false;
            double angle = 0;
            boolean sweep = false;
            double at = 0;
            double width = 1;
            double strength = 0;
            for (Effect e : anim) {
                switch (e.type()) {
                    case "flow" -> flow += (int) Math.floor(time * e.speed());
                    case "pulse" -> {
                        double w = 0.5 + 0.5 * StrictMath.sin(2 * Math.PI * time / e.period());
                        pulse = true;
                        pw = e.amount() * w;
                        dim = 0.85 + 0.15 * w;
                    }
                    case "hue" -> {
                        hue = true;
                        angle = e.degrees() * StrictMath.sin(2 * Math.PI * time / e.period()) * Math.PI / 180;
                    }
                    case "sweep" -> {
                        sweep = true;
                        width = e.width();
                        double span = zmax - zmin + 2 * width;
                        double cycles = time / e.period();
                        at = zmin - width + span * (cycles - Math.floor(cycles));
                        strength = e.strength();
                    }
                    default -> {
                    }
                }
            }
            this.flow = flow;
            this.pulse = pulse;
            this.pulseWeight = pw;
            this.dim = dim;
            this.hue = hue;
            this.cos = StrictMath.cos(angle);
            this.sin = StrictMath.sin(angle);
            this.sweep = sweep;
            this.sweepAt = at;
            this.sweepWidth = width;
            this.sweepStrength = strength;
        }

        void apply(double[] c, double z) {
            double r = c[0];
            double g = c[1];
            double b = c[2];
            if (pulse) {
                double lum = Math.min(1.0, (0.299 * r + 0.587 * g + 0.114 * b) / 255);
                double hot = pulseWeight * lum * lum;
                r = r * dim + (255 - r * dim) * hot;
                g = g * dim + (255 - g * dim) * hot;
                b = b * dim + (255 - b * dim) * hot;
            }
            if (hue) {
                double y = 0.299 * r + 0.587 * g + 0.114 * b;
                double i = 0.596 * r - 0.274 * g - 0.322 * b;
                double q = 0.211 * r - 0.523 * g + 0.312 * b;
                double i2 = i * cos - q * sin;
                double q2 = i * sin + q * cos;
                r = y + 0.956 * i2 + 0.621 * q2;
                g = y - 0.272 * i2 - 0.647 * q2;
                b = y - 1.106 * i2 + 1.703 * q2;
            }
            if (sweep) {
                double d = Math.abs(z - sweepAt) / sweepWidth;
                if (d < 1) {
                    double f = sweepStrength * (1 - d);
                    r = r + (255 - r) * f;
                    g = g + (255 - g) * f;
                    b = b + (255 - b) * f;
                }
            }
            if (glow > 0) {
                // as a pulse at its height: what is bright already the most
                double lum = Math.min(1.0, (0.299 * r + 0.587 * g + 0.114 * b) / 255);
                double hot = glow * lum * lum;
                r = r + (255 - r) * hot;
                g = g + (255 - g) * hot;
                b = b + (255 - b) * hot;
            }
            if (!Double.isNaN(bandAt)) {
                double d = Math.abs(z - bandAt) / BAND_WIDTH;
                if (d < 1) {
                    double f = BAND_STRENGTH * (1 - d);
                    r = r + (255 - r) * f;
                    g = g + (255 - g) * f;
                    b = b + (255 - b) * f;
                }
            }
            c[0] = r;
            c[1] = g;
            c[2] = b;
        }
    }
}
