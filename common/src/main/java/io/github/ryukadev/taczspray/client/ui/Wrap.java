package io.github.ryukadev.taczspray.client.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Texts broken into lines, or cut to one. The game's own wrapping breaks a Chinese sentence at the first space in it
 * and leaves half a line empty, and lets a line begin with a comma; here Chinese and Japanese break between any two
 * characters, everything else (Korean too) between words, a closing mark stays with what it closes, and a name in
 * corner brackets is kept whole while it takes no more than half a line. The space French puts inside its quotes and
 * before a colon is no place to break at, nor are those of "3 / 4" and the one before a middle dot. A word longer than
 * a line is broken, with a hyphen where the script uses one. Thai has no spaces, so a sentence of it is such a word: it
 * is broken between syllables' letters, never inside one, and gets no hyphen.
 *
 * <p>Answers are kept (the last {@value #KEPT}); {@link #forget} when the language or the font changes.
 */
public final class Wrap {
    private static final int KEPT = 2048;
    private static final String CLOSING = "，。、；：）」！？";
    /** From here on a character is one to break at either side of (ideographs, kana, their punctuation). */
    private static final int WIDE = 0x2E80;
    static final String MORE = "...";

    private record Asked(String text, int width, boolean cut) {
    }

    private final Metrics metrics;
    private final Map<Asked, List<String>> kept = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Asked, List<String>> eldest) {
            return size() > KEPT;
        }
    };

    public Wrap(Metrics metrics) {
        this.metrics = metrics;
    }

    public void forget() {
        kept.clear();
    }

    public int width(String text) {
        return metrics.width(text);
    }

    /** As much of the text as fits in the width, ending in "..." when it was cut. */
    public String fit(String text, int width) {
        return kept.computeIfAbsent(new Asked(text, width, true), a -> List.of(cut(a.text, a.width))).get(0);
    }

    /** The text's lines, none wider than the width (but for a single character that is); none for a blank text. */
    public List<String> wrap(String text, int width) {
        return kept.computeIfAbsent(new Asked(text, width, false), a -> List.copyOf(lines(a.text, a.width)));
    }

    private String cut(String text, int width) {
        if (metrics.width(text) <= width) {
            return text;
        }
        int end = 0;
        while (end < text.length()) {
            int next = text.offsetByCodePoints(end, 1);
            if (metrics.width(text.substring(0, next) + MORE) > width) {
                break;
            }
            end = next;
        }
        return text.substring(0, end).stripTrailing() + MORE;
    }

    private List<String> lines(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String token : tokens(text, width)) {
            if (!line.toString().isBlank() && metrics.width((line + token).stripTrailing()) > width) {
                out.add(line.toString().stripTrailing());
                line.setLength(0);
            }
            if (token.equals(" ") && line.length() == 0) {
                continue;
            }
            String left = token;
            while (metrics.width(left) > width) {
                String dash = hyphen(left);
                int end = breakAt(left, dash, width);
                if (end >= left.length()) {
                    break;
                }
                out.add(left.substring(0, end) + dash);
                left = left.substring(end);
            }
            line.append(left);
        }
        if (!line.toString().isBlank()) {
            out.add(line.toString().stripTrailing());
        }
        return out;
    }

    /** How much of a word goes on one line: the most that fits, but at least one letter with its marks. */
    private int breakAt(String word, String dash, int width) {
        int best = 0;
        int end = 0;
        while (end < word.length()) {
            end = word.offsetByCodePoints(end, 1);
            if (end < word.length() && !mayBreak(word, end)) {
                continue;
            }
            if (best > 0 && metrics.width(word.substring(0, end) + dash) > width) {
                break;
            }
            best = end;
        }
        return best;
    }

    private static String hyphen(String word) {
        return word.codePointAt(0) >= WIDE || word.codePoints().anyMatch(Wrap::unspaced) ? "" : "-";
    }

    /** Whether a word may be broken before the character at {@code at}: not off the letter it belongs to. */
    private static boolean mayBreak(String word, int at) {
        int c = word.codePointAt(at);
        int before = word.codePointBefore(at);
        int type = Character.getType(c);
        return type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                && type != Character.ENCLOSING_MARK
                // Thai: the vowels and the repeat sign written after their consonant, and those written before it
                && !(c == 0x0E30 || c == 0x0E32 || c == 0x0E33 || c == 0x0E45 || c == 0x0E46)
                && !(before >= 0x0E40 && before <= 0x0E44);
    }

    /** Scripts written without spaces between words and without hyphens: Thai and Lao. */
    private static boolean unspaced(int c) {
        return c >= 0x0E00 && c <= 0x0EFF;
    }

    private static boolean hangul(int c) {
        return c >= 0x1100 && c <= 0x11FF || c >= 0x3130 && c <= 0x318F || c >= 0xA960 && c <= 0xA97F
                || c >= 0xAC00 && c <= 0xD7FF;
    }

    /** What lines are made of: words, single wide characters with the marks that stay with them, spaces. */
    private List<String> tokens(String text, int width) {
        // Korean puts particles right after a name's closing bracket: there only spaces part words, brackets do not
        boolean korean = text.codePoints().anyMatch(Wrap::hangul);
        List<String> out = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            boolean apart = c == ' ' && !held(text, i - 1) || c >= WIDE && !hangul(c) && !(korean && mark(c));
            if (!apart) {
                word.appendCodePoint(c);
                continue;
            }
            if (word.length() > 0) {
                out.add(word.toString());
                word.setLength(0);
            }
            int last = out.size() - 1;
            String before = last < 0 ? null : out.get(last);
            if (before != null && !before.equals(" ") && CLOSING.indexOf(c) >= 0
                    || "「".equals(before) || "（".equals(before)) {
                out.set(last, before + Character.toString(c));
            } else {
                out.add(Character.toString(c));
            }
        }
        if (word.length() > 0) {
            out.add(word.toString());
        }
        return names(out, width);
    }

    /**
     * Whether the space there belongs to a mark: French has one inside its quotes and before {@code : ; ! ?}, a middle
     * dot does not begin a line, and "3 / 4" is one number.
     */
    private static boolean held(String text, int space) {
        if (space == 0 || space + 1 == text.length()) {
            return false;
        }
        char before = text.charAt(space - 1);
        char after = text.charAt(space + 1);
        return before == '\u00AB' || ":;!?\u00BB\u00B7".indexOf(after) >= 0
                || after == '/' && Character.isDigit(before) && digit(text, space + 3)
                || before == '/' && Character.isDigit(after) && digit(text, space - 3);
    }

    private static boolean digit(String text, int at) {
        return at >= 0 && at < text.length() && Character.isDigit(text.charAt(at));
    }

    private static boolean mark(int c) {
        return c == '「' || c == '（' || CLOSING.indexOf(c) >= 0;
    }

    /** With each name in corner brackets as one token, when it takes no more than half a line. */
    private List<String> names(List<String> tokens, int width) {
        List<String> out = new ArrayList<>(tokens.size());
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).startsWith("「")) {
                int end = i;
                while (end < tokens.size() - 1 && tokens.get(end).indexOf('」') < 0) {
                    end++;
                }
                String name = String.join("", tokens.subList(i, end + 1));
                if (metrics.width(name) * 2 <= width) {
                    out.add(name);
                    i = end;
                    continue;
                }
            }
            out.add(tokens.get(i));
        }
        return out;
    }
}
