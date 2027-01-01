package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A composed texture split into what is drawn solid and what is drawn as glass. */
class LayersTest {
    private static final int RED = 0xFFC81E1E;

    @Test
    void glassIsPaintOnlyOnceItFailedOrWhenThePlayerTurnedItOffUnderAShaderPack() {
        for (boolean shaders : new boolean[]{false, true}) {
            for (boolean seeThrough : new boolean[]{false, true}) {
                for (boolean failed : new boolean[]{false, true}) {
                    assertEquals(false, Layers.asPaint(true, shaders, seeThrough, failed),
                            "the far model is solid anyway: it has no glass to make paint");
                    assertEquals(failed || shaders && !seeThrough, Layers.asPaint(false, shaders, seeThrough, failed),
                            "shaders " + shaders + ", see-through " + seeThrough + ", failed " + failed);
                }
            }
        }
        assertEquals(false, Layers.asPaint(false, true, true, false), "by default glass is glass under a shader pack");
        assertEquals(false, Layers.asPaint(false, false, false, false), "the setting does nothing without a pack");
    }

    @Test
    void whatIsSolidStaysAsItWas() {
        int[] composed = {RED, 0x80112233, 0};
        assertSame(composed, Layers.solid(composed, null), "nothing see-through: the texture itself");
        assertNull(Layers.glass(composed, null));
        assertArrayEquals(composed, Layers.solid(composed, new byte[3]));
        assertNull(Layers.glass(composed, new byte[3]), "marks that mark nothing make no glass layer");
    }

    @Test
    void glassLeavesTheSolidLayerAndIsDrawnAsThinAsItWasMarked() {
        int[] composed = {RED, RED, RED};
        byte[] see = {0, (byte) 155, (byte) 255};
        assertArrayEquals(new int[]{RED, RED & 0xFFFFFF, RED & 0xFFFFFF}, Layers.solid(composed, see));
        int[] glass = Layers.glass(composed, see);
        assertNotNull(glass);
        assertArrayEquals(new int[]{0, 100 << 24 | (RED & 0xFFFFFF), 0}, glass,
                "solid and gone texels have no glass; the glass one is 255 - 155 opaque");
    }

    @Test
    void aFinishThatOnlyHidesPartsHasNoGlassLayer() {
        int[] composed = {RED, RED};
        byte[] see = {0, (byte) 255};
        assertArrayEquals(new int[]{RED, RED & 0xFFFFFF}, Layers.solid(composed, see));
        assertNull(Layers.glass(composed, see));
    }

    @Test
    void glassTooThinForTheGameToDrawCountsAsGone() {
        // the game drops texels under a tenth opaque: 25 of 255 is dropped, 26 is drawn
        assertEquals(0, Layers.glassAlpha(255, 230));
        assertEquals(26, Layers.glassAlpha(255, 229));
        assertEquals(254, Layers.glassAlpha(255, 1));
        // a texel the gun's own texture has half see-through is glass at half the marked alpha
        assertEquals(64, Layers.glassAlpha(128, 128));
        assertEquals(0, Layers.glassAlpha(0, 128));
    }

    @Test
    void theMarksMustBeTheTexturesSize() {
        assertThrows(IllegalArgumentException.class, () -> Layers.solid(new int[4], new byte[3]));
        assertThrows(IllegalArgumentException.class, () -> Layers.glass(new int[4], new byte[5]));
    }

    private static SkinAlgo.Prepared prepared(int[] at, boolean[] chipped, boolean[] hidden) {
        SkinAlgo.Prepared p = new SkinAlgo.Prepared(at.length, 0);
        System.arraycopy(at, 0, p.at, 0, at.length);
        System.arraycopy(chipped, 0, p.chipped, 0, at.length);
        System.arraycopy(hidden, 0, p.hidden, 0, at.length);
        return p;
    }

    @Test
    void marksAreDrawnUpToTheTexture() {
        // a 2x1 picture on a texture drawn up to 4x2
        byte[] see = Layers.see(NO_SAMPLES, prepared(new int[0], new boolean[0], new boolean[0]), new byte[]{0, (byte) 200}, 2,
                4, 2);
        assertArrayEquals(new byte[]{0, 0, (byte) 200, (byte) 200, 0, 0, (byte) 200, (byte) 200}, see);
        assertNull(Layers.see(NO_SAMPLES, prepared(new int[0], new boolean[0], new boolean[0]), new byte[2], 2, 4, 2),
                "nothing marked: nothing see-through");
        assertThrows(IllegalArgumentException.class,
                () -> Layers.see(NO_SAMPLES, prepared(new int[0], new boolean[0], new boolean[0]), new byte[3], 3, 4, 2));
        assertThrows(IllegalArgumentException.class,
                () -> Layers.see(NO_SAMPLES, prepared(new int[0], new boolean[0], new boolean[0]), new byte[2], 2, 4, 4));
    }

