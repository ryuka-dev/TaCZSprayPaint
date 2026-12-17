package io.github.ryukadev.taczspray.region;

/**
 * Least squares for a 3 by 2 system, {@code x} minimizing {@code |[ea eb] x - rhs|}, operation for operation as
 * LAPACK's {@code dgelsd} (3.11, through numpy's {@code linalg.lstsq} with its default {@code rcond}) takes it on such a
 * system, with the level-1 kernels of the OpenBLAS build the shipped regions were computed with: a Householder QR,
 * the 2 by 2 bidiagonal's singular value decomposition ({@code dlasv2}), the small path of {@code dlalsd}. Only
 * additions, multiplications, divisions, {@link Math#sqrt}, {@link Fma#fma} (the same as {@link Math#fma}), {@link Math#abs} and comparisons are
 * used, each the same to the last bit on every Java 17 or later; Fortran's {@code SIGN} and {@code MAX} are written out,
 * as {@link Math#max} treats -0.0 otherwise.
 *
 * <p>Where {@code dgelsd} would take a path not copied here (values so small or so large that it rescales them, or not
 * finite), {@link #solve} throws {@link OutsideCopiedPath} instead of computing something else.
 */
public final class Gelsd32 {
    /** {@code dlamch('E')}. */
    private static final double EPS = 0x1.0p-53;
    /** {@code dlamch('S')}. */
    private static final double SFMIN = 0x1.0p-1022;
    /** {@code dlarfg}'s {@code SAFMIN}: below it, it rescales. */
    private static final double SAFMIN = SFMIN / EPS;
    /** {@code dbdsqr}'s {@code TOL = TOLMUL * EPS}, {@code TOLMUL = max(10, min(100, EPS^(-1/8)))}. */
    private static final double TOL = 0x1.8ace5422aa0dbp-47;
    /** {@code dbdsqr}'s lower bound of the threshold, {@code MAXITR * (N * (N * UNFL))}. */
    private static final double THRESH_MIN = 0x1.8p-1018;
    /** numpy's default {@code rcond}: machine epsilon times the larger dimension. */
    private static final double RCOND = 0x1.8p-51;
    private static final double SQRT2 = 0x1.6a09e667f3bcdp0;
    /** {@code dgelsd}'s {@code SMLNUM = dlamch('S') / dlamch('P')} and {@code BIGNUM = 1 / SMLNUM}: outside them it rescales. */
    private static final double SMLNUM = 0x1.0p-970;
    private static final double BIGNUM = 0x1.0p970;

    private Gelsd32() {
    }

    /**
     * {@code dgelsd} would leave the path copied here for these numbers. A {@link BadModelException}: deterministic,
     * as the same numbers always take the same path.
     */
    public static final class OutsideCopiedPath extends BadModelException {
        OutsideCopiedPath(String why) {
            super(why);
        }
    }

