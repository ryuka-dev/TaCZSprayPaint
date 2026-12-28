package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shapes a painted finish adds: {@code "shapes"} in its {@code finish.json}, the groups of its
 * {@code shapes.geo.json}, and how they travel to a client.
 */
class ShapeTest {
    private static final String XP = "{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", "
            + "\"colours\": [\"#103010\", \"#80FF80\"], \"light\": 15}}";

    private static List<Shape.Written> parse(String shapes) {
        return Shape.parseAll(JsonParser.parseString(shapes), CustomFinish.RESERVED);
    }

    private static String refused(String shapes) {
        return assertThrows(IllegalArgumentException.class, () -> parse(shapes), shapes).getMessage();
    }

    /** A model file of these groups, as {@code shapes.geo.json} is written. */
    private static String model(String... bones) {
        return "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": {}, \"bones\": ["
                + String.join(",", bones) + "]}]}";
    }

    private static String group(String name, String parent, String... cubes) {
        return "{\"name\": \"" + name + "\"" + (parent == null ? "" : ", \"parent\": \"" + parent + "\"")
                + ", \"pivot\": [0, 8, 8], \"cubes\": [" + String.join(",", cubes) + "]}";
    }

    private static final String CUBE = "{\"origin\": [-0.8, 8.9, -1.3], \"size\": [1.6, 0.7, 10.4], \"inflate\": -0.05,"
            + " \"uv\": [3, 4]}";
    private static final String TURNED = "{\"origin\": [-0.5, 9.7, -1.3], \"size\": [0.2, 0.1, 11], "
            + "\"pivot\": [-0.06, 8.1, 5.4], \"rotation\": [0, 0, 45]}";

    private static Map<String, ShapeModel.Group> read(String file) {
        return ShapeModel.read(file.getBytes(StandardCharsets.UTF_8));
    }

    private static String refusedModel(String file) {
        return assertThrows(IllegalArgumentException.class, () -> read(file), file).getMessage();
    }

    @Test
    void aShapeIsLitAndLaidAsItsFinishSays() {
        List<Shape.Written> all = parse(XP);
        assertEquals(1, all.size());
        Shape.Written w = all.get(0);
        assertEquals("shape_xp", w.name());
        assertTrue(w.game());
        assertEquals(15, w.light());
        assertArrayEquals(new int[]{0x103010, 0x80FF80}, w.colours());
        Shape shape = w.read(new ShapeModel.Group("shape_xp", "Mag", List.of(new Shape.Cube(0, 0, 0, 1, 1, 1, 0))),
                null);
        // a texture's pixel spans a model unit where it does not say, as a block's does
        assertEquals(Shape.DEFAULT_QUARTERS, shape.quarters());
        assertEquals("1", shape.scale());
        assertEquals(1, shape.unitsPerPixel());
        assertEquals("Mag", shape.bone());
        // unlit, and at another scale, where it says so
        Shape.Written dark = parse("{\"shape_a\": {\"texture\": \"minecraft:block/water_still\", \"scale\": 0.25}}")
                .get(0);
        assertEquals(0, dark.light());
        assertEquals(1, dark.quarters());
    }

