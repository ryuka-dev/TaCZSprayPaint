package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code "tiles"} of a {@code finish.json}: what it may say, and what is refused, in words for its writer. */
class TilingTest {
    private static final String LAVA = "{\"marks\": \"lava.png\", \"texture\": \"minecraft:block/lava_still\"";

    private static List<Tiling.Written> parse(String tiles) {
        return Tiling.parseAll(JsonParser.parseString(tiles), CustomFinish.RESERVED);
    }

    private static Tiling.Written one(String tile) {
        List<Tiling.Written> all = parse("[" + tile + "]");
        assertEquals(1, all.size());
        return all.get(0);
    }

    private static String refused(String tiles) {
        return assertThrows(IllegalArgumentException.class, () -> parse(tiles), tiles).getMessage();
    }

    @Test
    void aTextureOfTheGamesIsAsLargeAsOnABlockAndPlaysAsTheGameHasIt() {
        Tiling.Written w = one(LAVA + "}");
        assertTrue(w.game());
        assertNull(w.animation());
        assertNull(w.colours());
        Tiling t = w.read(null, 1);
        assertEquals(Tiling.GAME_QUARTERS, t.quarters());
        assertEquals("2", t.scale());
        assertEquals(2, t.step(1));
        assertEquals(8, t.step(4));
        assertEquals("minecraft:textures/block/lava_still.png", Tiling.resource(t.texture()));
    }

    @Test
    void aTextureWrittenAsItsFileIsTakenAsItsName() {
        assertEquals("minecraft:block/lava_still",
                one("{\"marks\": \"lava.png\", \"texture\": \"minecraft:textures/block/lava_still.png\"}").texture());
        assertEquals("mymod:fluid/goo", one("{\"marks\": \"lava.png\", \"texture\": \"mymod:textures/fluid/goo.png\"}")
                .texture());
        // or as its name with .png after it
        assertEquals("minecraft:block/lava_still",
                one("{\"marks\": \"lava.png\", \"texture\": \"minecraft:block/lava_still.png\"}").texture());
    }

    @Test
    void aTexturesPathHasNoEmptyPartAndNoWayUp() {
        for (String bad : List.of("minecraft:../lava", "minecraft:block/../lava", "minecraft:block//lava",
                "minecraft:/block/lava", "minecraft:block/lava/", "minecraft:block/..", "minecraft:", ":block/lava")) {
            assertTrue(!Tiling.isGame(bad), bad);
            refused("[{\"marks\": \"lava.png\", \"texture\": \"" + bad + "\"}]");
            assertThrows(IllegalArgumentException.class, () -> new Tiling("a.png", bad, null, null, 8), bad);
        }
        assertTrue(Tiling.isGame("minecraft:block/lava_still"));
        assertTrue(Tiling.isGame("my-mod.x:a.b/c_d"));
    }

    @Test
    void aTextureThatIsNeitherIsExplained() {
        String why = refused("[{\"marks\": \"lava.png\", \"texture\": \"lava_still\"}]");
        assertTrue(why.contains("minecraft:block/lava_still"), why);
        assertTrue(refused("[{\"marks\": \"lava.png\", \"texture\": \"Minecraft:Block/Lava\"}]").contains("lower-case"));
        assertTrue(refused("[{\"marks\": \"lava.png\", \"texture\": \"minecraft:" + "a".repeat(130) + "\"}]")
                .contains("not a texture's name"));
    }

