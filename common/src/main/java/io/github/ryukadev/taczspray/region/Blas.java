package io.github.ryukadev.taczspray.region;

/**
 * The small vector and matrix products the region generator takes, each in the order of the operations (and with the
 * fused multiply-adds) the numerical library the shipped regions were computed with takes them, so that the results
 * are the same to the last bit. Matrices are 4 by 4, row by row in 16 doubles.
 *
 * <p>The library's kernels add their sums onto a nought (a dot product starts from +0.0; a matrix product with no
 * earlier output zeroes it first and adds onto that), so none of these gives -0.0: a sum of products that are all
 * -0.0 comes out +0.0. Every other result is the same with or without that nought.
 */
public final class Blas {
    private Blas() {
    }

    /** {@code a @ b} for two 4 by 4 matrices: each element a chain of fused multiply-adds over k = 0..3. */
    public static double[] mm4(double[] a, double[] b) {
        double[] c = new double[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                c[i * 4 + j] = 0.0 + Fma.fma(a[i * 4 + 3], b[12 + j], Fma.fma(a[i * 4 + 2], b[8 + j],
                        Fma.fma(a[i * 4 + 1], b[4 + j], a[i * 4] * b[j])));
            }
        }
        return c;
    }

    /** The first three elements of {@code m @ (x, y, z, w)}: each row as {@code (a0x + a2z) + (a1y + a3w)}. */
    public static double[] mv4(double[] m, double x, double y, double z, double w) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            int r = i * 4;
            out[i] = 0.0 + ((m[r] * x + m[r + 2] * z) + (m[r + 1] * y + m[r + 3] * w));
        }
        return out;
    }

    /** {@link #dot3(double[], double[])} with the first vector's elements given one by one. */
    public static double dot3(double a0, double a1, double a2, double[] b) {
        return ((0.0 + a0 * b[0]) + a1 * b[1]) + a2 * b[2];
    }

    /** {@code a @ b} for two 3-vectors, left to right from +0.0. */
    public static double dot3(double[] a, double[] b) {
        return ((0.0 + a[0] * b[0]) + a[1] * b[1]) + a[2] * b[2];
    }

    /**
     * One row of a matrix-vector product, {@code (M, 3) @ (3,)}, as numpy's BLAS took it: the products fused in the
     * order 1, 0, 2.
     */
    public static double gemv3(double[] row, double[] x) {
        return 0.0 + Fma.fma(row[2], x[2], Fma.fma(row[0], x[0], row[1] * x[1]));
    }

    /** The length of a 3-vector: the root of its dot product with itself. */
    public static double norm3(double[] a) {
        return Math.sqrt(dot3(a, a));
    }

    /** The cross product as numpy takes it: each element one product less the other, neither fused. */
    public static double[] cross3(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
}
