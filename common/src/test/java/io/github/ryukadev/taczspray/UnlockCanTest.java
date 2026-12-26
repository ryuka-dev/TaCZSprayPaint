package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a can does in unlock mode on small tables: what it refuses, and where an unlock is put. */
class UnlockCanTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    private static final UnlockRules RULES = UnlockRules.DEFAULT;
    private static final List<FinishTable.Band> BANDS = List.of(new FinishTable.Band(1.0, 1));

    private static FinishTable.Entry entry(String gun, String look, int grade) {
        return new FinishTable.Entry(gun.replace(':', '_') + "_" + look, gun, look, grade, 0, 1);
    }

    private static FinishTable table(FinishTable.Entry... entries) {
        return new FinishTable(new double[]{80, 16, 3, 0.6, 0.3}, BANDS, List.of(entries));
    }

    private static UnlockPools pools(FinishTable table, List<Series> series, List<String> problems) {
        FinishOffer offer = FinishOffer.build(table, () -> null, () -> null, null, List.of(), series);
        return UnlockPools.build(offer, RULES, problems::add);
    }

    private static UnlockCan.Result use(UnlockRecord r, String look, String series, int rolls, FinishTable table,
                                        UnlockPools pools) {
        return UnlockCan.use(r, look, series, rolls, table, pools, RULES, () -> 0.5);
    }

    @Test
    void aGunIdTheRecordCannotHoldBindsNothingAndCrashesNothing() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1), entry("Bad Gun", "solo", 5));
        List<String> problems = new ArrayList<>();
        UnlockPools pools = pools(table, List.of(), problems);
        assertTrue(problems.stream().anyMatch(p -> p.contains("solo") && p.contains("not a gun id")), problems::toString);
        UnlockCan.Done done = assertInstanceOf(UnlockCan.Done.class,
                use(UnlockRecord.empty(ME), "solo", null, 1, table, pools));
        assertTrue(done.record().has("solo"));
        assertEquals(Map.of(), done.record().guns());
    }

    @Test
    void aCanOfOneFinishIsRefusedWhenTheRecordIsFull() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1));
        UnlockRecord r = UnlockRecord.empty(ME);
        for (int i = 0; i < UnlockRecord.MAX_UNLOCKED; i++) {
            r = r.unlock("x" + i);
        }
        assertEquals(new UnlockCan.Refused(UnlockCan.Refusal.FULL, "plainx"),
                use(r, "plainx", null, 1, table, pools(table, List.of(), new ArrayList<>())));
        assertEquals(UnlockCan.Refusal.FULL, ((UnlockCan.Refused) use(r, null, null, 1, table,
                pools(table, List.of(), new ArrayList<>()))).why());
    }

    @Test
    void aCaseOfOneFinishIsRefusedAndKept() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1));
        assertEquals(new UnlockCan.Refused(UnlockCan.Refusal.CASE_OF_ONE, "plainx"),
                use(UnlockRecord.empty(ME), "plainx", null, 10, table, pools(table, List.of(), new ArrayList<>())));
    }

    @Test
    void aSeriesWhoseWeightsLeaveNothingSaysSoInsteadOfThatItIsGone() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1), entry("tacz:ak47", "fancy", 4));
        Series low = new Series("lowonly", Map.of(), Set.of("plainx"), new double[]{0, 0, 0, 0, 1});
        List<String> problems = new ArrayList<>();
        UnlockPools pools = pools(table, List.of(low), problems);
        assertTrue(pools.empty(UnlockPool.seriesKey("lowonly")));
        assertTrue(problems.stream().anyMatch(p -> p.contains("series.lowonly") && p.contains("nothing to draw")),
                problems::toString);
        assertEquals(new UnlockCan.Refused(UnlockCan.Refusal.EMPTY, "lowonly"),
                use(UnlockRecord.empty(ME), null, "lowonly", 1, table, pools));
        assertEquals(new UnlockCan.Refused(UnlockCan.Refusal.NO_SERIES, "gone"),
                use(UnlockRecord.empty(ME), null, "gone", 1, table, pools));
    }

    @Test
    void aPlainPoolThatIsNotThereNamesNoSeriesItCannotName() {
        UnlockCan.Refused no = assertInstanceOf(UnlockCan.Refused.class,
                use(UnlockRecord.empty(ME), null, null, 1, FinishTable.EMPTY, UnlockPools.NONE));
        assertEquals(UnlockCan.Refusal.EMPTY, no.why());
        assertNull(no.subject());
    }

    @Test
    void aGradeWeighedAtNothingDoesNotMakeAPatternLookBoundToOneGun() {
        // gold is on two guns, at two grades; the plain pool leaves out grade 1
        FinishTable table = table(entry("tacz:ak47", "gold", 1), entry("tacz:m4a1", "gold", 4),
                entry("tacz:ak47", "other", 4));
        UnlockPool pool = UnlockPool.of("p", table, new FinishTable.Pool(null, new double[]{0, 1, 1, 1, 1}), p -> { });
        assertTrue(pool.has("gold"));
        assertNull(pool.boundGuns().get("gold"));
    }

    @Test
    void theFirstPatternNotBoundToAGunIsShownOnEveryGunAfterBoundOnes() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1), entry("tacz:m4a1", "plainx", 1),
                entry("tacz:ak47", "solo", 5), entry("tacz:ak47", "plainy", 1), entry("tacz:m4a1", "plainy", 1));
        UnlockPools pools = pools(table, List.of(), new ArrayList<>());
        UnlockCan.Done done = (UnlockCan.Done) use(UnlockRecord.empty(ME), "solo", null, 1, table, pools);
        assertEquals(Map.of("tacz:ak47", new UnlockRecord.Look("solo")), done.record().guns());
        assertNull(done.record().fallback());
        assertEquals(UnlockDraw.Applied.ITS_GUN, done.pulls().get(0).applied());
        done = (UnlockCan.Done) use(done.record(), "plainx", null, 1, table, pools);
        assertEquals(new UnlockRecord.Look("plainx"), done.record().fallback());
        assertEquals(UnlockDraw.Applied.EVERY_GUN, done.pulls().get(0).applied());
        // and not again: the player's choice stands
        done = (UnlockCan.Done) use(done.record().withFallback(null), "plainy", null, 1, table, pools);
        assertNull(done.record().fallback());
        assertEquals(UnlockDraw.Applied.NONE, done.pulls().get(0).applied());
    }

    /** A painted finish from the plain pool, then the first pattern from a series that does not have it. */
    @Test
    void aSeriesTakesALookOfAnotherPoolThatIsBoundToOneGunAsSuch() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1), entry("tacz:m4a1", "plainx", 1),
                entry("tacz:ak47", "solo", 5));
        Series series = new Series("metal", Map.of(), Set.of("plainx"), null);
        UnlockPools pools = pools(table, List.of(series), new ArrayList<>());
        UnlockRecord r = UnlockRecord.empty(ME).unlock("solo");
        r = ((UnlockCan.Done) use(r, null, "metal", 1, table, pools)).record();
        assertEquals(new UnlockRecord.Look("plainx"), r.fallback());
    }

    /** However the first pattern comes: a painted finish the player has is one even where no pool gives it any more. */
    @Test
    void aLookNoPoolHasIsStillBoundToItsGun() {
        FinishTable table = table(entry("tacz:ak47", "plainx", 1), entry("tacz:m4a1", "plainx", 1),
                entry("tacz:ak47", "solo", 5));
        UnlockPools pools = UnlockPools.build(FinishOffer.build(table, () -> null, () -> null, "metal", List.of(),
                List.of(new Series("metal", Map.of(), Set.of("plainx"), null))), RULES, p -> { });
        assertTrue(pools.all().values().stream().noneMatch(e -> e.pool().has("solo")));
        UnlockRecord r = UnlockRecord.empty(ME).unlock("solo").withBalance(Wallet.CREDITS, 1000)
                .withBalance(Wallet.PIGMENT, 1000);
        UnlockRecord.Look first = new UnlockRecord.Look("plainx");
        assertEquals(first, ((UnlockCan.Done) use(r, null, null, 1, table, pools)).record().fallback());
        assertEquals(first, ((UnlockCan.Done) use(r, "plainx", null, 1, table, pools)).record().fallback());
        assertEquals(first, ((UnlockDraw.Done) UnlockDraw.draw(r, pools.plain().pool(), pools, RULES, 1,
                UnlockDraw.Payment.CREDITS, true, () -> 0.5)).record().fallback());
        assertEquals(first, ((Exchange.Done) Exchange.toPattern(r, RULES, pools, "plainx", UnlockDraw.UNSEEN)).record()
                .fallback());
    }
}
