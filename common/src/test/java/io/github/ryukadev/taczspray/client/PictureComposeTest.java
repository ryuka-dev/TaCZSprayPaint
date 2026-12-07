package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A finish painted by hand, composed on the made-up gun of {@link SkinAlgoTest}: what was painted is what shows, wear
 * takes it off as it does a pattern, and what the picture leaves bare stays the gun's own.
 */
class PictureComposeTest {
    private static final int RED = 0xFFC81E1E;

    private final int[] base;
    private final int width;
    private final SkinTexels texels;

    PictureComposeTest() throws IOException {
        try (InputStream in = PictureComposeTest.class.getResourceAsStream("/finish/base.png")) {
            BufferedImage image = ImageIO.read(in);
            width = image.getWidth();
            base = image.getRGB(0, 0, width, image.getHeight(), null, 0, width);
        }
        try (InputStream in = PictureComposeTest.class.getResourceAsStream("/finish/texels.bin")) {
            texels = SkinTexels.read(in);
        }
    }

    /** The gun's texture drawn up n times with the picture on it, as the client makes it. */
    private int[] compose(int[] picture, int pictureWidth, int n, double wear) {
        return compose(picture, pictureWidth, null, n, wear);
    }

    /** The same with where the paint comes off: a byte for each of the picture's pixels, or null for nowhere. */
    private int[] compose(int[] picture, int pictureWidth, byte[] readiness, int n, double wear) {
        SkinTexels.Samples samples = texels.expand(n);
        SkinAlgo.Prepared p = SkinAlgo.preparePicture(base, samples, texels.texelSize / n, picture, pictureWidth,
                readiness, 7, wear, 3);
        int[] out = SkinAlgo.drawUp(base, width, texels.height, n);
        SkinAlgo.paint(p, null, 0, null, out);
        int[][] loose = SkinAlgo.loosePaint(base, samples, picture, pictureWidth);
        for (int i = 0; i < loose[0].length; i++) {
            out[loose[0][i]] = loose[1][i];
        }
        return out;
    }

    private static byte[] everywhere(int[] picture, int readiness) {
        byte[] out = new byte[picture.length];
        java.util.Arrays.fill(out, (byte) readiness);
        return out;
    }

