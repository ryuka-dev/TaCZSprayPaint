package io.github.ryukadev.taczspray.region;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The planes of a point set's convex hull, as the exposure of the shipped regions took them from scipy's
 * {@code ConvexHull(vertices).equations} after {@code np.unique(np.round(eq, 4), axis=0)}: each a row
 * {@code (nx, ny, nz, offset)}, the unit normal pointing out and {@code n . p + offset} 0 on the plane, every number
 * rounded to four decimals, no row twice, sorted.
 *
 * <p>qhull itself is not copied. The hull is built with exact orientation tests ({@link Orient}), so which facets it
 * has depends only on the points, not on the order they come in or the rounding of a test; facets that are exactly on
 * one plane are merged (and only those: no tolerance), and each merged facet's plane is computed from three of its
 * corners: the three, among the corners that are corners of the facet (not on one of its edges or inside it), whose
 * cross product is longest, the first such three in the order the points first came in when two are as long. The
 * normal and offset are computed in doubles in a fixed order, rounded with {@code rint(x * 1e4) / 1e4} (as numpy
 * rounds), and -0.0 made +0.0 before the rows are compared.
 *
 * <p>Fewer than four different points, or points all on one plane, have no hull with a volume (qhull refuses them):
 * a {@link BadModelException}, as is a coordinate that is not finite or outside the range {@link Orient} is exact for.
 */
public final class Hull3 {
    /**
     * Below this sine of the angle between the two edges from the first corner, a facet's normal is computed exactly
     * (in doubles it would be off by about 2^-53 over this, a ten-millionth of a radian at most). The default gun packs'
     * thinnest chosen corners have a sine of 2e-9: their normals are computed in doubles as before.
     */
    static final double SLIVER = 0x1.0p-33;
    /** An exact normal ({@code BigDecimal}) as work: some hundred orientation tests. */
    private static final int EXACT_NORMAL = 100;
    /** Below this length of the cross product, the doubles have lost precision to the bottom of their range. */
    private static final double FAINT = 0x1.0p-500;

    private Hull3() {
    }

    /**
     * The plane table, with what tells how near it is to coming out otherwise (for checks; nothing depends on them).
     *
     * @param points       how many points came in (duplicates counted)
     * @param planes       the rows, as described above
     * @param facets       the hull's triangles before merging
     * @param groups       the merged facets (the rows before duplicates are dropped)
     * @param roundMargin  over every number of every row: the least distance of {@code x * 1e4} from a half (where
     *                     rounding turns), leaving out numbers exactly at a half (computed exactly, as axis-aligned
     *                     facets give them: they round the same everywhere); {@link Double#POSITIVE_INFINITY} for none
     * @param nearestFold  over every two neighbouring facets not on one plane: the least distance of the far corner of
     *                     one from the other's plane; {@link Double#POSITIVE_INFINITY} when there are none
     * @param exactNormals how many merged facets had their normal computed exactly: their three corners so nearly on one
     *                     line ({@link #SLIVER}) that the normal in doubles would be rounding noise. None of the default
     *                     gun packs' facets is such; the generator the shipped regions were made with never met one
     *                     (qhull merges such slivers into their neighbours, this hull keeps them, with a true plane)
     *
     * <p>A record of arrays: {@code equals} and {@code hashCode} are by identity, never a key.
     */
    public record Result(int points, double[][] planes, int facets, int groups, double roundMargin, double nearestFold,
                         int exactNormals) {
    }

    /**
     * The plane table of the hull of {@code points}.
     *
     * @throws BadModelException for points without a hull of some volume, or coordinates out of range
     */
    public static Result of(double[][] points) {
        return of(points, RegionWork.unpaused());
    }

    /** {@link #of(double[][])}, counted as work. */
    public static Result of(double[][] points, RegionWork work) {
        work.add(RegionWork.Kind.HULL, points.length);
        Points p = Points.of(points);
        Mesh mesh = new Mesh(p, points.length, work);
        mesh.build();
        return mesh.planes();
    }

