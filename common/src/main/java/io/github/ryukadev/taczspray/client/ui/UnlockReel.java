package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.UnlockPool;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * The reel a look got in unlock mode is revealed by. The server sends what was got and no reel: what else scrolls past
 * is this client's to make up, by the pool's own odds, and decides nothing. It is the spray cans' reel otherwise, as
 * long, stopping in the same cell and as near its edges ({@link FinishTable.Reel}).
 *
 * @param land how far from the winning cell's middle the marker stops, as a share of a cell
 */
public record UnlockReel(List<Cell> cells, int winAt, double land) {
    public record Cell(String look, int grade) {
    }

    public UnlockReel {
        cells = List.copyOf(cells);
    }

    /**
     * @param pool   what it was drawn from, as far as is known here; null when it is not: a can for one look, or a pool
     *               the server did not tell of. Then, and when the pool has nothing else, there is nothing to scroll
     *               past, and the reel is the one cell
     * @param random from 0 to 1, 1 left out
     */
    public static UnlockReel of(@Nullable UnlockPool pool, String look, int grade, DoubleSupplier random) {
        Cell won = new Cell(look, grade);
        if (pool == null || pool.size() == 0 || pool.size() == 1 && pool.has(look)) {
            return new UnlockReel(List.of(won), 0, 0);
        }
        List<Integer> grades = pool.looks().keySet().stream().filter(g -> pool.weight(g) > 0).toList();
        double total = grades.stream().mapToDouble(pool::weight).sum();
        if (!(total > 0)) {
            return new UnlockReel(List.of(won), 0, 0);
        }
        List<Cell> cells = new ArrayList<>(FinishTable.Reel.CELLS);
        for (int i = 0; i < FinishTable.Reel.CELLS; i++) {
            cells.add(i == FinishTable.Reel.WIN_AT ? won : drawn(pool, grades, total, random));
        }
        // the near miss: one or two grades up, among those the pool has
        List<Integer> rarer = grades.stream().filter(g -> g > grade).toList();
        if (!rarer.isEmpty() && random.getAsDouble() < FinishTable.Reel.NEAR_MISS) {
            int up = rarer.get(Math.min(rarer.size() - 1, (int) (random.getAsDouble() * 2)));
            cells.set(FinishTable.Reel.WIN_AT + 1, evenly(pool, up, random));
        }
        double land = (random.getAsDouble() * 2 - 1) * FinishTable.Reel.LAND;
        return new UnlockReel(cells, FinishTable.Reel.WIN_AT, land);
    }

    private static Cell drawn(UnlockPool pool, List<Integer> grades, double total, DoubleSupplier random) {
        double at = random.getAsDouble() * total;
        for (int g : grades) {
            at -= pool.weight(g);
            if (at < 0) {
                return evenly(pool, g, random);
            }
        }
        return evenly(pool, grades.get(grades.size() - 1), random);
    }

    private static Cell evenly(UnlockPool pool, int grade, DoubleSupplier random) {
        List<String> looks = pool.looks().get(grade);
        return new Cell(looks.get(Math.min(looks.size() - 1, (int) (random.getAsDouble() * looks.size()))), grade);
    }
}
