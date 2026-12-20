package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.Tiling;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;

/**
 * A tile's texture as it plays: its frames, how long each shows and in what order (as a texture's {@code .mcmeta}
 * says: the game's own lava is 20 frames, two ticks each, there and back again) and, for a tile of its own colours,
 * each frame's light and dark laid on those colours. A texture of the game's is read by the client from its own
 * resources; a tile's picture of its own comes with its finish.
 *
 * <p>Time is the wall clock's, in ticks of 50 ms: a tile on a gun need not keep step with the same texture on the
 * ground.
 */
public final class TilingFrames {
    /** A texture of the game's whose frame is not this wide is made this wide: its pattern is as large whatever pack. */
    public static final int GAME_WIDTH = 16;
    /** A texture of the game's with more frames than this is not taken. */
    public static final int MAX_GAME_FRAMES = 256;
    /** Nor one whose frame, made {@link #GAME_WIDTH} wide, is taller than this. */
    public static final int MAX_GAME_HEIGHT = 512;
    /** Nor one whose frames so made have more pixels than this together. */
    public static final int MAX_GAME_PIXELS = 1 << 20;
    private final int width;
    private final int height;
    /** The frames, ARGB row by row, {@link #width} by {@link #height} each. */
    private final int[][] frames;
    /** Which frame each step of the playing shows, and for how many ticks. */
    private final int[] order;
    private final int[] ticks;
    /** All the steps' ticks together: at most {@link Tiling.Strip#MAX_STEPS} of {@link Tiling.Strip#MAX_TICKS}. */
    private final long total;
    private final boolean interpolate;
    /**
     * The frame {@link #at} gave last, and its tick: the render thread's alone, which alone asks {@link #at}.
     * Composing, on its own thread, takes only {@link #first} and what never changes, so that one set of frames may
     * be composed with there and shown moving here at once.
     */
    @Nullable
    private int[] shown;
    private long shownAt = Long.MIN_VALUE;

    /**
     * @param frames      the frames, ARGB row by row, {@code width} by {@code height} each
     * @param order       which frame each step shows; empty for every frame in turn. Past
     *                    {@link Tiling.Strip#MAX_STEPS} steps the rest are left out
     * @param ticks       how many ticks each step shows, as {@code order}; empty for {@code frameTime} each. Each is
     *                    taken as 1 to {@link Tiling.Strip#MAX_TICKS}
     * @param frameTime   ticks a step, where a step does not say
     * @param interpolate whether a frame fades into the next
     */
    public TilingFrames(int[][] frames, int width, int height, int[] order, int[] ticks, int frameTime,
                        boolean interpolate) {
        if (frames.length == 0 || width < 1 || height < 1) {
            throw new IllegalArgumentException("a texture has a frame at least");
        }
        for (int[] f : frames) {
            if (f.length != width * height) {
                throw new IllegalArgumentException("a frame is not " + width + "x" + height);
            }
        }
        this.width = width;
        this.height = height;
        this.frames = frames;
        int count = frames.length;
        if (order.length == 0) {
            order = new int[count];
            for (int i = 0; i < count; i++) {
                order[i] = i;
            }
        }
        int steps = Math.min(order.length, Tiling.Strip.MAX_STEPS);
        int[] kept = new int[steps];
        int[] keptTicks = new int[steps];
        int n = 0;
        for (int i = 0; i < steps; i++) {
            // a step naming a frame the texture has not is passed over, as the game does
            if (order[i] < 0 || order[i] >= count) {
                continue;
            }
            kept[n] = order[i];
            keptTicks[n] = ticksOf(i < ticks.length && ticks[i] > 0 ? ticks[i] : frameTime);
            n++;
        }
        if (n == 0) {
            kept = new int[]{0};
            keptTicks = new int[]{1};
            n = 1;
        }
        this.order = Arrays.copyOf(kept, n);
        this.ticks = Arrays.copyOf(keptTicks, n);
        long sum = 0;
        for (int t : this.ticks) {
            sum += t;
        }
        this.total = sum;
        this.interpolate = interpolate;
    }

    private static int ticksOf(int ticks) {
        return Math.max(1, Math.min(Tiling.Strip.MAX_TICKS, ticks));
    }

