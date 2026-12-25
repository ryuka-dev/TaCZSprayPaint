package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * For checks: whether a region's texels are where the game draws them. The region is worked out from the model's file;
 * here each of its texels is looked for on the faces of the model as TaCZ has loaded it, and must lie on one at the
 * place on the gun the region has it at. A texture laid out other than TaCZ lays it out (a row off, by another measure,
 * a cube's sides changed over) puts it elsewhere, and so does a bone placed wrongly.
 */
public final class DrawnFaces {
    /** How far apart the two places may be, in sixteenths of a block: what single precision comes to. */
    private static final double CLOSE = 0.02;

    /**
     * One face as it is drawn.
     *
     * @param bone the bone it moves with
     * @param at   its four corners as the gun stands, x y z each, in sixteenths of a block
     * @param uv   where each is on the texture, from 0 to 1 across and down
     */
    public record Quad(String bone, double[] at, double[] uv) {
        public Quad {
            if (at.length != 12 || uv.length != 8) {
                throw new IllegalArgumentException("a face has four corners");
            }
        }
    }

    /** Of the texels one bone's faces show, how many the region paints. */
    public record Share(int painted, int of) {
        public double part() {
            return of == 0 ? 0 : painted / (double) of;
        }
    }

    /**
     * @param astray how many of the region's texels are on no face at the place it has them
     * @param first  one of those, told; null when there is none
     * @param bones  what is painted of each bone that shows any of the texture
     */
    public record Found(int astray, @Nullable String first, Map<String, Share> bones) {
    }

    private DrawnFaces() {
    }

    public static Found compare(SkinTexels region, List<Quad> faces) {
        int w = region.width;
        int h = region.height;
        int[] texel = new int[w * h];
        Arrays.fill(texel, -1);
        double[][] place = new double[region.count][];
        for (int k = 0; k < region.count; k++) {
            texel[region.pixel(k)] = k;
            place[k] = region.place(k);
        }
        boolean[] found = new boolean[region.count];
        Map<String, int[]> bones = new TreeMap<>();
        for (Quad q : faces) {
            // corner 1 with the edges to its neighbours, 0 and 2: every place of the face, and of the texture, from these
            double u = q.uv[2] * w;
            double v = q.uv[3] * h;
            double au = q.uv[0] * w - u;
            double av = q.uv[1] * h - v;
            double bu = q.uv[4] * w - u;
            double bv = q.uv[5] * h - v;
            double det = au * bv - av * bu;
            if (!(Math.abs(det) > 1e-9)) {
                continue;   // no width on the texture
            }
            double loU = Math.min(u, Math.min(u + au, u + bu));
            double hiU = Math.max(u, Math.max(u + au, u + bu));
            double loV = Math.min(v, Math.min(v + av, v + bv));
            double hiV = Math.max(v, Math.max(v + av, v + bv));
            int[] share = bones.computeIfAbsent(q.bone, b -> new int[2]);
            // a texel at the face's edge is painted though its middle is past it
            for (int y = Math.max(0, (int) Math.floor(loV - 1)); y < Math.min(h, hiV + 1); y++) {
                for (int x = Math.max(0, (int) Math.floor(loU - 1)); x < Math.min(w, hiU + 1); x++) {
                    double du = x + 0.5 - u;
                    double dv = y + 0.5 - v;
                    int k = texel[y * w + x];
                    if (x + 0.5 >= loU && x + 0.5 < hiU && y + 0.5 >= loV && y + 0.5 < hiV) {
                        share[1]++;
                        share[0] += k >= 0 ? 1 : 0;
                    }
                    if (k < 0 || found[k]) {
                        continue;
                    }
                    double a = (du * bv - dv * bu) / det;
                    double b = (au * dv - av * du) / det;
                    double far = 0;
                    for (int i = 0; i < 3; i++) {
                        double p = q.at[3 + i] + a * (q.at[i] - q.at[3 + i]) + b * (q.at[6 + i] - q.at[3 + i]);
                        far = Math.max(far, Math.abs(p - place[k][i]));
                    }
                    found[k] = far < CLOSE;
                }
            }
        }
        int astray = 0;
        String first = null;
        for (int k = 0; k < found.length; k++) {
            if (!found[k]) {
                astray++;
                if (first == null) {
                    first = "texel " + region.pixel(k) % w + ", " + region.pixel(k) / w + " at " + Arrays.toString(place[k]);
                }
            }
        }
        Map<String, Share> shares = new TreeMap<>();
        bones.forEach((bone, n) -> {
            if (n[1] > 0) {
                shares.put(bone, new Share(n[0], n[1]));
            }
        });
        return new Found(astray, first, shares);
    }

    /**
     * Of each colour in a texture, how much of it is no longer that colour in the one composed from it, which may be
     * drawn up; what is clear is left out. A gun with a colour of its own for each part tells so which parts changed.
     *
     * @param before the gun's own texture: its width, its height, then its pixels by row
     * @param after  the composed one, alike
     */
    public static Map<Integer, Share> changed(int[] before, int[] after) {
        int w = before[0];
        int n = after[0] / w;
        if (n < 1 || after[0] != w * n || after[1] != before[1] * n) {
            throw new IllegalArgumentException("a texture of " + after[0] + "x" + after[1] + " is not one of " + w + "x"
                    + before[1] + " drawn up");
        }
        Map<Integer, int[]> count = new TreeMap<>();
        for (int i = 0; i < w * before[1]; i++) {
            int colour = before[2 + i];
            if (colour >>> 24 == 0) {
                continue;
            }
            boolean other = false;
            for (int s = 0; s < n * n && !other; s++) {
                other = after[2 + (i / w * n + s / n) * w * n + i % w * n + s % n] != colour;
            }
            int[] c = count.computeIfAbsent(colour, k -> new int[2]);
            c[0] += other ? 1 : 0;
            c[1]++;
        }
        Map<Integer, Share> out = new TreeMap<>();
        count.forEach((colour, c) -> out.put(colour, new Share(c[0], c[1])));
        return out;
    }
}
