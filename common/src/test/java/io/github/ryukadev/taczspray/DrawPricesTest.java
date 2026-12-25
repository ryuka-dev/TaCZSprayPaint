package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an owner is told about the prices of draws: the lowest at which duplicates give pigment, and likely slips. */
class DrawPricesTest {
    private static FinishTable table;
    private static UnlockPool plain;
    private static Series metal;

    @BeforeAll
    static void load() throws IOException {
        table = FinishTable.parse(json("src/main/resources/data/taczspray/finish_table.json"))
                .withShipped(ShippedPaintings.read(Path.of("src/main/resources/assets/taczspray/painted"),
                        Layouts.load("1.2.0")).entries(), new HashSet<>());
        plain = UnlockPool.of(UnlockPool.PLAIN, table, FinishTable.Pool.ALL, p -> { });
        metal = Series.parse("metal", json("src/main/resources/taczspray-examples/series/metal.json"));
    }

    private static com.google.gson.JsonObject json(String path) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static UnlockRules rules(long price, long ten, List<Long> pigment, long percent) {
        UnlockRules d = UnlockRules.DEFAULT;
        return new UnlockRules(false, true, price, ten, d.pity(), pigment, true, percent, true, d.patternPrices(),
                Map.of(), Map.of());
    }

    private static List<String> problems(Series... series) {
        List<String> problems = new ArrayList<>();
        UnlockPools.build(FinishOffer.build(table, () -> null, () -> null, null, List.of(), List.of(series)),
                UnlockRules.DEFAULT, problems::add);
        return problems;
    }

    @Test
    void theLeastPricesAreWhereASeriesRefundsTurnOn() {
        Random random = new Random(5);
        UnlockPool series = UnlockPool.of("series.metal", table, metal.pool(), p -> { });
        for (int i = 0; i < 300; i++) {
            List<Long> pigment = new ArrayList<>();
            for (int g = 0; g < 5; g++) {
                pigment.add((long) random.nextInt(g < 3 ? 30 : 300));
            }
            UnlockRules rules = rules(1 + random.nextInt(500), 1 + random.nextInt(5000), pigment,
                    random.nextInt(100));
            FarmCheck.Least least = FarmCheck.least(series, rules);
            assertNotNull(least, "a series' own price can always be high enough");
            assertTrue(FarmCheck.refunds(series, rules, least.price(), least.tenPrice(), p -> { }), rules + " " + least);
            if (least.price() > 1) {
                assertFalse(FarmCheck.refunds(series, rules, least.price() - 1, least.tenPrice(), p -> { }),
                        rules + " " + least);
            }
            if (least.tenPrice() > 1) {
                assertFalse(FarmCheck.refunds(series, rules, least.price(), least.tenPrice() - 1, p -> { }),
                        rules + " " + least);
            }
        }
    }

    /** Each of the numbers may be this high, and the server works this out while it starts. */
    @Test
    void noPriceIsFoundAtOnceWhereTheNumbersAreAtTheirMost() {
        long most = UnlockRules.MOST;
        UnlockPool series = UnlockPool.of("series.metal", table, metal.pool(), p -> { });
        for (UnlockPool pool : List.of(plain, series)) {
            for (long percent : new long[]{100, 1000}) {
                UnlockRules rules = rules(most, most, List.of(most, most, most, most, most), percent);
                List<String> said = new ArrayList<>();
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                    assertNull(FarmCheck.least(pool, rules));
                    assertFalse(FarmCheck.refunds(pool, rules, said::add));
                }, pool.key() + " " + percent);
                assertTrue(said.get(0).contains("exchange.credits_percent or pigment.per_grade is lower"),
                        said.toString());
            }
        }
        // a series' price at the most a draw may cost is still found
        UnlockRules high = rules(most / 10, most, List.of(5L, 5L, 5L, 5L, 5L), 10);
        FarmCheck.Least least = FarmCheck.least(series, high);
        assertNotNull(least);
        assertTrue(least.tenPrice() > most / 2, least.toString());
        assertTrue(FarmCheck.refunds(series, high, least.price(), least.tenPrice(), p -> { }));
        assertFalse(FarmCheck.refunds(series, high, least.price(), least.tenPrice() - 1, p -> { }));
    }

    @Test
    void aHigherPriceDoesNotTurnOnThePlainPoolsRefunds() {
        // what a pigment is worth is a percentage of this very price
        List<Long> generous = List.of(10L, 10L, 10L, 40L, 100L);
        for (long price : new long[]{1, 100, 1_000_000}) {
            assertNull(FarmCheck.least(plain, rules(price, price * 10, generous, 10)));
        }
        List<String> said = new ArrayList<>();
        assertFalse(FarmCheck.refunds(plain, rules(100, 1000, generous, 10), said::add));
        assertTrue(said.get(0).contains("exchange.credits_percent or pigment.per_grade is lower"), said.toString());
        // only ten draws are too cheap: their price is the one to change
        UnlockRules cheapTen = rules(100, 100, UnlockRules.DEFAULT.pigment(), 10);
        assertFalse(FarmCheck.refunds(plain, cheapTen, said::add));
        FarmCheck.Least least = FarmCheck.least(plain, cheapTen);
        assertEquals(100, least.price());
        assertTrue(FarmCheck.refunds(plain, cheapTen, 100, least.tenPrice(), p -> { }));
        assertFalse(FarmCheck.refunds(plain, cheapTen, 100, least.tenPrice() - 1, p -> { }));
        assertTrue(said.get(1).contains("ten " + least.tenPrice() + " or more"), said.toString());
    }

    @Test
    void theOddsForAdminsHaveTheLeastPricesOnlyWhileRefundsAreOff() {
        UnlockPool series = UnlockPool.of("series.metal", table, metal.pool(), p -> { });
        assertEquals(FarmCheck.least(series, UnlockRules.DEFAULT), OddsView.of(series, UnlockRules.DEFAULT, 100, 1000,
                false, null, true).admin().least());
        assertNull(OddsView.of(series, UnlockRules.DEFAULT, 140, 1400, true, null, true).admin().least());
    }

    @Test
    void theExampleSeriesCanBeDrawnWithCreditsAndGivesPigment() {
        assertNotNull(metal.credits());
        UnlockPools pools = UnlockPools.build(FinishOffer.build(table, () -> null, () -> null, null, List.of(),
                List.of(metal)), UnlockRules.DEFAULT, p -> { });
        assertTrue(pools.series("metal").refunds());
        assertEquals(metal.credits(), pools.series("metal").prices());
    }

    @Test
    void aSeriesTenPriceIsCheckedLikeTheGlobalOne() {
        Set<String> looks = metal.looks();
        assertTrue(problems(new Series("a", Map.of(), looks, metal.grades(), new Series.Prices(1000, 4000))).stream()
                .anyMatch(p -> p.startsWith("series a: credits ten_price = 4000 is less than half")));
        assertTrue(problems(new Series("a", Map.of(), looks, metal.grades(), new Series.Prices(1000, 20_000))).stream()
                .anyMatch(p -> p.startsWith("series a: credits ten_price = 20000 is more than ten")));
        assertTrue(problems(new Series("a", Map.of(), looks, metal.grades(), new Series.Prices(1000, 9000)),
                new Series("b", Map.of(), looks, metal.grades(), null)).stream().noneMatch(p -> p.contains("ten_price")));
    }
}
