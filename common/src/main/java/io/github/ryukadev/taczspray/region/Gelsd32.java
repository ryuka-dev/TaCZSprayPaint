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

    /** The answer of the last {@link #solve(double[], double[], double, double, double)}. */
    private double a;
    private double b;
    /** {@code dlasv2}'s answer. */
    private double ssmin;
    private double ssmax;
    private double snr;
    private double csr;
    private double snl;
    private double csl;
    /** The column a reflector is being applied to. */
    private double x0;
    private double x1;
    private double x2;

    /**
     * A solver: its fields hold the steps' values, so that solving allocates nothing. One thread at a time; the
     * answers are those of {@link #solve(double[], double[], double[])}, to the last bit.
     */
    public Gelsd32() {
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
        Gelsd32 g = new Gelsd32();
        g.solve(ea, eb, rhs[0], rhs[1], rhs[2]);
        return new double[]{g.a, g.b};
    }

    /** The first unknown of the last solve. */
    public double a() {
        return a;
    }

    /** The second unknown of the last solve. */
    public double b() {
        return b;
    }

    /**
     * Solves for {@code x} minimizing {@code |[ea eb] x - (r0, r1, r2)|}; {@link #a()} and {@link #b()} give it.
     *
     * @throws OutsideCopiedPath for numbers {@code dgelsd} would take another path for
     */
    public void solve(double[] ea, double[] eb, double r0, double r1, double r2) {
        if (!finite(ea) || !finite(eb) || !Double.isFinite(r0) || !Double.isFinite(r1) || !Double.isFinite(r2)) {
            throw new OutsideCopiedPath("not finite");
        }
        // dgelsd's own scaling of the matrix and of the right-hand side (by their largest entries) is not copied
        double anrm = Math.max(largest(ea[0], ea[1], ea[2]), largest(eb[0], eb[1], eb[2]));
        double bnrm = largest(r0, r1, r2);
        if (anrm == 0.0) {
            a = 0.0;
            b = 0.0;
            return;
        }
        if (anrm < SMLNUM || anrm > BIGNUM || (bnrm != 0.0 && (bnrm < SMLNUM || bnrm > BIGNUM))) {
            throw new OutsideCopiedPath("rescaled by dgelsd");
        }
        // dgeqr2: the first column's reflector (dlarfg), applied to the second; then the second's
        double alpha = ea[0];
        double beta1;
        double tau1;
        double v11;
        double v12;
        double xnorm = dnrm2(ea[1], ea[2]);
        if (xnorm == 0.0) {
            beta1 = alpha;
            tau1 = 0.0;
            v11 = ea[1];
            v12 = ea[2];
        } else {
            beta1 = -sign(dlapy2(alpha, xnorm), alpha);
            if (Math.abs(beta1) < SAFMIN) {
                throw new OutsideCopiedPath("dlarfg would rescale");
            }
            tau1 = (beta1 - alpha) / beta1;
            double sc = 1.0 / (alpha - beta1);
            v11 = ea[1] * sc;
            v12 = ea[2] * sc;
        }
        x0 = eb[0];
        x1 = eb[1];
        x2 = eb[2];
        dlarf3(v11, v12, tau1);
        double r12 = x0;
        double alpha2 = x1;
        double below = x2;
        double beta2;
        double tau2;
        double v21;
        double xnorm2 = Math.abs(below);   // dnrm2 of one element
        if (xnorm2 == 0.0) {
            beta2 = alpha2;
            tau2 = 0.0;
            v21 = below;
        } else {
            beta2 = -sign(dlapy2(alpha2, xnorm2), alpha2);
            if (Math.abs(beta2) < SAFMIN) {
                throw new OutsideCopiedPath("dlarfg would rescale");
            }
            tau2 = (beta2 - alpha2) / beta2;
            double sc = 1.0 / (alpha2 - beta2);
            v21 = below * sc;
        }
        double r11 = beta1;
        double r22 = beta2;
        // dorm2r (left, transposed): H1 then H2 on the right-hand side
        x0 = r0;
        x1 = r1;
        x2 = r2;
        dlarf3(v11, v12, tau1);
        double c0 = x0;
        double c1 = x1;
        double b2 = x2;
        if (tau2 != 0.0) {
            // dlarf from the left with v = (1, v21), its scan for the last non-zeros
            int lastv = v21 != 0.0 ? 2 : 1;
            if (c1 != 0.0 || (lastv > 1 && b2 != 0.0)) {
                double w = (lastv == 2 ? Fma.fma(c1, 1.0, b2 * v21) : c1 * 1.0) + 0.0;
                double t = (-tau2) * w;
                c1 = c1 + t * 1.0;
            }
        }
        // dgebd2 on the upper triangular R takes no reflectors: d = (r11, r22), e = r12
        double d0 = r11;
        double d1 = r22;
        double e = r12;
        // dlalsd: scaled by the largest
        double orgnrm = max(max(Math.abs(d1), Math.abs(d0)), Math.abs(e));
        if (orgnrm == 0.0) {
            a = 0.0;
            b = 0.0;
            return;
        }
        if (orgnrm < SFMIN || orgnrm > 0x1.0p1022) {
            throw new OutsideCopiedPath("dlascl would scale in steps");
        }
        double down = 1.0 / orgnrm;
        d0 = d0 * down;
        d1 = d1 * down;
        e = e * down;
        double vt00 = 1.0;
        double vt01 = 0.0;
        double vt10 = 0.0;
        double vt11 = 1.0;
        // dbdsqr, n = 2
        double sminoa = Math.abs(d0);
        if (sminoa != 0.0) {
            double mu = sminoa;
            mu = Math.abs(d1) * (mu / (mu + Math.abs(e)));
            sminoa = min(sminoa, mu);
        }
        sminoa = sminoa / SQRT2;
        double thresh = max(TOL * sminoa, THRESH_MIN);
        if (Math.abs(e) <= thresh) {
            e = 0.0;
        } else {
            dlasv2(d0, e, d1);
            d0 = ssmax;
            d1 = ssmin;
            // drot over each column of vt (cos csr, sin snr), then over c (csl, snl)
            double t0 = Fma.fma(csr, vt00, snr * vt10);
            double t1 = Fma.fma(csr, vt10, -(snr * vt00));
            vt00 = t0;
            vt10 = t1;
            t0 = Fma.fma(csr, vt01, snr * vt11);
            t1 = Fma.fma(csr, vt11, -(snr * vt01));
            vt01 = t0;
            vt11 = t1;
            t0 = Fma.fma(csl, c0, snl * c1);
            t1 = Fma.fma(csl, c1, -(snl * c0));
            c0 = t0;
            c1 = t1;
        }
        if (d0 < 0.0) {
            d0 = -d0;
            vt00 = -vt00;
            vt01 = -vt01;
        }
        if (d1 < 0.0) {
            d1 = -d1;
            vt10 = -vt10;
            vt11 = -vt11;
        }
        // dbdsqr sorts decreasing (its scan takes <=), then dlasdq's sort to ascending: each a swap of the two
        // singular values with their rows of vt and their elements of c
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 0 ? !(d1 <= d0) : d1 < d0) {
                double t = d0;
                d0 = d1;
                d1 = t;
                t = vt00;
                vt00 = vt10;
                vt10 = t;
                t = vt01;
                vt01 = vt11;
                vt11 = t;
                t = c0;
                c0 = c1;
                c1 = t;
            }
        }
        // dlalsd's small path: below rcond times the largest, a singular value counts as nought
        double tol = RCOND * Math.abs(Math.abs(d0) >= Math.abs(d1) ? d0 : d1);
        if (d0 <= tol) {
            c0 = 0.0;
        } else {
            if (d0 < SFMIN) {
                throw new OutsideCopiedPath("dlascl would scale in steps");
            }
            c0 = c0 * (1.0 / d0);
        }
        if (d1 <= tol) {
            c1 = 0.0;
        } else {
            if (d1 < SFMIN) {
                throw new OutsideCopiedPath("dlascl would scale in steps");
            }
            c1 = c1 * (1.0 / d1);
        }
        // dgemm (transposed, plain), its output zeroed first; then scaled back
        double w0 = 0.0 + Fma.fma(vt10, c1, vt00 * c0);
        double w1 = 0.0 + Fma.fma(vt11, c1, vt01 * c0);
        a = w0 * down;
        b = w1 * down;
    }

    /**
     * {@code dlarf} from the left with {@code v = (1, v1, v2)} on the column {@link #x0}, {@link #x1}, {@link #x2}:
     * {@code (I - tau v v^T) x}, with its scan for the last non-zeros of v and for a column of noughts, and OpenBLAS's
     * {@code dgemv} (transposed) for {@code v^T x}.
     */
    private void dlarf3(double v1, double v2, double tau) {
        if (tau == 0.0) {
            return;
        }
        int lastv = v2 != 0.0 ? 3 : v1 != 0.0 ? 2 : 1;
        if (!(x0 != 0.0 || (lastv > 1 && x1 != 0.0) || (lastv > 2 && x2 != 0.0))) {
            return;
        }
        double w;
        if (lastv == 3) {
            w = Fma.fma(x2, v2, Fma.fma(x0, 1.0, x1 * v1));
        } else if (lastv == 2) {
            w = Fma.fma(x0, 1.0, x1 * v1);
        } else {
            w = x0 * 1.0;
        }
        w = w + 0.0;
        double t = (-tau) * w;
        x0 = x0 + t * 1.0;
        if (lastv > 1) {
            x1 = x1 + t * v1;
        }
        if (lastv > 2) {
            x2 = x2 + t * v2;
        }
    }

    private static boolean finite(double[] v) {
        return Double.isFinite(v[0]) && Double.isFinite(v[1]) && Double.isFinite(v[2]);
    }

    private static double largest(double x, double y, double z) {
        return Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.abs(z));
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
     * OpenBLAS's {@code dnrm2} on two elements: the squares added in order, but over the elements brought to the
     * largest one's binary exponent first, so that small and large elements neither underflow nor overflow when
     * squared (the kernel works in extended range). Scaling by a power of two is exact, so in the range where squaring
     * is safe this is the plain sum of squares, to the last bit.
     */
    private static double dnrm2(double x0, double x1) {
        double m = Math.max(Math.max(0.0, Math.abs(x0)), Math.abs(x1));
        if (m == 0.0) {
            return 0.0;
        }
        int k = -Math.getExponent(m);
        double y0 = Math.scalb(x0, k);
        double y1 = Math.scalb(x1, k);
        double s = 0.0;
        s = s + y0 * y0;
        s = s + y1 * y1;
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

    /** {@code dlasv2} of the upper triangular [[f, g], [0, h]], into {@link #ssmin} ... {@link #csl}. */
    private void dlasv2(double f, double g, double h) {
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
        this.ssmax = sign(ssmax, tsign);
        this.ssmin = sign(ssmin, tsign * sign(1.0, f) * sign(1.0, h));
    }
}