    /** The distinct points, in the order they first come; {@code first[i]} where point i first came. */
    private record Points(double[][] at, int[] first) {
        static Points of(double[][] points) {
            Map<Key, Integer> seen = new HashMap<>();
            List<double[]> at = new ArrayList<>();
            List<Integer> first = new ArrayList<>();
            for (int i = 0; i < points.length; i++) {
                double[] q = points[i];
                for (int k = 0; k < 3; k++) {
                    double c = Math.abs(q[k]);
                    if (!(c <= Orient.LIMIT)) {
                        throw new BadModelException("a corner at " + q[0] + " " + q[1] + " " + q[2]
                                + " is out of the range the region generator takes");
                    }
                }
                // a lookup only: nothing iterates the map
                if (seen.putIfAbsent(new Key(bits(q[0]), bits(q[1]), bits(q[2])), at.size()) == null) {
                    at.add(q);
                    first.add(i);
                }
            }
            return new Points(at.toArray(new double[0][]), first.stream().mapToInt(Integer::intValue).toArray());
        }

        private static long bits(double c) {
            return Double.doubleToLongBits(c + 0.0);   // -0.0 and +0.0 are one place
        }
    }

    private record Key(long x, long y, long z) {
    }

    /**
     * The hull as triangles, each with its corners counter-clockwise seen from outside and its neighbour across each
     * edge, built by adding the farthest point outside a triangle (quickhull) until no point is outside any.
     */
    private static final class Mesh {
        private final double[][] pt;
        private final int[] first;
        private int[] a = new int[64];
        private int[] b = new int[64];
        private int[] c = new int[64];
        /** Neighbours across a-b, b-c, c-a. */
        private int[] nab = new int[64];
        private int[] nbc = new int[64];
        private int[] nca = new int[64];
        private boolean[] alive = new boolean[64];
        private int[][] outside = new int[64][];
        private int[] outsideCount = new int[64];
        /** When each face was last taken in by a search for visible faces ({@link #visit}). */
        private int[] visited = new int[64];
        private int visit;
        /** When each point was last taken as a corner of a merged facet ({@link #tally}). */
        private int[] tallied;
        private int tally;
        /** The first tetrahedron's corners: no plane holds all four. */
        private int[] seeds;
        private int exactNormals;
        private int count;

        private final int points;
        private final RegionWork work;

        Mesh(Points p, int points, RegionWork work) {
            this.points = points;
            this.work = work;
            this.pt = p.at();
            this.first = p.first();
            this.tallied = new int[pt.length];
        }

        void build() {
            int n = pt.length;
            if (n < 4) {
                throw new BadModelException("the hull needs four different corners, there are " + n);
            }
            int[] s = simplex();
            seeds = s;
            int v0 = s[0];
            int v1 = s[1];
            int v2 = s[2];
            int v3 = s[3];
            // each face of the tetrahedron with the fourth corner inside (orient3d > 0)
            int f0 = face(v0, v1, v2, v3);
            int f1 = face(v0, v1, v3, v2);
            int f2 = face(v0, v2, v3, v1);
            int f3 = face(v1, v2, v3, v0);
            link(new int[]{f0, f1, f2, f3});
            boolean[] used = new boolean[n];
            for (int v : s) {
                used[v] = true;
            }
            int[] start = {f0, f1, f2, f3};
            for (int q = 0; q < n; q++) {
                if (!used[q]) {
                    assign(q, start);
                }
            }
            for (int f = 0; f < count; f++) {
                while (alive[f] && outsideCount[f] > 0) {
                    add(f);
                }
            }
        }

