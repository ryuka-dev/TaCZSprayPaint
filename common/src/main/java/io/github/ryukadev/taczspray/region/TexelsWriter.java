package io.github.ryukadev.taczspray.region;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A region's painted texels in the form the client reads ({@code SkinTexels}), byte for byte as the generator wrote
 * them ({@code skingen.pack} and {@code texels_bytes}), version 3, big-endian:
 * <pre>
 * "DSK1", u16 3, u16 texture width, u16 texture height, u8 magnification n, u8 0, f32 texel size on the model,
 * u16 face count, u32 texel count;
 * per face 53 bytes: f32 x3 corner v1, f32 x3 edge ea, f32 x3 edge eb, f32 u1 v1 u2 v2 (texture pixels), u8 axis;
 * per texel 10 bytes: u16 x, u16 y, u16 face, u16 owner (65535 for none), u8 flags (1 shared, 2 hidden), u8 exposure.
 * </pre>
 * Only the faces the texels use are listed, in the order the texels (by row, then column) first name them, each texel
 * its face before its owner; faces are told apart by identity, as the generator's {@code id()} did.
 */
public final class TexelsWriter {
    public static final byte[] MAGIC = "DSK1".getBytes(StandardCharsets.US_ASCII);
    public static final int FORMAT = 3;
    /** The target size of one sample on the model: the texture is magnified until a sample is no larger. */
    static final double SAMPLE_SIZE = 0.25;
    /** No magnified texture past this on a side. */
    static final int MAX_SIZE = 1024;
    /**
     * The most the client takes ({@code SkinTexels.read}). The generator knew no such bound: a texture under 128 on a
     * side could be magnified 16 times or more, into a file no client reads. No default gun pack's region comes near
     * (4 at most), so this changes none of the shipped files.
     */
    static final int MAX_N = 8;
    private static final int NONE = 65535;

    private TexelsWriter() {
    }

    /**
     * How many times the texture is magnified for a region whose texel is this large on the model: doubled while a
     * sample would be more than 4% past {@link #SAMPLE_SIZE}, the result stays within {@link #MAX_SIZE} and n within
     * {@link #MAX_N}.
     */
    public static int magnification(double texelSize, int width, int height) {
        int n = 1;
        while (texelSize / n > SAMPLE_SIZE * 1.04 && (long) Math.max(width, height) * n * 2 <= MAX_SIZE
                && n * 2 <= MAX_N) {
            n *= 2;
        }
        return n;
    }

    /**
     * A region's texels, the magnification taken from its texel size.
     *
     * @param scale the texture's pixels per model texture unit
     * @throws BadModelException for what the format cannot hold
     */
    public static byte[] write(List<PaintRegion.Texel> texels, int width, int height, double texelSize, double scale) {
        return write(texels, width, height, f32(texelSize), magnification(texelSize, width, height), scale);
    }

