package io.github.ryukadev.taczspray.region;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A region's painted texels in the form the client reads ({@code SkinTexels}), byte for byte as the generator wrote
 * them (the Python generator's {@code skingen.pack} and {@code texels_bytes}, as it was), version 3, big-endian:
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
    /** No magnified texture past this on a side; one larger is not magnified. The client takes no other. */
    public static final int MAX_SIZE = 1024;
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
        return write(texels, width, height, texelSize, scale, RegionWork.unpaused());
    }

    /** {@link #write(List, int, int, double, double)}, counted as work. */
    public static byte[] write(List<PaintRegion.Texel> texels, int width, int height, double texelSize, double scale,
                               RegionWork work) {
        return write(texels, width, height, f32(texelSize), magnification(texelSize, width, height), scale, work);
    }

    /**
     * Texels with the header of another region (the longer magazines', which the client joins to the whole gun's and so
     * must be as fine): its magnification and its texel size as written.
     */
    public static byte[] write(List<PaintRegion.Texel> texels, int width, int height, float texelSize, int n,
                               double scale) {
        return write(texels, width, height, texelSize, n, scale, RegionWork.unpaused());
    }

    /** {@link #write(List, int, int, float, int, double)}, counted as work. */
    public static byte[] write(List<PaintRegion.Texel> texels, int width, int height, float texelSize, int n,
                               double scale, RegionWork work) {
        work.expect(RegionWork.Kind.TEXEL, texels.size());
        List<PaintRegion.Texel> sorted = byRow(texels, height, work);
        Map<Face, Integer> index = new IdentityHashMap<>();
        List<Face> faces = new ArrayList<>();
        // each texel's face and owner (-1 for none), two to a texel
        int[] rows = new int[2 * sorted.size()];
        for (int i = 0; i < sorted.size(); i++) {
            work.add(RegionWork.Kind.PASS, 1);
            PaintRegion.Texel t = sorted.get(i);
            rows[2 * i] = id(t.face(), index, faces);
            rows[2 * i + 1] = t.owner() != null ? id(t.owner(), index, faces) : -1;
        }
        if (faces.size() > 65535) {
            throw new BadModelException(faces.size() + " faces: the format holds 65535");
        }
        if (width > 65535 || height > 65535 || n < 1 || n > MAX_N) {
            throw new BadModelException("a " + width + " by " + height + " texture at " + n
                    + " times does not fit the format");
        }
        if (!FaceReach.fits(texelSize)) {
            throw new BadModelException("a texel of it is " + texelSize + " on the model");
        }
        // big-endian, as DataOutputStream writes; written in place, so the file is in memory once
        ByteBuffer out = ByteBuffer.wrap(new byte[Math.addExact(22 + faces.size() * 53,
                Math.multiplyExact(sorted.size(), 10))]);
        out.put(MAGIC);
        out.putShort((short) FORMAT);
        out.putShort((short) width);
        out.putShort((short) height);
        out.put((byte) n);
        out.put((byte) 0);
        out.putFloat(texelSize);
        out.putShort((short) faces.size());
        out.putInt(sorted.size());
        work.add(RegionWork.Kind.PASS, faces.size());
        float[] written = new float[faces.size() * FaceReach.FACE];
        int at = 0;
        for (Face f : faces) {
            checkRect(f, scale, width, height);
            for (double[] vec : new double[][]{f.v()[1], f.ea(), f.eb()}) {
                for (double c : vec) {
                    written[at++] = f32(c);
                }
            }
            for (double c : new double[]{f.u1() * scale, f.v1() * scale, f.u2() * scale, f.v2() * scale}) {
                written[at++] = f32(c);
            }
            for (int k = at - FaceReach.FACE; k < at; k++) {
                out.putFloat(written[k]);
            }
            out.put((byte) axis(f.n()));
        }
        FaceReach reach = new FaceReach(written);
        for (int i = 0; i < sorted.size(); i++) {
            work.add(RegionWork.Kind.PASS, 1);
            PaintRegion.Texel t = sorted.get(i);
            if (t.x() < 0 || t.x() > 65535 || t.y() < 0 || t.y() > 65535) {
                throw new BadModelException("a texel at " + t.x() + ", " + t.y() + " does not fit the format");
            }
            out.putShort((short) t.x());
            out.putShort((short) t.y());
            out.putShort((short) rows[2 * i]);
            out.putShort((short) (rows[2 * i + 1] < 0 ? NONE : rows[2 * i + 1]));
            out.put((byte) ((t.shared() ? 1 : 0) | (t.hidden() ? 2 : 0)));
            out.put((byte) exposure(t.exposure()));
            reach.texel(rows[2 * i], t.x(), t.y());
            if (rows[2 * i + 1] >= 0) {
                reach.owner(rows[2 * i + 1]);
            }
        }
        for (int i = 0; i < faces.size(); i++) {
            String wrong = reach.wrong(i);
            if (wrong != null) {
                throw new BadModelException(faces.get(i).bone() + " has a face with " + wrong);
            }
        }
        return out.array();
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
    /**
     * The texels by row, then by column. No two are at one place (a region marks each texel once), so this is the
     * order any sort by row and column gives: grouped into rows first, each row sorted on its own, a row's worth of
     * work counted at a time.
     */
    private static List<PaintRegion.Texel> byRow(List<PaintRegion.Texel> texels, int height, RegionWork work) {
        int[] start = new int[height + 1];
        for (PaintRegion.Texel t : texels) {
            work.add(RegionWork.Kind.PASS, 1);
            if (t.y() < 0 || t.y() >= height) {
                throw new IllegalArgumentException("a texel at row " + t.y() + " of a texture " + height + " high");
            }
            start[t.y() + 1]++;
        }
        for (int y = 0; y < height; y++) {
            start[y + 1] += start[y];
        }
        PaintRegion.Texel[] out = new PaintRegion.Texel[texels.size()];
        int[] next = Arrays.copyOf(start, height);
        for (PaintRegion.Texel t : texels) {
            work.add(RegionWork.Kind.PASS, 1);
            out[next[t.y()]++] = t;
        }
        Comparator<PaintRegion.Texel> byColumn = Comparator.comparingInt(PaintRegion.Texel::x);
        for (int y = 0; y < height; y++) {
            int n = start[y + 1] - start[y];
            if (n > 1) {
                Arrays.sort(out, start[y], start[y + 1], byColumn);
            }
            work.add(RegionWork.Kind.TEXEL, n);
        }
        return Arrays.asList(out);
    }
}
