package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unlock mode's rules and pools as a client is told them: they say the same there, and nothing sent can do harm. */
class RulesWireTest {
    private static final UnlockRules RULES = new UnlockRules(true, false, 120, 1100, new UnlockRules.Pity(true, 3, 7),
            List.of(1L, 2L, 3L, 4L, UnlockRules.MOST), false, 25, true, List.of(0L, 10L, 20L, 30L, 40L),
            Map.of("*", "Coins", "zh_cn", "金币"), Map.of("fr_fr", "Éclats 🎨"));

    /** Twelve looks on two guns, those that divide by five on one of them; a series at its own prices, one at none. */
    private static UnlockPools pools(UnlockRules rules, @Nullable String plainSeries) {
        List<FinishTable.Entry> entries = new ArrayList<>();
        for (int l = 0; l < 12; l++) {
            entries.add(new FinishTable.Entry("ak47_look" + l, "tacz:ak47", "look" + l, 1 + l % 5, 0, 1));
            if (l % 5 != 0) {
                entries.add(new FinishTable.Entry("m4a1_look" + l, "tacz:m4a1", "look" + l, 1 + l % 5, 0, 1));
            }
        }
        FinishTable table = new FinishTable(new double[]{80, 16, 3, 0.6, 0.3}, List.of(new FinishTable.Band(1, 1)),
                entries);
        List<Series> series = List.of(
                new Series("free", Map.of(), Set.of("look1", "look5", "look6"), null, null),
                new Series("metal", Map.of(), Set.of("look1", "look2", "look3", "look10"),
                        new double[]{0, 1.5, 2, 3, 0.1}, new Series.Prices(50, 450)),
                new Series("nothing", Map.of(), Set.of("look0"), new double[]{0, 1, 1, 1, 1}, null));
        return UnlockPools.build(FinishOffer.build(table, () -> null, () -> null, plainSeries, List.of(), series),
                rules, p -> { });
    }

    private static UnlockRules with(Map<String, String> credits, Map<String, String> pigment) {
        UnlockRules d = UnlockRules.DEFAULT;
        return new UnlockRules(false, d.duplicates(), d.price(), d.tenPrice(), d.pity(), d.pigment(),
                d.creditsExchange(), d.creditsPercent(), d.patternExchange(), d.patternPrices(), credits, pigment);
    }

    @Test
    void theClientSaysWhatTheServerDoes() {
        UnlockPools pools = pools(RULES, null);
        RulesWire.Rules back = RulesWire.decode(RulesWire.encode(RULES, pools), pools.bound());
        UnlockRules r = back.rules();
        assertFalse(r.craftCans(), "not told: the client's own recipes say");
        assertEquals(RULES, new UnlockRules(true, r.duplicates(), r.price(), r.tenPrice(), r.pity(), r.pigment(),
                r.creditsExchange(), r.creditsPercent(), r.patternExchange(), r.patternPrices(), r.creditsNames(),
                r.pigmentNames()));
        assertEquals(List.of("plain", "series.free", "series.metal"), List.copyOf(back.pools().all().keySet()));
        assertEquals(List.copyOf(pools.all().keySet()), List.copyOf(back.pools().all().keySet()), "in the same order");
        UnlockRecord player = UnlockRecord.empty(new java.util.UUID(1, 2)).unlock("look1").unlock("look5");
        pools.all().forEach((key, e) -> {
            UnlockPools.Entry b = back.pools().all().get(key);
            assertEquals(e.prices(), b.prices());
            assertEquals(e.refunds(), b.refunds());
            assertEquals(e.pool().looks(), b.pool().looks());
            assertArrayEquals(e.pool().weights(), b.pool().weights());
            assertEquals(e.pool().boundGuns(), b.pool().boundGuns());
            OddsView is = OddsView.of(e.pool(), RULES, e.refunds(), player, false);
            OddsView told = OddsView.of(b.pool(), r, b.refunds(), player, false);
            assertArrayEquals(is.base(), told.base());
            assertArrayEquals(is.longRun(), told.longRun());
            assertEquals(is.looks(), told.looks());
            assertEquals(is.personal(), told.personal());
        });
        assertTrue(pools.all().get("plain").pool().boundGuns().containsKey("look5"));
        assertEquals(pools.bound(), back.pools().bound());
        for (int l = 0; l < 13; l++) {
            UnlockPools.Choosable is = pools.choosableFrom("look" + l);
            UnlockPools.Choosable told = back.pools().choosableFrom("look" + l);
            assertEquals(is == null ? null : is.pool().key() + is.grade(),
                    told == null ? null : told.pool().key() + told.grade());
        }
    }

