package io.github.ryukadev.taczspray.region;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;

/**
 * Finds the face of a model closest to a point, as {@link LodMap} asks for each point of a far model: the {@code argmin}
 * of the squared distance from the point to each face's rectangle, the first of equals. Every distance compared is the
 * one the shipped regions' generator computed, operation for operation; what is spared is computing those that cannot
 * be the smallest.
 *
 * <p>The faces, in their own order (which follows the model's cubes, so neighbours in it are mostly neighbours in
 * space), are the leaves of a binary tree, {@link #LEAF} to a leaf; each node has the box around its faces. A node is
 * passed over when the squared distance from the point to its box is more than the smallest distance found.
 *
 * <p>That bound holds for the computed distances, not only for the exact ones, with no margin. Rounding keeps order: when
 * {@code x <= y}, the rounded {@code x + t} is at most the rounded {@code y + t}, and so for a product with a number
 * not negative and for a square. The computed point of a face, {@code (v1 + a ea) + b eb} with {@code a} and {@code b}
 * in [0, 1], is so between the same sums taken with the least and the greatest of {@code 0} and {@code ea}, and of
 * {@code 0} and {@code eb}: the box. The computed difference to the point asked for is then at least that to the box's
 * side, and squaring and adding up in the same order keeps it so.
 *
 * <p>It takes numbers that stay finite in every step ({@link #RANGE}). With any other face or point every face is looked
 * at in turn, as the generator did, whose {@code argmin} takes the first distance that is not a number.
 *
 * <p>One user at a time.
 */
final class NearestFace {
    /** Coordinates and edges within this: no step of a distance overflows, so every distance is a finite number. */
    private static final double RANGE = 0x1.0p250;
    /** The floor under an edge's squared length. */
    private static final double MIN_EDGE2 = 1e-9;
    /** The faces in a leaf. */
    private static final int LEAF = 4;
    /** The faces laid out between two checkpoints, in a model of more. */
    static final int PIECE = 8192;
    /** A face in {@link #face}: corner 1, ea, eb, their squared lengths. */
    private static final int FACE = 11;
    /** A node in {@link #box}: its lower corner, its upper corner. */
    private static final int BOX = 6;

    private final int count;
    private final double[] face;
    /** Every number of the faces is within {@link #RANGE}. */
    private final boolean tame;
    /** The node of the first leaf; node 1 is the root, a node n's halves are 2n and 2n + 1. */
    private final int leaves;
    private final double[] box;
    /** The halves still to be looked at, the last first, each with the bound it was put off with. */
    private final int[] later;
    private final double[] laterBound;

    /** @param work told to pause as the faces are laid out, when there are many; nothing is counted */
    NearestFace(List<Face> faces, RegionWork work) {
        count = faces.size();
        face = new double[count * FACE];
        int n = 1;
        int depth = 1;
        while (n * LEAF < count) {
            n *= 2;
            depth++;
        }
        leaves = n;
        later = new int[depth];
        laterBound = new double[depth];
        box = new double[2 * leaves * BOX];
        for (int i = 0; i < box.length; i += BOX) {
            // nothing in it: infinitely far, and no part of a box around it
            Arrays.fill(box, i, i + 3, Double.POSITIVE_INFINITY);
            Arrays.fill(box, i + 3, i + BOX, Double.NEGATIVE_INFINITY);
        }
        boolean within = true;
        for (int j = 0; j < count; j++) {
            if (count > PIECE && j % PIECE == 0) {
                work.pause();
            }
            Face g = faces.get(j);
            int f = j * FACE;
            int b = (leaves + j / LEAF) * BOX;
            for (int k = 0; k < 3; k++) {
                double v = g.v()[1][k];
                double ea = g.ea()[k];
                double eb = g.eb()[k];
                within &= Math.abs(v) < RANGE && Math.abs(ea) < RANGE && Math.abs(eb) < RANGE;
                face[f + k] = v;
                face[f + 3 + k] = ea;
                face[f + 6 + k] = eb;
                // summed as a point of the face is
                box[b + k] = Math.min(box[b + k], (v + Math.min(0, ea)) + Math.min(0, eb));
                box[b + 3 + k] = Math.max(box[b + 3 + k], (v + Math.max(0, ea)) + Math.max(0, eb));
            }
            face[f + 9] = atLeast(MIN_EDGE2, Blas.dot3(g.ea(), g.ea()));
            face[f + 10] = atLeast(MIN_EDGE2, Blas.dot3(g.eb(), g.eb()));
        }
        tame = within;
        for (int node = leaves - 1; node >= 1; node--) {
            int b = node * BOX;
            int l = 2 * b;
            int r = l + BOX;
            for (int k = 0; k < 3; k++) {
                box[b + k] = Math.min(box[l + k], box[r + k]);
                box[b + 3 + k] = Math.max(box[l + 3 + k], box[r + 3 + k]);
            }
        }
    }

