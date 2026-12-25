package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The looks of guns the finish table has no rows for: on the server, over the wire, and as both ends pick them. */
class PackGunLooksTest {
    private static final String AK = "tacz:ak47";
    private static final String M4 = "pack:m4";
    private static final String NO_TYPE = "pack:thing/one";
    private static FinishTable finishes;
    private static UnlockFacts facts;

    @BeforeAll
    static void server() throws IOException {
        finishes = FinishTable.parse(JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/taczspray/finish_table.json"))).getAsJsonObject())
                .withShipped(ShippedPaintings.read(Path.of("src/main/resources/assets/taczspray/painted"),
                        Layouts.load("1.2.0")).entries(), new HashSet<>());
        Map<String, String> guns = new LinkedHashMap<>();
        finishes.guns().forEach(g -> guns.put(g, "rifle"));
        guns.put(M4, "rifle");
        guns.put("tacz:brand_new", "sniper");
        guns.put(NO_TYPE, null);
        guns.put("Pack:Bad", "rifle");
        facts = UnlockFacts.of(finishes, guns, PackPatterns.looks(List.of()));
    }

    @Test
    void theServersOtherGunsHaveThePatternsAndNothingElse() {
        LookTable t = facts.table();
        assertEquals(new TreeSet<>(Set.of(M4, "tacz:brand_new", NO_TYPE)), new TreeSet<>(t.packGuns()));
        assertEquals(PackPatterns.shipped().keySet(), t.packLooks());
        assertEquals(t.packLooks(), t.looksOn(M4));
        assertTrue(t.on("carbon", M4));
        assertFalse(t.on("carbon", "pack:not_on_the_server"));
        for (String painted : t.bound().keySet()) {
            assertFalse(t.on(painted, M4), painted);
        }
        assertFalse(t.bound().isEmpty());
        assertNull(t.id("carbon", M4), "the clients name it");
        assertEquals("ak47_carbon", t.id("carbon", AK));
        assertEquals("sniper", t.typeOf("tacz:brand_new"));
        assertNull(t.typeOf(NO_TYPE));
        assertEquals(0, facts.gunsWithoutLooks());
        // the looks of the table's own guns are what they were without any other gun
        LookTable alone = LookTable.of(finishes, facts.typeOf());
        assertEquals(alone.gunsOfLook(), t.gunsOfLook());
        assertEquals(alone.bound(), t.bound());
        assertEquals(alone.pairs(), t.pairs());
        assertEquals(Set.of(), alone.packGuns());
    }

    /** Nothing a can rolls, and nothing a pool draws, has the other guns in it. */
    @Test
    void sprayingKnowsNothingOfThem() {
        assertFalse(finishes.guns().contains(M4));
        assertTrue(finishes.roll(M4, FinishTable.Pool.ALL, new Random(1)::nextDouble).isEmpty());
    }

    @Test
    void theTableGoesOverTheWireAsItIs() {
        byte[] bytes = UnlockWire.encodeTable(facts.table());
        LookTable read = UnlockWire.decodeTable(bytes);
        assertEquals(facts.table(), read);
        assertEquals(facts.table().looksOn(M4), read.looksOn(M4));
        assertEquals(facts.table().hashCode(), read.hashCode());
        assertFalse(facts.table().equals(LookTable.of(finishes, facts.typeOf())));
    }

    /** What is sent when the whole does not fit: the mod's own guns lose nothing. */
    @Test
    void withoutThoseGunsTheRestIsAsItWas() {
        Map<String, String> guns = new LinkedHashMap<>();
        guns.put("tacz:ak47", "rifle");
        guns.put("tacz:m4a1", "rifle");
        guns.put("pack:m4", "rifle");
        guns.put("pack:odd", "launcher");
        LookTable all = UnlockFacts.of(finishes, guns, PackPatterns.looks(List.of())).table();
        assertEquals(Set.of("pack:m4", "pack:odd"), all.packGuns());
        LookTable less = all.withoutPackGuns();
        assertEquals(Set.of(), less.packGuns());
        assertNull(less.typeOf("pack:odd"));
        for (String gun : List.of("tacz:ak47", "tacz:m4a1")) {
            assertEquals(all.looksOn(gun), less.looksOn(gun));
            assertEquals("rifle", less.typeOf(gun));
        }
        assertEquals(Set.of(), less.looksOn("pack:m4"));
        assertSame(less, less.withoutPackGuns());
        assertEquals(less, UnlockWire.decodeTable(UnlockWire.encodeTable(less)));
        assertTrue(UnlockWire.encodeTable(less).length < UnlockWire.encodeTable(all).length);
    }

    /** A thousand guns more cost their names, not every look on every one of them. */
    @Test
    void aThousandGunsCostTheirNames() {
        Map<String, String> guns = new LinkedHashMap<>();
        finishes.guns().forEach(g -> guns.put(g, "rifle"));
        int before = UnlockWire.encodeTable(LookTable.of(finishes, guns)).length;
        int names = 0;
        for (int i = 0; i < 1000; i++) {
            String g = "some_gun_pack_" + i % 9 + ":a_gun_with_a_long_enough_name_" + i;
            names += g.length();
            guns.put(g, "rifle");
        }
        LookTable t = UnlockFacts.of(finishes, guns, PackPatterns.looks(List.of())).table();
        assertEquals(1000, t.packGuns().size());
        int more = UnlockWire.encodeTable(t).length - before;
        assertTrue(more < names + 3 * 1000 + 64, more + " bytes for " + names + " of names");
        assertEquals(LookTable.of(finishes, guns).pairs(), t.pairs());
    }

    @Test
    void pastWhatTheTableTakesTheLastByNameHaveNoLooks() {
        Map<String, String> guns = new LinkedHashMap<>();
        for (int i = LookTable.MOST_PACK_GUNS + 9; i >= 0; i--) {
            guns.put(String.format("pack:g%05d", i), "rifle");
        }
        UnlockFacts f = UnlockFacts.of(finishes, guns, PackPatterns.looks(List.of()));
        assertEquals(LookTable.MOST_PACK_GUNS, f.table().packGuns().size());
        assertTrue(f.table().on("carbon", "pack:g00000"));
        assertFalse(f.table().on("carbon", String.format("pack:g%05d", LookTable.MOST_PACK_GUNS)));
        assertEquals(10, f.gunsWithoutLooks());
        guns.clear();
        for (int i = 0; i < 2000; i++) {
            guns.put(String.format("pack:%04d", i) + "x".repeat(120), "rifle");
        }
        int most = LookTable.PACK_GUN_CHARS / ("pack:".length() + 124);
        f = UnlockFacts.of(finishes, guns, PackPatterns.looks(List.of()));
        assertEquals(Math.min(2000, most), f.table().packGuns().size());
        assertTrue(UnlockWire.encodeTable(f.table()).length < UnlockWire.BUDGET / 2);
        assertEquals(f.table(), UnlockWire.decodeTable(UnlockWire.encodeTable(f.table())));
    }

    /** An owner who takes a default gun off the table means it to have no finishes: it is no stranger to the mod. */
    @Test
    void aGunTheModKnowsThatIsNotOnTheTableHasNone() throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/taczspray/finish_table.json"))).getAsJsonObject();
        JsonArray rows = new JsonArray();
        json.getAsJsonArray("finishes").forEach(r -> {
            if (!r.getAsJsonObject().get("gun").getAsString().equals(AK)) {
                rows.add(r);
            }
        });
        assertTrue(rows.size() < json.getAsJsonArray("finishes").size());
        json.add("finishes", rows);
        UnlockFacts f = UnlockFacts.of(FinishTable.parse(json), Map.of(AK, "rifle", M4, "rifle"),
                PackPatterns.looks(List.of()));
        assertEquals(Set.of(M4), f.table().packGuns());
        assertEquals(Set.of(), f.table().looksOn(AK));
        assertEquals(1, f.gunsWithoutLooks());
    }

