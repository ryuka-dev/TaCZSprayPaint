package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** {@link LayoutKey}: what a picture's place on the texture depends on, and nothing else. */
class LayoutKeyTest {
    private static String model(String bone, String origin, String northUv, String extra) {
        return """
                {"format_version": "1.12.0", "minecraft:geometry": [{
                  "description": {"identifier": "geometry.x", "texture_width": 64, "texture_height": 32},
                  "bones": [{"name": "%s", "pivot": [0, 0, 0], "cubes": [
                    {"origin": %s, "size": [2, 3, 4], "uv": {
                      "north": {"uv": %s, "uv_size": [2, 3]},
                      "east": {"uv": [10, 0], "uv_size": [4, 3]},
                      "up": {"uv": [20, 0], "uv_size": [0, 4]}%s}}]}]}]}
                """.formatted(bone, origin, northUv, extra);
    }

    private static String key(String model, int w, int h) {
        LayoutKey.Keys keys = LayoutKey.ofFiles(model.getBytes(StandardCharsets.UTF_8), w, h, null, 0, 0);
        assertNull(keys.far(), "no far model, no far key");
        return keys.near();
    }

    @Test
    void onlyWhereFacesAreOnTheTexture() {
        String base = key(model("body", "[0, 0, 0]", "[0, 0]", ""), 64, 32);
        assertEquals(base, key(model("renamed", "[0, 0, 0]", "[0, 0]", ""), 64, 32), "bone names");
        assertEquals(base, key(model("body", "[5, -2, 1.5]", "[0, 0]", ""), 64, 32), "where the cube is");
        assertEquals(base, key(model("body", "[0, 0, 0]", "[0.0, 0]", ""), 64, 32), "how a number is written");
        assertEquals(base, key(model("body", "[0, 0, 0]", "[0, 0]", ", \"down\": null"), 64, 32), "a face of nothing");
        assertNotEquals(base, key(model("body", "[0, 0, 0]", "[1, 0]", ""), 64, 32), "a face moved on the texture");
        assertNotEquals(base, key(model("body", "[0, 0, 0]", "[0, 0]",
                ", \"south\": {\"uv\": [30, 0], \"uv_size\": [2, 3]}"), 64, 32), "a face more");
        assertNotEquals(base, key(model("body", "[0, 0, 0]", "[0, 0]", ""), 128, 64), "a larger texture");
    }

    @Test
    void theFarModelHasAKeyOfItsOwn() {
        byte[] near = model("body", "[0, 0, 0]", "[0, 0]", "").getBytes(StandardCharsets.UTF_8);
        byte[] far = model("lod", "[0, 0, 0]", "[4, 4]", "").getBytes(StandardCharsets.UTF_8);
        LayoutKey.Keys none = LayoutKey.ofFiles(near, 64, 32, null, 0, 0);
        LayoutKey.Keys with = LayoutKey.ofFiles(near, 64, 32, far, 32, 16);
        assertNull(none.far());
        assertNotNull(with.far());
        assertEquals(none.near(), with.near(), "the near key knows nothing of the far model");
        assertNotEquals(with.far(), LayoutKey.ofFiles(near, 64, 32, far, 64, 32).far(), "a larger far texture");
        assertEquals(with, LayoutKey.ofFiles(near, 64, 32, far, 32, 16));
        // the near and far digests are of their own kind: one model as both gives two digests
        LayoutKey.Keys same = LayoutKey.ofFiles(near, 64, 32, near, 64, 32);
        assertNotEquals(same.near(), same.far());
    }

    /** Each key changes with its own model alone. */
    @Test
    void nearAndFarAreApart() {
        byte[] near = model("body", "[0, 0, 0]", "[0, 0]", "").getBytes(StandardCharsets.UTF_8);
        byte[] nearMoved = model("body", "[0, 0, 0]", "[1, 0]", "").getBytes(StandardCharsets.UTF_8);
        byte[] far = model("lod", "[0, 0, 0]", "[4, 4]", "").getBytes(StandardCharsets.UTF_8);
        byte[] farMoved = model("lod", "[0, 0, 0]", "[5, 4]", "").getBytes(StandardCharsets.UTF_8);
        LayoutKey.Keys base = LayoutKey.ofFiles(near, 64, 32, far, 32, 16);
        LayoutKey.Keys nearChanged = LayoutKey.ofFiles(nearMoved, 64, 32, far, 32, 16);
        LayoutKey.Keys farChanged = LayoutKey.ofFiles(near, 64, 32, farMoved, 32, 16);
        assertNotEquals(base.near(), nearChanged.near());
        assertEquals(base.far(), nearChanged.far(), "the far key does not see the near model");
        assertEquals(base.near(), farChanged.near(), "the near key does not see the far model");
        assertNotEquals(base.far(), farChanged.far());
        assertEquals(base.near(), LayoutKey.ofFiles(near, 64, 32, far, 64, 32).near(),
                "a far texture's size is the far key's");
    }

    /** What the generator never reads is no reason to refuse a gun: a texture height TaCZ takes as text is kept. */
    @Test
    void aHeightWrittenAsTextIsNoFailure() {
        String asNumber = model("body", "[0, 0, 0]", "[0, 0]", "");
        String asText = asNumber.replace("\"texture_height\": 32", "\"texture_height\": \"32\"");
        assertNotEquals(asNumber, asText);
        assertNotEquals(key(asNumber, 64, 32), key(asText, 64, 32));
        assertEquals(key(asText, 64, 32), key(asText, 64, 32));
        key(asNumber.replace("\"texture_height\": 32", "\"texture_height\": null"), 64, 32);
    }

    /** A far model in the older format the regions pass over is no far model here either. */
    @Test
    void aFarModelPassedOverIsNone() {
        byte[] near = model("body", "[0, 0, 0]", "[0, 0]", "").getBytes(StandardCharsets.UTF_8);
        byte[] older = "{\"minecraft:geometry\": {\"bones\": []}}".getBytes(StandardCharsets.UTF_8);
        assertEquals(LayoutKey.ofFiles(near, 64, 32, null, 0, 0), LayoutKey.ofFiles(near, 64, 32, older, 32, 16));
    }

    @Test
    void boxUvIsNoLayout() {
        String box = """
                {"minecraft:geometry": [{"description": {"texture_width": 16, "texture_height": 16},
                  "bones": [{"name": "b", "cubes": [{"origin": [0, 0, 0], "size": [1, 1, 1], "uv": [0, 0]}]}]}]}
                """;
        assertThrows(BadModelException.class, () -> key(box, 16, 16));
    }
}