    /**
     * Texels with the header of another region (the longer magazines', which the client joins to the whole gun's and so
     * must be as fine): its magnification and its texel size as written.
     */
    public static byte[] write(List<PaintRegion.Texel> texels, int width, int height, float texelSize, int n,
                               double scale) {
        List<PaintRegion.Texel> sorted = new ArrayList<>(texels);
        sorted.sort(Comparator.comparingInt(PaintRegion.Texel::y).thenComparingInt(PaintRegion.Texel::x));
        Map<Face, Integer> index = new IdentityHashMap<>();
        List<Face> faces = new ArrayList<>();
        int[][] rows = new int[sorted.size()][];
        for (int i = 0; i < sorted.size(); i++) {
            PaintRegion.Texel t = sorted.get(i);
            int face = id(t.face(), index, faces);
            int owner = t.owner() != null ? id(t.owner(), index, faces) : -1;
            rows[i] = new int[]{face, owner};
        }
        if (faces.size() > 65535) {
            throw new BadModelException(faces.size() + " faces: the format holds 65535");
        }
        if (width > 65535 || height > 65535 || n < 1 || n > MAX_N) {
            throw new BadModelException("a " + width + " by " + height + " texture at " + n
                    + " times does not fit the format");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(22 + faces.size() * 53 + sorted.size() * 10);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.write(MAGIC);
            out.writeShort(FORMAT);
            out.writeShort(width);
            out.writeShort(height);
            out.writeByte(n);
            out.writeByte(0);
            out.writeFloat(texelSize);
            out.writeShort(faces.size());
            out.writeInt(sorted.size());
            for (Face f : faces) {
                checkRect(f, scale, width, height);
                for (double[] vec : new double[][]{f.v()[1], f.ea(), f.eb()}) {
                    for (double c : vec) {
                        out.writeFloat(f32(c));
                    }
                }
                out.writeFloat(f32(f.u1() * scale));
                out.writeFloat(f32(f.v1() * scale));
                out.writeFloat(f32(f.u2() * scale));
                out.writeFloat(f32(f.v2() * scale));
                out.writeByte(axis(f.n()));
            }
            for (int i = 0; i < sorted.size(); i++) {
                PaintRegion.Texel t = sorted.get(i);
                if (t.x() < 0 || t.x() > 65535 || t.y() < 0 || t.y() > 65535) {
                    throw new BadModelException("a texel at " + t.x() + ", " + t.y() + " does not fit the format");
                }
                out.writeShort(t.x());
                out.writeShort(t.y());
                out.writeShort(rows[i][0]);
                out.writeShort(rows[i][1] < 0 ? NONE : rows[i][1]);
                out.writeByte((t.shared() ? 1 : 0) | (t.hidden() ? 2 : 0));
                out.writeByte(exposure(t.exposure()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static int id(Face f, Map<Face, Integer> index, List<Face> faces) {
        Integer i = index.get(f);
        if (i == null) {
            i = faces.size();
            index.put(f, i);
            faces.add(f);
        }
        return i;
    }

    /**
     * A face's texture rectangle, as written, inside the texture and not empty either way: the client finds an owner's
     * texel within it ({@code SkinTexels.snapToOwner}) and would index past the texture otherwise. Every face of the
     * shipped files is so (448854 of them); a third party's model may not be.
     */
    private static void checkRect(Face f, double scale, int width, int height) {
        float u1 = f32(f.u1() * scale);
        float v1 = f32(f.v1() * scale);
        float u2 = f32(f.u2() * scale);
        float v2 = f32(f.v2() * scale);
        if (!(Math.min(u1, u2) >= 0 && Math.max(u1, u2) <= width && Math.min(v1, v2) >= 0
                && Math.max(v1, v2) <= height && u1 != u2 && v1 != v2)) {
            throw new BadModelException(f.bone() + " has a face whose texture rectangle is not inside the "
                    + width + " by " + height + " texture");
        }
    }

    /**
     * A number as a 32-bit float, rounded to nearest as the generator's {@code struct.pack(">f")} did, which refuses a
     * finite number too large for one. NaN is refused too: the generator kept its sign, Java's {@code writeFloat}
     * does not (no shipped file has one).
     */
    static float f32(double v) {
        float f = (float) v;
        if ((Float.isInfinite(f) && !Double.isInfinite(v)) || Double.isNaN(v)) {
            throw new BadModelException("a number the format cannot hold: " + v);
        }
        return f;
    }

    /** {@code int(round(255 * e))}: to the nearest, halves to even. */
    static int exposure(double e) {
        double r = Math.rint(255 * e);
        if (!(r >= 0 && r <= 255)) {
            throw new BadModelException("an exposure outside 0..1: " + e);
        }
        return (int) r;
    }

    /** {@code argmax(abs(n))}: the first of the largest (the first NaN, as numpy has it). */
    static int axis(double[] n) {
        int best = 0;
        double m = Math.abs(n[0]);
        for (int k = 1; k < 3 && !Double.isNaN(m); k++) {
            double a = Math.abs(n[k]);
            if (Double.isNaN(a) || a > m) {
                best = k;
                m = a;
            }
        }
        return best;
    }
}
