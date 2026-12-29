package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A finish painted by hand for one gun: only the paint, laid out as that gun's texture is, bare where nothing was
 * painted. It holds none of the gun's own texture, so it can be handed on with a server or a modpack. With the paint
 * goes where a worn gun loses it: the painter marks that, and nowhere else does it come off. And with it, how
 * see-through the gun is drawn at each place, painted or not: glass, or not drawn at all. And, for a finish that has
 * it, how some of the painted places look lit ({@code lit.png}; {@link Reactions}), which of them take a
 * texture laid over them ({@link Tiling}) and how bright, and what shows where the paint comes off
 * ({@code under.png}, the second layer).
 *
 * <p>Kept packed (deflated), as it travels to clients: a server keeps every finish for as long as it runs, and a
 * picture unpacked is up to 16 MB.
 *
 * @param layout which laying-out of the gun's texture it was painted for: the name of that gun's whole-gun texel
 *               directory under {@code finishes/} (the default gun pack's models change between TaCZ releases)
 * @param width  in pixels: the gun's texture's, or 2 or 4 times it
 * @param height in pixels
 * @param packed the pixels, how readily each loses its paint and how see-through each is, {@link #pack packed};
 *               not to be changed
 * @param paper  the paper it was painted on, when that is known: the digest of how the texture it was painted on is
 *               laid out ({@link io.github.ryukadev.taczspray.region.LayoutKey.Keys}), the near one for a picture of
 *               the gun and the far one for a picture of its far model. A gun laid out so takes the picture whether
 *               or not the default gun packs' guns of its layout are laid out so; null when it is not known
 * @param under  whether what is packed ends with a second layer ({@link Pixels#under}); without one it is packed as
 *               it was before there were any, byte for byte
 */
public record Picture(String layout, int width, int height, byte[] packed, @Nullable String paper, boolean under) {
    public static final Pattern LAYOUT = Pattern.compile("[a-z0-9_]{1,64}");
    /** A paper: a {@link io.github.ryukadev.taczspray.region.LayoutKey} digest, hex SHA-256. */
    public static final Pattern PAPER = Pattern.compile("[0-9a-f]{64}");
    public static final int MIN_SIDE = 16;
    public static final int MAX_SIDE = 1024;
    /** Packed, a picture is at most this many bytes. */
    public static final int MAX_PACKED = 1 << 20;
    /** How see-through a place is: drawn as the gun always is. */
    public static final int SOLID = 0;
    /** Not drawn at all. */
    public static final int GONE = 255;
    /**
     * The most see-through glass there is. The game does not draw what is under a tenth opaque, so glass marked
     * thinner than this would be drawn nowhere: it is {@link #GONE}, and is kept as that.
     */
    public static final int THINNEST = 229;

    /** Whether {@code o} is this picture, byte for byte. */
    boolean sameAs(@Nullable Picture o) {
        return o != null && layout.equals(o.layout) && width == o.width && height == o.height && under == o.under
                && Objects.equals(paper, o.paper) && Arrays.equals(packed, o.packed);
    }

    /**
     * A picture unpacked.
     *
     * @param argb      the pixels, ARGB row by row, alpha 0 where bare
     * @param readiness how readily the paint comes off a worn gun, a byte for each pixel: never at 0, as a built-in
     *                  finish's at 128, twice as readily at 255; null when it comes off nowhere
     * @param see       how see-through the gun is drawn, a byte for each pixel, painted or not: {@link #SOLID},
     *                  glass the thinner the higher up to {@link #THINNEST}, or {@link #GONE}; null when all of it
     *                  is solid
     * @param lit       how the paint looks lit, ARGB for each pixel, alpha 0 where it looks as painted; null when
     *                  none of it is ever lit
     * @param tiling    which of the finish's {@link Tiling tiles} each painted pixel takes, a byte for each pixel: 0
     *                  for none, else 1 for the first of them on; null when none does
     * @param shade     with {@code tiling}, how bright the tile is at each pixel that takes one (255 as it is, 0 where
     *                  none is)
     * @param under     the second layer, what shows on a worn gun once the paint has come off, ARGB for each pixel,
     *                  alpha 0 where that is the gun as it is; only where there is paint that is not glass and comes
     *                  off (anywhere it is not glass when {@code readiness} is null: a far model's picture may go by
     *                  the near one's marks); null when there is none
     */
    public record Pixels(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, @Nullable int[] lit,
                         @Nullable byte[] tiling, @Nullable byte[] shade, @Nullable int[] under) {
        public Pixels(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see) {
            this(argb, readiness, see, null, null, null, null);
        }

        public Pixels(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, @Nullable int[] lit) {
            this(argb, readiness, see, lit, null, null, null);
        }

        public Pixels(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, @Nullable int[] lit,
                      @Nullable byte[] tiling, @Nullable byte[] shade) {
            this(argb, readiness, see, lit, tiling, shade, null);
        }

        /**
         * The paint as it looks lit so far: each pixel between what was painted and its lit colour, alpha and all.
         *
         * @param much 0 for the paint as painted to 1 for the lit picture
         */
        public int[] shown(double much) {
            if (lit == null || !(much > 0)) {
                return argb;
            }
            int[] out = argb.clone();
            for (int i = 0; i < out.length; i++) {
                if (lit[i] >>> 24 != 0) {
                    out[i] = mix(argb[i], lit[i], much);
                }
            }
            return out;
        }

        /** Whether anything is painted. */
        public boolean painted() {
            for (int c : argb) {
                if (c >>> 24 != 0) {
                    return true;
                }
            }
            return false;
        }
    }

    /** A colour between two, alpha and all: {@code much} 0 for the first to 1 for the second. */
    public static int mix(int from, int to, double much) {
        double t = Math.max(0, Math.min(1, much));
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = (from >>> shift) & 0xFF;
            int b = (to >>> shift) & 0xFF;
            out |= ((int) Math.round(a + (b - a) * t) & 0xFF) << shift;
        }
        return out;
    }

    /** A picture still to come, as a client is told of it: what it is of, and how many packed bytes. */
    public record Head(String layout, int width, int height, int packed, @Nullable String paper, boolean under) {
        public Head {
            if (!LAYOUT.matcher(layout).matches() || packed < 1 || packed > MAX_PACKED) {
                throw new IllegalArgumentException("bad picture of " + packed + " bytes for " + layout);
            }
            checkPaper(paper);
            checkSize(width, height);
        }

        public Head(String layout, int width, int height, int packed) {
            this(layout, width, height, packed, null, false);
        }

        public static Head of(Picture p) {
            return new Head(p.layout, p.width, p.height, p.packed.length, p.paper, p.under);
        }

        /** The picture this is the head of, its bytes in. */
        public Picture with(byte[] packed) {
            return new Picture(layout, width, height, packed, paper, under);
        }
    }

    /** A picture with no second layer, of which it is not known what paper it was painted on. */
    public Picture(String layout, int width, int height, byte[] packed) {
        this(layout, width, height, packed, null, false);
    }

    private Picture(String layout, int width, int height, Packed packed) {
        this(layout, width, height, packed.bytes(), null, packed.under());
    }

    public Picture {
        if (!LAYOUT.matcher(layout).matches()) {
            throw new IllegalArgumentException("bad layout name " + layout);
        }
        checkPaper(paper);
        checkSize(width, height);
        if (packed.length == 0 || packed.length > MAX_PACKED) {
            throw new IllegalArgumentException("the picture packs to " + packed.length + " bytes; at most " + MAX_PACKED
                    + " (paint fewer pixels, or flatter colours)");
        }
    }

    /** The same picture, said to be painted on {@code paper} (null for not known). */
    public Picture onPaper(@Nullable String paper) {
        return new Picture(layout, width, height, packed, paper, under);
    }

    private static void checkPaper(@Nullable String paper) {
        if (paper != null && !PAPER.matcher(paper).matches()) {
            throw new IllegalArgumentException("bad paper " + paper);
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
        return of(layout, width, height, argb, readiness, null);
    }

    /**
     * The same, with how see-through the gun is drawn: {@code see} as {@link Pixels#see}, or null. Where the gun is
     * not drawn at all, whatever was painted is left out: it could never be seen.
     *
     * @throws IllegalArgumentException when nothing is painted and nothing see-through, or it packs to more than
     *                                  {@link #MAX_PACKED}
     */
    public static Picture of(String layout, int width, int height, int[] argb, @Nullable byte[] readiness,
                             @Nullable byte[] see) {
        return of(layout, width, height, argb, readiness, see, null);
    }

    /**
     * The same, with how some of the paint looks lit: {@code lit} as {@link Pixels#lit}, or null. What it says of a
     * place where nothing is painted is left out.
     *
     * @throws IllegalArgumentException as above
     */
    public static Picture of(String layout, int width, int height, int[] argb, @Nullable byte[] readiness,
                             @Nullable byte[] see, @Nullable int[] lit) {
        return of(layout, width, height, argb, readiness, see, lit, null, null);
    }

    /**
     * The same, with which of the paint takes which of the finish's tiles and how bright: {@code tiling} and
     * {@code shade} as {@link Pixels#tiling} and {@link Pixels#shade}, or both null. What they say of a place where
     * nothing is painted is left out.
     *
     * @throws IllegalArgumentException as above; also when the two do not go together
     */
    public static Picture of(String layout, int width, int height, int[] argb, @Nullable byte[] readiness,
                             @Nullable byte[] see, @Nullable int[] lit, @Nullable byte[] tiling,
                             @Nullable byte[] shade) {
        return of(layout, width, height, argb, readiness, see, lit, tiling, shade, null);
    }

    /**
     * The same, with what shows where the paint comes off: {@code under} as {@link Pixels#under}, or null. What it
     * says of a place where nothing is painted, where it is glass or where the paint never comes off is left out: it
     * could never be seen.
     *
     * @throws IllegalArgumentException as above
     */
    public static Picture of(String layout, int width, int height, int[] argb, @Nullable byte[] readiness,
                             @Nullable byte[] see, @Nullable int[] lit, @Nullable byte[] tiling,
                             @Nullable byte[] shade, @Nullable int[] under) {
        checkSize(width, height);
        if (argb.length != width * height || (readiness != null && readiness.length != argb.length)
                || (see != null && see.length != argb.length) || (lit != null && lit.length != argb.length)
                || (tiling != null && tiling.length != argb.length) || (shade != null && shade.length != argb.length)
                || (tiling == null) != (shade == null) || (under != null && under.length != argb.length)) {
            throw new IllegalArgumentException("the picture's pixels do not fill " + width + "x" + height);
        }
        boolean any = false;
        for (int i = 0; i < argb.length && !any; i++) {
            any = (see != null && see[i] != 0) || argb[i] >>> 24 != 0;
        }
        if (!any) {
            throw new IllegalArgumentException(NOTHING);
        }
        return new Picture(layout, width, height, pack(argb, readiness, see, lit, tiling, shade, under));
    }

    private static final String NOTHING = "the picture has no paint on it, and makes nothing see-through";

    /** @throws IllegalArgumentException when marks of this size do not go with a painting of that size */
    public static void checkMarks(int marksWidth, int marksHeight, int width, int height) {
        checkMarks("the wear picture", marksWidth, marksHeight, width, height);
    }

    /**
     * @param what the marks' name for whoever made them, "the wear picture"
     * @throws IllegalArgumentException when marks of this size do not go with a painting of that size
     */
    public static void checkMarks(String what, int marksWidth, int marksHeight, int width, int height) {
        for (int k = 1; k <= 4; k *= 2) {
            if ((marksWidth == width * k && marksHeight == height * k)
                    || (marksWidth * k == width && marksHeight * k == height)) {
                return;
            }
        }
        throw new IllegalArgumentException(what + " is " + marksWidth + "x" + marksHeight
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
        return marks("the wear picture", marks, marksWidth, width, height, false);
    }

    /**
     * Where a tile lies and how bright, from a picture a painter marked it on, read as {@link #readiness} is: the
     * brightness of each mark, so that white is the tile as it is, a grey darker, and what is unmarked, or marked
     * black, takes no tile.
     *
     * @param what the marks' name for whoever made them, its file's
     * @return a byte for each of the picture's pixels, or null when nothing is marked
     * @throws IllegalArgumentException when the marks are not the picture's shape at one of those sizes
     */
    @Nullable
    public static byte[] tileMarks(String what, int[] marks, int marksWidth, int width, int height) {
        return marks(what, marks, marksWidth, width, height, false);
    }

    /**
     * How see-through the gun is drawn, from a picture a painter marked it on, read as {@link #readiness} is: the
     * brightness of each mark, so that white is {@link #GONE} and what is unmarked, or marked black, is solid. Glass
     * marked thinner than the game draws is {@link #GONE}.
     *
     * @return a byte for each of the picture's pixels, or null when nothing is marked
     * @throws IllegalArgumentException when the marks are not the picture's shape at one of those sizes
     */
    @Nullable
    public static byte[] see(int[] marks, int marksWidth, int width, int height) {
        return marks("the glass picture", marks, marksWidth, width, height, true);
    }

    /** Glass too thin to be drawn is not drawn: one way to say it, so that it is one thing everywhere. */
    static int see(int marked) {
        return marked > THINNEST ? GONE : marked;
    }

    @Nullable
    private static byte[] marks(String what, int[] marks, int marksWidth, int width, int height, boolean see) {
        int marksHeight = marksWidth < 1 ? 0 : marks.length / marksWidth;
        checkMarks(what, marksWidth, marksHeight, width, height);
        if (marks.length != marksWidth * marksHeight) {
            throw new IllegalArgumentException(what + "'s pixels do not fill " + marksWidth + "x" + marksHeight);
        }
        byte[] out = new byte[width * height];
        boolean any = false;
        for (int y = 0; y < height; y++) {
            int my = (int) ((y + 0.5) * marksHeight / height);
            for (int x = 0; x < width; x++) {
                int c = marks[my * marksWidth + (int) ((x + 0.5) * marksWidth / width)];
                int grey = (299 * ((c >> 16) & 0xFF) + 587 * ((c >> 8) & 0xFF) + 114 * (c & 0xFF) + 500) / 1000;
                int value = (grey * (c >>> 24) + 127) / 255;
                if (see) {
                    value = see(value);
                }
                out[y * width + x] = (byte) value;
                any |= value != 0;
            }
        }
        return any ? out : null;
    }

    /**
     * A second layer drawn 1, 2 or 4 times as finely as the picture or as coarsely, as large as the picture: each of
     * its pixels takes the colour at its place, as it takes its mark ({@link #readiness}).
     *
     * @param what  the layer's name for whoever made it, its file's
     * @param drawn ARGB row by row, {@code drawnWidth} wide
     * @throws IllegalArgumentException when it is not the picture's shape at one of those sizes
     */
    public static int[] under(String what, int[] drawn, int drawnWidth, int width, int height) {
        int drawnHeight = drawnWidth < 1 ? 0 : drawn.length / drawnWidth;
        checkMarks(what, drawnWidth, drawnHeight, width, height);
        if (drawn.length != drawnWidth * drawnHeight) {
            throw new IllegalArgumentException(what + "'s pixels do not fill " + drawnWidth + "x" + drawnHeight);
        }
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            int from = (int) ((y + 0.5) * drawnHeight / height) * drawnWidth;
            for (int x = 0; x < width; x++) {
                out[y * width + x] = drawn[from + (int) ((x + 0.5) * drawnWidth / width)];
            }
        }
        return out;
    }

    /**
     * Bytes a pixel, unpacked: four of colour, one of wear, one of how see-through, four of the colour lit, one of
     * which tile it takes and one of how bright that is.
     */
    private static final int PLANES = 12;
    /** Bytes a pixel after those, in a picture that has a second layer: its colour. */
    private static final int UNDER = 4;

    /** @param under whether the bytes end with a second layer */
    record Packed(byte[] bytes, boolean under) {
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
        return pack(argb, readiness, null);
    }

    /**
     * The same, then a byte each of how see-through the gun is drawn there ({@link Pixels#see}; solid everywhere
     * when {@code see} is null). Where it is not drawn at all, the paint is left out.
     */
    static byte[] pack(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see) {
        return pack(argb, readiness, see, null);
    }

    /**
     * The same, then four bytes each of how the paint looks lit ({@link Pixels#lit}; all zero where it looks as
     * painted, where nothing is painted, and everywhere when {@code lit} is null).
     */
    static byte[] pack(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, @Nullable int[] lit) {
        return pack(argb, readiness, see, lit, null, null);
    }

    /**
     * The same, then a byte each of which tile the pixel takes and a byte each of how bright ({@link Pixels#tiling},
     * {@link Pixels#shade}; 0 where it takes none, where nothing is painted, and everywhere when they are null). A lit
     * colour that is the paint's own is no lit colour: it is left out, so that a pixel that takes a tile goes on
     * moving with it while the paint is lit.
     */
    static byte[] pack(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, @Nullable int[] lit,
                       @Nullable byte[] tiling, @Nullable byte[] shade) {
        return pack(argb, readiness, see, lit, tiling, shade, null).bytes();
    }

    /**
     * The same, then four bytes each of what shows where the paint has come off ({@link Pixels#under}; all zero where
     * it is the gun as it is, and where it could not be seen: no paint there, glass, or paint that never comes off).
     * Without a pixel of it that can be seen there are no such bytes.
     */
    static Packed pack(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, @Nullable int[] lit,
                       @Nullable byte[] tiling, @Nullable byte[] shade, @Nullable int[] under) {
        if ((tiling == null) != (shade == null)) {
            throw new IllegalArgumentException("which tile each pixel takes goes with how bright it is");
        }
        boolean second = false;
        for (int i = 0; under != null && i < argb.length && !second; i++) {
            second = underSeen(argb, readiness, see, under, i);
        }
        byte[] raw = new byte[argb.length * (second ? PLANES + UNDER : PLANES)];
        for (int i = 0; i < argb.length; i++) {
            int s = see == null ? SOLID : see(see[i] & 0xFF);
            int c = argb[i] >>> 24 == 0 || s == GONE ? 0 : argb[i];
            raw[i * 4] = (byte) (c >>> 24);
            raw[i * 4 + 1] = (byte) (c >>> 16);
            raw[i * 4 + 2] = (byte) (c >>> 8);
            raw[i * 4 + 3] = (byte) c;
            raw[argb.length * 4 + i] = c == 0 || readiness == null ? 0 : readiness[i];
            raw[argb.length * 5 + i] = (byte) s;
            int l = c == 0 || lit == null || lit[i] >>> 24 == 0 || lit[i] == c ? 0 : lit[i];
            int at = argb.length * 6 + i * 4;
            raw[at] = (byte) (l >>> 24);
            raw[at + 1] = (byte) (l >>> 16);
            raw[at + 2] = (byte) (l >>> 8);
            raw[at + 3] = (byte) l;
            boolean tiled = c != 0 && tiling != null && tiling[i] != 0 && shade[i] != 0;
            raw[argb.length * 10 + i] = tiled ? tiling[i] : 0;
            raw[argb.length * 11 + i] = tiled ? shade[i] : 0;
            if (second && underSeen(argb, readiness, see, under, i)) {
                int u = argb.length * PLANES + i * 4;
                raw[u] = (byte) (under[i] >>> 24);
                raw[u + 1] = (byte) (under[i] >>> 16);
                raw[u + 2] = (byte) (under[i] >>> 8);
                raw[u + 3] = (byte) under[i];
            }
        }
        return new Packed(deflate(raw), second);
    }

    /** Whether a pixel's second layer is there and can come to show: under paint that is not glass and comes off. */
    static boolean underSeen(int[] argb, @Nullable byte[] readiness, @Nullable byte[] see, int[] under, int i) {
        return under[i] >>> 24 != 0 && argb[i] >>> 24 != 0 && (see == null || see[i] == SOLID)
                && (readiness == null || readiness[i] != 0);
    }

    /** Bytes deflated, as a picture's are and a tile's frames are. */
    public static byte[] deflate(byte[] raw) {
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
     * The pixels, where their paint comes off and how see-through the gun is drawn.
     *
     * @throws IllegalArgumentException as {@link #argb()}; also when it says what a picture this mod packed never
     *                                  says (wear without paint, paint where the gun is not drawn, glass thinner
     *                                  than is drawn, a lit colour or a tile without paint, a second layer where
     *                                  it could not be seen or none where it is said to have one)
     */
    public Pixels pixels() {
        int count = width * height;
        byte[] raw = inflate(packed, count * (under ? PLANES + UNDER : PLANES), "the picture's data",
                width + "x" + height + " pixels");
        int[] argb = new int[width * height];
        boolean any = false;
        for (int i = 0; i < argb.length; i++) {
            int a = raw[i * 4] & 0xFF;
            argb[i] = a == 0 ? 0 : a << 24 | (raw[i * 4 + 1] & 0xFF) << 16 | (raw[i * 4 + 2] & 0xFF) << 8
                    | (raw[i * 4 + 3] & 0xFF);
            any |= a != 0;
        }
        byte[] readiness = null;
        byte[] see = null;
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
            int s = raw[count * 5 + i] & 0xFF;
            if (s != SOLID) {
                if (s != see(s) || (s == GONE && argb[i] != 0)) {
                    throw new IllegalArgumentException("the picture's data has "
                            + (s == GONE ? "paint where the gun is not drawn" : "glass thinner than is drawn"));
                }
                if (see == null) {
                    see = new byte[count];
                }
                see[i] = (byte) s;
            }
        }
        if (!any && see == null) {
            throw new IllegalArgumentException(NOTHING);
        }
        int[] lit = null;
        for (int i = 0; i < count; i++) {
            int at = count * 6 + i * 4;
            int a = raw[at] & 0xFF;
            if (a == 0) {
                if (raw[at + 1] != 0 || raw[at + 2] != 0 || raw[at + 3] != 0) {
                    throw new IllegalArgumentException("the picture's data has a lit colour that is not there");
                }
                continue;
            }
            if (argb[i] == 0) {
                throw new IllegalArgumentException("the picture's data has a lit colour where there is no paint");
            }
            if (lit == null) {
                lit = new int[count];
            }
            lit[i] = a << 24 | (raw[at + 1] & 0xFF) << 16 | (raw[at + 2] & 0xFF) << 8 | (raw[at + 3] & 0xFF);
        }
        byte[] tiling = null;
        byte[] shade = null;
        for (int i = 0; i < count; i++) {
            int which = raw[count * 10 + i] & 0xFF;
            byte bright = raw[count * 11 + i];
            if (which == 0 && bright == 0) {
                continue;
            }
            if (which == 0 || bright == 0 || which > Tiling.MAX) {
                throw new IllegalArgumentException("the picture's data has a tile that is not there");
            }
            if (argb[i] == 0) {
                throw new IllegalArgumentException("the picture's data has a tile where there is no paint");
            }
            if (tiling == null) {
                tiling = new byte[count];
                shade = new byte[count];
            }
            tiling[i] = (byte) which;
            shade[i] = bright;
        }
        return new Pixels(argb, readiness, see, lit, tiling, shade, under ? second(raw, argb, readiness, see) : null);
    }

    /** The second layer out of the bytes of a picture that has one, checked against the rest of it. */
    private static int[] second(byte[] raw, int[] argb, @Nullable byte[] readiness, @Nullable byte[] see) {
        int[] out = new int[argb.length];
        boolean any = false;
        for (int i = 0; i < out.length; i++) {
            int at = out.length * PLANES + i * 4;
            int a = raw[at] & 0xFF;
            if (a == 0) {
                if (raw[at + 1] != 0 || raw[at + 2] != 0 || raw[at + 3] != 0) {
                    throw new IllegalArgumentException("the picture's data has a second layer's colour that is not "
                            + "there");
                }
                continue;
            }
            out[i] = a << 24 | (raw[at + 1] & 0xFF) << 16 | (raw[at + 2] & 0xFF) << 8 | (raw[at + 3] & 0xFF);
            if (!underSeen(argb, readiness, see, out, i)) {
                throw new IllegalArgumentException("the picture's data has a second layer where "
                        + (argb[i] == 0 ? "there is no paint" : see != null && see[i] != SOLID ? "the paint is glass"
                        : "the paint never comes off"));
            }
            any = true;
        }
        if (!any) {
            throw new IllegalArgumentException("the picture's data says it has a second layer and has none");
        }
        return out;
    }

    /**
     * Deflated bytes unpacked, never more of them than are asked for.
     *
     * @param size  how many there are to be, exactly
     * @param what  what they are, for the refusal: "the picture's data"
     * @param shape what that many bytes are, for the refusal: "64x32 pixels"
     * @throws IllegalArgumentException when they are damaged, or more or fewer than {@code size}
     */
    public static byte[] inflate(byte[] packed, int size, String what, String shape) {
        byte[] raw = new byte[size];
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
            // one more byte asked for: data of this size has none left
            if (got != raw.length || inflater.inflate(new byte[1]) != 0 || !inflater.finished()
                    || inflater.getRemaining() != 0) {
                throw new IllegalArgumentException(what + " is not " + shape);
            }
        } catch (DataFormatException e) {
            throw new IllegalArgumentException(what + " is damaged");
        } finally {
            inflater.end();
        }
        return raw;
    }
}