        /** Four corners of a tetrahedron with a volume, the same ones for the same points. */
        private int[] simplex() {
            int n = pt.length;
            work.add(RegionWork.Kind.HULL, 3L * n);
            int lo = 0;
            int hi = 0;
            for (int i = 1; i < n; i++) {
                if (less(pt[i], pt[lo])) {
                    lo = i;
                }
                if (less(pt[hi], pt[i])) {
                    hi = i;
                }
            }
            // the farthest from the line lo-hi (in doubles: a choice only), then checked exactly
            int third = -1;
            double best = -1;
            for (int i = 0; i < n; i++) {
                double d = crossLength2(pt[lo], pt[hi], pt[i]);
                if (d > best && !Orient.collinear(pt[lo], pt[hi], pt[i])) {
                    best = d;
                    third = i;
                }
            }
            if (third < 0) {
                throw new BadModelException("the hull's corners are all on one line");
            }
            int fourth = -1;
            best = -1;
            for (int i = 0; i < n; i++) {
                double d = Math.abs(volume(pt[lo], pt[hi], pt[third], pt[i]));
                if (d > best && Orient.orient3d(pt[lo], pt[hi], pt[third], pt[i]) != 0) {
                    best = d;
                    fourth = i;
                }
            }
            if (fourth < 0) {
                throw new BadModelException("the hull's corners are all on one plane");
            }
            return new int[]{lo, hi, third, fourth};
        }

        /** The triangle of i j k turned so that {@code inside} is behind it. */
        private int face(int i, int j, int k, int inside) {
            return Orient.orient3d(pt[i], pt[j], pt[k], pt[inside]) > 0 ? newFace(i, j, k) : newFace(i, k, j);
        }

        private int newFace(int i, int j, int k) {
            if (count == a.length) {
                int m = count * 2;
                a = Arrays.copyOf(a, m);
                b = Arrays.copyOf(b, m);
                c = Arrays.copyOf(c, m);
                nab = Arrays.copyOf(nab, m);
                nbc = Arrays.copyOf(nbc, m);
                nca = Arrays.copyOf(nca, m);
                alive = Arrays.copyOf(alive, m);
                outside = Arrays.copyOf(outside, m);
                outsideCount = Arrays.copyOf(outsideCount, m);
                visited = Arrays.copyOf(visited, m);
            }
            a[count] = i;
            b[count] = j;
            c[count] = k;
            nab[count] = -1;
            nbc[count] = -1;
            nca[count] = -1;
            alive[count] = true;
            outside[count] = null;
            outsideCount[count] = 0;
            return count++;
        }

        /** Sets the neighbours among {@code faces} by their shared edges (each edge runs the other way in the other). */
        private void link(int[] faces) {
            for (int f : faces) {
                for (int g : faces) {
                    if (f == g) {
                        continue;
                    }
                    for (int e = 0; e < 3; e++) {
                        int u = corner(f, e);
                        int v = corner(f, (e + 1) % 3);
                        for (int h = 0; h < 3; h++) {
                            if (corner(g, h) == v && corner(g, (h + 1) % 3) == u) {
                                setNeighbour(f, e, g);
                            }
                        }
                    }
                }
            }
        }

        private int corner(int f, int e) {
            return e == 0 ? a[f] : e == 1 ? b[f] : c[f];
        }

        private int neighbour(int f, int e) {
            return e == 0 ? nab[f] : e == 1 ? nbc[f] : nca[f];
        }

        private void setNeighbour(int f, int e, int g) {
            if (e == 0) {
                nab[f] = g;
            } else if (e == 1) {
                nbc[f] = g;
            } else {
                nca[f] = g;
            }
        }

        /** -1 when q is outside face f (strictly), 1 when inside, 0 on its plane. */
        private int side(int f, int q) {
            work.add(RegionWork.Kind.HULL, 1);
            return Orient.orient3d(pt[a[f]], pt[b[f]], pt[c[f]], pt[q]);
        }

        /** Puts q on the first of {@code faces} it is outside of; on none, it is inside the hull for good. */
        private void assign(int q, int[] faces) {
            for (int f : faces) {
                if (side(f, q) < 0) {
                    if (outside[f] == null) {
                        outside[f] = new int[4];
                    } else if (outsideCount[f] == outside[f].length) {
                        outside[f] = Arrays.copyOf(outside[f], outsideCount[f] * 2);
                    }
                    outside[f][outsideCount[f]++] = q;
                    return;
                }
            }
        }

