package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A finish painted by hand for one gun: only the paint, laid out as that gun's texture is, bare where nothing was
 * painted. It holds none of the gun's own texture, so it can be handed on with a server or a modpack. With the paint
 * goes where a worn gun loses it: the painter marks that, and nowhere else does it come off.
 *
 * <p>Kept packed (deflated), as it travels to clients: a server keeps every finish for as long as it runs, and a
 * picture unpacked is up to 4 MB.
 *
 * @param layout which laying-out of the gun's texture it was painted for: the name of that gun's whole-gun texel
 *               directory under {@code finishes/} (the default gun pack's models change between TaCZ releases)
 * @param width  in pixels: the gun's texture's, or 2 or 4 times it
 * @param height in pixels
 * @param packed the pixels and how readily each loses its paint, {@link #pack packed}; not to be changed
 */
public record Picture(String layout, int width, int height, byte[] packed) {
    public static final Pattern LAYOUT = Pattern.compile("[a-z0-9_]{1,64}");
    public static final int MIN_SIDE = 16;
    public static final int MAX_SIDE = 1024;
    /** Packed, a picture is at most this many bytes. */
    public static final int MAX_PACKED = 1 << 20;

    /**
     * A picture unpacked.
     *
     * @param argb      the pixels, ARGB row by row, alpha 0 where bare
     * @param readiness how readily the paint comes off a worn gun, a byte for each pixel: never at 0, as a built-in
     *                  finish's at 128, twice as readily at 255; null when it comes off nowhere
     */
    public record Pixels(int[] argb, @Nullable byte[] readiness) {
    }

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
        return of(layout, width, height, argb, null);
    }

    /**
     * The same, with where the paint comes off a worn gun: {@code readiness} as {@link Pixels#readiness}, or null.
     *
     * @throws IllegalArgumentException when nothing is painted, or it packs to more than {@link #MAX_PACKED}
     */
    public static Picture of(String layout, int width, int height, int[] argb, @Nullable byte[] readiness) {
        checkSize(width, height);
        if (argb.length != width * height || (readiness != null && readiness.length != argb.length)) {
            throw new IllegalArgumentException("the picture's pixels do not fill " + width + "x" + height);
        }
        boolean any = false;
        for (int i = 0; i < argb.length && !any; i++) {
            any = argb[i] >>> 24 != 0;
        }
        if (!any) {
            throw new IllegalArgumentException("the picture has no paint on it");
        }
        return new Picture(layout, width, height, pack(argb, readiness));
    }

    /** @throws IllegalArgumentException when marks of this size do not go with a painting of that size */
    public static void checkMarks(int marksWidth, int marksHeight, int width, int height) {
        for (int k = 1; k <= 4; k *= 2) {
            if ((marksWidth == width * k && marksHeight == height * k)
                    || (marksWidth * k == width && marksHeight * k == height)) {
                return;
            }
        }
        throw new IllegalArgumentException("the wear picture is " + marksWidth + "x" + marksHeight
                + "; the painting is " + width + "x" + height + ", and it must be that, or 2 or 4 times larger or "
                + "smaller");
    }

    /**
     * How readily paint comes off, from a picture a painter marked it on: the brightness of each mark, so that white
     * is 255 and what is unmarked, or marked black, is 0. The marks may be drawn 1, 2 or 4 times as finely as the
     * picture or as coarsely; each of the picture's pixels takes the mark at its place.
     *
     * @param marks ARGB row by row, {@code marksWidth} wide
     * @return a byte for each of the picture's pixels, or null when nothing is marked
     * @throws IllegalArgumentException when the marks are not the picture's shape at one of those sizes
     */
    @Nullable
    public static byte[] readiness(int[] marks, int marksWidth, int width, int height) {
        int marksHeight = marksWidth < 1 ? 0 : marks.length / marksWidth;
        checkMarks(marksWidth, marksHeight, width, height);
        if (marks.length != marksWidth * marksHeight) {
            throw new IllegalArgumentException("the wear picture's pixels do not fill " + marksWidth + "x"
                    + marksHeight);
        }
        byte[] readiness = new byte[width * height];
        boolean any = false;
        for (int y = 0; y < height; y++) {
            int my = (int) ((y + 0.5) * marksHeight / height);
            for (int x = 0; x < width; x++) {
                int c = marks[my * marksWidth + (int) ((x + 0.5) * marksWidth / width)];
                int grey = (299 * ((c >> 16) & 0xFF) + 587 * ((c >> 8) & 0xFF) + 114 * (c & 0xFF) + 500) / 1000;
                int value = (grey * (c >>> 24) + 127) / 255;
                readiness[y * width + x] = (byte) value;
                any |= value != 0;
            }
        }
        return any ? readiness : null;
    }

    /** The pixels four bytes each (alpha, red, green, blue), bare ones all zero, deflated. */
    static byte[] pack(int[] argb) {
        return pack(argb, null);
    }

    /**
     * The pixels four bytes each (alpha, red, green, blue), bare ones all zero, then a byte each of how readily the
     * paint comes off (0 where bare, and everywhere when {@code readiness} is null), deflated.
     */
    static byte[] pack(int[] argb, @Nullable byte[] readiness) {
        byte[] raw = new byte[argb.length * 5];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i] >>> 24 == 0 ? 0 : argb[i];
            raw[i * 4] = (byte) (c >>> 24);
            raw[i * 4 + 1] = (byte) (c >>> 16);
            raw[i * 4 + 2] = (byte) (c >>> 8);
            raw[i * 4 + 3] = (byte) c;
            raw[argb.length * 4 + i] = c == 0 || readiness == null ? 0 : readiness[i];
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
        return pixels().argb();
    }

    /**
     * The pixels and where their paint comes off.
     *
     * @throws IllegalArgumentException as {@link #argb()}
     */
    public Pixels pixels() {
        int count = width * height;
        byte[] raw = new byte[count * 5];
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
        byte[] readiness = null;
        for (int i = 0; i < count; i++) {
            if (raw[count * 4 + i] != 0) {
                if (argb[i] == 0) {
                    throw new IllegalArgumentException("the picture's data has wear where there is no paint");
                }
                if (readiness == null) {
                    readiness = new byte[count];
                }
                readiness[i] = raw[count * 4 + i];
            }
        }
        return new Pixels(argb, readiness);
    }
}
