package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading the files of other gun packs' guns. */
class PackGunTest {
    private static final String MODEL = PackGuns.model("root - 8", "barrel root 8");

    @Test
    void itsFilesAreReadFromTheNamespacesItsDisplayNames() {
        PackGuns.Pack p = PackGuns.gun("m4", MODEL)
                .put("pack:display/guns/skins/gold.json", "{\"model\": \"pack:gun/m4_geo\", \"texture\": "
                        + "\"other_pack:gold\", \"lod\": {\"model\": \"tacz:gun/lod/m4\", \"texture\": \"plain\"}}")
                .put("other_pack:textures/gold.png", PackGuns.png(64, 0xffffff00))
                .put("tacz:geo_models/gun/lod/m4.json", MODEL)
                .put("minecraft:textures/plain.png", PackGuns.png(64, 0xff000000));
        PackGun g = PackGun.read("pack:m4", "pack:skins/gold", p);
        assertEquals("other_pack:textures/gold.png", g.texture());
        assertEquals("minecraft:textures/plain.png", g.farTexture(), "a name without a namespace is the game's");
        assertNotNull(g.files().farModel());
        assertFalse(g.unread(), "it names no animation");
        assertNotEquals(PackGuns.read(p, "m4").key(), g.key());
    }

    @Test
    void whatIsNoFilesNameIsNeverAskedFor() {
        for (String bad : new String[]{"pack:../../secret", "pack:a//b", "pack:/a", "pack:a/", "pack:a/./b", "..:a",
                "Pack:a", "pack:A", "pack:a:b", "pack:", ":a", "", "pack:" + "x".repeat(300), "pack:a\\\\b"}) {
            PackGuns.Pack p = PackGuns.gun("m4", MODEL).put("pack:display/guns/m4_display.json",
                    "{\"model\": \"" + bad + "\", \"texture\": \"pack:gun/uv/m4\"}");
            assertThrows(BadModelException.class, () -> PackGuns.read(p, "m4"), bad);
            assertEquals(List.of("pack:display/guns/m4_display.json"), p.read, bad);
            PackGuns.Pack q = PackGuns.gun("m4", MODEL);
            assertThrows(BadModelException.class, () -> PackGun.read("pack:m4", bad, q), bad);
            assertEquals(List.of(), q.read, bad);
        }
        // a gun's own id names no file
        for (String bad : new String[]{"Pack:a", "pack:A", "pack:a:b", "pack:", ":a", "", "pack:" + "x".repeat(300),
                "pack:a b"}) {
            PackGuns.Pack q = PackGuns.gun("m4", MODEL);
            assertThrows(BadModelException.class, () -> PackGun.read(bad, "pack:m4_display", q), bad);
            assertEquals(List.of(), q.read, bad);
        }
    }

    @Test
    void whatTheGunIsDrawnFromHasToBeThere() {
        for (String missing : new String[]{"pack:display/guns/m4_display.json", "pack:geo_models/gun/m4_geo.json",
                "pack:textures/gun/uv/m4.png"}) {
            PackGuns.Pack p = PackGuns.gun("m4", MODEL);
            p.files.remove(missing);
            BadModelException e = assertThrows(BadModelException.class, () -> PackGuns.read(p, "m4"));
            assertTrue(e.getMessage().contains(missing), e.getMessage());
        }
        for (String display : new String[]{"[]", "{}", "{\"model\": 3, \"texture\": \"pack:gun/uv/m4\"}",
                "{\"model\": \"pack:gun/m4_geo\"}", "not json"}) {
            assertThrows(BadModelException.class, () -> PackGuns.read(PackGuns.gun("m4", MODEL)
                    .put("pack:display/guns/m4_display.json", display), "m4"), display);
        }
        PackGuns.Pack long_ = PackGuns.gun("m4", MODEL).put("pack:geo_models/gun/m4_geo.json",
                new byte[GunInputs.MAX_MODEL_BYTES + 1]);
        assertThrows(BadModelException.class, () -> PackGuns.read(long_, "m4"));
    }

