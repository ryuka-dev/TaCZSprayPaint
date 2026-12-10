package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Picture;

import javax.annotation.Nullable;

/**
 * A composed gun texture as the two layers it is drawn in when part of its finish is see-through: a solid one, drawn
 * as the gun always is, and a glass one, drawn over it afterwards and blended.
 *
 * <p>How see-through a texel is, is one number, 0 to 255: {@link #SOLID} is drawn as ever, {@link #GONE} is not drawn
 * at all, and between them it is glass, drawn the less opaque the higher the number. A part hidden is glass at its
 * end. The number says how the finish looks: where the paint has come off a worn gun, the gun's own surface shows,
 * solid.
 *
 * <p>Pure: colours are packed ARGB, as everywhere in this package.
 */
public final class Layers {
    /** Drawn as the gun always is. */
    public static final int SOLID = Picture.SOLID;
    /** Not drawn at all. */
    public static final int GONE = Picture.GONE;
    /**
     * The least alpha glass is drawn with. The game's shaders drop whatever is under a tenth opaque, so thinner
     * glass than this would not show: it counts as gone ({@link Picture#THINNEST}).
     */
    public static final int LEAST_ALPHA = 255 - Picture.THINNEST;

    private Layers() {
    }

    /**
     * Whether a gun's glass is composed as solid paint instead ({@link #withoutGlass}): on the far model, which is
     * always solid; once drawing a gun's glass has failed, so that it is no hole; and under a shader pack when the
     * player has turned see-through glass off there.
     *
     * @param far            the texture is the far model's
     * @param shaderPack     a shader pack draws the game now
     * @param seeThrough     the player's setting: glass under a shader pack is drawn as without one
     * @param failed         drawing a gun's glass has failed since the game started
     */
    public static boolean asPaint(boolean far, boolean shaderPack, boolean seeThrough, boolean failed) {
        return !far && (failed || shaderPack && !seeThrough);
    }

    /** The alpha a texel has on the glass layer: 0 when it is not glass, or glass too thin to show. */
    public static int glassAlpha(int ownAlpha, int see) {
        if (see == SOLID || see >= GONE) {
            return 0;
        }
        int alpha = (ownAlpha * (255 - see) + 127) / 255;
        return alpha < LEAST_ALPHA ? 0 : alpha;
    }

    /** A texel on the solid layer: itself where it is solid, see-through (and so left out by the game) elsewhere. */
    public static int solidAt(int argb, int see) {
        return see == SOLID ? argb : argb & 0x00FFFFFF;
    }

    /** A texel on the glass layer: its colour at the alpha its glass has, nothing where it is solid or gone. */
    public static int glassAt(int argb, int see) {
        int alpha = glassAlpha(argb >>> 24, see);
        return alpha == 0 ? 0 : alpha << 24 | (argb & 0x00FFFFFF);
    }

    /**
     * The solid layer of a composed texture.
     *
     * @param see how see-through each texel is, a byte each; null when all of it is solid
     * @return {@code composed} itself when nothing is see-through, else a new texture
     */
    public static int[] solid(int[] composed, @Nullable byte[] see) {
        if (see == null) {
            return composed;
        }
        check(composed, see);
        int[] out = new int[composed.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = solidAt(composed[i], see[i] & 0xFF);
        }
        return out;
    }

    /**
     * The glass layer of a composed texture, or null when no texel of it is glass that shows (a finish that only
     * hides parts has none).
     */
    @Nullable
    public static int[] glass(int[] composed, @Nullable byte[] see) {
        if (see == null) {
            return null;
        }
        check(composed, see);
        int[] out = null;
        for (int i = 0; i < composed.length; i++) {
            int c = glassAt(composed[i], see[i] & 0xFF);
            if (c != 0) {
                if (out == null) {
                    out = new int[composed.length];
                }
                out[i] = c;
            }
        }
        return out;
    }

