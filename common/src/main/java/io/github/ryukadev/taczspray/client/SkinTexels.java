package io.github.ryukadev.taczspray.client;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

import io.github.ryukadev.taczspray.region.FaceReach;
import io.github.ryukadev.taczspray.region.RegionLimits;
import io.github.ryukadev.taczspray.region.TexelsWriter;
import io.github.ryukadev.taczspray.region.TextureAlpha;

/**
 * The painted texels of one model of one gun region, as {@code tools/skins/skingen.py} writes them ({@code
 * texels_bytes}, as it was; now {@link io.github.ryukadev.taczspray.region.TexelsWriter}), version 3: big-endian {@code "DSK1"}, the version, the texture's width and height, how many times it
 * is drawn up (n), the size of a texel on the model, the face count and the texel count; then each face (a
 * corner, two edges, where it lies on the texture in its texels, its projection axis) and each painted texel (where it
 * is, its face, the face it borrows from when it lies on another, whether it does and whether it is drawn see-through,
 * how exposed it is). {@link #expand} splits each texel into n×n samples placed by its face's geometry, line for line
 * as {@code skinalgo.expand}. Only our own data: the texture itself is the player's.
 */
public final class SkinTexels {
    public final int width;
    public final int height;
    public final int scale;
    public final double texelSize;
    public final int count;
    /**
     * How many of the texels, the first ones, are the gun's as it always stands: the rest were joined on by
     * {@link #with} and are of parts that show only at times. Wear is ranked among the first.
     */
    public final int standing;
    // A gun held once keeps its texels in memory, some ten thousand of them: each number is kept as wide as the file
    // has it, and no wider. The arrays may be longer than what is these texels' ({@link #standingAlone}).
    private final char[] x;
    private final char[] y;
    /** The face each lies on, counted among the faces of what it came with: see {@link #face(int)}. */
    private final char[] face;
    /** The face each borrows from, counted likewise; {@link #NONE} for one that borrows from none. */
    private final char[] owner;
    private final boolean[] shared;
    private final boolean[] hidden;
    private final byte[] exposure;
    private final float[] faces;
    private final byte[] faceAxis;
    /** Which way along its axis each face is turned: the two sides of a part are turned opposite ways. */
    private final boolean[] faceTurned;
    /** How many of the faces, the first ones, came with the standing texels: the joined ones' are counted from there. */
    private final int standingFaces;

    private static final int FACE = FaceReach.FACE;
    /** The owner of a texel without one, in the file as here. */
    private static final char NONE = 65535;

    private SkinTexels(int width, int height, int scale, double texelSize, int faceCount, int standingFaces, int count,
                       int standing) {
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.texelSize = texelSize;
        this.count = count;
        this.standing = standing;
        this.standingFaces = standingFaces;
        x = new char[count];
        y = new char[count];
        face = new char[count];
        owner = new char[count];
        shared = new boolean[count];
        hidden = new boolean[count];
        exposure = new byte[count];
        faces = new float[faceCount * FACE];
        faceAxis = new byte[faceCount];
        faceTurned = new boolean[faceCount];
    }

    /** The first texels of those, in the same arrays. */
    private SkinTexels(SkinTexels all) {
        width = all.width;
        height = all.height;
        scale = all.scale;
        texelSize = all.texelSize;
        count = all.standing;
        standing = all.standing;
        standingFaces = all.standingFaces;
        x = all.x;
        y = all.y;
        face = all.face;
        owner = all.owner;
        shared = all.shared;
        hidden = all.hidden;
        exposure = all.exposure;
        faces = all.faces;
        faceAxis = all.faceAxis;
        faceTurned = all.faceTurned;
    }

    /**
     * The gun's texels as it always stands, without those joined on ({@link #with}): what {@code with} was called on,
     * but in these texels' own arrays, so that keeping both costs no more than keeping these.
     */
    public SkinTexels standingAlone() {
        return standing == count ? this : new SkinTexels(this);
    }

    /** The face a texel lies on. */
    private int face(int k) {
        return k < standing ? face[k] : standingFaces + face[k];
    }

