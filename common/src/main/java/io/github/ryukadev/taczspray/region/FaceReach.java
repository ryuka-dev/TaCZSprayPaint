package io.github.ryukadev.taczspray.region;

import javax.annotation.Nullable;

/**
 * How far from its middle a region's model may reach, held to by whoever writes a region and by whoever reads one. The
 * patterns, the wear and what is carried to the low-detail model go by where the painted samples lie on the gun: a
 * place far enough away has them look through more of the model than there is time or memory for, or is past what a
 * whole number counts.
 *
 * <p>A face is a corner, two edges and a rectangle of the texture. Where a sample lies goes by how far along the
 * rectangle it is, so that a rectangle narrow enough puts it anywhere, whatever the corner and the edges are: what is
 * held to the bound is every place a texel of the face takes, too.
 */
public final class FaceReach {
    /**
     * In model units, sixteen to a block. The furthest any painted place of the guns measured lies is about 76, and
     * their longest edge is about 47.
     */
    public static final int LIMIT = 1 << 16;
    /** A face's numbers: corner (3), two edges (3 each), the rectangle's u1 v1 u2 v2 in pixels. */
    public static final int FACE = 13;

    /** {@link #FACE} numbers a face. */
    private final float[] faces;
    /** The rectangle of the texture a face's samples are taken in, whole pixels: x1 y1 x2 y2; {@link #NONE} for none. */
    private final int[] taken;
    private static final int NONE = Integer.MAX_VALUE;

    /** @param faces {@link #FACE} numbers for each face; read when asked, not now */
    public FaceReach(float[] faces) {
        this.faces = faces;
        this.taken = new int[faces.length / FACE * 4];
        for (int f = 0; f < taken.length; f += 4) {
            taken[f] = NONE;
        }
    }

    /** Whether that is the size of a texel on a model that reaches no further. */
    public static boolean fits(double texelSize) {
        return texelSize > 0 && texelSize <= LIMIT;
    }

    /** That texel is painted on the face. */
    public void texel(int face, int x, int y) {
        takes(face, x, y, x + 1, y + 1);
    }

    /** Texels of another face take their places on this one: anywhere within its rectangle. */
    public void owner(int face) {
        int at = face * FACE;
        takes(face, (int) Math.floor(Math.min(faces[at + 9], faces[at + 11])),
                (int) Math.floor(Math.min(faces[at + 10], faces[at + 12])),
                (int) Math.ceil(Math.max(faces[at + 9], faces[at + 11])),
                (int) Math.ceil(Math.max(faces[at + 10], faces[at + 12])));
    }

    private void takes(int face, int x1, int y1, int x2, int y2) {
        int t = face * 4;
        if (taken[t] == NONE) {
            taken[t] = x1;
            taken[t + 1] = y1;
            taken[t + 2] = x2;
            taken[t + 3] = y2;
            return;
        }
        taken[t] = Math.min(taken[t], x1);
        taken[t + 1] = Math.min(taken[t + 1], y1);
        taken[t + 2] = Math.max(taken[t + 2], x2);
        taken[t + 3] = Math.max(taken[t + 3], y2);
    }

    /** What is wrong with a face, or null: asked once every texel is told of. */
    @Nullable
    public String wrong(int face) {
        int at = face * FACE;
        for (int k = 0; k < 9; k++) {
            if (!(Math.abs(faces[at + k]) <= LIMIT)) {
                return "a corner or an edge of " + faces[at + k] + ", past " + LIMIT;
            }
        }
        double u = faces[at + 9];
        double v = faces[at + 10];
        double du = faces[at + 11] - u;
        double dv = faces[at + 12] - v;
        if (!(du != 0 && dv != 0)) {
            return "no width or no height on the texture";
        }
        int t = face * 4;
        if (taken[t] == NONE) {
            return null;
        }
        // each coordinate rises or falls evenly along either side: none is further than at one of the corners
        for (int i = 0; i < 4; i++) {
            double a = (taken[t + (i & 1) * 2] - u) / du;
            double b = (taken[t + 1 + (i & 2)] - v) / dv;
            for (int k = 0; k < 3; k++) {
                double place = faces[at + k] + a * faces[at + 3 + k] + b * faces[at + 6 + k];
                if (!(Math.abs(place) <= LIMIT)) {
                    return "a painted place at " + place + ", past " + LIMIT;
                }
            }
        }
        return null;
    }
}
