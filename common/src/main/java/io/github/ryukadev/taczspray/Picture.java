package io.github.ryukadev.taczspray;

import java.io.ByteArrayOutputStream;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A finish painted by hand for one gun: only the paint, laid out as that gun's texture is, bare where nothing was
 * painted. It holds none of the gun's own texture, so it can be handed on with a server or a modpack.
 *
 * <p>Kept packed (deflated), as it travels to clients: a server keeps every finish for as long as it runs, and a
 * picture unpacked is up to 4 MB.
 *
 * @param layout which laying-out of the gun's texture it was painted for: the name of that gun's whole-gun texel
 *               directory under {@code finishes/} (the default gun pack's models change between TaCZ releases)
 * @param width  in pixels: the gun's texture's, or 2 or 4 times it
 * @param height in pixels
 * @param packed the pixels, {@link #pack packed}; not to be changed
 */
public record Picture(String layout, int width, int height, byte[] packed) {
    public static final Pattern LAYOUT = Pattern.compile("[a-z0-9_]{1,64}");
    public static final int MIN_SIDE = 16;
    public static final int MAX_SIDE = 1024;
    /** Packed, a picture is at most this many bytes. */
    public static final int MAX_PACKED = 1 << 20;

    /** A picture still to come, as a client is told of it: what it is of, and how many packed bytes. */
    public record Head(String layout, int width, int height, int packed) {
        public Head {
            if (!LAYOUT.matcher(layout).matches() || packed < 1 || packed > MAX_PACKED) {
                throw new IllegalArgumentException("bad picture of " + packed + " bytes for " + layout);
            }
            checkSize(width, height);
        }

        public static Head of(Picture p) {
            return new Head(p.layout, p.width, p.height, p.packed.length);
        }
    }

    public Picture {
        if (!LAYOUT.matcher(layout).matches()) {
            throw new IllegalArgumentException("bad layout name " + layout);
        }
        checkSize(width, height);
        if (packed.length == 0 || packed.length > MAX_PACKED) {
            throw new IllegalArgumentException("the picture packs to " + packed.length + " bytes; at most " + MAX_PACKED
                    + " (paint fewer pixels, or flatter colours)");
        }
    }

    public static void checkSize(int width, int height) {
        if (width < MIN_SIDE || width > MAX_SIDE || height < MIN_SIDE || height > MAX_SIDE) {
            throw new IllegalArgumentException("the picture is " + width + "x" + height + "; each side is " + MIN_SIDE
                    + " to " + MAX_SIDE + " pixels");
        }
    }

    /**
     * How many times the gun's texture the picture is: 1, 2 or 4.
     *
     * @throws IllegalArgumentException when it is none of them
     */
    public static int times(int width, int height, int textureWidth, int textureHeight) {
        for (int k = 1; k <= 4; k *= 2) {
            if (width == textureWidth * k && height == textureHeight * k) {
                return k;
            }
        }
        throw new IllegalArgumentException("the picture is " + width + "x" + height + "; the gun's texture is "
                + textureWidth + "x" + textureHeight + ", and the picture must be that, or 2 or 4 times it");
    }

    /**
     * A picture of these pixels, ARGB row by row; whatever is wholly see-through counts as bare.
     *
     * @throws IllegalArgumentException when nothing is painted, or it packs to more than {@link #MAX_PACKED}
     */
    public static Picture of(String layout, int width, int height, int[] argb) {
        checkSize(width, height);
        if (argb.length != width * height) {
            throw new IllegalArgumentException("the picture's pixels do not fill " + width + "x" + height);
        }
        boolean any = false;
        for (int i = 0; i < argb.length && !any; i++) {
            any = argb[i] >>> 24 != 0;
        }
        if (!any) {
            throw new IllegalArgumentException("the picture has no paint on it");
        }
        return new Picture(layout, width, height, pack(argb));
    }

    /** The pixels four bytes each (alpha, red, green, blue), bare ones all zero, deflated. */
    static byte[] pack(int[] argb) {
        byte[] raw = new byte[argb.length * 4];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i] >>> 24 == 0 ? 0 : argb[i];
            raw[i * 4] = (byte) (c >>> 24);
            raw[i * 4 + 1] = (byte) (c >>> 16);
            raw[i * 4 + 2] = (byte) (c >>> 8);
            raw[i * 4 + 3] = (byte) c;
        }
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, raw.length / 16));
            byte[] buffer = new byte[8192];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    /**
     * The pixels, ARGB row by row, alpha 0 where bare.
     *
     * @throws IllegalArgumentException when what is packed is not exactly a picture of this size (never more is
     *                                  unpacked than the size asks for)
     */
    public int[] argb() {
        byte[] raw = new byte[width * height * 4];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(packed);
            int got = 0;
            while (got < raw.length) {
                int n = inflater.inflate(raw, got, raw.length - got);
                if (n == 0) {
                    break;
                }
                got += n;
            }
            // one more byte asked for: a picture of this size has none left
            if (got != raw.length || inflater.inflate(new byte[1]) != 0 || !inflater.finished()
                    || inflater.getRemaining() != 0) {
                throw new IllegalArgumentException("the picture's data is not " + width + "x" + height + " pixels");
            }
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("the picture's data is damaged");
        } finally {
            inflater.end();
        }
        int[] argb = new int[width * height];
        boolean any = false;
        for (int i = 0; i < argb.length; i++) {
            int a = raw[i * 4] & 0xFF;
            argb[i] = a == 0 ? 0 : a << 24 | (raw[i * 4 + 1] & 0xFF) << 16 | (raw[i * 4 + 2] & 0xFF) << 8
                    | (raw[i * 4 + 3] & 0xFF);
            any |= a != 0;
        }
        if (!any) {
            throw new IllegalArgumentException("the picture has no paint on it");
        }
        return argb;
    }
}