        /** Adds the point farthest outside face f to the hull. */
        private void add(int f) {
            int p = -1;
            double far = 0;
            work.add(RegionWork.Kind.HULL, outsideCount[f]);
            for (int i = 0; i < outsideCount[f]; i++) {
                int q = outside[f][i];
                double d = -volume(pt[a[f]], pt[b[f]], pt[c[f]], pt[q]);
                if (p < 0 || d > far) {
                    far = d;
                    p = q;
                }
            }
            // every face p is outside of, from f across neighbours (they are one connected patch)
            List<Integer> visible = new ArrayList<>();
            int round = ++visit;
            visible.add(f);
            visited[f] = round;
            // a face looked at and found not visible is marked -round, so that it is not tested twice
            for (int i = 0; i < visible.size(); i++) {
                int g = visible.get(i);
                for (int e = 0; e < 3; e++) {
                    int h = neighbour(g, e);
                    if (visited[h] != round && visited[h] != -round) {
                        boolean seen = side(h, p) < 0;
                        visited[h] = seen ? round : -round;
                        if (seen) {
                            visible.add(h);
                        }
                    }
                }
            }
            // the horizon: edges of visible faces whose neighbour is not visible, each made a new face with p
            Map<Integer, Integer> startingAt = new HashMap<>();
            Map<Integer, Integer> endingAt = new HashMap<>();
            List<Integer> made = new ArrayList<>();
            for (int g : visible) {
                for (int e = 0; e < 3; e++) {
                    int h = neighbour(g, e);
                    if (visited[h] == round) {
                        continue;
                    }
                    int u = corner(g, e);
                    int v = corner(g, (e + 1) % 3);
                    int x = newFace(u, v, p);
                    nab[x] = h;
                    for (int k = 0; k < 3; k++) {
                        if (neighbour(h, k) == g) {
                            setNeighbour(h, k, x);
                        }
                    }
                    if (startingAt.put(u, x) != null || endingAt.put(v, x) != null) {
                        throw new IllegalStateException("the horizon is not one loop");
                    }
                    made.add(x);
                }
            }
            for (int x : made) {
                // x = (u, v, p): across v-p the new face starting at v, across p-u the one ending at u
                Integer next = startingAt.get(b[x]);
                Integer prev = endingAt.get(a[x]);
                if (next == null || prev == null) {
                    throw new IllegalStateException("the horizon is not one loop");
                }
                nbc[x] = next;
                nca[x] = prev;
            }
            int[] fresh = made.stream().mapToInt(Integer::intValue).toArray();
            for (int g : visible) {
                alive[g] = false;
                int[] pts = outside[g];
                int k = outsideCount[g];
                outside[g] = null;
                outsideCount[g] = 0;
                for (int i = 0; i < k; i++) {
                    if (pts[i] != p) {
                        assign(pts[i], fresh);
                    }
                }
            }
        }