    /**
     * @param c     the point
     * @param only  the faces to look among, at least one; null for all
     * @param guess a face likely to be close (the last point's), looked at first: changes how soon it is found, never
     *              which; any number when there is none
     * @return the place in the list of the closest face
     */
    int find(double[] c, @Nullable boolean[] only, int guess) {
        double c0 = c[0];
        double c1 = c[1];
        double c2 = c[2];
        if (!(tame && Math.abs(c0) < RANGE && Math.abs(c1) < RANGE && Math.abs(c2) < RANGE)) {
            return first(c0, c1, c2, only);
        }
        int best = -1;
        double least = Double.POSITIVE_INFINITY;
        if (guess >= 0 && guess < count && (only == null || only[guess])) {
            best = guess;
            least = distance(guess, c0, c1, c2);
        }
        int put = 0;
        int node = 1;
        double bound = bound(node, c0, c1, c2);
        while (true) {
            // a box as far as the closest so far is looked into: an earlier face as close wins
            if (bound <= least) {
                if (node < leaves) {
                    int l = 2 * node;
                    int r = l + 1;
                    double lb = bound(l, c0, c1, c2);
                    double rb = bound(r, c0, c1, c2);
                    boolean left = lb <= rb;
                    later[put] = left ? r : l;
                    laterBound[put++] = left ? rb : lb;
                    node = left ? l : r;
                    bound = left ? lb : rb;
                    continue;
                }
                int from = (node - leaves) * LEAF;
                int to = Math.min(count, from + LEAF);
                for (int j = from; j < to; j++) {
                    if (only != null && !only[j]) {
                        continue;
                    }
                    double d = distance(j, c0, c1, c2);
                    if (d < least || d == least && j < best) {
                        best = j;
                        least = d;
                    }
                }
            }
            if (put == 0) {
                return best;
            }
            node = later[--put];
            bound = laterBound[put];
        }
    }

    /** Every face in turn: numpy's {@code argmin}, the first distance that is not a number, else the first of the least. */
    private int first(double c0, double c1, double c2, @Nullable boolean[] only) {
        int best = -1;
        double least = 0;
        for (int j = 0; j < count; j++) {
            // a face left out counts as infinitely far
            double d = only != null && !only[j] ? Double.POSITIVE_INFINITY : distance(j, c0, c1, c2);
            if (best < 0 || (!Double.isNaN(least) && (Double.isNaN(d) || d < least))) {
                best = j;
                least = d;
            }
        }
        return best;
    }

    /** The squared distance from the point to a face's rectangle. */
    private double distance(int j, double c0, double c1, double c2) {
        double[] f = face;
        int at = j * FACE;
        double v0 = f[at];
        double v1 = f[at + 1];
        double v2 = f[at + 2];
        double ea0 = f[at + 3];
        double ea1 = f[at + 4];
        double ea2 = f[at + 5];
        double eb0 = f[at + 6];
        double eb1 = f[at + 7];
        double eb2 = f[at + 8];
        double d0 = c0 - v0;
        double d1 = c1 - v1;
        double d2 = c2 - v2;
        double a = clip01((((d0 * ea0) + d1 * ea1) + d2 * ea2) / f[at + 9]);
        double b = clip01((((d0 * eb0) + d1 * eb1) + d2 * eb2) / f[at + 10]);
        double e0 = c0 - ((v0 + a * ea0) + b * eb0);
        double e1 = c1 - ((v1 + a * ea1) + b * eb1);
        double e2 = c2 - ((v2 + a * ea2) + b * eb2);
        return ((e0 * e0) + e1 * e1) + e2 * e2;
    }

    /** The squared distance from the point to a node's box, added up as {@link #distance} is: at most any in it. */
    private double bound(int node, double c0, double c1, double c2) {
        double[] b = box;
        int at = node * BOX;
        double g0 = outside(c0, b[at], b[at + 3]);
        double g1 = outside(c1, b[at + 1], b[at + 4]);
        double g2 = outside(c2, b[at + 2], b[at + 5]);
        return ((g0 * g0) + g1 * g1) + g2 * g2;
    }

    /** How far {@code x} is from {@code [lo, hi]}: 0 within it. */
    private static double outside(double x, double lo, double hi) {
        double below = lo - x;
        double above = x - hi;
        return below > 0 ? below : above > 0 ? above : 0;
    }

    /** numpy's {@code maximum(floor, x)} with a number for the floor: NaN stays NaN. */
    private static double atLeast(double floor, double x) {
        return Double.isNaN(x) || x > floor ? x : floor;
    }

    /** numpy's {@code clip(t, 0, 1)}: NaN stays NaN. */
    private static double clip01(double t) {
        return t < 0 ? 0.0 : t > 1 ? 1.0 : t;
    }
}