    @Test
    void withNoLookToGoOnThemThereAreNone() {
        UnlockFacts f = UnlockFacts.of(finishes, Map.of(AK, "rifle", M4, "rifle"), Set.of("not_a_look"));
        assertEquals(Set.of(), f.table().packGuns());
        assertEquals(1, f.gunsWithoutLooks());
        assertEquals(Set.of("rifle"), Set.copyOf(f.table().typeOf().values()));
        // nor when the only look named is one bound to a gun: that is made for it alone
        String bound = facts.table().bound().keySet().iterator().next();
        f = UnlockFacts.of(finishes, Map.of(AK, "rifle", M4, "rifle"), Set.of(bound));
        assertEquals(Set.of(), f.table().packGuns());
        assertEquals(Set.of(), f.table().looksOn(M4));
    }

    /** What the server checks and every client works out are the same, for each layer, on guns of either kind. */
    @Test
    void bothEndsPickTheSame() {
        LookTable client = UnlockWire.decodeTable(UnlockWire.encodeTable(facts.table()));
        Random random = new Random(20);
        List<String> looks = new ArrayList<>(facts.table().looks().keySet());
        List<String> guns = List.of(AK, M4, "tacz:brand_new", NO_TYPE, "pack:not_on_the_server");
        Set<String> picked = new TreeSet<>();
        for (int i = 0; i < 3000; i++) {
            Map<String, UnlockRecord.Choice> byGun = new LinkedHashMap<>();
            if (random.nextInt(3) == 0) {
                byGun.put(guns.get(random.nextInt(guns.size())),
                        new UnlockRecord.Look(looks.get(random.nextInt(looks.size()))));
            }
            Map<String, UnlockRecord.Choice> byType = random.nextInt(3) == 0
                    ? Map.of("sniper", new UnlockRecord.Look(looks.get(random.nextInt(looks.size())))) : Map.of();
            Set<String> unlocked = new TreeSet<>();
            for (int k = random.nextInt(5); k > 0; k--) {
                unlocked.add(looks.get(random.nextInt(looks.size())));
            }
            UnlockProjection.View view = new UnlockProjection.View(random.nextInt(4), new UnlockWire.Config(
                    List.of(), byGun, byType, UnlockRecord.Random.UNLOCKED), List.copyOf(unlocked));
            UUID who = new UUID(random.nextLong(), random.nextLong());
            for (String gun : guns) {
                LookPick.Outcome here = LookPick.explain(view, facts.table(), who, gun);
                LookPick.Outcome there = LookPick.explain(view, client, who, gun);
                assertEquals(here, there);
                if (here.pick() == null) {
                    continue;
                }
                boolean other = facts.table().packGuns().contains(gun);
                assertEquals(other, here.pick().id() == null);
                if (other) {
                    assertTrue(PackPatterns.shipped().containsKey(here.pick().look()));
                    picked.add(here.pick().look());
                }
            }
        }
        assertEquals(PackPatterns.shipped().keySet(), picked, "each pattern comes up on them");
    }

