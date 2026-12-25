package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.UnlockRules;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Numbers as the screens write them. */
final class Amounts {
    private static final String[] UNITS = {"", "k", "M", "G", "T", "P"};

    private Amounts() {
    }

    static String percent(double share, int places) {
        return new BigDecimal(share * 100).setScale(places, RoundingMode.HALF_EVEN).toPlainString() + "%";
    }

    /** The first of these that fits; the last when none does. */
    static String first(Pen pen, int room, String... texts) {
        for (String s : texts) {
            if (pen.width(s) <= room) {
                return s;
            }
        }
        return texts[texts.length - 1];
    }

    /**
     * An amount in few characters, for where the whole one does not fit and is shown beside the mouse instead. Rounded
     * up: it is a price, or what is missing.
     */
    static String brief(long n) {
        return brief(n, RoundingMode.CEILING);
    }

    /** The same of what is had: rounded down. */
    static String held(long n) {
        return brief(n, RoundingMode.FLOOR);
    }

    private static String brief(long n, RoundingMode to) {
        int unit = 0;
        long scale = 1;
        while (unit < UNITS.length - 1 && n / scale >= 1000) {
            scale *= 1000;
            unit++;
        }
        BigDecimal v = BigDecimal.valueOf(n).divide(BigDecimal.valueOf(scale), n / scale >= 100 ? 0 : 1,
                to);
        return v.stripTrailingZeros().toPlainString() + UNITS[unit];
    }

    /** The least pigment that makes whole credits: what one press of more or less changes the amount by. */
    static long step(UnlockRules rules) {
        return 100 / gcd(rules.price() * rules.creditsPercent(), 100);
    }

    /** The most pigment, of so much, that is all turned into credits. */
    static long whole(UnlockRules rules, long pigment) {
        long step = step(rules);
        return pigment - pigment % step;
    }

    /** The least pigment that gives at least so many credits. */
    static long pigmentFor(UnlockRules rules, long credits) {
        long step = step(rules);
        long gives = Math.max(1, Exchange.creditsFor(rules, step));
        return (credits + gives - 1) / gives * step;
    }

    private static long gcd(long a, long b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