    /** The same frames, playing the same way, their light and dark laid on these colours (see {@link #recolour}). */
    public TilingFrames recoloured(int[] colours) {
        int[][] copy = new int[frames.length][];
        for (int f = 0; f < frames.length; f++) {
            copy[f] = frames[f].clone();
        }
        recolour(copy, colours);
        return new TilingFrames(copy, width, height, order, ticks, 1, interpolate);
    }

    /** About how many bytes its frames take. */
    public long bytes() {
        return (long) frames.length * width * height * 4;
    }

    /**
     * How a texture of the game's is made {@link #GAME_WIDTH} wide: how many frames it has, and how tall each is
     * then. Worked out from its size alone, before any of it is decoded.
     *
     * @throws IllegalArgumentException when its frames do not fill it, or there are too many of them, or they come to
     *                                  too many pixels
     */
    public static int[] gameSize(int imageWidth, int imageHeight, int frameWidth, int frameHeight) {
        if (frameWidth < 1 || frameHeight < 1 || frameWidth > imageWidth || frameHeight > imageHeight
                || imageWidth % frameWidth != 0 || imageHeight % frameHeight != 0) {
            throw new IllegalArgumentException("frames of " + frameWidth + "x" + frameHeight + " do not fill a "
                    + imageWidth + "x" + imageHeight + " texture");
        }
        long count = (long) (imageWidth / frameWidth) * (imageHeight / frameHeight);
        long toHeight = Math.max(1, Math.round((double) frameHeight * GAME_WIDTH / frameWidth));
        if (count > MAX_GAME_FRAMES || toHeight > MAX_GAME_HEIGHT || count * GAME_WIDTH * toHeight > MAX_GAME_PIXELS) {
            throw new IllegalArgumentException(count + " frames of " + frameWidth + "x" + frameHeight + ", made "
                    + GAME_WIDTH + "x" + toHeight + ": at most " + MAX_GAME_FRAMES + " frames, " + MAX_GAME_HEIGHT
                    + " tall, " + MAX_GAME_PIXELS + " pixels together");
        }
        return new int[]{(int) count, (int) toHeight};
    }

    /** A tile's picture of its own, as it came with its finish, its light and dark laid on its colours if it has any. */
    public static TilingFrames of(Tiling.Strip strip, @Nullable int[] colours) {
        int[] argb = strip.argb();
        int per = strip.width() * strip.height();
        int[][] frames = new int[strip.count()][];
        for (int f = 0; f < frames.length; f++) {
            frames[f] = Arrays.copyOfRange(argb, f * per, (f + 1) * per);
        }
        if (colours != null) {
            recolour(frames, colours);
        }
        return new TilingFrames(frames, strip.width(), strip.height(), strip.order(), strip.ticks(),
                strip.frameTime(), strip.interpolate());
    }

    /**
     * A texture of the game's as its file and {@code .mcmeta} have it: its frames left to right, then top to bottom.
     * A frame not {@value #GAME_WIDTH} wide is made so, its height in step. Its own colours: {@link #recoloured} lays
     * them on a tile's.
     *
     * @param argb       the texture, ARGB row by row, {@code imageWidth} wide
     * @param frameWidth a frame's size, as the {@code .mcmeta} says or the game works it out
     * @throws IllegalArgumentException as {@link #gameSize}
     */
    public static TilingFrames game(int[] argb, int imageWidth, int frameWidth, int frameHeight, int[] order,
                                    int[] ticks, int frameTime, boolean interpolate) {
        int imageHeight = argb.length / Math.max(1, imageWidth);
        int[] size = gameSize(imageWidth, imageHeight, frameWidth, frameHeight);
        int across = imageWidth / frameWidth;
        int count = size[0];
        int toWidth = GAME_WIDTH;
        int toHeight = size[1];
        int[][] frames = new int[count][];
        int[] frame = new int[frameWidth * frameHeight];
        for (int f = 0; f < count; f++) {
            int fx = (f % across) * frameWidth;
            int fy = (f / across) * frameHeight;
            for (int y = 0; y < frameHeight; y++) {
                System.arraycopy(argb, (fy + y) * imageWidth + fx, frame, y * frameWidth, frameWidth);
            }
            frames[f] = resize(frame, frameWidth, frameHeight, toWidth, toHeight);
        }
        return new TilingFrames(frames, toWidth, toHeight, order, ticks, frameTime, interpolate);
    }

