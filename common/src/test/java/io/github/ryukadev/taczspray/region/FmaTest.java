package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The software fused multiply-add ({@link Fma#soft}) is {@link Math#fma} to the last bit: on the shapes the region
 * generator gives it, on the cases rounding is hard for (heavy cancellation, products half way between two doubles),
 * and over the whole range, zeros, subnormals, infinities and NaN included.
 */
class FmaTest {
    private static long bad;
    private static String first;

    private static void check(double a, double b, double c) {
        double want = Math.fma(a, b, c);
        double got = Fma.soft(a, b, c);
        boolean same = Double.isNaN(want) ? Double.isNaN(got)
                : Double.doubleToRawLongBits(want) == Double.doubleToRawLongBits(got);
        if (!same && bad++ == 0) {
            first = Double.toHexString(a) + " " + Double.toHexString(b) + " " + Double.toHexString(c) + ": "
                    + Double.toHexString(got) + ", not " + Double.toHexString(want);
        }
    }

    private static void none() {
        long n = bad;
        String f = first;
        bad = 0;
        first = null;
        assertEquals(0, n, f);
    }

    @Test
    void theGeneratorsShapes() {
        SplittableRandom r = new SplittableRandom(11);
        for (int i = 0; i < 1_000_000; i++) {
            // a model coordinate times a normal rounded to four decimals, plus an earlier such product
            double a = r.nextDouble() * 64 - 32;
            double b = Math.rint((r.nextDouble() * 2 - 1) * 1e4) / 1e4;
            double c = (r.nextDouble() * 64 - 32) * (Math.rint((r.nextDouble() * 2 - 1) * 1e4) / 1e4);
            check(a, b, c);
            // rotations and reflections of unit size
            check(r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1);
        }
        none();
    }

    @Test
    void cancellationAndTies() {
        SplittableRandom r = new SplittableRandom(12);
        for (int i = 0; i < 1_000_000; i++) {
            double a = r.nextDouble() * 32 - 16;
            double b = r.nextDouble() * 2 - 1;
            check(a, b, -(a * b) + Math.scalb(r.nextDouble() - 0.5, -60 + r.nextInt(0, 50)));
            check(a, b, -(a * b));
            // short significands: products exactly half way between two doubles
            double p = (r.nextInt(1 << 20) - (1 << 19)) / 16.0;
            double q = (r.nextInt(20001) - 10000) / 1e4;
            double c = Math.scalb((double) r.nextLong(1L << 53), r.nextInt(-80, 10)) * (r.nextBoolean() ? 1 : -1);
            check(p, q, c);
            double h = 1 + Math.scalb((double) r.nextInt(1 << 26), -26);
            check(h, h, Math.scalb(r.nextBoolean() ? 1.0 : -1.0, -r.nextInt(50, 200)));
        }
        none();
    }

    @Test
    void theWholeRange() {
        SplittableRandom r = new SplittableRandom(13);
        for (int i = 0; i < 2_000_000; i++) {
            check(any(r), any(r), any(r));
            double a = any(r);
            double b = any(r);
            check(a, b, -(a * b));
            check(a, b, Math.scalb(-(a * b), -r.nextInt(0, 120)));
        }
        none();
    }

    @Test
    void specialValues() {
        double[] v = {0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MIN_NORMAL, -Double.MIN_NORMAL,
                Double.MAX_VALUE, -Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN,
                1.0, -1.0, 0x1.0p-400, 0x1.0p400, 0x1.fffffffffffffp-401, 0x1.0p-1022 * 3, 0x1.8p511, -0x1.8p-537,
                Math.nextUp(1.0), Math.nextDown(1.0), 0x1.0p-537, 0x1.0p537, 3.0, -0.1};
        for (double a : v) {
            for (double b : v) {
                for (double c : v) {
                    check(a, b, c);
                }
            }
        }
        none();
    }

    /** Any double, most of them finite and spread over every exponent. */
    private static double any(SplittableRandom r) {
        int k = r.nextInt(100);
        if (k == 0) {
            return r.nextBoolean() ? 0.0 : -0.0;
        }
        if (k == 1) {
            return Double.longBitsToDouble(r.nextLong(1, 1L << 52)) * (r.nextBoolean() ? 1 : -1);   // subnormal
        }
        double m = 1 + r.nextDouble();
        if (k < 10) {
            m = 1 + Math.scalb((double) r.nextInt(1 << 12), -12);   // few significant bits
        }
        return Math.scalb(m, r.nextInt(-1074, 1024)) * (r.nextBoolean() ? 1 : -1);
    }
}
