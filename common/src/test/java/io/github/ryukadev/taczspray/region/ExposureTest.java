package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExposureTest {
    /** The cube [0, 2]^3: its six planes as Hull3 gives them. */
    private static final double[][] CUBE = Hull3.of(new double[][]{
            {0, 0, 0}, {0, 0, 2}, {0, 2, 0}, {0, 2, 2}, {2, 0, 0}, {2, 0, 2}, {2, 2, 0}, {2, 2, 2}}).planes();

    private static double at(double x, double y, double z) {
        return Exposure.of(new double[][]{{x, y, z}}, CUBE)[0];
    }

    @Test
    void outlineEdgesAndRecesses() {
        // on a face, 1 from the next plane: fully exposed, a third of the edge bonus
        assertEquals(1 * (0.35 + 0.65 * (1 - 1 / 1.5)), at(1, 1, 2), 0.0);
        // on an edge: both planes at 0
        assertEquals(1.0, at(1, 2, 2), 0.0);
        // deeper than 0.75 under the outline: not exposed
        assertEquals(0.0, at(1, 1, 1), 0.0);
        // half way to that depth, on the face's middle line at 1 from the sides
        double half = Exposure.of(new double[][]{{1, 1, 2 - 0.375}}, CUBE)[0];
        assertEquals(0.5 * (0.35 + 0.65 * (1 - 1 / 1.5)), half, 1e-15);
    }

    /**
     * The distance is the library's fused order ({@code fma(z, nz, fma(y, ny, x * nx)) + offset}): on random places,
     * the exposure is that, and on some of them adding three rounded products would give another.
     */
    @Test
    void fusedDistance() {
        java.util.Random rnd = new java.util.Random(3);
        int differs = 0;
        for (int i = 0; i < 20000; i++) {
            double[] p = {rnd.nextDouble() * 4 - 2, rnd.nextDouble() * 4 - 2, rnd.nextDouble() * 4 - 2};
            double[] n = {rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5};
            double[][] planes = {{n[0], n[1], n[2], 0.3}, {0, 0, -1, -100}};
            double fused = Math.fma(p[2], n[2], Math.fma(p[1], n[1], p[0] * n[0])) + 0.3;
            double single = Math.fma(p[2], n[2], Math.fma(p[0], n[0], p[1] * n[1])) + 0.3;
            double plain = ((p[0] * n[0] + p[1] * n[1]) + p[2] * n[2]) + 0.3;
            // two places: the matrix product's order; one place alone: the matrix-vector product's
            assertEquals(expose(fused), Exposure.of(new double[][]{p, {9, 9, -9}}, planes)[0], 0.0);
            assertEquals(expose(single), Exposure.of(new double[][]{p}, planes)[0], 0.0);
            if (expose(plain) != expose(fused) && expose(single) != expose(fused)) {
                differs++;
            }
        }
        assertTrue(differs > 0, "the order never mattered: the test proves nothing");
    }

    /** One place with its nearest plane at {@code v} and the second at -100 (no edge bonus). */
    private static double expose(double v) {
        return Math.min(Math.max(1 - -v / 0.75, 0), 1) * (0.35 + 0.65 * 0);
    }
}
