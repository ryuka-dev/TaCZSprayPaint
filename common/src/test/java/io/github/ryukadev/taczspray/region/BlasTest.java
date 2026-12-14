package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BlasTest {
    private static long bits(double d) {
        return Double.doubleToRawLongBits(d);
    }

    @Test
    void matrixTimesMatrix() {
        double[] a = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
        double[] id = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        assertArrayEquals(a, Blas.mm4(a, id), 0.0);
        assertArrayEquals(a, Blas.mm4(id, a), 0.0);
        assertEquals(90, Blas.mm4(a, a)[0], 0.0);   // 1+10+27+52
    }

    /** One rounding where the library rounds once: the fused chain, not four products added. */
    @Test
    void fusedAsTheLibrary() {
        double e = 0x1p-30;
        double[] a = {-1, 0, 0, 1 + e, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        double[] b = {1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1 - e, 0, 0, 0};
        // -1 + (1+e)(1-e) = -e^2: exact with the last product fused, nought with it rounded first
        assertEquals(-e * e, Blas.mm4(a, b)[0], 0.0);
    }

    /** The library's sums start from +0.0: products that are all -0.0 make +0.0. */
    @Test
    void noNegativeNought() {
        double[] a = {-0.0, -0.0, -0.0, -0.0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        double[] b = {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0};
        assertEquals(bits(0.0), bits(Blas.mm4(a, b)[0]));
        assertEquals(bits(0.0), bits(Blas.mv4(a, 1, 1, 1, 1)[0]));
        assertEquals(bits(0.0), bits(Blas.dot3(new double[]{-0.0, -0.0, -0.0}, new double[]{1, 1, 1})));
    }

    @Test
    void matrixTimesPoint() {
        double[] m = {1, 0, 0, 5, 0, 2, 0, 6, 0, 0, 3, 7, 0, 0, 0, 1};
        assertArrayEquals(new double[]{6, 8, 10}, Blas.mv4(m, 1, 1, 1, 1), 0.0);
    }

    @Test
    void vectors() {
        assertEquals(32, Blas.dot3(new double[]{1, 2, 3}, new double[]{4, 5, 6}), 0.0);
        assertEquals(5, Blas.norm3(new double[]{3, 0, 4}), 0.0);
        assertArrayEquals(new double[]{0, 0, 1}, Blas.cross3(new double[]{1, 0, 0}, new double[]{0, 1, 0}), 0.0);
        // numpy's cross, products not fused and no sum from +0.0: z = a0*b1 - a1*b0 = -0.0 - 0.0 = -0.0
        double[] c = Blas.cross3(new double[]{-1, 0, 0}, new double[]{1, 0, 0});
        assertEquals(bits(-0.0), bits(c[2]));
    }
}
