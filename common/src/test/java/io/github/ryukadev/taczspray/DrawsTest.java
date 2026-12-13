package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.DoubleSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link Draws#roll} is the loop the spray can used to run itself: same finishes, same random numbers used. */
class DrawsTest {
    /** A spray can case rolls ten (TenPull.SIZE in the loaders). */
    private static final int TEN = 10;

    private static FinishTable shipped() throws IOException {
        String json = Files.readString(Path.of("src/main/resources/data/taczspray/finish_table.json"),
                StandardCharsets.UTF_8);
        return FinishTable.parse(JsonParser.parseString(json).getAsJsonObject());
    }

    /** The loop as it stood in SprayCanItem.apply before it moved here. */
    private static List<Finish> oldLoop(FinishTable table, String id, FinishTable.Pool pool, int rolls,
                                        DoubleSupplier random) {
        List<Finish> rolled = new ArrayList<>();
        for (int i = 0; pool != null && i < rolls; i++) {
            table.roll(id, pool, random).ifPresent(rolled::add);
        }
        return rolled;
    }

    @Test
    void sameFinishesAndSameRandomNumbersAsTheOldLoop() throws IOException {
        FinishTable table = shipped();
        List<FinishTable.Pool> pools = List.of(FinishTable.Pool.ALL, FinishTable.Pool.of("malachite"),
                FinishTable.Pool.of("no_such_look"),
                new FinishTable.Pool(Set.of("malachite", "carbon", "walnut"), new double[]{5, 4, 3, 2, 1}));
        List<String> guns = new ArrayList<>(table.guns());
        guns.add("tacz:no_such_gun");
        int compared = 0;
        int rolledAny = 0;
        for (String gun : guns) {
            for (FinishTable.Pool pool : pools) {
                for (int rolls : new int[]{1, TEN}) {
                    for (long seed = 0; seed < 8; seed++) {
                        Random a = new Random(seed * 1_000_003L + gun.hashCode());
                        Random b = new Random(seed * 1_000_003L + gun.hashCode());
                        List<Finish> before = oldLoop(table, gun, pool, rolls, a::nextDouble);
                        List<Finish> after = Draws.roll(table, gun, pool, rolls, b::nextDouble);
                        assertEquals(before, after, gun + " " + pool.looks() + " x" + rolls + " seed " + seed);
                        assertEquals(a.nextLong(), b.nextLong(), "random numbers used differ for " + gun);
                        compared++;
                        if (!after.isEmpty()) {
                            rolledAny++;
                        }
                    }
                }
            }
        }
        assertTrue(rolledAny > compared / 4, "too few draws rolled anything: " + rolledAny + " of " + compared);
    }

    @Test
    void aGunWithNothingInThePoolRollsNothingAndUsesNoRandomNumbers() throws IOException {
        FinishTable table = shipped();
        Random r = new Random(7);
        long next = new Random(7).nextLong();
        assertEquals(List.of(), Draws.roll(table, "tacz:no_such_gun", FinishTable.Pool.ALL, TEN,
                r::nextDouble));
        assertEquals(next, r.nextLong());
        assertEquals(Optional.empty(), table.roll("tacz:no_such_gun", FinishTable.Pool.ALL, r::nextDouble));
    }
}
