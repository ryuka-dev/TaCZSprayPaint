package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinishReportTest {
    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static int[] tile(int size) {
        int[] rgb = new int[size * size];
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] = i * 0x010203 & 0xFFFFFF;
        }
        return rgb;
    }

    private static String reason(String file) {
        try {
            CustomFinish.parse("x", JsonParser.parseString(file).getAsJsonObject(), 16, tile(16));
        } catch (RuntimeException e) {
            return FinishReport.reason(e, "finish.json");
        }
        throw new AssertionError("it read: " + file);
    }

    @Test
    void aFieldNothingReadsIsSaidWithTheOneMeant() {
        assertEquals(List.of("\"on_inspct\" is not a field this version of the mod reads. The closest name is on_inspect"),
                FinishReport.unknownFields(json("{\"v\": 1, \"grade\": 5, \"on_inspct\": []}")));
        assertEquals(List.of("\"sise\" in item 2 of \"inside\" is not a field this version of the mod reads. "
                        + "The closest name is size"),
                FinishReport.unknownFields(json("""
                        {"v": 1, "inside": [{"item": "minecraft:emerald", "size": 2},
                                            {"item": "minecraft:emerald", "sise": 2}]}""")));
        assertEquals(List.of("\"speed\" in effect 1 of \"anim\" (pulse) is not a field this version of the mod "
                        + "reads"),
                FinishReport.unknownFields(json("{\"anim\": [{\"type\": \"pulse\", \"period\": 2, \"speed\": 3}]}")),
                "a field of another effect is none of this one's");
        assertEquals(List.of("\"shiny\" in \"material\" is not a field this version of the mod reads"),
                FinishReport.unknownFields(json("{\"material\": {\"smoothness\": 1, \"shiny\": true}}")));
        assertEquals(List.of("\"comment\" is not a field this version of the mod reads"),
                FinishReport.unknownFields(json("{\"comment\": \"nothing near\"}")));
    }

    @Test
    void aTilesFieldsAreTheOnesItHas() {
        List<String> said = FinishReport.unknownFields(json("""
                {"v": 1, "tiles": [
                  {"marks": "a.png", "texture": "minecraft:block/lava_still", "animation": {"frametime": 2}},
                  {"marks": "b.png", "texture": "f.png", "scal": 2,
                   "animation": {"frametme": 2, "frames": [0, {"index": 0, "tme": 3}]}}]}"""));
        assertEquals(4, said.size(), said.toString());
        assertTrue(said.get(0).startsWith("\"animation\" in tile 1 of \"tiles\" does nothing: "
                + "minecraft:block/lava_still is a texture of the game's"), said.get(0));
        assertTrue(said.stream().anyMatch(r -> r.startsWith("\"scal\" in tile 2 of \"tiles\"")
                && r.endsWith("The closest name is scale")), said.toString());
        assertTrue(said.stream().anyMatch(r -> r.startsWith("\"frametme\" in \"animation\" of tile 2")),
                said.toString());
        assertTrue(said.stream().anyMatch(r -> r.startsWith("\"tme\" in a frame of \"frames\" of tile 2")),
                said.toString());
        assertEquals(List.of("\"liquid\" is not a field this version of the mod reads"),
                FinishReport.unknownFields(json("{\"v\": 1, \"liquid\": {}}")));
    }

    @Test
    void eachTileIsReadBackWithWhatItTakes() {
        JsonObject finishJson = json("""
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12", "tiles": [
                  {"marks": "lava.png", "texture": "minecraft:block/lava_still"},
                  {"marks": "debris.png", "texture": "own.png", "colours": ["#101010", "#F0F0F0"]}]}""");
        int[] paint = new int[16 * 16];
        java.util.Arrays.fill(paint, 0, 4, 0xFF204060);
        byte[] which = {1, 1, 2, 0};
        byte[] shade = {9, 9, 9, 0};
        Picture picture = Picture.of("ak47_full_12", 16, 16, paint, null, null, null,
                java.util.Arrays.copyOf(which, 256), java.util.Arrays.copyOf(shade, 256));
        Tiling.Strip strip = Tiling.Strip.of(2, 2, 1, 1, false, new int[0], new int[0], new int[4]);
        CustomFinish finish = CustomFinish.parse("x", finishJson, CustomFinish.SWATCH,
                new int[CustomFinish.SWATCH * CustomFinish.SWATCH], picture, null, null,
                new Tiling.Folder(1, java.util.Arrays.asList(null, strip)));
        String read = FinishReport.read(finish, paint, null, null, java.util.Arrays.copyOf(which, 256), null, null,
                texture -> texture.equals("minecraft:block/lava_still") ? 20 : -1);
        assertTrue(read.contains(". tiles: lava.png 2 px, minecraft:block/lava_still, 20 frames, scale 2; "
                + "debris.png 1 px, own.png, still, 2 colours, scale 1"), read);
        // a server knows nothing of the game's textures
        assertTrue(FinishReport.read(finish).contains(". tiles: lava.png 2 px, minecraft:block/lava_still, scale 2; "
                + "debris.png 1 px, own.png, still, 2 colours, scale 1"), FinishReport.read(finish));
    }

    @Test
    void aFieldInTheWrongPlaceIsToldWhereItGoes() {
        assertEquals(List.of("\"on_inspect\" is not read inside \"inside\": it goes at the top level of the file"),
                FinishReport.unknownFields(json("{\"inside\": {\"item\": \"a:b\", \"on_inspect\": []}}")));
        assertEquals(List.of("\"seated\" is not read at the top level of the file: it is a field of an item in "
                        + "\"inside\""),
                FinishReport.unknownFields(json("{\"v\": 1, \"seated\": {\"bone\": \"body\"}}")));
    }

    @Test
    void aWritersOwnNotesArePassedOver() {
        assertEquals(List.of(), FinishReport.unknownFields(json("""
                {"v": 1, "_note": "mine", "//": "and this", "inside": {"item": "a:b", "_why": "x"}}""")));
        assertEquals(List.of(), FinishReport.unknownSeriesFields(json("{\"v\": 1, \"_note\": 1, \"looks\": []}")));
        assertEquals(List.of("\"look\" is not a field this version of the mod reads. The closest name is looks"),
                FinishReport.unknownSeriesFields(json("{\"v\": 1, \"look\": []}")));
        assertEquals(List.of(), FinishReport.unknownSeriesFields(json(
                "{\"v\": 1, \"looks\": [], \"credits\": {\"price\": 140, \"ten_price\": 1400}}")));
        List<String> inside = FinishReport.unknownSeriesFields(json(
                "{\"credits\": {\"price\": 140, \"ten_price\": 1400, \"ten_prices\": 1}}"));
        assertEquals(1, inside.size(), inside.toString());
        assertTrue(inside.get(0).contains("\"ten_prices\""), inside.toString());
    }

    @Test
    void everyFieldThereIsIsKnown() {
        // one finish with every field the guides tell of: reading it proves the names are the ones the mod reads
        String painted = """
                {"v": 1, "name": {"en_us": "All"}, "grade": 5, "wear": [0, 0.6], "plain_cans": false,
                 "gun": "tacz:ak47", "layout": "ak47_full_12", "lit": 0.5,
                 "anim": [{"type": "flow", "speed": 2}, {"type": "pulse", "period": 2, "amount": 0.5},
                          {"type": "hue", "period": 2, "degrees": 20},
                          {"type": "sweep", "period": 3, "width": 4, "strength": 0.5}],
                 "material": {"smoothness": 0.8, "metal": true},
                 "inside": [{"item": "minecraft:emerald", "at": [0, 1, 2], "size": 2, "turn": 90, "spin": 4,
                             "bone": "shell_part", "tilt": 10, "roll": 20, "bob": [0.5, 2], "sway": [3, 2],
                             "seated": {"bone": "body", "twist": 90}}],
                 "on_inspect": [{"t": 0, "glow": 0}, {"t": 1, "glow": 1}, {"t": 2, "glow": 0}],
                 "tiles": [{"marks": "lava.png", "texture": "minecraft:block/lava_still", "colours": ["#000000",
                            "#FFFFFF"], "scale": 1},
                           {"marks": "xp.png", "texture": "flow.png", "animation": {"frametime": 2,
                            "interpolate": true, "frames": [0, {"index": 1, "time": 4}], "width": 16,
                            "height": 16}}]}
                """;
        assertEquals(List.of(), FinishReport.unknownFields(json(painted)));
        assertEquals(2, Tiling.parseAll(json(painted).get("tiles"), CustomFinish.RESERVED).size());
        String pattern = """
                {"v": 1, "grade": 3, "cover": "full", "projection": "side", "pixel": 0.5, "guns": ["tacz:ak47"],
                 "glass": 0.5}
                """;
        assertEquals(List.of(), FinishReport.unknownFields(json(pattern)));
        assertNotNull(CustomFinish.parse("x", json(pattern), 16, tile(16)));
        // and the parts of it the parser takes one by one
        json(painted).getAsJsonArray("inside").forEach(i -> assertNotNull(Inside.parse(i.getAsJsonObject())));
        json(painted).getAsJsonArray("anim").forEach(a -> assertNotNull(Anim.parse(a.getAsJsonObject())));
        assertEquals(List.of(), FinishReport.unknownFields(json(StudioFiles.finishJson("x", "tacz:ak47", "l"))));
    }

    @Test
    void theFieldsReadAreCountedWithoutChangingWhatIsSaid() {
        JsonObject file = json("""
                {"v": 1, "_note": "x", "grade": 2, "lit": 1, "wear": [0, 1],
                 "inside": [{"item": "a:b", "at": [0, 0, 0], "seated": {"bone": "body", "twist": 9, "tw": 1}}],
                 "anim": [{"type": "hue", "period": 2, "degrees": 3}],
                 "tiles": [{"marks": "a.png", "texture": "f.png", "animation": {"frames": [{"index": 0}]}}],
                 "on_inspect": [{"t": 0, "lit": 1, "glow": 0}, {"t": 1, "ease": "in", "glow": 1, "wobble": 2}]}""");
        assertEquals(java.util.Set.of("finish:v", "finish:grade", "finish:lit", "finish:wear", "finish:inside",
                "finish:anim", "finish:tiles", "finish:on_inspect", "inside:item", "inside:at", "inside:seated",
                "seated:bone", "seated:twist", "anim.hue:type", "anim.hue:period", "anim.hue:degrees", "tile:marks",
                "tile:texture", "tile:animation", "animation:frames", "frame:index", "keyframe:t", "keyframe:lit",
                "keyframe:glow", "keyframe:ease"), FinishReport.fieldsUsed(file));
        // a key frame's and "seated"'s fields are refused where they are read, in words of their own: not said here
        assertEquals(List.of(), FinishReport.unknownFields(file));
        assertTrue(FinishReport.allFields().containsAll(FinishReport.fieldsUsed(file)));
        assertTrue(FinishReport.allFields().contains("keyframe:sweep"));
        assertFalse(FinishReport.allFields().contains("animation:animation"), "refused where it is read");
    }

    @Test
    void nothingThatShipsHasAFieldNothingReads() throws IOException {
        for (String root : new String[]{"src/main/resources/assets/taczspray/painted",
                "src/main/resources/taczspray-examples"}) {
            try (Stream<Path> all = Files.walk(Path.of(root))) {
                for (Path file : all.filter(p -> p.getFileName().toString().equals("finish.json")).toList()) {
                    assertEquals(List.of(), FinishReport.unknownFields(json(Files.readString(file))),
                            file.toString());
                }
            }
        }
        assertEquals(List.of(), FinishReport.unknownSeriesFields(json(Files.readString(
                Path.of("src/main/resources/taczspray-examples/series/metal.json")))));
    }

    @Test
    void whateverShapeAFileHasOnlyRemarksComeOfIt() {
        for (String odd : new String[]{"{}", "{\"inside\": 3}", "{\"inside\": [1, null, []]}", "{\"anim\": {}}",
                "{\"anim\": [{\"type\": []}, 1, {\"type\": null}, {}]}", "{\"material\": []}",
                "{\"inside\": null, \"anim\": null, \"material\": null}", "{\"\": 1}"}) {
            assertNotNull(FinishReport.unknownFields(json(odd)), odd);
        }
        // and whatever a random file holds
        Random random = new Random(7);
        String[] keys = {"inside", "anim", "material", "type", "v", "x", "seated", "on_inspect"};
        String[] values = {"1", "\"a\"", "null", "[]", "{}", "[{}]", "{\"type\": \"flow\"}", "[[1]]", "true"};
        for (int i = 0; i < 2000; i++) {
            StringBuilder s = new StringBuilder("{");
            int n = random.nextInt(4);
            for (int k = 0; k < n; k++) {
                String value = values[random.nextInt(values.length)];
                if (random.nextBoolean()) {
                    value = "{\"" + keys[random.nextInt(keys.length)] + "\": " + value + "}";
                }
                if (random.nextBoolean()) {
                    value = "[" + value + ", " + values[random.nextInt(values.length)] + "]";
                }
                s.append(k == 0 ? "" : ", ").append('"').append(keys[random.nextInt(keys.length)]).append(k)
                        .append("\": ").append(value);
            }
            String file = s.append("}").toString().replaceAll("(\"[a-z_]+)[0-9]\"", "$1\"");
            assertNotNull(FinishReport.unknownFields(JsonParser.parseString(file).getAsJsonObject()), file);
        }
    }

    @Test
    void whyAFileDidNotReadIsSaidForItsWriter() {
        String syntax = FinishReport.reason(reasonOf(() -> JsonParser.parseString("{\"v\": 1,, \"grade\": 5}")),
                "finish.json");
        assertEquals("finish.json is not valid JSON: a comma, quote or bracket is missing, extra or typed "
                + "full-width. Expected name at line 1 column 9 path $.v", syntax);
        assertFalse(syntax.contains("com.google"), syntax);
        assertFalse(syntax.contains("\n"), syntax);
        assertEquals("finish.json is empty or does not begin with {", FinishReport.reason(
                reasonOf(() -> FinishReport.top(JsonParser.parseString(""), "finish.json")), "finish.json"));
        assertEquals("finish.json is empty or does not begin with {", FinishReport.reason(
                reasonOf(() -> FinishReport.top(JsonParser.parseString("[1]"), "finish.json")), "finish.json"));
        // only of the whole file: a list of names where a list of effects goes is a value of the wrong kind
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"anim\": [\"sweep\"]}")
                .startsWith("a value in finish.json is the wrong kind"));
        assertEquals("finish.json could not be read: the disk went away", FinishReport.reason(
                new com.google.gson.JsonIOException("the disk went away"), "finish.json"));
        assertTrue(reason("{\"v\": \"one\", \"grade\": 5}").startsWith("a value in finish.json is the wrong kind"));
        assertTrue(reason("{\"v\": 1, \"grade\": [1, 2]}").startsWith("a value in finish.json is the wrong kind"));
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"guns\": \"tacz:ak47\"}")
                .startsWith("a value in finish.json is the wrong kind"));
        assertEquals("there is no finish.json in the folder",
                FinishReport.reason(new NoSuchFileException("config/taczspray/finishes/x/finish.json"),
                        "finish.json"));
        assertFalse(FinishReport.reason(new NoSuchFileException("x/pattern.png"), "finish.json")
                .contains("no finish.json"), "another file that is missing is not this one");
        assertEquals("finish.json is not saved as UTF-8: save it again with the encoding UTF-8",
                FinishReport.reason(new MalformedInputException(1), "finish.json"));
        // what a parser of ours says is said as it is
        String ours = reason("{\"v\": 1, \"grade\": 6}");
        assertFalse(ours.startsWith("a value"), ours);
        assertFalse(ours.contains("not valid JSON"), ours);
    }

    private static Throwable reasonOf(Runnable run) {
        try {
            run.run();
        } catch (RuntimeException e) {
            return e;
        }
        throw new AssertionError("it read");
    }

    @Test
    void anEffectOutOfRangeSaysTheRange() {
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"anim\": [{\"type\": \"pulse\", \"period\": 0}]}")
                .contains("effect pulse needs \"period\", seconds above 0 and at most 3600. \"amount\" is 0 to 2"));
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"anim\": [{\"type\": \"sweep\", \"period\": 3}]}")
                .contains("\"width\" is above 0 and at most 64"));
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"anim\": [{\"type\": \"flow\", \"speed\": 99}]}")
                .contains("effect flow needs \"speed\", -64 to 64"));
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"anim\": [{\"type\": \"hue\", \"period\": 2, \"degrees\": 270}]}")
                .contains("\"degrees\" is -180 to 180"));
        assertTrue(reason("{\"v\": 1, \"grade\": 1, \"anim\": [{\"type\": \"spin\"}]}")
                .contains("flow, pulse, hue or sweep, not spin"));
    }

    @Test
    void whatAPatternWasReadAsIsSaidInTheSameWordsEveryTime() {
        CustomFinish plain = CustomFinish.parse("x", json("{\"v\": 1, \"grade\": 2}"), 16, tile(16));
        assertEquals("grade 2, wear 0 to 1. No on_inspect", FinishReport.read(plain));
        CustomFinish full = CustomFinish.parse("x", json("""
                {"v": 1, "grade": 3, "wear": [0.1, 0.5],
                 "anim": [{"type": "sweep", "period": 3, "width": 4, "strength": 0.5}],
                 "material": {"smoothness": 0.8, "metal": true},
                 "on_inspect": [{"t": 1, "glow": 0}, {"t": 2.5, "glow": 1}, {"t": 6.25, "glow": 0}]}
                """), 16, tile(16));
        assertEquals("grade 3, wear 0.1 to 0.5. on_inspect: 3 frames from 1 s to 6.25 s, moving glow. anim: sweep. "
                + "material: smoothness 0.8, metal", FinishReport.read(full));
    }

    @Test
    void pixelsAreCountedWhereThereIsPaint() {
        int[] paint = {0xFF101010, 0xFF202020, 0, 0xFF303030};
        assertEquals(1, FinishReport.litChanged(paint, new int[]{0xFF101010, 0xFFFFFFFF, 0xFFFFFFFF, 0}),
                "the same colour changes nothing, and there is nothing to light where nothing is painted");
        assertEquals(0, FinishReport.litChanged(paint, null));
        assertEquals(2, FinishReport.wearMarks(paint, new byte[]{0, 90, 90, (byte) 255}));
        assertEquals(0, FinishReport.wearMarks(paint, null));
    }

    @Test
    void aLitPictureThatChangesNothingIsNotSaidToBeMissing() {
        CustomFinish finish = CustomFinish.parse("x", json("{\"v\": 1, \"grade\": 5}"), 16, tile(16));
        int[] paint = {0xFF101010, 0xFF202020, 0, 0xFF303030};
        assertEquals("grade 5, wear 0 to 1. No items inside, no lit.png, no on_inspect, no wear marks",
                FinishReport.read(finish, paint, null, null));
        assertEquals("grade 5, wear 0 to 1. lit.png changes no pixels, but nothing shows it: there is no \"lit\" "
                        + "and no frame with \"lit\". No items inside, no on_inspect, no wear marks",
                FinishReport.read(finish, paint, paint.clone(), null));
        assertEquals("grade 5, wear 0 to 1. lit.png changes 1 pixel, but nothing shows it: there is no \"lit\" and "
                        + "no frame with \"lit\". Wear marks on 2 pixels. No items inside, no on_inspect, "
                        + "no second layer",
                FinishReport.read(finish, paint, new int[]{0xFFFFFFFF, 0, 0, 0}, new byte[]{9, 0, 9, 9}));
    }

    @Test
    void aSecondLayerIsSaidWithWhereItShows() {
        CustomFinish finish = CustomFinish.parse("x", json("{\"v\": 1, \"grade\": 5}"), 16, tile(16));
        int[] paint = {0xFF101010, 0xFF202020, 0xFF202020, 0xFF303030, 0};
        int[] under = {0xFFFFFFFF, 0xFFFFFFFF, 0, 0xFFFFFFFF, 0xFFFFFFFF};
        // under paint that wears, that does not, under none, and on glass
        assertEquals("grade 5, wear 0 to 1. Wear marks on 3 pixels. Second layer on 4 pixels, showing on 1 of the 2 "
                        + "marked to wear that are not glass. No items inside, no lit.png, no on_inspect",
                FinishReport.read(finish, paint, null, new byte[]{9, 0, 9, 9, 0}, null, new byte[]{0, 0, 0, 90, 0},
                        under, null));
        // with nothing marked to wear it shows nowhere, and is not said to be missing
        assertEquals("grade 5, wear 0 to 1. Second layer on 4 pixels, showing on 0 of the 0 marked to wear that are "
                        + "not glass. No items inside, no lit.png, no on_inspect, no wear marks",
                FinishReport.read(finish, paint, null, null, null, null, under, null));
    }

    /** Whether the far model shows one, and whose, is said once either has one. */
    @Test
    void theFarModelsSecondLayerIsSaidWithWhereItIsFrom() {
        int[] paint = new int[64 * 64];
        java.util.Arrays.fill(paint, 0xFF101010);
        int[] under = new int[paint.length];
        java.util.Arrays.fill(under, 0, 7, 0xFFFFFFFF);
        byte[] marks = new byte[paint.length];
        java.util.Arrays.fill(marks, 0, 7, (byte) 9);
        String[][] all = {{"the gun's second layer carried over", null, null},
                {"no second layer", "marks", null},
                {"a second layer of its own on 7 pixels", "marks", "under"},
                {"a second layer of its own on 7 pixels", null, "under"}};
        for (String[] one : all) {
            Picture far = Picture.of("ak47_full_12", 64, 64, paint, one[1] == null ? null : marks, null, null, null,
                    null, one[2] == null ? null : under);
            CustomFinish finish = CustomFinish.parse("x", json("""
                    {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12"}"""), 16, tile(16),
                    Picture.of("ak47_full_12", 64, 64, paint, marks, null, null, null, null, under), far);
            assertTrue(FinishReport.read(finish).contains("not glass. Far model: " + one[0] + ". No items"),
                    FinishReport.read(finish));
            CustomFinish plain = CustomFinish.parse("x", json("""
                    {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12"}"""), 16, tile(16),
                    Picture.of("ak47_full_12", 64, 64, paint, marks), far);
            assertEquals(one[2] != null, FinishReport.read(plain).contains(". Far model: "), FinishReport.read(plain));
            assertTrue(FinishReport.read(plain).endsWith(one[2] != null ? "no second layer on the gun"
                    : "no second layer"), FinishReport.read(plain));
        }
    }
}