    private static void check(int[] composed, byte[] see) {
        if (see.length != composed.length) {
            throw new IllegalArgumentException("how see-through a texture is must be said for each of its texels");
        }
    }

    /**
     * How see-through each texel of a texture is, from what a painter marked: the marks drawn up to the texture's
     * size, and solid again wherever the paint has come off, since what shows there is the gun. A face that lies
     * under another in the same plane is not drawn where the one over it is see-through: it would show through the
     * glass as a solid sheet right behind it.
     *
     * @param t          the gun's samples, split as finely as the texture is drawn up
     * @param p          the painted samples of this gun, worn as it is
     * @param marks      a byte for each pixel of the marks, {@code marksWidth} wide, the texture's size or a whole
     *                   number of times smaller
     * @param width      the texture's width, drawn up
     * @param height     its height
     * @return a byte for each texel, or null when none is see-through
     */
    @Nullable
    public static byte[] see(SkinTexels.Samples t, SkinAlgo.Prepared p, byte[] marks, int marksWidth, int width,
                             int height) {
        if (marksWidth < 1 || width % marksWidth != 0 || marks.length % marksWidth != 0
                || (long) marks.length / marksWidth * (width / marksWidth) != height) {
            throw new IllegalArgumentException("marks " + marksWidth + " wide do not fit a texture " + width + "x"
                    + height);
        }
        int step = width / marksWidth;
        byte[] see = new byte[width * height];
        boolean any = false;
        for (int y = 0; y < height; y++) {
            int row = (y / step) * marksWidth;
            for (int x = 0; x < width; x++) {
                byte mark = marks[row + x / step];
                see[y * width + x] = mark;
                any |= mark != 0;
            }
        }
        if (!any) {
            return null;
        }
        // by the marks as they were made, before any of them is changed here
        java.util.BitSet under = new java.util.BitSet();
        for (int k = 0; k < t.count; k++) {
            if (t.hidden[k] && t.from[k] != t.at[k] && see[t.from[k]] != SOLID) {
                under.set(t.at[k]);
            }
        }
        solidWhereChipped(p, see);
        for (int at = under.nextSetBit(0); at >= 0; at = under.nextSetBit(at + 1)) {
            see[at] = (byte) GONE;
        }
        return see;
    }

    /** Glass drawn as the paint it is of, solid ({@link #asPaint}). What is gone stays gone. */
    @Nullable
    public static byte[] withoutGlass(@Nullable byte[] see) {
        if (see == null) {
            return null;
        }
        byte[] out = null;
        for (int i = 0; i < see.length; i++) {
            if ((see[i] & 0xFF) == GONE) {
                if (out == null) {
                    out = new byte[see.length];
                }
                out[i] = (byte) GONE;
            }
        }
        return out;
    }

    /**
     * How see-through each texel of a texture is under a pattern whose paint is glass all over: every painted texel
     * that still has its paint.
     *
     * @param glass how see-through the paint is, 1 to 254
     * @return a byte for each texel, or null when nothing is painted
     */
    @Nullable
    public static byte[] see(SkinAlgo.Prepared p, int glass, int width, int height) {
        if (glass <= SOLID || glass >= GONE) {
            throw new IllegalArgumentException("a pattern's glass is 1 to 254, not " + glass);
        }
        byte[] see = new byte[width * height];
        boolean any = false;
        for (int k = 0; k < p.n; k++) {
            if (!p.chipped[k] && !p.hidden[k]) {
                see[p.at[k]] = (byte) glass;
                any = true;
            }
        }
        return any ? see : null;
    }

    /** Where the paint is off, the gun shows, and the gun is solid. What is gone stays gone: it has no paint to lose. */
    private static void solidWhereChipped(SkinAlgo.Prepared p, byte[] see) {
        for (int k = 0; k < p.n; k++) {
            if (p.chipped[k] && (see[p.at[k]] & 0xFF) != GONE) {
                see[p.at[k]] = SOLID;
            }
        }
    }
}