        Result planes() {
            int[] parent = new int[count];
            for (int f = 0; f < count; f++) {
                parent[f] = f;
            }
            int facets = 0;
            double fold = Double.POSITIVE_INFINITY;
            for (int f = 0; f < count; f++) {
                if (!alive[f]) {
                    continue;
                }
                facets++;
                for (int e = 0; e < 3; e++) {
                    int g = neighbour(f, e);
                    if (g < f) {
                        continue;
                    }
                    int far = farCorner(g, f);
                    if (side(f, far) == 0) {
                        parent[find(parent, g)] = find(parent, f);
                    } else {
                        double area2 = crossLength2(pt[a[f]], pt[b[f]], pt[c[f]]);
                        if (area2 > 0) {
                            fold = Math.min(fold, Math.abs(volume(pt[a[f]], pt[b[f]], pt[c[f]], pt[far]))
                                    / Math.sqrt(area2));
                        }
                    }
                }
            }
            // each merged facet's corners, in the order of its first triangle (the order does not reach the result)
            Map<Integer, List<Integer>> groups = new java.util.LinkedHashMap<>();
            for (int f = 0; f < count; f++) {
                if (alive[f]) {
                    groups.computeIfAbsent(find(parent, f), k -> new ArrayList<>()).add(f);
                }
            }
            List<double[]> rows = new ArrayList<>();
            double margin = Double.POSITIVE_INFINITY;
            for (List<Integer> group : groups.values()) {
                double[] row = plane(group);
                for (int k = 0; k < 4; k++) {
                    double x = row[k] * 1e4;
                    double off = Math.abs(x - Math.floor(x) - 0.5);
                    if (off != 0) {
                        margin = Math.min(margin, off);
                    }
                    row[k] = Math.rint(x) / 1e4 + 0.0;
                }
                rows.add(row);
            }
            rows.sort(Hull3::compareRows);
            List<double[]> unique = new ArrayList<>();
            for (double[] r : rows) {
                if (unique.isEmpty() || compareRows(unique.get(unique.size() - 1), r) != 0) {
                    unique.add(r);
                }
            }
            return new Result(points, unique.toArray(new double[0][]), facets, groups.size(), margin, fold,
                    exactNormals);
        }

        private int farCorner(int g, int f) {
            for (int e = 0; e < 3; e++) {
                int v = corner(g, e);
                if (v != a[f] && v != b[f] && v != c[f]) {
                    return v;
                }
            }
            throw new IllegalStateException("two neighbouring faces with the same corners");
        }

        /** The plane of one merged facet, before rounding, outward. */
        private double[] plane(List<Integer> group) {
            int f0 = group.get(0);
            int round = ++tally;
            List<Integer> corners = new ArrayList<>();
            for (int f : group) {
                for (int e = 0; e < 3; e++) {
                    int v = corner(f, e);
                    if (tallied[v] != round) {
                        tallied[v] = round;
                        corners.add(v);
                    }
                }
            }
            work.add(RegionWork.Kind.HULL, corners.size());
            int[] ext = extreme(corners, f0);
            // in the order the points first came in, as itertools.combinations(sorted(...), 3)
            Integer[] order = new Integer[ext.length];
            for (int i = 0; i < ext.length; i++) {
                order[i] = ext[i];
            }
            Arrays.sort(order, (x, y) -> Integer.compare(first[x], first[y]));
            double[] best = null;
            double longest = -1.0;
            int[] bestCorners = null;
            boolean bestExact = false;
            for (int i = 0; i < order.length; i++) {
                for (int j = i + 1; j < order.length; j++) {
                    work.add(RegionWork.Kind.HULL, order.length - j - 1);
                    for (int k = j + 1; k < order.length; k++) {
                        double[] p0 = pt[order[i]];
                        double[] p1 = pt[order[j]];
                        double[] p2 = pt[order[k]];
                        double ax = p1[0] - p0[0];
                        double ay = p1[1] - p0[1];
                        double az = p1[2] - p0[2];
                        double bx = p2[0] - p0[0];
                        double by = p2[1] - p0[1];
                        double bz = p2[2] - p0[2];
                        double nx = ay * bz - az * by;
                        double ny = az * bx - ax * bz;
                        double nz = ax * by - ay * bx;
                        double ln = Math.sqrt((nx * nx + ny * ny) + nz * nz);
                        double la = Math.sqrt((ax * ax + ay * ay) + az * az);
                        double lb = Math.sqrt((bx * bx + by * by) + bz * bz);
                        boolean exact = !(ln > SLIVER * la * lb) || ln < FAINT;
                        double[] u = null;
                        // the exact length is within a few ulps of ln plus the error of ln (far less than 2^-48 of
                        // la lb, while nothing falls below the normal range): a triple that cannot reach the longest
                        // so far is passed over without computing it
                        if (exact && la * lb > 0x1.0p-900 && (ln + 0x1.0p-48 * la * lb) * (1 + 0x1.0p-48) < longest) {
                            continue;
                        }
                        if (exact) {
                            // nearly on one line: the length and direction from the exact cross product
                            work.add(RegionWork.Kind.HULL, EXACT_NORMAL);
                            u = exactNormal(p0, p1, p2);
                            if (u == null) {
                                continue;   // exactly on one line
                            }
                            ln = u[3];
                        }
                        // an exact length of 0 is a length too small for doubles (the corners are not on one line):
                        // it may still be the longest there is, so it takes part
                        if (!exact && ln == 0 || !(ln > longest)) {
                            continue;
                        }
                        longest = ln;
                        if (exact) {
                            nx = u[0];
                            ny = u[1];
                            nz = u[2];
                        } else {
                            nx /= ln;
                            ny /= ln;
                            nz /= ln;
                        }
                        best = new double[]{nx, ny, nz, -((nx * p0[0] + ny * p0[1]) + nz * p0[2])};
                        bestCorners = new int[]{order[i], order[j], order[k]};
                        bestExact = exact;
                    }
                }
            }
            if (best == null) {
                // extreme corners of a facet are never all on one line; refused all the same, as input, not a fault
                throw new BadModelException("a facet of the hull without three corners off one line");
            }
            if (bestExact) {
                exactNormals++;
            }
            // outward: the hull's inside behind the normal (p1 - p0) x (p2 - p0), told exactly
            if (outsideIsAgainst(bestCorners)) {
                for (int k = 0; k < 4; k++) {
                    best[k] = -best[k];
                }
            }
            return best;
        }

