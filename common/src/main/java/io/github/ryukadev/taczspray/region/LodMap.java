package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which faces of a gun's far model a region paints, carried over from the near model by place (once the Python
 * generator's {@code regions.lod_paint}): the far model's bones are named otherwise and lie elsewhere, so no bone is
 * chosen on it.
 * The two models' visible faces are laid over each other by their bounding boxes; on each far face 5 by 5 points look
 * for the nearest near face (by the distance from the point to its rectangle), and the face is painted when at least
 * half of them land on painted faces. Every number as the generator computed it.
 */
public final class LodMap {
    /** The points on a far face: (i + 0.5) / 5 along each edge. */
    private static final int GRID = 5;
    /** The floor under a bounding box's side and a face edge's squared length. */
    private static final double MIN_SIDE = 1e-6;
    private static final double MIN_EDGE2 = 1e-9;

    private LodMap() {
    }

    /**
     * @param near   the near model's geometry
     * @param far    the far model's geometry
     * @param region the region on the near model
     * @param fit    how the two are laid over each other ({@link GunSpec#lodFit}); null for the bounding boxes
     * @return the far faces to paint, as their places in {@link ModelFaces#load}'s list of the far model (what
     * {@link PaintRegion.Selection#faces} takes)
     * @throws BadModelException when a bone named is not in the near model, or either model shows no face
     */
    public static Set<Integer> map(JsonObject near, JsonObject far, GunSpec.Region region,
                                   @Nullable GunSpec.LodFit fit) {
        return map(near, far, region, fit, RegionWork.unpaused());
    }

    /** {@link #map(JsonObject, JsonObject, GunSpec.Region, GunSpec.LodFit)}, counted as work. */
    public static Set<Integer> map(JsonObject near, JsonObject far, GunSpec.Region region,
                                   @Nullable GunSpec.LodFit fit, RegionWork work) {
        Set<String> chosen = GunSpec.paintedBones(near, region);
        List<Face> main = visible(near, ModelFaces.load(near, work));
        List<Face> lod = ModelFaces.load(far, work);
        Set<String> hide = unseen(far);
        List<Face> shown = new ArrayList<>();
        for (Face f : lod) {
            if (!hide.contains(f.bone())) {
                shown.add(f);
            }
        }
        if (main.isEmpty() || shown.isEmpty()) {
            throw new BadModelException((main.isEmpty() ? "the model" : "the far model") + " shows no face");
        }
        double[] loM = new double[3];
        double[] hiM = new double[3];
        double[] loL = new double[3];
        double[] hiL = new double[3];
        bounds(main, loM, hiM);
        bounds(shown, loL, hiL);
        double[] scale = new double[3];
        for (int k = 0; k < 3; k++) {
            scale[k] = (hiM[k] - loM[k]) / maximum(MIN_SIDE, hiL[k] - loL[k]);
        }
        if (fit != null && fit.sameSpace()) {
            scale = new double[]{1.0, 1.0, 1.0};
            loM = new double[3];
            loL = new double[3];
        }
        Double facing = fit == null ? null : fit.facing();

        int m = main.size();
        double[] la2 = new double[m];
        double[] lb2 = new double[m];
        boolean[] painted = new boolean[m];
        for (int j = 0; j < m; j++) {
            Face g = main.get(j);
            la2[j] = maximum(MIN_EDGE2, Blas.dot3(g.ea(), g.ea()));
            lb2[j] = maximum(MIN_EDGE2, Blas.dot3(g.eb(), g.eb()));
            painted[j] = chosen.contains(g.bone());
        }
        double[] grid = new double[GRID];
        for (int i = 0; i < GRID; i++) {
            grid[i] = (i + 0.5) / GRID;
        }
        // every shown far face's points against every near face, refused before it starts when it would take too much
        work.expect(RegionWork.Kind.LOD, (long) shown.size() * (GRID * GRID + (facing == null ? 0 : 1)) * m);
        boolean[] toward = facing == null ? null : new boolean[m];
        Set<Integer> out = new HashSet<>();
        double[] c = new double[3];
        for (int i = 0; i < lod.size(); i++) {
            Face f = lod.get(i);
            if (hide.contains(f.bone())) {
                continue;
            }
            boolean anyToward = false;
            if (toward != null) {
                work.add(RegionWork.Kind.LOD, m);
                for (int j = 0; j < m; j++) {
                    // numpy takes a single row as a plain dot product, left to right, and several as BLAS's gemv
                    double dot = m == 1 ? Blas.dot3(main.get(j).n(), f.n()) : Blas.gemv3(main.get(j).n(), f.n());
                    toward[j] = dot >= facing;
                    anyToward |= toward[j];
                }
            }
            boolean[] only = anyToward ? toward : null;
            int votes = 0;
            for (double ga : grid) {
                for (double gb : grid) {
                    work.add(RegionWork.Kind.LOD, m);
                    double[] p = f.point(ga, gb);
                    for (int k = 0; k < 3; k++) {
                        c[k] = (p[k] - loL[k]) * scale[k] + loM[k];
                    }
                    if (painted[nearest(c, main, la2, lb2, only)]) {
                        votes++;
                    }
                }
            }
            if (votes * 2 >= GRID * GRID) {
                out.add(i);
            }
        }
        return out;
    }