    @Test
    void whyThereIsNoPlainPoolIsTold() {
        UnlockPools here = pools(RULES, null);
        assertFalse(here.empty("plain"));
        UnlockPools empty = RulesWire.decode(RulesWire.encode(RULES, pools(RULES, "nothing")), Map.of()).pools();
        assertNull(empty.plain());
        assertTrue(empty.empty("plain"));
        assertNull(empty.missingPlainSeries());
        UnlockPools missing = RulesWire.decode(RulesWire.encode(RULES, pools(RULES, "gone")), Map.of()).pools();
        assertNull(missing.plain());
        assertFalse(missing.empty("plain"));
        assertNotNull(missing.missingPlainSeries());
        // no finishes at all
        UnlockPools none = RulesWire.decode(RulesWire.encode(RULES, UnlockPools.NONE), Map.of()).pools();
        assertNull(none.plain());
        assertEquals(Map.of(), none.all());
        assertNull(none.choosableFrom("look1"));
    }

    /** Where a look can be had for pigment, worked out once, is what going through the pools for each look says. */
    @Test
    void whereALookCanBeHadIsTheFirstPoolCreditsDrawFrom() {
        for (String plainSeries : Arrays.asList(null, "metal", "free", "nothing", "gone")) {
            UnlockPools pools = pools(RULES, plainSeries);
            for (int l = 0; l < 13; l++) {
                String look = "look" + l;
                UnlockPool first = null;
                if (pools.plain() != null && pools.plain().pool().has(look)) {
                    first = pools.plain().pool();
                } else {
                    for (UnlockPools.Entry e : pools.all().values()) {
                        if (first == null && e.prices() != null && e.pool().has(look)) {
                            first = e.pool();
                        }
                    }
                }
                UnlockPools.Choosable from = pools.choosableFrom(look);
                assertEquals(first, from == null ? null : from.pool(), plainSeries + " " + look);
                if (from != null) {
                    assertEquals(first.gradeOf(look), from.grade());
                }
            }
        }
        assertEquals("series.metal", pools(RULES, "free").choosableFrom("look2").pool().key());
        assertNull(pools(RULES, "metal").choosableFrom("look6"), "only in a series credits do not draw from");
    }

