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

    /**
     * {@code (M, 3) @ (3,)} for M of 2 or more, as numpy 2.0.2 (OpenBLAS) computed it here: rows where both the plain
     * left-to-right sum and the fused order 0, 1, 2 come out otherwise. {row, x, numpy's result}. No default gun pack's
     * region depends on the order, so the gate would not catch a change to it.
     */
    @Test
    void matrixTimesVectorRowsAsNumpy() {
        double[][] gold = {
                {-0x1.13cf8e247f67cp-1, -0x1.8d51daca53712p-5, 0x1.d01d1553a250bp-4, -0x1.9e1fea263d5fbp-1,
                        0x1.0f970d5bd08b8p+0, -0x1.9d752f59df797p-1, 0x1.2bc91ba0cc978p-2},
                {-0x1.0033391b5620bp-2, 0x1.860605d574256p+0, -0x1.b64c2ba8e416bp-2, -0x1.c63a27f72de3dp-2,
                        0x1.2a875995b1b80p+0, 0x1.4e619dc0fd7e9p-1, 0x1.9baab8e47dbefp+0},
                {0x1.0d58272cb40c3p+0, -0x1.61dd987f55df7p-8, 0x1.2ab1178889675p-1, -0x1.3f7588a4a6ab3p-1,
                        0x1.a4aad2f689afbp-3, 0x1.f8d879ec70037p-2, -0x1.7ad72493b5552p-2},
                {0x1.0a31557400a18p-1, -0x1.089efab56c0d8p+0, -0x1.4453a15e8c11dp-4, -0x1.ff6c4d11bdb4ap+0,
                        -0x1.21a3eb8458bc2p+0, 0x1.738c46bccfc6ep-2, 0x1.a2582c7634057p-4},
                {0x1.eed228a5954abp-1, -0x1.202bb9a40edf3p-3, 0x1.1571cc83d5fe1p-1, 0x1.90194dd03f949p-1,
                        0x1.a9910232478e3p-1, 0x1.d7bf931956436p-1, 0x1.2336949bb0e8dp+0},
                {-0x1.b04cc7daef61bp+0, 0x1.a23f4862314a3p-1, -0x1.03d7da8b38962p+0, -0x1.0e13d6eb3aadfp+1,
                        0x1.0985aeb0eed39p-2, 0x1.6b9bf50960111p-5, 0x1.dd6b148f5c5c3p+1}};
        for (double[] g : gold) {
            double[] row = {g[0], g[1], g[2]};
            double[] x = {g[3], g[4], g[5]};
            assertEquals(bits(g[6]), bits(Blas.gemv3(row, x)));
        }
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