    /**
     * @return {a, b}
     * @throws OutsideCopiedPath for numbers {@code dgelsd} would take another path for
     */
    public static double[] solve(double[] ea, double[] eb, double[] rhs) {
        for (double[] v : new double[][]{ea, eb, rhs}) {
            for (double x : v) {
                if (!Double.isFinite(x)) {
                    throw new OutsideCopiedPath("not finite");
                }
            }
        }
        // dgelsd's own scaling of the matrix and of the right-hand side (by their largest entries) is not copied
        double anrm = Math.max(largest(ea), largest(eb));
        double bnrm = largest(rhs);
        if (anrm == 0.0) {
            return new double[]{0.0, 0.0};
        }
        if (anrm < SMLNUM || anrm > BIGNUM || (bnrm != 0.0 && (bnrm < SMLNUM || bnrm > BIGNUM))) {
            throw new OutsideCopiedPath("rescaled by dgelsd");
        }
        double[] a1 = ea.clone();
        double[] a2 = eb.clone();
        double[] b = rhs.clone();
        // dgeqr2: the first column's reflector, applied to the second; then the second's
        double[] h1 = dlarfg(a1[0], new double[]{a1[1], a1[2]});
        double beta1 = h1[0];
        double tau1 = h1[1];
        double[] v1 = {1.0, h1[2], h1[3]};
        a2 = dlarfLeft(v1, tau1, a2);
        double[] h2 = dlarfg(a2[1], new double[]{a2[2]});
        double beta2 = h2[0];
        double tau2 = h2[1];
        double[] v2 = {1.0, h2[2]};
        double r11 = beta1;
        double r12 = a2[0];
        double r22 = beta2;
        // dorm2r (left, transposed): H1 then H2 on the right-hand side
        b = dlarfLeft(v1, tau1, b);
        double[] lower = dlarfLeft(v2, tau2, new double[]{b[1], b[2]});
        double[] c = {b[0], lower[0]};
        // dgebd2 on the upper triangular R takes no reflectors: d = (r11, r22), e = r12
        double[] d = {r11, r22};
        double e = r12;
        // dlalsd: scaled by the largest
        double orgnrm = max(max(Math.abs(d[1]), Math.abs(d[0])), Math.abs(e));
        if (orgnrm == 0.0) {
            return new double[]{0.0, 0.0};
        }
        if (orgnrm < SFMIN || orgnrm > 0x1.0p1022) {
            throw new OutsideCopiedPath("dlascl would scale in steps");
        }
        double down = 1.0 / orgnrm;
        d = new double[]{d[0] * down, d[1] * down};
        e = e * down;
        double[][] vt = {{1.0, 0.0}, {0.0, 1.0}};
        // dbdsqr, n = 2
        double sminoa = Math.abs(d[0]);
        if (sminoa != 0.0) {
            double mu = sminoa;
            mu = Math.abs(d[1]) * (mu / (mu + Math.abs(e)));
            sminoa = min(sminoa, mu);
        }
        sminoa = sminoa / SQRT2;
        double thresh = max(TOL * sminoa, THRESH_MIN);
        if (Math.abs(e) <= thresh) {
            e = 0.0;
        } else {
            double[] sv = dlasv2(d[0], e, d[1]);
            double sigmn = sv[0];
            double sigmx = sv[1];
            double sinr = sv[2];
            double cosr = sv[3];
            double sinl = sv[4];
            double cosl = sv[5];
            d = new double[]{sigmx, sigmn};
            for (int j = 0; j < 2; j++) {
                double[] r = drot(vt[0][j], vt[1][j], cosr, sinr);
                vt[0][j] = r[0];
                vt[1][j] = r[1];
            }
            double[] r = drot(c[0], c[1], cosl, sinl);
            c[0] = r[0];
            c[1] = r[1];
        }
        for (int k = 0; k < 2; k++) {
            if (d[k] < 0.0) {
                d[k] = -d[k];
                vt[k] = new double[]{-vt[k][0], -vt[k][1]};
            }
        }
        // dbdsqr sorts decreasing (its scan takes <=), then dlasdq's sort to ascending
        int isub = 0;
        double smin = d[0];
        if (d[1] <= smin) {
            isub = 1;
        }
        if (isub != 1) {
            swap(d, vt, c);
        }
        if (d[1] < d[0]) {
            swap(d, vt, c);
        }
        // dlalsd's small path: below rcond times the largest, a singular value counts as nought
        double tol = RCOND * Math.abs(Math.abs(d[0]) >= Math.abs(d[1]) ? d[0] : d[1]);
        for (int k = 0; k < 2; k++) {
            if (d[k] <= tol) {
                c[k] = 0.0;
            } else {
                if (d[k] < SFMIN) {
                    throw new OutsideCopiedPath("dlascl would scale in steps");
                }
                c[k] = c[k] * (1.0 / d[k]);
            }
        }
        // dgemm (transposed, plain), its output zeroed first; then scaled back
        double[] w = new double[2];
        for (int j = 0; j < 2; j++) {
            w[j] = 0.0 + Fma.fma(vt[1][j], c[1], vt[0][j] * c[0]);
        }
        return new double[]{w[0] * down, w[1] * down};
    }