    @Test
    void namesAreCutToWhatIsSentAndTheOneForEveryLanguageStays() {
        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i < 100; i++) {
            many.put("l_" + i, "Name " + i);
        }
        many.put("*", "漆".repeat(32));
        UnlockRules back = RulesWire.decode(RulesWire.encode(with(many, Map.of()), UnlockPools.NONE), Map.of()).rules();
        assertEquals(RulesWire.MOST_NAMES, back.creditsNames().size());
        assertEquals("漆".repeat(32), UnlockRules.nameFor(back.creditsNames(), "xx_yy"));
        assertEquals("Name 0", UnlockRules.nameFor(back.creditsNames(), "l_0"));
    }

    /** A name the settings file would not take is not taken from a server either. */
    @Test
    void aNameTheFileWouldNotTakeIsRefused() {
        for (String name : List.of("", " ", "§cRed", "a\nb", "a\u202Eb", "x".repeat(33), "🎨".repeat(33))) {
            assertThrows(UnlockWire.Bad.class, () -> RulesWire.decode(RulesWire.encode(with(Map.of("*", name),
                    Map.of()), UnlockPools.NONE), Map.of()), name);
        }
        assertEquals("🎨".repeat(32), RulesWire.decode(RulesWire.encode(with(Map.of("*", "🎨".repeat(32)), Map.of()),
                UnlockPools.NONE), Map.of()).rules().creditsNames().get("*"));
        byte[] good = RulesWire.encode(with(Map.of("*", "Coins"), Map.of()), UnlockPools.NONE);
        byte[] bad = good.clone();
        bad[indexOf(good, "Coins")] = (byte) 0xC3;
        assertThrows(UnlockWire.Bad.class, () -> RulesWire.decode(bad, Map.of()), "not UTF-8");
        byte[] language = good.clone();
        language[indexOf(good, "Coins") - 2] = 'A';
        assertThrows(UnlockWire.Bad.class, () -> RulesWire.decode(language, Map.of()));
    }

    private static int indexOf(byte[] bytes, String text) {
        return new String(bytes, StandardCharsets.ISO_8859_1).indexOf(text);
    }

    /** No server can send a pool whose odds cannot be worked out: a page would fail on them each time it is drawn. */
    @Test
    void aPoolWithoutOddsIsRefused() {
        double inf = Double.POSITIVE_INFINITY;
        double max = Double.MAX_VALUE;
        Map<Integer, List<String>> two = Map.of(1, List.of("a"), 2, List.of("b"));
        for (double[] w : new double[][]{{0, 0, 1, 1, 1}, {-1, 2, 0, 0, 0}, {Double.NaN, 1, 0, 0, 0}, {inf, 1, 0, 0, 0},
                {max, max, 0, 0, 0}, {1, 1, 0, 0, Double.NaN}}) {
            assertThrows(UnlockWire.Bad.class, () -> RulesWire.decode(RulesWire.encode(RULES, one("series.x", two, w,
                    null)), Map.of()), Arrays.toString(w));
        }
        for (double[] w : new double[][]{{max, 0, 0, 0, 0}, {Double.MIN_VALUE, 0, 0, 0, 0}, {1, 1, max, max, max}}) {
            UnlockPool back = RulesWire.decode(RulesWire.encode(RULES, one("series.x", two, w, null)), Map.of()).pools()
                    .all().get("series.x").pool();
            double sum = Arrays.stream(new PoolOdds(back, RULES.pity()).longRun()).sum();
            assertEquals(1, sum, 1e-9, Arrays.toString(w));
        }
        double[] fine = {1, 1, 1, 1, 1};
        // a look at two grades, a key that is no pool's, the plain pool at a price of its own or at none
        for (UnlockPools bad : List.of(
                one("series.x", Map.of(1, List.of("a"), 2, List.of("a")), fine, null),
                one("x", two, fine, null), one("series.", two, fine, null), one("series.a.b", two, fine, null),
                one("plain", two, fine, new Series.Prices(1, 1)), one("plain", two, fine, null))) {
            assertThrows(UnlockWire.Bad.class, () -> RulesWire.decode(RulesWire.encode(RULES, bad), Map.of()));
        }
        assertNotNull(RulesWire.decode(RulesWire.encode(RULES, one("plain", two, fine, new Series.Prices(120, 1100))),
                Map.of()).pools().plain());
    }

    private static UnlockPools one(String key, Map<Integer, List<String>> looks, double[] weights,
                                   @Nullable Series.Prices prices) {
        return UnlockPools.received(Map.of(key, new UnlockPools.Entry(new UnlockPool(key, looks, weights, Map.of()),
                true, prices)), false, false, Map.of());
    }

    /** Whatever the bytes, the client has rules it can show whole, or none. */
    @Test
    void anyBytesDecodeToRulesThatCanBeShownOrAreRefused() {
        Random random = new Random(5);
        byte[] good = RulesWire.encode(RULES, pools(RULES, null));
        int taken = 0;
        for (int i = 0; i < 60_000; i++) {
            byte[] b = good.clone();
            for (int n = random.nextInt(3); n >= 0; n--) {
                b[random.nextInt(b.length)] = (byte) random.nextInt(256);
            }
            if (i % 7 == 0) {
                b = Arrays.copyOf(b, random.nextInt(b.length + 4));
            }
            RulesWire.Rules rules;
            try {
                rules = RulesWire.decode(b, Map.of("look1", "tacz:ak47"));
            } catch (UnlockWire.Bad e) {
                continue;
            }
            taken++;
            for (UnlockPools.Entry e : rules.pools().all().values()) {
                OddsView view = OddsView.of(e.pool(), rules.rules(), e.refunds(), null, false);
                assertEquals(1, Arrays.stream(view.base()).sum(), 1e-6);
                assertEquals(1, Arrays.stream(view.longRun()).sum(), 1e-6);
                Set<String> seen = new HashSet<>();
                e.pool().looks().values().forEach(l -> l.forEach(look -> assertTrue(seen.add(look))));
            }
        }
        assertTrue(taken > 1000, "most bytes are weights: " + taken);
        assertThrows(UnlockWire.Bad.class, () -> RulesWire.decode(new byte[RulesWire.MOST_BYTES + 1], Map.of()));
    }

    /** As many looks as the bytes hold, in as many pools: asked for a look each, a page is still a page. */
    @Test
    void theMostABadServerCanSendIsStillQuicklyAsked() {
        UnlockWire.Out o = new UnlockWire.Out();
        byte[] head = RulesWire.encode(RULES, UnlockPools.NONE);
        // up to the looks: no looks, no pools and the plain pool's state are the last three
        o.append(Arrays.copyOf(head, head.length - 3));
        List<String> looks = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            looks.add(String.format("%05d", i));
        }
        o.list(looks);
        o.varInt(1);
        o.text("series.x");
        o.raw(2);
        o.varLong(1);
        o.varLong(1);
        for (int g = 0; g < 5; g++) {
            o.dbl(1);
        }
        for (int g = 0; g < 5; g++) {
            o.varInt(4000);
            o.varInt(g * 4000);
            for (int i = 1; i < 4000; i++) {
                o.varInt(0);
            }
        }
        o.raw(1);
        UnlockPools pools = RulesWire.decode(o.bytes(), Map.of()).pools();
        long start = System.nanoTime();
        for (String look : looks) {
            assertNotNull(pools.choosableFrom(look));
        }
        assertTrue(System.nanoTime() - start < 1_000_000_000L, "each look goes through every pool");
    }

    @Test
    void theTableAndTheRulesAreTakenTogetherAndABadOneGoesAlone() {
        UnlockPools pools = pools(RULES, null);
        byte[] rules = RulesWire.encode(RULES, pools);
        Map<String, Set<String>> guns = Map.of("look5", Set.of("tacz:ak47"), "look1", Set.of("tacz:ak47", "tacz:m4a1"));
        byte[] table = UnlockWire.encodeTable(TestTables.of(guns, pools.bound(), Map.of("tacz:ak47", "rifle",
                "tacz:m4a1", "rifle")));
        UnlockProjection client = new UnlockProjection();
        List<String> refused = new ArrayList<>();
        long v = client.version();
        client.acceptCatalog(table, rules, (what, e) -> refused.add(what));
        assertEquals(v + 1, client.version(), "both at once");
        assertEquals(List.of(), refused);
        assertEquals(guns, client.gunsOfLook());
        assertEquals("tacz:ak47", client.rules().pools().all().get("plain").pool().boundGuns().get("look5"));
        client.acceptCatalog(table, new byte[]{9}, (what, e) -> refused.add(what));
        assertEquals(List.of("rules"), refused);
        assertEquals(guns, client.gunsOfLook(), "the table stands");
        assertNull(client.rules());
        client.acceptCatalog(new byte[]{9}, rules, (what, e) -> refused.add(what));
        assertEquals(List.of("rules", "table of guns"), refused);
        assertEquals(LookTable.NONE, client.table());
        assertNotNull(client.rules());
        client.acceptCatalog(new byte[0], new byte[0], (what, e) -> refused.add(what));
        assertNull(client.rules());
        assertEquals(2, refused.size());
        client.acceptCatalog(table, rules, (what, e) -> refused.add(what));
        client.clear();
        assertNull(client.rules());
    }
}