    /** The face a texel borrows from, or -1. */
    private int owner(int k) {
        return owner[k] == NONE ? -1 : k < standing ? owner[k] : standingFaces + owner[k];
    }

    /**
     * What these take in memory, about: each texel's numbers and marks, and the faces. Nothing for those that are only
     * a part of others ({@link #standingAlone}): the others are counted with all of it.
     */
    public long heapBytes() {
        return x.length != count ? 0 : count * 11L + faceAxis.length * (FACE * 4L + 2);
    }

    /** Reads up to the texture's size: the magic and the version, which must be the ones this mod reads. */
    private static DataInputStream opened(InputStream in) throws IOException {
        // read in blocks: the file is read a few bytes at a time, and each read of a file outside a jar goes to the disk
        DataInputStream data = new DataInputStream(new BufferedInputStream(in, 1 << 16));
        byte[] magic = new byte[4];
        data.readFully(magic);
        if (magic[0] != 'D' || magic[1] != 'S' || magic[2] != 'K' || magic[3] != '1') {
            throw new IOException("not a skin texel file");
        }
        int version = data.readUnsignedShort();
        if (version != 3) {
            throw new IOException("skin texel file version " + version + " is not the one this client reads (3)");
        }
        return data;
    }

    /** Only the width and height of the texture a texel file was made for, from its first bytes. */
    public static int[] size(InputStream in) throws IOException {
        DataInputStream data = opened(in);
        return new int[]{data.readUnsignedShort(), data.readUnsignedShort()};
    }

    /** The bytes before the faces: magic, version, width, height, n, a spare byte, texel size, faces, texels. */
    public static final int HEAD = 22;
    /** A face's bytes: thirteen floats and its axis. */
    public static final int FACE_BYTES = FACE * 4 + 1;
    /** A texel's bytes. */
    public static final int TEXEL_BYTES = 10;

    /**
     * What a texel file says of itself before its faces and texels, held to what a file has: nothing is made of it yet.
     *
     * @param faces how many it has
     * @param count how many texels
     */
    public record Head(int width, int height, int scale, double texelSize, int faces, int count) {
        /** The bytes of a file with this head: no more and no fewer. */
        public long bytes() {
            return HEAD + (long) faces * FACE_BYTES + (long) count * TEXEL_BYTES;
        }
    }

    /**
     * The head of a file that is all there, or of its first {@link #HEAD} bytes.
     *
     * @throws IOException for anything that is not one
     */
    public static Head head(byte[] file) throws IOException {
        if (file.length < HEAD) {
            throw new IOException("a texel file cut short");
        }
        return head(opened(new ByteArrayInputStream(file, 0, Math.min(file.length, HEAD))));
    }

    /** The head after the magic and the version: sizes no gun's texture and no region has are not believed. */
    private static Head head(DataInputStream data) throws IOException {
        int width = data.readUnsignedShort();
        int height = data.readUnsignedShort();
        int scale = data.readUnsignedByte();
        data.readUnsignedByte();
        double texelSize = data.readFloat();
        int faceCount = data.readUnsignedShort();
        int count = data.readInt();
        if (width < 1 || height < 1 || width > TextureAlpha.MAX_SIDE || height > TextureAlpha.MAX_SIDE
                || scale < 1 || scale > 8 || count < 0 || count > RegionLimits.TEXELS
                || (long) count > (long) width * height || !FaceReach.fits(texelSize)) {
            throw new IOException("bad texel file header");
        }
        // composing makes the whole texture drawn up, however few the texels: 4096 a side drawn up 8 times would be
        // gigabytes. The generator draws none up past this, so a file that says so is none of its. The texels
        // themselves then come to 2^20 samples drawn up, and to as many as a file holds otherwise
        if (scale > 1 && Math.max(width, height) * scale > TexelsWriter.MAX_SIZE) {
            throw new IOException("a " + width + "x" + height + " texture drawn up " + scale + " times is past "
                    + TexelsWriter.MAX_SIZE + " a side");
        }
        return new Head(width, height, scale, texelSize, faceCount, count);
    }