    @Test
    void aFinishThereIsWhatThisClientCallsIt() {
        UnlockProjection p = new UnlockProjection();
        p.acceptTable(UnlockWire.encodeTable(facts.table()));
        UUID me = new UUID(1, 2);
        p.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(true, List.of(new UnlockWire.Entry(me, false, 0,
                new UnlockWire.Config(List.of(), Map.of(), Map.of(), new UnlockRecord.Look("carbon")), List.of())))));
        LookPicks picks = new LookPicks();
        double[] bands = Finish.defaultBandUppers();
        assertNull(picks.finish(p, me, M4, bands), "no name for it, so not drawn");
        String[] name = {"_pack1_carbon"};
        Finish f = picks.finish(p, me, M4, bands, (gun, look) -> {
            assertEquals(M4, gun);
            assertEquals("carbon", look);
            return name[0];
        });
        assertEquals("_pack1_carbon", f.id());
        assertEquals("carbon", f.look());
        name[0] = "_pack2_carbon";
        assertEquals("_pack2_carbon", picks.finish(p, me, M4, bands, (g, l) -> name[0]).id(), "asked each time");
        name[0] = null;
        assertNull(picks.finish(p, me, M4, bands, (g, l) -> name[0]));
        assertEquals("ak47_carbon", picks.finish(p, me, AK, bands, (g, l) -> {
            throw new AssertionError("a gun of the table has its finish's id");
        }).id());
        assertNotNull(picks.pick(p, me, M4));
    }

    /**
     * With wear not shown a finish on a gun is drawn at the least it can come out with; a choice is that new already, on
     * a gun of another pack as on one of the table's: the two say one wear, and the bands it lands in.
     */
    @Test
    void withWearNotShownAGunOfAnotherPackIsDrawnAtTheLeastWearToo() {
        List<FinishTable.Entry> rows = new ArrayList<>();
        for (String gun : List.of("ak47", "m4a1", "aug")) {
            rows.add(new FinishTable.Entry(gun + "_carbon", "tacz:" + gun, "carbon", 2, gun.equals("aug") ? 0.1 : 0.3, 1));
            rows.add(new FinishTable.Entry(gun + "_hazard", "tacz:" + gun, "hazard", 2, 0, 1));
        }
        FinishTable worn = new FinishTable(new double[]{1, 1, 1, 1, 1}, List.of(), rows);
        LookTable t = UnlockWire.decodeTable(UnlockWire.encodeTable(UnlockFacts.of(worn,
                Map.of(AK, "rifle", M4, "rifle"), PackPatterns.looks(List.of())).table()));
        assertEquals(Set.of(M4), t.packGuns());
        WearDisplay hidden = WearDisplay.decode(WearDisplay.hidden(worn, p -> {
            throw new AssertionError(p);
        }).encode());
        double[] bands = Finish.defaultBandUppers();
        for (String look : List.of("carbon", "hazard")) {
            UnlockProjection p = new UnlockProjection();
            p.acceptTable(UnlockWire.encodeTable(t));
            UUID me = new UUID(1, 2);
            p.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(true, List.of(new UnlockWire.Entry(me, false, 0,
                    new UnlockWire.Config(List.of(), Map.of(), Map.of(), new UnlockRecord.Look(look)), List.of())))));
            Finish chosen = new LookPicks().finish(p, me, M4, bands, (gun, l) -> "_pack1_" + l);
            assertEquals(look.equals("carbon") ? 0.3 : 0, chosen.wear());
            assertSame(chosen, hidden.drawn(chosen, bands), "nothing is left to take off it");
            Finish sprayed = new Finish("ak47_" + look, look, 2, Finish.band(0.9, bands), 0.9, 1, 2);
            assertEquals(chosen.wear(), hidden.drawn(sprayed, bands).wear());
            assertEquals(chosen.band(), hidden.drawn(sprayed, bands).band());
        }
    }

    @Test
    void whatNoServerSendsIsRefused() {
        LookTable.Entry onAk = new LookTable.Entry(Set.of(AK, "tacz:m4a1"), false, 2, 0, Map.of(), true);
        assertThrows(IllegalArgumentException.class, () -> new LookTable(Map.of(), Map.of("carbon", onAk),
                Set.of(AK)), "a gun with rows as one without");
        assertThrows(IllegalArgumentException.class, () -> new LookTable(Map.of(), Map.of("carbon", onAk),
                Set.of("pack:Bad")));
        assertThrows(IllegalArgumentException.class, () -> new LookTable(Map.of(),
                Map.of("x".repeat(LookTable.PACK_LOOK + 1), onAk), Set.of(M4)));
        assertThrows(IllegalArgumentException.class, () -> new LookTable.Entry(Set.of(AK), true, 2, 0, Map.of(), true),
                "a look made for one gun, on others");
        byte[] good = UnlockWire.encodeTable(new LookTable(Map.of(M4, "rifle"), Map.of("carbon", onAk), Set.of(M4)));
        assertEquals(Set.of(M4), UnlockWire.decodeTable(good).packGuns());
        byte[] older = good.clone();
        older[0] = 2;
        assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeTable(older));
        for (int i = 0; i < good.length; i++) {
            for (int bit = 0; bit < 8; bit++) {
                byte[] bad = good.clone();
                bad[i] ^= (byte) (1 << bit);
                try {
                    LookTable t = UnlockWire.decodeTable(bad);
                    for (String gun : t.packGuns()) {
                        assertEquals(t.packLooks(), t.looksOn(gun));
                    }
                } catch (UnlockWire.Bad refused) {
                    // the only other way
                }
            }
        }
    }
}
