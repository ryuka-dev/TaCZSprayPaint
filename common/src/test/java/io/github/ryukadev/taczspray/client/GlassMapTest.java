package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which faces of a model take glass texels. */
class GlassMapTest {
    private static final int GLASS = 0x80FFFFFF;

    @Test
    void aFaceIsGlassWhenItTakesAGlassTexel() {
        // 4x4, one glass texel at (2, 1)
        int[] glass = new int[16];
        glass[1 * 4 + 2] = GLASS;
        GlassMap map = new GlassMap(glass, 4, 1);
        assertTrue(map.any(0.5f, 0.25f, 0.75f, 0.5f), "exactly that texel");
        assertTrue(map.any(0f, 0f, 1f, 1f), "the whole texture");
        assertTrue(map.any(0.75f, 0.5f, 0.5f, 0.25f), "corners in the other order (a mirrored face)");
        assertFalse(map.any(0f, 0f, 0.5f, 1f), "the texels left of it: ends on its edge, does not take it");
        assertFalse(map.any(0.75f, 0f, 1f, 1f), "the texels right of it");
        assertFalse(map.any(0f, 0.5f, 1f, 1f), "the rows under it");
        assertTrue(map.any(0.6f, 0.3f, 0.6f, 0.3f), "a face with no area is the texel it lies in");
        assertFalse(map.any(0.1f, 0.1f, 0.1f, 0.1f));
    }

    @Test
    void aTexelDrawnUpIsGlassWhenAnyPartOfItIs() {
        // 2x2 drawn up twice: one of the four parts of texel (1, 0) is glass
        int[] glass = new int[16];
        glass[1 * 4 + 3] = GLASS;
        GlassMap map = new GlassMap(glass, 2, 2);
        assertTrue(map.any(0.5f, 0f, 1f, 0.5f));
        assertFalse(map.any(0f, 0f, 0.5f, 0.5f));
        assertFalse(map.any(0f, 0.5f, 1f, 1f));
    }

    @Test
    void placesOffTheTextureAreTheNearestOnIt() {
        int[] glass = new int[4];
        glass[3] = GLASS;
        GlassMap map = new GlassMap(glass, 2, 1);
        assertTrue(map.any(0.9f, 0.9f, 3f, 3f));
        assertFalse(map.any(-3f, -3f, 0.1f, 0.1f));
        assertFalse(map.any(Float.NaN, 0f, 1f, 1f), "a face that is nowhere takes nothing");
    }

    @Test
    void agreesWithCountingTexelByTexel() {
        Random random = new Random(7);
        int w = 13;
        int h = 9;
        int[] glass = new int[w * h];
        for (int i = 0; i < glass.length; i++) {
            glass[i] = random.nextInt(6) == 0 ? GLASS : 0;
        }
        GlassMap map = new GlassMap(glass, w, 1);
        for (int trial = 0; trial < 2000; trial++) {
            int x0 = random.nextInt(w);
            int x1 = x0 + random.nextInt(w - x0);
            int y0 = random.nextInt(h);
            int y1 = y0 + random.nextInt(h - y0);
            boolean any = false;
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    any |= glass[y * w + x] != 0;
                }
            }
            assertEquals(any, map.any((float) x0 / w, (float) y0 / h, (float) (x1 + 1) / w, (float) (y1 + 1) / h),
                    "texels " + x0 + ".." + x1 + ", " + y0 + ".." + y1);
        }
    }

    @Test
    void refusesALayerThatIsNoTexture() {
        assertThrows(IllegalArgumentException.class, () -> new GlassMap(new int[10], 4, 1));
        assertThrows(IllegalArgumentException.class, () -> new GlassMap(new int[12], 2, 2),
                "three rows are not a texture drawn up twice");
        assertThrows(IllegalArgumentException.class, () -> new GlassMap(new int[4], 0, 1));
    }
}
