package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Tiling;

import javax.annotation.Nullable;
import java.util.Arrays;

/**
 * Which of a moving texture's texels each of its tiles paints, and the box they lie in, so that when nothing but the
 * tiles moves only theirs are painted again and uploaded, each tile's box on its own, and a tile whose frame has not
 * changed since it was last painted is not painted at all. Everything else on the texture is as the last whole
 * painting left it.
 */
public final class TilingMotion {
    /** For each tile, the prepared samples it paints: shown, and not worn through. */
    private final int[][] texels;
    /** For each tile, {x, y, width, height} of where those lie on the texture; null for one that paints none. */
    private final int[][] boxes;
    /** For each tile, the frame it was last painted at; null before it was. */
    private final int[][] last;

    /**
     * @param p     the texture's prepared samples
     * @param width the texture's width, as drawn up
     */
    public TilingMotion(SkinAlgo.Prepared p, int width) {
        int[] count = new int[Tiling.MAX];
        for (int k = 0; k < p.n; k++) {
            int t = tileOf(p, k);
            if (t >= 0) {
                count[t]++;
            }
        }
        texels = new int[Tiling.MAX][];
        for (int t = 0; t < Tiling.MAX; t++) {
            texels[t] = new int[count[t]];
        }
        int[] filled = new int[Tiling.MAX];
        int[] x0 = new int[Tiling.MAX];
        int[] y0 = new int[Tiling.MAX];
        int[] x1 = new int[Tiling.MAX];
        int[] y1 = new int[Tiling.MAX];
        Arrays.fill(x0, Integer.MAX_VALUE);
        Arrays.fill(y0, Integer.MAX_VALUE);
        Arrays.fill(x1, -1);
        Arrays.fill(y1, -1);
        for (int k = 0; k < p.n; k++) {
            int t = tileOf(p, k);
            if (t < 0) {
                continue;
            }
            texels[t][filled[t]++] = k;
            int x = p.at[k] % width;
            int y = p.at[k] / width;
            x0[t] = Math.min(x0[t], x);
            y0[t] = Math.min(y0[t], y);
            x1[t] = Math.max(x1[t], x);
            y1[t] = Math.max(y1[t], y);
        }
        boxes = new int[Tiling.MAX][];
        for (int t = 0; t < Tiling.MAX; t++) {
            boxes[t] = x1[t] < 0 ? null : new int[]{x0[t], y0[t], x1[t] - x0[t] + 1, y1[t] - y0[t] + 1};
        }
        last = new int[Tiling.MAX][];
    }

    /** Which tile a sample takes (0 for the first), -1 for none or where nothing of it shows. */
    private static int tileOf(SkinAlgo.Prepared p, int k) {
        if (p.tiling == null || p.hidden[k] || p.chipped[k]) {
            return -1;
        }
        int t = (p.tiling[k] & 0xFF) - 1;
        return t < Tiling.MAX ? t : -1;
    }

    /**
     * Whether the texture is to be painted again whole, rather than its tiles alone: something other than its tiles
     * moves, or moved when it was last painted and is owed a painting at rest.
     *
     * @param anim    the finish has effects that move all its paint
     * @param playing one of its time lines plays: the paint glows, a band sweeps it, or it is lit otherwise than at rest
     * @param moved   it was last painted while something other than its tiles moved
     */
    public static boolean whole(boolean anim, boolean playing, boolean moved) {
        return anim || playing || moved;
    }

    /**
     * The tiles to paint again for these frames, those whose frame is not the one they were last painted at, which
     * from now on they count as painted at.
     *
     * @param frames each tile's frame, as {@link TilingFrames#at}; null for one that has none
     * @return the tiles, 0 for the first
     */
    public int[] due(@Nullable TilingFrames.Frame[] frames) {
        if (frames == null) {
            return new int[0];
        }
        int[] out = new int[Math.min(frames.length, Tiling.MAX)];
        int n = 0;
        for (int t = 0; t < out.length; t++) {
            if (frames[t] == null || boxes[t] == null || frames[t].colours() == last[t]) {
                continue;
            }
            last[t] = frames[t].colours();
            out[n++] = t;
        }
        return Arrays.copyOf(out, n);
    }

    /** The texture was painted whole at these frames. */
    public void shown(@Nullable TilingFrames.Frame[] frames) {
        for (int t = 0; t < Tiling.MAX; t++) {
            last[t] = frames == null || t >= frames.length || frames[t] == null ? null : frames[t].colours();
        }
    }

    /** The prepared samples a tile paints (0 for the first): what {@link SkinAlgo#paint} is to paint again. */
    public int[] texels(int tile) {
        return texels[tile];
    }

    /** {x, y, width, height} of where those lie on the texture; null for a tile that paints none. */
    @Nullable
    public int[] box(int tile) {
        return boxes[tile] == null ? null : boxes[tile].clone();
    }
}
