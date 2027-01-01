package io.github.ryukadev.taczspray.region;

import java.util.ArrayList;
import java.util.List;

/**
 * Small made-up regions, as the generator writes them, for tests that need a region's files without a gun pack (the
 * mod carries none of the default packs' regions).
 */
public final class SmallRegions {
    private static final double[] ZERO = {0, 0, 0};

    private SmallRegions() {
    }

    /**
     * A texel file as long as its head says, about that many bytes, whose texels are noise: kept as any, and no region
     * once it is used.
     */
    public static byte[] noise(int bytes) {
        int count = Math.max(0, bytes - 22) / 10;
        byte[] b = new byte[22 + count * 10];
        new java.util.Random(bytes).nextBytes(b);
        java.nio.ByteBuffer.wrap(b).put(TexelsWriter.MAGIC).putShort((short) TexelsWriter.FORMAT).putShort((short) 4096)
                .putShort((short) 4096).putShort((short) (1 << 8)).putFloat(1f).putShort((short) 0).putInt(count);
        return b;
    }

    /**
     * A region of a few texels on a 16x8 texture (and 8x4 far texture), different for each name.
     *
     * @param mags with longer magazines' texels, which the client joins on
     */
    public static RegionGenerator.Bins of(String name, boolean mags) {
        int seed = Math.floorMod(name.hashCode(), 7);
        Face a = Face.of(0, name, new double[][]{{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}}, 0, 0, 2, 2);
        List<PaintRegion.Texel> near = new ArrayList<>();
        for (int i = 0; i <= seed; i++) {
            near.add(new PaintRegion.Texel(i, i % 2, a, null, false, false, ZERO, 0.5));
        }
        byte[] main = TexelsWriter.write(near, 16, 8, 1.0, 2.0);
        byte[] lod = TexelsWriter.write(List.of(new PaintRegion.Texel(1, 1, a, null, false, false, ZERO, 0)), 8, 4,
                1.0, 1.0);
        byte[] magazines = !mags ? null : TexelsWriter.write(
                List.of(new PaintRegion.Texel(12, 6, a, null, false, false, ZERO, 1.0)), 16, 8,
                TexelsWriter.f32(1.0), TexelsWriter.magnification(1.0, 16, 8), 2.0);
        return new RegionGenerator.Bins(main, lod, magazines, new LayoutKey.Keys("e".repeat(64), "f".repeat(64)));
    }
}
