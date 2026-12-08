package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioFilesTest {
    private static final String GEO = """
            {
              // a gun pack's model, as TaCZ takes it
              "format_version": "1.12.0",
              "minecraft:geometry": [
                {
                  "description": {"identifier": "geometry.unknown", "texture_width": 128, "texture_height": 128,},
                  "bones": [
                    {"name": "root", "pivot": [0, 0, 0], "cubes": [
                      {"origin": [-1, 0, -4], "size": [2, 2, 8], /* per face */
                       "uv": {"north": {"uv": [0, 0], "uv_size": [2, 2]},}},
                    ]},
                  ],
                  "item_display_transforms": {"gui": {}}
                },
                {"description": {"identifier": "geometry.second"}, "bones": []}
              ]
            }
            """;

    @Test
    void aGunPacksJsonReadsWithItsCommentsAndCommas() {
        JsonObject o = StudioFiles.loose("\uFEFF{\"a\": \"x // not a comment, } \\\" still\", /* c */ \"b\": [1, 2, ], }")
                .getAsJsonObject();
        assertEquals("x // not a comment, } \" still", o.get("a").getAsString());
        assertEquals(2, o.getAsJsonArray("b").size());
        assertThrows(IllegalArgumentException.class, () -> StudioFiles.loose("{\"a\": }"));
        // a comment between the last comma and the bracket, and one between two values
        JsonObject commented = StudioFiles.loose("{\"a\": [1, 2, // two\n /* and no more */ ], // done\n}")
                .getAsJsonObject();
        assertEquals(2, commented.getAsJsonArray("a").size());
        assertThrows(IllegalArgumentException.class, () -> StudioFiles.loose("{\"a\": 1/* */2}"));
    }

    @Test
    void theModelIsMadeOneAnEditorOpensWithItsTexture() {
        String out = StudioFiles.model(GEO);
        // strict JSON now
        JsonObject json = JsonParser.parseString(out).getAsJsonObject();
        assertEquals("1.12.0", json.get("format_version").getAsString());
        assertEquals(1, json.getAsJsonArray("minecraft:geometry").size());
        JsonObject geometry = json.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        // the editor looks for textures/entity/<identifier without "geometry.">.png
        assertEquals("geometry.gun", geometry.getAsJsonObject("description").get("identifier").getAsString());
        assertTrue(StudioFiles.TEXTURE.endsWith("textures/entity/gun.png"));
        assertTrue(StudioFiles.MODEL.startsWith("models/"));
        assertFalse(geometry.has("item_display_transforms"));
        assertEquals(128, geometry.getAsJsonObject("description").get("texture_width").getAsInt());
        assertEquals(8, geometry.getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("cubes").get(0)
                .getAsJsonObject().getAsJsonArray("size").get(2).getAsInt());
        assertThrows(IllegalArgumentException.class, () -> StudioFiles.model("{\"bones\": []}"));
    }

    @Test
    void whatIsNoPartOfThePaintedGunIsLeftOutOfTheModel() {
        String out = StudioFiles.model("""
                {"format_version": "1.12.0", "minecraft:geometry": [{"description": {"identifier": "geometry.x"},
                 "bones": [
                  {"name": "finger", "parent": "righthand"},
                  {"name": "root"},
                  {"name": "gun_and_righthand", "parent": "root"},
                  {"name": "righthand", "parent": "gun_and_righthand"},
                  {"name": "LeftHand", "parent": "root"},
                  {"name": "body", "parent": "gun_and_righthand"},
                  {"name": "mag_and_bullet", "parent": "body"},
                  {"name": "bullet_in_mag", "parent": "mag_and_bullet"},
                  {"name": "mag_extended_1", "parent": "body"},
                  {"name": "round", "parent": "mag_extended_1"},
                  {"name": "bullet2", "parent": "mag_extended_1"},
                  {"name": "tip", "parent": "bullet2"},
                  {"name": "muzzle_pos", "parent": "body"},
                  {"name": "positioning"},
                  {"name": "fixed", "parent": "positioning"},
                  {"name": "mount", "parent": "body"}
                 ]}]}
                """);
        java.util.List<String> names = new java.util.ArrayList<>();
        JsonParser.parseString(out).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                .getAsJsonArray("bones").forEach(b -> names.add(b.getAsJsonObject().get("name").getAsString()));
        // the hands go, the bones that carry the gun with a hand stay; what an attachment shows stays to be painted,
        // and so do the longer magazines, without the rounds in them
        assertEquals(java.util.List.of("root", "gun_and_righthand", "body", "mag_and_bullet", "mag_extended_1",
                "round", "mount"), names);
    }

    private static java.util.List<String> kept(String bones) {
        java.util.List<String> names = new java.util.ArrayList<>();
        JsonParser.parseString(StudioFiles.model("{\"format_version\": \"1.12.0\", \"minecraft:geometry\": "
                        + "[{\"description\": {\"identifier\": \"geometry.x\"}, \"bones\": [" + bones + "]}]}"))
                .getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                .getAsJsonArray("bones").forEach(b -> names.add(b.getAsJsonObject().get("name").getAsString()));
        return names;
    }

    @Test
    void aPartHungBesideACartridgeIsInTheModel() {
        String cube = "\"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"uv\": [0, 0]}]";
        // a bolt a gun pack moves together with the cartridge it pushes: the folder stays, the cartridge goes
        assertEquals(java.util.List.of("root", "bullet_and_bolt", "bolt", "striker"), kept("""
                {"name": "striker", "parent": "bolt", %s},
                {"name": "root"},
                {"name": "bullet_and_bolt", "parent": "root"},
                {"name": "bolt", "parent": "bullet_and_bolt", %s},
                {"name": "bullet", "parent": "bullet_and_bolt", %s},
                {"name": "tip", "parent": "bullet", %s}
                """.formatted(cube, cube, cube, cube)).stream().sorted(java.util.Comparator.comparing(
                        java.util.List.of("root", "bullet_and_bolt", "bolt", "striker")::indexOf)).toList());
        // a folder that holds a cartridge and a hand has nothing of the gun, and none that would be left empty stays
        assertEquals(java.util.List.of("root"), kept("""
                {"name": "root"},
                {"name": "bullet_and_hand", "parent": "root"},
                {"name": "shell_x", "parent": "bullet_and_hand", %s},
                {"name": "bullet_and_bolt", "parent": "root"},
                {"name": "bullet9", "parent": "bullet_and_bolt", %s},
                {"name": "shell_and_cover", "parent": "root"},
                {"name": "bullet_and_latch", "parent": "shell_and_cover"}
                """.formatted(cube, cube)));
        // one with cubes of its own is a cartridge drawn there, whatever it is called
        assertEquals(java.util.List.of("root"), kept("""
                {"name": "root"},
                {"name": "bullet_and_bolt", "parent": "root", %s},
                {"name": "bolt", "parent": "bullet_and_bolt", %s}
                """.formatted(cube, cube)));
        // and the rule is for a folder named for two things: nothing else that is left out comes back
        assertEquals(java.util.List.of("root", "body"), kept("""
                {"name": "root"},
                {"name": "body", "parent": "root"},
                {"name": "bullet_in_barrel", "parent": "body"},
                {"name": "bolt", "parent": "bullet_in_barrel", %s},
                {"name": "additional_magazine", "parent": "body"},
                {"name": "mag_and_body_pos", "parent": "body"}
                """.formatted(cube)));
    }

    @Test
    void theDisplayNamesTheModelAndTheTexture() {
        assertArrayEquals(new String[]{"tacz:gun/ak47_geo", "tacz:gun/uv/ak47"}, StudioFiles.display("""
                { "model": "tacz:gun/ak47_geo", // the model
                  "texture": "tacz:gun/uv/ak47", }
                """));
        assertThrows(IllegalArgumentException.class, () -> StudioFiles.display("{\"model\": \"x\"}"));
    }

    @Test
    void onlyWhatWasPaintedIsPaint() {
        int[] own = {0xFF101010, 0xFF202020, 0x00FFFFFF, 0x80404040};
        // the second pixel painted red; the bare one came back black, the thin one a shade off: both untouched
        int[] saved = {0xFF101010, 0xFFC81E1E, 0x00000000, 0x80414040};
        assertArrayEquals(new int[]{0, 0xFFC81E1E, 0, 0}, StudioFiles.paint(own, 2, 2, saved, 2, 2));
        // painting where the gun's texture is bare, or over a thin pixel, is paint; rubbing a pixel out is not
        int[] more = {0x00000000, 0xFF202020, 0xFF00FF00, 0x80C04040};
        assertArrayEquals(new int[]{0, 0, 0xFF00FF00, 0xFFC04040}, StudioFiles.paint(own, 2, 2, more, 2, 2));
        assertEquals(2, StudioFiles.painted(StudioFiles.paint(own, 2, 2, more, 2, 2)));
    }

    @Test
    void marksAreGreysWithNothingOfTheGunInThem() {
        int[] own = {0xFF808080, 0xFFC0A060, 0xFF203040, 0xFF000000};
        for (int[] ground : new int[][]{StudioFiles.glassGround(own), StudioFiles.wearGround(own)}) {
            int[] saved = ground.clone();
            saved[0] = 0xFFFFFFFF;
            // white brushed on at half strength: half of the dim copy still shows under it
            int under = ground[1];
            saved[1] = 0xFF000000 | ((((under >> 16) & 0xFF) + 255) / 2) << 16 | ((((under >> 8) & 0xFF) + 255) / 2) << 8
                    | ((under & 0xFF) + 255) / 2;
            // black takes a mark away
            saved[2] = 0xFF000000;
            int[] marks = StudioFiles.marks(ground, 2, 2, saved, 2, 2, own);
            assertEquals(0xFFFFFFFF, marks[0]);
            int half = marks[1] & 0xFF;
            assertEquals(0xFF000000 | half * 0x010101, marks[1], "a grey");
            assertTrue(Math.abs(half - 128) <= 3, "half a white mark whatever is under it, not " + half);
            assertEquals(0, marks[2]);
            assertEquals(0, marks[3]);
        }
        // the gun's texture, or another dim copy of it, saved over the marks whole is no mark anywhere
        int[] glass = StudioFiles.glassGround(own);
        int[] wear = StudioFiles.wearGround(own);
        assertArrayEquals(new int[4], StudioFiles.marks(glass, 2, 2, own, 2, 2, own, wear, glass));
        assertArrayEquals(new int[4], StudioFiles.marks(glass, 2, 2, wear, 2, 2, own, wear, glass));
        assertThrows(IllegalArgumentException.class, () -> StudioFiles.marks(glass, 2, 2, new int[9], 3, 3));
    }

    @Test
    void aTextureMadeFinerInTheEditorIsComparedPixelForPixel() {
        int[] own = new int[16 * 16];
        java.util.Arrays.fill(own, 0xFF303030);
        int[] saved = new int[32 * 32];
        java.util.Arrays.fill(saved, 0xFF303030);
        saved[5 * 32 + 7] = 0xFFFFFFFF;
        int[] paint = StudioFiles.paint(own, 16, 16, saved, 32, 32);
        assertEquals(1, StudioFiles.painted(paint));
        assertEquals(0xFFFFFFFF, paint[5 * 32 + 7]);
        assertThrows(IllegalArgumentException.class, () -> StudioFiles.paint(own, 16, 16, new int[24 * 24], 24, 24));
    }

    @Test
    void theStartingFinishJsonReadsAsAPaintedFinish() {
        JsonObject json = JsonParser.parseString(StudioFiles.finishJson("dragon", "tacz:ak47", "ak47_full_12"))
                .getAsJsonObject();
        int[] argb = new int[64 * 64];
        argb[9] = 0xFF112233;
        CustomFinish f = CustomFinish.parse("dragon", json, CustomFinish.SWATCH,
                new int[CustomFinish.SWATCH * CustomFinish.SWATCH], Picture.of("ak47_full_12", 64, 64, argb));
        assertEquals(5, f.grade());
        assertEquals("dragon", f.look().name("en_us"));
        assertArrayEquals(new String[]{"tacz:ak47", "ak47_full_12"},
                StudioFiles.about(StudioFiles.aboutJson("tacz:ak47", "ak47_full_12")));
    }
}
