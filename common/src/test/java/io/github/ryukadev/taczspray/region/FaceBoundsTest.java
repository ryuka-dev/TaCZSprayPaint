package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@link FaceBounds} against solving: every point it passes over is one the least squares solves, without refusing,
 * to a place outside the face. Faces of every scale it takes, long and thin, slanted and near the axes; points off the
 * face's plane by nothing to far more than the face, and around its box's edges.
 */
class FaceBoundsTest {
    @Test
    void whatItPassesOverIsNeverOnTheFace() {
        SplittableRandom r = new SplittableRandom(20261217);
        Gelsd32 ls = new Gelsd32();
        RegionWork work = RegionWork.unpaused();
        long passedOver = 0;
        long usable = 0;
        for (int i = 0; i < 400_000; i++) {
            double scale = Math.scalb(1.0, r.nextInt(-190, 40));
            double[] v1 = {near(r, scale * 100), near(r, scale * 100), near(r, scale * 100)};
            double[] ea = direction(r, scale * Math.scalb(1.0, r.nextInt(-3, 4)));
            double[] eb = direction(r, scale * Math.scalb(1.0, r.nextInt(-3, 4)) * (r.nextInt(5) == 0 ? 1e-6 : 1));
            if (r.nextInt(4) == 0) {
                eb = plus(eb, times(ea, r.nextDouble(-2, 2)));   // slanted, now and then nearly parallel
            }
            double[][] v = {plus(v1, ea), v1, plus(v1, eb), plus(plus(v1, ea), eb)};
            Face f = Face.of(0, "b", v, 0, 0, 1, 1);
            FaceBounds box = new FaceBounds(f);
            if (box.usable()) {
                usable++;
            }
            for (int k = 0; k < 8; k++) {
                double a = r.nextDouble(-1.5, 2.5);
                double b = r.nextDouble(-1.5, 2.5);
                double off = r.nextInt(3) == 0 ? 0 : Math.scalb(r.nextDouble(-1, 1), r.nextInt(-60, 8)) * scale;
                double[] p = plus(plus(plus(v1, times(ea, a)), times(eb, b)), times(f.n(), off));
                if (!box.certainlyOff(p)) {
                    continue;
                }
                passedOver++;
                boolean in;
                try {
                    in = PaintRegion.inside(f, p, ls, work);
                } catch (Gelsd32.OutsideCopiedPath e) {
                    fail("passed over a point the least squares refuses: " + e.getMessage());
                    return;
                }
                assertFalse(in, "passed over a point on the face");
            }
        }
        assertTrue(usable > 100_000, "faces it takes: " + usable);
        assertTrue(passedOver > 200_000, "points passed over: " + passedOver);
    }

    private static double near(SplittableRandom r, double s) {
        return r.nextDouble(-s, s);
    }

    private static double[] direction(SplittableRandom r, double length) {
        double[] d;
        if (r.nextInt(3) == 0) {
            d = new double[3];
            d[r.nextInt(3)] = 1;   // along an axis
            d[r.nextInt(3)] += r.nextDouble(-1e-9, 1e-9);
        } else {
            d = new double[]{r.nextGaussian(), r.nextGaussian(), r.nextGaussian()};
        }
        double n = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        return times(d, length / n);
    }

    private static double[] plus(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static double[] times(double[] a, double s) {
        return new double[]{a[0] * s, a[1] * s, a[2] * s};
    }
}