    @Test
    void theListAndEachItemAreWhatTheyMayBe() {
        refused("{}");
        refused("[" + String.join(", ", List.of(LAVA + "}", "{\"marks\": \"a.png\", \"texture\": \"x:a\"}",
                "{\"marks\": \"b.png\", \"texture\": \"x:b\"}", "{\"marks\": \"c.png\", \"texture\": \"x:c\"}",
                "{\"marks\": \"d.png\", \"texture\": \"x:d\"}")) + "]");
        assertEquals(4, parse("[" + String.join(", ", List.of(LAVA + "}", "{\"marks\": \"a.png\", \"texture\": "
                + "\"x:a\"}", "{\"marks\": \"b.png\", \"texture\": \"x:b\"}", "{\"marks\": \"c.png\", \"texture\": "
                + "\"x:c\"}")) + "]").size());
        refused("[\"lava.png\"]");
        refused("[{\"marks\": \"lava.png\"}]");
        refused("[{\"texture\": \"minecraft:block/lava_still\"}]");
        assertTrue(refused("[{\"marks\": \"Lava.PNG\", \"texture\": \"x:a\"}]").contains("lower-case"));
        assertTrue(refused("[{\"marks\": \"lava.jpg\", \"texture\": \"x:a\"}]").contains("like lava.png"));
        assertTrue(refused("[{\"marks\": \"wear.png\", \"texture\": \"x:a\"}]").contains("something else"));
        assertTrue(refused("[{\"marks\": \"lava.png\", \"texture\": \"glass.png\"}]").contains("something else"));
        assertTrue(refused("[" + LAVA + "}, {\"marks\": \"lava.png\", \"texture\": \"x:a\"}]")
                .contains("another tile"));
        assertTrue(refused("[" + LAVA + "}, {\"marks\": \"b.png\", \"texture\": \"lava.png\"}]")
                .contains("marks and of frames"));
    }

    @Test
    void coloursRunDarkToLight() {
        assertArrayEquals(new int[]{0x103010, 0x80FF80},
                one(LAVA + ", \"colours\": [\"#103010\", \"#80ff80\"]}").colours());
        refused("[" + LAVA + ", \"colours\": [\"#103010\"]}]");
        refused("[" + LAVA + ", \"colours\": [" + "\"#000000\", ".repeat(16) + "\"#000000\"]}]");
        assertEquals(16, one(LAVA + ", \"colours\": [" + "\"#000000\", ".repeat(15) + "\"#000000\"]}").colours()
                .length);
        assertTrue(refused("[" + LAVA + ", \"colours\": [\"#10301\", \"#80FF80\"]}]").contains("#3E816B"));
        refused("[" + LAVA + ", \"colours\": \"#103010\"}]");
        assertEquals(0x103010, Tiling.colourAt(new int[]{0x103010, 0x80FF80}, -1));
        assertEquals(0x80FF80, Tiling.colourAt(new int[]{0x103010, 0x80FF80}, 2));
        assertEquals(0x808080, Tiling.colourAt(new int[]{0x000000, 0x808080, 0xFFFFFF}, 0.5));
    }

