package io.github.ryukadev.taczspray.region;

/**
 * A quick test that a point is certainly not on a face, to spare the least squares ({@link Gelsd32}) where its answer
 * is known. {@link PaintRegion#inside} asks whether the point's place on the face, {@code (a, b)}, is within
 * {@code (0.001, 0.999)} each way. The exact least squares' place is the point's orthogonal projection onto the face's
 * plane; when that projection is outside the face's bounding box, the exact {@code a} or {@code b} is outside
 * {@code [0, 1]}, and the computed one is within far less than 0.001 of the exact one, so the answer is "no" either way.
 *
 * <p>Only for a face of some shape ({@link #usable}): edges neither tiny nor huge, neither more than a million times
 * the other's length nor near parallel. There the least squares' error is below 10^-9 of the place, and it would not
 * refuse a point the test passes over (each refusal of {@link Gelsd32} needs a number outside what is checked here), so
 * every answer, refusals included, is what solving gives. The projection is bounded by the box widened by the point's
 * distance from the plane and a margin above the rounding of the box and the distance.
 */
final class FaceBounds {
    /** Coordinates within this: nothing the least squares takes comes near its own bounds. */
    private static final double RANGE = 0x1.0p800;
    /**
     * The longest edge component within this: with {@link #SHAPE}, both edges' squares and their cross product are
     * then far above the doubles' subnormal range, so the normal and the distance are as exact as the reasoning takes.
     */
    private static final double EDGE_MIN = 0x1.0p-200;
    private static final double EDGE_MAX = 0x1.0p200;
    /** {@code |ea x eb|} at least this times the longer edge squared: the sine and the edges' ratio both not tiny. */
    private static final double SHAPE = 1e-6;
    private static final double MARGIN = 1e-6;

    private final boolean usable;
    private final double[] lo = new double[3];
    private final double[] hi = new double[3];
    private final double[] n = new double[3];
    private final double[] v1;
    private final double size;

    FaceBounds(Face f) {
        v1 = f.v()[1];
        double[] ea = f.ea();
        double[] eb = f.eb();
        double big = 0;
        boolean ok = true;
        for (int k = 0; k < 3; k++) {
            lo[k] = Double.POSITIVE_INFINITY;
            hi[k] = Double.NEGATIVE_INFINITY;
            for (double[] c : f.v()) {
                ok &= Double.isFinite(c[k]) && Math.abs(c[k]) < RANGE;
                lo[k] = Math.min(lo[k], c[k]);
                hi[k] = Math.max(hi[k], c[k]);
                big = Math.max(big, Math.abs(c[k]));
            }
            ok &= Double.isFinite(ea[k]) && Double.isFinite(eb[k]);
        }
        double anrm = 0;
        for (int k = 0; k < 3; k++) {
            anrm = Math.max(anrm, Math.max(Math.abs(ea[k]), Math.abs(eb[k])));
        }
        ok &= anrm >= EDGE_MIN && anrm <= EDGE_MAX;
        double cx = ea[1] * eb[2] - ea[2] * eb[1];
        double cy = ea[2] * eb[0] - ea[0] * eb[2];
        double cz = ea[0] * eb[1] - ea[1] * eb[0];
        double cross = Math.sqrt(cx * cx + cy * cy + cz * cz);
        double la2 = ea[0] * ea[0] + ea[1] * ea[1] + ea[2] * ea[2];
        double lb2 = eb[0] * eb[0] + eb[1] * eb[1] + eb[2] * eb[2];
        ok &= cross >= SHAPE * Math.max(la2, lb2) && cross > 0 && Double.isFinite(cross);
        usable = ok;
        if (ok) {
            n[0] = cx / cross;
            n[1] = cy / cross;
            n[2] = cz / cross;
        }
        size = big;
    }

    /** The face is of a shape the test is sure for. */
    boolean usable() {
        return usable;
    }

    /**
     * Whether {@code p} is certainly not on the face ({@link PaintRegion#inside} false, as solving would find); false
     * when not sure.
     */
    boolean certainlyOff(double[] p) {
        if (!usable) {
            return false;
        }
        double big = size;
        for (int k = 0; k < 3; k++) {
            if (!(Math.abs(p[k]) < RANGE)) {
                return false;
            }
            big = Math.max(big, Math.abs(p[k]));
        }
        double d = Math.abs(n[0] * (p[0] - v1[0]) + n[1] * (p[1] - v1[1]) + n[2] * (p[2] - v1[2]));
        double slack = d + MARGIN * (1 + big);
        for (int k = 0; k < 3; k++) {
            if (p[k] < lo[k] - slack || p[k] > hi[k] + slack) {
                return true;
            }
        }
        return false;
    }
}
