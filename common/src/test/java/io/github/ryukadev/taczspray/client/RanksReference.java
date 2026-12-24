package io.github.ryukadev.taczspray.client;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * {@link SkinAlgo#wearRanks} as it was before the ranks came from thresholds and the scratches' cells from an open
 * table, kept word for word to check the new one against: it must give the same ranks and grime to the bit.
 */
final class RanksReference {
    private RanksReference() {
    }

    static int[] plane(int axis) {
        return switch (axis) {
            case 0 -> new int[]{1, 2};
            case 1 -> new int[]{0, 2};
            default -> new int[]{0, 1};
        };
    }

    static final class Scratches {
        private final int skin;
        private final int wearNo;
        private final double width;
        final double[] offset = new double[3];
        private final Map<Long, double[][]> cache = new HashMap<>();

        Scratches(int skin, int wearNo, double width) {
            this.skin = skin;
            this.wearNo = wearNo;
            this.width = width;
            if (wearNo != 0) {
                for (int k = 0; k < 3; k++) {
                    offset[k] = SkinAlgo.unit(SkinAlgo.h32(skin, SkinAlgo.TAG_OFFSET, wearNo, k)) * 64;
                }
            }
        }

        private double[][] cell(int axis, int i, int j, Double along) {
            long key = (((long) axis << 62) | (((long) i & 0x7FFFFFFFL) << 31) | ((long) j & 0x7FFFFFFFL))
                    * 0x9E3779B97F4A7C15L;
            double[][] lines = cache.get(key);
            if (lines == null) {
                int base = SkinAlgo.h32(skin, SkinAlgo.TAG_CELL, wearNo, axis, i, j);
                int count = new int[]{0, 1, 1, 2}[base & 3];
                lines = new double[count][];
                for (int k = 0; k < count; k++) {
                    double cx = (i + SkinAlgo.unit(SkinAlgo.h32(base, k, 0))) * SkinAlgo.CELL;
                    double cy = (j + SkinAlgo.unit(SkinAlgo.h32(base, k, 1))) * SkinAlgo.CELL;
                    double ang = along != null && SkinAlgo.unit(SkinAlgo.h32(base, k, 2)) < 0.6
                            ? along + (SkinAlgo.unit(SkinAlgo.h32(base, k, 3)) * 0.7 - 0.35)
                            : SkinAlgo.unit(SkinAlgo.h32(base, k, 3)) * Math.PI;
                    double half = 0.15 + SkinAlgo.unit(SkinAlgo.h32(base, k, 4)) * 0.55;
                    double dx = StrictMath.cos(ang) * half, dy = StrictMath.sin(ang) * half;
                    lines[k] = new double[]{cx - dx, cy - dy, cx + dx, cy + dy, SkinAlgo.unit(SkinAlgo.h32(base, k, 5))};
                }
                cache.put(key, lines);
            }
            return lines;
        }

        double order(double qx, double qy, double qz, int axis) {
            int[] ab = plane(axis);
            double[] q = {qx, qy, qz};
            double x = q[ab[0]], y = q[ab[1]];
            Double along = ab[0] == 2 ? Double.valueOf(0.0) : ab[1] == 2 ? Double.valueOf(Math.PI / 2) : null;
            int ci = (int) Math.floor(x / SkinAlgo.CELL), cj = (int) Math.floor(y / SkinAlgo.CELL);
            double best = -1;
            for (int i = ci - 1; i <= ci + 1; i++) {
                for (int j = cj - 1; j <= cj + 1; j++) {
                    for (double[] l : cell(axis, i, j, along)) {
                        double vx = l[2] - l[0], vy = l[3] - l[1];
                        double u = Math.max(0.0, Math.min(1.0, ((x - l[0]) * vx + (y - l[1]) * vy) / (vx * vx + vy * vy)));
                        double ex = x - l[0] - u * vx, ey = y - l[1] - u * vy;
                        if (Math.sqrt(ex * ex + ey * ey) <= width / 2 && (best < 0 || l[4] < best)) {
                            best = l[4];
                        }
                    }
                }
            }
            return best;
        }
    }

    static double noise(int seed, double x, double y, double z, double cell) {
        double g0 = x / cell, g1 = y / cell, g2 = z / cell;
        double i0 = Math.floor(g0), i1 = Math.floor(g1), i2 = Math.floor(g2);
        double f0 = g0 - i0, f1 = g1 - i1, f2 = g2 - i2;
        f0 = f0 * f0 * (3 - 2 * f0);
        f1 = f1 * f1 * (3 - 2 * f1);
        f2 = f2 * f2 * (3 - 2 * f2);
        int a = (int) i0, b = (int) i1, c = (int) i2;
        double total = 0.0;
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = 0; dz <= 1; dz++) {
                    double w = (dx == 1 ? f0 : 1 - f0) * (dy == 1 ? f1 : 1 - f1) * (dz == 1 ? f2 : 1 - f2);
                    total += w * SkinAlgo.unit(SkinAlgo.h32(seed, a + dx, b + dy, c + dz));
                }
            }
        }
        return total;
    }

    static int[][] wearRanks(SkinTexels.Samples t, double sampleSize, int skin, int wearNo) {
        Scratches scratches = new Scratches(skin, wearNo, Math.max(0.06, sampleSize));
        int seed = SkinAlgo.h32(skin, SkinAlgo.TAG_GRIME, wearNo);
        int n = t.count;
        double[] raw = new double[n];
        int[] dirt = new int[n];
        for (int k = 0; k < n; k++) {
            double e = t.exposure[k] / 255.0;
            double qx = t.pos(k, 0) + scratches.offset[0];
            double qy = t.pos(k, 1) + scratches.offset[1];
            double qz = t.pos(k, 2) + scratches.offset[2];
            double o = scratches.order(qx, qy, qz, t.axis[k]);
            if (o >= 0) {
                raw[k] = 2 + (1 - o) * (0.4 + 0.6 * e);
            } else {
                raw[k] = 0.6 * e + 0.4 * (0.6 * noise(seed, qx, qy, qz, 1.5)
                        + 0.4 * noise(seed, qx, qy, qz, 0.5));
            }
            dirt[k] = (int) (255 * noise(seed, qx + 100, qy + 100, qz + 100, 3.0) * (1 - 0.6 * e));
        }
        return new int[][]{ranks(raw, t.standing), dirt};
    }

    /** The rank step alone, as it was: each value's place among the first {@code standing}, by binary search. */
    static int[] ranks(double[] raw, int standing) {
        int n = raw.length;
        double[] ordered = Arrays.copyOf(raw, standing);
        Arrays.sort(ordered);
        int span = Math.max(1, standing - 1);
        int[] ranks = new int[n];
        for (int k = 0; k < n; k++) {
            ranks[k] = (int) Math.min(255, 255.0 * lowerBound(ordered, raw[k]) / span);
        }
        return ranks;
    }

    private static int lowerBound(double[] sorted, double v) {
        int lo = 0, hi = sorted.length;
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
}
