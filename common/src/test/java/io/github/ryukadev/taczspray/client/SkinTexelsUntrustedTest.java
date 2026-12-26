package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.region.FaceReach;
import io.github.ryukadev.taczspray.region.RegionLimits;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A texel file may come from anywhere (a resource pack, the region cache on disk): what it says is checked before
 * anything is made from it, and every file the mod ships passes the same checks.
 */
class SkinTexelsUntrustedTest {
    private static byte[] file(int width, int height, int scale, float texelSize, int faces, int count,
                               float[] face, int[] texel) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBytes("DSK1");
        out.writeShort(3);
        out.writeShort(width);
        out.writeShort(height);
        out.writeByte(scale);
        out.writeByte(0);
        out.writeFloat(texelSize);
        out.writeShort(faces);
        out.writeInt(count);
        if (face != null) {
            for (float v : face) {
                out.writeFloat(v);
            }
            out.writeByte(0);
        }
        if (texel != null) {
            out.writeShort(texel[0]);
            out.writeShort(texel[1]);
            out.writeShort(texel[2]);
            out.writeShort(texel[3]);
            out.writeByte(0);
            out.writeByte(255);
        }
        return bytes.toByteArray();
    }

    private static SkinTexels read(byte[] b) throws IOException {
        return SkinTexels.read(new ByteArrayInputStream(b), b.length);
    }

    private static float[] face(float u1, float v1, float u2, float v2) {
        return new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0, u1, v1, u2, v2};
    }

    @Test
    void sizesNoTextureHasAreRefusedBeforeAnythingIsMade() {
        // each would have made gigabytes before reading a texel
        assertThrows(IOException.class, () -> read(file(16384, 16384, 1, 1, 0, 1 << 27, null, null)));
        assertThrows(IOException.class, () -> read(file(46340, 46340, 1, 1, 0, 0, null, null)));
        assertThrows(IOException.class, () -> read(file(1024, 1024, 1, 1, 0, 1 << 20, null, null)),
                "more texels than the bytes hold");
        assertThrows(IOException.class, () -> read(file(0, 16, 1, 1, 0, 0, null, null)));
        assertThrows(IOException.class, () -> read(file(16, 16, 1, Float.NaN, 0, 0, null, null)));
        assertThrows(IOException.class, () -> read(file(16, 16, 1, 0, 0, 0, null, null)));
    }

    /**
     * A whole file of texels, each at its own place on a {@code side}-square texture, one face over all of it: as
     * large as the header says, so that nothing but the header can refuse it.
     */
    private static byte[] full(int side, int scale, int count) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(SkinTexels.HEAD + 64 + count * SkinTexels.TEXEL_BYTES);
        DataOutputStream out = new DataOutputStream(bytes);
        out.write(file(side, side, scale, 0.25f, 1, count, face(0, 0, side, side), null));
        for (int k = 0; k < count; k++) {
            out.writeShort(k % side);
            out.writeShort(k / side);
            out.writeShort(0);
            out.writeShort(65535);
            out.writeByte(0);
            out.writeByte(255);
        }
        return bytes.toByteArray();
    }

    /**
     * Drawn up, a texture may not come to more than 1024 a side, however few of its texels are painted: composing makes
     * all of it. 1024 a side drawn up 8 times would be 2^26 pixels for one composition, 4096 a side gigabytes (the
     * generator never writes one).
     */
    @Test
    void aTextureDrawnUpPastWhatTheGeneratorWritesIsRefusedBeforeAnythingIsMade() throws IOException {
        for (int[] bad : new int[][]{{1024, 8, 1}, {2048, 8, 1}, {1024, 2, 1}, {512, 4, 1 << 17}, {1024, 2, 1 << 20},
                {4096, 8, RegionLimits.TEXELS}}) {
            IOException refused = assertThrows(IOException.class, () -> read(full(bad[0], bad[1], bad[2])),
                    java.util.Arrays.toString(bad));
            assertTrue(refused.getMessage().contains("drawn up"), refused.getMessage());
        }
        // whichever side is the longer
        assertThrows(IOException.class, () -> read(file(16, 1024, 2, 1, 0, 0, null, null)));
        assertThrows(IOException.class, () -> read(file(1024, 16, 2, 1, 0, 0, null, null)));
        // the largest that are taken: as many texels as a file holds, not drawn up; and textures drawn up to 1024
        assertEquals(RegionLimits.TEXELS, samples(read(full(4096, 1, RegionLimits.TEXELS))));
        assertEquals(1 << 20, read(full(512, 2, 1 << 18)).expand().count);
        assertEquals(1 << 20, samples(read(full(128, 8, 1 << 14))));
    }

    private static long samples(SkinTexels t) {
        return (long) t.count * t.scale * t.scale;
    }

    @Test
    void aFaceOffTheTextureOrWithNoNumbersIsRefused() throws IOException {
        int[] texel = {1, 1, 0, 65535};
        read(file(16, 16, 2, 0.25f, 1, 1, face(0, 0, 16, 16), texel));
        assertThrows(IOException.class, () -> read(file(16, 16, 2, 0.25f, 1, 1, face(0, 0, 30000, 16), texel)));
        assertThrows(IOException.class, () -> read(file(16, 16, 2, 0.25f, 1, 1, face(-1, 0, 16, 16), texel)));
        float[] nan = face(0, 0, 16, 16);
        nan[1] = Float.POSITIVE_INFINITY;
        assertThrows(IOException.class, () -> read(file(16, 16, 2, 0.25f, 1, 1, nan, texel)));
    }

    /** A face at that corner, with those edges, over that much of the texture. */
    private static float[] at(float x, float ea, float eb, float u2, float v2) {
        return new float[]{x, 0, 0, ea, 0, 0, 0, eb, 0, 0, 0, u2, v2};
    }

    /**
     * A gun reaches some tens of units; what composes goes through the space between its samples, cell by cell. Neither
     * a corner nor an edge need be large for a sample to lie far off: a rectangle narrower than the texel on it puts it
     * there.
     */
    @Test
    void aFaceThatReachesFurtherThanAnyGunIsRefused() throws IOException {
        int[] texel = {1, 1, 0, 65535};
        int limit = FaceReach.LIMIT;
        for (float[] bad : new float[][]{at(1 << 30, 1, 1, 16, 16), at(-limit - 1, 1, 1, 16, 16),
                at(0, 4e6f, 1, 16, 16), at(0, 1, -4e6f, 16, 16), at(limit - 1, 100, 1, 4, 16),
                at(0, 1, 1, 1e-6f, 16), at(0, 1, 1, 16, 1e-6f), at(0, 1, 1, Float.MIN_VALUE, 16)}) {
            IOException e = assertThrows(IOException.class, () -> read(file(16, 16, 1, 0.25f, 1, 1, bad, texel)),
                    java.util.Arrays.toString(bad));
            assertTrue(e.getMessage().contains("past " + limit), e.getMessage());
        }
        for (float[] good : new float[][]{at(limit - 1, 1, 1, 16, 16), at(-limit, limit, 1, 16, 16),
                at(0, 1, 1, 1e-3f, 16)}) {
            assertEquals(1, read(file(16, 16, 1, 0.25f, 1, 1, good, texel)).count, java.util.Arrays.toString(good));
        }
        // as a whole, whatever part of it is painted: this one ends in the middle of the gun, where its texel is
        assertThrows(IOException.class, () -> read(file(16, 16, 1, 0.25f, 1, 1, at(limit * 2, -limit * 2, 1, 16, 16),
                new int[]{15, 1, 0, 65535})));
        // nor is a texel larger than that
        assertThrows(IOException.class, () -> read(file(16, 16, 1, 1e9f, 1, 1, face(0, 0, 16, 16), texel)));
    }

    /** A face of no width on the texture has no place for a sample: neither its own nor one borrowed from it. */
    @Test
    void aFaceOfNoWidthOrHeightIsRefused() {
        int[] texel = {3, 3, 0, 65535};
        for (float[] flat : new float[][]{face(0, 0, 0, 16), face(0, 5, 16, 5), face(16, 0, 16, 16), face(0, 0, 0, 0)}) {
            IOException e = assertThrows(IOException.class, () -> read(file(16, 16, 2, 0.25f, 1, 1, flat, texel)));
            assertTrue(e.getMessage().contains("no width or no height"), e.getMessage());
        }
    }

    /** What a sample borrowed from a face takes: the whole of the owner's rectangle is held to the bound too. */
    @Test
    void aSampleBorrowedFromAFaceLiesWithinReachAndOnTheTexture() throws IOException {
        // an owner a hundredth of a pixel wide: a sample snapped to it lies up to a hundred of its lengths off
        for (float length : new float[]{100, 1000}) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeBytes("DSK1");
            out.writeShort(3);
            out.writeShort(16);
            out.writeShort(16);
            out.writeByte(2);
            out.writeByte(0);
            out.writeFloat(0.25f);
            out.writeShort(2);
            out.writeInt(1);
            for (float[] f : new float[][]{face(0, 0, 16, 16), at(0, length, 1, 0.01f, 16)}) {
                for (float v : f) {
                    out.writeFloat(v);
                }
                out.writeByte(0);
            }
            out.writeShort(3);
            out.writeShort(3);
            out.writeShort(0);
            out.writeShort(1);
            out.writeByte(2);
            out.writeByte(255);
            if (length > 500) {
                IOException e = assertThrows(IOException.class, () -> read(bytes.toByteArray()));
                assertTrue(e.getMessage().contains("face 1"), e.getMessage());
                continue;
            }
            SkinTexels.Samples s = read(bytes.toByteArray()).expand();
            for (int k = 0; k < s.count; k++) {
                assertTrue(s.from[k] >= 0 && s.from[k] < 32 * 32, "sample " + k + " from " + s.from[k]);
                assertTrue(Math.abs(s.pos(k, 0)) <= FaceReach.LIMIT, "at " + s.pos(k, 0));
            }
        }
    }

    /** Every region file the default gun packs make reads, as the region export has them (skipped without one). */
    @Test
    void everyRegionOfTheDefaultPacksReads() throws IOException {
        Path root = Path.of(System.getProperty("taczspray.parity.root", "..")).resolve("build/regions-java");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(root.resolve("export.json")),
                "no region export");
        List<Path> bins;
        try (Stream<Path> files = Files.walk(root)) {
            bins = files.filter(f -> f.toString().endsWith(".bin")).toList();
        }
        assertTrue(bins.size() > 400, bins.size() + " files");
        for (Path f : bins) {
            byte[] b = Files.readAllBytes(f);
            try (InputStream in = new ByteArrayInputStream(b)) {
                SkinTexels t = SkinTexels.read(in, b.length);
                assertEquals(t.count, t.standing);
            }
        }
    }
}
