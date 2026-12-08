package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An item inside a gun, as a finish's file says it and as a server sends it. */
class InsideTest {
    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void anItemMayLieLeanedAndFloat() {
        Inside in = Inside.parse(json("{\"item\": \"minecraft:amethyst_shard\", \"at\": [0, 8.5, -8], "
                + "\"tilt\": -45, \"roll\": 90, \"bob\": [0.25, 4], \"sway\": [10, -8]}"));
        assertEquals(new Inside.Drift(-45, 90, 0.25, 4, 10, -8), in.drift());
        // up, back, down, back, in four seconds
        assertEquals(0, in.drift().lifted(0), 1e-9);
        assertEquals(0.25, in.drift().lifted(1000), 1e-9);
        assertEquals(-0.25, in.drift().lifted(3000), 1e-9);
        // its ends go round: ten degrees off all the while, the other way round for the negative pace
        assertEquals(10, in.drift().swayed(0)[0], 1e-4);
        assertEquals(-10, in.drift().swayed(2000)[1], 1e-4);
        float[] at = in.drift().swayed(1234);
        assertEquals(10, Math.hypot(at[0], at[1]), 1e-4);
        // none of either, whatever its pace, is none; and nothing said is none
        assertEquals(Inside.Drift.NONE, Inside.parse(json("{\"item\": \"minecraft:diamond\", \"at\": [1, 2, 3], "
                + "\"bob\": [0, 3], \"sway\": [0, 0]}")).drift());
        assertEquals(Inside.Drift.NONE, Inside.parse(json("{\"item\": \"minecraft:diamond\", \"at\": [1, 2, 3]}"))
                .drift());
        assertEquals(0, Inside.Drift.NONE.lifted(777));
        for (String bad : new String[]{"\"tilt\": 400", "\"roll\": -361", "\"bob\": 1", "\"bob\": [1]", "\"bob\": [9, 3]",
                "\"bob\": [1, 0.1]", "\"bob\": [-1, 3]", "\"sway\": [60, 3]", "\"sway\": [5, 0]",
                "\"sway\": [5, 1e9]"}) {
            assertThrows(RuntimeException.class, () -> Inside.parse(json("{\"item\": \"minecraft:diamond\", "
                    + "\"at\": [1, 2, 3], " + bad + "}")), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> new Inside.Drift(Double.NaN, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Inside.Drift(0, Double.NaN, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Inside.Drift(0, 0, Double.NaN, 3, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Inside.Drift(0, 0, 0, 0, 5, Double.NaN));
    }

    @Test
    void readsWhatTheFileSays() {
        Inside in = Inside.parse(json("{\"item\": \"minecraft:amethyst_shard\", \"at\": [0, 8.5, -8], \"size\": 2.5,"
                + " \"spin\": 6, \"bone\": \"handguard\"}"));
        assertEquals(new Inside("minecraft:amethyst_shard", 0, 8.5, -8, 2.5, 0, 6, "handguard"), in);
    }

    @Test
    void anItemInARoundsPlaceSaysHowItSitsThere() {
        Inside in = Inside.parse(json("{\"item\": \"minecraft:emerald\", \"at\": [0, 9.8, -0.7], \"bone\": \"round\","
                + " \"seated\": {\"bone\": \"body\", \"twist\": 90}}"));
        assertEquals(new Inside.Seated("body", 90), in.seated());
        assertEquals(0, Inside.parse(json("{\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"round\","
                + " \"seated\": {\"bone\": \"body\"}}")).seated().twist());
        assertNull(Inside.parse(json("{\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0]}")).seated());
        for (String bad : new String[]{"\"seated\": \"body\"", "\"seated\": {\"twist\": 90}",
                "\"seated\": {\"bone\": \"body\", \"twist\": 181}", "\"seated\": {\"bone\": \"no such bone!\"}",
                "\"seated\": {\"bone\": \"body\", \"turn\": 90}", "\"seated\": {\"bone\": \"round\"}",
                "\"seated\": {\"bone\": \"body\", \"twist\": \"a quarter\"}"}) {
            assertThrows(RuntimeException.class, () -> Inside.parse(json("{\"item\": \"minecraft:emerald\", "
                    + "\"at\": [0, 0, 0], \"bone\": \"round\", " + bad + "}")), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> new Inside.Seated("body", Double.NaN));
    }

    @Test
    void whatIsLeftOutIsTheUsual() {
        Inside in = Inside.parse(json("{\"item\": \"minecraft:diamond\", \"at\": [1, 2, 3]}"));
        assertEquals(Inside.DEFAULT_SIZE, in.size());
        assertEquals(0, in.spin());
        assertEquals(Inside.ROOT, in.bone());
    }

    @Test
    void refusesWhatIsNoItemNoPlaceOrOutOfRange() {
        for (String bad : new String[]{
                "{\"at\": [0, 0, 0]}",
                "{\"item\": \"minecraft:diamond\"}",
                "{\"item\": \"Diamond\", \"at\": [0, 0, 0]}",
                "{\"item\": \"minecraft:diamond{a:1}\", \"at\": [0, 0, 0]}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0]}",
                "{\"item\": \"minecraft:diamond\", \"at\": 3}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 1e9, 0]}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0, 0], \"size\": 0}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0, 0], \"size\": 17}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0, 0], \"spin\": 0.1}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0, 0], \"spin\": -1e9}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0, 0], \"bone\": \"\"}",
                "{\"item\": \"minecraft:diamond\", \"at\": [0, 0, 0], \"bone\": \"a/b\"}"}) {
            assertThrows(RuntimeException.class, () -> Inside.parse(json(bad)), bad);
        }
        assertThrows(IllegalArgumentException.class,
                () -> new Inside("minecraft:diamond", Double.NaN, 0, 0, 2, 0, 0, "root"), "not a number is no place");
        assertThrows(IllegalArgumentException.class,
                () -> new Inside("minecraft:diamond", 0, 0, 0, Double.NaN, 0, 0, "root"));
        assertThrows(IllegalArgumentException.class,
                () -> new Inside("minecraft:diamond", 0, 0, 0, 2, 0, Double.NaN, "root"));
        assertThrows(IllegalArgumentException.class,
                () -> new Inside("a:" + "b".repeat(200), 0, 0, 0, 2, 0, 0, "root"), "an id longer than any item's");
    }

    @Test
    void turnsOnceInItsTimeAndTheOtherWayWhenNegative() {
        Inside still = new Inside("minecraft:diamond", 0, 0, 0, 2, 0, 0, "root");
        assertEquals(0, still.turned(123_456));
        Inside slow = new Inside("minecraft:diamond", 0, 0, 0, 2, 0, 4, "root");
        assertEquals(0, slow.turned(0));
        assertEquals(90, slow.turned(1000), 1e-3);
        assertEquals(90, slow.turned(5000), 1e-3, "and round again");
        Inside turned = new Inside("minecraft:diamond", 0, 0, 0, 2, 30, 0, "root");
        assertEquals(30, turned.turned(123_456), "one that keeps still stays as it was turned");
        Inside both = new Inside("minecraft:diamond", 0, 0, 0, 2, 30, 4, "root");
        assertEquals(120, both.turned(1000), 1e-3, "one that spins starts from there");
        assertThrows(IllegalArgumentException.class,
                () -> new Inside("minecraft:diamond", 0, 0, 0, 2, 720, 0, "root"));
        Inside back = new Inside("minecraft:diamond", 0, 0, 0, 2, 0, -4, "root");
        assertEquals(270, back.turned(1000), 1e-3);
        assertTrue(slow.turned(Long.MAX_VALUE) >= 0 && slow.turned(Long.MAX_VALUE) < 360);
    }
}
