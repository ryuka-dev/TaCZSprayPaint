package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A finish painted by hand: how its picture is packed, and what the server asks of its folder before offering it. */
class PictureTest {
    /** The layouts the mod ships: ak47's differs between TaCZ releases, aa12's does not. */
    private static Layouts layouts(String tacz) throws IOException {
        return Layouts.load(tacz);
    }

    private static int[] sizeOf(String layout) throws IOException {
        return layouts("1.2.0").size(layout);
    }

    private static void write(Path folder, String json, BufferedImage paint) throws IOException {
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("finish.json"), json);
        ImageIO.write(paint, "png", folder.resolve("paint.png").toFile());
    }

    private static BufferedImage paint(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 10; y < 40; y++) {
            for (int x = 10; x < 60; x++) {
                image.setRGB(x, y, 0xFF2060C0);
            }
        }
        return image;
    }

    private static List<String> read(Path dir, String tacz) throws IOException {
        return CustomFinish.readAll(dir, layouts(tacz)).stream().map(c -> c.look().look()).toList();
    }

    @Test
    void howSeeThroughTheGunIsTravelsWithThePicture() {
        int[] argb = new int[64 * 32];
        byte[] see = new byte[argb.length];
        argb[0] = 0xFF204060;
        argb[1] = 0xFF204060;
        see[1] = (byte) 128;            // painted glass
        see[2] = (byte) 200;            // the gun's own surface as glass: nothing painted there
        argb[3] = 0xFF204060;
        see[3] = (byte) 255;            // painted, then hidden: the paint could never be seen and is left out
        see[4] = (byte) 240;            // glass thinner than the game draws is not drawn
        Picture.Pixels back = Picture.of("ak47_full_12", 64, 32, argb, null, see).pixels();
        assertEquals(0xFF204060, back.argb()[1]);
        assertEquals(0, back.argb()[3]);
        assertNotNull(back.see());
        assertEquals(0, back.see()[0]);
        assertEquals(128, back.see()[1] & 0xFF);
        assertEquals(200, back.see()[2] & 0xFF);
        assertEquals(255, back.see()[3] & 0xFF);
        assertEquals(255, back.see()[4] & 0xFF);
        assertTrue(back.painted());
        assertNull(Picture.of("ak47_full_12", 64, 32, argb).pixels().see(), "none marked: all of it solid");
        assertNull(Picture.of("ak47_full_12", 64, 32, argb, null, new byte[argb.length]).pixels().see());
        assertThrows(IllegalArgumentException.class,
                () -> Picture.of("ak47_full_12", 64, 32, argb, null, new byte[5]));
    }

    @Test
    void aPictureThatOnlyHidesPartsIsAPicture() {
        byte[] see = new byte[64 * 32];
        see[100] = (byte) 255;
        Picture.Pixels back = Picture.of("ak47_full_12", 64, 32, new int[64 * 32], null, see).pixels();
        assertEquals(255, back.see()[100] & 0xFF);
        assertTrue(!back.painted());
    }

    /** What a server could send that this mod never packs. */
    @Test
    void seeThroughDataThisModNeverPacksIsRefused() throws Exception {
        int count = 64 * 32;
        // six bytes a pixel: colour, wear, how see-through
        byte[] raw = new byte[count * 6];
        raw[0] = (byte) 0xFF;                   // pixel 0 painted
        raw[count * 5] = (byte) 255;            // and not drawn
        assertThrows(IllegalArgumentException.class,
                () -> new Picture("ak47_full_12", 64, 32, deflate(raw)).pixels(), "paint where the gun is not drawn");
        byte[] thin = new byte[count * 6];
        thin[count * 5 + 9] = (byte) 240;
        assertThrows(IllegalArgumentException.class,
                () -> new Picture("ak47_full_12", 64, 32, deflate(thin)).pixels(), "glass thinner than is drawn");
        // the format before this plane, five bytes a pixel, is not this one
        byte[] old = new byte[count * 5];
        old[0] = (byte) 0xFF;
        assertThrows(IllegalArgumentException.class,
                () -> new Picture("ak47_full_12", 64, 32, deflate(old)).pixels());
        assertThrows(IllegalArgumentException.class,
                () -> new Picture("ak47_full_12", 64, 32, deflate(new byte[count * 6])).pixels(), "nothing at all");
    }

    private static byte[] deflate(byte[] raw) {
        java.util.zip.Deflater deflater = new java.util.zip.Deflater();
        deflater.setInput(raw);
        deflater.finish();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
        return out.toByteArray();
    }

    @Test
    void glassMarksAreReadByBrightness() {
        // 4x1 marks for a 4x1 picture... the smallest picture is 16 a side, so 16x16 with the first row marked
        int[] marks = new int[16 * 16];
        marks[0] = 0xFF000000;      // black: solid
        marks[1] = 0xFF808080;      // mid grey: glass
        marks[2] = 0xFFFFFFFF;      // white: not drawn
        marks[3] = 0xFFF0F0F0;      // nearly white: thinner than is drawn, so not drawn
        marks[4] = 0x80FFFFFF;      // white brushed on half as hard: glass
        byte[] see = Picture.see(marks, 16, 16, 16);
        assertNotNull(see);
        assertEquals(0, see[0]);
        assertEquals(128, see[1] & 0xFF);
        assertEquals(255, see[2] & 0xFF);
        assertEquals(255, see[3] & 0xFF);
        assertEquals(128, see[4] & 0xFF);
        assertNull(Picture.see(new int[16 * 16], 16, 16, 16));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Picture.see(new int[24 * 24], 24, 16, 16));
        assertTrue(e.getMessage().startsWith("the glass picture"), e.getMessage());
    }

    @Test
    void whereThePaintComesOffTravelsWithThePicture() {
        int[] argb = new int[64 * 32];
        byte[] readiness = new byte[argb.length];
        for (int i = 0; i < argb.length; i += 2) {
            argb[i] = 0xFF204060;
            readiness[i] = (byte) (i % 256);
        }
        readiness[1] = 77;   // on a bare pixel: nothing to come off
        Picture.Pixels back = Picture.of("ak47_full_12", 64, 32, argb, readiness).pixels();
        assertArrayEquals(argb, back.argb());
        readiness[1] = 0;
        assertArrayEquals(readiness, back.readiness());
        // a picture nobody marked says so, rather than carry a map of nothing
        assertNull(Picture.of("ak47_full_12", 64, 32, argb).pixels().readiness());
        assertNull(Picture.of("ak47_full_12", 64, 32, argb, new byte[argb.length]).pixels().readiness());
        assertThrows(IllegalArgumentException.class, () -> Picture.of("ak47_full_12", 64, 32, argb, new byte[5]));
    }

    @Test
    void marksAreReadByTheirBrightnessAtAnyOfThePicturesSizes() {
        // 4x2 marks for an 8x4 picture: white, mid grey, black, and nothing
        int[] marks = {0xFFFFFFFF, 0xFF808080, 0xFF000000, 0, 0x80FFFFFF, 0xFFFF0000, 0, 0};
        byte[] r = Picture.readiness(marks, 4, 8, 4);
        assertNotNull(r);
        assertEquals(255, r[0] & 0xFF);
        assertEquals(255, r[8 + 1] & 0xFF);
        assertEquals(128, r[2] & 0xFF);
        assertEquals(0, r[4]);
        assertEquals(0, r[6]);
        assertEquals(128, r[2 * 8] & 0xFF);          // white laid on half as thick
        assertEquals(76, r[2 * 8 + 2] & 0xFF);       // a colour counts by how bright it is
        // twice as fine as the picture: each pixel takes the mark at its middle
        byte[] fine = Picture.readiness(new int[]{0, 0, 0, 0xFFFFFFFF}, 2, 1, 1);
        assertNotNull(fine);
        assertEquals(255, fine[0] & 0xFF);
        assertNull(Picture.readiness(new int[8], 4, 8, 4));
        assertThrows(IllegalArgumentException.class, () -> Picture.readiness(new int[9], 3, 8, 4));
        assertThrows(IllegalArgumentException.class, () -> Picture.checkMarks(64, 64, 512, 512));
    }

    @Test
    void wearMarksBesideAPaintingAreReadWithIt(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        String json = "{\"v\": 1, \"name\": \"Dragon\", \"grade\": 5, \"gun\": \"tacz:ak47\", "
                + "\"layout\": \"ak47_full_12\"}";
        write(dir.resolve("dragon"), json, paint(size[0], size[1]));
        assertNull(CustomFinish.readAll(dir, layouts("1.2.0")).get(0).look().picture().pixels().readiness());
        BufferedImage marks = new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 30; x++) {
            marks.setRGB(x, 12, 0xFFFFFFFF);
        }
        ImageIO.write(marks, "png", dir.resolve("dragon/wear.png").toFile());
        byte[] r = CustomFinish.readAll(dir, layouts("1.2.0")).get(0).look().picture().pixels().readiness();
        assertNotNull(r);
        assertEquals(255, r[12 * size[0] + 20] & 0xFF);
        assertEquals(0, r[12 * size[0] + 5]);       // marked, but nothing is painted there
        assertEquals(0, r[13 * size[0] + 20]);
        // marks that are not the painting's shape leave the finish out, and the log says why
        ImageIO.write(new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB), "png",
                dir.resolve("dragon/wear.png").toFile());
        assertEquals(List.of(), read(dir, "1.2.0"));
    }

    @Test
    void aPictureComesBackAsItWasPacked() {
        int[] argb = new int[64 * 32];
        Random random = new Random(5);
        for (int i = 0; i < argb.length; i += 3) {
            argb[i] = random.nextInt() | 0x01000000;
        }
        argb[5] = 0x00ABCDEF;   // see-through: bare, whatever its colour
        Picture p = Picture.of("ak47_full_12", 64, 32, argb);
        int[] back = p.argb();
        argb[5] = 0;
        assertArrayEquals(argb, back);
        assertTrue(p.packed().length < argb.length * 4);
    }

    @Test
    void dataThatIsNotAPictureOfThatSizeIsRefused() {
        Picture p = Picture.of("x", 64, 32, filled(64 * 32));
        assertThrows(IllegalArgumentException.class, () -> new Picture("x", 64, 64, p.packed()).argb());
        assertThrows(IllegalArgumentException.class, () -> new Picture("x", 32, 32, p.packed()).argb());
        assertThrows(IllegalArgumentException.class, () -> new Picture("x", 64, 32, new byte[]{1, 2, 3}).argb());
        assertThrows(IllegalArgumentException.class, () -> new Picture("x", 64, 32, new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> new Picture("Bad Name", 64, 32, p.packed()));
        assertThrows(IllegalArgumentException.class, () -> Picture.of("x", 2048, 32, new int[2048 * 32]));
        assertThrows(IllegalArgumentException.class, () -> Picture.of("x", 64, 32, new int[64 * 32]).argb(),
                "a picture with no paint");
    }

    private static int[] filled(int n) {
        int[] argb = new int[n];
        java.util.Arrays.fill(argb, 0xFF102030);
        return argb;
    }

    @Test
    void aPictureIsTheTexturesSizeOrTwoOrFourTimesIt() {
        assertEquals(1, Picture.times(256, 256, 256, 256));
        assertEquals(2, Picture.times(512, 512, 256, 256));
        assertEquals(4, Picture.times(1024, 1024, 256, 256));
        assertThrows(IllegalArgumentException.class, () -> Picture.times(768, 768, 256, 256));
        assertThrows(IllegalArgumentException.class, () -> Picture.times(512, 256, 256, 256));
        assertThrows(IllegalArgumentException.class, () -> Picture.times(128, 128, 256, 256));
    }

    @Test
    void theLayoutOfAGunDependsOnTheTaczRelease() throws IOException {
        assertEquals("ak47_full_12", layouts("1.2.0").of("tacz:ak47"));
        assertEquals("ak47_full_117", layouts("1.1.8").of("tacz:ak47"));
        assertEquals(layouts("1.1.6").of("tacz:aa12"), layouts("1.2.0").of("tacz:aa12"));
        assertNull(layouts("1.2.0").of("tacz:no_such_gun"));
        assertNull(layouts("1.2.0").of("other:ak47"));
        assertEquals(Set.of("1.1.7", "1.1.8"), layouts("1.2.0").familiesOf("tacz:ak47", "ak47_full_117"));
        assertEquals(256, sizeOf("ak47_full_12")[0]);
    }

    @Test
    void aPaintedFinishReadsForItsGunOnly(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        write(dir.resolve("dragon"), """
                {"v": 1, "name": "Dragon", "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12",
                 "anim": [{"type": "sweep", "period": 3, "width": 2, "strength": 0.5}]}
                """, paint(size[0], size[1]));
        List<CustomFinish> read = CustomFinish.readAll(dir, layouts("1.2.0"));
        assertEquals(1, read.size());
        CustomFinish f = read.get(0);
        assertEquals(Set.of("tacz:ak47"), f.guns());
        assertTrue(f.look().full());
        Picture picture = f.look().picture();
        assertNotNull(picture);
        assertEquals("ak47_full_12", picture.layout());
        assertEquals(0xFF2060C0, picture.argb()[10 * size[0] + 10]);
        assertEquals(0, picture.argb()[0]);
        // the swatch the reveal shows is the paint's colour
        assertEquals(CustomFinish.SWATCH, f.look().size());
        assertEquals(0x2060C0, f.look().at(3, 3));
    }

    private static String nearKey(String layout) throws IOException {
        return keyOf(layout, "near_keys");
    }

    private static String keyOf(String layout, String which) throws IOException {
        try (var in = PictureTest.class.getResourceAsStream("/assets/taczspray/finishes/layouts.json")) {
            return com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in,
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("layouts")
                    .getAsJsonObject(layout).getAsJsonObject(which).keySet().iterator().next();
        }
    }

    /** The paper a painted finish says it was painted on goes with its pictures: the near one and the far one. */
    @Test
    void aPaintedFinishCarriesItsPaper(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        int[] far = layouts("1.2.0").farSize("ak47_full_12");
        String near = "1".repeat(64);
        String farPaper = "2".repeat(64);
        write(dir.resolve("dragon"), "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\", "
                + "\"paper\": {\"near\": \"" + near + "\", \"far\": \"" + farPaper + "\"}}", paint(size[0], size[1]));
        ImageIO.write(paint(far[0], far[1]), "png", dir.resolve("dragon/far.png").toFile());
        CustomFinish f = only(dir);
        assertEquals(near, f.look().picture().paper());
        assertEquals(farPaper, f.look().far().paper());
        // without "paper", none is known
        write(dir.resolve("dragon"), "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\"}",
                paint(size[0], size[1]));
        assertNull(only(dir).look().picture().paper());
        assertNull(only(dir).look().far().paper());
        assertTrue(FinishReport.unknownFields(json("{\"paper\": {\"near\": \"" + near + "\", \"far\": \"" + near
                + "\"}}")).isEmpty(), "\"paper\" and its fields are read");
        assertEquals(1, FinishReport.unknownFields(json("{\"paper\": {\"nera\": \"" + near + "\"}}")).size());
    }

    /** A "paper" that is not one refuses the finish, as any field written wrongly does. */
    @Test
    void aPaperThatIsNotOneIsRefused(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        for (String paper : new String[]{"\"abc\"", "{\"near\": \"" + "G".repeat(64) + "\"}",
                "{\"near\": \"" + "a".repeat(63) + "\"}", "{\"far\": 5}", "{\"near\": \"" + "A".repeat(64) + "\"}"}) {
            write(dir.resolve("dragon"), "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": "
                    + "\"ak47_full_12\", \"paper\": " + paper + "}", paint(size[0], size[1]));
            assertEquals(List.of(), read(dir, "1.2.0"), paper);
        }
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CustomFinish.paper(json("{\"paper\": {\"near\": \"xyz\"}}")));
        assertTrue(e.getMessage().contains("\"near\" in \"paper\""), e.getMessage());
        // and a pattern has no paper
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("stripes",
                json("{\"v\": 1, \"grade\": 1, \"paper\": {}}"), 1, new int[]{0}));
    }

    /**
     * A painted finish loads where its layout is the gun's here, where a gun of each layout is laid out alike (the
     * names were split for their regions: mk14 across TaCZ releases), or where a gun here is laid out as its paper
     * says; nowhere else.
     */
    @Test
    void aPaintingLoadsWhereItsPaperIs(@TempDir Path dir) throws IOException {
        assertEquals("mk14_full_12", layouts("1.2.0").of("tacz:mk14"));
        int[] mk = sizeOf("mk14_full_116");
        write(dir.resolve("mk"), "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:mk14\", \"layout\": \"mk14_full_116\"}",
                paint(mk[0], mk[1]));
        assertEquals(List.of("custom_mk"), read(dir, "1.2.0"), "another name, laid out alike");
        Files.delete(dir.resolve("mk/finish.json"));
        Files.delete(dir.resolve("mk/paint.png"));
        Files.delete(dir.resolve("mk"));

        int[] ak = sizeOf("ak47_full_117");
        String json = "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_117\"";
        write(dir.resolve("ak"), json + "}", paint(ak[0], ak[1]));
        assertEquals(List.of(), read(dir, "1.2.0"), "laid out otherwise, and no paper");
        write(dir.resolve("ak"), json + ", \"paper\": {\"near\": \"" + "3".repeat(64) + "\"}}", paint(ak[0], ak[1]));
        assertEquals(List.of(), read(dir, "1.2.0"), "a paper no gun here is laid out as");
        write(dir.resolve("ak"), json + ", \"paper\": {\"near\": \"" + nearKey("ak47_full_12") + "\"}}",
                paint(ak[0], ak[1]));
        assertEquals(List.of("custom_ak"), read(dir, "1.2.0"), "painted on paper a gun here is laid out as");
        assertEquals(List.of("custom_ak"), read(dir, "1.1.8"), "and on its own layout's release");
    }

    @Test
    void aPictureForAnotherReleasesLayoutIsLeftOut(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        write(dir.resolve("dragon"), "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\"}",
                paint(size[0], size[1]));
        assertEquals(List.of("custom_dragon"), read(dir, "1.2.0"));
        assertEquals(List.of(), read(dir, "1.1.8"));
        // without the layouts, a painted finish cannot be checked, so it is left out
        assertEquals(List.of(), CustomFinish.readAll(dir).stream().map(c -> c.look().look()).toList());
    }

    @Test
    void aPictureOfTheWrongSizeOrWithoutBareSpaceIsLeftOut(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        String json = "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\"}";
        write(dir.resolve("a_small"), json, paint(size[0] / 2, size[1] / 2));
        write(dir.resolve("b_odd"), json, paint(size[0] + 64, size[1] + 64));
        write(dir.resolve("c_twice"), json, paint(size[0] * 2, size[1] * 2));
        write(dir.resolve("d_whole_texture"), json, new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_RGB));
        write(dir.resolve("e_nothing_painted"), json, new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB));
        // a pattern beside it for the reveal does not make a bare picture a finish
        write(dir.resolve("f_nothing_painted_with_a_pattern"), json,
                new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB));
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png",
                dir.resolve("f_nothing_painted_with_a_pattern/pattern.png").toFile());
        write(dir.resolve("g_with_a_pattern"), json, paint(size[0], size[1]));
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png",
                dir.resolve("g_with_a_pattern/pattern.png").toFile());
        assertEquals(List.of("custom_c_twice", "custom_g_with_a_pattern"), read(dir, "1.2.0"));
    }

    @Test
    void aPictureWithNothingPaintedIsNoPicture() {
        assertThrows(IllegalArgumentException.class, () -> Picture.of("ak47_full_12", 64, 64, new int[64 * 64]));
        // see-through pixels with a colour left in them are bare as well
        int[] ghosts = new int[64 * 64];
        java.util.Arrays.fill(ghosts, 0x00FFFFFF);
        assertThrows(IllegalArgumentException.class, () -> Picture.of("ak47_full_12", 64, 64, ghosts));
    }

    @Test
    void nothingMayFollowAPicturesPackedPixels() {
        Picture p = Picture.of("ak47_full_12", 64, 64, filled(64 * 64));
        byte[] more = java.util.Arrays.copyOf(p.packed(), p.packed().length + 3);
        assertThrows(IllegalArgumentException.class, () -> new Picture("ak47_full_12", 64, 64, more).argb());
    }

    @Test
    void whatOnlyAPatternHasIsRefusedForAPicture() {
        Picture p = Picture.of("ak47_full_12", 64, 64, filled(64 * 64));
        int[] swatch = new int[CustomFinish.SWATCH * CustomFinish.SWATCH];
        String base = "\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\"";
        assertNotNull(CustomFinish.parse("x", json("{" + base + "}"), CustomFinish.SWATCH, swatch, p));
        for (String extra : new String[]{"\"cover\": \"shell\"", "\"projection\": \"side\"", "\"pixel\": 0.5",
                "\"guns\": [\"tacz:ak47\"]", "\"anim\": [{\"type\": \"flow\", \"speed\": 1}]"}) {
            assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                    json("{" + base + ", " + extra + "}"), CustomFinish.SWATCH, swatch, p), extra);
        }
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json("{\"v\": 1, \"grade\": 5}"), CustomFinish.SWATCH, swatch, p), "no gun");
        // and a pattern cannot name a gun the painted way
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json("{" + base + "}"), 16, new int[256]));
    }

    private static final String AK = "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\"";

    private static BufferedImage marks(int w, int h, int argb) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 12; y < 20; y++) {
            for (int x = 12; x < 30; x++) {
                image.setRGB(x, y, argb);
            }
        }
        return image;
    }

    private static CustomFinish only(Path dir) throws IOException {
        List<CustomFinish> all = CustomFinish.readAll(dir, layouts("1.2.0"));
        assertEquals(1, all.size());
        return all.get(0);
    }

    @Test
    void glassMarkedBesideAPaintingIsReadWithIt(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        write(dir.resolve("glassy"), AK + "}", paint(size[0], size[1]));
        ImageIO.write(marks(size[0], size[1], 0xFF808080), "png", dir.resolve("glassy/glass.png").toFile());
        Picture.Pixels pixels = only(dir).look().picture().pixels();
        assertNotNull(pixels.see());
        assertEquals(128, pixels.see()[12 * size[0] + 12] & 0xFF, "painted glass");
        assertEquals(0xFF2060C0, pixels.argb()[12 * size[0] + 12]);
        assertEquals(128, pixels.see()[12 * size[0] + 29] & 0xFF);
        assertEquals(0, pixels.see()[30 * size[0] + 12]);
    }

    @Test
    void aFinishMayOnlyMakeTheGunSeeThrough(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        Path folder = dir.resolve("hole");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("finish.json"), AK + "}");
        // nothing there yet: a finish for one gun with neither paint nor marks
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        ImageIO.write(marks(size[0], size[1], 0xFFFFFFFF), "png", folder.resolve("glass.png").toFile());
        CustomFinish f = only(dir);
        Picture.Pixels pixels = f.look().picture().pixels();
        assertTrue(!pixels.painted());
        assertEquals(255, pixels.see()[12 * size[0] + 12] & 0xFF);
        assertEquals(CustomFinish.NO_PAINT, f.look().at(0, 0), "its swatch is a plain grey, not black");
        assertEquals(Set.of("tacz:ak47"), f.guns());
    }

    @Test
    void theFarModelMayBePaintedOnItsOwnTexture(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        int[] far = layouts("1.2.0").farSize("ak47_full_12");
        assertNotNull(far);
        Path folder = dir.resolve("both");
        write(folder, AK + "}", paint(size[0], size[1]));
        ImageIO.write(paint(far[0], far[1]), "png", folder.resolve("far.png").toFile());
        ImageIO.write(marks(far[0], far[1], 0xFFFFFFFF), "png", folder.resolve("far_wear.png").toFile());
        CustomFinish f = only(dir);
        Picture farPicture = f.look().far();
        assertNotNull(farPicture);
        assertEquals(far[0], farPicture.width());
        Picture.Pixels pixels = farPicture.pixels();
        assertEquals(0xFF2060C0, pixels.argb()[12 * far[0] + 12]);
        assertEquals(255, pixels.readiness()[12 * far[0] + 12] & 0xFF);
        assertNull(pixels.see());
        assertEquals(f.look().picture().packed().length + farPicture.packed().length, CustomFinish.packed(f.look()));

        // one that is not the far model's texture's size, or 2 or 4 times it, is not the far model's
        ImageIO.write(paint(far[0] * 3, far[1] * 3), "png", folder.resolve("far.png").toFile());
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        // and one with nothing on it is a mistake, not a far model left bare
        ImageIO.write(new BufferedImage(far[0], far[1], BufferedImage.TYPE_INT_ARGB), "png",
                folder.resolve("far.png").toFile());
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
    }

    @Test
    void anItemInsideIsForAPaintedFinishAndGlassByNumberForAPattern(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        String inside = ", \"inside\": {\"item\": \"minecraft:amethyst_shard\", \"at\": [0, 8.5, -6], \"spin\": 6}";
        write(dir.resolve("shard"), AK + inside + "}", paint(size[0], size[1]));
        List<String> asked = new java.util.ArrayList<>();
        List<CustomFinish> read = CustomFinish.readAll(dir, layouts("1.2.0"), item -> {
            asked.add(item);
            return false;
        });
        assertEquals(1, read.size(), "an item this game has not does not cost the finish");
        assertEquals(List.of("minecraft:amethyst_shard"), asked);
        assertEquals(List.of(new Inside("minecraft:amethyst_shard", 0, 8.5, -6, Inside.DEFAULT_SIZE, 0, 6,
                Inside.ROOT)), read.get(0).look().inside());

        Picture p = Picture.of("ak47_full_12", 64, 64, filled(64 * 64));
        int[] swatch = new int[CustomFinish.SWATCH * CustomFinish.SWATCH];
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(AK + ", \"glass\": 0.5}"), CustomFinish.SWATCH, swatch, p), "a painting marks its glass");
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(AK + ", \"inside\": 3}"), CustomFinish.SWATCH, swatch, p));
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(AK + ", \"inside\": {\"item\": \"minecraft:stick\", \"at\": [0, 0, 999]}}"),
                CustomFinish.SWATCH, swatch, p));

        String pattern = "{\"v\": 1, \"grade\": 2";
        assertEquals(0, CustomFinish.parse("x", json(pattern + "}"), 16, new int[256]).look().glass());
        assertEquals(153, CustomFinish.parse("x", json(pattern + ", \"glass\": 0.6}"), 16, new int[256]).look().glass());
        assertEquals(0, CustomFinish.parse("x", json(pattern + ", \"glass\": 0}"), 16, new int[256]).look().glass());
        for (String bad : new String[]{"0.95", "0.01", "-0.5", "1", "NaN"}) {
            assertThrows(RuntimeException.class, () -> CustomFinish.parse("x",
                    json(pattern + ", \"glass\": " + bad + "}"), 16, new int[256]), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(pattern + inside + "}"), 16, new int[256]), "a pattern knows no inside of a gun");
    }

    @Test
    void aFinishSaysWhatItDoesWhenInspectedAndBringsThePictureItIsShownBy(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        String inside = ", \"inside\": {\"item\": \"minecraft:amethyst_shard\", \"at\": [0, 8.5, -6]}";
        String roll = ", \"on_inspect\": [{\"t\": 1, \"roll\": 0}, {\"t\": 3, \"roll\": 720, \"ease\": \"out\"}]";
        write(dir.resolve("shard"), AK + inside + roll + "}", paint(size[0], size[1]));
        BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        icon.setRGB(3, 4, 0xFF336699);
        ImageIO.write(icon, "png", dir.resolve("shard/icon.png").toFile());
        // a pattern beside a painting is not what the painting is shown by: it is passed over, whatever it is
        Files.writeString(dir.resolve("shard/pattern.png"), "not a picture");
        CustomFinish finish = only(dir);
        CustomLook look = finish.look();
        assertEquals(3, look.reactions().on(Moment.INSPECT).seconds());
        assertEquals(540, look.reactions().on(Moment.INSPECT).at(Timeline.Channel.ROLL, 2), 1e-9);
        assertNotNull(look.icon());
        assertEquals(32, look.icon().size());
        assertEquals(0xFF336699, look.icon().frames().get(0)[4 * 32 + 3]);
        assertEquals(0x2060C0, look.at(3, 3), "its swatch is still the paint's colour");

        Picture p = Picture.of("ak47_full_12", 64, 64, filled(64 * 64));
        int[] swatch = new int[CustomFinish.SWATCH * CustomFinish.SWATCH];
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x", json(AK + roll + "}"),
                CustomFinish.SWATCH, swatch, p), "nothing inside the gun to turn");
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(AK + inside + ", \"on_inspect\": [{\"t\": 1, \"roll\": 0}, {\"t\": 3, \"roll\": 100}]}"),
                CustomFinish.SWATCH, swatch, p), "it would jump back when the time line ends");

        // a pattern has no item to move, and may light up all the same
        String pattern = "{\"v\": 1, \"grade\": 2";
        String glow = ", \"on_inspect\": [{\"t\": 0, \"glow\": 0}, {\"t\": 1, \"glow\": 1}, {\"t\": 2, \"glow\": 0}]";
        CustomLook lit = CustomFinish.parse("x", json(pattern + glow + "}"), 16, new int[256]).look();
        assertTrue(lit.reactions().lights());
        assertNull(lit.icon());
        assertTrue(CustomFinish.parse("x", json(pattern + "}"), 16, new int[256]).look().reactions().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x", json(pattern + roll + "}"), 16,
                new int[256]));

        // one icon to a finish
        ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "gif",
                dir.resolve("shard/icon.gif").toFile());
        assertEquals(List.of(), read(dir, "1.2.0"));
    }

    @Test
    void aPictureTravelsInPartsAndIsPutTogetherInOrder() {
        byte[] packed = new byte[PictureParts.PART * 2 + 17];
        new Random(3).nextBytes(packed);
        List<byte[]> parts = PictureParts.split(packed);
        assertEquals(3, parts.size());
        PictureParts in = new PictureParts(packed.length);
        assertNull(in.add(0, parts.get(0)));
        assertThrows(IllegalArgumentException.class, () -> in.add(2, parts.get(2)), "out of order");
        assertNull(in.add(1, parts.get(1)));
        assertThrows(IllegalArgumentException.class, () -> in.add(2, parts.get(0)), "more than was said");
        assertArrayEquals(packed, in.add(2, parts.get(2)));
        assertThrows(IllegalArgumentException.class, () -> in.add(3, new byte[]{1}), "after the last");
        assertThrows(IllegalArgumentException.class, () -> new PictureParts(PictureParts.MAX + 1));
        assertThrows(IllegalArgumentException.class, () -> new PictureParts(0));
    }

    @Test
    void aFinishMayHaveSeveralItemsInsideItsGun(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        String two = ", \"inside\": [{\"item\": \"minecraft:emerald\", \"at\": [0, 8, -2], \"bone\": \"bullet\"},"
                + " {\"item\": \"minecraft:gold_nugget\", \"at\": [0, 5, 6], \"turn\": 90}]";
        write(dir.resolve("two"), AK + two + "}", paint(size[0], size[1]));
        List<Inside> inside = only(dir).look().inside();
        assertEquals(2, inside.size());
        assertEquals("bullet", inside.get(0).bone());
        assertEquals(90, inside.get(1).turn());

        Picture p = Picture.of("ak47_full_12", 64, 64, filled(64 * 64));
        int[] swatch = new int[CustomFinish.SWATCH * CustomFinish.SWATCH];
        String one = "{\"item\": \"minecraft:stick\", \"at\": [0, 0, 0]}";
        assertTrue(CustomFinish.parse("x", json(AK + ", \"inside\": []}"), CustomFinish.SWATCH, swatch, p).look()
                .inside().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(AK + ", \"inside\": [" + String.join(", ", java.util.Collections.nCopies(Inside.MAX + 1, one))
                        + "]}"), CustomFinish.SWATCH, swatch, p), "more than a finish may have");
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json(AK + ", \"inside\": [3]}"), CustomFinish.SWATCH, swatch, p));
    }

    @Test
    void aPictureOfThePaintLitGoesWithThePaintAndIsShownAsFarAsTheFinishSays(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        String lamp = ", \"lit\": 1, \"on_inspect\": [{\"t\": 0, \"lit\": 1}, {\"t\": 0.1, \"lit\": 0},"
                + " {\"t\": 0.2, \"lit\": 1}]";
        write(dir.resolve("lamp"), AK + lamp + "}", paint(size[0], size[1]));
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty(), "lit, and no picture of it lit");

        BufferedImage lit = new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB);
        lit.setRGB(12, 12, 0xFFF6DAB4);
        // where nothing is painted there is nothing to light
        lit.setRGB(2, 2, 0xFFF6DAB4);
        ImageIO.write(lit, "png", dir.resolve("lamp/lit.png").toFile());
        CustomLook look = only(dir).look();
        assertEquals(1, look.reactions().lit());
        Picture.Pixels pixels = look.picture().pixels();
        assertNotNull(pixels.lit());
        assertEquals(0xFFF6DAB4, pixels.lit()[12 * size[0] + 12]);
        assertEquals(0, pixels.lit()[2 * size[0] + 2]);
        assertEquals(0xFF2060C0, pixels.argb()[12 * size[0] + 12], "the paint is as painted");
        assertEquals(0xFFF6DAB4, pixels.shown(1)[12 * size[0] + 12]);
        assertEquals(0xFF2060C0, pixels.shown(1)[13 * size[0] + 13], "a pixel the lit picture leaves is the paint's");
        assertEquals(Picture.mix(0xFF2060C0, 0xFFF6DAB4, 0.5), pixels.shown(0.5)[12 * size[0] + 12]);
        assertEquals(0xFF8B9DBA, Picture.mix(0xFF2060C0, 0xFFF6DAB4, 0.5));
        assertTrue(pixels.argb() == pixels.shown(0), "nothing lit is the paint itself");

        // it is the painting's size, and only what changes
        ImageIO.write(new BufferedImage(size[0] * 2, size[1] * 2, BufferedImage.TYPE_INT_ARGB), "png",
                dir.resolve("lamp/lit.png").toFile());
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        ImageIO.write(new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_RGB), "png",
                dir.resolve("lamp/lit.png").toFile());
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());

        // a pattern has no such picture
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json("{\"v\": 1, \"grade\": 2, \"lit\": 1}"), 16, new int[256]));
    }

    private static final String LAVA = "{\"marks\": \"lava.png\", \"texture\": \"minecraft:block/lava_still\"}";

    private static void mark(Path png, int w, int h, int... xyArgb) throws IOException {
        BufferedImage marks = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < xyArgb.length; i += 3) {
            marks.setRGB(xyArgb[i], xyArgb[i + 1], xyArgb[i + 2]);
        }
        ImageIO.write(marks, "png", png.toFile());
    }

    @Test
    void aTileIsWhereItsPictureOfMarksSays(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        write(dir.resolve("flow"), AK + ", \"tiles\": [" + LAVA + "]}", paint(size[0], size[1]));
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty(), "a tile, and no picture of where");

        // where nothing is painted the mark is left out
        mark(dir.resolve("flow/lava.png"), size[0], size[1], 12, 12, 0xFFFFFFFF, 13, 12, 0xFF808080, 2, 2, 0xFFFFFFFF);
        CustomLook look = only(dir).look();
        assertEquals(List.of(new Tiling("lava.png", "minecraft:block/lava_still", null, null, 8)), look.tilings());
        Picture.Pixels pixels = look.picture().pixels();
        assertNotNull(pixels.tiling());
        assertEquals(1, pixels.tiling()[12 * size[0] + 12]);
        assertEquals(255, pixels.shade()[12 * size[0] + 12] & 0xFF);
        assertEquals(128, pixels.shade()[12 * size[0] + 13] & 0xFF);
        assertEquals(0, pixels.tiling()[2 * size[0] + 2]);
        assertEquals(0, pixels.tiling()[20 * size[0] + 20], "unmarked paint is paint");
        assertEquals(0xFF2060C0, pixels.argb()[12 * size[0] + 12], "the paint is as painted");

        // marks only off the paint are a tile with nothing to show; marks of another size are refused
        mark(dir.resolve("flow/lava.png"), size[0], size[1], 2, 2, 0xFFFFFFFF);
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        mark(dir.resolve("flow/lava.png"), size[0] * 3, size[1], 12, 12, 0xFFFFFFFF);
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        // twice as fine is the painting's own size, read coarser
        mark(dir.resolve("flow/lava.png"), size[0] * 2, size[1] * 2, 25, 25, 0xFFFFFFFF);
        assertEquals(1, only(dir).look().picture().pixels().tiling()[12 * size[0] + 12]);

        // a pattern has no tiles
        assertThrows(IllegalArgumentException.class, () -> CustomFinish.parse("x",
                json("{\"v\": 1, \"grade\": 2, \"tiles\": [" + LAVA + "]}"), 16, new int[256]));
    }

    @Test
    void twoTilesMarkingOnePixelAreRefusedNamingBoth(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        Path folder = dir.resolve("flow");
        write(folder, AK + ", \"tiles\": [" + LAVA + ", {\"marks\": \"slime.png\", \"texture\": "
                + "\"minecraft:block/slime_block\"}]}", paint(size[0], size[1]));
        mark(folder.resolve("lava.png"), size[0], size[1], 12, 12, 0xFFFFFFFF, 13, 12, 0xFFFFFFFF, 20, 20, 0xFFFFFFFF);
        mark(folder.resolve("slime.png"), size[0], size[1], 13, 12, 0xFFFFFFFF, 20, 20, 0xFFFFFFFF, 30, 30, 0xFFFFFFFF);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CustomFinish.readFolder(folder, layouts("1.2.0")));
        assertEquals("lava.png and slime.png both mark 2 pixels, the first at x 13, y 12 of slime.png: a pixel takes "
                + "one tile", e.getMessage());
        // said where it is in the picture that marks it, which here is twice as large
        mark(folder.resolve("slime.png"), size[0] * 2, size[1] * 2, 27, 25, 0xFFFFFFFF);
        e = assertThrows(IllegalArgumentException.class, () -> CustomFinish.readFolder(folder, layouts("1.2.0")));
        assertEquals("lava.png and slime.png both mark 1 pixel, the first at x 27, y 25 of slime.png: a pixel takes "
                + "one tile", e.getMessage());
        mark(folder.resolve("slime.png"), size[0], size[1], 30, 30, 0xFFFFFFFF);
        Picture.Pixels pixels = only(dir).look().picture().pixels();
        assertEquals(1, pixels.tiling()[12 * size[0] + 13]);
        assertEquals(2, pixels.tiling()[30 * size[0] + 30]);
    }

    @Test
    void aTilesOwnFramesAreReadFromItsFolderAndTravelWithIt(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        Path folder = dir.resolve("flow");
        write(folder, AK + ", \"tiles\": [{\"marks\": \"xp.png\", \"texture\": \"flow.png\", "
                + "\"animation\": {\"frametime\": 3, \"frames\": [1, {\"index\": 0, \"time\": 7}]}, "
                + "\"colours\": [\"#103010\", \"#80FF80\"]}]}", paint(size[0], size[1]));
        mark(folder.resolve("xp.png"), size[0], size[1], 12, 12, 0xFFFFFFFF);
        // two frames of 4x4, one under the other
        BufferedImage frames = new BufferedImage(4, 8, BufferedImage.TYPE_INT_ARGB);
        frames.setRGB(0, 0, 0xFF112233);
        frames.setRGB(0, 4, 0xFF445566);
        ImageIO.write(frames, "png", folder.resolve("flow.png").toFile());
        CustomLook look = only(dir).look();
        Tiling tile = look.tilings().get(0);
        assertEquals(4, tile.quarters(), "a picture of its own is pixel for pixel with paint.png");
        Tiling.Strip strip = tile.strip();
        assertNotNull(strip);
        assertEquals(4, strip.width());
        assertEquals(4, strip.height());
        assertEquals(2, strip.count());
        assertArrayEquals(new int[]{1, 0}, strip.order());
        assertArrayEquals(new int[]{3, 7}, strip.ticks());
        assertEquals(0xFF112233, strip.argb()[0]);
        assertEquals(0xFF445566, strip.argb()[16]);
        assertArrayEquals(new int[]{0x103010, 0x80FF80}, tile.colours());
        assertEquals(look.picture().packed().length + strip.size(), CustomFinish.packed(look),
                "its frames are sent as its picture is");

        // a frame larger than a tile's may be is refused before it is read
        ImageIO.write(new BufferedImage(65, 65, BufferedImage.TYPE_INT_ARGB), "png", folder.resolve("flow.png")
                .toFile());
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        // as are more frames than a tile may have, more pixels, and a file too large
        ImageIO.write(new BufferedImage(4, 4 * 65, BufferedImage.TYPE_INT_ARGB), "png", folder.resolve("flow.png")
                .toFile());
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty());
        Tiling.Written written = Tiling.parseAll(json("{\"t\": [{\"marks\": \"xp.png\", \"texture\": "
                + "\"flow.png\"}]}").get("t"), CustomFinish.RESERVED).get(0);
        ImageIO.write(new BufferedImage(64, 1040, BufferedImage.TYPE_INT_ARGB), "png", folder.resolve("flow.png")
                .toFile());
        IllegalArgumentException many = assertThrows(IllegalArgumentException.class,
                () -> CustomFinish.readStrip(folder.resolve("flow.png"), written));
        assertTrue(many.getMessage().contains("65536"), many.getMessage());
        Files.write(folder.resolve("flow.png"), new byte[(1 << 20) + 1]);
        IllegalArgumentException large = assertThrows(IllegalArgumentException.class,
                () -> CustomFinish.readStrip(folder.resolve("flow.png"), written));
        assertTrue(large.getMessage().contains("1024 KiB"), large.getMessage());
        Files.delete(folder.resolve("flow.png"));
        assertTrue(CustomFinish.readAll(dir, layouts("1.2.0")).isEmpty(), "the picture it names is not there");
    }

    @Test
    void theTilesTravelWithThePicture() {
        int[] argb = new int[16 * 16];
        byte[] which = new byte[argb.length];
        byte[] shade = new byte[argb.length];
        argb[0] = 0xFF204060;
        argb[1] = 0xFF204060;
        argb[3] = 0xFF204060;
        which[1] = 2;
        shade[1] = (byte) 200;
        // a mark where nothing is painted is not carried
        which[2] = 1;
        shade[2] = (byte) 255;
        // nor one of a tile with no brightness
        which[3] = 1;
        Picture p = Picture.of("x", 16, 16, argb, null, null, null, which, shade);
        Picture.Pixels back = p.pixels();
        assertNotNull(back.tiling());
        assertEquals(0, back.tiling()[0]);
        assertEquals(2, back.tiling()[1]);
        assertEquals(200, back.shade()[1] & 0xFF);
        assertEquals(0, back.tiling()[2]);
        assertEquals(0, back.tiling()[3]);
        assertEquals(0, back.shade()[3]);
        assertNull(Picture.of("x", 16, 16, argb, null, null, null, new byte[argb.length], new byte[argb.length])
                .pixels().tiling(), "no mark anywhere is no tile");
        assertNull(Picture.of("x", 16, 16, argb).pixels().tiling());
        assertThrows(IllegalArgumentException.class,
                () -> Picture.of("x", 16, 16, argb, null, null, null, which, null), "which goes with how bright");
    }

    /** Twelve planes as {@link Picture} packs them, with one pixel painted and the rest as given. */
    private static Picture crafted(int which, int bright, boolean paint) {
        int count = 16 * 16;
        byte[] raw = new byte[count * 12];
        if (paint) {
            raw[0] = (byte) 0xFF;
            raw[1] = 0x20;
        }
        raw[count * 10] = (byte) which;
        raw[count * 11] = (byte) bright;
        return new Picture("x", 16, 16, Picture.deflate(raw));
    }

    @Test
    void whatNoPictureThisModPacksSaysOfTilesIsRefused() {
        assertEquals(3, crafted(3, 9, true).pixels().tiling()[0]);
        assertThrows(IllegalArgumentException.class, () -> crafted(1, 0, true).pixels(), "a tile without brightness");
        assertThrows(IllegalArgumentException.class, () -> crafted(0, 9, true).pixels(), "brightness without a tile");
        assertThrows(IllegalArgumentException.class, () -> crafted(Tiling.MAX + 1, 9, true).pixels(),
                "a tile no finish can have");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> {
            int count = 16 * 16;
            byte[] raw = new byte[count * 12];
            raw[4] = (byte) 0xFF;   // pixel 1 is painted, pixel 0 is not
            raw[count * 10] = 1;
            raw[count * 11] = 9;
            new Picture("x", 16, 16, Picture.deflate(raw)).pixels();
        });
        assertEquals("the picture's data has a tile where there is no paint", e.getMessage());
        // eleven planes, as a picture was packed before there were tiles, are not a picture of this size
        assertThrows(IllegalArgumentException.class,
                () -> new Picture("x", 16, 16, Picture.deflate(new byte[16 * 16 * 11])).pixels());
        // nor is one with a byte more
        byte[] more = new byte[16 * 16 * 12 + 1];
        more[0] = (byte) 0xFF;
        assertThrows(IllegalArgumentException.class, () -> new Picture("x", 16, 16, Picture.deflate(more)).pixels());
    }

    @Test
    void aLitColourThatIsThePaintsOwnIsNoLitColour() {
        int[] argb = new int[16 * 16];
        int[] lit = new int[argb.length];
        argb[0] = 0xFF204060;
        argb[1] = 0xFF204060;
        lit[0] = 0xFF204060;
        lit[1] = 0xFFF0E0D0;
        Picture.Pixels back = Picture.of("x", 16, 16, argb, null, null, lit).pixels();
        assertNotNull(back.lit());
        assertEquals(0, back.lit()[0], "the same colour lit is the paint's own");
        assertEquals(0xFFF0E0D0, back.lit()[1]);
        lit[1] = argb[1];
        assertNull(Picture.of("x", 16, 16, argb, null, null, lit).pixels().lit(), "nothing looks otherwise lit");
    }

    @Test
    void aTileMarksOnlyNamesTheFinishsFolderHasForNothingElse(@TempDir Path dir) throws IOException {
        int[] size = sizeOf("ak47_full_12");
        Path folder = dir.resolve("flow");
        for (String reserved : List.of("paint.png", "lit.png", "wear.png", "glass.png", "far.png", "far_wear.png",
                "icon.png", "pattern.png")) {
            write(folder, AK + ", \"tiles\": [{\"marks\": \"" + reserved + "\", \"texture\": "
                    + "\"minecraft:block/lava_still\"}]}", paint(size[0], size[1]));
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CustomFinish.readFolder(folder, layouts("1.2.0")), reserved);
            assertTrue(e.getMessage().contains("something else"), e.getMessage());
        }
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }
}