    @Test
    void whatAShapeMayNotSayIsRefusedInWordsForItsWriter() {
        assertTrue(refused("[" + XP + "]").contains("\"shapes\" is {"));
        assertTrue(refused("{\"xp\": {\"texture\": \"minecraft:block/lava_still\"}}").contains("shape_"));
        assertTrue(refused("{\"shape_XP\": {\"texture\": \"minecraft:block/lava_still\"}}").contains("lower-case"));
        assertTrue(refused("{\"shape_" + "a".repeat(33) + "\": {\"texture\": \"minecraft:block/lava_still\"}}")
                .contains("up to 32"));
        assertTrue(refused("{\"shape_xp\": {}}").contains("\"texture\""));
        assertTrue(refused("{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"light\": 16}}")
                .contains("\"light\""));
        refused("{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"light\": -1}}");
        refused("{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"light\": 7.5}}");
        refused("{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"light\": \"bright\"}}");
        refused("{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"scale\": 5}}");
        refused("{\"shape_xp\": {\"texture\": \"../flow.png\"}}");
        // a picture of the finish's own that is one of its other files
        refused("{\"shape_xp\": {\"texture\": \"paint.png\"}}");
        StringBuilder five = new StringBuilder("{");
        for (int i = 0; i < 5; i++) {
            five.append(i == 0 ? "" : ",").append("\"shape_").append(i)
                    .append("\": {\"texture\": \"minecraft:block/lava_still\"}");
        }
        assertTrue(refused(five.append("}").toString()).contains("at most 4"));
        // one picture played two ways
        refused("{\"shape_a\": {\"texture\": \"flow.png\", \"animation\": {\"frametime\": 2}},"
                + " \"shape_b\": {\"texture\": \"flow.png\", \"animation\": {\"frametime\": 3}}}");
    }

    @Test
    void theModelsGroupsAreReadWithWhatTheyHangOn() {
        Map<String, ShapeModel.Group> groups = read(model(group("shape_xp", "Mag", CUBE, TURNED)));
        assertEquals(Set.of("shape_xp"), groups.keySet());
        ShapeModel.Group g = groups.get("shape_xp");
        assertEquals("Mag", g.bone());
        assertEquals(2, g.cubes().size());
        Shape.Cube cube = g.cubes().get(0);
        assertEquals(-0.05f, cube.inflate());
        assertFalse(cube.turned());
        Shape.Cube turned = g.cubes().get(1);
        assertTrue(turned.turned());
        assertEquals(45, turned.rz());
        assertEquals(-0.06f, turned.px());
    }

    @Test
    void aGroupThatIsNoShapesOrIsTurnedOrHoldsAnotherIsRefused() {
        assertTrue(refusedModel(model(group("shape_xp", "Mag", CUBE), group("shape_in", "shape_xp", CUBE)))
                .contains("holds cubes only"));
        assertTrue(refusedModel(model("{\"name\": \"shape_xp\", \"parent\": \"Mag\", \"rotation\": [0, 10, 0], "
                + "\"cubes\": [" + CUBE + "]}")).contains("turned itself"));
        // a group not turned may say so
        assertEquals(1, read(model("{\"name\": \"shape_xp\", \"parent\": \"Mag\", \"rotation\": [0, 0, 0], "
                + "\"cubes\": [" + CUBE + "]}")).size());
        assertTrue(refusedModel(model(group("xp", "Mag", CUBE))).contains("no shape's"));
        assertTrue(refusedModel(model(group("shape_" + "x".repeat(40), "Mag", CUBE))).contains("no shape's"));
        assertTrue(refusedModel(model(group("shape_xp", null, CUBE))).contains("not inside any part"));
        assertTrue(refusedModel(model(group("shape_xp", "Mag"))).contains("0 cubes"));
        assertTrue(refusedModel(model(group("shape_xp", "Mag", CUBE), group("shape_xp", "Body", CUBE)))
                .contains("two groups"));
        // a bone's name is no more than one can be
        refusedModel(model(group("shape_xp", "M".repeat(65), CUBE)));
        refusedModel(model(group("shape_xp", "Mag/../x", CUBE)));
    }

    @Test
    void cubesAndGroupsAreAtMostAsManyAsAFinishMayHave() {
        String[] seventeen = new String[17];
        Arrays.fill(seventeen, CUBE);
        assertTrue(refusedModel(model(group("shape_xp", "Mag", seventeen))).contains("1 to 16"));
        String[] sixteen = Arrays.copyOf(seventeen, 16);
        String[] two = Arrays.copyOf(seventeen, 2);
        assertEquals(2, read(model(group("shape_a", "Mag", sixteen), group("shape_b", "Mag", sixteen))).size());
        assertTrue(refusedModel(model(group("shape_a", "Mag", sixteen), group("shape_b", "Mag", sixteen),
                group("shape_c", "Mag", two))).contains("34 cubes together"));
        String[] five = new String[5];
        for (int i = 0; i < 5; i++) {
            five[i] = group("shape_" + i, "Mag", CUBE);
        }
        assertTrue(refusedModel(model(five)).contains("5 groups"));
        byte[] large = new byte[ShapeModel.MAX_FILE + 1];
        Arrays.fill(large, (byte) ' ');
        assertThrows(IllegalArgumentException.class, () -> ShapeModel.read(large));
    }

