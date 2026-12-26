package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The unlock-mode wire, what is synced and when, the checks on requests, the rate limit and the join hints. */
class UnlockSyncTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    private static final UUID YOU = UUID.fromString("7c1e5a2b-0f3d-4e8a-b6c9-1d2e3f4a5b6c");
    private static UnlockFacts facts;
    private static String pattern;
    private static String painted;
    private static String paintedGun;

    @BeforeAll
    static void load() throws IOException {
        String json = Files.readString(Path.of("src/main/resources/data/taczspray/finish_table.json"),
                StandardCharsets.UTF_8);
        FinishTable table = FinishTable.parse(JsonParser.parseString(json).getAsJsonObject())
                .withShipped(ShippedPaintings.read(Path.of("src/main/resources/assets/taczspray/painted"),
                        Layouts.load("1.2.0")).entries(), new java.util.HashSet<>());
        Map<String, String> guns = new LinkedHashMap<>();
        for (String gun : table.guns()) {
            guns.put(gun, gun.contains("glock") || gun.contains("deagle") ? "pistol" : "rifle");
        }
        guns.put("tacz:Not A Gun", "rifle");
        guns.put("tacz:typeless", "Bad Type");
        facts = UnlockFacts.of(table, guns);
        Map.Entry<String, String> b = facts.bound().entrySet().iterator().next();
        painted = b.getKey();
        paintedGun = b.getValue();
        pattern = facts.gunsOfLook().entrySet().stream().filter(e -> e.getValue().size() > 3).findFirst()
                .orElseThrow().getKey();
    }

    private static UnlockRecord mine() {
        return UnlockRecord.empty(ME).unlock(pattern).unlock(painted).withBalance("credits", 500);
    }

    // --- facts

    @Test
    void factsLeaveOutGunsAndTypesARecordCannotHold() {
        assertFalse(facts.guns().contains("tacz:Not A Gun"));
        assertTrue(facts.guns().contains("tacz:typeless"));
        assertFalse(facts.typeOf().containsKey("tacz:typeless"));
        assertEquals(Set.of("pistol", "rifle"), facts.types());
        assertTrue(facts.on(painted, paintedGun));
    }

    // --- the wire

    @Test
    void everyMessageComesBackAsItWent() {
        UnlockWire.Config c = new UnlockWire.Config(List.of(pattern), Map.of("tacz:ak47",
                new UnlockRecord.Look(pattern), "tacz:m4a1", UnlockRecord.Random.UNLOCKED,
                "tacz:deagle", UnlockRecord.Plain.PLAIN),
                Map.of("rifle", UnlockRecord.Random.FAVORITES), new UnlockRecord.Look(pattern));
        UnlockWire.Looks looks = new UnlockWire.Looks(true, List.of(
                new UnlockWire.Entry(ME, false, 7, c, List.of(pattern, painted)),
                new UnlockWire.Entry(YOU, true, null, null, null),
                new UnlockWire.Entry(UUID.randomUUID(), false, 3, null, null)));
        assertEquals(looks, UnlockWire.decodeLooks(UnlockWire.encode(looks)));
        UnlockWire.Mine m = new UnlockWire.Mine(Map.of("credits", UnlockRecord.MOST, "pigment", 3L),
                Map.of("plain", 89), List.of(pattern));
        assertEquals(m, UnlockWire.decodeMine(UnlockWire.encode(m)));
        List<UnlockWire.Request> requests = List.of(
                new UnlockWire.Choose(1, UnlockWire.Layer.GUN, "tacz:ak47", new UnlockRecord.Look(pattern)),
                new UnlockWire.Choose(2, UnlockWire.Layer.TYPE, "rifle", null),
                new UnlockWire.Choose(3, UnlockWire.Layer.DEFAULT, null, UnlockRecord.Random.UNLOCKED),
                new UnlockWire.Choose(3, UnlockWire.Layer.GUN, "tacz:ak47", UnlockRecord.Plain.PLAIN),
                new UnlockWire.Choose(3, UnlockWire.Layer.TYPE, "rifle", UnlockRecord.Plain.PLAIN),
                new UnlockWire.Favorites(4, List.of(pattern, painted)), new UnlockWire.Reroll(Integer.MAX_VALUE),
                new UnlockWire.ExchangeCredits(6, 12, 0), new UnlockWire.ExchangeCredits(6, 1, UnlockRecord.MOST),
                new UnlockWire.ExchangePattern(7, pattern, 150), new UnlockWire.Draw(8, true, "plain", 1000),
                new UnlockWire.Draw(9, false, "series.minerals", 7),
                new UnlockWire.Draw(10, false, UnlockPool.seriesKey("s".repeat(64)), 0));
        for (UnlockWire.Request q : requests) {
            assertEquals(q, UnlockWire.decodeRequest(UnlockWire.encode(q)));
        }
        UnlockWire.Reply reply = new UnlockWire.Reply(5, UnlockWire.Status.DONE, "taczspray.x", List.of(
                new UnlockOutcome.Num(12), new UnlockOutcome.Num(-3), new UnlockOutcome.Text("a b"),
                new UnlockOutcome.Currency("credits")),
                List.of(new UnlockWire.Pull(pattern, 3, true, false, UnlockDraw.Applied.EVERY_GUN, 0),
                        new UnlockWire.Pull(painted, 5, false, true, UnlockDraw.Applied.NONE, 100)));
        assertEquals(reply, UnlockWire.decodeReply(UnlockWire.encode(reply)));
        for (String pool : List.of("", "plain", UnlockPool.seriesKey("s".repeat(64)))) {
            UnlockWire.CanResult can = new UnlockWire.CanResult(pool, List.of(
                    new UnlockWire.Pull(painted, 5, true, true, UnlockDraw.Applied.ITS_GUN, 0)));
            assertEquals(can, UnlockWire.decodeCanResult(UnlockWire.encode(can)));
        }
        assertEquals(facts.table(), UnlockWire.decodeTable(UnlockWire.encodeTable(facts.table())));
    }

    /** What the server would refuse to read is not sent: it would not be answered, and the asker would wait. */
    @Test
    void aRequestTheServerWouldNotReadIsNotMade() {
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.Draw(1, false, "Plain", 1));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.Draw(1, false, "", 1));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.Draw(1, false, "plain", UnlockDraw.UNSEEN));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.ExchangeCredits(1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.ExchangeCredits(1, 1, -1));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.ExchangePattern(1, "Walnut", 1));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.ExchangePattern(1, "walnut",
                UnlockRecord.MOST + 1));
    }

    /** A type's or every gun's choice of "as it is" does not exist: a view with one is refused, wherever it is from. */
    @Test
    void onlyAGunsChoiceCanBeAsItIs() {
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.Config(List.of(), Map.of(),
                Map.of("rifle", UnlockRecord.Plain.PLAIN), null));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.Config(List.of(), Map.of(), Map.of(),
                UnlockRecord.Plain.PLAIN));
        UnlockWire.Config c = new UnlockWire.Config(List.of(), Map.of(), Map.of("rifle",
                UnlockRecord.Random.FAVORITES), UnlockRecord.Random.UNLOCKED);
        byte[] good = UnlockWire.encode(new UnlockWire.Looks(false, List.of(new UnlockWire.Entry(ME, false, null, c,
                null))));
        assertEquals(c, UnlockWire.decodeLooks(good).entries().get(0).config());
        // the last byte is every gun's choice, the one before it the type's
        for (int back = 1; back <= 2; back++) {
            byte[] bad = good.clone();
            bad[bad.length - back] = 4;
            assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeLooks(bad), back + " from the end");
        }
    }

    /** Only what cannot be is refused: a result the client cannot read is one whose credits are spent all the same. */
    @Test
    void aPullIsNewOrNotAndPutOnOneThingAtMost() {
        UnlockWire.CanResult can = new UnlockWire.CanResult("", List.of(
                new UnlockWire.Pull("walnut", 3, true, false, UnlockDraw.Applied.NONE, 0)));
        byte[] bytes = UnlockWire.encode(can);
        // the flags are the last byte but the pigment's
        int flags = bytes.length - 2;
        assertEquals(1, bytes[flags]);
        for (int f = 0; f < 256; f++) {
            byte[] b = bytes.clone();
            b[flags] = (byte) f;
            boolean stands = f < 16 && (f & 12) != 12 && ((f & 12) == 0 || (f & 1) != 0);
            if (stands) {
                UnlockWire.Pull p = UnlockWire.decodeCanResult(b).pulls().get(0);
                assertEquals((f & 1) != 0, p.fresh());
                assertEquals((f & 2) != 0, p.pity());
                assertEquals((f & 4) != 0 ? UnlockDraw.Applied.EVERY_GUN : (f & 8) != 0 ? UnlockDraw.Applied.ITS_GUN
                        : UnlockDraw.Applied.NONE, p.applied());
            } else {
                assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeCanResult(b), "flags " + f);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.CanResult("", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.CanResult("Not a pool", can.pulls()));
        assertThrows(IllegalArgumentException.class, () -> new UnlockWire.CanResult("plain",
                java.util.Collections.nCopies(UnlockWire.MOST_PULLS + 1, can.pulls().get(0))));
    }

    @Test
    void theTableAtRealisticUpperSizesIsAFewHundredKilobytes() {
        // 2000 guns of long ids from many packs, 300 looks each on a part of them; a few on every gun
        Random random = new Random(7);
        List<String> guns = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            guns.add("a_gun_pack_of_some_length_" + i % 40 + ":a_gun_model_with_a_long_name_" + i);
        }
        Map<String, Set<String>> gunsOfLook = new LinkedHashMap<>();
        for (int l = 0; l < 300; l++) {
            Set<String> on = new java.util.TreeSet<>();
            for (String g : guns) {
                if (l < 5 || random.nextInt(3) == 0) {
                    on.add(g);
                }
            }
            // as long as a look's name can be on these guns: a finish id is at most 64 characters
            gunsOfLook.put("a_look_of_some_length_" + l, on);
        }
        Map<String, String> types = new LinkedHashMap<>();
        guns.forEach(g -> types.put(g, "type_" + Math.floorMod(g.hashCode(), 20)));
        LookTable table = TestTables.of(gunsOfLook, Map.of(), types);
        byte[] bytes = UnlockWire.encodeTable(table);
        // the guns once (about 116 KB) with their types, then each look its name and 260 bytes
        assertTrue(bytes.length < 220 * 1024, bytes.length + " bytes");
        assertEquals(table, UnlockWire.decodeTable(bytes));
    }

    @Test
    void theClientsCopySaysWhenItChanged() {
        UnlockProjection client = new UnlockProjection();
        long v = client.version();
        client.acceptTable(UnlockWire.encodeTable(facts.table()));
        assertEquals(facts.gunsOfLook(), client.gunsOfLook());
        assertEquals(facts.table(), client.table());
        assertTrue(client.version() > v);
        v = client.version();
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        records.put(ME, mine());
        s.joined(ME).forEach(client::acceptLooks);
        assertTrue(client.version() > v);
        v = client.version();
        assertThrows(UnlockWire.Bad.class, () -> client.acceptTable(new byte[] {5}));
        assertEquals(Map.of(), client.gunsOfLook(), "a table that does not read leaves none");
        assertEquals(LookTable.NONE, client.table());
        assertTrue(client.version() > v);
        v = client.version();
        client.clear();
        assertTrue(client.version() > v);
        assertEquals(Map.of(), client.views());
        assertEquals("rifle", UnlockFacts.type("rifle"));
        assertNull(UnlockFacts.type("Bad Type"));
        assertNull(UnlockFacts.type(null));
    }

    /** Behind a proxy a client comes from one server to the next without leaving: its balances are not the next's. */
    @Test
    void theFirstThingAServerSaysStartsOver() {
        UnlockProjection client = new UnlockProjection();
        client.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(false, List.of(new UnlockWire.Entry(ME, false, 7,
                null, null)))));
        client.acceptMine(UnlockWire.encode(new UnlockWire.Mine(Map.of("credits", 5L), Map.of(), List.of(pattern))));
        client.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(false, List.of())));
        assertEquals(5L, client.mine().balances().get("credits"), "no new start");
        client.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(true, List.of())));
        assertNull(client.mine());
        assertEquals(Map.of(), client.views());
    }

    @Test
    void theFactsHoldOnlyIdsARecordCanHold() throws IOException {
        com.google.gson.JsonObject o = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/taczspray/finish_table.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        com.google.gson.JsonObject odd = o.getAsJsonArray("finishes").get(0).getAsJsonObject().deepCopy();
        odd.addProperty("id", "odd_gun_sakura");
        odd.addProperty("gun", "tacz:Odd Gun");
        o.getAsJsonArray("finishes").add(odd);
        UnlockFacts f = UnlockFacts.of(FinishTable.parse(o), Map.of("tacz:Odd Gun", "rifle", "tacz:aa12", "rifle"));
        assertFalse(f.gunsOfLook().values().stream().anyMatch(g -> g.contains("tacz:Odd Gun")));
        assertTrue(f.gunsOfLook().get(odd.get("look").getAsString()).contains("tacz:aa12"));
        f.gunsOfLook().forEach((look, guns) -> {
            assertTrue(UnlockRecord.LOOK.matcher(look).matches(), look);
            guns.forEach(g -> assertTrue(UnlockRecord.GUN.matcher(g).matches(), g));
        });
    }

    @Test
    void theLargestViewARecordAllowsFitsInAMessage() {
        String look = "l".repeat(96);
        List<String> unlocked = new ArrayList<>();
        for (int i = 0; i < UnlockRecord.MAX_UNLOCKED; i++) {
            unlocked.add(look.substring(0, 90) + String.format("%06d", i));
        }
        Map<String, UnlockRecord.Choice> guns = new LinkedHashMap<>();
        for (int i = 0; i < UnlockRecord.MAX_GUNS; i++) {
            guns.put("n".repeat(64) + ":" + "p".repeat(122) + String.format("%06d", i),
                    new UnlockRecord.Look(unlocked.get(i)));
        }
        Map<String, UnlockRecord.Choice> types = new LinkedHashMap<>();
        for (int i = 0; i < UnlockRecord.MAX_TYPES; i++) {
            types.put("t".repeat(60) + String.format("%04d", i), new UnlockRecord.Look(unlocked.get(i)));
        }
        UnlockWire.Config c = new UnlockWire.Config(unlocked.subList(0, UnlockRecord.MAX_FAVORITES), guns, types,
                new UnlockRecord.Look(unlocked.get(0)));
        byte[] bytes = UnlockWire.encode(new UnlockWire.Looks(false, List.of(
                new UnlockWire.Entry(ME, false, Integer.MAX_VALUE, c, unlocked))));
        assertTrue(bytes.length < UnlockWire.BUDGET, bytes.length + " bytes");
        Map<String, Long> balances = new LinkedHashMap<>();
        Map<String, Integer> pity = new LinkedHashMap<>();
        for (int i = 0; i < UnlockRecord.MAX_KEYS; i++) {
            balances.put("k".repeat(68) + String.format("%04d", i), UnlockRecord.MOST);
            pity.put("k".repeat(68) + String.format("%04d", i), Integer.MAX_VALUE);
        }
        assertTrue(UnlockWire.encode(new UnlockWire.Mine(balances, pity, unlocked)).length < UnlockWire.BUDGET);
        byte[] request = UnlockWire.encode(new UnlockWire.Favorites(Integer.MAX_VALUE,
                unlocked.subList(0, UnlockRecord.MAX_FAVORITES)));
        assertTrue(request.length <= UnlockWire.MOST_REQUEST, request.length + " bytes");
    }

    @Test
    void anyBytesDecodeOrAreRefusedNothingElse() {
        Random random = new Random(42);
        List<byte[]> valid = List.of(
                UnlockWire.encode(new UnlockWire.Looks(true, List.of(new UnlockWire.Entry(ME, false, 7,
                        new UnlockWire.Config(List.of(pattern), Map.of("tacz:ak47", new UnlockRecord.Look(pattern)),
                                Map.of("rifle", UnlockRecord.Random.FAVORITES), null), List.of(pattern))))),
                UnlockWire.encode(new UnlockWire.Mine(Map.of("credits", 5L), Map.of("plain", 3), List.of(pattern))),
                UnlockWire.encode(new UnlockWire.Choose(1, UnlockWire.Layer.GUN, "tacz:ak47",
                        new UnlockRecord.Look(pattern))),
                UnlockWire.encode(new UnlockWire.Draw(9, false, "series.minerals", 100)),
                UnlockWire.encode(new UnlockWire.Reply(5, UnlockWire.Status.REFUSED, "taczspray.x", List.of(new UnlockOutcome.Num(1),
                        new UnlockOutcome.Look(pattern)),
                        List.of(new UnlockWire.Pull(pattern, 3, true, false, UnlockDraw.Applied.NONE, 0)))),
                UnlockWire.encode(new UnlockWire.CanResult("plain", List.of(
                        new UnlockWire.Pull(pattern, 3, true, false, UnlockDraw.Applied.EVERY_GUN, 0)))),
                UnlockWire.encodeTable(facts.table()));
        for (int i = 0; i < 100_000; i++) {
            byte[] b;
            if (i % 2 == 0) {
                b = new byte[random.nextInt(64)];
                random.nextBytes(b);
            } else {
                byte[] v = valid.get(random.nextInt(valid.size()));
                b = v.clone();
                b[random.nextInt(b.length)] = (byte) random.nextInt(256);
            }
            for (int kind = 0; kind < 6; kind++) {
                try {
                    switch (kind) {
                        case 0 -> UnlockWire.decodeLooks(b);
                        case 1 -> UnlockWire.decodeMine(b);
                        case 2 -> UnlockWire.decodeRequest(b);
                        case 3 -> UnlockWire.decodeReply(b);
                        case 4 -> UnlockWire.decodeCanResult(b);
                        default -> UnlockWire.decodeTable(b);
                    }
                } catch (UnlockWire.Bad expected) {
                    // refused: the one way a decode may fail
                }
            }
        }
    }

    @Test
    void aHugeCountIsRefusedBeforeAnythingIsMadeForIt() {
        byte[] b = {1, 0, (byte) 0xFF, (byte) 0xFF, 0x03};
        assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeLooks(b));
        assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeRequest(new byte[UnlockWire.MOST_REQUEST + 1]));
    }

    // --- what is synced

    private static Map<UUID, UnlockRecord> records = new HashMap<>();

    private static SyncState.Flush flush(SyncState s) {
        List<String> problems = new ArrayList<>();
        SyncState.Flush f = s.flush(records::get, records::containsKey, problems::add);
        assertEquals(List.of(), problems);
        return f;
    }

    /** What goes ahead of an answer to {@code ME}. */
    private static SyncState.Early early(SyncState s) {
        return s.early(ME, () -> records.get(ME), problem -> {
            throw new AssertionError(problem);
        });
    }

    private static List<UnlockWire.Entry> entries(List<byte[]> messages) {
        List<UnlockWire.Entry> out = new ArrayList<>();
        messages.forEach(m -> out.addAll(UnlockWire.decodeLooks(m).entries()));
        return out;
    }

    @Test
    void onlyThePartsThatChangedGoOutAndChangesInOneTickGoTogether() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        records.put(ME, mine());
        records.put(YOU, UnlockRecord.empty(YOU));
        List<byte[]> snapshot = s.joined(ME);
        assertTrue(UnlockWire.decodeLooks(snapshot.get(0)).reset());
        assertEquals(List.of(), entries(snapshot));
        s.joined(YOU);
        SyncState.Flush f = flush(s);
        assertEquals(1, f.toAll().size(), "both players in one message");
        assertEquals(2, entries(f.toAll()).size());
        assertEquals(Set.of(ME, YOU), f.mine().keySet());
        assertEquals(0, flush(s).toAll().size(), "nothing changed, nothing sent");

        // a reroll: the round alone
        records.put(ME, records.get(ME).nextRound());
        s.changed(ME);
        f = flush(s);
        UnlockWire.Entry e = entries(f.toAll()).get(0);
        assertEquals(1, e.round());
        assertNull(e.config());
        assertNull(e.unlocked());
        assertEquals(Set.of(), f.mine().keySet(), "the player's own did not change");

        // credits alone: nothing to everyone, the player's own to them
        records.put(ME, records.get(ME).withBalance("credits", 7));
        s.changed(ME);
        f = flush(s);
        assertEquals(List.of(), f.toAll());
        assertEquals(7L, UnlockWire.decodeMine(f.mine().get(ME)).balances().get("credits"));

        // the looks go to others only while a choice needs them
        assertEquals(List.of(), UnlockWire.decodeLooks(UnlockWire.encode(new UnlockWire.Looks(false, entries(
                s.joined(UUID.randomUUID()))))).entries().get(0).unlocked());
        records.put(ME, records.get(ME).withFallback(UnlockRecord.Random.UNLOCKED));
        s.changed(ME);
        e = entries(flush(s).toAll()).get(0);
        assertEquals(List.of(pattern, painted), e.unlocked());
    }

    @Test
    void aSnapshotHasEveryoneElseInFullAndAPlayerWhoLeftIsForgotten() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        for (int i = 0; i < 100; i++) {
            UUID p = new UUID(1, i);
            records.put(p, mine().withFallback(new UnlockRecord.Look(pattern)));
            s.joined(p);
        }
        SyncState.Flush f = flush(s);
        assertEquals(1, f.toAll().size());
        records.put(ME, mine());
        List<byte[]> snapshot = s.joined(ME);
        List<UnlockWire.Entry> all = entries(snapshot);
        assertEquals(100, all.size());
        all.forEach(x -> {
            assertNotNull(x.round());
            assertNotNull(x.config());
            assertNotNull(x.unlocked());
        });
        snapshot.forEach(m -> assertTrue(m.length < UnlockWire.BUDGET));
        s.left(new UUID(1, 5));
        records.remove(new UUID(1, 5));
        f = flush(s);
        List<UnlockWire.Entry> out = entries(f.toAll());
        assertTrue(out.stream().anyMatch(x -> x.forget() && x.player().equals(new UUID(1, 5))));
        assertFalse(s.hasSent(new UUID(1, 5)));
    }

    @Test
    void largeChangesAreSplitIntoMessagesUnderTheBudgetTheFirstOfASnapshotStartingOver() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        Map<String, Set<String>> many = new LinkedHashMap<>();
        Map<String, String> guns = new LinkedHashMap<>();
        for (int i = 0; i < 1024; i++) {
            guns.put("tacz:gun_" + "x".repeat(100) + i, "rifle");
        }
        // looks as long as a finish's name can be, each on one gun of a short id (a finish id holds both)
        for (int i = 0; i < 2048; i++) {
            many.put("look_" + "y".repeat(52) + i, Set.of("tacz:a"));
        }
        UnlockFacts big = new UnlockFacts(guns, guns.keySet(), Set.of("rifle"), TestTables.of(many, Map.of(),
                Map.of()));
        s.facts(big);
        for (int p = 0; p < 6; p++) {
            UnlockRecord r = UnlockRecord.empty(new UUID(2, p));
            for (String look : many.keySet()) {
                r = r.unlock(look);
            }
            int i = 0;
            for (String gun : guns.keySet()) {
                r = r.withGun(gun, new UnlockRecord.Look("look_" + "y".repeat(52) + i++));
            }
            records.put(r.player(), r.withFallback(UnlockRecord.Random.UNLOCKED));
            s.joined(r.player());
        }
        SyncState.Flush f = flush(s);
        assertTrue(f.toAll().size() > 1);
        f.toAll().forEach(m -> assertTrue(m.length <= UnlockWire.BUDGET, m.length + " bytes"));
        assertEquals(6, entries(f.toAll()).size());
        List<byte[]> snapshot = s.joined(ME);
        assertTrue(snapshot.size() > 1);
        assertTrue(UnlockWire.decodeLooks(snapshot.get(0)).reset());
        assertFalse(UnlockWire.decodeLooks(snapshot.get(1)).reset());
    }

    @Test
    void onlyLooksOfTheTableAndGunsOfTheServerGoOut() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        UnlockRecord r = mine().unlock("gone_pattern").withGun("tacz:gone_gun", new UnlockRecord.Look(pattern))
                .withGun(paintedGun, new UnlockRecord.Look("gone_pattern")).withFavorites(List.of("gone_pattern"));
        records.put(ME, r);
        s.joined(ME);
        UnlockWire.Entry e = entries(flush(s).toAll()).get(0);
        assertEquals(Map.of(), e.config().guns());
        assertEquals(List.of(), e.config().favorites());
    }

    @Test
    void aClientThatTookEveryMessageHoldsWhatTheServerSent() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        UnlockProjection early = new UnlockProjection();
        records.put(ME, mine().withFallback(UnlockRecord.Random.UNLOCKED));
        s.joined(ME).forEach(early::acceptLooks);
        SyncState.Flush first = flush(s);
        first.toAll().forEach(early::acceptLooks);
        early.acceptMine(first.mine().get(ME));
        records.put(YOU, UnlockRecord.empty(YOU).unlock(pattern));
        UnlockProjection late = new UnlockProjection();
        late.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(false, List.of(new UnlockWire.Entry(UUID.randomUUID(),
                false, 1, null, null)))));
        s.joined(YOU).forEach(late::acceptLooks);
        assertEquals(1, late.views().size(), "a snapshot starts over");
        SyncState.Flush f = flush(s);
        f.toAll().forEach(early::acceptLooks);
        f.toAll().forEach(late::acceptLooks);
        records.put(ME, records.get(ME).nextRound().withGun(paintedGun, UnlockRecord.Plain.PLAIN));
        s.changed(ME);
        f = flush(s);
        f.toAll().forEach(early::acceptLooks);
        f.toAll().forEach(late::acceptLooks);
        assertEquals(s.digest(), early.digest());
        assertEquals(s.digest(), late.digest());
        assertEquals(UnlockRecord.Plain.PLAIN, late.view(ME).config().guns().get(paintedGun));
        s.left(YOU);
        flush(s).toAll().forEach(early::acceptLooks);
        assertNull(early.view(YOU));
        assertEquals(s.digest(), early.digest());
        assertEquals(500L, early.mine().balances().get("credits"));
    }

    @Test
    void anAnswerSendsTheBalancesItChangedFirstAndTheFlushThenSendsThemNoMore() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        records.put(ME, mine());
        s.joined(ME);
        flush(s);
        s.changed(ME);
        assertEquals(SyncState.Early.NONE, early(s), "nothing changed");
        records.put(ME, records.get(ME).withBalance("credits", 1));
        s.changed(ME);
        assertNotNull(early(s).mine());
        assertEquals(Set.of(), flush(s).mine().keySet());
    }

    @Test
    void aPlayerWhoLeftAndCameBackIsSentTheirOwnDataEvenIfALateRequestKeptIt() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        records.put(ME, mine());
        s.joined(ME);
        flush(s);
        s.left(ME);
        // a request of theirs handled after they left
        records.put(ME, records.get(ME).withBalance("credits", 9));
        s.changed(ME);
        assertNotNull(early(s).mine());
        s.joined(ME);
        SyncState.Flush f = flush(s);
        assertNotNull(f.mine().get(ME), "their client starts over: their own data goes again");
        assertEquals(9L, UnlockWire.decodeMine(f.mine().get(ME)).balances().get("credits"));
        assertEquals(1, entries(f.toAll()).size(), "and their whole view");
        assertNotNull(entries(f.toAll()).get(0).config());
    }

    @Test
    void aViewSentForAnAnswerIsNotSentAgainAtTheEndOfTheTick() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        UnlockProjection client = new UnlockProjection();
        records.put(ME, mine());
        s.joined(ME).forEach(client::acceptLooks);
        flush(s).toAll().forEach(client::acceptLooks);
        s.changed(ME);
        assertEquals(SyncState.Early.NONE, early(s), "nothing changed");
        records.put(ME, records.get(ME).nextRound().withFavorites(List.of(pattern)));
        s.changed(ME);
        byte[] now = early(s).looks();
        UnlockWire.Looks looks = UnlockWire.decodeLooks(now);
        assertFalse(looks.reset());
        assertEquals(1, looks.entries().get(0).round());
        assertNotNull(looks.entries().get(0).config());
        assertNull(looks.entries().get(0).unlocked());
        client.acceptLooks(now);
        assertEquals(List.of(), flush(s).toAll(), "already sent");
        assertEquals(s.digest(), client.digest());
    }

    @Test
    void onlyARequestThatChangedTheRecordSendsAheadOfItsAnswer() {
        records = new HashMap<>();
        SyncState s = new SyncState();
        s.facts(facts);
        records.put(ME, mine());
        s.joined(ME);
        flush(s);
        java.util.function.Supplier<UnlockRecord> unread = () -> {
            throw new AssertionError("the record is not read");
        };
        // held back by the rate limit, or refused: nothing changed since the flush
        assertEquals(SyncState.Early.NONE, s.early(ME, unread, p -> { }));
        // changed by the request: both go ahead, and not again at the end of the tick
        records.put(ME, records.get(ME).nextRound().withBalance("credits", 3));
        s.changed(ME);
        SyncState.Early early = s.early(ME, () -> records.get(ME), p -> { });
        assertNotNull(early.mine());
        assertNotNull(early.looks());
        SyncState.Flush f = flush(s);
        assertEquals(List.of(), f.toAll());
        assertNull(f.mine().get(ME));
    }

    @Test
    void aRequestInSprayModeSendsNothingAheadAndLeavesNothingBehind() {
        // in spray mode nothing marks a record changed (UnlockSync.changed), and nobody joins the sync
        records = new HashMap<>();
        records.put(YOU, UnlockRecord.empty(YOU).unlock(pattern).withBalance("credits", 5));
        SyncState s = new SyncState();
        s.facts(UnlockFacts.NONE);
        assertEquals(SyncState.Early.NONE, s.early(YOU, () -> records.get(YOU), p -> { }));
        assertFalse(s.hasSent(YOU));
        s.left(YOU);
        assertEquals(List.of(), flush(s).toAll(), "no one to forget");
    }

    // --- requests

    private static RequestCheck.Outcome ask(UnlockRecord r, UnlockWire.Request q) {
        return RequestCheck.apply(r, q, facts);
    }

    private static UnlockRecord changed(RequestCheck.Outcome o) {
        return assertInstanceOf(RequestCheck.Changed.class, o).record();
    }

    private static RequestCheck.Reason refused(RequestCheck.Outcome o) {
        return assertInstanceOf(RequestCheck.Refused.class, o).why();
    }

    @Test
    void choicesAreCheckedAgainstTheServersFacts() {
        String gun = facts.gunsOfLook().get(pattern).iterator().next();
        UnlockRecord r = changed(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.GUN, gun,
                new UnlockRecord.Look(pattern))));
        assertEquals(new UnlockRecord.Look(pattern), r.guns().get(gun));
        assertEquals(0, r.round(), "a change of choice keeps the round: the player's other random guns stay");
        assertEquals(r, changed(ask(r, new UnlockWire.Choose(2, UnlockWire.Layer.GUN, gun,
                new UnlockRecord.Look(pattern)))), "asking for what is there changes nothing");
        assertEquals(0, changed(ask(r, new UnlockWire.Favorites(3, List.of(pattern)))).round(),
                "a change of favourites keeps the round");

        assertEquals(RequestCheck.Reason.NO_GUN, refused(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.GUN,
                "tacz:not_here", new UnlockRecord.Look(pattern)))));
        assertEquals(RequestCheck.Reason.NO_TYPE, refused(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.TYPE,
                "shotgun", UnlockRecord.Random.FAVORITES))));
        assertEquals(RequestCheck.Reason.NOT_UNLOCKED, refused(ask(UnlockRecord.empty(ME),
                new UnlockWire.Choose(1, UnlockWire.Layer.DEFAULT, null, new UnlockRecord.Look(pattern)))));
        assertEquals(RequestCheck.Reason.NOT_HERE, refused(ask(mine().unlock("gone_pattern"),
                new UnlockWire.Choose(1, UnlockWire.Layer.DEFAULT, null, new UnlockRecord.Look("gone_pattern")))));
        String other = facts.guns().stream().filter(g -> !g.equals(paintedGun)).findFirst().orElseThrow();
        assertEquals(RequestCheck.Reason.BOUND, refused(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.GUN,
                other, new UnlockRecord.Look(painted)))), "a painted finish on another gun");
        assertEquals(RequestCheck.Reason.BOUND, refused(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.TYPE,
                "rifle", new UnlockRecord.Look(painted)))), "a painted finish on a type");
        assertEquals(RequestCheck.Reason.BOUND, refused(ask(mine(), new UnlockWire.Choose(1,
                UnlockWire.Layer.DEFAULT, null, new UnlockRecord.Look(painted)))), "a painted finish on every gun");
        changed(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.GUN, paintedGun,
                new UnlockRecord.Look(painted))));
        String notOn = facts.guns().stream().filter(g -> !facts.on(pattern, g)).findFirst().orElse(null);
        if (notOn != null) {
            assertEquals(RequestCheck.Reason.NOT_ON_GUN, refused(ask(mine(), new UnlockWire.Choose(1,
                    UnlockWire.Layer.GUN, notOn, new UnlockRecord.Look(pattern)))));
        }
        // a pattern some guns lack may still be every gun's choice: those guns fall to the next layer
        changed(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.DEFAULT, null, new UnlockRecord.Look(pattern))));
        // random from no favourites is allowed (it falls to the next layer when drawn)
        changed(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.TYPE, "rifle", UnlockRecord.Random.FAVORITES)));
    }

    @Test
    void favouritesTheClientIsNotToldOfStay() {
        // a series taken off this server for now: the client is sent the others alone, and sends those back
        UnlockRecord r = mine().unlock("gone_pattern").withFavorites(List.of("gone_pattern", pattern));
        assertEquals(List.of(painted, pattern, "gone_pattern"),
                changed(ask(r, new UnlockWire.Favorites(1, List.of(painted, pattern)))).favorites());
        assertEquals(List.of("gone_pattern"), changed(ask(r, new UnlockWire.Favorites(2, List.of()))).favorites(),
                "every one the player sees unmarked");
        List<String> gone = new ArrayList<>();
        UnlockRecord full = mine();
        for (int i = 0; i < UnlockRecord.MAX_FAVORITES; i++) {
            gone.add("gone_" + i);
            full = full.unlock("gone_" + i);
        }
        assertEquals(RequestCheck.Reason.FULL, refused(ask(full.withFavorites(gone),
                new UnlockWire.Favorites(3, List.of(pattern)))), "no room beside those kept: none is dropped for it");
    }

    @Test
    void asItIsIsForOneGunOnlyAndSaidSoOtherwise() {
        UnlockRecord r = changed(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.GUN, paintedGun,
                UnlockRecord.Plain.PLAIN)));
        assertEquals(UnlockRecord.Plain.PLAIN, r.guns().get(paintedGun));
        assertEquals(RequestCheck.Reason.GUN_ONLY, refused(ask(mine(), new UnlockWire.Choose(1,
                UnlockWire.Layer.TYPE, "rifle", UnlockRecord.Plain.PLAIN))));
        assertEquals(RequestCheck.Reason.GUN_ONLY, refused(ask(mine(), new UnlockWire.Choose(1,
                UnlockWire.Layer.DEFAULT, null, UnlockRecord.Plain.PLAIN))));
        assertEquals(RequestCheck.Reason.NO_GUN, refused(ask(mine(), new UnlockWire.Choose(1, UnlockWire.Layer.GUN,
                "tacz:not_here", UnlockRecord.Plain.PLAIN))));
        assertEquals("taczspray.unlock.request.gun_only", RequestCheck.Reason.GUN_ONLY.key());
    }

    @Test
    void aChoiceCanAlwaysBeTakenAwayEvenForAGunNoLongerHere() {
        UnlockRecord r = mine().withGun("tacz:gone_gun", new UnlockRecord.Look(pattern));
        UnlockRecord after = changed(ask(r, new UnlockWire.Choose(1, UnlockWire.Layer.GUN, "tacz:gone_gun", null)));
        assertFalse(after.guns().containsKey("tacz:gone_gun"));
    }

    @Test
    void aFullLayerTakesNoNewEntryButStillChangesOne() {
        UnlockRecord r = mine();
        List<String> serverGuns = new ArrayList<>(facts.guns());
        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i < UnlockRecord.MAX_GUNS + 1; i++) {
            many.put("tacz:g" + i, "rifle");
        }
        UnlockFacts lots = new UnlockFacts(many, many.keySet(), Set.of("rifle"), facts.table());
        for (int i = 0; i < UnlockRecord.MAX_GUNS; i++) {
            r = r.withGun("tacz:g" + i, UnlockRecord.Random.FAVORITES);
        }
        UnlockRecord full = r;
        assertEquals(RequestCheck.Reason.FULL, assertInstanceOf(RequestCheck.Refused.class, RequestCheck.apply(full,
                new UnlockWire.Choose(1, UnlockWire.Layer.GUN, "tacz:g" + UnlockRecord.MAX_GUNS,
                        UnlockRecord.Random.UNLOCKED), lots)).why());
        assertInstanceOf(RequestCheck.Changed.class, RequestCheck.apply(full, new UnlockWire.Choose(1,
                UnlockWire.Layer.GUN, "tacz:g0", UnlockRecord.Random.UNLOCKED), lots));
        assertFalse(serverGuns.isEmpty());
    }

    @Test
    void favouritesAreLooksThePlayerHas() {
        UnlockRecord r = changed(ask(mine(), new UnlockWire.Favorites(1, List.of(painted, pattern))));
        assertEquals(List.of(painted, pattern), r.favorites());
        assertEquals(RequestCheck.Reason.NOT_UNLOCKED, refused(ask(UnlockRecord.empty(ME),
                new UnlockWire.Favorites(1, List.of(pattern)))));
        assertEquals(1, changed(ask(mine(), new UnlockWire.Reroll(1))).round());
    }

    @Test
    void aRequestCannotNameAnotherPlayer() {
        // nothing in a request names a player: whatever is decoded applies to the record it is given, the sender's
        for (UnlockWire.Request q : List.of(new UnlockWire.Reroll(1), new UnlockWire.Favorites(2, List.of(pattern)))) {
            UnlockWire.Request back = UnlockWire.decodeRequest(UnlockWire.encode(q));
            assertEquals(ME, changed(ask(mine(), back)).player());
            assertTrue(java.util.Arrays.stream(back.getClass().getRecordComponents())
                    .noneMatch(c -> c.getType() == UUID.class));
        }
    }

    // --- the rate limit

    @Test
    void theRateLimitRefillsWithTicksAndForgets() {
        RateLimit limit = new RateLimit(10, 20);
        for (int i = 0; i < 10; i++) {
            assertTrue(limit.take(ME, 1, 0));
        }
        assertFalse(limit.take(ME, 1, 0));
        assertTrue(limit.take(YOU, 2, 0), "each player has their own");
        assertFalse(limit.take(ME, 1, 19));
        assertTrue(limit.take(ME, 1, 20));
        assertFalse(limit.take(ME, 2, 40), "one back, two asked");
        assertTrue(limit.take(ME, 1, 1000));
        // a full bucket does not save up beyond its size
        for (int i = 0; i < 10; i++) {
            limit.take(ME, 1, 100_000);
        }
        assertFalse(limit.take(ME, 1, 100_000));
        limit.forget(ME);
        assertTrue(limit.take(ME, 10, 100_000));
    }

    // --- join hints

    @Test
    void eachHintIsGivenOnce() {
        String a = JoinHints.fingerprint(UnlockRules.DEFAULT, UnlockPools.NONE);
        UnlockRules dearer = new UnlockRules(false, true, 120, 1000, UnlockRules.DEFAULT.pity(),
                UnlockRules.DEFAULT.pigment(), true, 10, true, UnlockRules.DEFAULT.patternPrices(), Map.of(), Map.of());
        String b = JoinHints.fingerprint(dearer, UnlockPools.NONE);
        assertFalse(a.isEmpty());
        assertFalse(a.equals(b));
        assertTrue(UnlockRecord.FINGERPRINT.matcher(a).matches());

        JoinHints.Result first = JoinHints.on(mine(), Mode.UNLOCK, a);
        assertEquals(JoinHints.Hint.FIRST, first.hint(), "where finishes are set, also to someone with a balance");
        assertEquals(JoinHints.Hint.FIRST, JoinHints.on(UnlockRecord.empty(ME), Mode.UNLOCK, a).hint());
        assertEquals("taczspray.unlock.join.first", first.hint().key());
        assertEquals(JoinHints.Hint.NONE, JoinHints.on(first.record(), Mode.UNLOCK, a).hint());
        JoinHints.Result changed = JoinHints.on(first.record(), Mode.UNLOCK, b);
        assertEquals(JoinHints.Hint.PRICES_CHANGED, changed.hint());
        assertEquals(JoinHints.Hint.NONE, JoinHints.on(changed.record(), Mode.UNLOCK, b).hint());
        JoinHints.Result spray = JoinHints.on(changed.record(), Mode.SPRAY, b);
        assertEquals(JoinHints.Hint.NOW_SPRAY, spray.hint());
        assertEquals(JoinHints.Hint.NONE, JoinHints.on(spray.record(), Mode.SPRAY, b).hint());
        // back in unlock mode with other prices: told it is back, not about the prices
        assertEquals(JoinHints.Hint.BACK_TO_UNLOCK, JoinHints.on(spray.record(), Mode.UNLOCK, a).hint());
        // a spray-mode world keeps no record of who played: one never in unlock mode is left as it is
        UnlockRecord never = UnlockRecord.empty(ME);
        assertEquals(never, JoinHints.on(never, Mode.SPRAY, "").record());
        assertEquals(JoinHints.Hint.NONE, JoinHints.on(never, Mode.SPRAY, "").hint());
        // someone who never had anything from unlock mode is not told it is kept
        assertEquals(JoinHints.Hint.NONE, JoinHints.on(UnlockRecord.empty(ME).withSeen(UnlockRecord.SEEN_UNLOCK),
                Mode.SPRAY, b).hint());
        // nor, back in unlock mode, that what they unlocked is still there
        JoinHints.Result empty = JoinHints.on(UnlockRecord.empty(ME).withSeen(UnlockRecord.SEEN_SPRAY), Mode.UNLOCK, a);
        assertEquals(JoinHints.Hint.NONE, empty.hint());
        assertEquals(UnlockRecord.SEEN_UNLOCK, empty.record().seen());
    }

    @Test
    void theSeenModeIsKeptInTheFile() {
        UnlockRecord r = mine().withSeen(UnlockRecord.SEEN_SPRAY).withPrices("ab12");
        assertEquals(r, RecordCodec.decode(RecordCodec.encode(r), ME));
        String old = new String(RecordCodec.encode(mine()), StandardCharsets.UTF_8).replace(",\"seen\":\"\"", "");
        assertFalse(old.contains("seen"));
        assertEquals("", RecordCodec.decode(old.getBytes(StandardCharsets.UTF_8), ME).seen());
        assertThrows(IllegalArgumentException.class, () -> mine().withSeen("creative"));
        // a value this version does not know is read as none, the rest of the record as it is
        String later = new String(RecordCodec.encode(r), StandardCharsets.UTF_8).replace("\"seen\":\"spray\"",
                "\"seen\":\"adventure\"");
        assertTrue(later.contains("adventure"));
        assertEquals(r.withSeen(""), RecordCodec.decode(later.getBytes(StandardCharsets.UTF_8), ME));
        assertArrayEquals(RecordCodec.encode(r), RecordCodec.encode(RecordCodec.decode(RecordCodec.encode(r), ME)));
    }
}
