package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Hull3Test {
    private static String table(double[][] rows) {
        StringBuilder s = new StringBuilder();
        for (double[] r : rows) {
            for (double x : r) {
                s.append(Double.toHexString(x)).append(' ');
            }
            s.append('\n');
        }
        return s.toString();
    }

    private static double[][] box(double x0, double y0, double z0, double x1, double y1, double z1) {
        List<double[]> p = new ArrayList<>();
        for (double x : new double[]{x0, x1}) {
            for (double y : new double[]{y0, y1}) {
                for (double z : new double[]{z0, z1}) {
                    p.add(new double[]{x, y, z});
                }
            }
        }
        return p.toArray(new double[0][]);
    }

    @Test
    void boxHasSixRows() {
        double[][] planes = Hull3.of(box(0, 0, 0, 1, 2, 3)).planes();
        assertEquals("""
                -0x1.0p0 0x0.0p0 0x0.0p0 0x0.0p0\s
                0x0.0p0 -0x1.0p0 0x0.0p0 0x0.0p0\s
                0x0.0p0 0x0.0p0 -0x1.0p0 0x0.0p0\s
                0x0.0p0 0x0.0p0 0x1.0p0 -0x1.8p1\s
                0x0.0p0 0x1.0p0 0x0.0p0 -0x1.0p1\s
                0x1.0p0 0x0.0p0 0x0.0p0 -0x1.0p0\s
                """, table(planes));
    }

    /** Many points on the faces, edges and inside, and each corner many times: still the box's six planes. */
    @Test
    void pointsOnFacesAndDuplicates() {
        List<double[]> p = new ArrayList<>(Arrays.asList(box(-1, -1, -1, 1, 1, 1)));
        for (int i = -4; i <= 4; i++) {
            for (int j = -4; j <= 4; j++) {
                for (int k = -4; k <= 4; k++) {
                    p.add(new double[]{i / 4.0, j / 4.0, k / 4.0});
                }
            }
        }
        p.addAll(Arrays.asList(box(-1, -1, -1, 1, 1, 1)));
        Hull3.Result r = Hull3.of(p.toArray(new double[0][]));
        assertEquals(6, r.groups());
        assertEquals(table(Hull3.of(box(-1, -1, -1, 1, 1, 1)).planes()), table(r.planes()));
    }

    /** Merged only where exactly on one plane: a corner pushed out by 1e-13 or 1e-16 (relative) makes new facets. */
    @Test
    void nearlyFlatIsNotMerged() {
        for (double eps : new double[]{1e-13, 0x1p-52}) {
            double[][] p = box(0, 0, 0, 1, 1, 1);
            p[7] = new double[]{1 + eps, 1, 1};
            Hull3.Result r = Hull3.of(p);
            assertTrue(r.groups() > 6, "eps " + eps + ": " + r.groups() + " facets");
            assertTrue(r.nearestFold() < 1e-12, "eps " + eps + ": fold " + r.nearestFold());
        }
    }

    /** Two facets 2e-4 degrees apart stay two facets (they are not merged, though their rows may round alike). */
    @Test
    void slightAngleIsNotMerged() {
        assertEquals(6, roof(0).groups());
        assertEquals(7, roof(Math.tan(Math.toRadians(2e-4))).groups());
    }

    /** A box whose top bends down by {@code drop} (a slope) at x = 0. */
    private static Hull3.Result roof(double drop) {
        List<double[]> p = new ArrayList<>();
        for (double y : new double[]{0, 1}) {
            p.add(new double[]{-1000, y, 0});
            p.add(new double[]{0, y, 10});
            p.add(new double[]{1000, y, 20 - 1000 * drop});
            p.add(new double[]{-1000, y, -5});
            p.add(new double[]{1000, y, -5});
        }
        return Hull3.of(p.toArray(new double[0][]));
    }

    /** rint, half to even, on x * 1e4: 312.5 to 312, 937.5 to 938, -312.5 to -312. */
    @Test
    void roundsHalfToEven() {
        double[][] planes = Hull3.of(box(-0.03125, -0.09375, 0, 0.03125, 0.09375, 1)).planes();
        TreeSet<Double> offsets = new TreeSet<>();
        for (double[] q : planes) {
            offsets.add(q[3]);
        }
        assertEquals(new TreeSet<>(List.of(-1.0, -0.0938, -0.0312, 0.0)), offsets);
        double[][] shifted = Hull3.of(box(0.03125, 0, 0, 1, 1, 1)).planes();
        assertTrue(Arrays.stream(shifted).anyMatch(q -> q[0] == -1 && q[3] == 0.0312), table(shifted));
    }

    /** No -0.0 anywhere: rows that differ only in a nought's sign are one row. */
    @Test
    void noNegativeNoughts() {
        double[][] p = box(-1, -2, -3, 4, 5, 6);
        for (double[] q : p) {
            for (int k = 0; k < 3; k++) {
                q[k] = q[k] == 0 ? -0.0 : q[k];
            }
        }
        for (double[] row : Hull3.of(p).planes()) {
            for (double x : row) {
                assertNotEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(x));
            }
        }
    }

    @Test
    void orderDoesNotMatter() {
        Random rnd = new Random(7);
        for (int round = 0; round < 50; round++) {
            List<double[]> p = cloud(rnd, 5 + rnd.nextInt(60), round % 2 == 0);
            String want = table(Hull3.of(p.toArray(new double[0][])).planes());
            Collections.shuffle(p, rnd);
            assertEquals(want, table(Hull3.of(p.toArray(new double[0][])).planes()), "round " + round);
        }
    }

    /** Against a second, brute-force reading of the same rule, on clouds with many points on one plane or line. */
    @Test
    void sameAsBruteForce() {
        Random rnd = new Random(11);
        int done = 0;
        for (int round = 0; round < 400; round++) {
            List<double[]> p = cloud(rnd, 4 + rnd.nextInt(10), round % 3 != 0);
            double[][] pts = p.toArray(new double[0][]);
            String want;
            try {
                want = table(Brute.planes(pts));
            } catch (IllegalArgumentException flat) {
                assertThrows(BadModelException.class, () -> Hull3.of(pts), "round " + round);
                continue;
            }
            assertEquals(want, table(Hull3.of(pts).planes()), "round " + round);
            done++;
        }
        assertTrue(done > 300, done + " clouds with a hull");
    }

    /** Small grids (many on one plane, on one line) or doubles (rotated, so no two on a plane by chance). */
    private static List<double[]> cloud(Random rnd, int n, boolean grid) {
        List<double[]> p = new ArrayList<>();
        double a = rnd.nextDouble();
        double c = Math.cos(a);
        double s = Math.sin(a);
        for (int i = 0; i < n; i++) {
            if (grid) {
                p.add(new double[]{rnd.nextInt(3) * 0.5, rnd.nextInt(3) * 0.25, rnd.nextInt(3) - 1.0});
            } else {
                double x = rnd.nextDouble() * 4 - 2;
                double y = rnd.nextDouble() * 4 - 2;
                p.add(new double[]{c * x - s * y, s * x + c * y, rnd.nextDouble() * 4 - 2});
            }
        }
        return p;
    }

    @Test
    void refusesWhatHasNoVolume() {
        assertThrows(BadModelException.class, () -> Hull3.of(new double[][]{{0, 0, 0}, {1, 0, 0}, {0, 1, 0}}));
        assertThrows(BadModelException.class, () -> Hull3.of(new double[][]{
                {0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {1, 1, 0}, {0, 0, 0}, {0.5, 0.5, 0}}));
        assertThrows(BadModelException.class, () -> Hull3.of(new double[][]{
                {0, 0, 0}, {1, 1, 1}, {2, 2, 2}, {3, 3, 3}, {-1, -1, -1}}));
        assertThrows(BadModelException.class, () -> Hull3.of(new double[][]{
                {0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {0, 0, 0}}));
    }

    @Test
    void refusesCoordinatesOutOfRange() {
        double[][] p = box(0, 0, 0, 1, 1, 1);
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, 1e40}) {
            double[][] q = Arrays.stream(p).map(double[]::clone).toArray(double[][]::new);
            q[3][1] = bad;
            assertThrows(BadModelException.class, () -> Hull3.of(q), "coordinate " + bad);
        }
    }

    /** Tiny coordinates (rounding noise of rotations, products of two of them) are taken, not refused. */
    @Test
    void tinyCoordinatesAreTaken() {
        String want = table(Hull3.of(box(0, 0, 0, 1, 1, 1)).planes());
        for (double tiny : new double[]{1e-40, 1.5e-32, Double.MIN_VALUE, -1e-300}) {
            double[][] p = box(0, 0, 0, 1, 1, 1);
            p[0] = new double[]{tiny, 0, 0};
            assertEquals(want, table(Hull3.of(p).planes()), "coordinate " + tiny);
        }
        // a whole hull too small for the lengths of its cross products in doubles
        for (double side : new double[]{0x1p-540, 0x1p-1000, Double.MIN_VALUE}) {
            double[][] planes = Hull3.of(box(0, 0, 0, side, side, side)).planes();
            assertEquals(6, planes.length, "side " + side + ": " + table(planes));
        }
        double s = 0x1p-560;
        assertEquals(4, Hull3.of(new double[][]{{0, 0, 0}, {s, 0, 0}, {0, s, 0}, {0, 0, s}}).planes().length);
    }

    /** Many corners of one facet nearly on one line (a flat parabola): the exact lengths are not all computed. */
    @Test
    void flatParabolaFacet() {
        List<double[]> p = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            double x = i / 200.0;
            p.add(new double[]{x, 1e-12 * x * x, 0});
            p.add(new double[]{x, 1e-12 * x * x, 1});
        }
        p.add(new double[]{0.5, -1, 0.5});
        double[][] pts = p.toArray(new double[0][]);
        long start = System.nanoTime();
        Hull3.Result r = Hull3.of(pts);
        assertBehind(pts, r.planes());
        assertTrue(System.nanoTime() - start < 20_000_000_000L, "took " + (System.nanoTime() - start) / 1e9 + " s");
    }

    /**
     * Facets whose three corners are not on one line but so nearly that their cross product in doubles is 0 or noise:
     * the normal comes from the exact cross product, and every point is behind the plane.
     */
    @Test
    void sliverFacets() {
        double e = Math.ulp(1.0);
        double[][][] cases = {
                {{0, 0, 0}, {1 + e, 1, 0}, {1 + 2 * e, 1 + e, 0}, {0, 0, 1}},
                {{0, 0, 0}, {1 + e, 1, 0}, {1 + 2 * e, 1 + e, 0}, {0.5, 0.5, 1}},
                {{0, 0, 0}, {1 + e, 1, 0}, {1 + 2 * e, 1 + e, 0}, {0.5, 0.5, 1}, {0.5, 0.5, -1}}};
        int exact = 0;
        for (double[][] c : cases) {
            Hull3.Result r = Hull3.of(c);
            exact += r.exactNormals();
            assertBehind(c, r.planes());
        }
        // the third, a thin wedge between two apexes, has no facet with its three corners so nearly on one line
        assertEquals(2, exact);
    }

    /** Cubes rotated about two axes and set end to end, as a bone of a model gives them: no failure, no wrong plane. */
    @Test
    void rotatedCubeRows() {
        Random rnd = new Random(5);
        for (int round = 0; round < 3000; round++) {
            double ax = Math.toRadians(rnd.nextInt(8) * 22.5);
            double ay = Math.toRadians(rnd.nextInt(8) * 22.5 + (round % 3 == 0 ? rnd.nextDouble() : 0));
            double unit = 1 / 16.0;
            int n = 1 + rnd.nextInt(8);
            List<double[]> p = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                for (double[] q : box(i * 2 * unit, 0, 0, (i * 2 + 2) * unit, unit * (1 + rnd.nextInt(3)), unit)) {
                    double y = q[1] * Math.cos(ax) - q[2] * Math.sin(ax);
                    double z = q[1] * Math.sin(ax) + q[2] * Math.cos(ax);
                    double x = q[0] * Math.cos(ay) + z * Math.sin(ay);
                    z = -q[0] * Math.sin(ay) + z * Math.cos(ay);
                    p.add(new double[]{x, y, z});
                }
            }
            double[][] pts = p.toArray(new double[0][]);
            assertBehind(pts, Hull3.of(pts).planes());
        }
    }

    /** Every point behind every row, but for the rows' rounding to four decimals. */
    private static void assertBehind(double[][] pts, double[][] planes) {
        for (double[] q : planes) {
            for (double[] p : pts) {
                double slack = 5e-5 * (1 + Math.abs(p[0]) + Math.abs(p[1]) + Math.abs(p[2]));
                double v = q[0] * p[0] + q[1] * p[1] + q[2] * p[2] + q[3];
                assertTrue(v <= slack, "a point " + v + " in front of " + Arrays.toString(q));
            }
        }
    }

    /** The rule read plainly: every plane through three points with all the others on one side. */
    private static final class Brute {
        static double[][] planes(double[][] input) {
            List<double[]> pt = new ArrayList<>();
            List<Integer> first = new ArrayList<>();
            outer:
            for (int i = 0; i < input.length; i++) {
                for (double[] q : pt) {
                    if (q[0] == input[i][0] && q[1] == input[i][1] && q[2] == input[i][2]) {
                        continue outer;
                    }
                }
                pt.add(input[i]);
                first.add(i);
            }
            int n = pt.size();
            List<TreeSet<Integer>> faces = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    for (int k = j + 1; k < n; k++) {
                        if (Orient.collinear(pt.get(i), pt.get(j), pt.get(k))) {
                            continue;
                        }
                        int above = 0;
                        int below = 0;
                        TreeSet<Integer> on = new TreeSet<>();
                        for (int m = 0; m < n; m++) {
                            int s = Orient.orient3dExact(pt.get(i), pt.get(j), pt.get(k), pt.get(m));
                            if (s > 0) {
                                above++;
                            } else if (s < 0) {
                                below++;
                            } else {
                                on.add(m);
                            }
                        }
                        if (above > 0 && below > 0) {
                            continue;
                        }
                        if (above == 0 && below == 0) {
                            throw new IllegalArgumentException("all on one plane");
                        }
                        if (!faces.contains(on)) {
                            faces.add(on);
                        }
                    }
                }
            }
            if (faces.isEmpty()) {
                throw new IllegalArgumentException("all on one line");
            }
            List<double[]> rows = new ArrayList<>();
            for (TreeSet<Integer> on : faces) {
                List<Integer> ext = new ArrayList<>();
                for (int v : on) {
                    if (corner(pt, on, v)) {
                        ext.add(v);
                    }
                }
                ext.sort((x, y) -> Integer.compare(first.get(x), first.get(y)));
                double[] best = null;
                double longest = -1;
                int[] t = null;
                for (int i = 0; i < ext.size(); i++) {
                    for (int j = i + 1; j < ext.size(); j++) {
                        for (int k = j + 1; k < ext.size(); k++) {
                            double[] p0 = pt.get(ext.get(i));
                            double[] p1 = pt.get(ext.get(j));
                            double[] p2 = pt.get(ext.get(k));
                            double[] a = {p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]};
                            double[] b = {p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]};
                            double[] nn = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
                            double ln = Math.sqrt((nn[0] * nn[0] + nn[1] * nn[1]) + nn[2] * nn[2]);
                            if (ln != 0 && ln > longest) {
                                longest = ln;
                                double[] u = {nn[0] / ln, nn[1] / ln, nn[2] / ln};
                                best = new double[]{u[0], u[1], u[2], -((u[0] * p0[0] + u[1] * p0[1]) + u[2] * p0[2])};
                                t = new int[]{ext.get(i), ext.get(j), ext.get(k)};
                            }
                        }
                    }
                }
                for (int m = 0; m < n; m++) {
                    int s = Orient.orient3dExact(pt.get(t[0]), pt.get(t[1]), pt.get(t[2]), pt.get(m));
                    if (s != 0) {
                        if (s < 0) {
                            for (int q = 0; q < 4; q++) {
                                best[q] = -best[q];
                            }
                        }
                        break;
                    }
                }
                for (int q = 0; q < 4; q++) {
                    best[q] = Math.rint(best[q] * 1e4) / 1e4 + 0.0;
                }
                rows.add(best);
            }
            rows.sort((x, y) -> {
                for (int q = 0; q < 4; q++) {
                    int c = Double.compare(x[q], y[q]);
                    if (c != 0) {
                        return c;
                    }
                }
                return 0;
            });
            List<double[]> unique = new ArrayList<>();
            for (double[] r : rows) {
                if (unique.isEmpty() || !Arrays.equals(unique.get(unique.size() - 1), r)) {
                    unique.add(r);
                }
            }
            return unique.toArray(new double[0][]);
        }

        /** Whether v is a corner of the polygon of the points {@code on} (not on a segment or in a triangle of others). */
        private static boolean corner(List<double[]> pt, TreeSet<Integer> on, int v) {
            List<Integer> o = new ArrayList<>(on);
            o.remove(Integer.valueOf(v));
            double[] p = pt.get(v);
            for (int i = 0; i < o.size(); i++) {
                for (int j = i + 1; j < o.size(); j++) {
                    double[] a = pt.get(o.get(i));
                    double[] b = pt.get(o.get(j));
                    if (Orient.collinear(a, b, p) && between(a, b, p)) {
                        return false;
                    }
                    for (int k = j + 1; k < o.size(); k++) {
                        double[] c = pt.get(o.get(k));
                        if (!Orient.collinear(a, b, c) && inTriangle(a, b, c, p)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        private static boolean between(double[] a, double[] b, double[] p) {
            for (int k = 0; k < 3; k++) {
                if (p[k] < Math.min(a[k], b[k]) || p[k] > Math.max(a[k], b[k])) {
                    return false;
                }
            }
            return true;
        }

        /** p (on the plane of a b c) in the closed triangle: the same side of each edge, in every projection. */
        private static boolean inTriangle(double[] a, double[] b, double[] c, double[] p) {
            for (int[] ax : new int[][]{{0, 1}, {1, 2}, {2, 0}}) {
                int s = Orient.orient2d(a, b, c, ax[0], ax[1]);
                if (s == 0) {
                    continue;
                }
                int s1 = Orient.orient2d(a, b, p, ax[0], ax[1]);
                int s2 = Orient.orient2d(b, c, p, ax[0], ax[1]);
                int s3 = Orient.orient2d(c, a, p, ax[0], ax[1]);
                return s1 * s >= 0 && s2 * s >= 0 && s3 * s >= 0;
            }
            return false;
        }
    }
}