    /**
     * A frame made another size: each pixel of a smaller one the average of those it covers (colour weighed by alpha),
     * each of a larger one the one it lies on.
     */
    static int[] resize(int[] frame, int width, int height, int toWidth, int toHeight) {
        if (width == toWidth && height == toHeight) {
            return frame.clone();
        }
        int[] out = new int[toWidth * toHeight];
        for (int y = 0; y < toHeight; y++) {
            int y0 = (int) ((long) y * height / toHeight);
            int y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * height / toHeight));
            for (int x = 0; x < toWidth; x++) {
                int x0 = (int) ((long) x * width / toWidth);
                int x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * width / toWidth));
                long a = 0;
                long r = 0;
                long g = 0;
                long b = 0;
                for (int sy = y0; sy < y1; sy++) {
                    for (int sx = x0; sx < x1; sx++) {
                        int c = frame[sy * width + sx];
                        int ca = c >>> 24;
                        a += ca;
                        r += (long) ((c >> 16) & 0xFF) * ca;
                        g += (long) ((c >> 8) & 0xFF) * ca;
                        b += (long) (c & 0xFF) * ca;
                    }
                }
                int n = (y1 - y0) * (x1 - x0);
                out[y * toWidth + x] = a == 0 ? 0 : (int) ((a + n / 2) / n) << 24 | (int) (r / a) << 16
                        | (int) (g / a) << 8 | (int) (b / a);
            }
        }
        return out;
    }

    /** Steps of brightness the light and dark are counted in. */
    private static final int SHADES = 1024;

    /**
     * Lays each frame's light and dark on the colours: the darkest fiftieth of what shows on the first, the lightest
     * on the last. See-through pixels are neither counted nor changed.
     */
    static void recolour(int[][] frames, int[] colours) {
        int[] count = new int[SHADES];
        long shown = 0;
        for (int[] frame : frames) {
            for (int c : frame) {
                if (c >>> 24 != 0) {
                    count[shade(c)]++;
                    shown++;
                }
            }
        }
        if (shown == 0) {
            return;
        }
        double lo = shadeAt(count, (long) (0.02 * (shown - 1)));
        double hi = shadeAt(count, (long) (0.98 * (shown - 1)));
        double span = Math.max(1e-6, hi - lo);
        for (int[] frame : frames) {
            for (int i = 0; i < frame.length; i++) {
                int c = frame[i];
                if (c >>> 24 != 0) {
                    frame[i] = (c & 0xFF000000) | Tiling.colourAt(colours, (shade(c) - lo) / span);
                }
            }
        }
    }

    /** A colour's brightness, 0 to {@link #SHADES} - 1. */
    private static int shade(int c) {
        return Math.min(SHADES - 1, (int) (luminance(c) * SHADES / 256));
    }

    /** The brightness the {@code rank}th darkest of the counted pixels has. */
    private static int shadeAt(int[] count, long rank) {
        long seen = 0;
        for (int s = 0; s < count.length; s++) {
            seen += count[s];
            if (seen > rank) {
                return s;
            }
        }
        return count.length - 1;
    }

    private static double luminance(int c) {
        return 0.299 * ((c >> 16) & 0xFF) + 0.587 * ((c >> 8) & 0xFF) + 0.114 * (c & 0xFF);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** How many frames it has. */
    public int count() {
        return frames.length;
    }

    /** Whether it ever changes: one still frame does not. */
    public boolean moves() {
        return order.length > 1;
    }

    /** The first frame, which is what a picture that does not move shows. Not to be changed. */
    public int[] first() {
        return frames[order[0]];
    }

    /**
     * The frame showing at a time on the wall clock, in milliseconds. Not to be changed. Asked again before the
     * frame changes, it is the very same array: whoever painted it then need not paint it again.
     */
    public int[] at(long millis) {
        long tick = Math.floorDiv(millis, 50);
        // within a tick nothing changes but a fade's weight; a fade is worked out per tick, as the game does
        if (shown != null && tick == shownAt) {
            return shown;
        }
        long into = Math.floorMod(tick, total);
        int step = 0;
        while (into >= ticks[step]) {
            into -= ticks[step];
            step++;
        }
        int[] frame = frames[order[step]];
        if (interpolate && order.length > 1) {
            int[] next = frames[order[(step + 1) % order.length]];
            double t = (double) into / ticks[step];
            int[] mixed = new int[frame.length];
            for (int i = 0; i < mixed.length; i++) {
                mixed[i] = Picture.mix(frame[i], next[i], t);
            }
            frame = mixed;
        }
        shown = frame;
        shownAt = tick;
        return frame;
    }

    /**
     * A frame laid on a picture: the colour each of the picture's pixels takes from it. Where the frame is
     * see-through the paint shows as painted. The texture is laid edge to
     * edge from the top left corner of what its tile marks, one of its pixels spanning {@code step} of the picture's
     * each way.
     *
     * @param colours the frame, ARGB row by row; not to be changed
     */
    public record Frame(int[] colours, int width, int height, int step, int left, int top, int pictureWidth) {
        /** The colour at a pixel of the picture, by its index row by row; ARGB, the texture's alpha. */
        public int at(int pictureIndex) {
            int x = Math.floorDiv(pictureIndex % pictureWidth - left, step);
            int y = Math.floorDiv(pictureIndex / pictureWidth - top, step);
            return colours[Math.floorMod(y, height) * width + Math.floorMod(x, width)];
        }
    }

    /**
     * This texture laid on a picture where one tile goes.
     *
     * @param step how many of the picture's pixels one of the texture's spans, each way
     * @param left the first column of the picture the tile marks
     * @param top  its first row
     */
    public record Placed(TilingFrames frames, int step, int left, int top, int pictureWidth) {
        public Frame at(long millis) {
            return frame(frames.at(millis));
        }

        public Frame first() {
            return frame(frames.first());
        }

        private Frame frame(int[] colours) {
            return new Frame(colours, frames.width, frames.height, step, left, top, pictureWidth);
        }
    }

    /**
     * Each tile's texture laid on a picture, from the top left corner of the pixels it takes.
     *
     * @param tiling  which tile each of the picture's pixels takes, as {@link Picture.Pixels#tiling}
     * @param tilings the finish's tiles
     * @param frames  each tile's texture, as they are listed; null for one that could not be read
     * @param times   how many times the gun's texture the picture is
     * @return one for each tile, null where its texture could not be read or it takes no pixel
     */
    public static Placed[] place(byte[] tiling, int pictureWidth, List<Tiling> tilings, TilingFrames[] frames,
                                 int times) {
        int n = tilings.size();
        int[] left = new int[n];
        int[] top = new int[n];
        Arrays.fill(left, Integer.MAX_VALUE);
        Arrays.fill(top, Integer.MAX_VALUE);
        for (int i = 0; i < tiling.length; i++) {
            int t = (tiling[i] & 0xFF) - 1;
            if (t >= 0 && t < n) {
                left[t] = Math.min(left[t], i % pictureWidth);
                top[t] = Math.min(top[t], i / pictureWidth);
            }
        }
        Placed[] out = new Placed[n];
        for (int t = 0; t < n; t++) {
            if (frames[t] != null && left[t] != Integer.MAX_VALUE) {
                out[t] = new Placed(frames[t], tilings.get(t).step(times), left[t], top[t], pictureWidth);
            }
        }
        return out;
    }

    /** Each tile's frame at a time, null where it has none. */
    public static Frame[] at(Placed[] placed, long millis) {
        Frame[] out = new Frame[placed.length];
        for (int t = 0; t < placed.length; t++) {
            out[t] = placed[t] == null ? null : placed[t].at(millis);
        }
        return out;
    }

    /** Each tile's first frame, null where it has none. */
    public static Frame[] first(Placed[] placed) {
        Frame[] out = new Frame[placed.length];
        for (int t = 0; t < placed.length; t++) {
            out[t] = placed[t] == null ? null : placed[t].first();
        }
        return out;
    }

    /** Whether any of them moves. */
    public static boolean moves(Placed[] placed) {
        for (Placed p : placed) {
            if (p != null && p.frames().moves()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The tiles laid on painted pixels: each pixel that takes one takes its colour there, darkened by its mark (255
     * the tile as it is), and keeps the alpha it was painted with. Where the tile's frame is see-through the paint
     * stays as painted.
     *
     * @param argb   the picture's pixels, ARGB row by row; changed
     * @param tiling which tile each takes, as {@link Picture.Pixels#tiling}
     * @param shade  how bright, as {@link Picture.Pixels#shade}
     * @param frames each tile's frame; null for one that shows as painted
     */
    public static void lay(int[] argb, byte[] tiling, byte[] shade, Frame[] frames) {
        for (int i = 0; i < argb.length; i++) {
            int t = (tiling[i] & 0xFF) - 1;
            if (t < 0 || t >= frames.length || frames[t] == null || argb[i] >>> 24 == 0) {
                continue;
            }
            int c = frames[t].at(i);
            if (c >>> 24 != 0) {
                argb[i] = (argb[i] & 0xFF000000) | shaded(c, shade[i] & 0xFF);
            }
        }
    }

    /**
     * A picture as it rests: its tiles at their first frames, then lit as far as it rests. What is not lit and takes
     * no tile is the paint itself.
     *
     * @param firsts each tile's first frame, as {@link #first}; null where there are none
     */
    public static int[] resting(Picture.Pixels pixels, double lit, @Nullable Frame[] firsts) {
        if (firsts == null || pixels.tiling() == null) {
            return pixels.shown(lit);
        }
        int[] out = pixels.argb().clone();
        lay(out, pixels.tiling(), pixels.shade(), firsts);
        if (pixels.lit() != null && lit > 0) {
            for (int i = 0; i < out.length; i++) {
                if (pixels.lit()[i] >>> 24 != 0) {
                    out[i] = Picture.mix(out[i], pixels.lit()[i], lit);
                }
            }
        }
        return out;
    }

    /**
     * How many of the picture's pixels each tile takes among those laid on the gun's texture outside the parts this
     * mod knows ({@link SkinAlgo#loosePaint}), which show the tile's first frame only.
     *
     * @param places       those places on the texture as it is drawn up, {@code textureWidth} wide: a whole number of
     *                     times the picture's width
     * @param tiling       which tile each of the picture's pixels takes, as {@link Picture.Pixels#tiling}
     * @param tiles        how many tiles the finish has
     * @return for each tile, how many of its pixels are so laid
     */
    public static int[] loose(int[] places, int textureWidth, byte[] tiling, int pictureWidth, int tiles) {
        int step = textureWidth / pictureWidth;
        java.util.BitSet seen = new java.util.BitSet(tiling.length);
        int[] out = new int[tiles];
        for (int at : places) {
            int i = (at / textureWidth / step) * pictureWidth + (at % textureWidth) / step;
            if (i < 0 || i >= tiling.length || seen.get(i)) {
                continue;
            }
            seen.set(i);
            int t = (tiling[i] & 0xFF) - 1;
            if (t >= 0 && t < tiles) {
                out[t]++;
            }
        }
        return out;
    }

    /** A colour darkened by a mark: 255 leaves it, 0 is black; {@code 0xRRGGBB}. */
    public static int shaded(int colour, int mark) {
        int r = ((colour >> 16) & 0xFF) * mark / 255;
        int g = ((colour >> 8) & 0xFF) * mark / 255;
        int b = (colour & 0xFF) * mark / 255;
        return r << 16 | g << 8 | b;
    }

    /**
     * The width and height a PNG file says it is, from its first 24 bytes, before any of it is decoded.
     *
     * @throws IllegalArgumentException when they are not a PNG file's
     */
    public static int[] pngSize(byte[] head) {
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        if (head.length < 24 || !Arrays.equals(Arrays.copyOf(head, 8), signature)
                || head[12] != 'I' || head[13] != 'H' || head[14] != 'D' || head[15] != 'R') {
            throw new IllegalArgumentException("not a PNG file");
        }
        int width = (head[16] & 0xFF) << 24 | (head[17] & 0xFF) << 16 | (head[18] & 0xFF) << 8 | (head[19] & 0xFF);
        int height = (head[20] & 0xFF) << 24 | (head[21] & 0xFF) << 16 | (head[22] & 0xFF) << 8 | (head[23] & 0xFF);
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("a PNG file of " + width + "x" + height);
        }
        return new int[]{width, height};
    }
}
