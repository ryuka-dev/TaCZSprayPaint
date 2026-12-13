package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The server owner's rules for unlock mode, the {@code [unlock]} part of {@code settings.toml}, checked: what draws
 * cost, the pity, what duplicates give, the two exchanges and the currencies' names. Read on start and on
 * {@code /reload}; a value that is wrong is reported and its default used, the others stay as the owner wrote them.
 * Amounts are whole numbers. Grades count from 1 (standard) to 5 (unique).
 *
 * @param craftCans       whether spray cans and spray can cases can be crafted in unlock mode (the spray-mode switches
 *                        do not apply there)
 * @param duplicates      whether a draw may give a pattern the player has; when not, a draw with fewer patterns left
 *                        than it needs is refused
 * @param price           credits for one draw
 * @param tenPrice        credits for ten
 * @param pity            the pity: a draw at or above a grade guaranteed within a number of draws, counted per pool
 * @param pigment         pigment a duplicate gives, by grade (only duplicates paid for with credits give any)
 * @param creditsExchange whether pigment can be turned into credits
 * @param creditsPercent  what one pigment is worth, in percent of {@code price}
 * @param patternExchange whether pigment can unlock a chosen pattern
 * @param patternPrices   pigment for a chosen pattern, by grade 1 to 4 (a unique one cannot be chosen)
 * @param creditsNames    the credits' name by language ({@code "*"} for every language without its own)
 * @param pigmentNames    the pigment's name, the same way
 */
