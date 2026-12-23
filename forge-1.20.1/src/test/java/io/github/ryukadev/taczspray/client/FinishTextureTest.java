package io.github.ryukadev.taczspray.client;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FinishTextureTest {
    private static final int OWN_A = 0xFF11E622;
    private static final int OWN_B = 0xFF22E633;

    @Test
    void theGunPacksMapIsDrawnUpAndThePaintTakesItsPlaceWhereItShows() {
        // a 2x1 map drawn up twice: 4x2; the paint shows at (1, 0) and (2, 1)
        int[] own = {OWN_A, OWN_B};
        BitSet paint = new BitSet();
        paint.set(1);
        paint.set(4 + 2);
        int[] out = specular(own, 2, 1, 4, 2, paint, FinishTexture.Material.PAINT);
        int matte = 0xFF000000 | 89 << 16 | FinishTexture.Material.DIELECTRIC_F0 << 8;
        assertEquals(OWN_A, out[0]);
        assertEquals(matte, out[1], "paint: smoothness 0.35, a dielectric, no emission");
        assertEquals(OWN_B, out[2]);
        assertEquals(OWN_B, out[3]);
        assertEquals(OWN_A, out[4]);
        assertEquals(OWN_A, out[5]);
        assertEquals(matte, out[6]);
        assertEquals(OWN_B, out[7]);
    }

    @Test
    void aMetalFinishReflectsInItsOwnColour() {
        int[] out = specular(new int[]{OWN_A}, 1, 1, 1, 1, bit(0), new FinishTexture.Material(1, true));
        assertEquals(0xFFFFFF00, out[0]);
    }

    @Test
    void theMapIsAsItWasWhenItWasMadeAsItWasFirstDrawn() {
        // of any size against the gun's own: drawn up, the same, coarser and finer, by no whole number
        Random random = new Random(7);
        for (int[] size : new int[][]{{8, 8, 16, 16}, {16, 8, 16, 8}, {32, 32, 16, 16}, {5, 3, 16, 12}, {1, 1, 7, 9}}) {
            int[] own = random.ints(size[0] * size[1]).toArray();
            BitSet paint = new BitSet();
            for (int i = 0; i < size[2] * size[3]; i++) {
                paint.set(i, random.nextInt(3) == 0);
            }
            // painted outside the texture: left out
            paint.set(size[2] * size[3] + 3);
            FinishTexture.Material material = new FinishTexture.Material(random.nextDouble(), random.nextBoolean());
            assertArrayEquals(asFirstMade(own, size[0], size[1], size[2], size[3], paint, material),
                    specular(own, size[0], size[1], size[2], size[3], paint, material), Arrays.toString(size));
        }
    }

    /** The map as it was made on the render thread before it came with the texture: the reference. */
    private static int[] asFirstMade(int[] own, int ownWidth, int ownHeight, int width, int height, BitSet paint,
                                     FinishTexture.Material material) {
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            int sy = (int) ((long) y * ownHeight / height);
            for (int x = 0; x < width; x++) {
                out[y * width + x] = own[sy * ownWidth + (int) ((long) x * ownWidth / width)];
            }
        }
        int value = material.labPbr();
        for (int at = paint.nextSetBit(0); at >= 0 && at < out.length; at = paint.nextSetBit(at + 1)) {
            out[at] = value;
        }
        return out;
    }

    /** {@link FinishTexture#specular} as ARGB by row. */
    private static int[] specular(int[] own, int ownWidth, int ownHeight, int width, int height, BitSet paint,
                                  FinishTexture.Material material) {
        int[] out = new int[width * height];
        FinishTexture.specular(own, ownWidth, ownHeight, width, height, paint, material, (x, y, abgr) ->
                out[y * width + x] = (abgr & 0xFF00FF00) | ((abgr >> 16) & 0xFF) | ((abgr & 0xFF) << 16));
        return out;
    }

    @Test
    void theMapsAreFoundBesideTheTexture() {
        ResourceLocation gun = ResourceLocation.tryBuild("tacz", "textures/gun/uv/ak47.png");
        assertEquals("tacz:textures/gun/uv/ak47_s.png", FinishTexture.suffixed(gun, "_s").toString());
        assertEquals("tacz:textures/gun/uv/ak47_n.png", FinishTexture.suffixed(gun, "_n").toString());
    }

    private static BitSet bit(int at) {
        BitSet b = new BitSet();
        b.set(at);
        return b;
    }
}
