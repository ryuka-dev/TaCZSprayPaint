package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Gelsd32Test {
    private static void same(String a, String b, double[] got) {
        assertEquals(Double.parseDouble(a), got[0], 0.0);
        assertEquals(Double.parseDouble(b), got[1], 0.0);
        assertEquals(Double.doubleToRawLongBits(Double.parseDouble(a)), Double.doubleToRawLongBits(got[0]));
        assertEquals(Double.doubleToRawLongBits(Double.parseDouble(b)), Double.doubleToRawLongBits(got[1]));
    }

    /** The answers of numpy 2.0.2's lstsq (OpenBLAS 0.3.27) for these small systems. */
    @Test
    void asTheLibraryAnswers() {
        same("0x1.0000000000000p-2", "0x1.0000000000000p-1",
                Gelsd32.solve(new double[]{1, 0, 0}, new double[]{0, 1, 0}, new double[]{0.25, 0.5, 7}));
        same("0x1.1eb851eb851edp-2", "-0x1.47ae147ae1477p-5",
                Gelsd32.solve(new double[]{0, 3, 4}, new double[]{0, -4, 3}, new double[]{1, 1, 1}));
        same("0x1.a61fad7d9b130p-2", "0x1.b7114fee51c59p-3",
                Gelsd32.solve(new double[]{1, 2, 3}, new double[]{-2, 0.5, 1}, new double[]{0.1, -0.7, 2.5}));
        same("0x1.8000000000000p-3", "0x1.0000000000000p-1",
                Gelsd32.solve(new double[]{16, 0, 0}, new double[]{0, 0, -2}, new double[]{3, 9, -1}));
    }

    /** Edges in one line: the smallest-norm answer, the small singular value cut. */
    @Test
    void parallelEdges() {
        same("0x1.999999999999ap-4", "0x1.999999999999ap-3",
                Gelsd32.solve(new double[]{1, 0, 0}, new double[]{2, 0, 0}, new double[]{0.5, 0.5, 0}));
        same("0x0.0p+0", "0x1.999999999999ap-3",
                Gelsd32.solve(new double[]{0, 0, 0}, new double[]{0, 1, 0}, new double[]{0.3, 0.2, 0.1}));
    }

    /** A matrix of noughts: noughts, as dgelsd returns before anything else. */
    @Test
    void noughtMatrix() {
        same("0x0.0p+0", "0x0.0p+0",
                Gelsd32.solve(new double[]{0, 0, 0}, new double[]{0, 0, 0}, new double[]{1, 2, 3}));
    }

    /**
     * Columns whose squares would underflow or overflow a double: the library's norm does not, and neither does this
     * (numpy's answers).
     */
    @Test
    void normsOfTinyAndHugeColumns() {
        same("0x1.642c8590b2161p-4", "0x1.21642c8590b21p-2",
                Gelsd32.solve(new double[]{1e-160, 2e-160, 0}, new double[]{0, 1e-160, 3e-160},
                        new double[]{1e-160, 0, 1e-160}));
        same("0x1.642c8590b2165p-4", "0x1.21642c8590b22p-2",
                Gelsd32.solve(new double[]{1e160, 2e160, 0}, new double[]{0, 1e160, 3e160},
                        new double[]{1e160, 0, 1e160}));
        same("0x1.eb851eb851ebcp-3", "0x1.0000000000000p+0",
                Gelsd32.solve(new double[]{3e-200, 0, 4e-200}, new double[]{0, 1e-200, 0},
                        new double[]{2e-200, 1e-200, 0}));
    }

    /** Its refusal is the package's one failure, so a caller catches one kind. */
    @Test
    void aRefusalIsABadModel() {
        BadModelException e = assertThrows(BadModelException.class,
                () -> Gelsd32.solve(new double[]{1, 0, 0}, new double[]{0, 1, 0}, new double[]{0x1p-1000, 0, 0}));
        assertTrue(e instanceof Gelsd32.OutsideCopiedPath);
    }

    @Test
    void refusesWhatItDoesNotCopy() {
        assertThrows(Gelsd32.OutsideCopiedPath.class,
                () -> Gelsd32.solve(new double[]{1, 0, 0}, new double[]{0, 1, 0}, new double[]{0x1p-1000, 0, 0}));
        assertThrows(Gelsd32.OutsideCopiedPath.class,
                () -> Gelsd32.solve(new double[]{0x1p-980, 0, 0}, new double[]{0, 1e-300, 0}, new double[]{1, 0, 0}));
        assertThrows(Gelsd32.OutsideCopiedPath.class,
                () -> Gelsd32.solve(new double[]{Double.NaN, 0, 0}, new double[]{0, 1, 0}, new double[]{1, 2, 3}));
        assertThrows(Gelsd32.OutsideCopiedPath.class,
                () -> Gelsd32.solve(new double[]{1e300, 0, 0}, new double[]{0, 1e300, 0}, new double[]{1, 2, 3}));
    }

    /** Close to the exact least squares answer (the normal equations in exact arithmetic) on full-rank systems. */
    @Test
    void closeToTheExactAnswer() {
        Random r = new Random(7);
        MathContext mc = MathContext.DECIMAL128;
        for (int k = 0; k < 2000; k++) {
            double[] a = new double[3];
            double[] b = new double[3];
            double[] p = new double[3];
            for (int i = 0; i < 3; i++) {
                a[i] = r.nextDouble() * 2 - 1;
                b[i] = r.nextDouble() * 2 - 1;
                p[i] = r.nextDouble() * 10 - 5;
            }
            BigDecimal aa = dot(a, a), ab = dot(a, b), bb = dot(b, b), ap = dot(a, p), bp = dot(b, p);
            BigDecimal det = aa.multiply(bb).subtract(ab.multiply(ab));
            if (det.abs().compareTo(new BigDecimal("1e-3")) < 0) {
                continue;
            }
            double x = bb.multiply(ap).subtract(ab.multiply(bp)).divide(det, mc).doubleValue();
            double y = aa.multiply(bp).subtract(ab.multiply(ap)).divide(det, mc).doubleValue();
            double[] got = Gelsd32.solve(a, b, p);
            assertArrayEquals(new double[]{x, y}, got, 1e-9 * (1 + Math.abs(x) + Math.abs(y)), "case " + k);
        }
    }

    @Test
    void leavesItsInputAlone() {
        double[] a = {1, 2, 3};
        double[] b = {-2, 0.5, 1};
        double[] p = {0.1, -0.7, 2.5};
        Gelsd32.solve(a, b, p);
        assertArrayEquals(new double[]{1, 2, 3}, a, 0.0);
        assertArrayEquals(new double[]{-2, 0.5, 1}, b, 0.0);
        assertTrue(p[0] == 0.1 && p[1] == -0.7 && p[2] == 2.5);
    }

    /**
     * The solver that keeps its steps in fields gives what the one written with arrays gave ({@link Gelsd32Arrays}),
     * to the last bit, refusals included: on the shapes faces have (edges along the axes, so many noughts and -0.0),
     * on parallel and nearly parallel edges, and on numbers of every size.
     */
    @Test
    void theSameAsWrittenWithArrays() {
        java.util.SplittableRandom r = new java.util.SplittableRandom(5);
        Gelsd32 g = new Gelsd32();
        long refused = 0;
        for (int k = 0; k < 2_000_000; k++) {
            int shape = k % 5;
            double[] a = new double[3];
            double[] b = new double[3];
            double[] p = new double[3];
            for (int i = 0; i < 3; i++) {
                a[i] = pick(r, shape);
                b[i] = pick(r, shape);
                p[i] = pick(r, shape);
            }
            if (shape == 4) {
                double s = r.nextDouble() * 4 - 2;
                for (int i = 0; i < 3; i++) {
                    b[i] = a[i] * s + (r.nextInt(4) == 0 ? Math.scalb(r.nextDouble() - 0.5, -r.nextInt(20, 60)) : 0.0);
                }
            }
            String want;
            try {
                double[] x = Gelsd32Arrays.solve(a, b, p);
                want = Double.doubleToRawLongBits(x[0]) + " " + Double.doubleToRawLongBits(x[1]);
            } catch (Gelsd32Arrays.Refused e) {
                want = "refused: " + e.getMessage();
                refused++;
            }
            String got;
            try {
                g.solve(a, b, p[0], p[1], p[2]);
                got = Double.doubleToRawLongBits(g.a()) + " " + Double.doubleToRawLongBits(g.b());
            } catch (Gelsd32.OutsideCopiedPath e) {
                got = "refused: " + e.getMessage();
            }
            if (!want.equals(got)) {
                assertEquals(want, got, java.util.Arrays.toString(a) + " " + java.util.Arrays.toString(b) + " "
                        + java.util.Arrays.toString(p));
            }
        }
        assertTrue(refused > 0, "some refusals were tried");
    }

    private static double pick(java.util.SplittableRandom r, int shape) {
        switch (shape) {
            case 0:   // a face's edges and points: whole and sixteenths, noughts of both signs
                int k = r.nextInt(6);
                if (k == 0) {
                    return 0.0;
                }
                if (k == 1) {
                    return -0.0;
                }
                return (r.nextInt(-512, 512)) / 16.0;
            case 1:
                return r.nextDouble() * 2 - 1;
            case 2:   // every size
                return Math.scalb(r.nextDouble() * 2 - 1, r.nextInt(-1100, 1030));
            case 3:   // near the edges of the copied path
                return Math.scalb(r.nextDouble() * 2 - 1, r.nextInt(-1000, -940) * (r.nextBoolean() ? 1 : -1));
            default:
                return r.nextDouble() * 64 - 32;
        }
    }

    private static BigDecimal dot(double[] a, double[] b) {
        BigDecimal s = BigDecimal.ZERO;
        for (int i = 0; i < 3; i++) {
            s = s.add(new BigDecimal(a[i]).multiply(new BigDecimal(b[i])));
        }
        return s;
    }
}
