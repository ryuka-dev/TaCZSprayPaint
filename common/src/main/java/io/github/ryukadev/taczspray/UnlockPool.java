package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * What an unlock-mode draw from one pool can give: patterns (not one gun's finishes), by grade, with the grade weights.
 * A pattern's grade is the same on every gun. A look the table has on one gun only (a finish painted for that gun) is
 * bound to it: it can be shown on no other, so it only ever goes into that gun's choice.
 *
 * @param key       the pool: {@link #PLAIN} for plain cans and credits, else {@link #seriesKey}
 * @param looks     the patterns by grade (1 to 5), each list sorted, grades without any left out
 * @param weights   five grade weights
 * @param boundGuns a look of this pool the table has on one gun only, to that gun
 */
public record UnlockPool(String key, Map<Integer, List<String>> looks, double[] weights, Map<String, String> boundGuns) {
    public static final String PLAIN = "plain";

    /** A series' pool key: never the plain pool's, whatever the series is called. */
    public static String seriesKey(String series) {
        return "series." + series;
    }

    /** What a player types for the pool of this key: {@link #PLAIN}, or the series' id. */
    public static String word(String key) {
        String series = seriesKey("");
        return key.startsWith(series) ? key.substring(series.length()) : key;
    }

    public UnlockPool {
        UnlockRecord.check(UnlockRecord.KEY, key, "pool");
        Map<Integer, List<String>> l = new TreeMap<>();
        looks.forEach((g, list) -> {
            if (g < 1 || g > Finish.GRADES) {
                throw new IllegalArgumentException("grade " + g);
            }
            if (!list.isEmpty()) {
                l.put(g, List.copyOf(new TreeSet<>(list)));
            }
        });
        looks = Collections.unmodifiableMap(l);
        if (weights.length != Finish.GRADES) {
            throw new IllegalArgumentException("need " + Finish.GRADES + " grade weights");
        }
        weights = weights.clone();
        boundGuns = Map.copyOf(boundGuns);
    }

    /**
     * The pool from the finish table: every pattern {@code pool} lets through on any gun, at a grade that weighs more
     * than nothing. A pattern {@code pool} lets through on one gun only (at any grade) is bound to that gun. A pattern the table has at two grades (which no shipped or owner's finish does) is told to
     * {@code problems} and taken at its lowest.
     */
    public static UnlockPool of(String key, FinishTable table, FinishTable.Pool pool, Consumer<String> problems) {
        double[] weights = pool.grades() == null ? table.gradeWeights() : pool.grades();
        Map<String, Integer> grade = new TreeMap<>();
        Map<String, Set<String>> on = new LinkedHashMap<>();
        for (FinishTable.Entry e : table.entries()) {
            if (pool.has(e)) {
                on.computeIfAbsent(e.look(), x -> new LinkedHashSet<>()).add(e.gun());
            }
        }
        for (FinishTable.Entry e : table.entries()) {
            if (!pool.has(e) || !(weights[e.grade() - 1] > 0)) {
                continue;
            }
            Integer before = grade.get(e.look());
            if (before != null && before != e.grade()) {
                problems.accept("pattern " + e.look() + " is grade " + before + " and " + e.grade() + "; taken at "
                        + Math.min(before, e.grade()));
            }
            grade.merge(e.look(), e.grade(), Math::min);
        }
        Map<Integer, List<String>> looks = new TreeMap<>();
        Map<String, String> boundGuns = new LinkedHashMap<>();
        grade.forEach((look, g) -> {
            looks.computeIfAbsent(g, x -> new ArrayList<>()).add(look);
            Set<String> guns = on.get(look);
            if (guns.size() == 1) {
                String gun = guns.iterator().next();
                if (UnlockRecord.GUN.matcher(gun).matches()) {
                    boundGuns.put(look, gun);
                } else {
                    problems.accept("pattern " + look + " is only on gun " + UnlockRecord.quote(gun)
                            + ", which is not a gun id: it is not put on that gun when unlocked");
                }
            }
        });
        return new UnlockPool(key, looks, weights, boundGuns);
    }

    private static final double[] ANY_GRADE = {1, 1, 1, 1, 1};

    /**
     * The looks {@code table} has on one gun only, to that gun, whatever any pool draws from: what is bound to a gun is
     * the server's whole table's to say, so that a player's look means the same whichever pool gave it.
     */
    static Map<String, String> bound(FinishTable table) {
        return of("look", table, new FinishTable.Pool(null, ANY_GRADE), p -> { }).boundGuns();
    }

    public int size() {
        return looks.values().stream().mapToInt(List::size).sum();
    }

    public boolean has(String look) {
        return looks.values().stream().anyMatch(l -> l.contains(look));
    }

    /** The look's grade in this pool, or 0 if it is not in it. */
    public int gradeOf(String look) {
        for (Map.Entry<Integer, List<String>> e : looks.entrySet()) {
            if (e.getValue().contains(look)) {
                return e.getKey();
            }
        }
        return 0;
    }

    /** The weight a grade has in this pool: 0 for a grade with no patterns. */
    public double weight(int grade) {
        return looks.containsKey(grade) ? weights[grade - 1] : 0;
    }
}