        /**
         * Whether the normal of the three corners (in that order) points inwards: checked against a point off their
         * plane, which is behind it as every point is behind every facet. One of the first tetrahedron's corners is.
         */
        private boolean outsideIsAgainst(int[] t) {
            double[] p0 = pt[t[0]];
            double[] p1 = pt[t[1]];
            double[] p2 = pt[t[2]];
            int s = 0;
            for (int k = 0; k < seeds.length && s == 0; k++) {
                s = Orient.orient3d(p0, p1, p2, pt[seeds[k]]);
            }
            if (s == 0) {
                throw new IllegalStateException("the first tetrahedron on one plane");
            }
            // s > 0: the corner is behind the normal (orient3d's sign convention), so the normal points out
            return s < 0;
        }

        /**
         * The unit normal of {@code (p1 - p0) x (p2 - p0)} from the exact cross product, and its length: {nx, ny, nz,
         * length}; null when the three are exactly on one line. The exact components are scaled by the largest so that
         * nothing falls out of the range of doubles, then rounded (correctly rounded decimal conversion, the same on
         * every Java) and normalized in doubles.
         */
        private static double[] exactNormal(double[] p0, double[] p1, double[] p2) {
            java.math.BigDecimal[] d = new java.math.BigDecimal[6];
            for (int k = 0; k < 3; k++) {
                d[k] = new java.math.BigDecimal(p1[k]).subtract(new java.math.BigDecimal(p0[k]));
                d[3 + k] = new java.math.BigDecimal(p2[k]).subtract(new java.math.BigDecimal(p0[k]));
            }
            java.math.BigDecimal[] n = {
                    d[1].multiply(d[5]).subtract(d[2].multiply(d[4])),
                    d[2].multiply(d[3]).subtract(d[0].multiply(d[5])),
                    d[0].multiply(d[4]).subtract(d[1].multiply(d[3]))};
            java.math.BigDecimal m = n[0].abs().max(n[1].abs()).max(n[2].abs());
            if (m.signum() == 0) {
                return null;
            }
            java.math.MathContext mc = new java.math.MathContext(40, java.math.RoundingMode.HALF_EVEN);
            double[] u = new double[3];
            for (int k = 0; k < 3; k++) {
                u[k] = toDouble(n[k].divide(m, mc));
            }
            double l = Math.sqrt((u[0] * u[0] + u[1] * u[1]) + u[2] * u[2]);
            return new double[]{u[0] / l, u[1] / l, u[2] / l, toDouble(m) * l};
        }

