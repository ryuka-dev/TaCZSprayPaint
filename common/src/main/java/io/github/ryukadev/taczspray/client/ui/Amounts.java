package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.UnlockRules;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.function.BinaryOperator;

/** Numbers as the screens write them. */
final class Amounts {
    /** What a button's text leaves of its width, both sides together. */
    private static final int PADDING = 6;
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
     * What a button says that spends something: what it does, for how much of what. The name of what is spent goes
     * first, since it stands beside the button as well, then the amount in full, then the amount; never what it does.
     *
     * @param say  the button's text of an amount and a name, whatever their order in it
     * @param room its width
     */
    static String button(Pen pen, int room, BinaryOperator<String> say, long amount, String name) {
        String full = bare(say.apply(pen.amount(amount), name));
        String bare = bare(say.apply(pen.amount(amount), ""));
        return first(pen, room - PADDING, full, bare, bare(say.apply(brief(amount), "")), verb(full));
    }

    /** Whether the name of what is spent fits on it too. */
    static boolean named(Pen pen, int room, BinaryOperator<String> say, long amount, String name) {
        return pen.width(say.apply(pen.amount(amount), name)) <= room - PADDING;
    }

    /** Without the spaces that stood around the name left out, which may have been the last word. */
    private static String bare(String label) {
        return label.replace("  ", " ").strip();
    }

    /** What stands before the middle dot. */
    private static String verb(String label) {
        int dot = label.indexOf(" \u00B7");
        return dot > 0 ? label.substring(0, dot) : label;
    }

    /**
     * An amount in few characters, for where the whole one does not fit and is shown beside the mouse instead; one of up
     * to four digits as it is. Rounded up: it is a price, or what is missing.
     */
    static String brief(long n) {
        return brief(n, RoundingMode.CEILING);
    }

    /** The same of what is had: rounded down. */
    static String held(long n) {
        return brief(n, RoundingMode.FLOOR);
    }

    private static String brief(long n, RoundingMode to) {
        if (n < 10_000) {
            return Long.toString(n);
        }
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
