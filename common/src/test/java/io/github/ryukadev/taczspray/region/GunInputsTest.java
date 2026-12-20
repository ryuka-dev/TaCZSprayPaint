package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunInputsTest {
    private final Map<String, byte[]> pack = new HashMap<>();
    private final Map<String, byte[]> internal = new HashMap<>();
    private final GunInputs.Files files = new GunInputs.Files() {
        @Override
        public byte[] pack(String path, int maxBytes) {
            return limited(pack.get(path), path, maxBytes);
        }

        @Override
        public byte[] internalAnimation(String name, int maxBytes) {
            return limited(internal.get(name), name, maxBytes);
        }
    };

    /** As a reader that stops past the limit would give it: none, the file, or the refusal. */
    private static byte[] limited(byte[] bytes, String path, int maxBytes) {
        if (bytes != null && bytes.length > maxBytes) {
            throw GunInputs.Files.tooLong(path, maxBytes);
        }
        return bytes;
    }

    private void put(Map<String, byte[]> to, String path, String text) {
        to.put(path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] png(int w, int h, int clearX) {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                im.setRGB(x, y, x == clearX ? 0x00FFFFFF : 0x01000000);
            }
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(im, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final String MODEL = "{\"minecraft:geometry\": [{\"bones\": [{\"name\": \"root\"}]}]}";

    private void gun(String display) {
        put(pack, "display/guns/g_display.json", display);
        put(pack, "geo_models/gun/g.json", MODEL);
        pack.put("textures/gun/g.png", png(4, 2, 1));
    }

    @Test
    void readsWhatTheDisplayNames() {
        // loose JSON as TaCZ reads it: a byte order mark, comments, a trailing comma
        gun("\uFEFF{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", // the gun\n"
                + "\"animation\": \"tacz:g\", \"use_default_animation\": \"rifle\",}");
        put(pack, "animations/g.animation.json", "{\"animations\": {\"reload\": {\"bones\": {\"bolt\": {}, \"mag\": {}}},"
                + " \"idle\": {}}}");
        put(internal, "rifle_default.animation.json", "{\"animations\": {\"shoot\": {\"bones\": {\"root\": {}}}}}");
        GunInputs in = GunInputs.read("g", files);
        assertEquals(List.of("animations/g.animation.json", "internal:rifle_default.animation.json"),
                List.copyOf(in.animations().keySet()));
        assertEquals(Set.of("bolt", "mag", "root"), in.moving());
        assertEquals("root", ModelFaces.name(ModelFaces.bones(in.geometry()).get(0)));
        assertNull(in.farModel());
        TextureAlpha a = TextureAlpha.read(in.texture());
        assertEquals(4, a.width());
        assertEquals(2, a.height());
        assertTrue(a.at(0, 0));
        assertFalse(a.at(1, 1));
    }

    @Test
    void aFarModelOnlyWhole() {
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"lod\": {\"model\": \"tacz:gun/g_lod\","
                + " \"texture\": \"tacz:gun/g_lod\"}}");
        put(pack, "geo_models/gun/g_lod.json", MODEL);
        assertNull(GunInputs.read("g", files).farModel());   // no far texture
        pack.put("textures/gun/g_lod.png", png(2, 2, -1));
        GunInputs in = GunInputs.read("g", files);
        assertNotNull(in.farGeometry());
        assertNotNull(in.farTexture());
        assertEquals("tacz:textures/gun/g.png", in.textureName(), "where TaCZ binds the texture read");
        assertEquals("tacz:textures/gun/g_lod.png", in.farTextureName(), "and the far one");
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"lod\": {\"model\": \"tacz:gun/g_lod\"}}");
        assertNull(GunInputs.read("g", files).farModel());
        assertNull(GunInputs.read("g", files).farTextureName(), "no far texture where the generator reads none");
    }

    @Test
    void refused() {
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));   // no display
        gun("{\"model\": \"other:gun/g\", \"texture\": \"tacz:gun/g\"}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        gun("{\"model\": \"tacz:../g\", \"texture\": \"tacz:gun/g\"}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"animation\": \"tacz:missing\"}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"use_default_animation\": \"pistol\"}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        assertThrows(BadModelException.class, () -> TextureAlpha.read(new byte[]{1, 2, 3}));
    }

    /**
     * A far model the generator passed over is none: no model named, another namespace, no file, a file in an older
     * format (no {@code minecraft:geometry}), no texture. One that is there and broken is refused.
     */
    @Test
    void farModelsPassedOver() {
        String lod = "{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"lod\": ";
        pack.put("textures/gun/g_lod.png", png(2, 2, -1));
        gun(lod + "{\"texture\": \"tacz:gun/g_lod\"}}");
        assertNull(GunInputs.read("g", files).farModel());
        gun(lod + "{\"model\": \"other:gun/g_lod\", \"texture\": \"tacz:gun/g_lod\"}}");
        assertNull(GunInputs.read("g", files).farModel());
        gun(lod + "{\"model\": \"tacz:gun/g_lod\", \"texture\": \"tacz:gun/g_lod\"}}");
        assertNull(GunInputs.read("g", files).farModel());
        put(pack, "geo_models/gun/g_lod.json", "{\"format_version\": \"1.10.0\", \"geometry.g\": {}}");
        assertNull(GunInputs.read("g", files).farModel());
        put(pack, "geo_models/gun/g_lod.json", MODEL);
        assertNotNull(GunInputs.read("g", files).farModel());
        put(pack, "geo_models/gun/g_lod.json", "{not json");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        gun(lod + "null}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
    }

    @Test
    void refusedNames() {
        for (String model : new String[]{"tacz:gun\\\\g", "tacz:Gun/G", "tacz:gun//g", "tacz:./g", "tacz:", "tacz:a:b"}) {
            gun("{\"model\": \"" + model + "\", \"texture\": \"tacz:gun/g\"}");
            assertThrows(BadModelException.class, () -> GunInputs.read("g", files), model);
        }
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"use_default_animation\": \"smg\"}");
        put(internal, "smg_default.animation.json", "{}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
    }

    @Test
    void sizeLimitsAndEncoding() {
        // valid files, padded with spaces (or, for the texture, bytes after its end) to the limit and one past it
        String display = "{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"animation\": \"tacz:g\","
                + " \"lod\": {\"model\": \"tacz:gun/g_lod\", \"texture\": \"tacz:gun/g_lod\"}}";
        gun(display);
        put(pack, "animations/g.animation.json", "{\"animations\": {}}");
        put(pack, "geo_models/gun/g_lod.json", MODEL);
        pack.put("textures/gun/g_lod.png", png(2, 2, -1));
        assertNotNull(GunInputs.read("g", files).farModel());
        String[][] files = {{"display/guns/g_display.json", display}, {"geo_models/gun/g.json", MODEL},
                {"animations/g.animation.json", "{\"animations\": {}}"}, {"geo_models/gun/g_lod.json", MODEL}};
        int[] limits = {GunInputs.MAX_DISPLAY_BYTES, GunInputs.MAX_MODEL_BYTES, GunInputs.MAX_ANIMATION_BYTES,
                GunInputs.MAX_MODEL_BYTES};
        for (int i = 0; i < files.length; i++) {
            byte[] before = pack.get(files[i][0]);
            pack.put(files[i][0], padded(files[i][1].getBytes(StandardCharsets.UTF_8), limits[i]));
            assertNotNull(GunInputs.read("g", this.files).farModel(), files[i][0]);
            pack.put(files[i][0], padded(files[i][1].getBytes(StandardCharsets.UTF_8), limits[i] + 1));
            assertThrows(BadModelException.class, () -> GunInputs.read("g", this.files), files[i][0]);
            pack.put(files[i][0], before);
        }
        for (String texture : new String[]{"textures/gun/g.png", "textures/gun/g_lod.png"}) {
            byte[] before = pack.get(texture);
            pack.put(texture, padded(before, TextureAlpha.MAX_BYTES));
            assertEquals(4, TextureAlpha.read(GunInputs.read("g", this.files).texture()).width());
            pack.put(texture, padded(before, TextureAlpha.MAX_BYTES + 1));
            assertThrows(BadModelException.class, () -> GunInputs.read("g", this.files), texture);
            pack.put(texture, before);
        }
        // an internal animation too
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"use_default_animation\": \"rifle\"}");
        internal.put("rifle_default.animation.json", padded("{}".getBytes(StandardCharsets.UTF_8),
                GunInputs.MAX_ANIMATION_BYTES + 1));
        assertThrows(BadModelException.class, () -> GunInputs.read("g", this.files));
        // not UTF-8
        pack.put("display/guns/g_display.json", new byte[]{'{', (byte) 0xff, '}'});
        assertThrows(BadModelException.class, () -> GunInputs.read("g", this.files));
    }

    /** The bytes, then spaces (zeros past a PNG's end) to {@code length}. */
    private static byte[] padded(byte[] bytes, int length) {
        byte[] out = Arrays.copyOf(bytes, length);
        if (bytes[0] == '{') {
            Arrays.fill(out, bytes.length, length, (byte) ' ');
        }
        return out;
    }

    /** Nesting past the limit is refused before parsing, however deep; brackets in strings and comments not counted. */
    @Test
    void nesting() {
        String head = "{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"use_default_animation\": ";
        gun(head + "[".repeat(100_000) + "]".repeat(100_000) + "}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        int inside = GunInputs.MAX_JSON_DEPTH - 1;
        gun(head + "null, \"x\": " + "[".repeat(inside) + "]".repeat(inside) + "}");
        assertTrue(GunInputs.read("g", files).animations().isEmpty());
        gun(head + "null, \"x\": " + "[".repeat(inside + 1) + "]".repeat(inside + 1) + "}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        gun(head + "null, \"x\": \"" + "[".repeat(1000) + "\" /* " + "{".repeat(1000) + " */}");
        assertTrue(GunInputs.read("g", files).animations().isEmpty());
        // a lenient literal with a quote in it, which the scan takes for a string's start: counted on the tree
        String hidden = "[a\", " + "[".repeat(1000) + "]".repeat(1000) + ", \"b\"]";
        assertTrue(GunInputs.depth(hidden) <= GunInputs.MAX_JSON_DEPTH, "the scan alone misses it");
        assertNotNull(io.github.ryukadev.taczspray.StudioFiles.loose(hidden), "and the lenient reader takes it");
        gun(head + "null, \"x\": " + hidden + "}");
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        // a default animation that is no name: the message does not print it
        gun(head + "[[[[1]]]]}");
        BadModelException e = assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        assertFalse(e.getMessage().contains("[["), e.getMessage());
    }

    /** A gun's name is one part of a resource path: nothing that climbs out of the display folder. */
    @Test
    void gunNames() {
        for (String gun : new String[]{"../g", "a/b", "G", "", ".", "..", "g\\x"}) {
            assertThrows(BadModelException.class, () -> GunInputs.read(gun, files), gun);
        }
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\"}");
        assertNotNull(GunInputs.read("g", files));
    }

    /**
     * The far model's geometry as the generator took {@code geo["minecraft:geometry"][0]}: an object is passed over
     * (none), an empty list, null or a number fail at once, a string goes on and fails when read.
     */
    @Test
    void farGeometryKinds() {
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"lod\": {\"model\": \"tacz:gun/g_lod\","
                + " \"texture\": \"tacz:gun/g_lod\"}}");
        put(pack, "geo_models/gun/g_lod.json", "{\"minecraft:geometry\": {\"bones\": []}}");
        assertNull(GunInputs.read("g", files).farModel());
        for (String bad : new String[]{"[]", "null", "3", "\"\""}) {
            put(pack, "geo_models/gun/g_lod.json", "{\"minecraft:geometry\": " + bad + "}");
            assertThrows(BadModelException.class, () -> GunInputs.read("g", files), bad);
        }
        put(pack, "geo_models/gun/g_lod.json", "{\"minecraft:geometry\": \"abc\"}");
        assertNull(GunInputs.read("g", files).farModel());   // no far texture: passed over first
        pack.put("textures/gun/g_lod.png", png(2, 2, -1));
        GunInputs in = GunInputs.read("g", files);
        assertNotNull(in.farModel());
        assertThrows(BadModelException.class, in::farGeometry);
    }

    /** The key is of the contents: equal for copies, different for any one byte. */
    @Test
    void keyedByContent() {
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"use_default_animation\": \"pistol\"}");
        put(internal, "pistol_default.animation.json", "{\"animations\": {}}");
        GunInputs a = GunInputs.read("g", files);
        GunInputs b = GunInputs.read("g", files);
        assertEquals(a.key(), b.key());
        byte[] texture = pack.get("textures/gun/g.png").clone();
        texture[40] ^= 1;
        pack.put("textures/gun/g.png", texture);
        assertNotEquals(a.key(), GunInputs.read("g", files).key());
        GunInputs c = new GunInputs("g", a.display(), a.model(), a.texture(), new byte[0], null, a.animations());
        assertNotEquals(a.key(), c.key());
        assertEquals(64, a.key().length());
    }

    /** Names left empty count as not named, as the generator took them. */
    @Test
    void emptyNamesAreNone() {
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"animation\": \"\","
                + " \"use_default_animation\": null}");
        GunInputs in = GunInputs.read("g", files);
        assertTrue(in.animations().isEmpty());
        assertTrue(in.moving().isEmpty());
    }
}
