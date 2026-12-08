package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Locale;

/** Finding the name someone probably meant among the names there are, to say it with what went wrong. */
final class Words {
    private Words() {
    }

    /**
     * The name closest to what was written, when one is close enough to be a slip of the hand: a letter or two
     * wrong, missing or swapped, or only upper and lower case.
     *
     * @return that name as it is spelt, or null when nothing is close
     */
    @Nullable
    static String meant(String written, Collection<String> names) {
        String w = written.toLowerCase(Locale.ROOT);
        int allowed = w.length() <= 4 ? 1 : 2;
        String best = null;
        int bestAway = allowed + 1;
        for (String name : names) {
            if (Math.abs(name.length() - w.length()) > allowed) {
                continue;
            }
            int away = away(w, name.toLowerCase(Locale.ROOT), allowed);
            // of two as close, the one that comes first by name: the same answer every time
            if (away < bestAway || (away == bestAway && best != null && name.compareTo(best) < 0)) {
                best = name;
                bestAway = away;
            }
        }
        return best;
    }

    /**
     * How many letters have to be changed, added, taken out or swapped with their neighbour to turn one word into
     * the other; anything over {@code most} comes back as {@code most + 1}.
     */
    static int away(String a, String b, int most) {
        int[] before = new int[b.length() + 1];
        int[] row = new int[b.length() + 1];
        int[] next = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            row[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            next[0] = i;
            int least = next[0];
            for (int j = 1; j <= b.length(); j++) {
                int same = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int d = Math.min(Math.min(row[j] + 1, next[j - 1] + 1), row[j - 1] + same);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d = Math.min(d, before[j - 2] + 1);
                }
                next[j] = d;
                least = Math.min(least, d);
            }
            if (least > most) {
                return most + 1;
            }
            int[] spare = before;
            before = row;
            row = next;
            next = spare;
        }
        return Math.min(row[b.length()], most + 1);
    }
}
