package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Pools of as many looks as asked for, as a server would have sent them. */
public final class TestPools {
    private TestPools() {
    }

    /**
     * The plain pool with six in seven of the looks, and series each of every {@code series}-th look, every second one
     * of them for cans only.
     *
     * @param looks in the order of their grades: 1 to 5, then 1 again
     */
    public static UnlockPools of(List<String> looks, int series) {
        Map<String, UnlockPools.Entry> out = new LinkedHashMap<>();
        for (int p = 0; p <= series; p++) {
            Map<Integer, List<String>> by = new TreeMap<>();
            for (int i = 0; i < looks.size(); i++) {
                if (p == 0 ? i % 7 < 6 : i % series == p - 1) {
                    by.computeIfAbsent(i % Finish.GRADES + 1, g -> new ArrayList<>()).add(looks.get(i));
                }
            }
            String key = p == 0 ? UnlockPool.PLAIN : UnlockPool.seriesKey("s" + p);
            out.put(key, new UnlockPools.Entry(new UnlockPool(key, by, new double[]{80, 16, 3, 0.7, 0.3}, Map.of()), true,
                    p % 2 == 0 ? new Series.Prices(100, 1000) : null));
        }
        return UnlockPools.received(out, false, false, Map.of());
    }
}