    @Test
    void aFarModelThatIsNotThereIsNone() {
        for (String lod : new String[]{"3", "{}", "{\"model\": \"pack:nowhere\", \"texture\": \"pack:gun/uv/m4\"}",
                "{\"model\": \"pack:gun/m4_geo\"}", "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:nowhere\"}",
                "{\"model\": \"pack:../m4\", \"texture\": \"pack:gun/uv/m4\"}"}) {
            PackGun g = PackGuns.read(PackGuns.gun("m4", MODEL).put("pack:display/guns/m4_display.json",
                    "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": " + lod + "}"), "m4");
            assertNull(g.files().farModel(), lod);
            assertNull(g.files().farTexture(), lod);
            assertNull(g.farTexture(), lod);
        }
    }

    /** What cannot be read of its animations never costs the gun its paint: anything may move then. */
    @Test
    void withoutItsAnimationsEveryBoneMayMove() {
        String display = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", ";
        PackGuns.Pack p = PackGuns.gun("m4", MODEL)
                .put("pack:animations/m4.animation.json", "{\"animations\": {\"shoot\": {\"bones\": {\"barrel\": {}}}}}")
                .put("pack:animations/bad.animation.json", "{\"animations\": []}")
                .put("internal:rifle_default.animation.json", "{\"animations\": {\"a\": {\"bones\": {\"root\": {}}}}}");
        String[][] cases = {{"\"note\": 1", ""}, {"\"animation\": \"pack:m4\"", "barrel"},
                {"\"animation\": \"pack:m4\", \"use_default_animation\": \"rifle\"", "barrel root"},
                {"\"animation\": \"pack:gltf_one\"", "barrel root"}, {"\"animation\": \"pack:bad\"", "barrel root"},
                {"\"animation\": 3", "barrel root"}, {"\"use_default_animation\": \"bow\"", "barrel root"},
                {"\"animation\": \"pack:m4\", \"default_animation\": \"pack:nowhere\"", "barrel root"}};
        for (String[] c : cases) {
            p.put("pack:display/guns/m4_display.json", display + c[0] + "}");
            PackGun g = PackGuns.read(p, "m4");
            Set<String> moving = g.moving(g.files().geometry(), null, RegionWork.unpaused());
            assertEquals(c[1].isEmpty() ? Set.of() : Set.of(c[1].split(" ")), moving, c[0]);
        }
        // more in them than a gun's files may hold: the animations go, not the gun
        StringBuilder many = new StringBuilder("[0");
        for (long i = RegionLimits.FILE_VALUES * 2L; i > 0; i--) {
            many.append(",0");
        }
        p.put("pack:animations/m4.animation.json", many.append("]").toString());
        p.put("pack:display/guns/m4_display.json", display + "\"animation\": \"pack:m4\"}");
        assertTrue(PackGuns.read(p, "m4").unread());
    }

    @Test
    void itsKeyIsOfEverythingReadAndNeverADefaultGuns() {
        PackGuns.Pack p = PackGuns.gun("m4", MODEL);
        PackGun g = PackGuns.read(p, "m4");
        assertEquals(g.key(), PackGuns.read(p, "m4").key());
        assertNotEquals(g.files().key(), g.key());
        String key = g.key();
        p.put("pack:display/guns/other.json", p.files.get("pack:display/guns/m4_display.json"));
        assertNotEquals(key, PackGun.read("pack:m4", "pack:other", p).key(), "another display, though its file is the same");
        // an animation it names that is not there: the same files are read, and more may move
        p.put("pack:display/guns/m4_display.json", "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", "
                + "\"animation\": \"pack:m4\"}");
        PackGun without = PackGuns.read(p, "m4");
        p.put("pack:animations/m4.animation.json", "{\"animations\": {}}");
        PackGun with = PackGuns.read(p, "m4");
        assertNotEquals(without.key(), with.key());
        assertNotEquals(new PackGun(with.files(), with.display(), with.texture(), with.farTexture(), true).key(),
                with.key(), "read or not");
        p.put("pack:display/guns/m4_display.json", p.files.get("pack:display/guns/other.json"));
        assertEquals(key, PackGuns.read(p, "m4").key());
        // its regions are of the display, whichever gun it is drawn for: worked out once for all of them
        assertEquals(key, PackGun.read("pack:m5", "pack:m4_display", p).key(), "another gun of the same display");
        p.put("pack:textures/gun/uv/m4.png", PackGuns.png(64, 0xff808081));
        assertNotEquals(key, PackGuns.read(p, "m4").key());
    }
}