    private static double largest(double[] v) {
        return Math.max(Math.max(Math.abs(v[0]), Math.abs(v[1])), Math.abs(v[2]));
    }

    private static void swap(double[] d, double[][] vt, double[] c) {
        double t = d[0];
        d[0] = d[1];
        d[1] = t;
        double[] row = vt[0];
        vt[0] = vt[1];
        vt[1] = row;
        t = c[0];
        c[0] = c[1];
        c[1] = t;
    }

    /** Fortran's {@code SIGN(a, b)}: |a| with b's sign, -0.0 counting as negative. */
    private static double sign(double a, double b) {
        return b > 0 || (b == 0 && Math.copySign(1.0, b) > 0) ? Math.abs(a) : -Math.abs(a);
    }

    /** Python's {@code max(a, b)}: b only when it is greater. */
    private static double max(double a, double b) {
        return b > a ? b : a;
    }

    /** Python's {@code min(a, b)}: b only when it is less. */
    private static double min(double a, double b) {
        return b < a ? b : a;
    }

    /**
     * OpenBLAS's {@code dnrm2} on one or two elements: the squares added in order, but over the elements brought to
     * the largest one's binary exponent first, so that small and large elements neither underflow nor overflow when
     * squared (the kernel works in extended range). Scaling by a power of two is exact, so in the range where squaring
     * is safe this is the plain sum of squares, to the last bit.
     */
    private static double dnrm2(double[] x) {
        if (x.length == 1) {
            return Math.abs(x[0]);
        }
        double m = 0.0;
        for (double v : x) {
            m = Math.max(m, Math.abs(v));
        }
        if (m == 0.0) {
            return 0.0;
        }
        int k = -Math.getExponent(m);
        double s = 0.0;
        for (double v : x) {
            double y = Math.scalb(v, k);
            s = s + y * y;
        }
        return Math.scalb(Math.sqrt(s), -k);
    }

    private static double dlapy2(double x, double y) {
        double xa = Math.abs(x);
        double ya = Math.abs(y);
        double w = xa >= ya ? xa : ya;
        double z = xa >= ya ? ya : xa;
        if (z == 0.0) {
            return w;
        }
        double t = z / w;
        return w * Math.sqrt(1.0 + t * t);
    }

    /** {@code dlarfg}: {beta (the new alpha), tau, x scaled...}. */
    private static double[] dlarfg(double alpha, double[] x) {
        double[] out = new double[2 + x.length];
        double xnorm = dnrm2(x);
        if (xnorm == 0.0) {
            out[0] = alpha;
            out[1] = 0.0;
            System.arraycopy(x, 0, out, 2, x.length);
            return out;
        }
        double beta = -sign(dlapy2(alpha, xnorm), alpha);
        if (Math.abs(beta) < SAFMIN) {
            throw new OutsideCopiedPath("dlarfg would rescale");
        }
        double tau = (beta - alpha) / beta;
        double sc = 1.0 / (alpha - beta);
        out[0] = beta;
        out[1] = tau;
        for (int i = 0; i < x.length; i++) {
            out[2 + i] = x[i] * sc;
        }
        return out;
    }

    /** OpenBLAS's {@code dgemv} (transposed) on a column of one to three rows. */
    private static double dgemvT(double[] col, double[] v, int m) {
        if (m == 3) {
            return Fma.fma(col[2], v[2], Fma.fma(col[0], v[0], col[1] * v[1]));
        }
        if (m == 2) {
            return Fma.fma(col[0], v[0], col[1] * v[1]);
        }
        return col[0] * v[0];
    }

    /** {@code dlarf} from the left on one column: {@code (I - tau v v^T) col}, with its scan for the last non-zeros. */
    private static double[] dlarfLeft(double[] v, double tau, double[] col) {
        if (tau == 0.0) {
            return col;
        }
        int lastv = v.length;
        while (lastv > 0 && v[lastv - 1] == 0.0) {
            lastv--;
        }
        if (lastv == 0) {
            return col;
        }
        boolean any = false;
        for (int k = 0; k < lastv; k++) {
            any |= col[k] != 0.0;
        }
        if (!any) {
            return col;
        }
        double w = dgemvT(col, v, lastv) + 0.0;
        double t = (-tau) * w;
        double[] out = col.clone();
        for (int k = 0; k < lastv; k++) {
            out[k] = col[k] + t * v[k];
        }
        return out;
    }