    /** A texel file from anywhere (a resource pack, the region cache): every number in it is checked before use. */
    public static SkinTexels read(InputStream in) throws IOException {
        return read(in, Long.MAX_VALUE);
    }

    /**
     * @param available how many bytes the file has at most: nothing is made larger than they can fill
     */
    public static SkinTexels read(InputStream in, long available) throws IOException {
        DataInputStream data = opened(in);
        Head head = head(data);
        if (head.bytes() > available) {
            throw new IOException("bad texel file header");
        }
        int width = head.width();
        int height = head.height();
        int faceCount = head.faces();
        int count = head.count();
        SkinTexels t = new SkinTexels(width, height, head.scale(), head.texelSize(), faceCount, faceCount, count,
                count);
        for (int f = 0; f < faceCount; f++) {
            for (int k = 0; k < FACE; k++) {
                float v = data.readFloat();
                if (!Float.isFinite(v)) {
                    throw new IOException("face " + f + " has a number that is none");
                }
                t.faces[f * FACE + k] = v;
            }
            t.faceAxis[f] = data.readByte();
            if (t.faceAxis[f] < 0 || t.faceAxis[f] > 2) {
                throw new IOException("face " + f + " has no axis");
            }
            // where it lies on the texture: on it (a face whose texels are borrowed is looked up there)
            for (int k = 9; k <= 12; k++) {
                double v = t.f(f, k);
                if (v < 0 || v > (k % 2 == 1 ? width : height)) {
                    throw new IOException("face " + f + " lies outside the texture");
                }
            }
            // ea × eb along the axis: every face's corners are listed the same way round, so its sign tells the sides
            int a = t.faceAxis[f];
            int b = (a + 1) % 3;
            int c = (a + 2) % 3;
            t.faceTurned[f] = t.f(f, 3 + b) * t.f(f, 6 + c) - t.f(f, 3 + c) * t.f(f, 6 + b) > 0;
        }
        FaceReach reach = new FaceReach(t.faces);
        for (int k = 0; k < count; k++) {
            t.x[k] = data.readChar();
            t.y[k] = data.readChar();
            t.face[k] = data.readChar();
            t.owner[k] = data.readChar();
            int flags = data.readUnsignedByte();
            t.shared[k] = (flags & 1) != 0;
            t.hidden[k] = (flags & 2) != 0;
            t.exposure[k] = data.readByte();
            if (t.x[k] >= width || t.y[k] >= height || t.face[k] >= faceCount || t.owner(k) >= faceCount) {
                throw new IOException("texel " + k + " is outside the texture or names no face");
            }
            reach.texel(t.face[k], t.x[k], t.y[k]);
            if (t.owner[k] != NONE) {
                reach.owner(t.owner[k]);
            }
        }
        for (int f = 0; f < faceCount; f++) {
            String wrong = reach.wrong(f);
            if (wrong != null) {
                throw new IOException("face " + f + " has " + wrong);
            }
        }
        return t;
    }

