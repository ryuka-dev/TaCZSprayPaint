package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.UnlockPool;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnlockReelTest {
    private static final UnlockPool POOL = new UnlockPool(UnlockPool.PLAIN, Map.of(1, List.of("a", "b"), 2, List.of("c"),
            3, List.of("d"), 5, List.of("e", "f")), new double[]{70, 20, 0, 5, 10}, Map.of());

    @Test
    void itStopsOnWhatWasGot() {
        Random random = new Random(1);
        for (int i = 0; i < 2000; i++) {
            UnlockReel reel = UnlockReel.of(POOL, "c", 2, random::nextDouble);
            assertEquals(FinishTable.Reel.CELLS, reel.cells().size());
            assertEquals(FinishTable.Reel.WIN_AT, reel.winAt());
            assertEquals(new UnlockReel.Cell("c", 2), reel.cells().get(reel.winAt()));
            assertTrue(Math.abs(reel.land()) <= FinishTable.Reel.LAND, "land " + reel.land());
        }
    }

    /** Also a look the pool no longer has: the draw was by the server's rules, those here may be newer. */
    @Test
    void itStopsOnALookThePoolDoesNotHave() {
        UnlockReel reel = UnlockReel.of(POOL, "gone", 4, new Random(2)::nextDouble);
        assertEquals(new UnlockReel.Cell("gone", 4), reel.cells().get(reel.winAt()));
    }

    @Test
    void whatScrollsPastIsByThePoolsOdds() {
        Random random = new Random(3);
        double[] seen = new double[6];
        Set<String> looks = new HashSet<>();
        int all = 0;
        for (int i = 0; i < 3000; i++) {
            UnlockReel reel = UnlockReel.of(POOL, "c", 2, random::nextDouble);
            for (int c = 0; c < reel.cells().size(); c++) {
                if (c != reel.winAt() && c != reel.winAt() + 1) {
                    UnlockReel.Cell cell = reel.cells().get(c);
                    assertTrue(POOL.looks().get(cell.grade()).contains(cell.look()), cell.toString());
                    seen[cell.grade()]++;
                    looks.add(cell.look());
                    all++;
                }
            }
        }
        assertEquals(0.70, seen[1] / all, 0.01);
        assertEquals(0.20, seen[2] / all, 0.01);
        assertEquals(0, seen[3], "a grade that weighs nothing");
        assertEquals(0.10, seen[5] / all, 0.01);
        assertEquals(Set.of("a", "b", "c", "e", "f"), looks);
    }

    /** As often as the spray cans' reel: 6 in 10, and what the odds alone would put there the other times. */
    @Test
    void theNextCellIsOftenRarer() {
        Random random = new Random(4);
        int rarer = 0;
        int n = 20000;
        for (int i = 0; i < n; i++) {
            UnlockReel reel = UnlockReel.of(POOL, "a", 1, random::nextDouble);
            int next = reel.cells().get(reel.winAt() + 1).grade();
            assertTrue(next != 3, "a grade that weighs nothing");
            if (next > 1) {
                rarer++;
            }
        }
        assertEquals(0.6 + 0.4 * 0.3, rarer / (double) n, 0.015);
        for (int i = 0; i < 2000; i++) {
            // nothing is rarer than the rarest
            UnlockReel reel = UnlockReel.of(POOL, "e", 5, random::nextDouble);
            assertTrue(reel.cells().get(reel.winAt() + 1).grade() <= 5);
        }
    }

    @Test
    void withNothingElseThereIsOneCell() {
        UnlockReel one = new UnlockReel(List.of(new UnlockReel.Cell("c", 2)), 0, 0);
        assertEquals(one, UnlockReel.of(null, "c", 2, () -> 0));
        assertEquals(one, UnlockReel.of(new UnlockPool("series.x", Map.of(), new double[5], Map.of()), "c", 2, () -> 0));
        assertEquals(one, UnlockReel.of(new UnlockPool("series.x", Map.of(2, List.of("c")), new double[]{0, 1, 0, 0, 0},
                Map.of()), "c", 2, () -> 0));
        assertEquals(one, UnlockReel.of(new UnlockPool("series.x", Map.of(2, List.of("c", "d")), new double[5],
                Map.of()), "c", 2, () -> 0));
    }

    @Test
    void theHighestNumberIsStillInTheList() {
        UnlockReel reel = UnlockReel.of(POOL, "a", 1, () -> Math.nextDown(1.0));
        assertEquals(new UnlockReel.Cell("f", 5), reel.cells().get(0));
        reel = UnlockReel.of(POOL, "a", 1, () -> 0);
        assertEquals(new UnlockReel.Cell("a", 1), reel.cells().get(0));
        assertEquals(2, reel.cells().get(reel.winAt() + 1).grade());
    }
}