    @Test
    void cubesOfNumbersNoModelHasAreRefused() {
        for (String bad : new String[]{
                "{\"origin\": [1e9, 0, 0], \"size\": [1, 1, 1]}",
                "{\"origin\": [120, 0, 0], \"size\": [10, 1, 1]}",
                "{\"origin\": [0, 0, 0], \"size\": [0, 1, 1]}",
                "{\"origin\": [0, 0, 0], \"size\": [65, 1, 1]}",
                "{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"inflate\": 5}",
                "{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"inflate\": -0.5}",
                "{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"pivot\": [0, 0, 0], \"rotation\": [0, 361, 0]}",
                "{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"rotation\": [0, 45, 0]}",
                "{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"pivot\": [0, 200, 0]}",
                "{\"origin\": [0, 0], \"size\": [1, 1, 1]}",
                "{\"origin\": [0, \"x\", 0], \"size\": [1, 1, 1]}",
                "{\"origin\": [0, 0, 0], \"size\": [1, 1e400, 1]}",
                "{\"size\": [1, 1, 1]}",
                "[1, 2, 3]"}) {
            String why = refusedModel(model(group("shape_xp", "Mag", bad)));
            assertTrue(why.startsWith("shape_xp, cube 1: "), why);
        }
        // NaN, which JSON cannot say, is refused all the same where a cube is made
        assertThrows(IllegalArgumentException.class, () -> new Shape.Cube(Float.NaN, 0, 0, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new Shape.Cube(0, 0, 0, 1, 1, 1, 0, 0, 0, 0, Float.POSITIVE_INFINITY, 0, 0));
        // nor is a file that is no model read
        refusedModel("{\"minecraft:geometry\": 3}");
        refusedModel("not json");
    }

    @Test
    void theShapesAreTakenOutOfTheModelAsBlockbenchSavedIt() {
        String saved = "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": "
                + "{\"identifier\": \"geometry.p90\", \"texture_width\": 256}, \"bones\": ["
                + "{\"name\": \"root\", \"pivot\": [0, 0, 0]},"
                + "{\"name\": \"Mag\", \"parent\": \"root\", \"pivot\": [0.25, 8, 8], \"cubes\": [" + CUBE + "]},"
                + "{\"name\": \"shape_xp\", \"parent\": \"Mag\", \"pivot\": [0, 0, 0], \"cubes\": [" + CUBE + ", "
                + TURNED + "]},"
                + "{\"name\": \"shape_inner\", \"parent\": \"shape_xp\", \"pivot\": [0, 0, 0], \"cubes\": [" + CUBE
                + "]}]}]}";
        String file = ShapeModel.extract(saved);
        assertNotNull(file);
        JsonObject o = JsonParser.parseString(file).getAsJsonObject();
        // only the shapes, without what an editor writes that is not read (uv)
        assertFalse(file.contains("\"uv\""));
        assertFalse(file.contains("root"));
        assertEquals(2, o.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")
                .size());
        // a group inside a shape's is taken too: so that it is said to be wrong when the file is read
        assertTrue(refusedModel(file).contains("holds cubes only"));
        // without the inner one it reads
        String fine = ShapeModel.extract(saved.replace("\"shape_inner\", \"parent\": \"shape_xp\"",
                "\"other\", \"parent\": \"root\""));
        assertEquals(2, read(fine).get("shape_xp").cubes().size());
        // a model without shapes has no file
        assertNull(ShapeModel.extract("{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"bones\": ["
                + "{\"name\": \"Mag\", \"cubes\": [" + CUBE + "]}]}]}"));
        assertThrows(IllegalArgumentException.class, () -> ShapeModel.extract("{\"minecraft:geometry\": "));
    }

    @Test
    void onlyTheGroupsFinishJsonListsAreReadAndTheOthersAreOnlyNamed() {
        String[] seventeen = new String[17];
        Arrays.fill(seventeen, CUBE);
        String file = model(group("shape_xp", "Mag", CUBE),
                group("shape_empty", "Mag"),
                "{\"name\": \"shape_turned\", \"parent\": \"Mag\", \"rotation\": [0, 10, 0], \"cubes\": [" + CUBE + "]}",
                group("shape_inner", "shape_xp", CUBE),
                group("shape_many", "Mag", seventeen),
                group("shape_xp2", null, CUBE),
                group("shape_other", "Mag", CUBE), group("shape_other", "Body", CUBE),
                "{\"name\": {\"not\": \"a name\"}, \"cubes\": []}",
                "{\"cubes\": []}");
        ShapeModel.Read read = ShapeModel.read(file.getBytes(StandardCharsets.UTF_8), Set.of("shape_xp"));
        assertEquals(Set.of("shape_xp"), read.groups().keySet());
        assertEquals(List.of("shape_empty", "shape_turned", "shape_inner", "shape_many", "shape_xp2", "shape_other"),
                read.others());
        // nothing listed: nothing read, everything named
        assertEquals(Map.of(), ShapeModel.read(file.getBytes(StandardCharsets.UTF_8), Set.of()).groups());
        // a group listed is checked as ever
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ShapeModel.read(
                file.getBytes(StandardCharsets.UTF_8), Set.of("shape_turned"))).getMessage().contains("turned itself"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ShapeModel.read(
                file.getBytes(StandardCharsets.UTF_8), Set.of("shape_other"))).getMessage().contains("two groups"));
        // and the file as a whole
        assertThrows(IllegalArgumentException.class, () -> ShapeModel.read("not json".getBytes(StandardCharsets.UTF_8),
                Set.of()));
        byte[] large = new byte[ShapeModel.MAX_FILE + 1];
        Arrays.fill(large, (byte) ' ');
        assertThrows(IllegalArgumentException.class, () -> ShapeModel.read(large, Set.of()));
    }

    @Test
    void aFinishFolderReadsTheGroupsItsShapesListAndNamesTheOthers(@org.junit.jupiter.api.io.TempDir
                                                                   java.nio.file.Path dir) throws Exception {
        assertEquals(ShapeModel.Read.NONE, CustomFinish.readGroups(dir, parse(XP)));
        java.nio.file.Files.writeString(dir.resolve(ShapeModel.FILE), model(group("shape_xp", "Mag", CUBE),
                "{\"name\": \"shape_turned\", \"parent\": \"Mag\", \"rotation\": [0, 10, 0], \"cubes\": [" + CUBE
                        + "]}"));
        ShapeModel.Read read = CustomFinish.readGroups(dir, parse(XP));
        assertEquals(Set.of("shape_xp"), read.groups().keySet());
        assertEquals(List.of("shape_turned"), read.others());
        assertEquals(List.of("shape_xp", "shape_turned"), CustomFinish.readGroups(dir, List.of()).others());
    }

    @Test
    void namesThatAreNoNamesAreRefusedInWordsAndLongOnesShortened() {
        String why = refusedModel(model("{\"name\": {\"a\": 1}, \"parent\": \"Mag\", \"cubes\": [" + CUBE + "]}"));
        assertTrue(why.contains("without a name"), why);
        why = refusedModel(model("{\"name\": \"shape_xp\", \"parent\": {\"a\": 1}, \"cubes\": [" + CUBE + "]}"));
        assertTrue(why.contains("save the model in Blockbench again"), why);
        why = refusedModel(model("{\"name\": \"shape_xp\", \"parent\": [\"Mag\"], \"cubes\": [" + CUBE + "]}"));
        assertTrue(why.contains("shape_xp"), why);
        // a parent that is null is no parent
        why = refusedModel(model("{\"name\": \"shape_xp\", \"parent\": null, \"cubes\": [" + CUBE + "]}"));
        assertTrue(why.contains("not inside any part"), why);
        String longName = "shape_" + "x".repeat(5000);
        why = refusedModel(model(group(longName, "Mag", CUBE)));
        assertTrue(why.length() < 400, why);
        why = refusedModel(model(group("shape_xp", "Mag" + "g".repeat(5000), CUBE)));
        assertTrue(why.length() < 400, why);
        why = refusedModel(model(group("shape_xp", "shape_" + "y".repeat(5000), CUBE),
                group("shape_" + "y".repeat(5000), "Mag", CUBE)));
        assertTrue(why.length() < 400, why);
        why = refused("{\"shape_" + "z".repeat(5000) + "\": {\"texture\": \"minecraft:block/lava_still\"}}");
        assertTrue(why.length() < 400, why);
        // an editor's model with such names is taken out as far as it can be, never thrown at
        String saved = "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"bones\": ["
                + "{\"name\": {\"a\": 1}, \"cubes\": []}, {\"name\": \"Mag\", \"parent\": [1]},"
                + "{\"name\": \"shape_xp\", \"parent\": \"Mag\", \"cubes\": [" + CUBE + "]}]}]}";
        assertEquals(1, read(ShapeModel.extract(saved)).size());
    }

    @Test
    void aGroupMeantAsAShapeAndNamedInCapitalsIsFound() {
        String saved = "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"bones\": ["
                + "{\"name\": \"Mag\"}, {\"name\": \"Shape_xp\", \"parent\": \"Mag\", \"cubes\": [" + CUBE + "]},"
                + "{\"name\": \"SHAPE_glow\", \"parent\": \"Mag\"}, {\"name\": \"shape_ok\", \"parent\": \"Mag\"},"
                + "{\"name\": \"shapes\", \"parent\": \"Mag\"}, {\"name\": \"shap\"}]}]}";
        assertEquals(List.of("Shape_xp", "SHAPE_glow"), ShapeModel.miscased(saved));
        assertEquals(List.of(), ShapeModel.miscased("not a model"));
    }

    @Test
    void aShapeFinishJsonListsWithoutItsGroupIsSaidByName() {
        Map<String, ShapeModel.Group> groups = read(model(group("shape_xp", "Mag", CUBE)));
        Shape.Ungrouped e = assertThrows(Shape.Ungrouped.class, () -> Shape.read(
                parse("{\"shape_xq\": {\"texture\": \"minecraft:block/lava_still\"}}"), groups, Map.of()));
        assertTrue(e.getMessage().contains("The closest name is shape_xp"), e.getMessage());
        assertThrows(Shape.Ungrouped.class, () -> Shape.read(parse(XP), Map.of(), Map.of()));
    }

    @Test
    void whatAShapeSaysToNoPurposeIsToldAndItIsReadBack() {
        List<String> said = FinishReport.unknownFields(JsonParser.parseString("""
                {"v": 1, "shapes": {"shape_xp": {"texture": "minecraft:block/lava_still", "lihgt": 15,
                                                 "animation": {"frametime": 2}}}}""").getAsJsonObject());
        assertEquals(2, said.size(), said.toString());
        assertTrue(said.stream().anyMatch(r -> r.startsWith("\"lihgt\" in shape_xp of \"shapes\"")
                && r.endsWith("The closest name is light")), said.toString());
        assertTrue(said.stream().anyMatch(r -> r.startsWith("\"animation\" in shape_xp of \"shapes\" does nothing")),
                said.toString());
        int[] paint = new int[64 * 64];
        Arrays.fill(paint, 0xFF2060C0);
        JsonObject json = JsonParser.parseString("{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:p90\", \"shapes\": "
                + XP + "}").getAsJsonObject();
        CustomFinish finish = CustomFinish.parse("xp", json, CustomFinish.SWATCH,
                new int[CustomFinish.SWATCH * CustomFinish.SWATCH], Picture.of("ak47_full_12", 64, 64, paint), null,
                null, null, new Shape.Folder(read(model(group("shape_xp", "Mag", CUBE, TURNED))), Map.of()));
        String read = FinishReport.read(finish, paint, null, null, null, null, null,
                texture -> texture.equals("minecraft:block/lava_still") ? 20 : -1);
        assertTrue(read.contains(". shapes: shape_xp 2 cubes on Mag, minecraft:block/lava_still, 20 frames, "
                + "2 colours, scale 1, light 15"), read);
    }

    // what travels

    private static Tiling.Strip strip(int seed, int side, int frames) {
        int[] argb = new int[side * side * frames];
        Random random = new Random(seed);
        for (int i = 0; i < argb.length; i++) {
            argb[i] = random.nextInt();
        }
        return Tiling.Strip.of(side, side, frames, 2, false, new int[0], new int[0], argb);
    }

    private static Shape shape(String name, String texture, Tiling.Strip strip) {
        return new Shape(name, "Mag", List.of(new Shape.Cube(0, 8, 0, 1, 1, 10, -0.05f),
                new Shape.Cube(0, 8, 0, 0.2f, 0.1f, 11, 0, 0, 8, 5, 0, 0, 45)), texture, strip,
                strip == null ? null : new int[]{0x103010, 0x80FF80}, 4, 15);
    }

    /** A painted finish with these tiles and shapes. */
    private static CustomLook painted(List<Tiling> tilings, List<Shape> shapes) {
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF2060C0);
        byte[] which = new byte[argb.length];
        byte[] shade = new byte[argb.length];
        for (int t = 0; t < tilings.size(); t++) {
            which[t] = (byte) (t + 1);
            shade[t] = (byte) 255;
        }
        Picture picture = tilings.isEmpty() ? Picture.of("ak47_full_12", 64, 64, argb)
                : Picture.of("ak47_full_12", 64, 64, argb, null, null, null, which, shade);
        return new CustomLook(CustomLook.PREFIX + "xp", Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], picture, null,
                List.of(), 0, Reactions.NONE, null, tilings, shapes);
    }

    private static CustomLook sendLook(LookInbox inbox, CustomLook look) {
        assertNull(inbox.look(look.carrier(), Picture.Head.of(look.picture())));
        List<byte[]> parts = PictureParts.split(look);
        CustomLook whole = null;
        for (int i = 0; i < parts.size(); i++) {
            assertNull(whole);
            whole = inbox.part(look.look(), i, parts.get(i));
        }
        return whole;
    }

    @Test
    void aShapesOwnFramesComeAfterTheTilesAndAPictureBothTakeOnce() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        Tiling.Strip flow = strip(1, 8, 3);
        Tiling.Strip glow = strip(2, 16, 2);
        CustomLook sent = painted(List.of(new Tiling("a.png", "flow.png", flow, null, 4)),
                List.of(shape("shape_xp", "flow.png", flow), shape("shape_glow", "glow.png", glow),
                        shape("shape_lava", "minecraft:block/lava_still", null)));
        // flow.png once, glow.png after it
        assertEquals(List.of(flow, glow), sent.strips());
        assertEquals(sent.picture().packed().length + flow.size() + glow.size(), CustomFinish.packed(sent));
        CustomLook carrier = sent.carrier();
        assertFalse(carrier.carriesPictures());
        assertNull(carrier.shapes().get(1).strip().packed());
        CustomLook got = sendLook(inbox, sent);
        assertNotNull(got);
        assertEquals(sent.shapes(), got.shapes());
        assertArrayEquals(glow.argb(), got.shapes().get(1).strip().argb());
        assertTrue(got.tilings().get(0).strip() == got.shapes().get(0).strip(), "unpacked once, taken by both");
    }

    @Test
    void theShapesFramesCountWithTheTiles() {
        Tiling.Strip big = strip(1, 64, 9);
        // the most a finish may have, in one picture
        assertEquals(1, painted(List.of(), List.of(shape("shape_a", "big.png", big))).strips().size());
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> painted(List.of(new Tiling("a.png", "big.png", big, null, 4)),
                        List.of(shape("shape_a", "other.png", strip(2, 64, 9)))));
        assertTrue(e.getMessage().contains("pixels together"), e.getMessage());
        // one picture said to be two sets of frames
        assertThrows(IllegalArgumentException.class, () -> painted(List.of(new Tiling("a.png", "big.png", big,
                null, 4)), List.of(shape("shape_a", "big.png", strip(3, 8, 1)))));
        // two of one name, and more cubes than a finish may have
        assertThrows(IllegalArgumentException.class, () -> painted(List.of(),
                List.of(shape("shape_a", "minecraft:block/lava_still", null),
                        shape("shape_a", "minecraft:block/lava_still", null))));
        List<Shape.Cube> sixteen = java.util.Collections.nCopies(16, new Shape.Cube(0, 0, 0, 1, 1, 1, 0));
        Shape full = new Shape("shape_a", "Mag", sixteen, "minecraft:block/lava_still", null, null, 4, 0);
        Shape fullToo = new Shape("shape_b", "Mag", sixteen, "minecraft:block/lava_still", null, null, 4, 0);
        Shape one = new Shape("shape_c", "Mag", sixteen.subList(0, 1), "minecraft:block/lava_still", null, null, 4,
                0);
        assertEquals(2, painted(List.of(), List.of(full, fullToo)).shapes().size());
        assertThrows(IllegalArgumentException.class, () -> painted(List.of(), List.of(full, fullToo, one)));
    }

    @Test
    void aShapeIsOnlyAPaintedFinishes() {
        CustomLook painted = painted(List.of(), List.of(shape("shape_lava", "minecraft:block/lava_still", null)));
        CustomLook pattern = new CustomLook(painted.look(), Map.of(), true, false, CustomLook.DEFAULT_PIXEL,
                List.of(), null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], null, null,
                List.of(), 0, Reactions.NONE, null, List.of(), painted.shapes());
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        assertThrows(IllegalArgumentException.class, () -> inbox.look(pattern, null));
        // and finish.json says so of a pattern
        JsonObject json = JsonParser.parseString("{\"name\": \"x\", \"shapes\": " + XP + "}").getAsJsonObject();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("xp",
                json, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], null, null, null, null,
                null));
        assertTrue(e.getMessage().contains("\"shapes\" is for a finish painted"), e.getMessage());
    }

    @Test
    void aPaintedFinishTakesItsShapesFromItsFolder() {
        int[] paint = new int[64 * 64];
        Arrays.fill(paint, 0xFF2060C0);
        Picture picture = Picture.of("ak47_full_12", 64, 64, paint);
        JsonObject json = JsonParser.parseString("{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"shapes\": " + XP + "}")
                .getAsJsonObject();
        Map<String, ShapeModel.Group> groups = read(model(group("shape_xp", "Mag", CUBE, TURNED)));
        CustomLook look = CustomFinish.parse("xp", json, CustomFinish.SWATCH,
                new int[CustomFinish.SWATCH * CustomFinish.SWATCH], picture, null, null, null,
                new Shape.Folder(groups, Map.of())).look();
        assertEquals(1, look.shapes().size());
        assertEquals(2, look.shapes().get(0).cubes().size());
        assertEquals(15, look.shapes().get(0).light());
        // listed, and not in the model
        assertThrows(Shape.Ungrouped.class, () -> CustomFinish.parse("xp", json, CustomFinish.SWATCH,
                new int[CustomFinish.SWATCH * CustomFinish.SWATCH], picture, null, null, null, Shape.Folder.NONE));
        // a picture of marks for tiles is no shape's frames
        JsonObject both = JsonParser.parseString("{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"tiles\": [{\"marks\": "
                + "\"xp.png\", \"texture\": \"minecraft:block/lava_still\"}], \"shapes\": {\"shape_xp\": "
                + "{\"texture\": \"xp.png\"}}}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.checkShared(
                Tiling.parseAll(both.get("tiles"), CustomFinish.RESERVED),
                Shape.parseAll(both.get("shapes"), CustomFinish.RESERVED)));
    }
}