    /**
     * These texels with more of the same texture joined on after them: those of parts the gun shows only at times
     * (the longer magazines), which a finish painted by hand paints and a pattern does not. A place on the texture
     * both name stays this one's. The joined texels are not {@link #standing}.
     *
     * @throws IllegalArgumentException when the two are not of one texture drawn up alike, or either has texels joined
     *                                  on already
     */
    public SkinTexels with(SkinTexels more) {
        if (standing != count || more.standing != more.count) {
            throw new IllegalArgumentException("texels are joined on once");
        }
        if (more.width != width || more.height != height || more.scale != scale) {
            throw new IllegalArgumentException("texels of a " + more.width + "x" + more.height + " texture drawn up "
                    + more.scale + " times do not join those of a " + width + "x" + height + " one drawn up " + scale);
        }
        boolean[] taken = new boolean[width * height];
        for (int k = 0; k < count; k++) {
            taken[y[k] * width + x[k]] = true;
        }
        int extra = 0;
        for (int k = 0; k < more.count; k++) {
            if (!taken[more.y[k] * width + more.x[k]]) {
                extra++;
            }
        }
        int own = standingFaces;
        int joined = more.standingFaces;
        SkinTexels t = new SkinTexels(width, height, scale, texelSize, own + joined, own, count + extra, standing);
        System.arraycopy(faces, 0, t.faces, 0, own * FACE);
        System.arraycopy(more.faces, 0, t.faces, own * FACE, joined * FACE);
        System.arraycopy(faceAxis, 0, t.faceAxis, 0, own);
        System.arraycopy(more.faceAxis, 0, t.faceAxis, own, joined);
        System.arraycopy(faceTurned, 0, t.faceTurned, 0, own);
        System.arraycopy(more.faceTurned, 0, t.faceTurned, own, joined);
        System.arraycopy(x, 0, t.x, 0, count);
        System.arraycopy(y, 0, t.y, 0, count);
        System.arraycopy(face, 0, t.face, 0, count);
        System.arraycopy(owner, 0, t.owner, 0, count);
        System.arraycopy(shared, 0, t.shared, 0, count);
        System.arraycopy(hidden, 0, t.hidden, 0, count);
        System.arraycopy(exposure, 0, t.exposure, 0, count);
        int at = count;
        for (int k = 0; k < more.count; k++) {
            if (taken[more.y[k] * width + more.x[k]]) {
                continue;
            }
            t.x[at] = more.x[k];
            t.y[at] = more.y[k];
            t.face[at] = more.face[k];
            t.owner[at] = more.owner[k];
            t.shared[at] = more.shared[k];
            t.hidden[at] = more.hidden[k];
            t.exposure[at] = more.exposure[k];
            at++;
        }
        return t;
    }

    // a face: v1 (0..2), ea (3..5), eb (6..8), u1 v1 u2 v2 on the texture in its texels (9..12)
    private double f(int face, int k) {
        return faces[face * FACE + k];
    }

    private void point(int face, double a, double b, double[] out) {
        for (int k = 0; k < 3; k++) {
            out[k] = f(face, k) + a * f(face, 3 + k) + b * f(face, 6 + k);
        }
    }

    /** Which pixel of the texture a texel is: row by row, {@link #width} to a row. */
    int pixel(int texel) {
        return y[texel] * width + x[texel];
    }

    /** Where the middle of a texel is on the gun, by its own face. */
    double[] place(int texel) {
        int fa = face(texel);
        double[] out = new double[3];
        point(fa, (x[texel] + 0.5 - f(fa, 9)) / (f(fa, 11) - f(fa, 9)),
                (y[texel] + 0.5 - f(fa, 10)) / (f(fa, 12) - f(fa, 10)), out);
        return out;
    }

    /**
     * Where p falls on the owner's fine grid: the centre of that sample on the owner (skinalgo.snap_to_owner).
     * Returns that sample's place on the drawn-up texture.
     */
    private int snapToOwner(int o, double[] p, int n) {
        double d0 = p[0] - f(o, 0);
        double d1 = p[1] - f(o, 1);
        double d2 = p[2] - f(o, 2);
        double la = f(o, 3) * f(o, 3) + f(o, 4) * f(o, 4) + f(o, 5) * f(o, 5);
        double lb = f(o, 6) * f(o, 6) + f(o, 7) * f(o, 7) + f(o, 8) * f(o, 8);
        double a = Math.max(0.0, Math.min(1.0, (d0 * f(o, 3) + d1 * f(o, 4) + d2 * f(o, 5)) / la));
        double b = Math.max(0.0, Math.min(1.0, (d0 * f(o, 6) + d1 * f(o, 7) + d2 * f(o, 8)) / lb));
        double u1 = f(o, 9);
        double v1 = f(o, 10);
        double u2 = f(o, 11);
        double v2 = f(o, 12);
        double u = u1 + a * (u2 - u1);
        double v = v1 + b * (v2 - v1);
        int i = (int) Math.min(Math.max(Math.floor(u * n), Math.floor(Math.min(u1, u2) * n)), Math.ceil(Math.max(u1, u2) * n) - 1);
        int j = (int) Math.min(Math.max(Math.floor(v * n), Math.floor(Math.min(v1, v2) * n)), Math.ceil(Math.max(v1, v2) * n) - 1);
        // a face of no width on the texture's edge would give -1: kept on the texture (a face read is on it)
        i = Math.max(0, Math.min(width * n - 1, i));
        j = Math.max(0, Math.min(height * n - 1, j));
        point(o, ((i + 0.5) / n - u1) / (u2 - u1), ((j + 0.5) / n - v1) / (v2 - v1), p);
        return j * width * n + i;
    }