public record UnlockRules(boolean craftCans, boolean duplicates, long price, long tenPrice, Pity pity,
                          List<Long> pigment, boolean creditsExchange, long creditsPercent, boolean patternExchange,
                          List<Long> patternPrices, Map<String, String> creditsNames, Map<String, String> pigmentNames) {
    /** The highest amount a value may be: far above any sensible price, far below what a long can hold. */
    public static final long MOST = 1_000_000_000L;
    public static final int GRADES = 5;

    /**
     * @param on    whether the pity is used
     * @param grade the lowest grade it guarantees
     * @param draws within how many draws
     */
    public record Pity(boolean on, int grade, int draws) {
    }

    // The defaults. The prices are provisional until the economy step settles them by simulation.
    public static final UnlockRules DEFAULT = new UnlockRules(false, true, 100, 1000, new Pity(true, 4, 90),
            List.of(1L, 3L, 10L, 40L, 100L), true, 10, true, List.of(20L, 50L, 150L, 600L), Map.of(), Map.of());

    public UnlockRules {
        pigment = List.copyOf(pigment);
        patternPrices = List.copyOf(patternPrices);
        creditsNames = Collections.unmodifiableMap(new LinkedHashMap<>(creditsNames));
        pigmentNames = Collections.unmodifiableMap(new LinkedHashMap<>(pigmentNames));
    }

    private static final Pattern LANGUAGE = Pattern.compile("\\*|[a-z0-9_]{2,16}");
    private static final int LONGEST_NAME = 32;

    /**
     * The rules from the file's values, keyed as the file has them under {@code [unlock]} ({@code "price"},
     * {@code "pity.draws"}, {@code "names.credits"}...). A key that is missing takes its default quietly; one that is
     * wrong takes its default and is told to {@code problems}, a sentence naming the key and what is wrong.
     */
    public static UnlockRules read(Map<String, ?> values, Consumer<String> problems) {
        Reader r = new Reader(values, problems);
        UnlockRules d = DEFAULT;
        return new UnlockRules(
                r.bool("craft_cans", d.craftCans),
                r.bool("duplicates", d.duplicates),
                r.amount("price", d.price, 1),
                r.amount("ten_price", d.tenPrice, 1),
                new Pity(r.bool("pity.enabled", d.pity.on), (int) r.whole("pity.grade", d.pity.grade, 1, GRADES),
                        (int) r.whole("pity.draws", d.pity.draws, 1, 10_000)),
                r.amounts("pigment.per_grade", d.pigment, GRADES, 0),
                r.bool("exchange.credits", d.creditsExchange),
                r.whole("exchange.credits_percent", d.creditsPercent, 0, 1000),
                r.bool("exchange.patterns", d.patternExchange),
                r.amounts("exchange.pattern_prices", d.patternPrices, GRADES - 1, 1),
                r.names("names.credits"),
                r.names("names.pigment"));
    }

    /**
     * The name a currency has for a language: the owner's for that language, else theirs for {@code "*"}, else null
     * (the translation's).
     */
    public static String nameFor(Map<String, String> names, String language) {
        String own = names.get(language);
        return own != null ? own : names.get("*");
    }

    private record Reader(Map<String, ?> values, Consumer<String> problems) {
        private Object get(String key) {
            return values.get(key);
        }

        private void wrong(String key, Object value, String should, Object fallback) {
            problems.accept("[unlock] " + key + " = " + value + ": " + should + "; using " + fallback);
        }

        boolean bool(String key, boolean fallback) {
            Object v = get(key);
            if (v == null) {
                return fallback;
            }
            if (v instanceof Boolean b) {
                return b;
            }
            wrong(key, v, "should be true or false", fallback);
            return fallback;
        }

        /** A whole number from {@code least} to {@code most}. */
        long whole(String key, long fallback, long least, long most) {
            Object v = get(key);
            if (v == null) {
                return fallback;
            }
            Long n = wholeOf(v);
            if (n == null || n < least || n > most) {
                wrong(key, v, "should be a whole number from " + least + " to " + most, fallback);
                return fallback;
            }
            return n;
        }

        long amount(String key, long fallback, long least) {
            return whole(key, fallback, least, MOST);
        }

        List<Long> amounts(String key, List<Long> fallback, int count, long least) {
            Object v = get(key);
            if (v == null) {
                return fallback;
            }
            if (!(v instanceof List<?> list) || list.size() != count) {
                wrong(key, v, "should be a list of " + count + " whole numbers", fallback);
                return fallback;
            }
            List<Long> out = new ArrayList<>(count);
            for (Object o : list) {
                Long n = wholeOf(o);
                if (n == null || n < least || n > MOST) {
                    wrong(key, v, "should be a list of " + count + " whole numbers, each from " + least + " to " + MOST,
                            fallback);
                    return fallback;
                }
                out.add(n);
            }
            return out;
        }

        /** Entries {@code "language=name"}; a bad entry is left out, the others kept. */
        Map<String, String> names(String key) {
            Object v = get(key);
            if (v == null) {
                return Map.of();
            }
            if (!(v instanceof List<?> list)) {
                wrong(key, v, "should be a list like [\"*=Coins\", \"zh_cn=金币\"]", "the translations");
                return Map.of();
            }
            Map<String, String> out = new LinkedHashMap<>();
            for (Object o : list) {
                String entry = o instanceof String s ? s : String.valueOf(o);
                int eq = entry.indexOf('=');
                String language = eq < 0 ? "" : entry.substring(0, eq).strip();
                String name = eq < 0 ? "" : entry.substring(eq + 1).strip();
                String why = !(o instanceof String) || eq < 0 ? "is not \"language=name\""
                        : !LANGUAGE.matcher(language).matches() ? "\"" + language + "\" is not a language code like zh_cn, or *"
                        : name.isEmpty() ? "has no name"
                        : name.codePointCount(0, name.length()) > LONGEST_NAME ? "the name is over " + LONGEST_NAME + " characters"
                        : !printable(name) ? "the name has a control or formatting character"
                        : out.containsKey(language) ? "names " + language + " a second time"
                        : null;
                if (why != null) {
                    problems.accept("[unlock] " + key + ": the entry \"" + entry + "\" " + why + "; left out");
                    continue;
                }
                out.put(language, name);
            }
            return out;
        }
    }

    private static Long wholeOf(Object v) {
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
            return ((Number) v).longValue();
        }
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (d == Math.rint(d) && Math.abs(d) <= MOST) {
                return (long) d;
            }
        }
        return null;
    }

    private static boolean printable(String name) {
        return name.codePoints().noneMatch(c -> Character.isISOControl(c) || c == '§'
                || Character.getType(c) == Character.FORMAT);
    }
}
