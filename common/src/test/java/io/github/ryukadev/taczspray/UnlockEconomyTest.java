package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.DoubleSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Draws, odds, the farm check, exchanges and the wallet, on the shipped finish table's plain pool. */
class UnlockEconomyTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    private static UnlockPool plain;
    private static UnlockPools pools;
    private static final UnlockRules RULES = UnlockRules.DEFAULT;

    @BeforeAll
    static void load() throws IOException {
        String json = Files.readString(Path.of("src/main/resources/data/taczspray/finish_table.json"),
                StandardCharsets.UTF_8);
        // as a server has it: the patterns, and the painted finishes that come with the mod, each on its gun
        FinishTable table = FinishTable.parse(JsonParser.parseString(json).getAsJsonObject())
                .withShipped(ShippedPaintings.read(Path.of("src/main/resources/assets/taczspray/painted"), Layouts.load("1.2.0")).entries(),
                        new java.util.HashSet<>());
        List<String> problems = new ArrayList<>();
        plain = UnlockPool.of(UnlockPool.PLAIN, table, FinishTable.Pool.ALL, problems::add);
        pools = UnlockPools.build(FinishOffer.build(table, () -> null, () -> null, null, List.of(), List.of()), RULES,
                p -> { });
        assertEquals(List.of(), problems, "every pattern has one grade");
    }

    private static UnlockRules rules(boolean duplicates, int pityGrade, int pityDraws, boolean pityOn) {
        UnlockRules d = RULES;
        return new UnlockRules(d.craftCans(), duplicates, d.price(), d.tenPrice(),
                new UnlockRules.Pity(pityOn, pityGrade, pityDraws), d.pigment(), d.creditsExchange(), d.creditsPercent(),
                d.patternExchange(), d.patternPrices(), d.creditsNames(), d.pigmentNames());
    }

    /** A draw from the plain pool. */
    private static UnlockDraw.Result draw(UnlockRecord r, UnlockRules rules, int count, UnlockDraw.Payment payment,
                                          boolean refunds, DoubleSupplier random) {
        return UnlockDraw.draw(r, plain, pools, rules, count, payment, refunds, random);
    }

    private static Exchange.Result toPattern(UnlockRecord r, String look, long seen) {
        return Exchange.toPattern(r, RULES, pools, look, seen);
    }

    private static UnlockRecord rich() {
        return UnlockRecord.empty(ME).withBalance("credits", 1_000_000);
    }

    private static UnlockRecord hasAll(UnlockRecord r) {
        for (List<String> looks : plain.looks().values()) {
            for (String l : looks) {
                r = r.unlock(l);
            }
        }
        return r;
    }

    // --- the pool

    @Test
    void thePlainPoolIsThePatterns() {
        // grades 1-4 are the patterns, the same on every gun; grade 5 the painted finishes, each bound to its gun
        assertEquals(29, plain.looks().entrySet().stream().filter(e -> e.getKey() < 5).mapToInt(e -> e.getValue().size())
                .sum());
        assertEquals(14, plain.looks().get(5).size());
        for (String look : plain.looks().getOrDefault(5, List.of())) {
            assertTrue(plain.boundGuns().containsKey(look), look);
        }
        for (int g = 1; g <= 4; g++) {
            for (String look : plain.looks().get(g)) {
                assertFalse(plain.boundGuns().containsKey(look), look);
            }
        }
    }

    // --- odds against draws

    @Test
    void theExactOddsAreWhatDrawingGives() {
        for (UnlockRules rules : List.of(rules(true, 4, 90, true), rules(true, 4, 10, true), rules(true, 2, 3, true),
                rules(true, 4, 90, false))) {
            PoolOdds odds = new PoolOdds(plain, rules.pity());
            double[] expected = odds.longRun();
            long[] counts = new long[Finish.GRADES];
            Random random = new Random(42);
            UnlockRecord r = rich();
            int n = 1_000_000;
            for (int i = 0; i < n / 10; i++) {
                UnlockDraw.Done d = (UnlockDraw.Done) draw(r.withBalance("credits", 1_000_000), rules,
                        10, UnlockDraw.Payment.CREDITS, true, random::nextDouble);
                d.pulls().forEach(p -> counts[p.grade() - 1]++);
                r = d.record();
            }
            for (int g = 0; g < Finish.GRADES; g++) {
                double seen = counts[g] / (double) n;
                double sigma = Math.sqrt(expected[g] * (1 - expected[g]) / n);
                assertTrue(Math.abs(seen - expected[g]) < 5 * sigma + 1e-9,
                        rules.pity() + " grade " + (g + 1) + ": exact " + expected[g] + ", drawn " + seen);
            }
        }
    }

    @Test
    void theNumbersTheReviewersSimulated() {
        // the first collector-or-better: the median draws as worked out (geometric; the pity caps it at 90)
        double hit = (plain.weight(4) + plain.weight(5)) / java.util.stream.IntStream.rangeClosed(1, 5)
                .mapToDouble(plain::weight).sum();
        int median = (int) Math.ceil(Math.log(0.5) / Math.log(1 - hit));
        assertEquals(median, medianDrawsToFirst(4, rules(true, 4, 90, false)), 4);
        assertEquals(Math.min(median, 90), medianDrawsToFirst(4, rules(true, 4, 90, true)), 4);
        // round 3: one given collector pattern, about 531 draws on average
        String target = plain.looks().get(4).get(0);
        Random random = new Random(3);
        double total = 0;
        int players = 3000;
        for (int p = 0; p < players; p++) {
            UnlockRecord r = rich();
            int draws = 0;
            while (!r.has(target)) {
                UnlockDraw.Done d = (UnlockDraw.Done) draw(r.withBalance("credits", 1_000_000),
                        RULES, 1, UnlockDraw.Payment.CREDITS, true, random::nextDouble);
                r = d.record();
                draws++;
            }
            total += draws;
        }
        double mean = total / players;
        assertTrue(Math.abs(mean - 531) < 531 * 0.08, "mean draws to one collector pattern " + mean);
    }

    private static int medianDrawsToFirst(int grade, UnlockRules rules) {
        Random random = new Random(7);
        int[] draws = new int[3001];
        for (int p = 0; p < draws.length; p++) {
            UnlockRecord r = rich();
            int n = 0;
            boolean got = false;
            while (!got) {
                UnlockDraw.Done d = (UnlockDraw.Done) draw(r.withBalance("credits", 1_000_000), rules,
                        1, UnlockDraw.Payment.CREDITS, true, random::nextDouble);
                r = d.record();
                n++;
                got = d.pulls().get(0).grade() >= grade;
            }
            draws[p] = n;
        }
        Arrays.sort(draws);
        return draws[draws.length / 2];
    }

    // --- the farm check

    @Test
    void thePityDoesNotMoveTheFarmCheckButThePigmentDoes() {
        // forced draws give no pigment, so even a pity on every draw cannot be farmed; generous pigment can
        for (int n : new int[]{1, 2, 5, 90}) {
            assertTrue(FarmCheck.refunds(plain, rules(true, 4, n, true), s -> {
                throw new AssertionError(s);
            }), "pity " + n);
        }
        UnlockRules d = RULES;
        UnlockRules generous = new UnlockRules(false, true, d.price(), d.tenPrice(), d.pity(), List.of(10L, 10L, 10L,
                40L, 100L), true, 10, true, d.patternPrices(), Map.of(), Map.of());
        List<String> problems = new ArrayList<>();
        assertFalse(FarmCheck.refunds(plain, generous, problems::add));
        assertEquals(1, problems.size());
    }

    @Test
    void whateverPassesCannotBeFarmed() {
        Random random = new Random(11);
        int passed = 0;
        for (int i = 0; i < 1000; i++) {
            long price = 1 + random.nextInt(500);
            long ten = 1 + random.nextInt((int) (price * 12));
            List<Long> pigment = new ArrayList<>();
            for (int g = 0; g < 5; g++) {
                pigment.add((long) random.nextInt(g < 2 ? 20 : 400));
            }
            UnlockRules d = RULES;
            UnlockRules rules = new UnlockRules(false, true, price, ten,
                    new UnlockRules.Pity(random.nextBoolean(), 1 + random.nextInt(5), 1 + random.nextInt(120)),
                    pigment, true, 1 + random.nextInt(60), true, d.patternPrices(), Map.of(), Map.of());
            if (!FarmCheck.refunds(plain, rules, s -> { })) {
                continue;
            }
            passed++;
            // simulate a player who has everything: what comes back must stay under 80% of what goes in
            UnlockRecord r = hasAll(rich());
            double back = 0;
            int draws = 0;
            double perPigment = FarmCheck.creditsPerPigment(rules);
            for (int k = 0; k < 400; k++) {
                UnlockDraw.Done one = (UnlockDraw.Done) draw(r.withBalance("credits", 1_000_000),
                        rules, 10, UnlockDraw.Payment.CREDITS, true, random::nextDouble);
                back += one.pigment() * perPigment;
                draws += 10;
                r = one.record();
            }
            // what the pigment really fetches, through the exchange, against what ten draws cost: under 80% (with room
            // for 4000 draws' chance)
            long fetched = Exchange.creditsFor(rules, Math.round(back / Math.max(perPigment, 1e-12)));
            double perTen = fetched * 10.0 / draws;
            assertTrue(perTen < ten * FarmCheck.MARGIN * 1.2 + 1, "config " + i + ": " + perTen + " of " + ten);
        }
        assertTrue(passed > 30, "only " + passed + " of 1000 random rules passed");
    }

    // --- draws

    @Test
    void tenAtOnceIsAllOrNothing() {
        UnlockRecord poor = UnlockRecord.empty(ME).withBalance("credits", RULES.tenPrice() - 1);
        UnlockDraw.Result r = draw(poor, RULES, 10, UnlockDraw.Payment.CREDITS, true,
                new Random(1)::nextDouble);
        assertEquals(new UnlockDraw.Refused(UnlockDraw.Refusal.CREDITS), r);
        UnlockDraw.Done d = (UnlockDraw.Done) draw(poor.withBalance("credits", RULES.tenPrice()),
                RULES, 10, UnlockDraw.Payment.CREDITS, true, new Random(1)::nextDouble);
        assertEquals(10, d.pulls().size());
        assertEquals(RULES.tenPrice(), d.cost());
        assertEquals(0, d.record().balance("credits"));
    }

    @Test
    void aCansDuplicatesGiveNothingCreditsDuplicatesGivePigment() {
        UnlockRecord all = hasAll(rich());
        UnlockDraw.Done can = (UnlockDraw.Done) draw(all, RULES, 10, UnlockDraw.Payment.ITEM, true,
                new Random(2)::nextDouble);
        assertEquals(0, can.pigment());
        assertEquals(0, can.cost());
        assertEquals(all.balance("credits"), can.record().balance("credits"));
        UnlockDraw.Done paid = (UnlockDraw.Done) draw(all, RULES, 10, UnlockDraw.Payment.CREDITS, true,
                new Random(2)::nextDouble);
        long expected = 0;
        for (UnlockDraw.Pull p : paid.pulls()) {
            assertFalse(p.fresh());
            expected += RULES.pigment().get(p.grade() - 1);
        }
        assertEquals(expected, paid.pigment());
        assertEquals(expected, paid.record().balance("pigment"));
        UnlockDraw.Done off = (UnlockDraw.Done) draw(all, RULES, 10, UnlockDraw.Payment.CREDITS,
                false, new Random(2)::nextDouble);
        assertEquals(0, off.pigment());
    }

    @Test
    void withoutDuplicatesOnlyNewOnesAndARefusalWhenTooFewAreLeft() {
        UnlockRules noDup = rules(false, 4, 90, true);
        UnlockRecord r = rich();
        for (int i = 0; i < plain.size() / 10; i++) {
            UnlockDraw.Done d = (UnlockDraw.Done) draw(r, noDup, 10, UnlockDraw.Payment.CREDITS, true,
                    new Random(i)::nextDouble);
            d.pulls().forEach(p -> assertTrue(p.fresh(), p.look()));
            r = d.record();
        }
        int left = plain.size() - r.unlocked().size();
        assertTrue(left < 10);
        UnlockRecord before = r;
        assertEquals(new UnlockDraw.Refused(UnlockDraw.Refusal.NOTHING_NEW), draw(before, noDup, 10,
                UnlockDraw.Payment.CREDITS, true, new Random(9)::nextDouble));
        if (left > 0) {
            UnlockDraw.Done one = (UnlockDraw.Done) draw(before, noDup, 1, UnlockDraw.Payment.CREDITS,
                    true, new Random(9)::nextDouble);
            assertTrue(one.pulls().get(0).fresh());
        }
    }

    @Test
    void thePityForcesTheLastDrawAndCountsPerPool() {
        UnlockRules rules = rules(true, 4, 5, true);
        UnlockRecord r = rich().withPity(UnlockPool.PLAIN, 4).withPity("other", 3);
        UnlockDraw.Done d = (UnlockDraw.Done) draw(r, rules, 1, UnlockDraw.Payment.CREDITS, true,
                () -> 0.0);
        assertTrue(d.pulls().get(0).forced());
        assertTrue(d.pulls().get(0).grade() >= 4);
        assertEquals(0, d.record().pity(UnlockPool.PLAIN));
        assertEquals(3, d.record().pity("other"));
        UnlockDraw.Done low = (UnlockDraw.Done) draw(rich(), rules, 1, UnlockDraw.Payment.CREDITS,
                true, () -> 0.0);
        assertEquals(1, low.pulls().get(0).grade());
        assertEquals(1, low.record().pity(UnlockPool.PLAIN));
    }

    @Test
    void theFirstUnlockShowsAndAPaintedOneGoesOnItsGun() {
        UnlockDraw.Done d = (UnlockDraw.Done) draw(rich(), RULES, 1, UnlockDraw.Payment.ITEM, true,
                () -> 0.0);
        String first = d.pulls().get(0).look();
        assertEquals(new UnlockRecord.Look(first), d.record().fallback());
        UnlockDraw.Done again = (UnlockDraw.Done) draw(d.record(), RULES, 1, UnlockDraw.Payment.ITEM,
                true, () -> 0.999);
        assertEquals(new UnlockRecord.Look(first), again.record().fallback(), "a choice already made stays");
        assertEquals(UnlockDraw.Applied.EVERY_GUN, d.pulls().get(0).applied());
        assertTrue(again.pulls().get(0).applied() != UnlockDraw.Applied.EVERY_GUN);
        Map.Entry<String, String> painted = plain.boundGuns().entrySet().iterator().next();
        UnlockRecord placed = UnlockDraw.place(rich().unlock(painted.getKey()), painted.getKey(), pools);
        assertEquals(new UnlockRecord.Look(painted.getKey()), placed.guns().get(painted.getValue()));
        assertNull(placed.fallback());
    }

    @Test
    void aPaintedUnlockIsKeptWhenThePlayersGunChoicesAreFull() {
        UnlockRecord full = rich();
        for (int i = 0; full.guns().size() < UnlockRecord.MAX_GUNS; i++) {
            full = full.withGun("tacz:filler_" + i, UnlockRecord.Random.FAVORITES);
        }
        Map.Entry<String, String> painted = plain.boundGuns().entrySet().iterator().next();
        UnlockRecord placed = UnlockDraw.place(full.unlock(painted.getKey()), painted.getKey(), pools);
        assertTrue(placed.has(painted.getKey()));
        assertNull(placed.guns().get(painted.getValue()));
    }

    /** What each of ten put on a gun is what the record then has: the pulls are told, not the record compared. */
    @Test
    void thePullsSayWhatTheyWerePutOn() {
        Random random = new Random(12);
        int every = 0;
        int its = 0;
        for (int i = 0; i < 300; i++) {
            UnlockRecord r = rich();
            UnlockDraw.Done d = (UnlockDraw.Done) draw(r, RULES, 10, UnlockDraw.Payment.CREDITS, true,
                    random::nextDouble);
            for (UnlockDraw.Pull p : d.pulls()) {
                switch (p.applied()) {
                    case EVERY_GUN -> {
                        every++;
                        assertEquals(new UnlockRecord.Look(p.look()), d.record().fallback());
                    }
                    case ITS_GUN -> {
                        its++;
                        assertEquals(new UnlockRecord.Look(p.look()),
                                d.record().guns().get(pools.bound().get(p.look())));
                    }
                    case NONE -> assertTrue(!p.fresh() || !new UnlockRecord.Look(p.look())
                            .equals(d.record().fallback()), p.toString());
                }
            }
            assertEquals(d.record().guns().size() + (d.record().fallback() != null ? 1 : 0),
                    d.pulls().stream().filter(p -> p.applied() != UnlockDraw.Applied.NONE).count());
        }
        assertTrue(every == 300 && its > 0, every + " " + its);
    }

    /** Other mods may change what a duplicate gives, and nothing else of the pull. */
    @Test
    void aPullWithOtherPigmentIsTheSameOtherwise() {
        UnlockDraw.Pull p = new UnlockDraw.Pull("walnut", 3, true, 0, true, UnlockDraw.Applied.EVERY_GUN);
        assertEquals(new UnlockDraw.Pull("walnut", 3, true, 7, true, UnlockDraw.Applied.EVERY_GUN), p.withPigment(7));
    }

    @Test
    void theSameNumbersGiveTheSameDraw() {
        UnlockDraw.Result a = draw(rich(), RULES, 10, UnlockDraw.Payment.CREDITS, true,
                new Random(5)::nextDouble);
        UnlockDraw.Result b = draw(rich(), RULES, 10, UnlockDraw.Payment.CREDITS, true,
                new Random(5)::nextDouble);
        assertEquals(a, b);
    }

    @Test
    void aPityOfOneWithoutDuplicatesOnceItsGradesAreHadDrawsOnWithoutIt() {
        UnlockRules rules = rules(false, 4, 1, true);
        UnlockRecord r = rich();
        for (int g = 4; g <= 5; g++) {
            for (String l : plain.looks().get(g)) {
                r = r.unlock(l);
            }
        }
        UnlockDraw.Done d = (UnlockDraw.Done) draw(r, rules, 10, UnlockDraw.Payment.CREDITS, true,
                new Random(4)::nextDouble);
        d.pulls().forEach(p -> assertTrue(p.fresh() && p.grade() < 4 && !p.forced(), p.toString()));
    }

    @Test
    void numbersAtTheEndsOfTheRangeDraw() {
        for (double x : new double[]{0, Math.nextDown(1.0), 1.0, 7, -3, Double.NaN}) {
            UnlockDraw.Done d = (UnlockDraw.Done) draw(rich(), RULES, 10, UnlockDraw.Payment.ITEM,
                    true, () -> x);
            assertEquals(10, d.pulls().size());
        }
    }

    @Test
    void aPlayerWhoChoseToSeeGunsAsTheyAreIsNotOverruled() {
        UnlockDraw.Done first = (UnlockDraw.Done) draw(rich(), RULES, 1, UnlockDraw.Payment.ITEM,
                true, () -> 0.0);
        UnlockRecord cleared = first.record().withFallback(null);
        UnlockDraw.Done next = (UnlockDraw.Done) draw(cleared, RULES, 1, UnlockDraw.Payment.ITEM,
                true, () -> 0.5);
        assertTrue(next.pulls().get(0).fresh());
        assertNull(next.record().fallback());
    }

    @Test
    void aPityThatCannotActKeepsItsCount() {
        UnlockRecord r = rich().withPity(UnlockPool.PLAIN, 40);
        UnlockDraw.Done d = (UnlockDraw.Done) draw(r, rules(true, 4, 90, false), 1,
                UnlockDraw.Payment.ITEM, true, () -> 0.0);
        assertEquals(40, d.record().pity(UnlockPool.PLAIN));
    }

    @Test
    void cansBringingThePityToItsLastDrawFetchNoPigment() {
        // the farm the reviews found: cans up to the last count, then the forced draw paid with credits
        UnlockRules rules = rules(true, 4, 90, true);
        UnlockRecord r = hasAll(rich());
        Random random = new Random(8);
        long paid = 0;
        long pigment = 0;
        int forced = 0;
        for (int i = 0; i < 20_000; i++) {
            boolean last = r.pity(UnlockPool.PLAIN) == 89;
            UnlockDraw.Done d = (UnlockDraw.Done) draw(r.withBalance("credits", 1_000_000), rules, 1,
                    last ? UnlockDraw.Payment.CREDITS : UnlockDraw.Payment.ITEM, true, random::nextDouble);
            if (last) {
                paid += rules.price();
                pigment += d.pigment();
                forced += d.pulls().get(0).forced() ? 1 : 0;
            }
            r = d.record();
        }
        assertTrue(forced > 0);
        assertEquals(0, pigment, "the forced draws gave pigment");
    }

    // --- exchanges and the wallet

    @Test
    void pigmentBuysCreditsAndChosenPatterns() {
        UnlockRecord r = UnlockRecord.empty(ME).withBalance("pigment", 700);
        Exchange.Done credits = (Exchange.Done) Exchange.toCredits(r, RULES, 30, UnlockDraw.UNSEEN);
        assertEquals(30 * RULES.price() * RULES.creditsPercent() / 100, credits.credits());
        assertEquals(670, credits.record().balance("pigment"));
        assertEquals(new Exchange.Refused(Exchange.Refusal.PIGMENT),
                Exchange.toCredits(r, RULES, 701, UnlockDraw.UNSEEN));
        assertEquals(new Exchange.Refused(Exchange.Refusal.PIGMENT), Exchange.toCredits(r, RULES, Long.MAX_VALUE,
                UnlockDraw.UNSEEN));
        UnlockRules cheap = new UnlockRules(false, true, 5, 50, RULES.pity(), RULES.pigment(), true, 10, true,
                RULES.patternPrices(), Map.of(), Map.of());
        // half a credit is not paid for with a pigment
        assertEquals(new Exchange.Refused(Exchange.Refusal.NOTHING),
                Exchange.toCredits(r, cheap, 1, UnlockDraw.UNSEEN));
        assertEquals(1, ((Exchange.Done) Exchange.toCredits(r, cheap, 2, UnlockDraw.UNSEEN)).credits());
        String collector = plain.looks().get(4).get(0);
        Exchange.Done chosen = (Exchange.Done) toPattern(r, collector, UnlockDraw.UNSEEN);
        assertTrue(chosen.record().has(collector));
        assertEquals(UnlockDraw.Applied.EVERY_GUN, chosen.applied(), "the first one the player has");
        assertEquals(UnlockDraw.Applied.NONE, credits.applied());
        assertEquals(100, chosen.record().balance("pigment"));
        assertEquals(new Exchange.Refused(Exchange.Refusal.HAD),
                toPattern(chosen.record(), collector, UnlockDraw.UNSEEN));
        String unique = plain.looks().get(5).get(0);
        assertEquals(new Exchange.Refused(Exchange.Refusal.NOT_CHOOSABLE), toPattern(r, unique, UnlockDraw.UNSEEN));
        assertEquals(new Exchange.Refused(Exchange.Refusal.NOT_CHOOSABLE), toPattern(r, "nope", UnlockDraw.UNSEEN));
        assertEquals(r.pity(UnlockPool.PLAIN), chosen.record().pity(UnlockPool.PLAIN));
        assertEquals(Long.MAX_VALUE / 2 > 0, Exchange.creditsFor(RULES, UnlockRecord.MOST) == UnlockRecord.MOST);
    }

    /** Prices change with a reload while a click is on its way: nobody pays what they were not shown. */
    @Test
    void nothingIsSpentAtAPriceThatWasNotShown() {
        UnlockRecord r = rich().withBalance("pigment", 1000);
        for (int count : new int[]{1, 10}) {
            long cost = count == 10 ? 450 : 50;
            for (long seen : new long[]{0, cost - 1, cost + 1, RULES.price(), RULES.tenPrice()}) {
                assertEquals(new UnlockDraw.Refused(UnlockDraw.Refusal.PRICE_CHANGED), UnlockDraw.draw(r, plain, pools,
                        RULES, 50, 450, count, seen, UnlockDraw.Payment.CREDITS, true, false, () -> 0.5), count + " "
                        + seen);
            }
            for (long seen : new long[]{cost, UnlockDraw.UNSEEN}) {
                UnlockDraw.Done d = (UnlockDraw.Done) UnlockDraw.draw(r, plain, pools, RULES, 50, 450, count, seen,
                        UnlockDraw.Payment.CREDITS, true, false, () -> 0.5);
                assertEquals(cost, d.cost());
                assertEquals(1_000_000 - cost, d.record().balance("credits"));
            }
        }
        // a can costs no credits, whatever is said of a price
        assertInstanceOf(UnlockDraw.Done.class, UnlockDraw.draw(r, plain, pools, RULES, 50, 450, 1, 7,
                UnlockDraw.Payment.ITEM, false, true, () -> 0.5));
        // 30 pigment at 10 percent of a draw of 100
        assertEquals(new Exchange.Refused(Exchange.Refusal.PRICE_CHANGED), Exchange.toCredits(r, RULES, 30, 299));
        assertEquals(new Exchange.Refused(Exchange.Refusal.PRICE_CHANGED), Exchange.toCredits(r, RULES, 30, 0));
        assertEquals(300, ((Exchange.Done) Exchange.toCredits(r, RULES, 30, 300)).credits());
        String standard = plain.looks().get(1).get(0);
        long price = RULES.patternPrice(1);
        assertEquals(new Exchange.Refused(Exchange.Refusal.PRICE_CHANGED), toPattern(r, standard, price - 1));
        assertEquals(price, ((Exchange.Done) toPattern(r, standard, price)).pigment());
    }

    @Test
    void theWalletTakesAllOrNothingAndEntersABatchOnce() {
        UnlockRecord r = UnlockRecord.empty(ME).withBalance("credits", 50);
        assertNull(Wallet.take(r, Wallet.CREDITS, 51));
        assertEquals(0, Wallet.take(r, Wallet.CREDITS, 50).balance("credits"));
        UnlockRecord once = ((Wallet.Entered) Wallet.deposit(r, "gd656", 7, 30)).record();
        assertEquals(80, once.balance("credits"));
        assertEquals(new Wallet.Refused(Wallet.Refusal.SEEN, 7), Wallet.deposit(once, "gd656", 7, 30));
        UnlockRecord twice = ((Wallet.Entered) Wallet.deposit(once, "gd656", 8, 30)).record();
        assertEquals(110, twice.balance("credits"));
        // a world rolled back two clearings cannot enter batch 7 again either
        assertEquals(new Wallet.Refused(Wallet.Refusal.SEEN, 8), Wallet.deposit(twice, "gd656", 7, 30));
        assertEquals(Wallet.Refusal.NEGATIVE, ((Wallet.Refused) Wallet.deposit(r, "gd656", 9, -5)).why());
        assertEquals(Wallet.Refusal.NEGATIVE, ((Wallet.Refused) Wallet.deposit(r, "gd656", -1, 5)).why());
        assertEquals(UnlockRecord.MOST, Wallet.add(r.withBalance("credits", UnlockRecord.MOST), Wallet.CREDITS, 5)
                .balance("credits"));
    }
}