    /**
     * The near face closest to {@code c}: {@code argmin} of the squared distance to each face's rectangle (the first of
     * equals; a face {@code only} leaves out counts as infinitely far).
     */
    private static int nearest(double[] c, List<Face> main, double[] la2, double[] lb2, @Nullable boolean[] only) {
        int best = -1;
        double bestDist = 0;
        for (int j = 0; j < main.size(); j++) {
            double dist;
            if (only != null && !only[j]) {
                dist = Double.POSITIVE_INFINITY;   // what the distance would have been replaced by
            } else {
                Face g = main.get(j);
                double[] v1 = g.v()[1];
                double[] ea = g.ea();
                double[] eb = g.eb();
                double d0 = c[0] - v1[0];
                double d1 = c[1] - v1[1];
                double d2 = c[2] - v1[2];
                double a = clip01((((d0 * ea[0]) + d1 * ea[1]) + d2 * ea[2]) / la2[j]);
                double b = clip01((((d0 * eb[0]) + d1 * eb[1]) + d2 * eb[2]) / lb2[j]);
                double e0 = c[0] - ((v1[0] + a * ea[0]) + b * eb[0]);
                double e1 = c[1] - ((v1[1] + a * ea[1]) + b * eb[1]);
                double e2 = c[2] - ((v1[2] + a * ea[2]) + b * eb[2]);
                dist = ((e0 * e0) + e1 * e1) + e2 * e2;
            }
            // numpy's argmin: the first NaN, else the first of the smallest
            if (best < 0 || (!Double.isNaN(bestDist) && (Double.isNaN(dist) || dist < bestDist))) {
                best = j;
                bestDist = dist;
            }
        }
        return best;
    }

    /** The faces whose bones are seen as the gun stands ({@code regions.visible_faces}). */
    static List<Face> visible(JsonObject geometry, List<Face> faces) {
        Set<String> hide = unseen(geometry);
        List<Face> out = new ArrayList<>();
        for (Face f : faces) {
            if (!hide.contains(f.bone())) {
                out.add(f);
            }
        }
        return out;
    }

    /** {@code render.hidden_bones}: never seen, and seen only with an attachment. */
    private static Set<String> unseen(JsonObject geometry) {
        Set<String> out = BoneRules.hidden(geometry, BoneRules.HIDDEN);
        out.addAll(BoneRules.hidden(geometry, BoneRules.WITH_ATTACHMENT));
        return out;
    }

    /** numpy's {@code min(0)} and {@code max(0)} over every corner of the faces (NaN wins, as there). */
    private static void bounds(List<Face> faces, double[] lo, double[] hi) {
        boolean first = true;
        for (Face f : faces) {
            for (double[] v : f.v()) {
                for (int k = 0; k < 3; k++) {
                    if (first) {
                        lo[k] = v[k];
                        hi[k] = v[k];
                    } else {
                        lo[k] = npMin(lo[k], v[k]);
                        hi[k] = npMax(hi[k], v[k]);
                    }
                }
                first = false;
            }
        }
    }

    private static double npMin(double a, double b) {
        return Double.isNaN(a) || a <= b ? a : b;
    }

    private static double npMax(double a, double b) {
        return Double.isNaN(a) || a >= b ? a : b;
    }

    /** numpy's {@code maximum(floor, x)} with a number for the floor: NaN stays NaN. */
    private static double maximum(double floor, double x) {
        return Double.isNaN(x) || x > floor ? x : floor;
    }

    /** numpy's {@code clip(t, 0, 1)}: NaN stays NaN. */
    private static double clip01(double t) {
        return t < 0 ? 0.0 : t > 1 ? 1.0 : t;
    }
}