    /** How many of the gun's showing samples have lost their paint, the picture being all {@link #RED}. */
    private int bare(SkinTexels.Samples samples, int[] out) {
        int off = 0;
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            int b = base[samples.texel[k]];
            int got = out[samples.at[k]];
            // bare metal is the gun's colour, a little grimed; paint left on is still mostly red
            if (!(((got >> 16) & 0xFF) > ((b >> 16) & 0xFF) + 20 && ((got >> 8) & 0xFF) < 60)) {
                off++;
            }
        }
        return off;
    }

    private int showing(SkinTexels.Samples samples) {
        int n = 0;
        for (int k = 0; k < samples.count; k++) {
            n += samples.hidden[k] ? 0 : 1;
        }
        return n;
    }

    private int[] solid(int times, int colour) {
        int[] picture = new int[width * times * texels.height * times];
        java.util.Arrays.fill(picture, colour);
        return picture;
    }

    @Test
    void unwornPaintIsExactlyWhatWasPainted() {
        int n = texels.scale;
        int[] out = compose(solid(1, RED), width, n, 0);
        SkinTexels.Samples samples = texels.expand(n);
        int shown = 0;
        for (int k = 0; k < samples.count; k++) {
            int got = out[samples.at[k]];
            if (samples.hidden[k]) {
                assertEquals(0, got, "a texel under its owner is see-through");
                continue;
            }
            assertEquals(RED & 0xFFFFFF, got & 0xFFFFFF, "sample " + k);
            assertEquals(base[samples.texel[k]] >>> 24, got >>> 24, "the gun's own alpha is kept");
            shown++;
        }
        assertTrue(shown > 0);
    }

    @Test
    void whatThePictureLeavesBareStaysTheGunsOwn() {
        int n = texels.scale;
        int[] picture = new int[width * texels.height];
        int[] out = compose(picture, width, n, 0.5);
        assertArrayEquals(SkinAlgo.drawUp(base, width, texels.height, n), out);
    }

    /** A picture as fine as the drawn-up texture with another colour at every place. */
    private int[] everyPlaceItsOwnColour(int n) {
        int[] picture = new int[width * n * texels.height * n];
        for (int i = 0; i < picture.length; i++) {
            picture[i] = 0xFF000000 | (i * 0x9E3779B1) >>> 8;
        }
        return picture;
    }

    /** One paint, shaded: every place a shade of its own, and all of them close enough to be the same paint. */
    private int[] everyPlaceItsOwnShade(int n) {
        int[] picture = new int[width * n * texels.height * n];
        for (int i = 0; i < picture.length; i++) {
            picture[i] = 0xFF000000 | (100 + i % 41) << 16 | (100 + i / 41 % 41) << 8 | (100 + i / 1681 % 41);
        }
        return picture;
    }

    @Test
    void everySampleShowsWhatWasPaintedAtItsOwnPlace() {
        // faces that lie on one another share a pattern; a picture is shown as the painter saw it, face by face
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = everyPlaceItsOwnColour(n);
        int[] out = compose(picture, width * n, n, 0);
        int onAnother = 0;
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            assertEquals(picture[samples.at[k]] & 0xFFFFFF, out[samples.at[k]] & 0xFFFFFF, "sample " + k);
            onAnother += samples.from[k] != samples.at[k] ? 1 : 0;
        }
        assertTrue(onAnother > 0, "the made-up gun has faces lying on one another");
    }

    @Test
    void paintOnTheFaceOverASampleDoesNotColourIt() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        // paint only where a sample on another face would look for its owner
        java.util.BitSet painted = new java.util.BitSet();
        for (int k = 0; k < samples.count; k++) {
            if (samples.from[k] != samples.at[k] && !samples.hidden[k]) {
                painted.set(samples.from[k]);
            }
        }
        int[] picture = new int[width * n * texels.height * n];
        painted.stream().forEach(at -> picture[at] = RED);
        int[] out = compose(picture, width * n, n, 0);
        int[] plain = SkinAlgo.drawUp(base, width, texels.height, n);
        int left = 0;
        for (int k = 0; k < samples.count; k++) {
            if (samples.from[k] != samples.at[k] && !samples.hidden[k] && !painted.get(samples.at[k])) {
                assertEquals(plain[samples.at[k]], out[samples.at[k]], "sample " + k);
                left++;
            }
        }
        assertTrue(left > 0);
    }

    @Test
    void aSampleHiddenUnderAFaceIsSeeThroughOnlyWherePaintIsOverIt() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        java.util.BitSet own = new java.util.BitSet();
        java.util.BitSet over = new java.util.BitSet();
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                own.set(samples.at[k]);
                over.set(samples.from[k]);
            }
        }
        assertTrue(!own.isEmpty() && !own.intersects(over), "the made-up gun has texels under others");
        // painted itself, with nothing painted over it: shown, as the editor shows it
        int[] picture = new int[width * n * texels.height * n];
        own.stream().forEach(at -> picture[at] = RED);
        int[] out = compose(picture, width * n, n, 0);
        own.stream().forEach(at -> assertEquals(RED & 0xFFFFFF, out[at] & 0xFFFFFF));
        // paint over it: only that shows, whatever it was painted itself
        over.stream().forEach(at -> picture[at] = 0xFF1E1EC8);
        int[] under = compose(picture, width * n, n, 0);
        own.stream().forEach(at -> assertEquals(0, under[at]));
        // and bare itself under paint it is see-through as well
        own.stream().forEach(at -> picture[at] = 0);
        int[] bare = compose(picture, width * n, n, 0);
        own.stream().forEach(at -> assertEquals(0, bare[at]));
    }

    @Test
    void whereThePainterSaysSoWearTakesPaintOffDownToTheGun() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = solid(1, RED);
        byte[] asAPattern = everywhere(picture, SkinAlgo.AS_A_PATTERN);
        int[] fresh = compose(picture, width, asAPattern, n, 0);
        int[] worn = compose(picture, width, asAPattern, n, 1);
        int off = bare(samples, worn);
        int on = showing(samples) - off;
        assertEquals(0, bare(samples, fresh));
        assertTrue(off > samples.count / 4, off + " of " + samples.count + " worn off");
        assertTrue(on > samples.count / 8, on + " of " + samples.count + " still painted");
        assertFalse(java.util.Arrays.equals(fresh, worn));
    }

    @Test
    void unmarkedPaintStaysOnHoweverWornAndOnlyDarkens() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = solid(1, RED);
        int[] fresh = compose(picture, width, n, 0);
        int[] worn = compose(picture, width, n, 1);
        assertEquals(0, bare(samples, worn));
        assertArrayEquals(worn, compose(picture, width, everywhere(picture, SkinAlgo.HOLDS), n, 1));
        int darker = 0;
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            int was = (fresh[samples.at[k]] >> 16) & 0xFF;
            int is = (worn[samples.at[k]] >> 16) & 0xFF;
            assertTrue(is <= was, "sample " + k);
            darker += is < was ? 1 : 0;
        }
        assertTrue(darker > showing(samples) / 2, darker + " darker");
    }

    @Test
    void theMoreReadilyItIsMarkedTheSoonerPaintComesOff() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = solid(1, RED);
        int slow = bare(samples, compose(picture, width, everywhere(picture, 64), n, 0.5));
        int usual = bare(samples, compose(picture, width, everywhere(picture, SkinAlgo.AS_A_PATTERN), n, 0.5));
        int quick = bare(samples, compose(picture, width, everywhere(picture, 255), n, 0.5));
        assertTrue(0 < slow && slow < usual && usual < quick, slow + " " + usual + " " + quick);
        // marked as readily as can be, it is all gone from a gun worn right through
        assertEquals(showing(samples), bare(samples, compose(picture, width, everywhere(picture, 255), n, 1)));
        // and the marks are followed pixel by pixel: only the left half comes off
        byte[] left = new byte[picture.length];
        for (int i = 0; i < left.length; i++) {
            left[i] = (byte) (i % width < width / 2 ? 255 : 0);
        }
        int[] half = compose(picture, width, left, n, 1);
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            boolean off = (half[samples.at[k]] >> 8 & 0xFF) >= 60
                    || ((half[samples.at[k]] >> 16) & 0xFF) <= ((base[samples.texel[k]] >> 16) & 0xFF) + 20;
            assertEquals(samples.at[k] % samples.width / n < width / 2, off, "sample " + k);
        }
    }

    @Test
    void paintOutsideTheKnownTexelsShowsAsPainted() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        BitSet known = new BitSet();
        for (int k = 0; k < samples.count; k++) {
            known.set(samples.at[k]);
        }
        int[] out = compose(solid(1, RED), width, n, 1);
        int[] own = SkinAlgo.drawUp(base, width, texels.height, n);
        int loose = 0;
        for (int at = 0; at < out.length; at++) {
            if (!known.get(at)) {
                assertEquals(RED & 0xFFFFFF, out[at] & 0xFFFFFF);
                assertEquals(own[at] >>> 24, out[at] >>> 24);
                loose++;
            }
        }
        assertTrue(loose > 0, "the made-up gun has texels the finish data does not cover");
    }

    @Test
    void thinPaintLetsTheGunThrough() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] out = compose(solid(1, 0x80C81E1E), width, n, 0);
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            int b = (base[samples.texel[k]] >> 16) & 0xFF;
            int got = (out[samples.at[k]] >> 16) & 0xFF;
            assertEquals((0xC8 * 0x80 + b * (255 - 0x80)) / 255, got);
        }
    }

    @Test
    void aPictureTwiceTheTextureIsDrawnAtItsOwnSize() {
        int times = 2;
        int n = Math.max(texels.scale, times);
        int[] picture = new int[width * times * texels.height * times];
        // a checker of single picture pixels: only a texture drawn up at least as finely keeps it
        for (int i = 0; i < picture.length; i++) {
            int x = i % (width * times);
            int y = i / (width * times);
            picture[i] = (x + y) % 2 == 0 ? RED : 0xFF1E1EC8;
        }
        int[] out = compose(picture, width * times, n, 0);
        SkinTexels.Samples samples = texels.expand(n);
        int step = n / times;
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            int at = samples.at[k];
            int x = at % (width * n) / step;
            int y = at / (width * n) / step;
            assertEquals(((x + y) % 2 == 0 ? RED : 0xFF1E1EC8) & 0xFFFFFF, out[at] & 0xFFFFFF);
        }
    }

    @Test
    void aPictureThatDoesNotDivideTheTextureIsRefused() {
        SkinTexels.Samples samples = texels.expand(texels.scale);
        assertThrows(IllegalArgumentException.class, () -> SkinAlgo.preparePicture(base, samples, 0.25,
                new int[(samples.width - 1) * 4], samples.width - 1, null, 7, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> SkinAlgo.preparePicture(base, samples, 0.25,
                new int[samples.width * 4], samples.width, new byte[samples.width * 4 - 1], 7, 0, 1));
    }

    /** The colours the picture shows at each place in space, where faces lying on one another share theirs. */
    private java.util.Map<String, java.util.Set<Integer>> coloursByPlace(SkinTexels.Samples samples, int[] picture,
                                                                         int pictureWidth, boolean bareToo) {
        java.util.Map<String, java.util.Set<Integer>> out = new java.util.HashMap<>();
        for (int k = 0; k < samples.count; k++) {
            int colour = SkinAlgo.pictureAt(picture, pictureWidth, samples.width, samples.at[k]);
            if (colour >>> 24 != 0 || bareToo) {
                out.computeIfAbsent(place(samples, k), p -> new java.util.HashSet<>()).add(colour);
            }
        }
        return out;
    }

    private static String place(SkinTexels.Samples samples, int k) {
        return Math.round(samples.pos(k, 0) * 4096) + " " + Math.round(samples.pos(k, 1) * 4096) + " "
                + Math.round(samples.pos(k, 2) * 4096);
    }

    @Test
    void theFarModelTakesTheNearestNearColour() {
        // the same model as near and far: every far sample finds the samples at its own place
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = everyPlaceItsOwnShade(n);
        // marked by the colour: what comes with a colour is the mark painted where that colour was
        byte[] readiness = new byte[picture.length];
        for (int i = 0; i < picture.length; i++) {
            readiness[i] = (byte) (picture[i] >>> 24 == 0 ? 0 : 1 + (picture[i] & 0x7F));
        }
        SkinAlgo.Carried carried = SkinAlgo.farPicture(samples, picture, width * n, readiness, samples,
                texels.height * n, texels.texelSize / n);
        int[] far = carried.argb();
        for (int at = 0; at < far.length; at++) {
            assertEquals(far[at] >>> 24 == 0 ? 0 : 1 + (far[at] & 0x7F), carried.readiness()[at] & 0xFF, "at " + at);
        }
        assertNull(SkinAlgo.farPicture(samples, picture, width * n, null, samples, texels.height * n,
                texels.texelSize / n).readiness());
        java.util.Map<String, java.util.Set<Integer>> there = coloursByPlace(samples, picture, width * n, true);
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            assertTrue(there.get(place(samples, k)).contains(far[samples.at[k]]), "sample " + k);
        }
    }

    @Test
    void ofFacesLyingOnOneAnotherTheFarModelTakesAPaintedOne() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        // paint every other place: of faces that share a place some are painted and some are not
        int[] picture = everyPlaceItsOwnShade(n);
        for (int i = 0; i < picture.length; i += 2) {
            picture[i] = 0;
        }
        int[] far = SkinAlgo.farPicture(samples, picture, width * n, null, samples, texels.height * n,
                texels.texelSize / n).argb();
        java.util.Map<String, java.util.Set<Integer>> paintedThere = coloursByPlace(samples, picture, width * n, false);
        int mixed = 0;
        for (int k = 0; k < samples.count; k++) {
            java.util.Set<Integer> colours = paintedThere.get(place(samples, k));
            if (samples.hidden[k] || colours == null) {
                continue;
            }
            assertTrue(colours.contains(far[samples.at[k]]), "sample " + k);
            mixed += SkinAlgo.pictureAt(picture, width * n, samples.width, samples.at[k]) >>> 24 == 0 ? 1 : 0;
        }
        assertTrue(mixed > 0, "some samples are bare themselves at a place another face paints");
    }

    @Test
    void aShadedPaintIsNotOutvotedByAFlatOneThatCoversLess() {
        // most of the gun in one paint, every place its own shade; a fifth of the pixels in one flat red. Counted
        // colour by colour the red would be the commonest wherever two reds are near; paint by paint it is the few
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = everyPlaceItsOwnShade(n);
        int red = 0xFFE01010;
        for (int i = 0; i < picture.length; i += 5) {
            picture[i] = red;
        }
        int[] far = SkinAlgo.farPicture(samples, picture, width * n, null, samples, texels.height * n,
                texels.texelSize / n).argb();
        int painted = 0;
        int carried = 0;
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            painted += SkinAlgo.pictureAt(picture, width * n, samples.width, samples.at[k]) == red ? 1 : 0;
            carried += far[samples.at[k]] == red ? 1 : 0;
        }
        assertTrue(painted > 20, "red is painted on the made-up gun: " + painted);
        assertTrue(carried * 4 < painted, carried + " of " + painted + " red samples carried");
    }

    @Test
    void aPictureThatDoesNotDivideTheTextureIsRefusedForTheFarModelToo() {
        SkinTexels.Samples samples = texels.expand(texels.scale);
        int[] picture = new int[(samples.width - 1) * 4];
        assertThrows(IllegalArgumentException.class,
                () -> SkinAlgo.farPicture(samples, picture, samples.width - 1, null, samples, 4, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> SkinAlgo.loosePaint(base, samples, picture, samples.width - 1));
    }
}
