package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The table clients pick looks from: as the server works it out, through the wire, and what the wire refuses. */
class LookTableTest {
    private static FinishTable shipped() throws IOException {
        String json = Files.readString(Path.of("src/main/resources/data/taczspray/finish_table.json"),
                StandardCharsets.UTF_8);
        return FinishTable.parse(JsonParser.parseString(json).getAsJsonObject())
                .withShipped(ShippedPaintings.read(Path.of("src/main/resources/assets/taczspray/painted"),
                        Layouts.load("1.2.0")).entries(), new java.util.HashSet<>());
    }

    private static JsonObject row(String id, String gun, String look, int grade, double wearMin) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("gun", gun);
        o.addProperty("look", look);
        o.addProperty("grade", grade);
        o.addProperty("wear_min", wearMin);
        o.addProperty("wear_max", 1.0);
        return o;
    }

    private static FinishTable table(JsonObject... rows) {
        JsonObject t = new JsonObject();
        t.addProperty("v", 1);
        JsonArray grades = new JsonArray();
        for (double g : new double[]{70, 20, 7, 2.5, 0.5}) {
            grades.add(g);
        }
        t.add("grades", grades);
        JsonArray bands = new JsonArray();
        for (double u : Finish.defaultBandUppers()) {
            JsonObject b = new JsonObject();
            b.addProperty("upper", u);
            b.addProperty("weight", 1);
            bands.add(b);
        }
        t.add("bands", bands);
        JsonArray finishes = new JsonArray();
        for (JsonObject r : rows) {
            finishes.add(r);
        }
        t.add("finishes", finishes);
        return FinishTable.parse(t);
    }

    @Test
    void theServersTableIsWhatTheClientTakesIn() throws IOException {
        FinishTable finishes = shipped();
        Map<String, String> guns = new LinkedHashMap<>();
        for (String gun : finishes.guns()) {
            guns.put(gun, gun.contains("glock") ? "pistol" : "rifle");
        }
        UnlockFacts facts = UnlockFacts.of(finishes, guns);
        LookTable t = facts.table();
        assertFalse(t.looks().isEmpty());
        assertFalse(t.bound().isEmpty(), "the painted finishes are bound to their guns");
        byte[] bytes = UnlockWire.encodeTable(t);
        assertEquals(t, UnlockWire.decodeTable(bytes));
        UnlockProjection client = new UnlockProjection();
        client.acceptTable(bytes);
        assertEquals(t, client.table());
        // every finish of the table (the first row of a look on a gun), as a client would make it from what it took in
        Set<String> seen = new java.util.HashSet<>();
        for (FinishTable.Entry e : finishes.entries()) {
            if (!seen.add(e.look() + " " + e.gun())) {
                continue;
            }
            assertTrue(client.table().on(e.look(), e.gun()), e.toString());
            assertEquals(e.id(), client.table().id(e.look(), e.gun()), e.toString());
            assertEquals(e.wearMin(), client.table().wearMin(e.look(), e.gun()));
        }
    }

    @Test
    void finishesNotOfTheUsualNameOrWearGoAsOdd() {
        FinishTable finishes = table(
                row("ak47_walnut", "tacz:ak47", "walnut", 3, 0),
                row("a_data_packs_own_name", "tacz:m4a1", "walnut", 2, 0),
                row("aug_walnut", "tacz:aug", "walnut", 2, 0.1),
                // a second row of a look on a gun: the first is the one
                row("ak47_walnut_again", "tacz:ak47", "walnut", 1, 0.2),
                row("deagle_gilded", "tacz:deagle", "gilded", 5, 0.05),
                row("hk_g3_walnut", "tacz:hk/g3", "walnut", 2, 0));
        LookTable t = LookTable.of(finishes, Map.of("tacz:ak47", "rifle", "tacz:deagle", "pistol",
                "tacz:not_in_table", "rifle"));
        LookTable.Entry walnut = t.looks().get("walnut");
        assertEquals(1, walnut.grade(), "the lowest grade of its rows");
        assertEquals(0.0, walnut.wearMin());
        assertEquals(Set.of("tacz:m4a1", "tacz:aug", "tacz:hk/g3"), walnut.odd().keySet());
        assertEquals("ak47_walnut", t.id("walnut", "tacz:ak47"));
        assertEquals("a_data_packs_own_name", t.id("walnut", "tacz:m4a1"));
        assertEquals("hk_g3_walnut", t.id("walnut", "tacz:hk/g3"), "a path a finish name cannot hold");
        assertEquals(0.1, t.wearMin("walnut", "tacz:aug"));
        assertTrue(t.bound("gilded"));
        assertEquals("tacz:deagle", t.bound().get("gilded"));
        assertEquals(0.05, t.looks().get("gilded").wearMin());
        assertEquals(Map.of("tacz:ak47", "rifle", "tacz:deagle", "pistol"), t.typeOf(), "only the table's guns");
        assertNull(t.typeOf("tacz:m4a1"));
        assertEquals(Set.of("walnut", "gilded"), Set.copyOf(t.looks().keySet()));
        assertEquals(Set.of("walnut"), t.looksOn("tacz:ak47"));
        assertEquals(Set.of(), t.looksOn("tacz:nowhere"));
        assertEquals(t, UnlockWire.decodeTable(UnlockWire.encodeTable(t)));
    }

    @Test
    void aValueThatWouldGiveABadFinishIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new LookTable(Map.of(), Map.of("walnut",
                new LookTable.Entry(Set.of("tacz:" + "x".repeat(60)), false, 1, 0, Map.of()))), "id too long");
        assertThrows(IllegalArgumentException.class, () -> new LookTable.Entry(Set.of("tacz:a"), false, 6, 0,
                Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new LookTable.Entry(Set.of("tacz:a"), false, 1,
                Double.NaN, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new LookTable.Entry(Set.of("tacz:a", "tacz:b"), true, 1,
                0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new LookTable.Odd("Bad-Id", 0));
        assertThrows(IllegalArgumentException.class, () -> new LookTable(Map.of("tacz:b", "rifle"), Map.of("walnut",
                new LookTable.Entry(Set.of("tacz:a"), false, 1, 0, Map.of()))), "a type for a gun not in it");
        // an odd finish that is the usual one is none
        LookTable t = new LookTable(Map.of(), Map.of("walnut", new LookTable.Entry(Set.of("tacz:a"), false, 1, 0,
                Map.of("tacz:a", new LookTable.Odd("a_walnut", 0)))));
        assertEquals(Map.of(), t.looks().get("walnut").odd());
        // -0.0 is the wear 0.0, as one value
        LookTable.Entry minus = new LookTable.Entry(Set.of("tacz:a"), false, 1, -0.0, Map.of("tacz:a",
                new LookTable.Odd("own", -0.0)));
        assertEquals(new LookTable.Entry(Set.of("tacz:a"), false, 1, 0.0, Map.of("tacz:a",
                new LookTable.Odd("own", 0.0))), minus);
    }

    @Test
    void aUsualIdIsAFinishNameExactlyWhenTheLookFitsItsGun() {
        Random random = new Random(5);
        String usual = "abcxyz0189_";
        String other = "./-";
        for (int i = 0; i < 50_000; i++) {
            StringBuilder path = new StringBuilder();
            int n = 1 + random.nextInt(i % 2 == 0 ? 70 : 128);
            for (int k = 0; k < n; k++) {
                path.append(random.nextInt(200) == 0 ? other.charAt(random.nextInt(other.length()))
                        : usual.charAt(random.nextInt(usual.length())));
            }
            StringBuilder look = new StringBuilder();
            int m = 1 + random.nextInt(64);
            for (int k = 0; k < m; k++) {
                look.append(usual.charAt(random.nextInt(usual.length())));
            }
            String gun = (i % 3 == 0 ? "a_pack" : "tacz") + ":" + path;
            boolean name = Finish.NAME.matcher(LookTable.usualId(gun, look.toString())).matches();
            assertEquals(name, look.length() <= LookTable.roomForLook(gun), gun + " " + look);
            boolean made;
            try {
                new LookTable(Map.of(), Map.of(look.toString(), new LookTable.Entry(Set.of(gun), false, 1, 0,
                        Map.of())));
                made = true;
            } catch (IllegalArgumentException e) {
                made = false;
            }
            assertEquals(name && UnlockRecord.GUN.matcher(gun).matches(), made, gun + " " + look);
        }
    }

    @Test
    void anyFinishTableGivesATable() {
        Random random = new Random(7);
        List<String> guns = List.of("tacz:ak47", "tacz:hk/g3", "tacz:m4a1", "a.pack-x:a/b.c", "Tacz:AK", "nocolon",
                "tacz:" + "p".repeat(62), "tacz:" + "q".repeat(63), "tacz:" + "r".repeat(129), "a_pack:x");
        List<String> looks = List.of("walnut", "sakura", "a", "l".repeat(64), "tiger_2", "x".repeat(40));
        for (int round = 0; round < 300; round++) {
            List<JsonObject> rows = new ArrayList<>();
            int n = 1 + random.nextInt(40);
            for (int i = 0; i < n; i++) {
                String look = looks.get(random.nextInt(looks.size()));
                String gun = guns.get(random.nextInt(guns.size()));
                String id = random.nextBoolean() ? "id_" + random.nextInt(20) : look;
                double wear = switch (random.nextInt(4)) {
                    case 0 -> 0.0;
                    case 1 -> -0.0;
                    case 2 -> 0.5;
                    default -> random.nextDouble();
                };
                rows.add(row(id, gun, look, 1 + random.nextInt(5), wear));
            }
            Map<String, String> server = new LinkedHashMap<>();
            guns.forEach(g -> {
                if (random.nextBoolean()) {
                    server.put(g, random.nextBoolean() ? "rifle" : "Not A Type");
                }
            });
            LookTable t = LookTable.of(table(rows.toArray(JsonObject[]::new)), server);
            assertEquals(t, UnlockWire.decodeTable(UnlockWire.encodeTable(t)), "round " + round);
            t.looks().forEach((look, e) -> e.guns().forEach(gun -> new Finish(t.id(look, gun), look, t.grade(look),
                    1, t.wearMin(look, gun), 0, 0)));
        }
    }

    // --- the wire

    /** Bytes as the table's are written, for tables the encoder would never write. */
    private static final class W {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        W raw(int... b) {
            for (int x : b) {
                out.write(x);
            }
            return this;
        }

        W n(int v) {
            while ((v & ~0x7F) != 0) {
                out.write(v & 0x7F | 0x80);
                v >>>= 7;
            }
            out.write(v);
            return this;
        }

        W text(String s) {
            byte[] b = s.getBytes(StandardCharsets.US_ASCII);
            n(b.length);
            out.writeBytes(b);
            return this;
        }

        W dbl(double d) {
            long bits = Double.doubleToRawLongBits(d);
            for (int i = 56; i >= 0; i -= 8) {
                out.write((int) (bits >>> i) & 0xFF);
            }
            return this;
        }

        /** Version, guns (no other packs' beside them), types and each gun's type (0 for none). */
        static W head(List<String> guns, List<String> types, int... typeOf) {
            W w = new W().raw(UnlockWire.TABLE_VERSION).n(guns.size());
            guns.forEach(w::text);
            w.n(0).n(types.size());
            types.forEach(w::text);
            for (int t : typeOf) {
                w.n(t);
            }
            return w;
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    private static final List<String> TWO = List.of("tacz:a", "tacz:b");

    /** A look on both guns with one odd finish on the second. */
    private static W look(W w, String look, int flags, int grade, double wear, int oddAt, String oddId, double oddWear) {
        w.text(look).raw(flags);
        if ((flags & 1) != 0) {
            w.raw(oddAt < 0 ? 1 : 3);
        }
        w.raw(grade).dbl(wear);
        if (oddAt < 0) {
            return w.n(0);
        }
        return w.n(1).n(oddAt).text(oddId).dbl(oddWear);
    }

    @Test
    void aWellMadeTableReads() {
        byte[] ok = look(W.head(TWO, List.of("rifle"), 1, 0).n(1), "walnut", 0, 2, 0.0, 1, "own_name", 0.3).bytes();
        LookTable t = UnlockWire.decodeTable(ok);
        assertEquals("own_name", t.id("walnut", "tacz:b"));
        assertEquals(0.3, t.wearMin("walnut", "tacz:b"));
        assertEquals("a_walnut", t.id("walnut", "tacz:a"));
        assertEquals("rifle", t.typeOf("tacz:a"));
        assertNull(t.typeOf("tacz:b"));
    }

    @Test
    void eachWayATableCannotBeIsRefusedWhole() {
        List<byte[]> bad = new ArrayList<>();
        // another version
        byte[] v1 = look(W.head(TWO, List.of()).raw(0, 0).n(1), "walnut", 0, 1, 0, -1, null, 0).bytes();
        v1[0] = 1;
        bad.add(v1);
        // grades outside 1 to 5
        bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 0, 0, -1, null, 0).bytes());
        bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 6, 0, -1, null, 0).bytes());
        // wears that are no wear
        for (double w : new double[]{Double.NaN, 1.5, -0.1, Double.POSITIVE_INFINITY}) {
            bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 1, w, -1, null, 0).bytes());
            bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 1, 0, 1, "own", w).bytes());
        }
        // an id that is no finish name: the usual one too long, an odd one not allowed
        bad.add(look(W.head(List.of("tacz:" + "x".repeat(60)), List.of(), 0).n(1), "walnut", 0, 1, 0, -1, null, 0)
                .bytes());
        bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 1, 0, 1, "Own-Name", 0).bytes());
        // a look a record can hold but no finish can be named for
        bad.add(look(W.head(List.of("tacz:a"), List.of(), 0).n(1), "l".repeat(70), 0, 1, 0, 0, "own", 0).bytes());
        // a bound look on two guns; unknown flags
        bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 2, 1, 0, -1, null, 0).bytes());
        bad.add(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 8, 1, 0, -1, null, 0).bytes());
        // a type past the list
        bad.add(look(W.head(TWO, List.of("rifle"), 2, 0).n(1), "walnut", 0, 1, 0, -1, null, 0).bytes());
        // odd guns out of order, twice, or not the look's
        bad.add(W.head(TWO, List.of(), 0, 0).n(1).text("walnut").raw(0, 1).dbl(0).n(2).n(1).text("x").dbl(0).n(0)
                .text("y").dbl(0).bytes());
        bad.add(W.head(TWO, List.of(), 0, 0).n(1).text("walnut").raw(0, 1).dbl(0).n(2).n(1).text("x").dbl(0).n(1)
                .text("y").dbl(0).bytes());
        bad.add(W.head(TWO, List.of(), 0, 0).n(1).text("walnut").raw(1, 1, 1).dbl(0).n(1).n(1).text("x").dbl(0)
                .bytes());
        // a look twice; bytes after the end; ends early
        byte[] twice = look(look(W.head(TWO, List.of(), 0, 0).n(2), "walnut", 0, 1, 0, -1, null, 0), "walnut", 0, 1,
                0, -1, null, 0).bytes();
        bad.add(twice);
        byte[] ok = look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 1, 0, -1, null, 0).bytes();
        UnlockWire.decodeTable(ok);
        byte[] after = java.util.Arrays.copyOf(ok, ok.length + 1);
        bad.add(after);
        bad.add(java.util.Arrays.copyOf(ok, ok.length - 1));
        // a count far past what is there, before anything is made for it
        bad.add(new W().raw(UnlockWire.TABLE_VERSION).raw(0xFF, 0xFF, 0x03).bytes());
        bad.add(W.head(TWO, List.of(), 0, 0).raw(0xFF, 0xFF, 0x03).bytes());
        for (int i = 0; i < bad.size(); i++) {
            byte[] b = bad.get(i);
            assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeTable(b), "case " + i);
        }
    }

    @Test
    void anOddFinishThatIsTheUsualOneReadsAsNone() {
        byte[] b = look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 1, 0.0, 1, "b_walnut", 0.0).bytes();
        LookTable t = UnlockWire.decodeTable(b);
        assertEquals(Map.of(), t.looks().get("walnut").odd());
        assertEquals(UnlockWire.decodeTable(look(W.head(TWO, List.of(), 0, 0).n(1), "walnut", 0, 1, 0.0, -1, null, 0)
                .bytes()), t);
    }

    /** A name of one to three letters for each number up to 52 058: different numbers, different names. */
    private static String shortName(int i) {
        String letters = "abcdefghijklmnopqrstuvwxyz0123456789_";
        int b = letters.length();
        int length = i < b ? 1 : i < b + b * b ? 2 : 3;
        int at = i - (length == 1 ? 0 : length == 2 ? b : b + b * b);
        StringBuilder s = new StringBuilder();
        for (int k = 0; k < length; k++) {
            s.append(letters.charAt(at % b));
            at /= b;
        }
        return s.toString();
    }

    private static List<String> manyGuns() {
        List<String> guns = new ArrayList<>();
        for (int i = 0; i < UnlockWire.MOST_TABLE_GUNS; i++) {
            guns.add("a:" + shortName(i));
        }
        return guns;
    }

    /** Every look of {@code looks} on every one of {@code guns}, as bytes. */
    private static byte[] everyLookOnEveryGun(List<String> guns, int looks) {
        W w = W.head(guns, List.of(), new int[guns.size()]).n(looks);
        for (int l = 0; l < looks; l++) {
            w.text(shortName(l)).raw(0, 1).dbl(0).n(0);
        }
        return w.bytes();
    }

    @Test
    void aTableOfMoreLooksOnGunsThanAClientTakesInIsRefusedBeforeItIsMade() {
        List<String> guns = manyGuns();
        // fewer than a message's bytes, and every name a finish name: 52 059 looks on 16 384 guns, 850 million pairs
        byte[] many = everyLookOnEveryGun(guns, 52_059);
        assertTrue(many.length < 900 * 1024, many.length + " bytes");
        java.lang.management.ThreadMXBean threads = java.lang.management.ManagementFactory.getThreadMXBean();
        long before = threads instanceof com.sun.management.ThreadMXBean sun && sun.isThreadAllocatedMemorySupported()
                ? sun.getThreadAllocatedBytes(Thread.currentThread().getId()) : -1;
        assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeTable(many));
        if (before >= 0) {
            long used = ((com.sun.management.ThreadMXBean) threads).getThreadAllocatedBytes(
                    Thread.currentThread().getId()) - before;
            assertTrue(used < 64L << 20, used + " bytes made before it was refused");
        }
        // up to the bound a table reads, its looks on every gun sharing one set; past it, it is refused
        int most = UnlockWire.MOST_TABLE_PAIRS / guns.size();
        LookTable t = UnlockWire.decodeTable(everyLookOnEveryGun(guns, most));
        assertEquals(UnlockWire.MOST_TABLE_PAIRS, t.pairs());
        assertSame(t.looks().get(shortName(0)).guns(), t.looks().get(shortName(most - 1)).guns());
        assertThrows(UnlockWire.Bad.class, () -> UnlockWire.decodeTable(everyLookOnEveryGun(guns, most + 1)));
        // and a server does not write one
        Map<String, LookTable.Entry> more = new LinkedHashMap<>(t.looks());
        more.put("one_more", new LookTable.Entry(t.looks().get(shortName(0)).guns(), false, 1, 0, Map.of()));
        LookTable over = new LookTable(Map.of(), more);
        assertEquals(UnlockWire.MOST_TABLE_PAIRS + guns.size(), over.pairs());
        assertThrows(IllegalArgumentException.class, () -> UnlockWire.encodeTable(over));
    }

    @Test
    void anyBytesGiveATableOfFinishesThatCanBeMadeOrAreRefused() throws IOException {
        FinishTable finishes = shipped();
        Map<String, String> guns = new LinkedHashMap<>();
        finishes.guns().forEach(g -> guns.put(g, "rifle"));
        byte[] valid = UnlockWire.encodeTable(LookTable.of(finishes, guns));
        byte[] small = look(W.head(TWO, List.of("rifle"), 1, 0).n(1), "walnut", 0, 2, 0.0, 1, "own_name", 0.3)
                .bytes();
        Random random = new Random(11);
        int read = 0;
        for (int i = 0; i < 20_000; i++) {
            byte[] b;
            if (i % 3 == 0) {
                b = new byte[1 + random.nextInt(63)];
                random.nextBytes(b);
                b[0] = (byte) UnlockWire.TABLE_VERSION;
            } else {
                b = (i % 3 == 1 ? small : valid).clone();
                for (int k = 0; k < 1 + random.nextInt(3); k++) {
                    b[random.nextInt(b.length)] = (byte) random.nextInt(256);
                }
            }
            LookTable t;
            try {
                t = UnlockWire.decodeTable(b);
            } catch (UnlockWire.Bad expected) {
                continue;
            }
            read++;
            t.looks().forEach((look, e) -> e.guns().forEach(gun -> new Finish(t.id(look, gun), look, t.grade(look),
                    1, t.wearMin(look, gun), 0, 0)));
        }
        assertTrue(read > 0, "some changed bytes still read");
    }

    @Test
    void atRealisticUpperSizesTheTableIsWellInsideTheBudget() {
        List<String> guns = new ArrayList<>();
        Map<String, String> types = new LinkedHashMap<>();
        for (int i = 0; i < 2000; i++) {
            String g = "a_gun_pack_of_some_length_" + i % 40 + ":a_gun_model_with_a_long_name_" + i;
            guns.add(g);
            types.put(g, "a_gun_type_" + i % 30);
        }
        Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
        for (int l = 0; l < 300; l++) {
            Set<String> on = new TreeSet<>();
            Map<String, LookTable.Odd> odd = new LinkedHashMap<>();
            for (int g = 0; g < guns.size(); g++) {
                if (l < 5 || (g * 31 + l * 17) % 3 == 0) {
                    on.add(guns.get(g));
                    if ((g + l) % 500 == 0) {
                        odd.put(guns.get(g), new LookTable.Odd("an_owners_finish_of_its_own_name_" + g, 0.1));
                    }
                }
            }
            looks.put("a_look_of_some_length_" + l, new LookTable.Entry(on, false, 1 + l % 5, l % 7 * 0.01, odd));
        }
        LookTable t = new LookTable(types, looks);
        byte[] bytes = UnlockWire.encodeTable(t);
        assertTrue(bytes.length < 300 * 1024, bytes.length + " bytes");
        assertTrue(bytes.length < UnlockWire.BUDGET);
        assertEquals(t, UnlockWire.decodeTable(bytes));
    }
}
