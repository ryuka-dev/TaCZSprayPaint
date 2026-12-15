package io.github.ryukadev.taczspray.region;

import java.math.BigDecimal;

/**
 * Exact orientation tests on points with double coordinates: the sign is always the sign of the exact determinant of
 * the numbers given, never of a rounded one. Each first computes the determinant in doubles and keeps that sign when it
 * is farther from 0 than the rounding error can be (Shewchuk's bounds for these very expressions, "Adaptive Precision
 * Floating-Point Arithmetic and Fast Robust Geometric Predicates", 1997); otherwise it computes the determinant again
 * exactly ({@link BigDecimal}, which holds every double exactly and adds and multiplies without rounding).
 *
 * <p>The bounds hold for finite coordinates whose products neither overflow nor fall below the normal range; the region
 * generator's coordinates are model units, and {@link Hull3} refuses coordinates outside {@link #LIMIT}.
 */
final class Orient {
    /** Shewchuk's epsilon: half an ulp of 1. */
    private static final double EPS = 0x1.0p-53;
    private static final double O3D_BOUND = (7.0 + 56.0 * EPS) * EPS;
    private static final double O2D_BOUND = (3.0 + 16.0 * EPS) * EPS;
    /**
     * The largest coordinate the filters are trusted for, and the smallest non-zero one: products of three differences
     * stay far inside the normal range of doubles.
     */
    static final double LIMIT = 0x1.0p100;
    static final double TINY = 0x1.0p-100;

    private Orient() {
    }

    /**
     * The sign of {@code det[a - d; b - d; c - d]}: negative when {@code d} is on the side the normal
     * {@code (b - a) x (c - a)} points to (seen from there, a b c run counter-clockwise), positive on the other side,
     * 0 when the four are on one plane.
     */
    static int orient3d(double[] a, double[] b, double[] c, double[] d) {
        double adx = a[0] - d[0];
        double bdx = b[0] - d[0];
        double cdx = c[0] - d[0];
        double ady = a[1] - d[1];
        double bdy = b[1] - d[1];
        double cdy = c[1] - d[1];
        double adz = a[2] - d[2];
        double bdz = b[2] - d[2];
        double cdz = c[2] - d[2];
        double bdxcdy = bdx * cdy;
        double cdxbdy = cdx * bdy;
        double cdxady = cdx * ady;
        double adxcdy = adx * cdy;
        double adxbdy = adx * bdy;
        double bdxady = bdx * ady;
        double det = adz * (bdxcdy - cdxbdy) + bdz * (cdxady - adxcdy) + cdz * (adxbdy - bdxady);
        double permanent = (Math.abs(bdxcdy) + Math.abs(cdxbdy)) * Math.abs(adz)
                + (Math.abs(cdxady) + Math.abs(adxcdy)) * Math.abs(bdz)
                + (Math.abs(adxbdy) + Math.abs(bdxady)) * Math.abs(cdz);
        double bound = O3D_BOUND * permanent;
        if (det > bound) {
            return 1;
        }
        if (-det > bound) {
            return -1;
        }
        return orient3dExact(a, b, c, d);
    }

    /** {@link #orient3d} computed exactly, without the filter. */
    static int orient3dExact(double[] a, double[] b, double[] c, double[] d) {
        BigDecimal adx = sub(a[0], d[0]);
        BigDecimal bdx = sub(b[0], d[0]);
        BigDecimal cdx = sub(c[0], d[0]);
        BigDecimal ady = sub(a[1], d[1]);
        BigDecimal bdy = sub(b[1], d[1]);
        BigDecimal cdy = sub(c[1], d[1]);
        BigDecimal adz = sub(a[2], d[2]);
        BigDecimal bdz = sub(b[2], d[2]);
        BigDecimal cdz = sub(c[2], d[2]);
        BigDecimal det = adz.multiply(bdx.multiply(cdy).subtract(cdx.multiply(bdy)))
                .add(bdz.multiply(cdx.multiply(ady).subtract(adx.multiply(cdy))))
                .add(cdz.multiply(adx.multiply(bdy).subtract(bdx.multiply(ady))));
        return det.signum();
    }

    /**
     * The sign of {@code (a - c) x (b - c)} in the plane of coordinates {@code i} and {@code j}: positive when a b c run
     * counter-clockwise, 0 when they are on one line.
     */
    static int orient2d(double[] a, double[] b, double[] c, int i, int j) {
        double acx = a[i] - c[i];
        double bcx = b[i] - c[i];
        double acy = a[j] - c[j];
        double bcy = b[j] - c[j];
        double left = acx * bcy;
        double right = acy * bcx;
        double det = left - right;
        double bound = O2D_BOUND * (Math.abs(left) + Math.abs(right));
        if (det > bound) {
            return 1;
        }
        if (-det > bound) {
            return -1;
        }
        BigDecimal e = sub(a[i], c[i]).multiply(sub(b[j], c[j])).subtract(sub(a[j], c[j]).multiply(sub(b[i], c[i])));
        return e.signum();
    }

    /** Whether a b c are on one line (exactly). */
    static boolean collinear(double[] a, double[] b, double[] c) {
        return orient2d(a, b, c, 0, 1) == 0 && orient2d(a, b, c, 1, 2) == 0 && orient2d(a, b, c, 2, 0) == 0;
    }

    private static BigDecimal sub(double x, double y) {
        return new BigDecimal(x).subtract(new BigDecimal(y));
    }
}
