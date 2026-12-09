package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.Tiling;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tile's texture as it plays, and laid on a picture. */
class TilingFramesTest {
    /** Frames of one pixel each, of these colours. */
    private static TilingFrames frames(int[] order, int[] ticks, int frameTime, boolean interpolate, int... colours) {
        int[][] f = new int[colours.length][];
        for (int i = 0; i < colours.length; i++) {
            f[i] = new int[]{colours[i]};
        }
        return new TilingFrames(f, 1, 1, order, ticks, frameTime, interpolate);
    }

    @Test
    void itPlaysInItsOrderForItsTicks() {
        // lava's way: there and back again, two ticks a frame
        TilingFrames t = frames(new int[]{0, 1, 2, 1}, new int[]{2, 2, 2, 2}, 2, false, 10, 20, 30);
        int[] seen = new int[10];
        for (int tick = 0; tick < seen.length; tick++) {
            seen[tick] = t.at(tick * 50L)[0];
        }
        assertArrayEquals(new int[]{10, 10, 20, 20, 30, 30, 20, 20, 10, 10}, seen);
        assertTrue(t.moves());
        assertEquals(3, t.count());
        assertEquals(10, t.first()[0]);
        // every frame in turn where no order is said, each its own time where one is
        TilingFrames plain = frames(new int[0], new int[0], 3, false, 1, 2);
        assertEquals(1, plain.at(100)[0]);
        assertEquals(2, plain.at(150)[0]);
        assertEquals(1, plain.at(300)[0]);
        // before the clock's start it plays on as after
        assertEquals(2, plain.at(-50)[0]);
        // a step naming a frame it has not is passed over
        TilingFrames skips = frames(new int[]{0, 7, 1}, new int[]{1, 1, 1}, 1, false, 1, 2);
        assertEquals(2, skips.at(50)[0]);
        assertFalse(frames(new int[0], new int[0], 1, false, 5).moves());
    }

    @Test
    void untilItsFrameChangesItIsTheVerySameFrame() {
        TilingFrames t = frames(new int[0], new int[0], 4, false, 1, 2);
        int[] a = t.at(0);
        assertSame(a, t.at(49));
        assertSame(a, t.at(150), "a later tick on the same frame");
        assertNotSame(a, t.at(200));
        assertSame(t.first(), t.at(400), "the first frame is the one shown at the start");
    }

    @Test
    void aFadeIsBetweenAFrameAndTheNext() {
        TilingFrames t = frames(new int[0], new int[0], 4, true, 0xFF000000, 0xFFFFFFFF);
        assertEquals(0xFF000000, t.at(0)[0]);
        assertEquals(Picture.mix(0xFF000000, 0xFFFFFFFF, 0.5), t.at(100)[0]);
        assertEquals(0xFFFFFFFF, t.at(200)[0]);
        assertEquals(Picture.mix(0xFFFFFFFF, 0xFF000000, 0.25), t.at(250)[0]);
    }

