package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioWorkTest {
    private static final String GEO = """
            {"format_version": "1.12.0", "minecraft:geometry": [{
              "description": {"identifier": "geometry.unknown", "texture_width": 256, "texture_height": 256},
              "bones": [{"name": "root", "pivot": [0, 0, 0]}]}]}
            """;
    private static final String GUN = "tacz:ak47";

    private long clock = 1_700_000_000_000L;

    private static Layouts layouts() throws IOException {
        return Layouts.load("1.2.0");
    }

    private static int[] ownTexture(int[] size) {
        int[] own = new int[size[0] * size[1]];
        for (int i = 0; i < own.length; i++) {
            // solid on the left, bare on the right, as a gun's texture has both
            own[i] = i % size[0] < size[0] / 2 ? 0xFF303840 + (i % 7) : 0;
        }
        return own;
    }

    private StudioWork start(Path dir, String name) throws IOException, StudioWork.Refused {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        return StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, name, GUN, GEO,
                ownTexture(size), size[0], size[1]);
    }

    /** Saves the texture as an editor would, at a time of its own, so that the change is seen whatever the clock. */
    private void save(Path texture, BufferedImage image) throws IOException {
        ImageIO.write(image, "png", texture.toFile());
        clock += 5000;
        Files.setLastModifiedTime(texture, FileTime.fromMillis(clock));
    }

    /** Looks until the change has settled and been read. */
    private static StudioWork.Seen settle(StudioWork work) {
        StudioWork.Seen first = work.poll();
        return first != null ? first : work.poll();
    }

    private static String refusal(org.junit.jupiter.api.function.Executable run) {
        return assertThrows(StudioWork.Refused.class, run).note().key();
    }

    /** The default pack's table with {@code near} (and {@code far}) added to the AK's layout, as if a release had it. */
    private static Layouts withKeys(String near, String far) throws IOException {
        JsonObject table;
        JsonObject regions;
        try (var in = StudioWorkTest.class.getResourceAsStream("/assets/taczspray/finishes/layouts.json");
             var rin = StudioWorkTest.class.getResourceAsStream("/assets/taczspray/finishes/regions.json")) {
            table = JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
            regions = JsonParser.parseReader(new java.io.InputStreamReader(rin,
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
        JsonObject entry = table.getAsJsonObject("layouts").getAsJsonObject(layouts().of(GUN));
        com.google.gson.JsonArray from = new com.google.gson.JsonArray();
        from.add("test");
        if (near != null) {
            entry.getAsJsonObject("near_keys").add(near, from);
        }
        if (far != null) {
            entry.getAsJsonObject("far_keys").add(far, from);
        }
        return Layouts.of(regions, table, "1.2.0");
    }

    private static io.github.ryukadev.taczspray.region.LayoutKey.Keys keys(StudioWork.Model near,
                                                                           StudioWork.Model far) {
        return io.github.ryukadev.taczspray.region.LayoutKey.ofFiles(
                near.geoJson().getBytes(java.nio.charset.StandardCharsets.UTF_8), near.width(), near.height(),
                far == null ? null : far.geoJson().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                far == null ? 0 : far.width(), far == null ? 0 : far.height());
    }

    /**
     * A gun pack's model whose texture is laid out otherwise than the default pack's is no reason to refuse: it is
     * said how it is laid out, and whether as the layout's guns are.
     */
    @Test
    void howAGunIsLaidOutIsFoundNotRefused() throws Exception {
        Layouts shipped = layouts();
        String layout = shipped.of(GUN);
        int[] size = shipped.size(layout);
        StudioWork.Model model = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        // GEO is no gun of the default packs: laid out as none of them
        StudioWork.Laid laid = StudioWork.checkLaidOut(shipped, GUN, layout, model, null);
        assertFalse(laid.nearFits());
        assertTrue(laid.farFits(), "no far model here: nothing of it to leave out");
        assertEquals(keys(model, null), laid.keys());
        // a table that has this model's key for the layout has it fit
        assertTrue(StudioWork.checkLaidOut(withKeys(laid.keys().near(), null), GUN, layout, model, null).nearFits());

        // a far model laid out otherwise than the layout's far models is found so, the near one apart
        int[] farSize = shipped.farSize(layout);
        StudioWork.Model far = new StudioWork.Model(GEO, new int[farSize[0] * farSize[1]], farSize[0], farSize[1]);
        StudioWork.Laid both = StudioWork.checkLaidOut(withKeys(laid.keys().near(), null), GUN, layout, model, far);
        assertTrue(both.nearFits());
        assertFalse(both.farFits());
        assertTrue(StudioWork.checkLaidOut(withKeys(null, both.keys().far()), GUN, layout, model, far).farFits());

        // a model that does not read is told, not thrown
        StudioWork.Model broken = new StudioWork.Model("{", ownTexture(size), size[0], size[1]);
        assertEquals("taczspray.studio.failed",
                refusal(() -> StudioWork.checkLaidOut(shipped, GUN, layout, broken, null)));
    }

    /** Paints one red pixel at (x, y) of a work folder's texture and has the painting read it. */
    private void paintOne(StudioWork work, Path texture, int x, int y) throws IOException {
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(x, y, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
    }

    private static JsonObject finishJson(Path dir, String name) throws IOException {
        return JsonParser.parseString(Files.readString(dir.resolve("finishes").resolve(name).resolve("finish.json")))
                .getAsJsonObject();
    }

    /**
     * A gun pack that lays the gun out otherwise is painted on all the same, on its own paper, which finish.json is
     * started with and the painting shown says; and it is told. Opened again where the gun is laid out otherwise
     * still (another pack, or none), it is refused; where it is laid out as it was painted, it opens.
     */
    @Test
    void aGunLaidOutOtherwiseIsPaintedOnItsOwnPaper(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        String layout = layouts.of(GUN);
        int[] size = layouts.size(layout);
        StudioWork.Model model = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        StudioWork.Laid laid = StudioWork.checkLaidOut(layouts, GUN, layout, model, null);
        assertFalse(laid.nearFits());
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, layouts, "own", GUN, model, null, laid);
        assertEquals(List.of(StudioWork.Note.of("taczspray.studio.own_model", GUN)), work.opening());
        paintOne(work, studio.resolve("own/" + StudioFiles.TEXTURE), 12, 5);
        JsonObject paper = finishJson(dir, "own").getAsJsonObject("paper");
        assertEquals(laid.keys().near(), paper.get("near").getAsString());
        assertFalse(paper.has("far"), "no far model, no far paper");
        assertEquals(laid.keys().near(), work.look().picture().paper(), "the painting shown is on that paper too");
        CustomFinish served = CustomFinish.readAll(finishes, layouts).get(0);
        assertEquals(laid.keys().near(), served.look().picture().paper(), "and the one a server reads");

        // the gun laid out otherwise again (another pack): refused, the layout here being the painting's
        StudioWork.Laid otherwise = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys("0".repeat(64), null), false, true);
        assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(studio, finishes, layouts, "own",
                gun -> null, (gun, l) -> otherwise)));
        // as the default pack lays it out (the pack taken out): refused too, as the painting is not drawn there
        StudioWork.Laid official = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys(officialNear(layouts), null), true, true);
        assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(studio, finishes, layouts, "own",
                gun -> null, (gun, l) -> official)));
        // on the pack it was painted on: it opens, says nothing more, and the painting shown keeps its paper
        StudioWork again = StudioWork.open(studio, finishes, layouts, "own", gun -> null, (gun, l) -> laid);
        assertEquals(List.of(), again.opening());
        paintOne(again, studio.resolve("own/" + StudioFiles.TEXTURE), 13, 5);
        assertEquals(laid.keys().near(), again.look().picture().paper());

        // started on a pack and opened before anything was painted: the work folder keeps the paper, by which a
        // gun laid out as the default pack lays it out is not the one it was started on
        StudioWork bare = StudioWork.start(studio, finishes, layouts, "bare", GUN, model, null, laid);
        assertFalse(Files.exists(finishes.resolve("bare/finish.json")));
        assertNotNull(bare);
        assertNotNull(StudioWork.open(studio, finishes, layouts, "bare", gun -> null, (gun, l) -> laid));
        assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(studio, finishes, layouts, "bare",
                gun -> null, (gun, l) -> otherwise)));
        assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(studio, finishes, layouts, "bare",
                gun -> null, (gun, l) -> official)));
        assertFalse(Files.exists(finishes.resolve("bare/finish.json")), "a refused opening writes nothing");
    }

    /** A near key the default gun pack's AK is laid out as. */
    private static String officialNear(Layouts layouts) throws IOException {
        return new java.util.TreeSet<>(layouts.nearKeys(layouts.of(GUN))).first();
    }

    /** Every file under a folder with its bytes, to tell that nothing was written. */
    private static java.util.Map<String, String> files(Path folder) throws IOException {
        java.util.Map<String, String> out = new java.util.TreeMap<>();
        if (!Files.exists(folder)) {
            return out;
        }
        try (var all = Files.walk(folder)) {
            for (Path f : all.filter(Files::isRegularFile).toList()) {
                out.put(folder.relativize(f).toString(), java.util.HexFormat.of().formatHex(
                        java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f))));
            }
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    /**
     * The paper a painting goes by is its finish.json's once there is one, as the game goes by it: one taken out of
     * finish.json by hand is none, whatever the work folder was started on.
     */
    @Test
    void finishJsonsPaperIsThePaintings(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        StudioWork.Model model = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        StudioWork.Laid laid = StudioWork.checkLaidOut(layouts, GUN, layouts.of(GUN), model, null);
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, layouts, "own", GUN, model, null, laid);
        paintOne(work, studio.resolve("own/" + StudioFiles.TEXTURE), 12, 5);
        Path json = finishes.resolve("own/finish.json");
        JsonObject edited = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
        edited.remove("paper");
        Files.writeString(json, edited.toString());
        // no paper: the painting is the default pack's, which the pack it was started on does not lay out
        assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(studio, finishes, layouts, "own",
                gun -> null, (gun, l) -> laid)));
        StudioWork.Laid official = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys(officialNear(layouts), null), true, true);
        StudioWork again = StudioWork.open(studio, finishes, layouts, "own", gun -> null, (gun, l) -> official);
        paintOne(again, studio.resolve("own/" + StudioFiles.TEXTURE), 13, 5);
        assertNull(again.look().picture().paper());
    }

    /**
     * A finish.json that does not read says nothing of the paper the painting is on: the work folder's is gone by, so
     * that a mistake made editing the file does not refuse the painting as laid out otherwise; it opens to have the
     * mistake put right, and the mistake is told.
     */
    @Test
    void aFinishJsonThatDoesNotReadIsToBePutRight(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        StudioWork.Model model = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        StudioWork.Laid laid = StudioWork.checkLaidOut(layouts, GUN, layouts.of(GUN), model, null);
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, layouts, "own", GUN, model, null, laid);
        paintOne(work, studio.resolve("own/" + StudioFiles.TEXTURE), 12, 5);
        Path json = finishes.resolve("own/finish.json");
        String good = Files.readString(json);
        StudioWork.Laid official = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys(officialNear(layouts), null), true, true);
        // a comma left out, then a paper written wrongly
        for (String broken : new String[]{good.replace("\"grade\": 5,", "\"grade\": 5"),
                good.replace(laid.keys().near(), "xyz")}) {
            Files.writeString(json, broken);
            StudioWork again = StudioWork.open(studio, finishes, layouts, "own", gun -> null, (gun, l) -> laid);
            assertEquals(List.of(), again.opening());
            Path texture = studio.resolve("own/" + StudioFiles.TEXTURE);
            BufferedImage image = ImageIO.read(texture.toFile());
            image.setRGB(13, 5, 0xFFE02020);
            save(texture, image);
            StudioWork.Seen seen = settle(again);
            assertNotNull(seen);
            assertEquals("taczspray.studio.bad_finish", seen.problem().key());
            assertArrayEquals(broken.getBytes(java.nio.charset.StandardCharsets.UTF_8), Files.readAllBytes(json),
                    "the player's file is left for the player to put right");
            // still the paper it was started on: not opened where the default pack lays the gun out
            assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(studio, finishes, layouts,
                    "own", gun -> null, (gun, l) -> official)));
        }
    }

    /**
     * A painting started before papers were kept, opened and saved again where the gun is laid out as the default
     * pack lays it out: its finish.json is the player's, and stays byte for byte as it was.
     */
    @Test
    void aPaintingWithoutPaperKeepsItsFinishJson(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "old");
        Path texture = dir.resolve("studio/old/" + StudioFiles.TEXTURE);
        paintOne(work, texture, 12, 5);
        Path json = dir.resolve("finishes/old/finish.json");
        assertFalse(Files.readString(json).contains("paper"));
        Files.writeString(json, Files.readString(json).replace("\"grade\": 5", "\"grade\": 4"));
        byte[] before = Files.readAllBytes(json);
        Layouts layouts = layouts();
        StudioWork.Laid official = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys(officialNear(layouts), null), true, true);
        StudioWork again = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts, "old",
                gun -> null, (gun, l) -> official);
        paintOne(again, texture, 13, 5);
        assertArrayEquals(before, Files.readAllBytes(json));
        // nor where how the gun is laid out is not known
        StudioWork third = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts, "old");
        paintOne(third, texture, 14, 5);
        assertArrayEquals(before, Files.readAllBytes(json));
    }

    /**
     * A painting refused once the gun's models are looked at leaves both its folders as they were: not even the marks
     * an opening writes where they are missing.
     */
    @Test
    void aPaintingRefusedAfterTheCheckWritesNothing(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        paintOne(work, dir.resolve("studio/dragon/" + StudioFiles.TEXTURE), 12, 5);
        Files.delete(dir.resolve("studio/dragon/" + StudioFiles.WEAR));
        Files.delete(dir.resolve("studio/dragon/" + StudioFiles.GLASS));
        var studioBefore = files(dir.resolve("studio"));
        var finishesBefore = files(dir.resolve("finishes"));
        StudioWork.Laid otherwise = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys("0".repeat(64), null), false, true);
        assertEquals("taczspray.studio.other_model", refusal(() -> StudioWork.open(dir.resolve("studio"),
                dir.resolve("finishes"), layouts(), "dragon", gun -> null, (gun, l) -> otherwise)));
        assertEquals("taczspray.studio.other_layout", refusal(() -> StudioWork.open(dir.resolve("studio"),
                dir.resolve("finishes"), Layouts.load("1.1.8"), "dragon", gun -> null, (gun, l) -> otherwise)));
        assertEquals(studioBefore, files(dir.resolve("studio")));
        assertEquals(finishesBefore, files(dir.resolve("finishes")));
    }

    /**
     * A painting for a layout of another size (the M4A1's texture is 512 on TaCZ 1.1.8 and 256 on 1.2) is another
     * release's: refused as one before the gun's texture is looked at, which a pack would be blamed for.
     */
    @Test
    void anotherReleasesLayoutOfAnotherSizeIsOtherLayout(@TempDir Path dir) throws Exception {
        String gun = "tacz:m4a1";
        Layouts older = Layouts.load("1.1.8");
        Layouts newer = Layouts.load("1.2.0");
        int[] size = older.size(older.of(gun));
        assertFalse(java.util.Arrays.equals(size, newer.size(newer.of(gun))));
        StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), older, "m4", gun, GEO, ownTexture(size),
                size[0], size[1]);
        assertEquals("taczspray.studio.other_layout", refusal(() -> StudioWork.open(dir.resolve("studio"),
                dir.resolve("finishes"), newer, "m4", g -> null, (g, l) -> {
                    throw new StudioWork.Refused(StudioWork.Note.of("taczspray.studio.other_texture", 0, 0, 0, 0));
                })));
    }

    /**
     * A far model laid out otherwise than the default pack's when the painting is started is the painting's own, as
     * the near one is: it is painted, its paper written, and the player told once that the painting is the model's
     * here.
     */
    @Test
    void aFarModelLaidOutOtherwiseAtTheStartIsPaintedOnItsOwnPaper(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        String layout = layouts.of(GUN);
        int[] size = layouts.size(layout);
        int[] farSize = layouts.farSize(layout);
        int[] farOwn = new int[farSize[0] * farSize[1]];
        java.util.Arrays.fill(farOwn, 0xFF505860);
        StudioWork.Model near = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        StudioWork.Model far = new StudioWork.Model(GEO, farOwn, farSize[0], farSize[1]);
        io.github.ryukadev.taczspray.region.LayoutKey.Keys keys = keys(near, far);
        // the near model as the default pack's, the far one otherwise
        StudioWork.Laid laid = StudioWork.checkLaidOut(withKeys(keys.near(), null), GUN, layout, near, far);
        assertTrue(laid.nearFits());
        assertFalse(laid.farFits());
        Path studio = dir.resolve("studio");
        StudioWork work = StudioWork.start(studio, dir.resolve("finishes"), withKeys(keys.near(), null), "dragon", GUN,
                near, far, laid);
        assertEquals(List.of(StudioWork.Note.of("taczspray.studio.own_model", GUN)), work.opening());
        assertNotNull(work.farModel());
        paintOne(work, studio.resolve("dragon/" + StudioFiles.TEXTURE), 12, 5);
        JsonObject paper = finishJson(dir, "dragon").getAsJsonObject("paper");
        assertEquals(keys.near(), paper.get("near").getAsString());
        assertEquals(keys.far(), paper.get("far").getAsString());
    }

    /**
     * A session without the far model, for whatever reason (here the work folder's copy of the far model's own
     * texture is gone), leaves the far pictures in the finish folder alone.
     */
    @Test
    void aSessionWithoutTheFarModelLeavesTheFarPicturesAlone(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        String layout = layouts.of(GUN);
        int[] size = layouts.size(layout);
        int[] farSize = layouts.farSize(layout);
        int[] farOwn = new int[farSize[0] * farSize[1]];
        java.util.Arrays.fill(farOwn, 0xFF505860);
        StudioWork.Model far = new StudioWork.Model(GEO, farOwn, farSize[0], farSize[1]);
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, layouts, "dragon", GUN,
                new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]), far, null);
        Path farTexture = studio.resolve("dragon/" + StudioFiles.FAR_TEXTURE);
        BufferedImage farImage = ImageIO.read(farTexture.toFile());
        farImage.setRGB(3, 4, 0xFF20C0B0);
        save(farTexture, farImage);
        Path farWear = studio.resolve("dragon/" + StudioFiles.FAR_WEAR);
        BufferedImage marks = ImageIO.read(farWear.toFile());
        marks.setRGB(3, 4, 0xFFFFFFFF);
        save(farWear, marks);
        Path texture = studio.resolve("dragon/" + StudioFiles.TEXTURE);
        paintOne(work, texture, 12, 5);
        byte[] farPng = Files.readAllBytes(finishes.resolve("dragon/far.png"));
        byte[] farWearPng = Files.readAllBytes(finishes.resolve("dragon/far_wear.png"));

        Files.delete(studio.resolve("dragon/far_original.png"));
        StudioWork again = StudioWork.open(studio, finishes, layouts, "dragon", g -> far);
        assertNull(again.farModel());
        paintOne(again, texture, 13, 5);
        assertArrayEquals(farPng, Files.readAllBytes(finishes.resolve("dragon/far.png")));
        assertArrayEquals(farWearPng, Files.readAllBytes(finishes.resolve("dragon/far_wear.png")));
        // nor when the paint is taken away
        save(texture, ImageIO.read(studio.resolve("dragon/original.png").toFile()));
        assertNotNull(settle(again));
        assertFalse(Files.exists(finishes.resolve("dragon/paint.png")));
        assertArrayEquals(farPng, Files.readAllBytes(finishes.resolve("dragon/far.png")));
        assertArrayEquals(farWearPng, Files.readAllBytes(finishes.resolve("dragon/far_wear.png")));
    }

    /** Another TaCZ release that lays the gun out otherwise has the painting refused under the name it has there. */
    @Test
    void anotherReleaseLaidOutOtherwiseIsOtherLayout(@TempDir Path dir) throws Exception {
        start(dir, "dragon");
        StudioWork.Laid otherwise = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys("0".repeat(64), null), false, true);
        assertEquals("taczspray.studio.other_layout", refusal(() -> StudioWork.open(dir.resolve("studio"),
                dir.resolve("finishes"), Layouts.load("1.1.8"), "dragon", gun -> null, (gun, l) -> otherwise)));
    }

    /**
     * A painting for a layout another release calls by another name opens where the gun is laid out the same way, and
     * its finish.json keeps the name it was painted for.
     */
    @Test
    void aPaintingOpensUnderAnotherNameWhereTheGunIsLaidOutAlike(@TempDir Path dir) throws Exception {
        String gun = "tacz:mk14";
        Layouts older = Layouts.load("1.1.6");
        Layouts newer = Layouts.load("1.2.0");
        assertEquals("mk14_full_116", older.of(gun));
        assertEquals("mk14_full_12", newer.of(gun));
        assertTrue(newer.sameNear("mk14_full_116", "mk14_full_12"));
        int[] size = older.size("mk14_full_116");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, older, "mk", gun, GEO, ownTexture(size), size[0],
                size[1]);
        paintOne(work, studio.resolve("mk/" + StudioFiles.TEXTURE), 12, 5);
        // the gun here laid out as both releases' default packs lay it out
        String shared = new java.util.TreeSet<>(newer.nearKeys("mk14_full_12")).first();
        assertTrue(newer.fitsNear("mk14_full_116", shared));
        StudioWork.Laid alike = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys(shared, null), true, true);
        StudioWork again = StudioWork.open(studio, finishes, newer, "mk", g -> null, (g, l) -> {
            assertEquals("mk14_full_116", l, "asked of the layout it was painted for");
            return alike;
        });
        assertEquals("mk14_full_116", again.layout());
        paintOne(again, studio.resolve("mk/" + StudioFiles.TEXTURE), 13, 5);
        assertEquals("mk14_full_116", finishJson(dir, "mk").get("layout").getAsString());
        assertEquals(1, CustomFinish.readAll(finishes, newer).size(), "and a server of that release loads it");
        // how the gun is laid out here not known: only a painting for the layout here opens
        assertEquals("taczspray.studio.other_layout", refusal(() -> StudioWork.open(studio, finishes, newer, "mk")));
    }

    /**
     * A far model laid out otherwise is left out of a painting opened again, and the far pictures in the finish folder
     * are neither written nor taken away by its saves: they are kept for the guns they fit.
     */
    @Test
    void aFarModelLaidOutOtherwiseLeavesTheFarPicturesAlone(@TempDir Path dir) throws Exception {
        Layouts shipped = layouts();
        String layout = shipped.of(GUN);
        int[] size = shipped.size(layout);
        int[] farSize = shipped.farSize(layout);
        int[] farOwn = new int[farSize[0] * farSize[1]];
        java.util.Arrays.fill(farOwn, 0xFF505860);
        StudioWork.Model near = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        StudioWork.Model far = new StudioWork.Model(GEO, farOwn, farSize[0], farSize[1]);
        io.github.ryukadev.taczspray.region.LayoutKey.Keys keys = keys(near, far);
        Layouts layouts = withKeys(keys.near(), keys.far());
        StudioWork.Laid laid = StudioWork.checkLaidOut(layouts, GUN, layout, near, far);
        assertTrue(laid.nearFits() && laid.farFits());
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, layouts, "dragon", GUN, near, far, laid);
        assertEquals(List.of(), work.opening());
        assertNotNull(work.farModel());
        Path farTexture = studio.resolve("dragon/" + StudioFiles.FAR_TEXTURE);
        BufferedImage farImage = ImageIO.read(farTexture.toFile());
        farImage.setRGB(3, 4, 0xFF20C0B0);
        save(farTexture, farImage);
        Path farWear = studio.resolve("dragon/" + StudioFiles.FAR_WEAR);
        BufferedImage marks = ImageIO.read(farWear.toFile());
        marks.setRGB(3, 4, 0xFFFFFFFF);
        save(farWear, marks);
        paintOne(work, studio.resolve("dragon/" + StudioFiles.TEXTURE), 12, 5);
        JsonObject paper = finishJson(dir, "dragon").getAsJsonObject("paper");
        assertEquals(keys.near(), paper.get("near").getAsString());
        assertEquals(keys.far(), paper.get("far").getAsString());
        assertEquals(keys.far(), work.look().far().paper());
        byte[] farPng = Files.readAllBytes(finishes.resolve("dragon/far.png"));
        byte[] farWearPng = Files.readAllBytes(finishes.resolve("dragon/far_wear.png"));

        // a pack that lays the far model out otherwise: the far model is left out, and it is told
        StudioWork.Laid farOtherwise = new StudioWork.Laid(
                new io.github.ryukadev.taczspray.region.LayoutKey.Keys(keys.near(), "5".repeat(64)), true, false);
        StudioWork again = StudioWork.open(studio, finishes, shipped, "dragon", g -> far, (g, l) -> farOtherwise);
        assertNull(again.farModel());
        assertEquals(List.of(StudioWork.Note.of("taczspray.studio.other_far", GUN)), again.opening());
        Path texture = studio.resolve("dragon/" + StudioFiles.TEXTURE);
        paintOne(again, texture, 13, 5);
        assertNull(again.look().far());
        assertArrayEquals(farPng, Files.readAllBytes(finishes.resolve("dragon/far.png")), "far.png as it was");
        assertArrayEquals(farWearPng, Files.readAllBytes(finishes.resolve("dragon/far_wear.png")));
        // nor taken away when the paint is
        save(texture, ImageIO.read(studio.resolve("dragon/original.png").toFile()));
        assertNotNull(settle(again));
        assertFalse(Files.exists(finishes.resolve("dragon/paint.png")));
        assertArrayEquals(farPng, Files.readAllBytes(finishes.resolve("dragon/far.png")));
        assertArrayEquals(farWearPng, Files.readAllBytes(finishes.resolve("dragon/far_wear.png")));

        // where it is laid out as finish.json says it was painted on, it is in the painting again
        StudioWork.Laid onPaper = new StudioWork.Laid(keys, false, false);
        assertNotNull(StudioWork.open(studio, finishes, shipped, "dragon", g -> far, (g, l) -> onPaper).farModel());
    }

    /** A painting opened again and refused by the check leaves its folder as it was: nothing is written first. */
    @Test
    void aPaintingRefusedOnOpeningIsLeftAlone(@TempDir Path dir) throws Exception {
        start(dir, "dragon");
        Path folder = dir.resolve("studio/dragon");
        Files.delete(folder.resolve(StudioFiles.WEAR));
        Files.delete(folder.resolve(StudioFiles.GLASS));
        java.util.concurrent.atomic.AtomicReference<String> asked = new java.util.concurrent.atomic.AtomicReference<>();
        assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.open(dir.resolve("studio"),
                dir.resolve("finishes"), layouts(), "dragon", gun -> null, (gun, layout) -> {
                    asked.set(gun + " " + layout);
                    throw new StudioWork.Refused(StudioWork.Note.of("taczspray.studio.failed", "laid out otherwise"));
                })));
        assertEquals(GUN + " " + layouts().of(GUN), asked.get());
        assertFalse(Files.exists(folder.resolve(StudioFiles.WEAR)), "nothing written before the check");
        assertFalse(Files.exists(folder.resolve(StudioFiles.GLASS)));
        // let through, the marks are written afresh as before
        assertNotNull(StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "dragon", gun -> null,
                (gun, layout) -> null));
        assertTrue(Files.exists(folder.resolve(StudioFiles.WEAR)));
    }

    /** A texture of another size is told as such, not as a layout of another kind. */
    @Test
    void anotherTextureSizeIsToldAsSuch() throws Exception {
        Layouts shipped = layouts();
        String layout = shipped.of(GUN);
        int[] size = shipped.size(layout);
        StudioWork.Model small = new StudioWork.Model(GEO, new int[size[0] / 2 * (size[1] / 2)], size[0] / 2,
                size[1] / 2);
        assertEquals("taczspray.studio.other_texture",
                refusal(() -> StudioWork.checkLaidOut(shipped, GUN, layout, small, null)));
    }

    @Test
    void startingWritesAFolderTheEditorOpens(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path folder = dir.resolve("studio/dragon");
        assertEquals(folder.resolve("models/gun.geo.json"), work.model());
        assertEquals("geometry.gun", JsonParser.parseString(Files.readString(work.model())).getAsJsonObject()
                .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonObject("description")
                .get("identifier").getAsString());
        BufferedImage texture = ImageIO.read(folder.resolve("textures/entity/gun.png").toFile());
        assertEquals(256, texture.getWidth());
        assertEquals(0xFF303840, texture.getRGB(0, 0));
        assertEquals(List.of("dragon"), StudioWork.names(dir.resolve("studio")));
        // nothing is a finish until something is painted
        assertNull(settle(work));
        assertNull(work.look());
        assertFalse(work.hasFinish());
        assertFalse(Files.exists(dir.resolve("finishes/dragon")));
    }

    @Test
    void whatIsPaintedBecomesAFinishAServerReads(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        for (int x = 10; x < 20; x++) {
            image.setRGB(x, 5, 0xFFE02020);
        }
        save(texture, image);
        // the first look only notes the change; the next, finding it settled, reads it
        assertNull(work.poll());
        StudioWork.Seen seen = work.poll();
        assertNotNull(seen);
        assertTrue(seen.changed());
        assertNull(seen.problem());
        assertEquals(StudioWork.Note.of("taczspray.studio.updated", 10), seen.status());
        assertNotNull(work.look());
        assertEquals("custom_dragon", work.look().look());
        assertNull(work.poll());

        // the finish folder holds the paint alone, and reads as a server reads it
        assertTrue(work.hasFinish());
        List<CustomFinish> read = CustomFinish.readAll(dir.resolve("finishes"), layouts());
        assertEquals(1, read.size());
        Picture picture = read.get(0).look().picture();
        assertNotNull(picture);
        int[] paint = picture.argb();
        assertEquals(0xFFE02020, paint[5 * 256 + 12]);
        assertEquals(0, paint[5 * 256 + 30]);
        assertEquals(10, StudioFiles.painted(paint));
        assertEquals(java.util.Set.of(GUN), read.get(0).guns());

        // painting it back to the gun's own colours leaves nothing
        for (int x = 10; x < 20; x++) {
            image.setRGB(x, 5, 0xFF303840 + ((5 * 256 + x) % 7));
        }
        save(texture, image);
        StudioWork.Seen bare = settle(work);
        assertNotNull(bare);
        assertTrue(bare.changed());
        assertNull(work.look());
        // and nothing for a server to load: the paint written before is taken away, the player's finish.json stays
        assertFalse(work.hasFinish());
        assertFalse(Files.exists(dir.resolve("finishes/dragon/paint.png")));
        assertTrue(Files.exists(dir.resolve("finishes/dragon/finish.json")));
        assertEquals(List.of(), CustomFinish.readAll(dir.resolve("finishes"), layouts()));
    }

    @Test
    void aPaintingOpenedAgainWithItsPaintErasedLeavesNoFinish(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage own = ImageIO.read(texture.toFile());
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
        assertTrue(work.hasFinish());

        save(texture, own);
        StudioWork again = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "dragon");
        StudioWork.Seen seen = settle(again);
        assertNotNull(seen);
        assertEquals(StudioWork.Note.of("taczspray.studio.bare"), seen.status());
        assertFalse(again.hasFinish());
    }

    @Test
    void aFinishFolderThatIsNotThePaintingsIsNeverWrittenOver(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "camo");
        Path texture = dir.resolve("studio/camo/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path json = finishes.resolve("camo/finish.json");
        Path paint = finishes.resolve("camo/paint.png");

        // someone else's finish of that name put in its place: a pattern, or a painting for another gun
        byte[] theirs = {1, 2, 3};
        Files.write(paint, theirs);
        for (String other : new String[]{"{\"v\": 1, \"grade\": 3}",
                "{\"v\": 1, \"grade\": 3, \"gun\": \"tacz:m4a1\", \"layout\": \"ak47_full_12\"}",
                "{\"v\": 1, \"grade\": 3, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_10\"}"}) {
            Files.writeString(json, other);
            assertEquals("taczspray.studio.other_finish", refusal(() -> StudioWork.open(studio, finishes, layouts(),
                    "camo")), other);
        }
        assertArrayEquals(theirs, Files.readAllBytes(paint));

        // the painting's own, even with a mistake made editing it, is gone on with
        Files.writeString(json, "{\"v\": 1, \"grade\": 3, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\", }");
        assertNotNull(StudioWork.open(studio, finishes, layouts(), "camo"));
        Files.writeString(json, "{\"v\": 1, \"name\": \"Camo\", \"grade\": 3, \"gun\": \"tacz:ak47\", "
                + "\"layout\": \"ak47_full_12\"}");
        StudioWork again = StudioWork.open(studio, finishes, layouts(), "camo");
        assertNotNull(settle(again));
        assertEquals("Camo", again.look().name("en_us"));
    }

    @Test
    void aTextureTooLargeOrTooDetailedIsSaidAndThePaintingStaysAsItWas(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        String gun = "tacz:aa12";
        int[] size = layouts.size(layouts.of(gun));
        assertEquals(512, size[0], "a gun whose texture cannot be made four times finer");
        StudioWork work = StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, "big", gun, GEO,
                ownTexture(size), size[0], size[1]);
        Path texture = dir.resolve("studio/big/textures/entity/gun.png");
        save(texture, new BufferedImage(2048, 2048, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertEquals(StudioWork.Note.of("taczspray.studio.too_large", 2048, 2048, 1024), seen.problem());

        // noise all over at twice the size packs to more than a picture may
        BufferedImage noise = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB);
        java.util.Random random = new java.util.Random(1);
        for (int y = 0; y < 1024; y++) {
            for (int x = 0; x < 1024; x++) {
                noise.setRGB(x, y, 0xFF000000 | random.nextInt(0x1000000));
            }
        }
        save(texture, noise);
        seen = settle(work);
        assertNotNull(seen);
        assertFalse(seen.changed());
        assertEquals(StudioWork.Note.of("taczspray.studio.too_detailed"), seen.problem());
        assertFalse(work.hasFinish());
        assertNull(work.look());
    }

    @Test
    void aFinishJsonThatIsNotTextIsSaidAndThePaintingShown(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
        Path json = dir.resolve("finishes/dragon/finish.json");
        Files.write(json, new byte[]{(byte) 0xFF, (byte) 0xFE, '{', 0, '}', 0});
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock += 5000));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertEquals("taczspray.studio.bad_finish", seen.problem().key());
        assertNotNull(work.look());
        assertTrue(work.hasFinish());
    }

    @Test
    void whatAFailedStartWroteIsTakenBack(@TempDir Path dir) throws Exception {
        Path work = dir.resolve("studio/dragon");
        for (String file : new String[]{"models/gun.geo.json", "textures/entity/gun.png", "original.png"}) {
            Files.createDirectories(work.resolve(file).getParent());
            Files.writeString(work.resolve(file), "x");
        }
        StudioWork.discard(work);
        assertFalse(Files.exists(work));

        // never more than it wrote
        Files.createDirectories(work.resolve("models"));
        Files.writeString(work.resolve("models/gun.geo.json"), "x");
        Files.writeString(work.resolve("models/notes.txt"), "mine");
        StudioWork.discard(work);
        assertFalse(Files.exists(work.resolve("models/gun.geo.json")));
        assertEquals("mine", Files.readString(work.resolve("models/notes.txt")));
    }

    @Test
    void theFinishJsonIsThePlayersToEdit(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(3, 3, 0xFFFFFFFF);
        save(texture, image);
        assertNotNull(settle(work));
        Path json = dir.resolve("finishes/dragon/finish.json");
        Files.writeString(json, """
                {"v": 1, "name": "Red Dragon", "grade": 4, "gun": "tacz:ak47", "layout": "ak47_full_12"}
                """);
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock += 5000));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertNull(seen.problem());
        assertEquals("Red Dragon", work.look().name("en_us"));

        // a mistake in it is said, and the painting is shown all the same; the file is left as the player wrote it
        Files.writeString(json, "{\"v\": 1, \"grade\": 9}");
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock += 5000));
        seen = settle(work);
        assertNotNull(seen);
        assertEquals("taczspray.studio.bad_finish", seen.problem().key());
        assertNotNull(work.look());
        assertEquals("{\"v\": 1, \"grade\": 9}", Files.readString(json));
    }

    @Test
    void aPaintingGoesOnWhereItWasLeft(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(200, 100, 0xFF00C000);
        save(texture, image);
        assertNotNull(settle(work));

        StudioWork again = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "dragon");
        assertEquals(GUN, again.gun());
        StudioWork.Seen seen = settle(again);
        assertNotNull(seen);
        assertEquals(StudioWork.Note.of("taczspray.studio.updated", 1), seen.status());
        // paint where the gun's texture is bare is paint too
        assertEquals(0xFF00C000, again.look().picture().argb()[100 * 256 + 200]);
    }

    @Test
    void aTextureOfAnotherSizeIsSaidAndNothingIsWritten(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        save(texture, new BufferedImage(300, 300, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertFalse(seen.changed());
        assertEquals(StudioWork.Note.of("taczspray.studio.bad_size", 300, 300, 256, 256), seen.problem());
        assertFalse(work.hasFinish());
    }

    @Test
    void aTextureEnlargedWithoutScalingIsSaidAndNotReadAsPaint(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage own = ImageIO.read(texture.toFile());
        // twice the size with the gun's texture left in the corner, as an editor's resize does when it does not scale
        BufferedImage padded = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        padded.getGraphics().drawImage(own, 0, 0, null);
        padded.setRGB(3, 3, 0xFFFF0000);
        save(texture, padded);
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertFalse(seen.changed());
        assertEquals(StudioWork.Note.of("taczspray.studio.not_scaled"), seen.problem());
        assertFalse(work.hasFinish());

        // scaled, it is the same gun twice as fine, and only what was painted is paint
        BufferedImage scaled = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 512; y++) {
            for (int x = 0; x < 512; x++) {
                scaled.setRGB(x, y, own.getRGB(x / 2, y / 2));
            }
        }
        scaled.setRGB(3, 3, 0xFFFF0000);
        save(texture, scaled);
        seen = settle(work);
        assertNotNull(seen);
        assertNull(seen.problem());
        assertEquals(StudioWork.Note.of("taczspray.studio.updated", 1), seen.status());
    }

    @Test
    void whatCannotBeAPaintingIsRefused(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        int[] size = layouts.size(layouts.of(GUN));
        int[] own = ownTexture(size);
        assertEquals("taczspray.studio.bad_name", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "Bad Name", GUN, GEO, own, size[0], size[1])));
        assertEquals("taczspray.studio.unsupported", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "dragon", "other:gun", GEO, own, size[0], size[1])));
        // a resource pack's texture of another size is not the one the finishes are made for
        assertEquals("taczspray.studio.other_texture", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "dragon", GUN, GEO, new int[64 * 64], 64, 64)));
        assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "dragon", GUN, "{}", own, size[0], size[1])));
        // a model that is JSON but no model is said too, not thrown
        for (String odd : new String[]{"{\"minecraft:geometry\": [{\"description\": 5, \"bones\": []}]}",
                "{\"minecraft:geometry\": [{\"description\": {}, \"bones\": [5]}]}", "[]"}) {
            assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.start(studio, finishes, layouts,
                    "dragon", GUN, odd, own, size[0], size[1])), odd);
        }
        // a start that failed leaves the name free
        assertFalse(Files.exists(studio.resolve("dragon")));
        // a folder of that name that is no painting is not written into; an empty one is taken over
        Files.createDirectories(studio.resolve("notes"));
        Files.writeString(studio.resolve("notes/todo.txt"), "mine");
        assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "notes", GUN, GEO, own, size[0], size[1])));
        Files.createDirectories(studio.resolve("empty"));
        assertNotNull(StudioWork.start(studio, finishes, layouts, "empty", GUN, GEO, own, size[0], size[1]));
        // a finish folder made some other way is never painted into
        Files.createDirectories(finishes.resolve("stripes"));
        assertEquals("taczspray.studio.taken", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "stripes", GUN, GEO, own, size[0], size[1])));

        start(dir, "dragon");
        assertEquals("taczspray.studio.exists", refusal(() -> start(dir, "dragon")));
        assertEquals("taczspray.studio.no_such", refusal(() -> StudioWork.open(studio, finishes, layouts, "wolf")));
        assertEquals("taczspray.studio.no_such", refusal(() -> StudioWork.open(studio, finishes, layouts, "../x")));
        // another TaCZ release lays this gun's texture out differently
        assertEquals("taczspray.studio.other_layout", refusal(() -> StudioWork.open(studio, finishes,
                Layouts.load("1.1.8"), "dragon")));
    }

    @Test
    void marksOfWhereThePaintComesOffGoWithTheFinish(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/" + StudioFiles.TEXTURE);
        Path wear = dir.resolve("studio/dragon/" + StudioFiles.WEAR);
        // a painting starts with nothing marked: a dim copy of the gun, there to be opened and marked on
        BufferedImage marks = ImageIO.read(wear.toFile());
        assertEquals(256, marks.getWidth());
        int ground = marks.getRGB(12, 5);
        assertEquals(0xFF, ground >>> 24);
        assertTrue((ground & 0xFF) > ((ground >> 16) & 0xFF), "bluer than it is red: never a grey");
        assertEquals(0, marks.getRGB(200, 5) >>> 24);
        BufferedImage image = ImageIO.read(texture.toFile());
        for (int x = 10; x < 20; x++) {
            image.setRGB(x, 5, 0xFFE02020);
        }
        save(texture, image);
        assertNotNull(settle(work));
        assertNull(work.look().picture().pixels().readiness());
        assertFalse(Files.exists(dir.resolve("finishes/dragon/wear.png")));

        // marking is a change of its own: the finish is read again, and the marks are a server's to load
        int[] under = marks.getRGB(10, 5, 5, 1, null, 0, 5);
        for (int x = 10; x < 15; x++) {
            marks.setRGB(x, 5, 0xFFFFFFFF);
        }
        save(wear, marks);
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertTrue(seen.changed());
        assertNull(seen.problem());
        byte[] readiness = work.look().picture().pixels().readiness();
        assertNotNull(readiness);
        assertEquals(255, readiness[5 * 256 + 12] & 0xFF);
        assertEquals(0, readiness[5 * 256 + 17]);
        byte[] served = CustomFinish.readAll(dir.resolve("finishes"), layouts()).get(0).look().picture().pixels()
                .readiness();
        assertArrayEquals(readiness, served);
        // what a server is handed is the marks alone, none of the gun
        BufferedImage handed = ImageIO.read(dir.resolve("finishes/dragon/wear.png").toFile());
        assertEquals(0xFFFFFFFF, handed.getRGB(12, 5));
        assertEquals(0, handed.getRGB(40, 5) >>> 24);

        // marks of another shape are told, and the finish stays as it was
        save(wear, new BufferedImage(100, 60, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen bad = settle(work);
        assertNotNull(bad);
        assertFalse(bad.changed());
        assertNotNull(bad.problem());
        assertNotNull(work.look().picture().pixels().readiness());

        // the gun's own texture saved in their place marks nothing, and none of it reaches the finish folder
        save(wear, ImageIO.read(dir.resolve("studio/dragon/original.png").toFile()));
        assertNotNull(settle(work));
        assertNull(work.look().picture().pixels().readiness(), "the gun's own texture is no mark");
        assertFalse(Files.exists(dir.resolve("finishes/dragon/wear.png")));
        // back as it began, the marks leave the finish folder too
        for (int x = 10; x < 15; x++) {
            marks.setRGB(x, 5, 0xFFFFFFFF);
        }
        save(wear, marks);
        assertNotNull(settle(work));
        assertNotNull(work.look().picture().pixels().readiness());
        marks.setRGB(10, 5, 5, 1, under, 0, 5);
        save(wear, marks);
        assertNotNull(settle(work));
        assertNull(work.look().picture().pixels().readiness());
        assertFalse(Files.exists(dir.resolve("finishes/dragon/wear.png")));
        assertTrue(work.hasFinish());
    }

    @Test
    void whereTheGunIsGlassOrNotDrawnIsMarkedAndIsAFinishWithoutAnyPaint(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "ice");
        Path glass = dir.resolve("studio/ice/" + StudioFiles.GLASS);
        BufferedImage marks = ImageIO.read(glass.toFile());
        int ground = marks.getRGB(12, 5);
        assertTrue(((ground >> 16) & 0xFF) > (ground & 0xFF) && ((ground >> 16) & 0xFF) > ((ground >> 8) & 0xFF),
                "redder than anything else: never a grey, and not to be taken for the wear marks");
        int[] under = marks.getRGB(10, 5, 10, 1, null, 0, 10);
        for (int x = 10; x < 15; x++) {
            marks.setRGB(x, 5, 0xFF808080);
            marks.setRGB(x + 5, 5, 0xFFFFFFFF);
        }
        save(glass, marks);
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertTrue(seen.changed());
        assertNull(seen.problem());
        assertEquals(StudioWork.Note.of("taczspray.studio.updated_all", 0, 5, 5, 0), seen.status());
        assertTrue(work.hasFinish());
        assertFalse(Files.exists(dir.resolve("finishes/ice/paint.png")), "nothing was painted");
        byte[] see = work.look().picture().pixels().see();
        assertEquals(128, see[5 * 256 + 12] & 0xFF);
        assertEquals(Picture.GONE, see[5 * 256 + 17] & 0xFF);
        assertEquals(Picture.SOLID, see[5 * 256 + 30]);
        // a server reads the same from what was written, which is the marks alone
        CustomLook served = CustomFinish.readAll(dir.resolve("finishes"), layouts()).get(0).look();
        assertArrayEquals(see, served.picture().pixels().see());
        BufferedImage handed = ImageIO.read(dir.resolve("finishes/ice/glass.png").toFile());
        assertEquals(0xFF808080, handed.getRGB(12, 5));
        assertEquals(0, handed.getRGB(40, 5) >>> 24);

        // marked twice as finely with nothing painted, the finish is as fine as its marks: so a server reads it too
        BufferedImage fine = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 512; y++) {
            for (int x = 0; x < 512; x++) {
                fine.setRGB(x, y, marks.getRGB(x / 2, y / 2));
            }
        }
        fine.setRGB(81, 11, 0xFFFFFFFF);
        save(glass, fine);
        assertNotNull(settle(work));
        assertEquals(512, work.look().picture().width());
        assertEquals(Picture.GONE, work.look().picture().pixels().see()[11 * 512 + 81] & 0xFF);
        assertArrayEquals(work.look().picture().pixels().see(), CustomFinish.readAll(dir.resolve("finishes"),
                layouts()).get(0).look().picture().pixels().see());
        // the gun's own texture saved over the marks is no mark, and none of it is handed to a server
        save(glass, ImageIO.read(dir.resolve("studio/ice/original.png").toFile()));
        assertEquals("taczspray.studio.bare", settle(work).status().key());
        assertFalse(Files.exists(dir.resolve("finishes/ice/glass.png")));
        save(glass, marks);
        assertNotNull(settle(work));
        assertEquals(256, work.look().picture().width());

        // paint goes with it, and the glass stays where it was marked
        Path texture = dir.resolve("studio/ice/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFF2040E0);
        image.setRGB(40, 5, 0xFF2040E0);
        save(texture, image);
        assertEquals(StudioWork.Note.of("taczspray.studio.updated_all", 2, 5, 5, 0), settle(work).status());
        assertTrue(Files.exists(dir.resolve("finishes/ice/paint.png")));
        assertEquals(128, work.look().picture().pixels().see()[5 * 256 + 12] & 0xFF);

        // the paint taken off again, the finish is the glass alone; the marks too, and there is none
        save(texture, ImageIO.read(dir.resolve("studio/ice/original.png").toFile()));
        assertNotNull(settle(work));
        assertFalse(Files.exists(dir.resolve("finishes/ice/paint.png")));
        assertTrue(work.hasFinish());
        marks.setRGB(10, 5, 10, 1, under, 0, 10);
        save(glass, marks);
        StudioWork.Seen bare = settle(work);
        assertEquals("taczspray.studio.bare", bare.status().key());
        assertNull(work.look());
        assertFalse(work.hasFinish());
        assertFalse(Files.exists(dir.resolve("finishes/ice/glass.png")));
    }

    @Test
    void theModelDrawnAtADistanceIsPaintedOnItsOwnTexture(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        String layout = layouts.of(GUN);
        int[] size = layouts.size(layout);
        int[] farSize = layouts.farSize(layout);
        int[] farOwn = new int[farSize[0] * farSize[1]];
        java.util.Arrays.fill(farOwn, 0xFF505860);
        StudioWork.Model near = new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]);
        StudioWork.Model far = new StudioWork.Model(GEO, farOwn, farSize[0], farSize[1]);
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        StudioWork work = StudioWork.start(studio, finishes, layouts, "dragon", GUN, near, far);
        assertEquals(studio.resolve("dragon/models/far.geo.json"), work.farModel());
        assertEquals("geometry.far", JsonParser.parseString(Files.readString(work.farModel())).getAsJsonObject()
                .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonObject("description")
                .get("identifier").getAsString(), "so that the editor finds textures/entity/far.png");
        Path farTexture = studio.resolve("dragon/" + StudioFiles.FAR_TEXTURE);
        assertTrue(Files.exists(studio.resolve("dragon/" + StudioFiles.FAR_WEAR)));

        // painted on the far model alone, it is no finish: there is nothing to carry the rest over from
        BufferedImage farImage = ImageIO.read(farTexture.toFile());
        farImage.setRGB(3, 4, 0xFF20C0B0);
        farImage.setRGB(4, 4, 0xFF20C0B0);
        save(farTexture, farImage);
        assertNull(settle(work));
        assertFalse(work.hasFinish());

        Path texture = studio.resolve("dragon/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        StudioWork.Seen seen = settle(work);
        assertEquals(StudioWork.Note.of("taczspray.studio.updated_all", 1, 0, 0, 2), seen.status());
        assertEquals(0xFF20C0B0, work.look().far().argb()[4 * farSize[0] + 3]);
        assertEquals(0, work.look().far().argb()[0], "what was not painted is none of the gun's own texture");
        CustomLook served = CustomFinish.readAll(finishes, layouts).get(0).look();
        assertArrayEquals(work.look().far().argb(), served.far().argb());

        // where the paint comes off the far model is marked beside it
        Path farWear = studio.resolve("dragon/" + StudioFiles.FAR_WEAR);
        BufferedImage marks = ImageIO.read(farWear.toFile());
        marks.setRGB(3, 4, 0xFFFFFFFF);
        save(farWear, marks);
        assertNotNull(settle(work));
        assertEquals(255, work.look().far().pixels().readiness()[4 * farSize[0] + 3] & 0xFF);
        assertTrue(Files.exists(finishes.resolve("dragon/far_wear.png")));

        // a far texture that cannot be a painting is said by its name, and the gun's own painting is shown without it
        save(farTexture, new BufferedImage(100, 60, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen without = settle(work);
        assertTrue(without.changed());
        assertEquals("taczspray.studio.in_file", without.problem().key());
        assertEquals("far.png", without.problem().args().get(0));
        assertEquals("taczspray.studio.bad_size", ((StudioWork.Note) without.problem().args().get(1)).key());
        assertNotNull(work.look().picture());
        assertNull(work.look().far());
        assertFalse(Files.exists(finishes.resolve("dragon/far.png")));

        // the far paint taken off, its files leave the finish
        save(farTexture, ImageIO.read(studio.resolve("dragon/far_original.png").toFile()));
        assertEquals("taczspray.studio.updated", settle(work).status().key());
        assertNull(work.look().far());
        assertFalse(Files.exists(finishes.resolve("dragon/far.png")));
        assertFalse(Files.exists(finishes.resolve("dragon/far_wear.png")));

        // a painting from before there was a far model to paint gets one when it is opened again
        for (String file : new String[]{"far_original.png", StudioFiles.FAR_MODEL, StudioFiles.FAR_TEXTURE,
                StudioFiles.FAR_WEAR, StudioFiles.FAR_UNDER}) {
            Files.delete(studio.resolve("dragon").resolve(file));
        }
        assertNull(StudioWork.open(studio, finishes, layouts, "dragon").farModel());
        StudioWork again = StudioWork.open(studio, finishes, layouts, "dragon", gun -> GUN.equals(gun) ? far : null);
        assertNotNull(again.farModel());
        assertTrue(Files.exists(farTexture));
        // and one for a gun that has no such model opens without
        Files.delete(studio.resolve("dragon/far_original.png"));
        assertNull(StudioWork.open(studio, finishes, layouts, "dragon", gun -> null).farModel());
    }

    // ---- the second layer

    private static final int RED = 0xFFE02020;
    private static final int GOLD = 0xFFD0A030;

    /** A texture of the work folder with a row of its pixels in one colour, from (x0, 5) up to x1. */
    private static BufferedImage row(Path texture, int x0, int x1, int colour) throws IOException {
        BufferedImage image = ImageIO.read(texture.toFile());
        for (int x = x0; x < x1; x++) {
            image.setRGB(x, 5, colour);
        }
        return image;
    }

    private static List<String> said(List<StudioWork.Note> notes, String file) {
        return notes.stream().filter(n -> n.key().equals("taczspray.studio.in_file") && n.args().get(0).equals(file))
                .map(n -> String.valueOf(n.args().get(1))).toList();
    }

    /** A painting with twenty pixels red and ten of them marked to wear. */
    private StudioWork marked(Path dir, String name) throws Exception {
        StudioWork work = start(dir, name);
        Path at = dir.resolve("studio/" + name);
        save(at.resolve(StudioFiles.TEXTURE), row(at.resolve(StudioFiles.TEXTURE), 10, 30, RED));
        save(at.resolve(StudioFiles.WEAR), row(at.resolve(StudioFiles.WEAR), 10, 20, 0xFFFFFFFF));
        assertNull(settle(work).problem());
        return work;
    }

    private static int[] under(CustomLook look) {
        return look.picture().pixels().under();
    }

    @Test
    void whatIsUnderThePaintIsPaintedOnACopyOfTheGun(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path texture = dir.resolve("studio/gold/" + StudioFiles.UNDER);
        Path out = dir.resolve("finishes/gold/under.png");
        int w = ImageIO.read(texture.toFile()).getWidth();
        assertArrayEquals(Files.readAllBytes(dir.resolve("studio/gold/original.png")), Files.readAllBytes(texture),
                "the gun's texture to start with");
        assertFalse(Files.exists(out), "nothing painted on it: no file");
        assertEquals(new StudioWork.Peelable(10, 0), work.peelable());

        save(texture, row(texture, 15, 25, GOLD));
        StudioWork.Seen seen = settle(work);
        assertTrue(seen.changed());
        assertNull(seen.problem());
        assertEquals(List.of(), seen.remarks());
        assertTrue(seen.told().toString().contains("Wear marks on 10 pixels. Second layer on 10 pixels, showing on 5 "
                + "of the 10 marked to wear that are not glass"), seen.told().toString());
        assertEquals(List.of(0, GOLD, GOLD, 0), List.of(under(work.look())[5 * w + 14], under(work.look())[5 * w + 15],
                under(work.look())[5 * w + 19], under(work.look())[5 * w + 20]));
        assertEquals(new StudioWork.Peelable(10, 5), work.peelable());
        // written whole, also where it does not show: the marks may yet be moved
        BufferedImage written = ImageIO.read(out.toFile());
        assertEquals(List.of(0, GOLD, GOLD, 0), List.of(written.getRGB(14, 5), written.getRGB(15, 5),
                written.getRGB(24, 5), written.getRGB(25, 5)));
        assertArrayEquals(under(work.look()), under(CustomFinish.readAll(dir.resolve("finishes"), layouts()).get(0)
                .look()), "the one a server reads");

        // taken off again, the file goes
        save(texture, ImageIO.read(dir.resolve("studio/gold/original.png").toFile()));
        assertNotNull(settle(work));
        assertNull(under(work.look()));
        assertFalse(Files.exists(out));
    }

    @Test
    void aSecondLayerThatWillNotShowIsSaid(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path texture = dir.resolve("studio/gold/" + StudioFiles.UNDER);
        BufferedImage bare = ImageIO.read(texture.toFile());
        save(texture, row(texture, 25, 30, GOLD));
        StudioWork.Seen seen = settle(work);
        assertEquals(1, said(seen.remarks(), "under.png").size(), seen.remarks().toString());
        assertTrue(said(seen.remarks(), "under.png").get(0).startsWith("5 pixels painted, and none of it shows: the "
                + "second layer shows only where wear.png marks"), seen.remarks().toString());
        // the paint's own colour: worn, the gun looks as it did
        ImageIO.write(bare, "png", texture.toFile());
        save(texture, row(texture, 10, 20, RED));
        seen = settle(work);
        assertEquals(List.of("10 of the 10 pixels that show are the paint's own colour, so that nothing is seen to "
                + "change where the paint comes off"), said(seen.remarks(), "under.png"));

        // painted while the paint itself is not
        StudioWork other = start(dir, "mistaken");
        Path under = dir.resolve("studio/mistaken/" + StudioFiles.UNDER);
        save(under, row(under, 10, 12, GOLD));
        seen = settle(other);
        assertNull(other.look());
        assertNull(other.peelable());
        assertEquals(List.of("2 pixels painted, and nothing is painted on gun.png: the second layer shows only where "
                + "paint comes off"), said(seen.remarks(), "under.png"));
        assertFalse(Files.exists(dir.resolve("finishes/mistaken/under.png")));
    }

    /** While finish.json is wrong the painting is shown by the one it starts with: without its tiles, with all else. */
    @Test
    void theSecondLayerIsShownWhileFinishJsonIsWrong(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path texture = dir.resolve("studio/gold/" + StudioFiles.UNDER);
        Path json = dir.resolve("finishes/gold/finish.json");
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        BufferedImage paint = ImageIO.read(dir.resolve("finishes/gold/paint.png").toFile());
        BufferedImage marks = new BufferedImage(paint.getWidth(), paint.getHeight(), BufferedImage.TYPE_INT_RGB);
        marks.setRGB(12, 5, 0xFFFFFF);
        ImageIO.write(marks, "png", dir.resolve("finishes/gold/lava.png").toFile());
        String tiled = Files.readString(json).replaceFirst("\\{",
                "{\"tiles\": [{\"marks\": \"lava.png\", \"texture\": \"minecraft:block/lava_still\"}],");
        for (boolean wrong : new boolean[]{false, true}) {
            clock += 5000;
            Files.writeString(json, wrong ? tiled.replaceFirst("\"grade\": *\\d", "\"grade\": 9") : tiled);
            Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
            StudioWork.Seen seen = settle(work);
            assertEquals(wrong, !seen.problems().isEmpty(), seen.problems().toString());
            assertEquals(wrong ? 0 : 1, work.look().tilings().size());
            assertEquals(GOLD, under(work.look())[5 * paint.getWidth() + 12]);
        }
    }

    /** What is wrong with the second layer is said of it alone: the painting shows, and the finish's file stays. */
    @Test
    void aSecondLayerThatCannotBeReadCostsNothingElse(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path texture = dir.resolve("studio/gold/" + StudioFiles.UNDER);
        Path out = dir.resolve("finishes/gold/under.png");
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        byte[] good = Files.readAllBytes(out);
        BufferedImage painted = ImageIO.read(texture.toFile());

        save(texture, new BufferedImage(100, 60, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen seen = settle(work);
        assertEquals(1, seen.problems().size(), seen.problems().toString());
        assertEquals("under.png", seen.problem().args().get(0));
        assertEquals("taczspray.studio.bad_size", ((StudioWork.Note) seen.problem().args().get(1)).key());
        assertNotNull(work.look().picture(), "shown without it");
        assertNull(under(work.look()));
        assertArrayEquals(good, Files.readAllBytes(out), "what was painted before is not thrown away");

        // enlarged by adding room about it
        BufferedImage room = new BufferedImage(painted.getWidth() * 2, painted.getHeight() * 2,
                BufferedImage.TYPE_INT_ARGB);
        room.getGraphics().drawImage(painted, 0, 0, null);
        save(texture, room);
        seen = settle(work);
        assertEquals(StudioWork.Note.of("taczspray.studio.in_file", "under.png",
                StudioWork.Note.of("taczspray.studio.not_scaled")), seen.problem());
        assertArrayEquals(good, Files.readAllBytes(out));

        // half written: waited for a while, then said
        Files.write(texture, java.util.Arrays.copyOf(good, good.length / 2));
        clock += 5000;
        Files.setLastModifiedTime(texture, FileTime.fromMillis(clock));
        seen = null;
        for (int i = 0; i < 100 && seen == null; i++) {
            seen = work.poll();
        }
        assertNotNull(seen);
        assertEquals(List.of("under.png"), seen.problems().stream().map(n -> n.args().get(0)).toList());
        assertNotNull(work.look().picture());
        assertArrayEquals(good, Files.readAllBytes(out));

        save(texture, painted);
        assertNull(settle(work).problem());
        assertNotNull(under(work.look()));
    }

    /** More than can be sent with it: the painting is shown and written without it. */
    @Test
    void aSecondLayerTooDetailedIsLeftOutAlone(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "noise");
        Path at = dir.resolve("studio/noise");
        java.util.Random random = new java.util.Random(7);
        BufferedImage own = ImageIO.read(at.resolve("original.png").toFile());
        int w = own.getWidth() * 4;
        int h = own.getHeight() * 4;
        BufferedImage flat = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        BufferedImage white = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        BufferedImage noise = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                flat.setRGB(x, y, RED);
                white.setRGB(x, y, 0xFFFFFFFF);
                noise.setRGB(x, y, 0xFF000000 | random.nextInt(1 << 24));
            }
        }
        save(at.resolve(StudioFiles.TEXTURE), flat);
        save(at.resolve(StudioFiles.WEAR), white);
        save(at.resolve(StudioFiles.UNDER), noise);
        StudioWork.Seen seen = settle(work);
        assertEquals(List.of(StudioWork.Note.of("taczspray.studio.in_file", "under.png",
                StudioWork.Note.of("taczspray.studio.too_detailed"))), seen.problems());
        assertNotNull(work.look().picture());
        assertNull(under(work.look()));
        assertFalse(Files.exists(dir.resolve("finishes/noise/under.png")), "a server would leave the finish out");
        assertEquals(1, CustomFinish.readAll(dir.resolve("finishes"), layouts()).size());
    }

    private static BufferedImage filled(int w, int h, int argb, @Nullable java.util.Random noise) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                image.setRGB(x, y, noise == null ? argb : 0xFF000000 | noise.nextInt(1 << 24));
            }
        }
        return image;
    }

    /**
     * One that went into the finish and no longer goes in with the paint is taken out of it again: a server would
     * leave out the whole finish, also when it was written before the painting was last opened.
     */
    @Test
    void aSecondLayerThatNoLongerFitsIsTakenOutAgain(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        int[] farSize = layouts.farSize(layouts.of(GUN));
        StudioWork.Model far = new StudioWork.Model(GEO, ownTexture(farSize), farSize[0], farSize[1]);
        StudioWork work = StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, "noise", GUN,
                new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]), far);
        Path at = dir.resolve("studio/noise");
        Path finish = dir.resolve("finishes/noise");
        java.util.Random random = new java.util.Random(7);
        int most = 1024 * 1024;
        for (boolean farOne : new boolean[]{false, true}) {
            int[] own = farOne ? farSize : size;
            int w = own[0];
            int h = own[1];
            while (w * h < most && w < own[0] * 4) {
                w *= 2;
                h *= 2;
            }
            Path paint = at.resolve(farOne ? StudioFiles.FAR_TEXTURE : StudioFiles.TEXTURE);
            Path out = finish.resolve(farOne ? "far_under.png" : "under.png");
            assertTrue(w * h * 6L > most * 1.2, "a texture large enough to come over the limit");
            save(at.resolve(farOne ? StudioFiles.FAR_WEAR : StudioFiles.WEAR), filled(w, h, 0xFFFFFFFF, null));
            save(paint, filled(w, h, RED, null));
            // random colours on as much of it as goes in alone
            BufferedImage half = ImageIO.read(at.resolve(farOne ? StudioFiles.FAR_UNDER : StudioFiles.UNDER).toFile());
            BufferedImage second = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            BufferedImage painted = filled(w, h, RED, null);
            int rows = Math.min(h, (int) (most * 0.7 / 3 / w));
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    second.setRGB(x, y, y < rows ? 0xFF000000 | random.nextInt(1 << 24)
                            : half.getRGB(x * half.getWidth() / w, y * half.getHeight() / h));
                    painted.setRGB(x, y, y < rows ? 0xFF000000 | random.nextInt(1 << 24) : RED);
                }
            }
            save(at.resolve(farOne ? StudioFiles.FAR_UNDER : StudioFiles.UNDER), second);
            StudioWork.Seen seen = settle(work);
            assertEquals(List.of(), seen.problems());
            assertTrue(Files.exists(out));

            work = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts, "noise");
            save(paint, painted);
            seen = settle(work);
            assertEquals(List.of(StudioWork.Note.of("taczspray.studio.in_file", out.getFileName().toString(),
                    StudioWork.Note.of("taczspray.studio.too_detailed"))), seen.problems());
            assertEquals(List.of(), said(seen.remarks(), out.getFileName().toString()), "nor is it said to be missing");
            assertFalse(Files.exists(out));
            assertEquals(1, CustomFinish.readAll(dir.resolve("finishes"), layouts).size(), "a server reads the rest");
            // one from elsewhere in its place costs a server the finish: that is no remark
            BufferedImage byHand = new BufferedImage(own[0], own[1], BufferedImage.TYPE_INT_ARGB);
            byHand.setRGB(12, 5, GOLD);
            ImageIO.write(byHand, "png", out.toFile());
            save(paint, painted);
            seen = settle(work);
            assertEquals(2, said(seen.problems(), out.getFileName().toString()).size(), seen.problems().toString());
            assertTrue(Files.exists(out));
            Files.delete(out);
            save(paint, filled(w, h, RED, null));
            settle(work);
            assertTrue(Files.exists(out), "and it is back once it fits");
        }
    }

    /** The texture gone is not a second layer painted out: the one in the finish's folder is what is left of it. */
    @Test
    void aSecondLayerWhoseTextureIsThrownAwayIsMadeAnewFromTheFinishs(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        Path out = finishes.resolve("gold/under.png");
        for (boolean open : new boolean[]{false, true}) {
            save(texture, row(texture, 10, 20, GOLD));
            settle(work);
            byte[] good = Files.readAllBytes(out);
            // saved half, or of another size: the good one stays, and that is said beside what is wrong
            ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB), "png", texture.toFile());
            clock += 5000;
            Files.setLastModifiedTime(texture, FileTime.fromMillis(clock));
            StudioWork.Seen seen = settle(work);
            assertEquals(1, said(seen.problems(), "under.png").size(), seen.problems().toString());
            assertEquals(List.of("the one in the finish's folder is left as it is, and a server reads it with the paint "
                    + "as it is now"), said(seen.remarks(), "under.png"));
            Files.delete(texture);
            if (open) {
                seen = settle(work);
                assertEquals(List.of(), seen.problems());
                assertTrue(said(seen.remarks(), "under.png").get(0).endsWith("opening the painting again makes it anew "
                        + "from that one"), seen.remarks().toString());
                assertArrayEquals(good, Files.readAllBytes(out));
            }
            work = StudioWork.open(studio, finishes, layouts(), "gold");
            assertEquals(1, said(work.opening(), "under.png").size(), work.opening().toString());
            assertNull(settle(work).problem());
            assertArrayEquals(good, Files.readAllBytes(out));
            assertEquals(GOLD, ImageIO.read(texture.toFile()).getRGB(12, 5));
        }
    }

    /** What is written of one second layer keeps what was written of the other. */
    @Test
    void bothSecondLayersPaintedOutWhileThePaintingWasClosedStayOut(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        int[] farSize = layouts.farSize(layouts.of(GUN));
        StudioWork work = StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, "gold", GUN,
                new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]),
                new StudioWork.Model(GEO, ownTexture(farSize), farSize[0], farSize[1]));
        Path at = dir.resolve("studio/gold");
        for (String paint : new String[]{StudioFiles.TEXTURE, StudioFiles.FAR_TEXTURE}) {
            save(at.resolve(paint), row(at.resolve(paint), 0, 30, RED));
        }
        for (String marks : new String[]{StudioFiles.WEAR, StudioFiles.FAR_WEAR}) {
            save(at.resolve(marks), row(at.resolve(marks), 0, 30, 0xFFFFFFFF));
        }
        String[] both = {StudioFiles.UNDER, StudioFiles.FAR_UNDER};
        for (String under : both) {
            save(at.resolve(under), row(at.resolve(under), 10, 20, GOLD));
        }
        settle(work);
        for (String under : both) {
            Path out = dir.resolve("finishes/gold").resolve(at.resolve(under).getFileName());
            assertTrue(Files.exists(out));
        }
        save(at.resolve(both[0]), ImageIO.read(at.resolve("original.png").toFile()));
        save(at.resolve(both[1]), ImageIO.read(at.resolve("far_original.png").toFile()));
        work = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts, "gold");
        assertEquals(List.of(), work.opening());
        settle(work);
        for (String under : both) {
            assertFalse(Files.exists(dir.resolve("finishes/gold").resolve(at.resolve(under).getFileName())), under);
        }
    }

    /** What was painted on it, or painted out, while the painting was not open stands: the finish's is written after. */
    @Test
    void aSecondLayerPaintedOutWhileThePaintingWasClosedStaysOut(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        Path out = finishes.resolve("gold/under.png");
        BufferedImage own = ImageIO.read(studio.resolve("gold/original.png").toFile());
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        assertTrue(Files.exists(out));

        save(texture, own);
        work = StudioWork.open(studio, finishes, layouts(), "gold");
        assertEquals(List.of(), work.opening());
        assertNull(settle(work).problem());
        assertNull(under(work.look()));
        assertFalse(Files.exists(out));

        // the paint painted out first, then the second layer, then painted anew: nothing is left behind of it
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        Path gun = studio.resolve("gold/" + StudioFiles.TEXTURE);
        save(gun, own);
        work = StudioWork.open(studio, finishes, layouts(), "gold");
        settle(work);
        save(texture, own);
        settle(work);
        save(gun, row(gun, 10, 30, RED));
        StudioWork.Seen seen = settle(work);
        assertEquals(List.of(), said(seen.remarks(), "under.png"));
        assertFalse(Files.exists(out));
    }

    /**
     * A file of that name that did not come from here is never written over, however it came there and whatever is
     * painted here: before there were second layers it could be the marks of a tile, and there may be no other copy.
     */
    @Test
    void aSecondLayerFromElsewhereIsNeverWrittenOver(@TempDir Path dir) throws Exception {
        marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        Path out = finishes.resolve("gold/under.png");
        Path json = finishes.resolve("gold/finish.json");
        String plain = Files.readString(json);
        BufferedImage own = ImageIO.read(studio.resolve("gold/original.png").toFile());
        BufferedImage byHand = new BufferedImage(own.getWidth(), own.getHeight(), BufferedImage.TYPE_INT_ARGB);
        byHand.setRGB(12, 5, 0xFFFFFFFF);
        String said = "the one in the finish's folder was not written from here, and is not the one painted here";

        // a tile's marks from before, told of and given another name in finish.json before the file itself is
        ImageIO.write(byHand, "png", out.toFile());
        byte[] theirs = Files.readAllBytes(out);
        String tile = "{\"tiles\": [{\"marks\": \"under.png\", \"texture\": \"minecraft:block/lava_still\"}],";
        Files.writeString(json, plain.replaceFirst("\\{", tile));
        StudioWork work = StudioWork.open(studio, finishes, layouts(), "gold");
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        clock += 5000;
        Files.writeString(json, plain.replaceFirst("\\{", tile.replace("under.png", "lava.png")));
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        StudioWork.Seen seen = settle(work);
        assertTrue(said(seen.problems(), "under.png").stream().anyMatch(s -> s.startsWith(said)),
                seen.problems().toString());
        assertArrayEquals(theirs, Files.readAllBytes(out));
        // renamed as the red line says: the second layer goes where it belongs
        Files.move(out, finishes.resolve("gold/lava.png"));
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        seen = settle(work);
        assertEquals(List.of(), said(seen.problems(), "under.png"));
        assertEquals(GOLD, ImageIO.read(out.toFile()).getRGB(12, 5));

        // finish.json did not read when the painting was opened
        ImageIO.write(own, "png", texture.toFile());
        ImageIO.write(byHand, "png", out.toFile());
        Files.writeString(json, plain.replace("}", ""));
        work = StudioWork.open(studio, finishes, layouts(), "gold");
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        clock += 5000;
        Files.writeString(json, plain);
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        seen = settle(work);
        assertTrue(said(seen.problems(), "under.png").get(0).startsWith(said), seen.problems().toString());
        assertArrayEquals(theirs, Files.readAllBytes(out));

        // put there while the painting is open, or while it was not and both are painted
        for (boolean opened : new boolean[]{false, true}) {
            Files.deleteIfExists(out);
            save(texture, row(texture, 10, 21, GOLD));
            settle(work);
            assertEquals(GOLD, ImageIO.read(out.toFile()).getRGB(12, 5));
            ImageIO.write(byHand, "png", out.toFile());
            if (opened) {
                work = StudioWork.open(studio, finishes, layouts(), "gold");
                assertEquals(List.of(), work.opening());
            }
            save(texture, row(texture, 10, opened ? 18 : 19, GOLD));
            seen = settle(work);
            assertTrue(said(seen.problems(), "under.png").get(0).startsWith(said), seen.problems().toString());
            assertNotNull(under(work.look()), "shown here all the same");
            assertArrayEquals(theirs, Files.readAllBytes(out));
        }
    }

    /** Without the note of what was written, what holds exactly what is painted here is the painting's. */
    @Test
    void aSecondLayerIsKnownByWhatItHoldsWithoutTheNoteOfIt(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        Path out = finishes.resolve("gold/under.png");
        Path note = studio.resolve("gold/" + StudioFiles.WRITTEN);
        assertFalse(Files.exists(note), "nothing written, nothing to note");
        save(texture, row(texture, 10, 20, GOLD));
        settle(work);
        int colour = 0xFF104080;
        for (String broken : new String[]{null, "white", "{\"under.png\": [", "{\"under.png\": {}}", "[]",
                "{\"under.png\": \"0\"}"}) {
            if (broken == null) {
                Files.delete(note);
            } else if (broken.equals("white")) {
                // saved again by an editor that keeps what is see-through in white
                Files.delete(note);
                BufferedImage again = ImageIO.read(out.toFile());
                for (int i = 0; i < again.getWidth() * again.getHeight(); i++) {
                    int x = i % again.getWidth();
                    int y = i / again.getWidth();
                    again.setRGB(x, y, again.getRGB(x, y) >>> 24 == 0 ? 0xFFFFFF : again.getRGB(x, y));
                }
                ImageIO.write(again, "png", out.toFile());
                assertEquals(0xFFFFFF, ImageIO.read(out.toFile()).getRGB(0, 0));
            } else {
                Files.writeString(note, broken);
            }
            work = StudioWork.open(studio, finishes, layouts(), "gold");
            assertEquals(List.of(), work.opening());
            assertNull(settle(work).problem());
            colour += 0x10;
            save(texture, row(texture, 10, 20, colour));
            assertNull(settle(work).problem());
            assertEquals(colour, ImageIO.read(out.toFile()).getRGB(19, 5));
        }
    }

    /** One put in the finish's folder by hand is painted on with the rest once the painting is opened. */
    @Test
    void aSecondLayerPutThereByHandIsTakenIn(@TempDir Path dir) throws Exception {
        marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        Path out = finishes.resolve("gold/under.png");
        BufferedImage own = ImageIO.read(studio.resolve("gold/original.png").toFile());
        BufferedImage byHand = new BufferedImage(own.getWidth() * 2, own.getHeight() * 2, BufferedImage.TYPE_INT_ARGB);
        for (int x = 20; x < 40; x++) {
            byHand.setRGB(x, 10, x < 30 ? GOLD : 0x80D0A030);
            byHand.setRGB(x, 11, x < 30 ? GOLD : 0x80D0A030);
        }
        // solid and the gun's own colour: read back as nothing, which looks the same
        byHand.setRGB(39, 11, own.getRGB(19, 5));
        ImageIO.write(byHand, "png", out.toFile());

        StudioWork work = StudioWork.open(studio, finishes, layouts(), "gold");
        assertEquals(1, said(work.opening(), "under.png").size(), work.opening().toString());
        assertTrue(said(work.opening(), "under.png").get(0).contains("was taken into the painting"));
        assertEquals(GOLD, ImageIO.read(texture.toFile()).getRGB(20, 10));
        assertNull(settle(work).problem());
        BufferedImage written = ImageIO.read(out.toFile());
        assertEquals(List.of(GOLD, 0x80D0A030, 0), List.of(written.getRGB(29, 10), written.getRGB(30, 10),
                written.getRGB(39, 11)));
        assertNotNull(under(work.look()));
        // it is the painting's now: nothing painted, no file
        save(texture, own);
        assertNotNull(settle(work));
        assertFalse(Files.exists(out));
    }

    /** One that cannot be taken in, and one finish.json has another use for, are left as they are. */
    @Test
    void aSecondLayerThatIsNotThisWorksIsLeftAlone(@TempDir Path dir) throws Exception {
        marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        Path out = finishes.resolve("gold/under.png");
        BufferedImage own = ImageIO.read(studio.resolve("gold/original.png").toFile());
        // of another size
        ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB), "png", out.toFile());
        byte[] theirs = Files.readAllBytes(out);
        StudioWork work = StudioWork.open(studio, finishes, layouts(), "gold");
        save(texture, row(texture, 10, 20, GOLD));
        StudioWork.Seen seen = settle(work);
        assertEquals(1, said(seen.problems(), "under.png").size(), seen.problems().toString());
        assertTrue(said(seen.problems(), "under.png").get(0).contains("could not be taken into the painting"));
        assertArrayEquals(theirs, Files.readAllBytes(out));
        assertNotNull(work.look().picture());
        // put away, what was painted here goes there
        Files.delete(out);
        save(texture, row(texture, 10, 21, GOLD));
        assertNull(settle(work).problem());
        assertEquals(GOLD, ImageIO.read(out.toFile()).getRGB(20, 5));
        save(texture, own);
        settle(work);
        assertFalse(Files.exists(out));

        // see-through in the gun's own colour: painted on the gun it could not be told from it
        BufferedImage thin = new BufferedImage(own.getWidth(), own.getHeight(), BufferedImage.TYPE_INT_ARGB);
        thin.setRGB(own.getWidth() - 3, 5, 0x40103050);
        thin.setRGB(12, 5, 0x80000000 | own.getRGB(12, 5) & 0xFFFFFF);
        ImageIO.write(thin, "png", out.toFile());
        theirs = Files.readAllBytes(out);
        work = StudioWork.open(studio, finishes, layouts(), "gold");
        assertNotNull(settle(work));
        assertArrayEquals(theirs, Files.readAllBytes(out), "taken in or not, it is what it was");

        // named by finish.json as a tile's marks, as it could be before: not touched, and no second layer
        Path json = finishes.resolve("gold/finish.json");
        ImageIO.write(own, "png", texture.toFile());
        Files.writeString(json, Files.readString(json).replaceFirst("\\{",
                "{\"tiles\": [{\"marks\": \"under.png\", \"texture\": \"minecraft:block/lava_still\"}],"));
        work = StudioWork.open(studio, finishes, layouts(), "gold");
        assertEquals(List.of(), said(work.opening(), "under.png"));
        save(texture, row(texture, 10, 20, GOLD));
        seen = settle(work);
        assertTrue(seen.problems().toString().contains("under.png"), seen.problems().toString());
        assertArrayEquals(theirs, Files.readAllBytes(out));
    }

    /** One put there while the painting is open is not taken for the painting's, and is not taken away. */
    @Test
    void aSecondLayerPutThereWhileThePaintingIsOpenIsLeftAlone(@TempDir Path dir) throws Exception {
        StudioWork work = marked(dir, "gold");
        Path out = dir.resolve("finishes/gold/under.png");
        BufferedImage own = ImageIO.read(dir.resolve("studio/gold/original.png").toFile());
        BufferedImage byHand = new BufferedImage(own.getWidth(), own.getHeight(), BufferedImage.TYPE_INT_ARGB);
        byHand.setRGB(12, 5, GOLD);
        ImageIO.write(byHand, "png", out.toFile());
        byte[] theirs = Files.readAllBytes(out);
        Path marks = dir.resolve("studio/gold/" + StudioFiles.WEAR);
        save(marks, row(marks, 10, 21, 0xFFFFFFFF));
        StudioWork.Seen seen = settle(work);
        assertEquals(List.of("it was put in the finish's folder by hand, and is not shown here. Opening the painting "
                + "again takes it in"), said(seen.remarks(), "under.png"));
        assertArrayEquals(theirs, Files.readAllBytes(out));
    }

    /** A painting started before there were second layers gets the texture for one, as large as its paint. */
    @Test
    void aPaintingFromBeforeGetsATextureForASecondLayer(@TempDir Path dir) throws Exception {
        marked(dir, "gold");
        Path studio = dir.resolve("studio");
        Path texture = studio.resolve("gold/" + StudioFiles.UNDER);
        BufferedImage own = ImageIO.read(studio.resolve("gold/original.png").toFile());
        Files.delete(texture);
        BufferedImage twice = new BufferedImage(own.getWidth() * 2, own.getHeight() * 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < twice.getHeight(); y++) {
            for (int x = 0; x < twice.getWidth(); x++) {
                twice.setRGB(x, y, own.getRGB(x / 2, y / 2));
            }
        }
        twice.setRGB(3, 3, RED);
        save(studio.resolve("gold/" + StudioFiles.TEXTURE), twice);
        StudioWork work = StudioWork.open(studio, dir.resolve("finishes"), layouts(), "gold");
        assertEquals(List.of(), work.opening());
        BufferedImage made = ImageIO.read(texture.toFile());
        assertEquals(twice.getWidth(), made.getWidth());
        assertEquals(own.getRGB(1, 1), made.getRGB(3, 3), "of the gun, without its paint");
        assertNull(settle(work).problem());
        assertNull(under(work.look()));
    }

    /** The low-detail model has its own, which it needs once it has marks of its own. */
    @Test
    void theFarModelHasASecondLayerOfItsOwn(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        int[] farSize = layouts.farSize(layouts.of(GUN));
        StudioWork.Model far = new StudioWork.Model(GEO, ownTexture(farSize), farSize[0], farSize[1]);
        StudioWork work = StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, "gold", GUN,
                new StudioWork.Model(GEO, ownTexture(size), size[0], size[1]), far);
        Path at = dir.resolve("studio/gold");
        Path out = dir.resolve("finishes/gold/far_under.png");
        Path farUnder = at.resolve(StudioFiles.FAR_UNDER);
        save(at.resolve(StudioFiles.TEXTURE), row(at.resolve(StudioFiles.TEXTURE), 10, 30, RED));
        save(at.resolve(StudioFiles.WEAR), row(at.resolve(StudioFiles.WEAR), 10, 20, 0xFFFFFFFF));
        save(at.resolve(StudioFiles.UNDER), row(at.resolve(StudioFiles.UNDER), 10, 20, GOLD));
        // painted while the far model is not
        save(farUnder, row(farUnder, 3, 9, GOLD));
        StudioWork.Seen seen = settle(work);
        assertEquals(List.of("6 pixels painted, and nothing is painted on far.png: the second layer shows only where "
                + "paint comes off"), said(seen.remarks(), "far_under.png"));
        assertFalse(Files.exists(out));

        // without marks of its own it goes by the gun's: nothing to say
        save(at.resolve(StudioFiles.FAR_TEXTURE), row(at.resolve(StudioFiles.FAR_TEXTURE), 0, 10, RED));
        seen = settle(work);
        assertEquals(List.of(), said(seen.remarks(), "far_under.png"));
        assertEquals(GOLD, work.look().far().pixels().under()[5 * farSize[0] + 3]);
        assertTrue(Files.exists(out));

        // marked elsewhere
        save(at.resolve(StudioFiles.FAR_WEAR), row(at.resolve(StudioFiles.FAR_WEAR), 0, 3, 0xFFFFFFFF));
        seen = settle(work);
        assertTrue(said(seen.remarks(), "far_under.png").get(0).contains("only where far_wear.png marks"),
                seen.remarks().toString());
        assertFalse(work.look().far().under());

        // with marks and no second layer of its own, the gun shows on the far model and not up close
        save(farUnder, ImageIO.read(at.resolve("far_original.png").toFile()));
        seen = settle(work);
        assertTrue(said(seen.remarks(), "far_under.png").get(0).startsWith("nothing is painted on it, and far_wear.png "
                + "marks where"), seen.remarks().toString());
        assertFalse(Files.exists(out));
        assertTrue(under(work.look())[5 * size[0] + 10] == GOLD);
    }

    @Test
    void anItemInsideThatCannotBeDrawnIsSaidAndThePaintingShown(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "shard");
        Path texture = dir.resolve("studio/shard/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNull(settle(work).problem());
        Path json = dir.resolve("finishes/shard/finish.json");
        String finish = """
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "%s",
                 "inside": {"item": "minecraft:amethyst_shard", "at": [0, 8, -6], "bone": "%s"}}
                """;
        String layout = layouts().of(GUN);
        Files.writeString(json, finish.formatted(layout, "handgaurd"));
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        StudioWork.Seen seen = settle(work);
        assertEquals("taczspray.studio.bad_inside", seen.problem().key());
        assertTrue(seen.problem().args().get(0).toString().contains("this gun has no part called handgaurd. Copy "
                + "the folder's name from Blockbench's Outliner"), seen.problem().args().toString());
        assertEquals(1, work.look().inside().size(), "it is the finish all the same");

        Files.writeString(json, finish.formatted(layout, "root"));
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        assertNull(settle(work).problem());
        // seated in a bone the gun has not
        Files.writeString(json, finish.formatted(layout, "root").replace("\"bone\": \"root\"",
                "\"bone\": \"root\", \"seated\": {\"bone\": \"bodey\", \"twist\": 90}"));
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        seen = settle(work);
        assertNull(seen.problem(), "the item is drawn all the same, with its part");
        assertTrue(seen.remarks().get(0).args().get(1).toString().contains("no part called bodey"));
        Files.writeString(json, finish.formatted(layout, "root"));
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        assertNull(settle(work).problem());
        // the game is asked whether there is such an item
        work.knowing(id -> false);
        Files.writeString(json, finish.formatted(layout, "root") + "\n");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        assertTrue(settle(work).problem().args().get(0).toString().contains("minecraft:amethyst_shard"));
    }

    @Test
    void aPictureOfThePaintLitPutInTheFinishFolderIsShownWithThePainting(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "lamp");
        Path texture = dir.resolve("studio/lamp/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFF603318);
        save(texture, image);
        assertNull(settle(work).problem());
        assertNull(work.look().picture().pixels().lit());

        // lit, and no picture of it lit yet: said, and the painting shown as it was
        Path json = dir.resolve("finishes/lamp/finish.json");
        String finish = "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"" + layouts().of(GUN)
                + "\", \"lit\": 1}";
        Files.writeString(json, finish);
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        StudioWork.Seen seen = settle(work);
        assertEquals("taczspray.studio.bad_finish", seen.problem().key());
        assertTrue(seen.problem().args().get(0).toString().contains("lit.png"), seen.problem().args().toString());
        assertEquals(0, work.look().reactions().lit());

        // the picture is the painter's own file, read with the next save
        BufferedImage lit = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        lit.setRGB(12, 5, 0xFFF6DAB4);
        ImageIO.write(lit, "png", dir.resolve("finishes/lamp/lit.png").toFile());
        Files.writeString(json, finish + " ");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        assertNull(settle(work).problem());
        assertEquals(1, work.look().reactions().lit());
        assertEquals(0xFFF6DAB4, work.look().picture().pixels().lit()[5 * image.getWidth() + 12]);
        assertTrue(Files.exists(dir.resolve("finishes/lamp/lit.png")), "a save leaves it where it is");

        // one of another size is said, and the painting shown without it
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png",
                dir.resolve("finishes/lamp/lit.png").toFile());
        Files.writeString(json, finish + "  ");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        // by the picture's own name, and nothing of the "lit" that has nothing to show for it
        seen = settle(work);
        assertEquals(1, seen.problems().size(), seen.problems().toString());
        assertEquals("taczspray.studio.in_file", seen.problem().key());
        assertEquals("lit.png", seen.problem().args().get(0));
    }

    /** A gun with a body, a handguard on it and a cartridge in the chamber, as a gun pack's model has them. */
    private static final String PARTS = """
            {"format_version": "1.12.0", "minecraft:geometry": [{
              "description": {"identifier": "geometry.unknown", "texture_width": 256, "texture_height": 256},
              "bones": [{"name": "root", "pivot": [0, 0, 0]},
                        {"name": "body", "parent": "root", "pivot": [0, 0, 0]},
                        {"name": "handguard", "parent": "body", "pivot": [0, 0, 0]},
                        {"name": "bullet_in_barrel", "parent": "body", "pivot": [0, 0, 0]},
                        {"name": "shell_part", "parent": "bullet_in_barrel", "pivot": [0, 0, 0]}]}]}
            """;

    /** A painting of the gun with parts, one pixel painted and read. */
    private StudioWork painted(Path dir, String name) throws Exception {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        StudioWork work = StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, name, GUN, PARTS,
                ownTexture(size), size[0], size[1]);
        Path texture = dir.resolve("studio/" + name + "/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        StudioWork.Seen first = settle(work);
        assertNull(first.problem());
        assertEquals(List.of(), first.told(), "nothing is said of the finish.json a painting starts with");
        return work;
    }

    /** Saves finish.json with these fields after the ones every painted finish has. */
    private StudioWork.Seen finish(Path dir, String name, StudioWork work, String fields) throws Exception {
        Path json = dir.resolve("finishes/" + name + "/finish.json");
        Files.writeString(json, "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \""
                + layouts().of(GUN) + "\"" + (fields.isEmpty() ? "" : ", " + fields) + "}");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        return settle(work);
    }

    private static List<String> texts(List<StudioWork.Note> notes) {
        return notes.stream().map(n -> String.valueOf(n.args().get(n.args().size() - 1))).toList();
    }

    @Test
    void anItemOnACartridgeIsShownAndSaidToShowOnlyAtTimes(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "round");
        StudioWork.Seen seen = finish(dir, "round", work,
                "\"inside\": {\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"shell_part\"}");
        assertEquals(List.of(), seen.problems(), "a cartridge is a part of the gun, whatever the editor shows");
        assertEquals(1, seen.remarks().size(), seen.remarks().toString());
        assertEquals("taczspray.studio.in_file", seen.remarks().get(0).key());
        assertTrue(texts(seen.remarks()).get(0).contains("shell_part is a part TaCZ draws only some of the time"));
        assertEquals(1, work.look().inside().size());
        assertEquals(List.of("grade 5, wear 0 to 1. 1 item inside: minecraft:emerald on shell_part. No lit.png, "
                + "no on_inspect, no wear marks"), texts(seen.told()));
        assertEquals("taczspray.studio.read", seen.told().get(0).key());
    }

    @Test
    void aPartSpeltWronglyIsSaidWithTheOneMeant(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "slip");
        StudioWork.Seen seen = finish(dir, "slip", work,
                "\"inside\": {\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"bullet_in_barel\"}");
        assertEquals(List.of("\"bone\": this gun has no part called bullet_in_barel. The closest name is "
                + "bullet_in_barrel"), texts(seen.problems()));
        assertEquals("taczspray.studio.bad_inside", seen.problem().key());
    }

    @Test
    void everythingWrongWithTheItemsIsSaidAtOnce(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "many").knowing(id -> !id.equals("minecraft:emrald"));
        StudioWork.Seen seen = finish(dir, "many", work, """
                "inside": [{"item": "minecraft:emerald", "at": [0, 0, 0], "bone": "handgaurd"},
                           {"item": "minecraft:emrald", "at": [0, 0, 0], "bone": "stock"}]""");
        assertEquals(List.of("item 1: \"bone\": this gun has no part called handgaurd. The closest name is handguard",
                "item 2: \"bone\": this gun has no part called stock. Copy the folder's name from Blockbench's "
                        + "Outliner. Cartridge folders are only in the gun pack's own model",
                "item 2: there is no item minecraft:emrald in this game"), texts(seen.problems()));
        assertEquals(2, work.look().inside().size(), "it is the finish all the same");
    }

    @Test
    void aPartToBeSeatedInThatTheItemIsNotInsideIsRemarkedOn(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "seat");
        String item = "\"inside\": {\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"shell_part\", "
                + "\"seated\": {\"bone\": \"%s\", \"twist\": 90}}";
        StudioWork.Seen seen = finish(dir, "seat", work, item.formatted("handguard"));
        assertEquals(List.of(), seen.problems());
        assertTrue(texts(seen.remarks()).contains("\"seated\": \"bone\" handguard is not a part that shell_part is "
                + "inside, so \"seated\" does nothing. Going outward from shell_part: bullet_in_barrel, body. Write the "
                + "one that is the gun's body"), seen.remarks().toString());
        // put right: only the cartridge is remarked on, and what was read says where it is seated
        seen = finish(dir, "seat", work, item.formatted("body"));
        assertEquals(1, seen.remarks().size(), seen.remarks().toString());
        assertTrue(texts(seen.told()).get(0).contains("minecraft:emerald on shell_part (seated in body)"));
        // a part the gun has not: the item is drawn with its part all the same, so it is a remark
        seen = finish(dir, "seat", work, item.formatted("bodey"));
        assertEquals(List.of(), seen.problems());
        assertTrue(texts(seen.remarks()).contains("\"seated\": \"bone\": this gun has no part called bodey. The "
                + "closest name is body. The item is drawn as if \"seated\" were not there"), seen.remarks().toString());
    }

    @Test
    void aFieldNothingReadsIsRemarkedOnAndTheFinishShown(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "typo");
        StudioWork.Seen seen = finish(dir, "typo", work, "\"on_inspct\": [], \"_note\": \"mine\"");
        assertEquals(List.of(), seen.problems());
        assertEquals(List.of("\"on_inspct\" is not a field this version of the mod reads. The closest name is "
                + "on_inspect"), texts(seen.remarks()));
        assertEquals("finish.json", seen.remarks().get(0).args().get(0));
        assertNotNull(work.look());
    }

    @Test
    void whatWasReadIsSaidWhenItIsNewsAndAgainAfterAMistake(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "echo");
        String item = "\"inside\": {\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"handguard\"}";
        assertEquals(1, finish(dir, "echo", work, item).told().size());
        // saved again as it was: nothing new to say
        assertEquals(List.of(), finish(dir, "echo", work, item).told());
        // the paint alone says nothing new of the files, whatever it changes
        Path texture = dir.resolve("studio/echo/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(13, 5, 0xFFE02020);
        save(texture, image);
        StudioWork.Seen paint = settle(work);
        assertEquals(List.of(), paint.told());
        assertEquals(List.of(), paint.remarks());
        // a mistake, then the file as it was: said again, so that putting it right is answered
        Path json = dir.resolve("finishes/echo/finish.json");
        Files.writeString(json, "{\"v\": 1,, }");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        StudioWork.Seen broken = settle(work);
        assertEquals("taczspray.studio.bad_finish", broken.problem().key());
        assertTrue(texts(broken.problems()).get(0).startsWith("finish.json is not valid JSON"));
        assertEquals(List.of(), broken.told(), "nothing is said of the finish.json standing in");
        assertEquals(List.of(), broken.remarks());
        assertEquals(1, finish(dir, "echo", work, item).told().size());
        // another value is news
        assertTrue(texts(finish(dir, "echo", work, item + ", \"wear\": [0, 0.6]").told()).get(0)
                .startsWith("grade 5, wear 0 to 0.6. 1 item inside: minecraft:emerald on handguard"));
    }

    @Test
    void theLitPictureAndTheIconAreReadWhenTheyAreSaved(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "glow");
        assertEquals(List.of(), finish(dir, "glow", work, "\"lit\": 0").told(), "as the file it started with");
        Path texture = dir.resolve("studio/glow/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        // a copy of the paint with one pixel another colour, put in the finish's folder: nothing else is saved
        BufferedImage lit = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        lit.setRGB(12, 5, 0xFFF6DAB4);
        Path file = dir.resolve("finishes/glow/lit.png");
        ImageIO.write(lit, "png", file.toFile());
        clock += 5000;
        Files.setLastModifiedTime(file, FileTime.fromMillis(clock));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen, "the picture is watched like the files in the work folder");
        assertTrue(texts(seen.told()).get(0).contains("lit.png changes 1 pixel, but nothing shows it: there is no "
                + "\"lit\" and no frame with \"lit\""), seen.told().toString());
        assertTrue(texts(finish(dir, "glow", work, "\"lit\": 1").told()).get(0)
                .contains("lit.png changes 1 pixel, \"lit\" is 1"));
        // an icon a server would leave the finish out for is said here
        Path icon = dir.resolve("finishes/glow/icon.png");
        Files.writeString(icon, "not a picture");
        clock += 5000;
        Files.setLastModifiedTime(icon, FileTime.fromMillis(clock));
        seen = settle(work);
        assertNotNull(seen);
        assertEquals("icon", seen.problem().args().get(0));
        assertNotNull(work.look(), "the painting is shown all the same");
    }

    /** Puts a picture in the finish's folder as a player would, at a time of its own. */
    private void put(Path file, BufferedImage image) throws IOException {
        ImageIO.write(image, "png", file.toFile());
        clock += 5000;
        Files.setLastModifiedTime(file, FileTime.fromMillis(clock));
    }

    @Test
    void theTilesPicturesAreWatchedOnceFinishJsonNamesThem(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "xp").framing(texture -> texture.equals("minecraft:block/lava_still") ? 20 : -1);
        int fixed = work.watched().size();
        Path folder = dir.resolve("finishes/xp");
        StudioWork.Seen seen = finish(dir, "xp", work,
                "\"tiles\": [{\"marks\": \"lava.png\", \"texture\": \"minecraft:block/lava_still\"}]");
        // the picture it names is not there: that alone is said, not that the tile has nothing to show
        assertEquals(List.of("taczspray.studio.in_file"), seen.problems().stream().map(StudioWork.Note::key).toList());
        assertEquals("lava.png", seen.problems().get(0).args().get(0));
        assertTrue(texts(seen.problems()).get(0).contains("there is no lava.png"), seen.problems().toString());
        assertEquals(fixed + 1, work.watched().size());
        assertTrue(work.watched().contains(folder.resolve("lava.png")));
        assertNotNull(work.look(), "the painting is shown all the same");

        // the picture of marks saved alone is read: one mark on the paint, one beside it
        BufferedImage texture = ImageIO.read(dir.resolve("studio/xp/" + StudioFiles.TEXTURE).toFile());
        BufferedImage marks = new BufferedImage(texture.getWidth(), texture.getHeight(), BufferedImage.TYPE_INT_ARGB);
        marks.setRGB(12, 5, 0xFFFFFFFF);
        marks.setRGB(13, 5, 0xFFFFFFFF);
        put(folder.resolve("lava.png"), marks);
        seen = settle(work);
        assertNotNull(seen, "a picture finish.json names is watched like the files in the work folder");
        assertEquals(List.of(), seen.problems());
        assertEquals(List.of("1 pixel it marks is on no paint, and shows nothing"), texts(seen.remarks()));
        assertEquals("lava.png", seen.remarks().get(0).args().get(0));
        assertTrue(texts(seen.told()).get(0).contains(". tiles: lava.png 1 px, minecraft:block/lava_still, "
                + "20 frames, scale 2"), seen.told().toString());
        assertEquals(1, work.look().tilings().size());

        // a texture this game's resources do not have: said, and the tile shows the paint's colours
        seen = finish(dir, "xp", work,
                "\"tiles\": [{\"marks\": \"lava.png\", \"texture\": \"minecraft:block/nowhere.png\"}]");
        assertEquals(List.of("1 pixel it marks is on no paint, and shows nothing", "this game could not take "
                + "minecraft:block/nowhere from its resources (it has none of that name, or it is larger than tiles "
                + "take), so the tiles that take it show paint.png's colours"), texts(seen.remarks()));
        assertEquals("finish.json", seen.remarks().get(1).args().get(0));
        // what the tiles mark on parts this mod does not know, as the client counted it drawing the painting
        assertEquals(List.of("2 pixels it marks are on parts of the gun's texture this mod does not know, and show "
                + "the first frame of minecraft:block/nowhere only"), texts(StudioWork.looseNotes(work.look(),
                new int[]{2})));
        assertEquals(List.of(), StudioWork.looseNotes(work.look(), new int[]{0}));

        // a picture of its own: watched as well, and read when it comes
        seen = finish(dir, "xp", work, "\"tiles\": [{\"marks\": \"lava.png\", \"texture\": \"flow.png\", "
                + "\"animation\": {\"frametime\": 2}}]");
        assertEquals(List.of("flow.png"), seen.problems().stream().map(n -> n.args().get(0)).toList());
        assertEquals(fixed + 2, work.watched().size());
        put(folder.resolve("flow.png"), new BufferedImage(16, 32, BufferedImage.TYPE_INT_ARGB));
        seen = settle(work);
        assertNotNull(seen);
        assertEquals(List.of(), seen.problems());
        assertTrue(texts(seen.told()).get(0).contains("lava.png 1 px, flow.png, 2 frames, scale "),
                seen.told().toString());
        assertEquals(2, work.look().tilings().get(0).strip().count());

        // a picture of frames that does not read is said of once, by its name, and not named again in the reason
        put(folder.resolve("flow.png"), new BufferedImage(16, 40, BufferedImage.TYPE_INT_ARGB));
        seen = settle(work);
        assertNotNull(seen);
        assertEquals(List.of("flow.png"), seen.problems().stream().map(n -> n.args().get(0)).toList());
        assertFalse(texts(seen.problems()).get(0).startsWith("flow.png"), seen.problems().toString());
        put(folder.resolve("flow.png"), new BufferedImage(16, 32, BufferedImage.TYPE_INT_ARGB));
        assertNotNull(settle(work));

        // a finish.json that does not read keeps watching what it named; one without tiles watches only its own
        Path json = folder.resolve("finish.json");
        Files.writeString(json, "{\"v\": 1,, }");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        settle(work);
        assertEquals(fixed + 2, work.watched().size());
        finish(dir, "xp", work, "");
        assertEquals(fixed, work.watched().size());
        assertNull(settle(work), "with fewer files watched, nothing has changed");
    }

    @Test
    void twoTilesOnOnePixelAreSaidOnceNamingBoth(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "both2");
        Path folder = dir.resolve("finishes/both2");
        BufferedImage texture = ImageIO.read(dir.resolve("studio/both2/" + StudioFiles.TEXTURE).toFile());
        BufferedImage marks = new BufferedImage(texture.getWidth(), texture.getHeight(), BufferedImage.TYPE_INT_ARGB);
        marks.setRGB(12, 5, 0xFFFFFFFF);
        ImageIO.write(marks, "png", folder.resolve("a.png").toFile());
        ImageIO.write(marks, "png", folder.resolve("b.png").toFile());
        StudioWork.Seen seen = finish(dir, "both2", work, "\"tiles\": [{\"marks\": \"a.png\", \"texture\": "
                + "\"minecraft:block/lava_still\"}, {\"marks\": \"b.png\", \"texture\": \"minecraft:block/water_still\"}]");
        assertEquals(List.of("a.png and b.png both mark 1 pixel, the first at x 12, y 5 of b.png: a pixel takes one tile"),
                texts(seen.problems()));
        assertEquals("tiles", seen.problems().get(0).args().get(0));
        assertNotNull(work.look(), "the painting is shown without its tiles");
        assertEquals(List.of(), work.look().tilings());
    }

    @Test
    void aFieldSpeltWronglyIsSaidWithTheRefusalItCauses(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "grde");
        Path json = dir.resolve("finishes/grde/finish.json");
        Files.writeString(json, "{\"v\": 1, \"grde\": 5, \"gun\": \"tacz:ak47\", \"layout\": \""
                + layouts().of(GUN) + "\"}");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        StudioWork.Seen seen = settle(work);
        assertEquals("taczspray.studio.bad_finish", seen.problem().key());
        assertEquals(List.of("\"grde\" is not a field this version of the mod reads. The closest name is grade"),
                texts(seen.remarks()));
        assertEquals(List.of(), seen.told());
    }

    @Test
    void aLitPictureThatDoesNotReadHidesNoOtherMistake(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "both");
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png",
                dir.resolve("finishes/both/lit.png").toFile());
        Path json = dir.resolve("finishes/both/finish.json");
        Files.writeString(json, "{\"v\": 1,, }");
        clock += 5000;
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock));
        StudioWork.Seen seen = settle(work);
        assertEquals(List.of("taczspray.studio.bad_finish", "taczspray.studio.in_file"),
                seen.problems().stream().map(StudioWork.Note::key).toList());
        // the "lit" that has nothing to show for it is the one mistake the picture's own line stands for
        assertEquals(List.of("taczspray.studio.in_file"), finish(dir, "both", work, "\"lit\": 1").problems().stream()
                .map(StudioWork.Note::key).toList());
    }

    @Test
    void aMistakeAPaintOnlySavePutsRightIsStillAnswered(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "late");
        // a field nothing reads, saved together with a texture that does not read
        Path texture = dir.resolve("studio/late/" + StudioFiles.TEXTURE);
        BufferedImage image = ImageIO.read(texture.toFile());
        Path json = dir.resolve("finishes/late/finish.json");
        Files.writeString(json, "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \""
                + layouts().of(GUN) + "\", \"on_inspct\": []}");
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock + 5000));
        save(texture, new BufferedImage(image.getWidth() + 8, image.getHeight(), BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen broken = settle(work);
        assertNotNull(broken.problem());
        assertEquals(List.of(), broken.told());
        // the texture alone is put right: what finish.json was read as is still owed
        save(texture, image);
        StudioWork.Seen seen = settle(work);
        assertNull(seen.problem());
        assertEquals(1, seen.told().size());
        assertEquals(1, seen.remarks().size(), seen.remarks().toString());
    }

    @Test
    void aPaintingOpenedAgainAsksTheGunPackWhichPartsThereAre(@TempDir Path dir) throws Exception {
        String item = "\"inside\": {\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"%s\"}";
        painted(dir, "again");
        StudioWork work = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "again");
        settle(work);
        // without the gun pack's model only the editor's is known, which has no cartridges: one is known by its
        // name, and never said to be no part of the gun
        StudioWork.Seen seen = finish(dir, "again", work, item.formatted("shell_part"));
        assertEquals(List.of(), seen.problems());
        assertEquals(1, seen.remarks().size());
        assertEquals(List.of(), finish(dir, "again", work, item.formatted("bullet_anything")).problems());
        assertEquals(List.of("\"bone\": this gun has no part called handgaurd. The closest name is handguard"),
                texts(finish(dir, "again", work, item.formatted("handgaurd")).problems()));
        // with it, as the game opens a painting
        work.modelled(PARTS);
        seen = finish(dir, "again", work, item.formatted("shell_part"));
        assertEquals(1, seen.remarks().size());
        assertEquals(List.of("\"bone\": this gun has no part called shel_part. The closest name is shell_part"),
                texts(finish(dir, "again", work, item.formatted("shel_part")).problems()));
        // a model that is not to be found leaves what is known as it was
        work.modelled(null);
        assertEquals(List.of(), finish(dir, "again", work, item.formatted("shell_part")).problems());
    }

    // the shapes a finish adds

    private static final String SHAPE_CUBE = "{\"origin\": [-1, 8, -1], \"size\": [2, 1, 10], \"inflate\": -0.05}";

    /** Saves the work folder's model as an editor would: the gun's parts, and these groups after them. */
    private void saveModel(Path dir, String name, String... groups) throws IOException {
        Path model = dir.resolve("studio/" + name + "/" + StudioFiles.MODEL);
        String bones = PARTS.substring(PARTS.indexOf("[{\"name\": \"root\""), PARTS.lastIndexOf("]}]}"));
        Files.writeString(model, "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": {}, "
                + "\"bones\": " + bones + (groups.length == 0 ? ""
                : ", " + String.join(", ", groups)) + "]}]}");
        clock += 5000;
        Files.setLastModifiedTime(model, FileTime.fromMillis(clock));
    }

    private static String shapeGroup(String name, String parent, String... cubes) {
        return "{\"name\": \"" + name + "\", \"parent\": \"" + parent + "\", \"pivot\": [0, 0, 0], \"cubes\": ["
                + String.join(", ", cubes) + "]}";
    }

    @Test
    void theShapesFileIsTakenAwayOnlyWhenThePainterDeletesTheGroups(@TempDir Path dir) throws Exception {
        painted(dir, "xp");
        Path file = dir.resolve("finishes/xp/" + ShapeModel.FILE);
        // put there by hand, or copied back from somewhere: a painting opened again on the model the gun pack has
        // leaves it as it is
        String byHand = "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"bones\": ["
                + shapeGroup("shape_xp", "handguard", SHAPE_CUBE) + "]}]}";
        Files.writeString(file, byHand);
        StudioWork work = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "xp");
        settle(work);
        assertEquals(byHand, Files.readString(file));
        // a save of the model without groups leaves it too: it never had any
        saveModel(dir, "xp");
        settle(work);
        assertEquals(byHand, Files.readString(file));
        // groups saved are taken out, over it
        saveModel(dir, "xp", shapeGroup("shape_glow", "handguard", SHAPE_CUBE));
        assertNotNull(settle(work));
        assertTrue(Files.readString(file).contains("shape_glow"));
        assertFalse(Files.readString(file).contains("shape_xp"));
        // and their painter deleting them takes it away
        saveModel(dir, "xp");
        settle(work);
        assertFalse(Files.exists(file));
    }

    @Test
    void aGroupFinishJsonDoesNotListIsOnlyRemarkedOnWhateverIsWrongWithIt(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "xp");
        saveModel(dir, "xp", shapeGroup("shape_xp", "handguard", SHAPE_CUBE), shapeGroup("shape_empty", "handguard"),
                "{\"name\": \"shape_turned\", \"parent\": \"handguard\", \"rotation\": [0, 10, 0], \"cubes\": ["
                        + SHAPE_CUBE + "]}");
        settle(work);
        StudioWork.Seen seen = finish(dir, "xp", work,
                "\"shapes\": {\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"light\": 15}}");
        assertEquals(List.of(), seen.problems());
        assertEquals(List.of("the model has the group shape_empty, and \"shapes\" in finish.json does not list it, so "
                + "it is not drawn", "the model has the group shape_turned, and \"shapes\" in finish.json does not list "
                + "it, so it is not drawn"), texts(seen.remarks()));
        assertEquals(1, work.look().shapes().size());
        assertEquals(15, work.look().shapes().get(0).light());
        // and a server reads the finish as it is shown here
        CustomFinish read = CustomFinish.readFolder(dir.resolve("finishes/xp"), layouts());
        assertEquals(1, read.look().shapes().size());
        // the one listed is checked
        seen = finish(dir, "xp", work, "\"shapes\": {\"shape_turned\": {\"texture\": \"minecraft:block/lava_still\"}}");
        assertEquals(1, seen.problems().size(), seen.problems().toString());
        assertTrue(texts(seen.problems()).get(0).contains("turned itself"), seen.problems().toString());
    }

    @Test
    void shapesThatCannotBeReadAreLeftOutAndTheRestOfTheFinishIsShown(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "xp");
        String item = "\"inside\": {\"item\": \"minecraft:emerald\", \"at\": [0, 0, 0], \"bone\": \"handguard\"}";
        saveModel(dir, "xp", "{\"name\": \"shape_xp\", \"parent\": \"handguard\", \"rotation\": [0, 10, 0], "
                + "\"cubes\": [" + SHAPE_CUBE + "]}");
        settle(work);
        StudioWork.Seen seen = finish(dir, "xp", work, item + ", "
                + "\"shapes\": {\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\"}}");
        assertEquals(1, seen.problems().size(), seen.problems().toString());
        assertEquals(ShapeModel.FILE, seen.problems().get(0).args().get(0));
        assertTrue(texts(seen.problems()).get(0).endsWith("the shapes are not drawn, the rest of the finish is"),
                seen.problems().toString());
        assertEquals(1, work.look().inside().size(), "the item is shown");
        assertEquals(List.of(), work.look().shapes());
        // a shape listed whose group the model has not
        saveModel(dir, "xp", shapeGroup("shape_xp", "handguard", SHAPE_CUBE));
        settle(work);
        seen = finish(dir, "xp", work, item + ", \"shapes\": {\"shape_xq\": {\"texture\": "
                + "\"minecraft:block/lava_still\"}}");
        assertEquals(1, seen.problems().size(), seen.problems().toString());
        assertTrue(texts(seen.problems()).get(0).contains("The closest name is shape_xp"), seen.problems().toString());
        assertTrue(texts(seen.problems()).get(0).endsWith("the shapes are not drawn, the rest of the finish is"));
        assertEquals(1, work.look().inside().size(), "the item is shown");
        assertEquals(List.of(), work.look().shapes());
    }

    @Test
    void aGroupNamedInCapitalsIsSaidToBeNoShape(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "xp");
        saveModel(dir, "xp", shapeGroup("Shape_xp", "handguard", SHAPE_CUBE));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertEquals(List.of("the group Shape_xp is no shape: a shape's group is named in lower case, shape_ then "
                + "lower-case letters, digits and _, like shape_xp. Rename it in Blockbench's Outliner"),
                texts(seen.remarks()));
        assertEquals(StudioFiles.MODEL, seen.remarks().get(0).args().get(0));
        assertFalse(Files.exists(dir.resolve("finishes/xp/" + ShapeModel.FILE)));
    }

    @Test
    void theShapesPiecesAreCountedTogetherWithTheGamesTextures(@TempDir Path dir) throws Exception {
        StudioWork work = painted(dir, "xp").sizing(texture -> texture.equals("minecraft:block/lava_still")
                ? new int[]{16, 16} : null);
        String big = "{\"origin\": [-32, -32, -32], \"size\": [64, 64, 64]}";
        saveModel(dir, "xp", shapeGroup("shape_a", "handguard", big, big), shapeGroup("shape_b", "handguard", big));
        settle(work);
        String lava = "{\"texture\": \"minecraft:block/lava_still\", \"scale\": 0.25}";
        // each alone is drawn
        assertEquals(List.of(), finish(dir, "xp", work, "\"shapes\": {\"shape_a\": " + lava + "}").problems());
        assertEquals(List.of(), finish(dir, "xp", work, "\"shapes\": {\"shape_b\": " + lava + "}").problems());
        // together the second is not
        StudioWork.Seen seen = finish(dir, "xp", work, "\"shapes\": {\"shape_a\": " + lava + ", \"shape_b\": "
                + lava + "}");
        assertEquals(List.of("taczspray.studio.bad_shape"), seen.problems().stream().map(StudioWork.Note::key)
                .toList());
        assertTrue(texts(seen.problems()).get(0).startsWith("shape_b: cut where the frames of "
                + "minecraft:block/lava_still end, at \"scale\" 0.25, its faces come to 1536 pieces, and those of the "
                + "shapes before it to 3072"), seen.problems().toString());
    }
}