    @Test
    void whereThePaintIsOffTheGunShowsSolid() {
        // texels 0 and 1 are glass; the paint is off texel 1. Texel 2 is gone and stays gone though "chipped"
        SkinAlgo.Prepared p = prepared(new int[]{0, 1, 2}, new boolean[]{false, true, true},
                new boolean[]{false, false, false});
        byte[] see = Layers.see(NO_SAMPLES, p, new byte[]{(byte) 128, (byte) 128, (byte) 255, 0}, 4, 4, 1);
        assertArrayEquals(new byte[]{(byte) 128, 0, (byte) 255, 0}, see);
    }

    @Test
    void aGlassPatternIsGlassWhereItsPaintIs() {
        // of four texels, three are painted: one has lost its paint and one lies hidden under another face
        SkinAlgo.Prepared p = prepared(new int[]{0, 1, 3}, new boolean[]{false, true, false},
                new boolean[]{false, false, true});
        assertArrayEquals(new byte[]{(byte) 153, 0, 0, 0}, Layers.see(p, 153, 4, 1));
        assertNull(Layers.see(prepared(new int[]{1}, new boolean[]{true}, new boolean[]{false}), 153, 4, 1));
        assertThrows(IllegalArgumentException.class, () -> Layers.see(p, 0, 4, 1));
        assertThrows(IllegalArgumentException.class, () -> Layers.see(p, 255, 4, 1));
    }

    @Test
    void underAShaderPackGlassIsSolidAndWhatIsGoneStaysGone() {
        assertNull(Layers.withoutGlass(null));
        assertNull(Layers.withoutGlass(new byte[]{0, (byte) 128, (byte) 229}), "only glass: all of it solid");
        assertArrayEquals(new byte[]{0, 0, (byte) 255},
                Layers.withoutGlass(new byte[]{0, (byte) 128, (byte) 255}));
    }

    /** Samples of a gun: where each is, and for one that lies under another face, where that face's sample is. */
    private static SkinTexels.Samples samples(int width, int[] at, int[] from, boolean[] hidden) {
        SkinTexels.Samples t = new SkinTexels.Samples(at.length, width, 1, at.length);
        System.arraycopy(at, 0, t.at, 0, at.length);
        System.arraycopy(from, 0, t.from, 0, at.length);
        System.arraycopy(hidden, 0, t.hidden, 0, at.length);
        return t;
    }

    private static final SkinTexels.Samples NO_SAMPLES = samples(4, new int[0], new int[0], new boolean[0]);

    @Test
    void marksForAFinerTextureAreTakenCoarserByTheStrongest() {
        // 4x2 to 2x1
        byte[] fine = {0, 9, 0, 0, 3, (byte) 200, 0, 0};
        assertArrayEquals(new byte[]{(byte) 200, 0}, SkinAlgo.coarser(fine, null, 4, 2).readiness());
        assertNull(SkinAlgo.coarser(fine, null, 4, 2).under());
        assertSame(fine, SkinAlgo.coarser(fine, null, 4, 1).readiness());
        assertNull(SkinAlgo.coarser(null, null, 4, 2).readiness());
        assertThrows(IllegalArgumentException.class, () -> SkinAlgo.coarser(fine, null, 4, 3));
    }

    /** What is under the paint comes from the very place the mark does: of another it would show where none is meant. */
    @Test
    void theSecondLayerIsTakenCoarserFromWhereTheMarkIs() {
        int red = 0xFFC01010;
        int blue = 0x801010C0;
        // 8x2 to 4x1: the strongest mark's own colour, though a weaker one has another
        byte[] marks = {90, (byte) 200, 90, (byte) 200, 90, 90, 0, 0,
                90, 90, 90, 90, 90, 90, 0, 0};
        int[] under = {red, blue, red, 0, 0, blue, red, red,
                red, red, red, red, red, red, red, red};
        SkinAlgo.Worn worn = SkinAlgo.coarser(marks, under, 8, 2);
        assertArrayEquals(new byte[]{(byte) 200, (byte) 200, 90, 0}, worn.readiness());
        // the second has none under its strongest mark: the gun shows there. Of the third's marks, all as strong, the
        // first with a second layer. The fourth wears nowhere
        assertArrayEquals(new int[]{blue, 0, blue, 0}, worn.under());
        SkinAlgo.Worn same = SkinAlgo.coarser(marks, under, 8, 1);
        assertSame(marks, same.readiness());
        assertSame(under, same.under());
        assertNull(SkinAlgo.coarser(null, under, 8, 2).under(), "it wears nowhere: nothing is seen under it");
        assertThrows(IllegalArgumentException.class, () -> SkinAlgo.coarser(marks, new int[8], 8, 2));
    }

    @Test
    void aFaceUnderGlassInTheSamePlaneIsNotDrawn() {
        // texel 1 lies under texel 0's face, texel 3 under texel 2's; only texel 0 is marked glass
        SkinTexels.Samples t = samples(4, new int[]{0, 1, 2, 3}, new int[]{0, 0, 2, 2},
                new boolean[]{false, true, false, true});
        byte[] see = Layers.see(t, prepared(new int[0], new boolean[0], new boolean[0]),
                new byte[]{(byte) 128, 0, 0, 0}, 4, 4, 1);
        assertArrayEquals(new byte[]{(byte) 128, (byte) 255, 0, 0}, see);
    }
}
