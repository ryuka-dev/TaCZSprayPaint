package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Tiling;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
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

    /** A second layer's colour, half see-through: the gun shows through it. */
    private static final int THIN = 0x80206040;

    /** A second layer for {@link #solid}: that colour on its left, {@link #THIN} on its right, none in every fourth row. */
    private int[] secondLayer(int solid) {
        int[] under = new int[width * texels.height];
        for (int i = 0; i < under.length; i++) {
            under[i] = i / width % 4 == 0 ? 0 : i % width < width / 2 ? solid : THIN;
        }
        return under;
    }

    private SkinAlgo.Prepared worn(int[] under, int readiness, double wear, boolean peeled) {
        int[] picture = solid(1, RED);
        return SkinAlgo.preparePicture(base, texels.expand(texels.scale), texels.texelSize / texels.scale, picture,
                width, everywhere(picture, readiness), under, null, null, null, 7, wear, 3, peeled, new SkinAlgo.Work());
    }

    private int[] painted(SkinAlgo.Prepared p) {
        int[] out = SkinAlgo.drawUp(base, width, texels.height, texels.scale);
        SkinAlgo.paint(p, null, 0, null, out);
        return out;
    }

    /** What a texel shows of a colour, dirtied as it is there. */
    private static int grimed(int argb, double grime) {
        return (int) ((argb >> 16 & 0xFF) * grime) << 16 | (int) ((argb >> 8 & 0xFF) * grime) << 8
                | (int) ((argb & 0xFF) * grime);
    }

    @Test
    void theSecondLayerShowsWhereThePaintIsOffAndNowhereElse() {
        int blue = 0xFF1020A0;
        int[] under = secondLayer(blue);
        SkinAlgo.Prepared without = worn(null, SkinAlgo.AS_A_PATTERN, 0.8, false);
        SkinAlgo.Prepared with = worn(under, SkinAlgo.AS_A_PATTERN, 0.8, false);
        assertNull(without.under);
        assertArrayEquals(without.chipped, with.chipped, "what is under the paint does not say where it comes off");
        int[] before = painted(without);
        int[] after = painted(with);
        SkinTexels.Samples samples = texels.expand(texels.scale);
        int[] seen = new int[4];
        for (int k = 0; k < with.n; k++) {
            int at = with.at[k];
            int second = under[(at / samples.width / texels.scale) * width + at % samples.width / texels.scale];
            if (!with.hidden[k]) {
                assertEquals(with.chipped[k] && second != 0, with.under[k], "sample " + k);
            }
            if (with.hidden[k] || !with.under[k]) {
                assertEquals(before[at], after[at], "paint, and the gun where there is no second layer, are as ever");
                seen[with.hidden[k] ? 0 : with.chipped[k] ? 1 : 2]++;
                continue;
            }
            int gun = without.base[k];
            int want = second == blue ? blue : ((0x20 * 0x80 + (gun >> 16 & 0xFF) * 0x7F) / 255) << 16
                    | ((0x60 * 0x80 + (gun >> 8 & 0xFF) * 0x7F) / 255) << 8 | (0x40 * 0x80 + (gun & 0xFF) * 0x7F) / 255;
            assertEquals(grimed(want, with.grime[k]), after[at] & 0xFFFFFF, "sample " + k);
            assertEquals(gun >>> 24, after[at] >>> 24, "the gun's own alpha is kept");
            seen[3]++;
        }
        for (int i = 0; i < 4; i++) {
            assertTrue(seen[i] > 0, "of each kind there are some: " + java.util.Arrays.toString(seen));
        }
    }

    /** Thin paint that is still on shows the gun through it, not what is painted for where it has come off. */
    @Test
    void theSecondLayerIsNotSeenThroughThinPaint() {
        int[] thin = solid(1, RED & 0xFFFFFF | 0x80000000);
        int[][] out = new int[2][];
        SkinAlgo.Prepared p = null;
        for (int i = 0; i < 2; i++) {
            p = SkinAlgo.preparePicture(base, texels.expand(texels.scale), texels.texelSize / texels.scale, thin, width,
                    everywhere(thin, SkinAlgo.AS_A_PATTERN), i == 0 ? null : secondLayer(0xFF1020A0), null, null, null,
                    7, 0.8, 3, false, new SkinAlgo.Work());
            out[i] = painted(p);
        }
        int on = 0;
        int off = 0;
        for (int k = 0; k < p.n; k++) {
            if (!p.hidden[k] && !p.chipped[k]) {
                assertEquals(out[0][p.at[k]], out[1][p.at[k]], "sample " + k);
                on++;
            } else if (!p.hidden[k]) {
                off += out[0][p.at[k]] != out[1][p.at[k]] ? 1 : 0;
            }
        }
        assertTrue(on > 0 && off > 0, on + " on, " + off + " of the second layer");
    }

    @Test
    void anUnwornGunShowsNoneOfItsSecondLayer() {
        int[] under = secondLayer(0xFF1020A0);
        assertArrayEquals(painted(worn(null, 255, 0, false)), painted(worn(under, 255, 0, false)));
        // nor does one whose paint comes off nowhere, however worn
        assertArrayEquals(painted(worn(null, SkinAlgo.HOLDS, 1, false)),
                painted(worn(under, SkinAlgo.HOLDS, 1, false)));
    }

    /** All that wear may take off is off at once, however lightly it is marked; what is not marked stays. */
    @Test
    void peeledAllThatMayComeOffIsOff() {
        int[] picture = solid(1, RED);
        byte[] readiness = new byte[picture.length];
        for (int i = 0; i < readiness.length; i++) {
            readiness[i] = (byte) (i % width < width / 2 ? 1 : SkinAlgo.HOLDS);
        }
        SkinTexels.Samples samples = texels.expand(texels.scale);
        SkinAlgo.Prepared p = SkinAlgo.preparePicture(base, samples, texels.texelSize / texels.scale, picture, width,
                readiness, secondLayer(0xFF1020A0), null, null, null, 7, 0, 3, true, new SkinAlgo.Work());
        int off = 0;
        for (int k = 0; k < p.n; k++) {
            if (!p.hidden[k]) {
                assertEquals(p.at[k] % samples.width < samples.width / 2, p.chipped[k], "sample " + k);
                off += p.chipped[k] ? 1 : 0;
            }
        }
        assertTrue(off > 0);
    }

    /** The paint's effects, its light and its tiles are the paint's: what is under it stays as it is. */
    @Test
    void theSecondLayerNeitherMovesNorLights() {
        int n = texels.scale;
        int[] picture = solid(1, RED);
        int[] lit = solid(1, 0xFFFFFF80);
        byte[] which = new byte[picture.length];
        java.util.Arrays.fill(which, (byte) 1);
        byte[] shade = everywhere(picture, 255);
        SkinAlgo.Prepared p = SkinAlgo.preparePicture(base, texels.expand(n), texels.texelSize / n, picture, width,
                everywhere(picture, SkinAlgo.AS_A_PATTERN), secondLayer(0xFF1020A0), lit, which, shade, 7, 0.8, 3, false,
                new SkinAlgo.Work());
        int[] still = painted(p);
        int[] moved = still.clone();
        SkinAlgo.Frame frame = new SkinAlgo.Frame(java.util.List.of(new SkinAlgo.Effect("pulse", 0, 4, 1, 0, 0, 0),
                new SkinAlgo.Effect("hue", 0, 4, 0, 90, 0, 0)), 1, p.zmin, p.zmax);
        TilingFrames.Placed[] placed = TilingFrames.place(which, width, java.util.List.of(
                new Tiling("tile.png", "minecraft:block/lava_still", null, null, 4)), new TilingFrames[]{
                        flashing(0xFF00FF00, 0xFF0000FF)}, 1);
        SkinAlgo.paint(p, null, 0, frame, 1, TilingFrames.first(placed), moved);
        int same = 0;
        int other = 0;
        for (int k = 0; k < p.n; k++) {
            if (p.hidden[k]) {
                continue;
            }
            if (p.chipped[k]) {
                assertEquals(still[p.at[k]], moved[p.at[k]], "sample " + k);
                same += p.under[k] ? 1 : 0;
            } else {
                other += still[p.at[k]] != moved[p.at[k]] ? 1 : 0;
            }
        }
        assertTrue(same > 0 && other > 0, same + " still, " + other + " moved");
    }

    @Test
    void aSecondLayerOfAnotherSizeIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> worn(new int[8], 255, 1, false));
        SkinTexels.Samples samples = texels.expand(texels.scale);
        int[] picture = solid(1, RED);
        assertThrows(IllegalArgumentException.class, () -> SkinAlgo.farPicture(samples, picture, width,
                everywhere(picture, 9), new int[8], samples, texels.height * texels.scale, 0.25, () -> { }));
    }

    /** Carried to the low-detail model, what is under the paint is that of the very pixel the paint and mark are of. */
    @Test
    void theFarModelTakesTheSecondLayerWithTheMark() {
        int n = texels.scale;
        SkinTexels.Samples samples = texels.expand(n);
        int[] picture = everyPlaceItsOwnShade(n);
        byte[] readiness = new byte[picture.length];
        int[] under = new int[picture.length];
        for (int i = 0; i < picture.length; i++) {
            readiness[i] = (byte) (picture[i] >>> 24 == 0 ? 0 : 1 + (picture[i] & 0x7F));
            // told from the colour as the mark is, in some places none
            under[i] = picture[i] >>> 24 == 0 || (picture[i] & 3) == 0 ? 0 : 0xFF000000 | ~picture[i] & 0xFFFFFF;
        }
        SkinAlgo.Carried carried = SkinAlgo.farPicture(samples, picture, width * n, readiness, under, samples,
                texels.height * n, texels.texelSize / n, () -> { });
        int with = 0;
        for (int at = 0; at < carried.argb().length; at++) {
            int c = carried.argb()[at];
            assertEquals(c >>> 24 == 0 ? 0 : 1 + (c & 0x7F), carried.readiness()[at] & 0xFF, "at " + at);
            assertEquals(c >>> 24 == 0 || (c & 3) == 0 ? 0 : 0xFF000000 | ~c & 0xFFFFFF, carried.under()[at], "at " + at);
            with += carried.under()[at] != 0 ? 1 : 0;
        }
        assertTrue(with > 0);
        assertArrayEquals(carried.argb(), farPicture(samples, picture, width * n, readiness, samples,
                texels.height * n, texels.texelSize / n).argb(), "the paint is carried as without one");
        // where nothing comes off there is nothing to be seen of it
        assertNull(SkinAlgo.farPicture(samples, picture, width * n, null, under, samples, texels.height * n,
                texels.texelSize / n, () -> { }).under());
    }

    /** A picture all {@link #RED}, its left half taking the first tile and its right half the second. */
    private SkinAlgo.Prepared twoTiles(int n, byte[] which, byte[] shade) {
        int[] picture = solid(1, RED);
        for (int i = 0; i < picture.length; i++) {
            which[i] = (byte) (i % width < width / 2 ? 1 : 2);
            // the first tile's top half is marked a darker grey: it shows the tile darker
            shade[i] = (byte) (which[i] == 1 && i / width < texels.height / 2 ? 128 : 255);
        }
        return SkinAlgo.preparePicture(base, texels.expand(n), texels.texelSize / n, picture, width, null, null,
                which, shade, 7, 0, 3);
    }

    /** One frame of one colour, then another: a texture that changes every tick. */
    private static TilingFrames flashing(int first, int second) {
        return new TilingFrames(new int[][]{{first}, {second}}, 1, 1, new int[0], new int[0], 1, false);
    }

    @Test
    void paintThatTakesATileShowsItsFrameDarkenedByItsMark() {
        int n = texels.scale;
        byte[] which = new byte[width * texels.height];
        byte[] shade = new byte[which.length];
        SkinAlgo.Prepared p = twoTiles(n, which, shade);
        int green = 0xFF30C040;
        TilingFrames.Placed[] placed = TilingFrames.place(which, width,
                java.util.List.of(tile("a.png"), tile("b.png")),
                new TilingFrames[]{flashing(green, 0xFF0000FF), flashing(0xFFFFFF00, 0xFFFF00FF)}, 1);
        int[] still = SkinAlgo.drawUp(base, width, texels.height, n);
        SkinAlgo.paint(p, null, 0, null, 0, TilingFrames.first(placed), still);
        int[] later = SkinAlgo.drawUp(base, width, texels.height, n);
        SkinAlgo.paint(p, null, 0, null, 0, TilingFrames.at(placed, 50), later);
        int[] none = SkinAlgo.drawUp(base, width, texels.height, n);
        SkinAlgo.paint(p, null, 0, null, 0, null, none);
        SkinTexels.Samples samples = texels.expand(n);
        int shown = 0;
        for (int k = 0; k < samples.count; k++) {
            if (samples.hidden[k]) {
                continue;
            }
            int at = samples.at[k];
            int i = SkinAlgo.pictureAt(java.util.stream.IntStream.range(0, which.length).toArray(), width,
                    samples.width, at);
            int mark = shade[i] & 0xFF;
            boolean first = which[i] == 1;
            assertEquals(TilingFrames.shaded(first ? green : 0xFFFF00, mark), still[at] & 0xFFFFFF, "sample " + k);
            assertEquals(TilingFrames.shaded(first ? 0x0000FF : 0xFF00FF, mark), later[at] & 0xFFFFFF,
                    "the next frame, sample " + k);
            assertEquals(RED & 0xFFFFFF, none[at] & 0xFFFFFF, "without frames the tiles are as painted");
            shown++;
        }
        assertTrue(shown > 100);
    }

    private static io.github.ryukadev.taczspray.Tiling tile(String marks) {
        return new io.github.ryukadev.taczspray.Tiling(marks, "minecraft:block/lava_still", null, null, 4);
    }

    @Test
    void paintingATilesTexelsAloneIsPaintingThemWhole() {
        int n = texels.scale;
        byte[] which = new byte[width * texels.height];
        byte[] shade = new byte[which.length];
        SkinAlgo.Prepared p = twoTiles(n, which, shade);
        TilingFrames.Placed[] placed = TilingFrames.place(which, width,
                java.util.List.of(tile("a.png"), tile("b.png")),
                new TilingFrames[]{flashing(0xFF30C040, 0xFF0000FF), flashing(0xFFFFFF00, 0xFFFF00FF)}, 1);
        int w = width * n;
        TilingMotion motion = new TilingMotion(p, w);
        int[] whole = SkinAlgo.drawUp(base, width, texels.height, n);
        SkinAlgo.paint(p, null, 0, null, 0, TilingFrames.first(placed), whole);
        motion.shown(TilingFrames.first(placed));
        // the first tile alone moves on: only its texels are painted again, and they are what painting all would give
        TilingFrames.Frame[] next = TilingFrames.first(placed);
        next[0] = placed[0].at(50);
        int[] due = motion.due(next);
        assertArrayEquals(new int[]{0}, due, "the second tile's frame is the one it was painted at");
        int[] alone = whole.clone();
        SkinAlgo.paint(p, null, 0, null, 0, next, motion.texels(0), alone);
        int[] all = whole.clone();
        SkinAlgo.paint(p, null, 0, null, 0, next, all);
        assertArrayEquals(all, alone);
        // the texels lie in the tile's box, and the box is no larger than they need
        int[] box = motion.box(0);
        assertNotNull(box);
        int minX = Integer.MAX_VALUE;
        int maxX = -1;
        for (int k : motion.texels(0)) {
            int x = p.at[k] % w;
            int y = p.at[k] / w;
            assertTrue(x >= box[0] && x < box[0] + box[2] && y >= box[1] && y < box[1] + box[3]);
            assertEquals(1, which[SkinAlgo.pictureAt(java.util.stream.IntStream.range(0, which.length).toArray(),
                    width, w, p.at[k])]);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
        }
        assertEquals(minX, box[0]);
        assertEquals(maxX - minX + 1, box[2]);
        assertTrue(motion.texels(0).length > 0 && motion.texels(1).length > 0);
        assertEquals(0, motion.texels(2).length);
        assertNull(motion.box(2));
        // asked again at the same frame nothing is due
        assertEquals(0, motion.due(next).length);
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
        SkinAlgo.Carried carried = farPicture(samples, picture, width * n, readiness, samples,
                texels.height * n, texels.texelSize / n);
        int[] far = carried.argb();
        for (int at = 0; at < far.length; at++) {
            assertEquals(far[at] >>> 24 == 0 ? 0 : 1 + (far[at] & 0x7F), carried.readiness()[at] & 0xFF, "at " + at);
        }
        assertNull(farPicture(samples, picture, width * n, null, samples, texels.height * n,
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
        int[] far = farPicture(samples, picture, width * n, null, samples, texels.height * n,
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
        int[] far = farPicture(samples, picture, width * n, null, samples, texels.height * n,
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
                () -> farPicture(samples, picture, samples.width - 1, null, samples, 4, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> SkinAlgo.loosePaint(base, samples, picture, samples.width - 1));
    }

    private static SkinAlgo.Carried farPicture(SkinTexels.Samples near, int[] picture, int pictureWidth,
                                               byte[] readiness, SkinTexels.Samples far, int farHeight, double size) {
        return SkinAlgo.farPicture(near, picture, pictureWidth, readiness, null, far, farHeight, size, () -> { });
    }

    private static SkinAlgo.Carried farPicture(SkinTexels.Samples near, int[] picture, int pictureWidth,
                                               byte[] readiness, SkinTexels.Samples far, int farHeight, double size,
                                               long most) {
        return SkinAlgo.farPicture(near, picture, pictureWidth, readiness, null, far, farHeight, size, () -> { }, most);
    }

    /** That many samples along x from there, all of one paint's pixel: as the two models' samples are laid out. */
    private static SkinTexels.Samples row(int count, double from, double step) {
        SkinTexels.Samples s = new SkinTexels.Samples(count, count, 1, count);
        for (int k = 0; k < count; k++) {
            s.at[k] = k;
            s.from[k] = k;
            s.pos[k * 3] = from + k * step;
        }
        return s;
    }

    private static int[] red(int count) {
        int[] picture = new int[count];
        java.util.Arrays.fill(picture, 0xFFE01010);
        return picture;
    }

    /**
     * Samples in a small space on a grid, so that many lie as close to a place as others, or in one place.
     *
     * @param hidden how many of eight are
     */
    private static SkinTexels.Samples crowd(int count, int hidden, java.util.Random random, double... offset) {
        SkinTexels.Samples s = new SkinTexels.Samples(count, count, 1, count);
        for (int k = 0; k < count; k++) {
            s.at[k] = k;
            s.from[k] = random.nextInt(count);
            // runs of them side by side, as the rows of a texture are, on parts turned every way
            boolean on = k % 97 != 0 && k > 0;
            s.axis[k] = on ? s.axis[k - 1] : random.nextInt(3);
            s.turned[k] = on ? s.turned[k - 1] : random.nextBoolean();
            s.hidden[k] = random.nextInt(8) < hidden;
            for (int axis = 0; axis < 3; axis++) {
                s.pos[k * 3 + axis] = on && random.nextInt(9) > 0 ? s.pos[k * 3 - 3 + axis] + (axis == 0 ? 0.0625 : 0)
                        : random.nextInt(33) / 16.0 - 1 + (offset.length == 0 ? 0 : offset[axis]);
            }
        }
        return s;
    }

    /**
     * What is left out of the search changes nothing: the picture is what looking at every sample of the cells around
     * gives, and holding every painted one close enough against every other, of two as good the first come to.
     */
    @Test
    void aPictureCarriedIsWhatHoldingEachSampleAgainstTheOthersGives() {
        java.util.Random random = new java.util.Random(11);
        int painted = 0;
        for (int round = 0; round < 40; round++) {
            SkinTexels.Samples near = crowd(round % 4 == 0 ? 60 : 2500, round % 4 == 1 ? 8 : 1, random);
            SkinTexels.Samples far = round % 5 == 1 ? crowd(200, 1, random, 2.25, 0.4, 0) : crowd(200, 1, random);
            int[] picture = new int[near.count];
            for (int i = 0; i < picture.length; i++) {
                int of = round % 3 == 0 ? random.nextInt(1 << 24)
                        : new int[]{0x6A2FA0, 0x4A3F80, 0x2B2B33}[random.nextInt(3)] + 0x010101 * random.nextInt(30);
                picture[i] = random.nextInt(5) == 0 ? 0 : 0xFF000000 | of;
            }
            byte[] wear = new byte[near.count];
            random.nextBytes(wear);
            double size = round % 2 == 0 ? 0.0625 : 0.3;
            SkinAlgo.Carried carried = farPicture(near, picture, near.count, wear, far, 1, size);
            int[] from = FarByEveryPair.samples(near, picture, far, size);
            for (int k = 0; k < far.count; k++) {
                assertEquals(from[k] < 0 ? 0 : FarByEveryPair.colour(near, picture, from[k]), carried.argb()[k],
                        "round " + round + ", sample " + k);
                painted += carried.argb()[k] != 0 ? 1 : 0;
                if (carried.argb()[k] != 0) {
                    assertEquals(wear[FarByEveryPair.place(near, picture, from[k])], carried.readiness()[k],
                            "round " + round + ", sample " + k);
                }
            }
        }
        assertTrue(painted > 4000, painted + " painted");
    }

    /** The cells round a place at the end of what a whole number counts to are counted from the place, not to an end. */
    @Test
    void aSampleAtTheEndOfTheNumbersIsLookedForAndNoLonger() {
        // the last cell round the first of these is the last a whole number counts
        for (double at : new double[]{(1 << 30) - 1, 1 << 30, -(double) (1 << 30), 1e300}) {
            int[] far = assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> farPicture(
                    row(4, 0, 0.25), red(4), 4, null, row(1, at, 0), 1, 0.25)).argb();
            assertArrayEquals(new int[1], far, "nothing near it");
        }
    }

    /**
     * Samples lying on one another are all looked at for every far one, and weighed by their colours: past what any gun
     * takes it is given up, instead of keeping the thread that composes.
     */
    @Test
    void aGunWhoseSamplesLieTooThickIsGivenUp() {
        int n = 3000;
        SkinTexels.Samples near = row(n, 0, 0);
        SkinTexels.Samples far = row(4, 0, 0);
        // each far one looks at each of them twice
        long takes = 4L * 2 * n * 4;
        assertEquals(0xFFE01010, farPicture(near, red(n), n, null, far, 1, 0.25, takes * 2).argb()[3]);
        assertThrows(SkinAlgo.TooThick.class, () -> farPicture(near, red(n), n, null, far, 1, 0.25, takes));
        // each of another colour: weighing them counts too, and by their number, not by its square
        int[] many = new int[n];
        for (int i = 0; i < n; i++) {
            many[i] = 0xFF000000 | i * 5003;
        }
        assertThrows(SkinAlgo.TooThick.class, () -> farPicture(near, many, n, null, far, 1, 0.25, takes * 2));
        farPicture(near, many, n, null, far, 1, 0.25, takes * 2 + 4L * n * AlikeColours.FEW);
        // nothing painted of it: only the looking counts, and it counts too
        assertThrows(SkinAlgo.TooThick.class, () -> farPicture(near, new int[n], n, null, far, 1, 0.25, 4L * n));
        // a far sample of a size no gun has goes through as many cells as it reaches over
        assertThrows(SkinAlgo.TooThick.class, () -> farPicture(near, red(n), n, null, far, 1, 1e4, takes * 2));
        // what the made-up gun takes is far from it
        int k = texels.scale;
        SkinTexels.Samples samples = texels.expand(k);
        assertArrayEquals(farPicture(samples, red(width * k * texels.height * k), width * k, null, samples,
                        texels.height * k, texels.texelSize / k).argb(),
                farPicture(samples, red(width * k * texels.height * k), width * k, null, samples,
                        texels.height * k, texels.texelSize / k, SkinAlgo.FAR_MOST / 100).argb());
    }

    /**
     * Whether the picture is wanted still is asked for each far sample, and within one that takes long: what is thrown
     * then comes out as it is, and it is not said to lie too thick.
     */
    @Test
    void aPictureNoLongerWantedIsGivenUpHalfWay() {
        RuntimeException stop = new IllegalStateException("not wanted");
        int[] asked = new int[1];
        int n = 50;
        SkinAlgo.farPicture(row(4, 0, 0.25), red(4), 4, null, null, row(n, 0, 0.01), 1, 0.25, () -> asked[0]++);
        assertEquals(n, asked[0], "for each of them, which take next to nothing");
        asked[0] = 0;
        assertSame(stop, assertThrows(IllegalStateException.class, () -> SkinAlgo.farPicture(row(4, 0, 0.25), red(4), 4,
                null, null, row(n, 0, 0.01), 1, 0.25, () -> {
                    if (++asked[0] == 7) {
                        throw stop;
                    }
                })));
        assertEquals(7, asked[0]);
        // one far sample that goes through cells without end: asked as often as it has taken so much more
        int parts = 16;
        long most = (long) parts * SkinAlgo.FAR_ASKED;
        asked[0] = 0;
        assertThrows(SkinAlgo.TooThick.class, () -> SkinAlgo.farPicture(row(4, 0, 0.25), red(4), 4, null, null,
                row(1, 0, 0), 1, 1e4, () -> asked[0]++, most));
        assertTrue(asked[0] >= parts - 1 && asked[0] <= parts + 1, asked[0] + " times");
        asked[0] = 0;
        assertSame(stop, assertThrows(IllegalStateException.class, () -> SkinAlgo.farPicture(row(4, 0, 0.25), red(4), 4,
                null, null, row(1, 0, 0), 1, 1e4, () -> {
                    if (++asked[0] == 3) {
                        throw stop;
                    }
                }, most)));
    }

    /** Scratches are kept for as many cells as a gun may lie in, and the cells past it have none. */
    @Test
    void theScratchesOfAGunSpreadOutAreBounded() {
        SkinAlgo.Scratches s = new SkinAlgo.Scratches(3, 5, 0.25);
        SkinAlgo.Scratches again = new SkinAlgo.Scratches(3, 5, 0.25);
        int cells = SkinAlgo.Scratches.MOST / 9 + 1;
        int on = 0;
        for (int k = 0; k < cells * 2; k++) {
            // each the middle of nine cells of its own
            double order = s.order(k * 3 + 0.4, 0.4, 0.4, 2);
            if (k < 1000) {
                assertEquals(again.order(k * 3 + 0.4, 0.4, 0.4, 2), order);
                on += order >= 0 ? 1 : 0;
            } else if (k > cells) {
                assertEquals(-1, order, "none past it");
            }
        }
        assertTrue(on > 10, on + " on a scratch");
        assertEquals(SkinAlgo.Scratches.MOST, s.kept());
    }
}