    /**
     * Each painted texel split into n×n samples (skinalgo.expand): in texel order, rows first within a texel. A sample's
     * place comes from its face's geometry; one that lies on another face borrows the owner's sample there, place and
     * axis both, so a pattern paints faces lying on one another alike.
     */
    public Samples expand() {
        return expand(scale);
    }

    /**
     * The same with each texel split into n×n samples, for a texture drawn up n times rather than {@link #scale}
     * times: a painted picture finer than the gun's own samples is drawn at its own size.
     */
    public Samples expand(int n) {
        if (n < 1 || n > 8) {
            throw new IllegalArgumentException("a texel is split 1 to 8 times, not " + n);
        }
        Samples s = new Samples(count * n * n, width * n, n, standing * n * n);
        double[] p = new double[3];
        int k = 0;
        for (int t = 0; t < count; t++) {
            int fa = face(t);
            int o = owner(t);
            double u1 = f(fa, 9);
            double v1 = f(fa, 10);
            double u2 = f(fa, 11);
            double v2 = f(fa, 12);
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    double sx = x[t] + (i + 0.5) / n;
                    double sy = y[t] + (j + 0.5) / n;
                    point(fa, (sx - u1) / (u2 - u1), (sy - v1) / (v2 - v1), p);
                    int axis = faceAxis[fa];
                    boolean turned = faceTurned[fa];
                    int at = (y[t] * n + j) * width * n + x[t] * n + i;
                    int from = at;
                    if (o >= 0) {
                        from = snapToOwner(o, p, n);
                        axis = faceAxis[o];
                        turned = faceTurned[o];
                    }
                    s.at[k] = at;
                    s.from[k] = from;
                    s.texel[k] = y[t] * width + x[t];
                    s.pos[k * 3] = p[0];
                    s.pos[k * 3 + 1] = p[1];
                    s.pos[k * 3 + 2] = p[2];
                    s.axis[k] = axis;
                    s.turned[k] = turned;
                    s.exposure[k] = exposure[t] & 0xFF;
                    s.shared[k] = shared[t];
                    s.hidden[k] = hidden[t];
                    k++;
                }
            }
        }
        return s;
    }

    /** The samples of one model: where each goes on the drawn-up texture, its texel on the gun's own, its place. */
    public static final class Samples {
        public final int count;
        /** The drawn-up texture's width (the gun's own times n). */
        public final int width;
        public final int scale;
        /** How many of the samples, the first ones, are of the gun as it always stands ({@link SkinTexels#standing}). */
        public final int standing;
        final int[] at;
        /**
         * Its owner's sample on the drawn-up texture when it lies on another face, else its own place. A painted
         * picture is shown as it was painted, each place in its own colour; this only says where to look for the
         * face a hidden sample lies under.
         */
        final int[] from;
        final int[] texel;
        final double[] pos;
        final int[] axis;
        /** Which of the two ways along {@link #axis} its face is turned. */
        final boolean[] turned;
        final int[] exposure;
        final boolean[] shared;
        final boolean[] hidden;

        Samples(int count, int width, int scale, int standing) {
            this.count = count;
            this.width = width;
            this.scale = scale;
            this.standing = standing;
            at = new int[count];
            from = new int[count];
            texel = new int[count];
            pos = new double[count * 3];
            axis = new int[count];
            turned = new boolean[count];
            exposure = new int[count];
            shared = new boolean[count];
            hidden = new boolean[count];
        }

        double pos(int k, int component) {
            return pos[k * 3 + component];
        }
    }
}
