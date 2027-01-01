package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OddsViewTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    private static UnlockPool plain;

    @BeforeAll
    static void load() throws IOException {
        String json = Files.readString(Path.of("src/main/resources/data/taczspray/finish_table.json"),
                StandardCharsets.UTF_8);
        FinishTable table = FinishTable.parse(JsonParser.parseString(json).getAsJsonObject())
                .withShipped(ShippedPaintings.read(Path.of("src/main/resources/assets/taczspray/painted"),
                        Layouts.load("1.2.0")).entries(), new HashSet<>());
        plain = UnlockPool.of(UnlockPool.PLAIN, table, FinishTable.Pool.ALL, p -> { });
    }

    @Test
    void everyPatternsChanceAddsUpToOne() {
        OddsView v = OddsView.of(plain, UnlockRules.DEFAULT, true, null, false);
        assertEquals(plain.size(), v.looks().size());
        assertEquals(1, v.looks().stream().mapToDouble(OddsView.LookChance::base).sum(), 1e-12);
        assertEquals(1, v.looks().stream().mapToDouble(OddsView.LookChance::longRun).sum(), 1e-12);
        // rarest first, and the pity lifts the rare grades in the long run
        assertEquals(5, v.looks().get(0).grade());
        assertTrue(v.longRun()[4] > v.base()[4]);
        assertTrue(v.looks().stream().filter(l -> l.grade() == 5).allMatch(l -> l.gun() != null));
        assertNull(v.personal());
        assertNull(v.admin());
    }

    @Test
    void aPlayersLine() {
        UnlockRecord r = UnlockRecord.empty(ME);
        OddsView.Personal fresh = OddsView.of(plain, UnlockRules.DEFAULT, true, r, false).personal();
        assertEquals(plain.size(), fresh.missing());
        assertEquals(1, fresh.nextNew(), 1e-12);
        assertEquals(UnlockRules.DEFAULT.pity().draws(), fresh.untilPity());
        for (List<String> looks : plain.looks().values()) {
            for (String l : looks) {
                r = r.unlock(l);
            }
        }
        OddsView.Personal all = OddsView.of(plain, UnlockRules.DEFAULT, true,
                r.withPity(UnlockPool.PLAIN, UnlockRules.DEFAULT.pity().draws() - 1), false).personal();
        assertEquals(0, all.missing());
        assertEquals(0, all.nextNew(), 1e-12);
        assertEquals(1, all.untilPity());
    }

    /** A client knows the count and the looks, not the record: to the bit what the command says of it. */
    @Test
    void theSameFromTheCountAndTheLooks() {
        UnlockRecord r = UnlockRecord.empty(ME).withPity(UnlockPool.PLAIN, 53);
        int i = 0;
        for (List<String> looks : plain.looks().values()) {
            for (String l : looks) {
                r = i++ % 3 == 0 ? r.unlock(l) : r;
            }
        }
        OddsView of = OddsView.of(plain, UnlockRules.DEFAULT, 100, 1000, true, r, false);
        OddsView from = OddsView.of(plain, UnlockRules.DEFAULT, 100, 1000, true, 53, r::has);
        assertEquals(of.personal(), from.personal());
        assertArrayEquals(of.longRun(), from.longRun());
        assertEquals(of.looks(), from.looks());
        assertNull(from.admin());
    }

    @Test
    void theAdminsBreakEvenIsWhereADrawGivesBackTheLimit() {
        OddsView.Admin a = OddsView.of(plain, UnlockRules.DEFAULT, true, null, true).admin();
        PoolOdds odds = new PoolOdds(plain, UnlockRules.DEFAULT.pity());
        assertEquals(odds.refundPerDraw(UnlockRules.DEFAULT), a.pigmentPerDraw(), 1e-12);
        assertEquals(a.limit(), a.pigmentPerDraw() * a.breakEven(), 1e-9);
        assertTrue(a.creditsPerDraw() < a.limit());
        OddsView.Admin off = OddsView.of(plain, UnlockRules.DEFAULT, false, null, true).admin();
        assertEquals(0, off.pigmentPerDraw());
        assertEquals(Double.POSITIVE_INFINITY, off.breakEven());
    }
}
