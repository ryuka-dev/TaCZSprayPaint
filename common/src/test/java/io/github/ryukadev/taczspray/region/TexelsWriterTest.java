package io.github.ryukadev.taczspray.region;

import io.github.ryukadev.taczspray.client.SkinTexels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TexelsWriterTest {
    private static final double[] ZERO = {0, 0, 0};

    private static Face face(int index, double z) {
        return Face.of(index, "b" + index, new double[][]{{1, 0, z}, {0, 0, z}, {0, 1, z}, {1, 1, z}}, 0, 0, 2, 2);
    }

    @Test
    void writesWhatTheClientReads() throws IOException {
        Face a = face(0, 0);
        Face b = face(1, 0.5);
        List<PaintRegion.Texel> texels = List.of(
                new PaintRegion.Texel(1, 0, a, null, false, false, ZERO, 0.5),
                new PaintRegion.Texel(0, 1, a, null, false, false, ZERO, 0.0),
                new PaintRegion.Texel(0, 0, b, a, true, true, ZERO, 1.0));
        byte[] bytes = TexelsWriter.write(texels, 16, 8, 1.0, 2.0);
        ByteBuffer in = ByteBuffer.wrap(bytes);
        byte[] magic = new byte[4];
        in.get(magic);
        assertArrayEquals(TexelsWriter.MAGIC, magic);
        assertEquals(3, in.getShort());
        assertEquals(16, in.getShort());
        assertEquals(8, in.getShort());
        assertEquals(4, in.get(), "1.0 halves to 0.25 within the 4% over");
        assertEquals(0, in.get());
        assertEquals(1.0f, in.getFloat());
        assertEquals(2, in.getShort(), "faces");
        assertEquals(3, in.getInt(), "texels");
        // the first texel by row then column is (0, 0) on b, owned by a: b is face 0, a face 1
        float[] want = {0, 0, 0.5f, 1, 0, 0, 0, 1, 0, 0, 0, 4, 4};
        for (float w : want) {
            assertEquals(w, in.getFloat());
        }
        assertEquals(2, in.get(), "b faces along z");
        in.position(in.position() + 53);
        int[][] rows = {{0, 0, 0, 1, 3, 255}, {1, 0, 1, 65535, 0, 128}, {0, 1, 1, 65535, 0, 0}};
        for (int[] r : rows) {
            assertEquals(r[0], in.getShort() & 0xffff);
            assertEquals(r[1], in.getShort() & 0xffff);
            assertEquals(r[2], in.getShort() & 0xffff);
            assertEquals(r[3], in.getShort() & 0xffff);
            assertEquals(r[4], in.get() & 0xff);
            assertEquals(r[5], in.get() & 0xff, "127.5 rounds to the even 128");
        }
        assertEquals(bytes.length, in.position());

        SkinTexels read = SkinTexels.read(new ByteArrayInputStream(bytes));
        assertEquals(16, read.width);
        assertEquals(8, read.height);
        assertEquals(4, read.scale);
        assertEquals(3, read.count);
    }

    @Test
    void facesAreToldApartByIdentity() {
        // the longer magazines' levels each load the model anew: equal faces, listed once per load
        Face a = face(0, 0);
        Face again = face(0, 0);
        byte[] bytes = TexelsWriter.write(List.of(new PaintRegion.Texel(0, 0, a, null, false, false, ZERO, 0),
                new PaintRegion.Texel(1, 0, again, null, false, false, ZERO, 0)), 4, 4, 0.1, 1.0);
        assertEquals(2, ByteBuffer.wrap(bytes, 16, 2).getShort());
    }

    @Test
    void aSecondRegionTakesTheFirstsHeader() {
        byte[] bytes = TexelsWriter.write(List.of(), 4, 4, 0.3f, 8, 1.0);
        ByteBuffer in = ByteBuffer.wrap(bytes, 10, 6);
        assertEquals(8, in.get());
        in.get();
        assertEquals(0.3f, in.getFloat());
    }

    @Test
    void magnification() {
        assertEquals(4, TexelsWriter.magnification(1.0, 16, 16));
        assertEquals(2, TexelsWriter.magnification(1.0, 512, 256), "no larger than 1024 a side");
        assertEquals(1, TexelsWriter.magnification(1.0, 1024, 16));
        assertEquals(1, TexelsWriter.magnification(0.2, 16, 16));
        assertEquals(8, TexelsWriter.magnification(100, 1, 1), "no more than the client reads");
    }

    @Test
    void numbersAsTheGeneratorPackedThem() {
        assertEquals(Float.POSITIVE_INFINITY, TexelsWriter.f32(Double.POSITIVE_INFINITY));
        assertThrows(BadModelException.class, () -> TexelsWriter.f32(1e39));
        assertEquals(0, TexelsWriter.exposure(0.0));
        assertEquals(255, TexelsWriter.exposure(1.0));
        assertThrows(BadModelException.class, () -> TexelsWriter.exposure(Double.NaN));
        assertThrows(BadModelException.class, () -> TexelsWriter.f32(Double.NaN));
        assertEquals(1, TexelsWriter.axis(new double[]{0, -0.9, 0.9}));
        assertEquals(0, TexelsWriter.axis(new double[]{0, 0, 0}));
    }

    @Test
    void whatTheFormatCannotHoldIsRefused() {
        assertThrows(BadModelException.class, () -> TexelsWriter.write(List.of(), 70000, 4, 0.1, 1.0));
        assertThrows(BadModelException.class, () -> TexelsWriter.write(List.of(), 4, 4, 0.3f, 16, 1.0));
    }

    /** A face whose texture rectangle leaves the texture, or is empty, would send the client past its texture. */
    @Test
    void aFaceOffTheTextureIsRefused() {
        Face inside = face(0, 0);   // 0..2 by 0..2, times 2: 0..4
        assertEquals(22 + 53 + 10, TexelsWriter.write(List.of(new PaintRegion.Texel(0, 0, inside, null, false, false,
                ZERO, 0)), 4, 4, 0.1, 2.0).length, "up to the texture's edge is inside");
        for (Face off : new Face[]{
                Face.of(0, "b", new double[][]{{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}}, -1, 0, 2, 2),
                Face.of(0, "b", new double[][]{{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}}, 0, 0, 2, 3),
                Face.of(0, "b", new double[][]{{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}}, 1, 0, 1, 2)}) {
            assertThrows(BadModelException.class, () -> TexelsWriter.write(List.of(new PaintRegion.Texel(0, 0,
                    inside, off, true, true, ZERO, 0)), 4, 4, 0.1, 2.0));
        }
    }
}
