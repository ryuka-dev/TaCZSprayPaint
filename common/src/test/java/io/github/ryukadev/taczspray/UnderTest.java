package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The second layer of a finish painted by hand, what shows where its paint has come off: how it is read and packed. */
class UnderTest {
    private static final String AK = "ak47_full_12";
    private static final int PAINT = 0xFF2060C0;
    private static final int UNDER = 0xFFC08020;

    // ---- a picture without one

    /**
     * How a picture was packed before there were second layers, kept here as it was: one without a second layer is
     * packed so still, byte for byte.
     */
    private static byte[] packedBefore(int[] argb, byte[] readiness, byte[] see, int[] lit, byte[] tiling,
                                       byte[] shade) {
        byte[] raw = new byte[argb.length * 12];
        for (int i = 0; i < argb.length; i++) {
            int s = see == null ? 0 : (see[i] & 0xFF) > Picture.THINNEST ? 255 : see[i] & 0xFF;
            int c = argb[i] >>> 24 == 0 || s == 255 ? 0 : argb[i];
            raw[i * 4] = (byte) (c >>> 24);
            raw[i * 4 + 1] = (byte) (c >>> 16);
            raw[i * 4 + 2] = (byte) (c >>> 8);
            raw[i * 4 + 3] = (byte) c;
            raw[argb.length * 4 + i] = c == 0 || readiness == null ? 0 : readiness[i];
            raw[argb.length * 5 + i] = (byte) s;
            int l = c == 0 || lit == null || lit[i] >>> 24 == 0 || lit[i] == c ? 0 : lit[i];
            int at = argb.length * 6 + i * 4;
            raw[at] = (byte) (l >>> 24);
            raw[at + 1] = (byte) (l >>> 16);
            raw[at + 2] = (byte) (l >>> 8);
            raw[at + 3] = (byte) l;
            boolean tiled = c != 0 && tiling != null && tiling[i] != 0 && shade[i] != 0;
            raw[argb.length * 10 + i] = tiled ? tiling[i] : 0;
            raw[argb.length * 11 + i] = tiled ? shade[i] : 0;
        }
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    @Test
    void aPictureWithoutASecondLayerIsPackedAsBeforeThereWereAny() {
        Random random = new Random(41);
        int n = 64 * 32;
        for (int kind = 0; kind < 32; kind++) {
            int[] argb = new int[n];
            byte[] readiness = (kind & 1) == 0 ? null : new byte[n];
            byte[] see = (kind & 2) == 0 ? null : new byte[n];
            int[] lit = (kind & 4) == 0 ? null : new int[n];
            byte[] tiling = (kind & 8) == 0 ? null : new byte[n];
            byte[] shade = tiling == null ? null : new byte[n];
            for (int i = 0; i < n; i++) {
                argb[i] = random.nextInt(3) == 0 ? 0x00112233 : random.nextInt();
                if (readiness != null) {
                    readiness[i] = (byte) (random.nextInt(2) * random.nextInt(256));
                }
                if (see != null) {
                    see[i] = (byte) (random.nextInt(2) * random.nextInt(256));
                }
                if (lit != null) {
                    lit[i] = random.nextInt(4) == 0 ? argb[i] : random.nextInt(2) * random.nextInt();
                }
                if (tiling != null) {
                    tiling[i] = (byte) random.nextInt(5);
                    shade[i] = (byte) random.nextInt(256);
                }
            }
            byte[] want = packedBefore(argb, readiness, see, lit, tiling, shade);
            assertArrayEquals(want, Picture.pack(argb, readiness, see, lit, tiling, shade), "kind " + kind);
            // and with one that holds nothing: as though there were no such file
            Picture.Packed empty = Picture.pack(argb, readiness, see, lit, tiling, shade, new int[n]);
            assertArrayEquals(want, empty.bytes(), "kind " + kind);
            assertFalse(empty.under());
        }
    }

    /** Of the finishes the mod brings, those without a second layer are what they were, near and far. */
    @Test
    void theFinishesTheModBringsArePackedAsBefore() throws IOException {
        int read = 0;
        for (String tacz : new String[]{"1.1.7", "1.2.0"}) {
            ShippedPaintings shipped = ShippedPaintings.read(ShippedPaintingsTest.SHIPPED, Layouts.load(tacz));
            for (ShippedPaintings.Entry entry : shipped.entries()) {
                CustomLook look = shipped.content(entry.look()).orElseThrow();
                for (Picture picture : new Picture[]{look.picture(), look.far()}) {
                    if (picture.under()) {
                        continue;
                    }
                    Picture.Pixels p = picture.pixels();
                    assertNull(p.under());
                    assertArrayEquals(packedBefore(p.argb(), p.readiness(), p.see(), p.lit(), p.tiling(), p.shade()),
                            picture.packed(), entry.look() + " on " + tacz);
                    read++;
                }
            }
        }
        assertTrue(read > 0);
    }

    // ---- packed and unpacked

    /** Six pixels painted, the second to wear, the third glass, the fourth hidden, the fifth not to wear. */
    private static final byte[] READY = new byte[64 * 32];
    private static final byte[] SEE = new byte[64 * 32];

    static {
        READY[1] = 90;
        READY[2] = (byte) 255;
        READY[3] = (byte) 255;
        READY[6] = (byte) 255;
        SEE[2] = 100;
        SEE[3] = (byte) 255;
    }

    private static int[] argb() {
        int[] argb = new int[64 * 32];
        java.util.Arrays.fill(argb, 0, 6, PAINT);
        return argb;
    }

    private static int[] under() {
        int[] under = new int[64 * 32];
        java.util.Arrays.fill(under, 0, 8, 0x80C08020);
        return under;
    }

    @Test
    void aSecondLayerTravelsWhereItCanBeSeenOnly() {
        Picture picture = Picture.of(AK, 64, 32, argb(), READY, SEE, null, null, null, under());
        assertTrue(picture.under());
        Picture.Pixels back = picture.pixels();
        int[] want = new int[64 * 32];
        // not where the paint never comes off (0, 4, 5), where it is glass (2) or hidden (3), nor where there is none
        want[1] = 0x80C08020;
        assertArrayEquals(want, back.under());
        assertArrayEquals(new int[]{0, 90}, new int[]{back.readiness()[0], back.readiness()[1]});
        assertEquals(PAINT, back.argb()[1], "the paint over it is what it was");
        // on the way to a client: told of in its head, without which its bytes are not a picture
        Picture.Head head = Picture.Head.of(picture);
        assertTrue(head.under());
        assertArrayEquals(want, head.with(picture.packed()).pixels().under());
        assertTrue(picture.onPaper("0".repeat(64)).under());
        String said = assertThrows(IllegalArgumentException.class,
                () -> new Picture(AK, 64, 32, picture.packed()).pixels()).getMessage();
        assertEquals("the picture's data is not 64x32 pixels", said);
    }

    @Test
    void oneThatCanBeSeenNowhereIsNone() {
        int[] glassOnly = new int[64 * 32];
        glassOnly[2] = UNDER;
        Picture picture = Picture.of(AK, 64, 32, argb(), READY, SEE, null, null, null, glassOnly);
        assertFalse(picture.under());
        assertNull(picture.pixels().under());
        assertArrayEquals(Picture.of(AK, 64, 32, argb(), READY, SEE).packed(), picture.packed());
    }

    /** A low-detail model's picture may have no marks of its own and go by the gun's: then all of it is kept. */
    @Test
    void withoutMarksAllOfItUnderPaintIsKept() {
        Picture picture = Picture.of(AK, 64, 32, argb(), null, null, null, null, null, under());
        int[] want = new int[64 * 32];
        java.util.Arrays.fill(want, 0, 6, 0x80C08020);
        assertArrayEquals(want, picture.pixels().under());
    }

    /** The bytes of a picture with a second layer, and one thing in them changed. */
    private static String refused(int at, int value) {
        int n = 64 * 32;
        Picture picture = Picture.of(AK, 64, 32, argb(), READY, SEE, null, null, null, under());
        byte[] raw = new byte[n * 16];
        java.util.zip.Inflater inflater = new java.util.zip.Inflater();
        inflater.setInput(picture.packed());
        try {
            assertEquals(raw.length, inflater.inflate(raw), "sixteen bytes a pixel");
        } catch (java.util.zip.DataFormatException e) {
            throw new AssertionError(e);
        } finally {
            inflater.end();
        }
        raw[at] = (byte) value;
        Picture changed = Picture.Head.of(picture).with(Picture.deflate(raw));
        return assertThrows(IllegalArgumentException.class, changed::pixels).getMessage();
    }

    @Test
    void whatNoPictureThisModPacksSaysOfASecondLayerIsRefused() {
        int n = 64 * 32;
        // the alpha of its colour at each: under no paint, under paint that never comes off, under glass
        String said = refused(n * 12 + 10 * 4, 255);
        assertTrue(said.contains("a second layer where there is no paint"), said);
        said = refused(n * 12, 255);
        assertTrue(said.contains("a second layer where the paint never comes off"), said);
        said = refused(n * 12 + 2 * 4, 255);
        assertTrue(said.contains("a second layer where the paint is glass"), said);
        // a colour that is not there
        said = refused(n * 12 + 10 * 4 + 1, 7);
        assertTrue(said.contains("a second layer's colour that is not there"), said);
        // said to have one, with none in it: its only pixel's alpha taken away, and the colour with it
        Picture none = Picture.of(AK, 64, 32, argb(), READY, SEE);
        byte[] raw = new byte[n * 16];
        byte[] first = new byte[n * 12];
        java.util.zip.Inflater inflater = new java.util.zip.Inflater();
        inflater.setInput(none.packed());
        try {
            inflater.inflate(first);
        } catch (java.util.zip.DataFormatException e) {
            throw new AssertionError(e);
        } finally {
            inflater.end();
        }
        System.arraycopy(first, 0, raw, 0, first.length);
        said = assertThrows(IllegalArgumentException.class, () -> new Picture.Head(AK, 64, 32, 100, null, true)
                .with(Picture.deflate(raw)).pixels()).getMessage();
        assertTrue(said.contains("says it has a second layer and has none"), said);
        // and its twelve bytes a pixel are not sixteen
        assertThrows(IllegalArgumentException.class, () -> new Picture.Head(AK, 64, 32, 100, null, true)
                .with(none.packed()).pixels());
    }

    @Test
    void oneMayBeDrawnFinerOrCoarserThanThePaint() {
        int[] fine = new int[128 * 64];
        // the middle of what a pixel twice as large takes is the lower right of its four
        fine[129] = UNDER;
        int[] at = Picture.under("under.png", fine, 128, 64, 32);
        assertEquals(UNDER, at[0]);
        assertEquals(0, at[1]);
        int[] coarse = new int[32 * 16];
        coarse[0] = UNDER;
        at = Picture.under("under.png", coarse, 32, 64, 32);
        assertEquals(List.of(UNDER, UNDER, 0, UNDER), List.of(at[0], at[1], at[2], at[65]));
        String said = assertThrows(IllegalArgumentException.class,
                () -> Picture.under("under.png", new int[48 * 24], 48, 64, 32)).getMessage();
        assertTrue(said.startsWith("under.png is 48x24"), said);
    }

    // ---- read from a finish's folder

    private static final String JSON = "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", \"layout\": \"%s\"}";

    private static BufferedImage image(int w, int h, int colour, int x0, int x1) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h / 2; y++) {
            for (int x = x0; x < x1; x++) {
                image.setRGB(x, y, colour);
            }
        }
        return image;
    }

    private static void save(Path folder, String file, BufferedImage image) throws IOException {
        Files.createDirectories(folder);
        ImageIO.write(image, "png", folder.resolve(file).toFile());
    }

    private static CustomFinish only(Path dir, Layouts layouts) {
        List<CustomFinish> all = CustomFinish.readAll(dir, layouts);
        assertEquals(1, all.size(), all.toString());
        return all.get(0);
    }

    @Test
    void theFilesBesideAPaintingAreReadWithIt(@TempDir Path dir) throws IOException {
        Layouts layouts = Layouts.load("1.2.0");
        String layout = layouts.of("tacz:ak47");
        int[] s = layouts.size(layout);
        int[] f = layouts.farSize(layout);
        Path folder = dir.resolve("two");
        save(folder, "paint.png", image(s[0], s[1], PAINT, 0, 40));
        Files.writeString(folder.resolve("finish.json"), JSON.formatted(layout));
        save(folder, "under.png", image(s[0], s[1], UNDER, 10, 60));
        // without marks nothing comes off, and nothing of it shows
        assertFalse(only(dir, layouts).look().picture().under());

        save(folder, "wear.png", image(s[0], s[1], 0xFFFFFFFF, 0, 20));
        CustomLook look = only(dir, layouts).look();
        int[] under = look.picture().pixels().under();
        assertEquals(List.of(0, UNDER, UNDER, 0), List.of(under[9], under[10], under[19], under[20]));
        assertNull(look.far());

        // the low-detail model's own, with no marks of its own: which of it shows is the client's to find
        save(folder, "far.png", image(f[0], f[1], PAINT, 0, 40));
        save(folder, "far_under.png", image(f[0], f[1], 0x60C08020, 10, 60));
        look = only(dir, layouts).look();
        under = look.far().pixels().under();
        assertEquals(List.of(0, 0x60C08020, 0x60C08020, 0), List.of(under[9], under[10], under[39], under[40]));
        assertNotNull(look.picture().pixels().under());
        // and with them
        save(folder, "far_wear.png", image(f[0], f[1], 0xFF808080, 0, 12));
        under = only(dir, layouts).look().far().pixels().under();
        assertEquals(List.of(0x60C08020, 0), List.of(under[11], under[12]));
    }

    @Test
    void oneThatIsNotASecondLayerLeavesTheFinishOut(@TempDir Path dir) throws IOException {
        Layouts layouts = Layouts.load("1.2.0");
        String layout = layouts.of("tacz:ak47");
        int[] s = layouts.size(layout);
        Path folder = dir.resolve("two");
        save(folder, "paint.png", image(s[0], s[1], PAINT, 0, 40));
        save(folder, "wear.png", image(s[0], s[1], 0xFFFFFFFF, 0, 20));
        Files.writeString(folder.resolve("finish.json"), JSON.formatted(layout));
        // the gun's whole texture saved over it has no see-through pixels
        BufferedImage whole = new BufferedImage(s[0], s[1], BufferedImage.TYPE_INT_RGB);
        save(folder, "under.png", whole);
        assertEquals(List.of(), CustomFinish.readAll(dir, layouts));
        String said = assertThrows(IllegalArgumentException.class,
                () -> CustomFinish.readUnder(folder.resolve("under.png"), s[0], s[1])).getMessage();
        assertTrue(said.startsWith("under.png has no see-through pixels"), said);
        // another size
        save(folder, "under.png", image(100, 60, UNDER, 0, 20));
        assertEquals(List.of(), CustomFinish.readAll(dir, layouts));
        said = assertThrows(IllegalArgumentException.class,
                () -> CustomFinish.readUnder(folder.resolve("under.png"), s[0], s[1])).getMessage();
        assertTrue(said.contains("100x60"), said);
    }

    /** Its names are the mod's: a finish.json that names one as a tile's marks is told so. */
    @Test
    void itsNamesAreTakenByNoTileOrShape() {
        for (String file : new String[]{CustomFinish.UNDER, CustomFinish.FAR_UNDER}) {
            JsonObject json = JsonParser.parseString("{\"tiles\": [{\"marks\": \"" + file
                    + "\", \"texture\": \"minecraft:block/lava_still\"}]}").getAsJsonObject();
            String said = assertThrows(IllegalArgumentException.class,
                    () -> Tiling.parseAll(json.get("tiles"), CustomFinish.RESERVED)).getMessage();
            assertTrue(said.contains(file), said);
        }
    }
}
