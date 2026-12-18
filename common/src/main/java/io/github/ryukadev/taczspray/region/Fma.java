package io.github.ryukadev.taczspray.region;

import java.lang.management.ManagementFactory;

/**
 * The fused multiply-add the region generator takes: {@code a * b + c} rounded once, the same to the last bit as
 * {@link Math#fma}. Where the processor has the instruction (HotSpot's {@code UseFMA}) it is {@link Math#fma}; where it
 * has not, the JDK's own fallback works through {@code BigDecimal} and is some 40 to 800 times slower, so this computes
 * it in plain doubles instead. Both are correctly rounded, so which one runs changes only how long it takes.
 *
 * <p>The software one: the exact product as two doubles (Dekker), its sum with {@code c} as two (TwoSum), the two
 * small parts added with rounding to odd and the whole rounded to nearest once (Boldo and Melquiond, "Emulation of FMA
 * and correctly rounded sums: proved algorithms using rounding to odd", 2008, the emulated FMA). Those steps are exact
 * while nothing overflows or falls below the normal range, which holds for every number between 2^-400 and 2^400;
 * outside it the factors are brought to [1, 2) by powers of two first (exact) and the result brought back, and only a
 * result below the normal range (where that would round twice) is left to {@link Math#fma}.
 */
public final class Fma {
    /** Whether {@link Math#fma} is the processor's instruction here. */
    static final boolean HARDWARE = hardware();

    private static final double SPLIT = 134217729.0;   // 2^27 + 1
    private static final double SAFE_HI = 0x1.0p400;
    private static final double SAFE_LO = 0x1.0p-400;
    /** Within the safe range and far below any product of two numbers in [1, 2): breaks a tie the way {@code c} would. */
    private static final double TINY = 0x1.0p-399;

    private Fma() {
    }

    /** Whether this machine does a fused multiply-add in one instruction; for a diagnostic. */
    public static boolean inHardware() {
        return HARDWARE;
    }

    /** {@code a * b + c}, rounded once. */
    public static double fma(double a, double b, double c) {
        return HARDWARE ? Math.fma(a, b, c) : soft(a, b, c);
    }

    /**
     * HotSpot's {@code UseFMA}, which is on exactly where {@link Math#fma} is the instruction. Where it cannot be read
     * (another VM, a runtime without the management modules) the software one is taken: as exact, at worst slower.
     */
    private static boolean hardware() {
        try {
            com.sun.management.HotSpotDiagnosticMXBean bean =
                    ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);
            return bean != null && "true".equals(bean.getVMOption("UseFMA").getValue());
        } catch (Throwable t) {
            return false;
        }
    }

    /** The software fused multiply-add, whatever the processor. */
    static double soft(double a, double b, double c) {
        if (safe(a) && safe(b) && safe(c)) {
            return dekker(a, b, c);
        }
        return wide(a, b, c);
    }

    private static boolean safe(double x) {
        double m = Math.abs(x);
        return m == 0 || (m >= SAFE_LO && m <= SAFE_HI);
    }

    /** Every argument 0 or between 2^-400 and 2^400 in size. */
    private static double dekker(double a, double b, double c) {
        double p = a * b;
        if (p == 0) {
            return p + c;   // a*b is exactly 0 here (it cannot round to it): one rounding, and IEEE's signed zeros
        }
        if (c == 0) {
            return p;       // the exact product, rounded once
        }
        double t = SPLIT * a;
        double ah = t - (t - a);
        double al = a - ah;
        t = SPLIT * b;
        double bh = t - (t - b);
        double bl = b - bh;
        double e = ((ah * bh - p) + ah * bl + al * bh) + al * bl;   // p + e == a * b exactly
        double s = p + c;                                           // TwoSum: s + r == p + c exactly
        double bb = s - p;
        double r = (p - (s - bb)) + (c - bb);
        double v = r + e;                                           // v = RO(r + e): rounded to nearest, then
        double vb = v - r;                                          // to the odd neighbour when inexact
        double ve = (r - (v - vb)) + (e - vb);
        if (ve != 0 && (Double.doubleToRawLongBits(v) & 1L) == 0) {
            v = ve > 0 ? Math.nextUp(v) : Math.nextDown(v);
        }
        return s + v;
    }

    /** Some argument outside the safe range: not finite, or very large or very small. */
    private static double wide(double a, double b, double c) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) {
            return a * b + c;   // the product is infinite or NaN, exactly as IEEE gives it; one rounding at most
        }
        if (!Double.isFinite(c)) {
            return c;           // a finite product added to an infinity or NaN
        }
        if (a == 0 || b == 0) {
            return a * b + c;   // the product is an exact signed 0
        }
        if (c == 0) {
            return a * b;       // the exact product (not 0) rounded once, keeping its sign where it rounds to 0
        }
        int ea = exponent(a);
        int eb = exponent(b);
        int k = ea + eb;
        double as = Math.scalb(a, -ea);   // in [1, 2), exactly
        double bs = Math.scalb(b, -eb);
        int ec = exponent(c);
        double cs;
        if (ec - k > 399) {
            return c;   // the product is under half of c's last place, wherever c is
        } else if (ec - k < -400) {
            cs = Math.copySign(TINY, c);   // only its sign can matter: which way a product half way between goes
        } else {
            cs = Math.scalb(c, -k);        // between 2^-400 and 2^400: exact
        }
        double r = dekker(as, bs, cs);
        if (r == 0) {
            return r;
        }
        if (Math.getExponent(r) + k < Double.MIN_EXPONENT) {
            return Math.fma(a, b, c);   // below the normal range bringing it back would round a second time
        }
        return Math.scalb(r, k);   // exact, or the infinity the result rounds to
    }

    /** The binary exponent of a finite number that is not 0, subnormals included. */
    private static int exponent(double x) {
        int e = Math.getExponent(x);
        return e < Double.MIN_EXPONENT ? Math.getExponent(x * 0x1.0p54) - 54 : e;
    }
}
