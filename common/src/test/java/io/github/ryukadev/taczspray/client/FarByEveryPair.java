package io.github.ryukadev.taczspray.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which near sample each far one takes its colour from, worked out the plain way: every sample, and every pair. */
final class FarByEveryPair {
    private static final double CELL = 0.5;
    private static final int REACH = (int) Math.ceil(SkinAlgo.FAR_REACH / CELL);

    private FarByEveryPair() {
    }

    /** Where on the picture a near sample's colour is. */
    static int place(SkinTexels.Samples near, int[] picture, int m) {
        return near.hidden[m] && picture[near.from[m]] >>> 24 != 0 ? near.from[m] : near.at[m];
    }

    static int colour(SkinTexels.Samples near, int[] picture, int m) {
        return picture[place(near, picture, m)];
    }

    static int[] samples(SkinTexels.Samples near, int[] picture, SkinTexels.Samples far, double farSampleSize) {
        Map<List<Integer>, List<Integer>> cells = new HashMap<>();
        for (int m = 0; m < near.count; m++) {
            cells.computeIfAbsent(List.of(cell(near.pos(m, 0)), cell(near.pos(m, 1)), cell(near.pos(m, 2))),
                    c -> new ArrayList<>()).add(m);
        }
        int[] out = new int[far.count];
        for (int k = 0; k < far.count; k++) {
            int best = -1;
            double bestD = SkinAlgo.FAR_REACH * SkinAlgo.FAR_REACH;
            for (int r = 1; r <= REACH && (best < 0 || bestD > (r - 1) * CELL * (r - 1) * CELL); r++) {
                for (int m : around(cells, far, k, r, r > 1)) {
                    double d = apart(near, m, far, k) + (alike(near, m, far, k) ? 0 : 1.0)
                            + (colour(near, picture, m) >>> 24 == 0 ? 1e-6 : 0);
                    if (d < bestD) {
                        bestD = d;
                        best = m;
                    }
                }
            }
            if (best >= 0 && colour(near, picture, best) >>> 24 != 0) {
                double limit = Math.sqrt(apart(near, best, far, k)) + 1.5 * farSampleSize;
                List<Integer> ring = new ArrayList<>();
                for (int m : around(cells, far, k, (int) Math.ceil(limit / CELL), false)) {
                    if (colour(near, picture, m) >>> 24 != 0 && !near.hidden[m]
                            && alike(near, m, far, k) == alike(near, best, far, k)
                            && apart(near, m, far, k) <= limit * limit) {
                        ring.add(m);
                    }
                }
                best = commonest(near, picture, far, k, ring, best);
            }
            out[k] = best;
        }
        return out;
    }

    private static int commonest(SkinTexels.Samples near, int[] picture, SkinTexels.Samples far, int k,
                                 List<Integer> ring, int best) {
        int centre = -1;
        int most = 0;
        for (int a : ring) {
            int with = 0;
            for (int b : ring) {
                with += same(colour(near, picture, a), colour(near, picture, b)) ? 1 : 0;
            }
            if (with > most || with == most && apart(near, a, far, k) < apart(near, centre, far, k)) {
                most = with;
                centre = a;
            }
        }
        int pick = centre < 0 ? best : centre;
        for (int a : ring) {
            if (apart(near, a, far, k) < apart(near, pick, far, k)
                    && same(colour(near, picture, centre), colour(near, picture, a))) {
                pick = a;
            }
        }
        return pick;
    }

    private static boolean same(int a, int b) {
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)) > 40) {
                return false;
            }
        }
        return true;
    }

    /** The samples of the cells up to that many from the far sample's own, or of the outermost of them alone. */
    private static List<Integer> around(Map<List<Integer>, List<Integer>> cells, SkinTexels.Samples far, int k, int r,
                                        boolean outermost) {
        List<Integer> out = new ArrayList<>();
        for (int i = -r; i <= r; i++) {
            for (int j = -r; j <= r; j++) {
                for (int l = -r; l <= r; l++) {
                    if (!outermost || Math.max(Math.abs(i), Math.max(Math.abs(j), Math.abs(l))) == r) {
                        out.addAll(cells.getOrDefault(List.of(cell(far.pos(k, 0)) + i, cell(far.pos(k, 1)) + j,
                                cell(far.pos(k, 2)) + l), List.of()));
                    }
                }
            }
        }
        return out;
    }

    private static int cell(double at) {
        return (int) Math.floor(at / CELL);
    }

    private static boolean alike(SkinTexels.Samples near, int m, SkinTexels.Samples far, int k) {
        return near.axis[m] == far.axis[k] && near.turned[m] == far.turned[k];
    }

    private static double apart(SkinTexels.Samples near, int m, SkinTexels.Samples far, int k) {
        double x = near.pos(m, 0) - far.pos(k, 0);
        double y = near.pos(m, 1) - far.pos(k, 1);
        double z = near.pos(m, 2) - far.pos(k, 2);
        return x * x + y * y + z * z;
    }
}