    /** {c x + s y, c y - s x}, as OpenBLAS's {@code drot} takes them. */
    private static double[] drot(double x, double y, double c, double s) {
        return new double[]{Fma.fma(c, x, s * y), Fma.fma(c, y, -(s * x))};
    }

    /** {@code dlasv2}: {ssmin, ssmax, snr, csr, snl, csl} of the upper triangular [[f, g], [0, h]]. */
    private static double[] dlasv2(double f, double g, double h) {
        double ft = f;
        double fa = Math.abs(ft);
        double ht = h;
        double ha = Math.abs(h);
        int pmax = 1;
        boolean swap = ha > fa;
        if (swap) {
            pmax = 3;
            double t = ft;
            ft = ht;
            ht = t;
            t = fa;
            fa = ha;
            ha = t;
        }
        double gt = g;
        double ga = Math.abs(gt);
        double ssmin;
        double ssmax;
        double clt;
        double crt;
        double slt;
        double srt;
        if (ga == 0.0) {
            ssmin = ha;
            ssmax = fa;
            clt = 1.0;
            crt = 1.0;
            slt = 0.0;
            srt = 0.0;
        } else {
            boolean gasmal = true;
            ssmin = 0.0;
            ssmax = 0.0;
            clt = 0.0;
            crt = 0.0;
            slt = 0.0;
            srt = 0.0;
            if (ga > fa) {
                pmax = 2;
                if ((fa / ga) < EPS) {
                    gasmal = false;
                    ssmax = ga;
                    if (ha > 1.0) {
                        ssmin = fa / (ga / ha);
                    } else {
                        ssmin = (fa / ga) * ha;
                    }
                    clt = 1.0;
                    slt = ht / gt;
                    srt = 1.0;
                    crt = ft / gt;
                }
            }
            if (gasmal) {
                double dd = fa - ha;
                double l = dd == fa ? 1.0 : dd / fa;
                double m = gt / ft;
                double t = 2.0 - l;
                double mm = m * m;
                double tt = t * t;
                double s = Math.sqrt(tt + mm);
                double r = l == 0.0 ? Math.abs(m) : Math.sqrt(l * l + mm);
                double a = 0.5 * (s + r);
                ssmin = ha / a;
                ssmax = fa * a;
                if (mm == 0.0) {
                    if (l == 0.0) {
                        t = sign(2.0, ft) * sign(1.0, gt);
                    } else {
                        t = gt / sign(dd, ft) + m / t;
                    }
                } else {
                    t = (m / (s + t) + m / (r + l)) * (1.0 + a);
                }
                l = Math.sqrt(t * t + 4.0);
                crt = 2.0 / l;
                srt = t / l;
                clt = (crt + srt * m) / a;
                slt = (ht / ft) * srt / a;
            }
        }
        double csl;
        double snl;
        double csr;
        double snr;
        if (swap) {
            csl = srt;
            snl = crt;
            csr = slt;
            snr = clt;
        } else {
            csl = clt;
            snl = slt;
            csr = crt;
            snr = srt;
        }
        double tsign;
        if (pmax == 1) {
            tsign = sign(1.0, csr) * sign(1.0, csl) * sign(1.0, f);
        } else if (pmax == 2) {
            tsign = sign(1.0, snr) * sign(1.0, csl) * sign(1.0, g);
        } else {
            tsign = sign(1.0, snr) * sign(1.0, snl) * sign(1.0, h);
        }
        ssmax = sign(ssmax, tsign);
        ssmin = sign(ssmin, tsign * sign(1.0, f) * sign(1.0, h));
        return new double[]{ssmin, ssmax, snr, csr, snl, csl};
    }
}
