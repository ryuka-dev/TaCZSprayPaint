package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Collection;

/**
 * Which of a finish's texel sets fits the installed TaCZ. The default gun pack's models change between TaCZ releases,
 * so a finish can name one texel set per release family, keyed by the first TaCZ version it fits ("1.1.6", "1.1.7",
 * "1.1.8", "1.2"); a family runs until the next key. Versions compare by their numbers, so "1.2" is "1.2.0".
 */
public final class ReleaseFamily {
    private ReleaseFamily() {
    }

    /**
     * The family the installed version belongs to: the newest offered key that is not newer than it, or null when
     * every offered key is newer (a gun this TaCZ does not have yet).
     */
    @Nullable
    public static String choose(Collection<String> offered, String installed) {
        String best = null;
        for (String f : offered) {
            if (compare(f, installed) <= 0 && (best == null || compare(f, best) > 0)) {
                best = f;
            }
        }
        return best;
    }

    /** Compares dotted version numbers part by part; a missing part counts as 0, a part that is not a number too. */
    public static int compare(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? parse(x[i]) : 0;
            int q = i < y.length ? parse(y[i]) : 0;
            if (p != q) {
                return Integer.compare(p, q);
            }
        }
        return 0;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