        private static double toDouble(java.math.BigDecimal x) {
            return Double.parseDouble(x.round(new java.math.MathContext(40, java.math.RoundingMode.HALF_EVEN)).toString());
        }

        /**
         * The corners of a merged facet that are corners of it (not on its edges or inside it), exactly: the convex
         * hull of its corners in the facet's plane, projected along an axis the plane is not parallel to.
         */
        private int[] extreme(List<Integer> corners, int f0) {
            double[] p0 = pt[a[f0]];
            double[] p1 = pt[b[f0]];
            double[] p2 = pt[c[f0]];
            int i = -1;
            int j = -1;
            for (int[] axes : new int[][]{{0, 1}, {1, 2}, {2, 0}}) {
                if (Orient.orient2d(p0, p1, p2, axes[0], axes[1]) != 0) {
                    i = axes[0];
                    j = axes[1];
                    break;
                }
            }
            if (i < 0) {
                throw new IllegalStateException("a degenerate facet");
            }
            final int ii = i;
            final int jj = j;
            Integer[] sorted = corners.toArray(new Integer[0]);
            Arrays.sort(sorted, (x, y) -> {
                int k = Double.compare(pt[x][ii] + 0.0, pt[y][ii] + 0.0);
                return k != 0 ? k : Double.compare(pt[x][jj] + 0.0, pt[y][jj] + 0.0);
            });
            // Andrew's monotone chain; a corner on a line between two others is dropped
            int m = sorted.length;
            int[] hull = new int[2 * m];
            int h = 0;
            for (int k = 0; k < m; k++) {
                while (h >= 2 && Orient.orient2d(pt[hull[h - 2]], pt[hull[h - 1]], pt[sorted[k]], ii, jj) <= 0) {
                    h--;
                }
                hull[h++] = sorted[k];
            }
            for (int k = m - 2, low = h + 1; k >= 0; k--) {
                while (h >= low && Orient.orient2d(pt[hull[h - 2]], pt[hull[h - 1]], pt[sorted[k]], ii, jj) <= 0) {
                    h--;
                }
                hull[h++] = sorted[k];
            }
            return Arrays.copyOf(hull, h - 1);
        }
    }

    private static int find(int[] parent, int f) {
        while (parent[f] != f) {
            parent[f] = parent[parent[f]];
            f = parent[f];
        }
        return f;
    }

    private static int compareRows(double[] x, double[] y) {
        for (int k = 0; k < 4; k++) {
            int c = Double.compare(x[k], y[k]);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    /** Whether p comes before q in (x, y, z), -0.0 as +0.0. */
    private static boolean less(double[] p, double[] q) {
        for (int k = 0; k < 3; k++) {
            int c = Double.compare(p[k] + 0.0, q[k] + 0.0);
            if (c != 0) {
                return c < 0;
            }
        }
        return false;
    }

    /** {@code |(b - a) x (c - a)|^2} in doubles: for choosing only. */
    private static double crossLength2(double[] a, double[] b, double[] c) {
        double ax = b[0] - a[0];
        double ay = b[1] - a[1];
        double az = b[2] - a[2];
        double bx = c[0] - a[0];
        double by = c[1] - a[1];
        double bz = c[2] - a[2];
        double x = ay * bz - az * by;
        double y = az * bx - ax * bz;
        double z = ax * by - ay * bx;
        return x * x + y * y + z * z;
    }

    /** The orientation determinant in doubles (its sign as {@link Orient#orient3d}): for choosing only. */
    private static double volume(double[] a, double[] b, double[] c, double[] d) {
        double adx = a[0] - d[0];
        double bdx = b[0] - d[0];
        double cdx = c[0] - d[0];
        double ady = a[1] - d[1];
        double bdy = b[1] - d[1];
        double cdy = c[1] - d[1];
        double adz = a[2] - d[2];
        double bdz = b[2] - d[2];
        double cdz = c[2] - d[2];
        return adz * (bdx * cdy - cdx * bdy) + bdz * (cdx * ady - adx * cdy) + cdz * (adx * bdy - bdx * ady);
    }
}