    @Test
    void aScaleIsOneOfAFewAndComesToWholePixels() {
        assertEquals(1, one(LAVA + ", \"scale\": 0.25}").quarters());
        assertEquals(2, one(LAVA + ", \"scale\": 0.5}").quarters());
        assertEquals(12, one(LAVA + ", \"scale\": 3}").quarters());
        assertEquals(16, one(LAVA + ", \"scale\": 4}").quarters());
        for (String bad : List.of("0", "0.75", "5", "1.5", "-1", "\"big\"")) {
            assertThrows(RuntimeException.class, () -> parse("[" + LAVA + ", \"scale\": " + bad + "}]"), bad);
        }
        Tiling.Written quarter = one(LAVA + ", \"scale\": 0.25}");
        // a quarter of one of the gun's texture's pixels is one of a painting four times as large
        assertEquals(1, quarter.read(null, 4).step(4));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> quarter.read(null, 2));
        assertTrue(e.getMessage().contains("0.5, 1, 2, 3 or 4"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> one(LAVA + ", \"scale\": 0.5}").read(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new Tiling("a.png", "x:a", null, null, 3));
    }

    @Test
    void interpolateIsTrueOrFalseAndAnythingElseIsRefused() {
        String with = "{\"marks\": \"a.png\", \"texture\": \"flow.png\", \"animation\": {\"interpolate\": %s}}";
        assertTrue(one(with.formatted("true")).animation().interpolate());
        assertTrue(one(with.formatted("\"true\"")).animation().interpolate());
        assertFalse(one(with.formatted("false")).animation().interpolate());
        for (String other : List.of("\"yes\"", "1", "null", "[]")) {
            String said = refused("[" + with.formatted(other) + "]");
            assertTrue(said.endsWith("\"interpolate\" is true or false, not " + other), said);
        }
    }

    @Test
    void aPictureOfItsOwnPlaysAsItsAnimationSays() {
        Tiling.Written still = one("{\"marks\": \"a.png\", \"texture\": \"flow.png\"}");
        assertEquals(Tiling.Animation.STILL, still.animation());
        Tiling.Written w = one("{\"marks\": \"a.png\", \"texture\": \"flow.png\", \"animation\": {\"frametime\": 4, "
                + "\"interpolate\": true, \"frames\": [2, {\"index\": 0, \"time\": 9}, {\"index\": 1}], "
                + "\"width\": 8, \"height\": 4}}");
        Tiling.Animation a = w.animation();
        assertEquals(4, a.frameTime());
        assertTrue(a.interpolate());
        assertArrayEquals(new int[]{2, 0, 1}, a.order());
        assertArrayEquals(new int[]{4, 9, 4}, a.ticks());
        assertArrayEquals(new int[]{8, 4}, a.frameSize(16, 16));
        assertEquals(1, one("{\"marks\": \"a.png\", \"texture\": \"flow.png\", \"animation\": {}}").animation()
                .frameTime());
        for (String bad : List.of("{\"frametime\": 0}", "{\"frametime\": 601}", "{\"frametime\": 1.5}",
                "{\"frames\": [64]}", "{\"frames\": [-1]}", "{\"frames\": [{\"time\": 2}]}",
                "{\"frames\": [{\"index\": 0, \"time\": 0}]}", "{\"frames\": [{\"index\": 0, \"time\": 601}]}",
                "{\"frames\": 3}", "{\"width\": 65}", "{\"height\": 0}", "[]")) {
            assertThrows(RuntimeException.class, () -> parse("[{\"marks\": \"a.png\", \"texture\": \"flow.png\", "
                    + "\"animation\": " + bad + "}]"), bad);
        }
        String many = "[" + "0, ".repeat(128) + "0]";
        refused("[{\"marks\": \"a.png\", \"texture\": \"flow.png\", \"animation\": {\"frames\": " + many + "}}]");
        // the whole of a .mcmeta pasted in is said as such
        String nested = refused("[{\"marks\": \"a.png\", \"texture\": \"flow.png\", \"animation\": "
                + "{\"animation\": {\"frametime\": 2}}}]");
        assertTrue(nested.contains("paste only what is inside"), nested);
        // two tiles may take one picture, played the one way
        assertEquals(2, parse("[{\"marks\": \"a.png\", \"texture\": \"flow.png\", \"animation\": {}}, "
                + "{\"marks\": \"b.png\", \"texture\": \"flow.png\", \"animation\": {}, \"colours\": "
                + "[\"#000000\", \"#FFFFFF\"]}]").size());
        assertTrue(refused("[{\"marks\": \"a.png\", \"texture\": \"flow.png\"}, {\"marks\": \"b.png\", "
                + "\"texture\": \"flow.png\", \"animation\": {\"frametime\": 2}}]").contains("the same"));
        // beside a texture of the game's it is no part of the tile: the game's own .mcmeta says how it plays
        assertNull(one(LAVA + ", \"animation\": {\"frametime\": 4}}").animation());
    }

    @Test
    void aFrameIsAsTheGameWorksItOut() {
        // without "animation" the whole picture is one frame, which does not move
        assertArrayEquals(new int[]{16, 320}, Tiling.Animation.STILL.frameSize(16, 320));
        assertArrayEquals(new int[]{64, 16}, Tiling.Animation.STILL.frameSize(64, 16));
        Tiling.Strip whole = Tiling.Animation.STILL.strip(new int[32 * 16], 32, 16);
        assertEquals(1, whole.count());
        assertEquals(32, whole.width());
        assertEquals(16, whole.height());
        // with it, and no size said, frames as wide as the picture, one under another
        Tiling.Animation plain = new Tiling.Animation(1, false, new int[0], new int[0], 0, 0);
        assertArrayEquals(new int[]{16, 16}, plain.frameSize(16, 320));
        assertEquals(20, plain.strip(new int[16 * 320], 16, 320).count());
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> plain.strip(new int[16 * 24], 16, 24));
        assertTrue(e.getMessage().contains("its height is a whole number of times 16"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> plain.strip(new int[64 * 16], 64, 16),
                "wider than tall: no whole frame");
        assertArrayEquals(new int[]{8, 32}, new Tiling.Animation(1, false, new int[0], new int[0], 8, 0)
                .frameSize(16, 32));
        assertArrayEquals(new int[]{16, 8}, new Tiling.Animation(1, false, new int[0], new int[0], 0, 8)
                .frameSize(16, 32));
        // frames left to right, then top to bottom
        int[] argb = new int[8 * 8];
        argb[0] = 1;
        argb[4] = 2;
        argb[4 * 8] = 3;
        argb[4 * 8 + 4] = 4;
        Tiling.Strip strip = new Tiling.Animation(1, false, new int[0], new int[0], 4, 4).strip(argb, 8, 8);
        assertEquals(4, strip.count());
        int[] back = strip.argb();
        assertEquals(1, back[0]);
        assertEquals(2, back[16]);
        assertEquals(3, back[32]);
        assertEquals(4, back[48]);
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Animation(1, false, new int[0], new int[0], 3,
                0).strip(argb, 8, 8), "frames that do not fill it");
        // the order names a frame the picture has
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Animation(1, false, new int[]{4}, new int[]{1},
                4, 4).strip(argb, 8, 8));
    }

    @Test
    void aStripIsAsLargeAsATileMayHave() {
        int[] none = new int[0];
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(65, 1, 1, 1, false, none, none, 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(0, 1, 1, 1, false, none, none, 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 65, 1, false, none, none, 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(64, 64, 17, 1, false, none, none, 10,
                null), "more pixels than a tile's frames may have");
        new Tiling.Strip(64, 64, 16, 1, false, none, none, 10, null);
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 1, 0, false, none, none, 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 2, 1, false, new int[]{2},
                new int[]{1}, 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 2, 1, false, new int[]{1},
                new int[]{601}, 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 1, 1, false, new int[129],
                new int[129], 10, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 1, 1, false, none, none,
                Tiling.Strip.MAX_PACKED + 1, null));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Strip(1, 1, 1, 1, false, none, none, 10,
                new byte[9]), "the bytes are as many as it says");
    }

    @Test
    void framesUnpackToExactlyWhatTheySay() {
        Tiling.Strip strip = Tiling.Strip.of(2, 2, 2, 1, false, new int[0], new int[0], new int[]{1, 2, 3, 4, 5, 6, 7,
                8});
        assertArrayEquals(new int[]{1, 2, 3, 4, 5, 6, 7, 8}, strip.argb());
        // the same bytes said to be one frame: more than that unpacks, and it is refused
        Tiling.Strip fewer = new Tiling.Strip(2, 2, 1, 1, false, new int[0], new int[0], strip.size(), strip.packed());
        assertThrows(IllegalArgumentException.class, fewer::argb);
        Tiling.Strip more = new Tiling.Strip(2, 2, 3, 1, false, new int[0], new int[0], strip.size(), strip.packed());
        assertThrows(IllegalArgumentException.class, more::argb);
        assertThrows(IllegalArgumentException.class, strip.withPacked(null)::argb, "not come yet");
    }

    @Test
    void aFoldersFramesGoWithTheTilesThatNameThem() {
        List<Tiling.Written> written = parse("[" + LAVA + "}, {\"marks\": \"a.png\", \"texture\": \"flow.png\"}]");
        Tiling.Strip strip = Tiling.Strip.of(2, 2, 1, 1, false, new int[0], new int[0], new int[4]);
        List<Tiling> read = new Tiling.Folder(2, java.util.Arrays.asList(null, strip)).read(written);
        assertNull(read.get(0).strip());
        assertEquals(strip, read.get(1).strip());
        assertEquals(2, read.get(1).quarters(), "pixel for pixel with a painting twice the texture");
        assertThrows(Tiling.Unread.class, () -> new Tiling.Folder(2, java.util.Arrays.asList(null, null))
                .read(written));
        assertThrows(IllegalArgumentException.class, () -> new Tiling.Folder(3, List.of()));
    }

    @Test
    void reservedNamesAreTheFoldersOwn() {
        Set<String> reserved = CustomFinish.RESERVED;
        for (String name : List.of("paint.png", "lit.png", "wear.png", "glass.png", "far.png", "far_wear.png",
                "icon.png", "pattern.png")) {
            assertTrue(reserved.contains(name), name);
        }
        JsonElement fine = JsonParser.parseString("[{\"marks\": \"paint.png\", \"texture\": \"x:a\"}]");
        assertEquals(1, Tiling.parseAll(fine, Set.of()).size(), "only the names it is given are refused");
    }
}
