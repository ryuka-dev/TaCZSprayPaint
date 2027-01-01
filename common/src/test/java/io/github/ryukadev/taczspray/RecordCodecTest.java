package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordCodecTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");

    static UnlockRecord full() {
        return UnlockRecord.empty(ME).withName("Steve_2").unlock("gold").unlock("custom_stripes").unlock("amethyst")
                .withBalance("credits", 1250).withBalance("pigment", 7).withPity("plain", 41).withPity("metal", 3)
                .withBatch("gd656", 0).withBatch("kills.week", 12).withPrices("ab12cd")
                .withFavorites(List.of("gold", "amethyst"))
                .withGun("tacz:ak47", new UnlockRecord.Look("amethyst"))
                .withGun("otherpack:guns/m9", UnlockRecord.Random.UNLOCKED)
                .withType("rifle", UnlockRecord.Random.FAVORITES)
                .withFallback(new UnlockRecord.Look("gold")).nextRound().nextRound();
    }

    @Test
    void aRecordReadsBackTheSame() {
        for (UnlockRecord r : List.of(UnlockRecord.empty(ME), full(),
                full().withGun("tacz:m4a1", UnlockRecord.Plain.PLAIN))) {
            assertEquals(r, RecordCodec.decode(RecordCodec.encode(r), ME));
        }
    }

    @Test
    void aGunDrawnAsItIsIsWrittenAsSuchAndOnlyForAGun() {
        JsonObject o = json(RecordCodec.encode(full().withGun("tacz:m4a1", UnlockRecord.Plain.PLAIN)));
        assertEquals(JsonParser.parseString("{\"plain\": true}"), o.getAsJsonObject("guns").get("tacz:m4a1"));
        assertThrows(IllegalArgumentException.class, () -> full().withType("rifle", UnlockRecord.Plain.PLAIN));
        assertThrows(IllegalArgumentException.class, () -> full().withFallback(UnlockRecord.Plain.PLAIN));
        assertEquals(full(), full().withGun("tacz:m4a1", UnlockRecord.Plain.PLAIN).withGun("tacz:m4a1", null));
        // a look taken away leaves it
        assertEquals(UnlockRecord.Plain.PLAIN,
                full().withGun("tacz:m4a1", UnlockRecord.Plain.PLAIN).lock("gold").guns().get("tacz:m4a1"));
        for (String wrong : List.of("{\"plain\": false}", "{\"plain\": \"true\"}", "{\"plain\": 1}",
                "{\"plain\": true, \"look\": \"gold\"}", "{}")) {
            JsonObject b = json(RecordCodec.encode(full()));
            b.getAsJsonObject("guns").add("tacz:m4a1", JsonParser.parseString(wrong));
            assertThrows(IllegalArgumentException.class, () -> decode(b), wrong);
        }
    }

    @Test
    void zeroBalancesAndPityAreLeftOutButABatchZeroIsKept() {
        UnlockRecord r = full().withBalance("pigment", 0).withPity("metal", 0);
        assertEquals(Map.of("credits", 1250L), r.balances());
        assertEquals(Map.of("plain", 41), r.pity());
        assertEquals(0L, r.batches().get("gd656"));
    }

    @Test
    void someoneElsesFileOrALaterVersionIsRefused() {
        byte[] bytes = RecordCodec.encode(full());
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> RecordCodec.decode(bytes, UUID.randomUUID())).getMessage().contains("not "));
        JsonObject later = json(bytes);
        later.addProperty("v", RecordCodec.VERSION + 1);
        RecordCodec.Newer newer = assertThrows(RecordCodec.Newer.class, () -> decode(later));
        assertEquals(RecordCodec.VERSION + 1, newer.version);
    }

    @Test
    void whatAnAdminMightBreakIsRefusedSayingWhat() {
        Map<String, String> breaks = Map.ofEntries(
                Map.entry("balances", "{\"credits\": -5}"),
                Map.entry("pity", "{\"plain\": 1.5}"),
                Map.entry("prices", "12"),
                Map.entry("unlocked", "[\"gold\", \"gold\"]"),
                Map.entry("favorites", "[5]"),
                Map.entry("guns", "{\"ak47\": {\"look\": \"gold\"}}"),
                Map.entry("types", "{\"rifle\": {\"random\": \"all\"}}"),
                Map.entry("round", "-1"),
                Map.entry("name", "7"),
                Map.entry("stamp", "-3"),
                Map.entry("batches", "{\"x\": 1e999999999}"));
        breaks.forEach((key, value) -> {
            JsonObject o = json(RecordCodec.encode(full()));
            o.add(key, JsonParser.parseString(value));
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> decode(o), key);
            assertTrue(!(e instanceof RecordCodec.Newer), key);
        });
        JsonObject missing = json(RecordCodec.encode(full()));
        missing.remove("unlocked");
        for (String layer : List.of("types", "default")) {
            JsonObject o = json(RecordCodec.encode(full()));
            o.add(layer, JsonParser.parseString(layer.equals("types") ? "{\"rifle\": {\"plain\": true}}"
                    : "{\"plain\": true}"));
            assertThrows(IllegalArgumentException.class, () -> decode(o), layer);
        }
        assertThrows(IllegalArgumentException.class, () -> decode(missing));
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode("{} trailing".getBytes(), ME));
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode(new byte[0], ME));
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode("[1]".getBytes(), ME));
    }

    @Test
    void randomBytesNeverGiveAnythingButARecordOrAReason() {
        Random random = new Random(1);
        byte[] good = RecordCodec.encode(full());
        for (int i = 0; i < 20_000; i++) {
            byte[] b = good.clone();
            for (int k = 1 + random.nextInt(4); k > 0; k--) {
                b[random.nextInt(b.length)] = (byte) random.nextInt(256);
            }
            try {
                UnlockRecord r = RecordCodec.decode(b, ME);
                assertEquals(r, RecordCodec.decode(RecordCodec.encode(r), ME));
            } catch (IllegalArgumentException expected) {
                // a reason, as it should be
            }
        }
    }

    @Test
    void theRecordRefusesWhatCouldNotBeWritten() {
        UnlockRecord r = UnlockRecord.empty(ME);
        assertThrows(IllegalArgumentException.class, () -> r.withBalance("credits", -1));
        assertThrows(IllegalArgumentException.class, () -> r.withBalance("credits", UnlockRecord.MOST + 1));
        assertThrows(IllegalArgumentException.class, () -> r.unlock("Gold"));
        assertThrows(IllegalArgumentException.class, () -> r.withGun("ak47", UnlockRecord.Random.FAVORITES));
        assertEquals("", r.withName("a name with spaces").name());
        assertEquals(".Bedrock_Steve", r.withName(".Bedrock_Steve").name());
        assertThrows(IllegalArgumentException.class, () -> r.withFavorites(List.of("gold")));
        assertThrows(IllegalArgumentException.class, () -> r.withFallback(new UnlockRecord.Look("gold")));
        UnlockRecord many = r;
        for (int i = 0; i < UnlockRecord.MAX_FAVORITES; i++) {
            many = many.unlock("f" + i).withFavorites(append(many.favorites(), "f" + i));
        }
        UnlockRecord full = many;
        assertThrows(IllegalArgumentException.class, () -> full.unlock("one_more")
                .withFavorites(append(full.favorites(), "one_more")));
        UnlockRecord once = r.unlock("gold");
        assertSame(once, once.unlock("gold"));
    }

    @Test
    void lockingTakesTheLookOutOfFavouritesAndChoices() {
        UnlockRecord r = full().lock("amethyst");
        assertEquals(Set.of("gold", "custom_stripes"), r.unlocked());
        assertEquals(List.of("gold"), r.favorites());
        assertEquals(Map.of("otherpack:guns/m9", UnlockRecord.Random.UNLOCKED), r.guns());
        assertEquals(new UnlockRecord.Look("gold"), r.fallback());
        assertEquals(null, r.lock("gold").fallback());
    }

    @Test
    void aFileKeepsItsStampAndAnUnkeepableNameIsDropped() {
        RecordCodec.Stamped st = RecordCodec.decodeStamped(RecordCodec.encode(full(), 42), ME);
        assertEquals(42, st.stamp());
        assertEquals(full(), st.record());
        JsonObject o = json(RecordCodec.encode(full()));
        o.addProperty("name", "a name with spaces");
        assertEquals("", decode(o).name());
    }

    @Test
    void messagesCarryNoLongOrUnprintableText() {
        JsonObject o = json(RecordCodec.encode(full()));
        JsonObject guns = new JsonObject();
        guns.add("x".repeat(5000) + "\n[Server] fake", new JsonObject());
        o.add("guns", guns);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> decode(o));
        assertTrue(e.getMessage().length() < 300, e.getMessage());
        assertFalse(e.getMessage().contains("\n"), e.getMessage());
        String comment = "{\"v\":1 /* hi */}";
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode(comment.getBytes(), ME));
    }

    private static List<String> append(List<String> list, String one) {
        List<String> out = new java.util.ArrayList<>(list);
        out.add(one);
        return out;
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static UnlockRecord decode(JsonObject o) {
        return RecordCodec.decode(o.toString().getBytes(StandardCharsets.UTF_8), ME);
    }
}