    @Test
    void aTextureOfTheGamesIsMadeSixteenWideAndLaidOnItsColours() {
        // two frames of 32x32, each half black and half white, one under the other
        int[] argb = new int[32 * 64];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = (i % 32 < 16) ? 0xFF000000 : 0xFFFFFFFF;
        }
        TilingFrames t = TilingFrames.game(argb, 32, 32, 32, new int[0], new int[0], 1, false);
        assertEquals(16, t.width());
        assertEquals(16, t.height());
        assertEquals(2, t.count());
        assertEquals(0xFF000000, t.first()[0]);
        assertEquals(0xFFFFFFFF, t.first()[15]);
        // a 4 by 4 one is drawn up, each pixel the one it lies on
        int[] small = new int[16];
        small[0] = 0xFF112233;
        TilingFrames up = TilingFrames.game(small, 4, 4, 4, new int[0], new int[0], 1, false);
        assertEquals(16, up.width());
        assertEquals(0xFF112233, up.first()[0]);
        assertEquals(0xFF112233, up.first()[3 * 16 + 3]);
        assertEquals(0, up.first()[4]);
        // laid on colours: the dark on the first, the light on the last
        TilingFrames green = t.recoloured(new int[]{0x003000, 0x80FF80});
        assertEquals(0xFF003000, green.first()[0]);
        assertEquals(0xFF80FF80, green.first()[15]);
        assertEquals(0xFF000000, t.first()[0], "the frames it was laid from are as they were");
        assertEquals(2, green.count());
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.game(argb, 32, 24, 24, new int[0],
                new int[0], 1, false), "frames that do not fill it");
    }

    @Test
    void aTextureOfTheGamesTooLargeOnceMadeSixteenWideIsNotTaken() {
        // a frame 1 wide and 64 tall is 16 wide and 1024 tall once made so
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.gameSize(1, 64, 1, 64));
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.game(new int[64], 1, 1, 64, new int[0],
                new int[0], 1, false), "whoever asks");
        // 2x2 frames, 32 by 32 of them: 1024 frames
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.gameSize(64, 64, 2, 2));
        // 256 frames of 16x256, or 128 of 16x512: 1,048,576 pixels, the most there may be
        assertArrayEquals(new int[]{256, 256}, TilingFrames.gameSize(16, 256 * 256, 16, 256));
        assertArrayEquals(new int[]{128, 512}, TilingFrames.gameSize(16, 128 * 512, 16, 512));
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.gameSize(16, 129 * 512, 16, 512));
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.gameSize(16, 16 * 513, 16, 513));
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.gameSize(16, 257 * 16, 16, 16));
        assertArrayEquals(new int[]{32, 16}, TilingFrames.gameSize(16, 512, 16, 16), "lava's");
    }

    @Test
    void ticksThatWouldRunOverAreHeldInAndStepsPastTheMostAreLeftOut() {
        // a .mcmeta may say any number: each step is at most 600 ticks, and at most 128 steps are played
        int[] order = new int[200];
        int[] ticks = new int[200];
        Arrays.fill(ticks, Integer.MAX_VALUE);
        order[199] = 1;
        TilingFrames t = frames(order, ticks, Integer.MAX_VALUE, false, 10, 20);
        assertEquals(10, t.at(0)[0]);
        assertEquals(10, t.at(Long.MAX_VALUE / 2)[0], "frame 1 is past the steps played");
        assertEquals(10, t.at(-1)[0]);
        // the steps played go round: 128 of them, 600 ticks each
        TilingFrames two = frames(new int[]{0, 1}, new int[]{Integer.MAX_VALUE, 5}, 1, false, 10, 20);
        assertEquals(20, two.at(600 * 50L)[0]);
        assertEquals(10, two.at(605 * 50L)[0]);
    }

    @Test
    void whereAFrameIsSeeThroughThePaintShowsAndItIsNotCounted() {
        int[] argb = {0xFF102030, 0xFF102030};
        byte[] which = {1, 1};
        byte[] shade = {(byte) 255, (byte) 255};
        TilingFrames.Frame frame = new TilingFrames.Frame(new int[]{0xFFC08040, 0x00FFFFFF}, 2, 1, 1, 0, 0, 4);
        TilingFrames.lay(argb, which, shade, new TilingFrames.Frame[]{frame});
        assertEquals(0xFFC08040, argb[0]);
        assertEquals(0xFF102030, argb[1], "a see-through pixel of the frame leaves the paint as painted");
        // laid on colours, the light and dark are what shows of it: the see-through white is not the lightest
        int[] pixels = new int[100];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = i < 50 ? 0x00FFFFFF : i < 75 ? 0xFF000000 : 0xFF404040;
        }
        TilingFrames green = new TilingFrames(new int[][]{pixels}, 10, 10, new int[0], new int[0], 1, false)
                .recoloured(new int[]{0x003000, 0x80FF80});
        assertEquals(0xFF80FF80, green.first()[99], "the lightest of what shows");
        assertEquals(0xFF003000, green.first()[50]);
        assertEquals(0x00FFFFFF, green.first()[0], "what is see-through stays so");
    }

    @Test
    void whatTheTilesMarkOnPartsNotKnownIsCountedEachPixelOnce() {
        // a 4 wide picture drawn up 2 times: each of its pixels is 2x2 of the texture's
        byte[] which = new byte[16];
        which[0] = 1;
        which[5] = 2;
        which[6] = 2;
        // the four places of pixel 0, one of pixel 5, none of pixel 6, one of an unmarked one
        int[] places = {0, 1, 8, 9, 8 * 2 + 2, 8 * 6 + 6};
        assertArrayEquals(new int[]{1, 1}, TilingFrames.loose(places, 8, which, 4, 2));
    }

    @Test
    void averagingKeepsWhatIsSeeThroughOutOfTheColour() {
        int[] frame = {0xFFFF0000, 0x000000FF, 0xFFFF0000, 0x000000FF};
        int[] half = TilingFrames.resize(frame, 2, 2, 1, 1);
        assertEquals(0x80FF0000, half[0]);
    }

    @Test
    void aTileIsLaidFromTheTopLeftOfWhatItMarks() {
        // a 4x2 texture, pixel i its own colour, on a 16 wide picture whose tile starts at x 3, y 2
        int[] colours = new int[8];
        for (int i = 0; i < colours.length; i++) {
            colours[i] = 0xFF000000 | i;
        }
        TilingFrames texture = new TilingFrames(new int[][]{colours}, 4, 2, new int[0], new int[0], 1, false);
        byte[] which = new byte[16 * 16];
        for (int y = 2; y < 10; y++) {
            for (int x = 3; x < 12; x++) {
                which[y * 16 + x] = 2;
            }
        }
        List<Tiling> tilings = List.of(new Tiling("a.png", "x:a", null, null, 8),
                new Tiling("b.png", "x:b", null, null, 8));
        TilingFrames.Placed[] placed = TilingFrames.place(which, 16, tilings, new TilingFrames[]{texture, texture}, 1);
        assertNull(placed[0], "a tile that marks nothing is not laid");
        assertNotNull(placed[1]);
        assertEquals(3, placed[1].left());
        assertEquals(2, placed[1].top());
        assertEquals(2, placed[1].step(), "scale 2: one of the texture's pixels is two of the picture's each way");
        TilingFrames.Frame f = placed[1].first();
        assertEquals(0xFF000000, f.at(2 * 16 + 3));
        assertEquals(0xFF000000, f.at(3 * 16 + 4));
        assertEquals(0xFF000001, f.at(2 * 16 + 5));
        assertEquals(0xFF000004, f.at(4 * 16 + 3));
        assertEquals(0xFF000000, f.at(2 * 16 + 11), "edge to edge: four of its pixels on, it begins again");
        assertEquals(0xFF000003, f.at(2 * 16 + 2), "and before its corner it runs on backwards");
        // with no texture read it is not laid either
        assertNull(TilingFrames.place(which, 16, tilings, new TilingFrames[]{texture, null}, 1)[1]);
        // a scale a server sent that comes to no whole pixel on this picture is refused, and with it the one finish
        // ({@code FinishTextures} composes each finish on its own)
        List<Tiling> quarter = List.of(new Tiling("a.png", "x:a", null, null, 8),
                new Tiling("b.png", "x:b", null, null, 1));
        assertThrows(IllegalArgumentException.class,
                () -> TilingFrames.place(which, 16, quarter, new TilingFrames[]{texture, texture}, 1));
    }

    @Test
    void laidOnThePaintItIsDarkenedByItsMarkAndKeepsThePaintsAlpha() {
        int[] argb = {0x80102030, 0xFF102030, 0, 0xFF405060};
        byte[] which = {1, 1, 1, 0};
        byte[] shade = {(byte) 255, (byte) 128, (byte) 255, 0};
        TilingFrames.Frame frame = new TilingFrames.Frame(new int[]{0xFFC08040}, 1, 1, 1, 0, 0, 4);
        TilingFrames.lay(argb, which, shade, new TilingFrames.Frame[]{frame});
        assertEquals(0x80C08040, argb[0]);
        assertEquals(0xFF000000 | TilingFrames.shaded(0xC08040, 128), argb[1]);
        assertEquals(0, argb[2], "no paint, nothing laid");
        assertEquals(0xFF405060, argb[3]);
        assertEquals(0x604020, TilingFrames.shaded(0xC08040, 128));
    }

    @Test
    void atRestTheTilesAreLaidThenLit() {
        int[] argb = new int[16 * 16];
        int[] lit = new int[argb.length];
        byte[] which = new byte[argb.length];
        byte[] shade = new byte[argb.length];
        argb[0] = 0xFF102030;
        argb[1] = 0xFF102030;
        which[0] = 1;
        shade[0] = (byte) 255;
        lit[0] = 0xFFFFFFFF;
        lit[1] = 0xFFFFFFFF;
        Picture.Pixels pixels = new Picture.Pixels(argb, null, null, lit, which, shade);
        TilingFrames.Frame frame = new TilingFrames.Frame(new int[]{0xFF00FF00}, 1, 1, 1, 0, 0, 16);
        int[] dark = TilingFrames.resting(pixels, 0, new TilingFrames.Frame[]{frame});
        assertEquals(0xFF00FF00, dark[0]);
        assertEquals(0xFF102030, dark[1]);
        int[] half = TilingFrames.resting(pixels, 0.5, new TilingFrames.Frame[]{frame});
        assertEquals(Picture.mix(0xFF00FF00, 0xFFFFFFFF, 0.5), half[0]);
        assertEquals(Picture.mix(0xFF102030, 0xFFFFFFFF, 0.5), half[1]);
        assertSame(argb, TilingFrames.resting(pixels, 0, null), "without tiles it is the paint as it rests");
        assertArrayEquals(new int[]{0xFF102030, 0xFF102030}, Arrays.copyOf(argb, 2), "the paint is not changed");
    }

    @Test
    void aPictureOfItsOwnIsReadFromItsStrip() {
        Tiling.Strip strip = Tiling.Strip.of(1, 1, 2, 3, false, new int[]{1, 0}, new int[]{3, 1},
                new int[]{0xFF000000, 0xFFFFFFFF});
        TilingFrames t = TilingFrames.of(strip, null);
        assertEquals(0xFFFFFFFF, t.at(0)[0]);
        assertEquals(0xFF000000, t.at(150)[0]);
        assertEquals(0xFFFFFFFF, t.at(200)[0]);
        TilingFrames green = TilingFrames.of(strip, new int[]{0x003000, 0x80FF80});
        assertEquals(0xFF80FF80, green.first()[0]);
    }

    @Test
    void aPngsSizeIsReadFromItsHeader() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16, 320, BufferedImage.TYPE_INT_ARGB), "png", out);
        assertArrayEquals(new int[]{16, 320}, TilingFrames.pngSize(Arrays.copyOf(out.toByteArray(), 24)));
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.pngSize(new byte[24]));
        assertThrows(IllegalArgumentException.class, () -> TilingFrames.pngSize(Arrays.copyOf(out.toByteArray(),
                20)));
    }

    @Test
    void aStillTileIsPaintedWithTheRestWhenAGlowPlaysAndOnceMoreAfter() {
        Repainting r = new Repainting(false, false);
        assertEquals(Repainting.Kind.NONE, r.at(1000, false), "nothing moves");
        assertEquals(Repainting.Kind.WHOLE, r.at(1010, true), "the glow begins");
        assertEquals(Repainting.Kind.NONE, r.at(1030, true), "not again within 50 ms");
        assertEquals(Repainting.Kind.WHOLE, r.at(1060, true));
        assertEquals(Repainting.Kind.WHOLE, r.at(1110, false), "owed once more, at rest");
        assertEquals(Repainting.Kind.NONE, r.at(1200, false));
    }

    @Test
    void aStillTileWithEffectsIsPaintedWholeEveryFrame() {
        Repainting r = new Repainting(true, false);
        assertEquals(Repainting.Kind.WHOLE, r.at(0, false));
        assertEquals(Repainting.Kind.NONE, r.at(20, false));
        assertEquals(Repainting.Kind.WHOLE, r.at(50, false));
    }

    @Test
    void movingTilesArePaintedAloneEachTickAndWholeWhileLit() {
        Repainting r = new Repainting(false, true);
        assertEquals(Repainting.Kind.TILES, r.at(1049, false));
        assertEquals(Repainting.Kind.TILES, r.at(1050, false), "a new tick, though 1 ms on");
        assertEquals(Repainting.Kind.NONE, r.at(1099, false), "the same tick");
        assertEquals(Repainting.Kind.WHOLE, r.at(1100, true), "lit: all of it");
        assertEquals(Repainting.Kind.NONE, r.at(1120, true));
        assertEquals(Repainting.Kind.WHOLE, r.at(1150, false), "lit no more: all of it once more");
        assertEquals(Repainting.Kind.NONE, r.at(1180, false), "the tick painted whole");
        assertEquals(Repainting.Kind.TILES, r.at(1200, false));
    }

    @Test
    void aTextureIsPaintedWholeWhileAnythingButItsTilesMoves() {
        assertFalse(TilingMotion.whole(false, false, false));
        assertTrue(TilingMotion.whole(true, false, false), "the finish's effects move all of it");
        assertTrue(TilingMotion.whole(false, true, false), "a time line plays");
        assertTrue(TilingMotion.whole(false, false, true), "it is owed a painting at rest");
    }
}
