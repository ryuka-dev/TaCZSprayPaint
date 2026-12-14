package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
        public byte[] pack(String path) {
            return pack.get(path);
        }

        @Override
        public byte[] internalAnimation(String name) {
            return internal.get(name);
        }
    };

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
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\", \"lod\": {\"model\": \"tacz:gun/g_lod\"}}");
        assertNull(GunInputs.read("g", files).farModel());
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
        gun("{\"model\": \"tacz:gun/g\", \"texture\": \"tacz:gun/g\"}");
        pack.put("geo_models/gun/g.json", new byte[GunInputs.MAX_MODEL_BYTES + 1]);
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        pack.put("display/guns/g_display.json", new byte[GunInputs.MAX_DISPLAY_BYTES + 1]);
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
        // not UTF-8
        pack.put("display/guns/g_display.json", new byte[]{'{', (byte) 0xff, '}'});
        assertThrows(BadModelException.class, () -> GunInputs.read("g", files));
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
