package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.util.Arrays;

/**
 * How far a gun's model reaches as an item frame shows it, in blocks.
 *
 * @param seen how far it reaches as it is seen on a stage; null when that was not asked
 */
public record GunExtent(float minX, float maxX, float minY, float maxY, float minZ, float maxZ, @Nullable Seen seen) {
    /** How far a gun on a stage reaches from its middle as it is seen there, wherever in its swing it is. */
    public record Seen(float minX, float maxX, float minY, float maxY) {
        public float width() {
            return maxX - minX;
        }

        public float height() {
            return maxY - minY;
        }
    }

    public float width() {
        return maxX - minX;
    }

    public float height() {
        return maxY - minY;
    }

    /**
     * The corners of the faces a model draws, four to a face, in order. Taken in on the thread that draws; what they
     * come to may be worked out on another, once they are all here.
     *
     * <p>Some models also draw helper faces nobody sees (a transparent sheet above the gun, a point at the muzzle); they
     * lie apart from the gun. So on each axis, the faces' spans are joined where they overlap or nearly touch, and the
     * extent is that of the group with the most faces.
     */
    public static final class Corners {
        /** Spans closer than this share of the whole extent count as touching. */
        private static final float TOUCH = 0.01f;
        private static final int FACE = 12;

        private float[] at = new float[FACE * 1024];
        private int size;

        public void add(float x, float y, float z) {
            if (size + 3 > at.length) {
                at = Arrays.copyOf(at, at.length * 2);
            }
            at[size++] = x;
            at[size++] = y;
            at[size++] = z;
        }

        public int count() {
            return size / 3;
        }

        /** Null for a model of no size: without faces, or with none that is more than a line. */
        @Nullable
        public GunExtent extent() {
            return extent(0);
        }

        /**
         * The same with how it is seen on a stage.
         *
         * @param tip   how far it is tipped towards the player there, in degrees
         * @param turns how far it is turned about its height, in degrees, in each of the poses that are to fit; none for
         *              a gun that goes on no stage
         */
        @Nullable
        public GunExtent extent(float tip, float... turns) {
            int faces = size / FACE;
            if (faces == 0) {
                return null;
            }
            float[] x = run(faces, 0);
            float[] y = run(faces, 1);
            float[] z = run(faces, 2);
            return x[1] > x[0] && y[1] > y[0] ? new GunExtent(x[0], x[1], y[0], y[1], z[0], z[1],
                    turns.length == 0 ? null : seen(faces, x, y, z, tip, turns)) : null;
        }

        /** Of the corners within these spans, turned about their middle. */
        @Nullable
        private Seen seen(int faces, float[] x, float[] y, float[] z, float tip, float[] turns) {
            float midX = (x[0] + x[1]) / 2;
            float midY = (y[0] + y[1]) / 2;
            float midZ = (z[0] + z[1]) / 2;
            float tipCos = (float) Math.cos(Math.toRadians(tip));
            float tipSin = (float) Math.sin(Math.toRadians(tip));
            float minX = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            for (float turn : turns) {
                float cos = (float) Math.cos(Math.toRadians(turn));
                float sin = (float) Math.sin(Math.toRadians(turn));
                for (int i = 0; i < faces * FACE; i += 3) {
                    float px = at[i];
                    float py = at[i + 1];
                    float pz = at[i + 2];
                    if (px < x[0] || px > x[1] || py < y[0] || py > y[1] || pz < z[0] || pz > z[1]) {
                        continue;
                    }
                    px -= midX;
                    pz -= midZ;
                    float across = px * cos + pz * sin;
                    float up = (py - midY) * tipCos - (pz * cos - px * sin) * tipSin;
                    minX = Math.min(minX, across);
                    maxX = Math.max(maxX, across);
                    minY = Math.min(minY, up);
                    maxY = Math.max(maxY, up);
                }
            }
            return maxX > minX && maxY > minY ? new Seen(minX, maxX, minY, maxY) : null;
        }

        /** On one axis: the joined spans with the most faces. */
        private float[] run(int faces, int axis) {
            float[] least = new float[faces];
            float[] most = new float[faces];
            // of each where it begins, as a whole number that sorts as the fraction does, and which face it is
            long[] spans = new long[faces];
            float lo = Float.MAX_VALUE;
            float hi = -Float.MAX_VALUE;
            for (int i = 0; i < faces; i++) {
                int from = i * FACE + axis;
                least[i] = Math.min(Math.min(at[from], at[from + 3]), Math.min(at[from + 6], at[from + 9]));
                most[i] = Math.max(Math.max(at[from], at[from + 3]), Math.max(at[from + 6], at[from + 9]));
                int bits = Float.floatToIntBits(least[i]);
                spans[i] = (long) (bits ^ bits >> 31 & Integer.MAX_VALUE) << 32 | i;
                lo = Math.min(lo, least[i]);
                hi = Math.max(hi, most[i]);
            }
            Arrays.sort(spans);
            float touch = Math.max(1e-4f, (hi - lo) * TOUCH);
            float[] best = null;
            int bestCount = 0;
            float[] now = null;
            int nowCount = 0;
            for (long span : spans) {
                int f = (int) span;
                if (now != null && least[f] <= now[1] + touch) {
                    now[1] = Math.max(now[1], most[f]);
                    nowCount++;
                } else {
                    now = new float[]{least[f], most[f]};
                    nowCount = 1;
                }
                if (nowCount > bestCount) {
                    best = now;
                    bestCount = nowCount;
                }
            }
            return best;
        }
    }
}
