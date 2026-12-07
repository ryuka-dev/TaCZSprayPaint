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
        assertThrows(IllegalArgumentException.class, () -> new PictureParts(Picture.MAX_PACKED + 1));
        assertThrows(IllegalArgumentException.class, () -> new PictureParts(0));
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }
}
