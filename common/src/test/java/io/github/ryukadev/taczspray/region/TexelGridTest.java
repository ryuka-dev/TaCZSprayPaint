package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link TexelGrid} against the {@code LinkedHashMap} it stands for. */
class TexelGridTest {
    @Test
    void asALinkedHashMap() {
        SplittableRandom r = new SplittableRandom(3);
        for (int round = 0; round < 50; round++) {
            int w = r.nextInt(1, 700);
            int h = r.nextInt(1, 700);
            TexelGrid<String> grid = new TexelGrid<>(w, h, RegionWork.unpaused());
            Map<Integer, String> map = new LinkedHashMap<>();
            int n = r.nextInt(0, 20_000);
            for (int i = 0; i < n; i++) {
                int key = r.nextInt(r.nextBoolean() ? Math.min(w * h, 300) : w * h);
                String v = "v" + i;
                if (r.nextInt(4) == 0) {
                    grid.putIfAbsent(key, v);
                    map.putIfAbsent(key, v);
                } else {
                    grid.put(key, v);
                    map.put(key, v);
                }
                if (r.nextInt(16) == 0) {
                    int k = r.nextInt(w * h);
                    assertEquals(map.get(k), grid.get(k));
                }
            }
            assertEquals(map.size(), grid.size());
            assertEquals(new ArrayList<>(map.values()), new ArrayList<>(grid.values()));
            List<String> walked = new ArrayList<>();
            for (String s : grid.values()) {
                walked.add(s);
            }
            assertEquals(new ArrayList<>(map.values()), walked);
        }
    }
}
