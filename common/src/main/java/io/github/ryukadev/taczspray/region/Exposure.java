package io.github.ryukadev.taczspray.region;

/**
 * How exposed each place on a gun is, 0..1, to the last bit as the shipped regions' generator took it
 * (its {@code exposure_of}): the nearer the gun's outline (the convex hull of the corners of its faces that are seen,
 * {@link Hull3}), the more exposed, and more still near two of the hull's planes at once (its edges and corners, the
 * parts that stand out); recesses are not exposed. The wear of a finish follows it.
 *
 * <p>Per place, the distance to each plane is {@code fma(z, nz, fma(y, ny, x * nx)) + offset}: the fused order the
 * library's matrix product takes for three terms. For a single place the library takes a matrix-vector product instead,
 * in another order, {@code fma(z, nz, fma(x, nx, y * ny))}, and so does this. The two largest (nearest the outline) give {@code d1} and
 * {@code d2}, and the exposure is {@code clip(1 - d1 / 0.75) * (0.35 + 0.65 * clip(1 - d2 / 1.5))}.
 */
public final class Exposure {
    /** How deep under the outline the exposure falls to 0 ({@code EXPOSE_DEPTH}). */
    static final double DEPTH = 0.75;
    /** How far from a second plane the edge bonus falls to 0 ({@code EXPOSE_CORNER}). */
    static final double CORNER = 1.5;

    private Exposure() {
    }

    /**
     * The exposure of each of {@code points} against the plane table of a hull ({@link Hull3.Result#planes}: the hull of
     * the corners of every face seen).
     */
    public static double[] of(double[][] points, double[][] planes) {
        return of(points, planes, RegionWork.unpaused());
    }

    /** {@link #of(double[][], double[][])}, counted as work. */
    public static double[] of(double[][] points, double[][] planes, RegionWork work) {
        if (planes.length < 2) {
            throw new IllegalArgumentException("a hull has four planes at least, not " + planes.length);
        }
        work.expect(RegionWork.Kind.EXPOSURE, (long) points.length * planes.length);
        double[] out = new double[points.length];
        boolean single = points.length == 1;
        for (int i = 0; i < points.length; i++) {
            out[i] = of(points[i], planes, single);
            work.add(RegionWork.Kind.EXPOSURE, planes.length);
        }
        return out;
    }

    /** The same for the centre of each texel, kept with it. */
    static void of(Texels texels, double[][] planes, RegionWork work) {
        if (planes.length < 2) {
            throw new IllegalArgumentException("a hull has four planes at least, not " + planes.length);
        }
        int n = texels.size();
        work.expect(RegionWork.Kind.EXPOSURE, (long) n * planes.length);
        double[] p = new double[3];
        for (int i = 0; i < n; i++) {
            texels.centre(i, p);
            texels.exposure(i, of(p, planes, n == 1));
            work.add(RegionWork.Kind.EXPOSURE, planes.length);
        }
    }

    /** @param single whether it is the only place asked for */
    private static double of(double[] p, double[][] planes, boolean single) {
        // the largest and the second largest signed distance (numpy sorts the row and takes the last two)
        double first = Double.NEGATIVE_INFINITY;
        double second = Double.NEGATIVE_INFINITY;
        for (double[] q : planes) {
            double v = (0.0 + (single ? Fma.fma(p[2], q[2], Fma.fma(p[0], q[0], p[1] * q[1]))
                    : Fma.fma(p[2], q[2], Fma.fma(p[1], q[1], p[0] * q[0])))) + q[3];
            if (v > first) {
                second = first;
                first = v;
            } else if (v > second) {
                second = v;
            }
        }
        double d1 = -first;
        double d2 = -second;
        double inner = clip(1 - d1 / DEPTH);
        double corner = clip(1 - d2 / CORNER);
        return inner * (0.35 + 0.65 * corner);
    }

    /** {@code np.clip(x, 0, 1)}: {@code minimum(maximum(x, 0), 1)}. */
    private static double clip(double x) {
        double y = x < 0 ? 0 : x;
        return y > 1 ? 1 : y;
    }
}
