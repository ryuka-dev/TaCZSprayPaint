package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One of a painted finish's tiles, an item of {@code "tiles"} in its {@code finish.json}: the pixels a picture of
 * marks picks out of the paint take, frame by frame, the colours of a texture laid edge to edge over them. The texture
 * is one of the game's ({@code minecraft:block/lava_still}: read by each client from its own resources, so that a
 * resource pack's lava is the tile's too, and played as its own {@code .mcmeta} says) or a picture of frames one under
 * another in the finish's folder, played as the item's {@code "animation"} says. A tile may lay the texture's light
 * and dark on colours of its own: an experience liquid is lava's frames in green.
 *
 * @param marks    the picture of marks in the finish's folder that picks out its pixels ({@code lava.png})
 * @param texture  a texture of the game's, {@code minecraft:block/lava_still}; or a picture in the finish's folder,
 *                 {@code flow.png}
 * @param strip    with a picture of the finish's own, its frames and how they play; null for a texture of the game's.
 *                 On its way to a client before its frames have come, its pixels are not there
 * @param colours  null for the texture's own colours; else 2 to {@value #MAX_COLOURS} colours, {@code 0xRRGGBB}, dark
 *                 to light, that the texture's light and dark are laid on
 * @param quarters how many quarters of one of the gun's texture's pixels one of the texture's spans, each way: one of
 *                 1, 2, 4, 8, 12 and 16
 */
public record Tiling(String marks, String texture, @Nullable Strip strip, @Nullable int[] colours, int quarters) {
    /** A finish has at most this many. */
    public static final int MAX = 4;
    public static final int MAX_COLOURS = 16;
    /** A texture's name is at most this long. */
    public static final int MAX_TEXTURE = 128;
    /**
     * A texture of the game's, as a block model names it: a namespace, then a path of one or more parts, none of them
     * empty. No part of it is {@code ..} or holds it ({@link #isGame}).
     */
    public static final Pattern GAME = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*");
    /** A picture in the finish's folder: a picture of marks, or of frames. */
    public static final Pattern FILE = Pattern.compile("[a-z0-9_]{1,40}\\.png");
    /**
     * A texture of the game's is as large on the gun as on a block: a pixel of the gun's texture is half a model unit,
     * so a block texture's pixel, a whole one, takes two of them each way.
     */
    public static final int GAME_QUARTERS = 8;
    private static final Pattern COLOUR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final int[] SCALES = {1, 2, 4, 8, 12, 16};
    private static final String GAME_EXAMPLE = "minecraft:block/lava_still";

    public Tiling {
        if (!FILE.matcher(marks).matches()) {
            throw new IllegalArgumentException("\"marks\" is a picture in the finish's folder, like lava.png");
        }
        boolean game = texture.indexOf(':') >= 0;
        if (game ? !isGame(texture) : !FILE.matcher(texture).matches()) {
            throw new IllegalArgumentException("bad texture " + texture);
        }
        if (game != (strip == null)) {
            throw new IllegalArgumentException(game ? "a texture of the game's plays as the game has it"
                    : "a picture of the finish's own comes with its frames");
        }
        if (colours != null) {
            if (colours.length < 2 || colours.length > MAX_COLOURS) {
                throw new IllegalArgumentException("\"colours\" lists 2 to " + MAX_COLOURS
                        + " colours, dark to light (leave it out for the texture's own)");
            }
            colours = colours.clone();
            for (int i = 0; i < colours.length; i++) {
                colours[i] &= 0xFFFFFF;
            }
        }
        if (Arrays.stream(SCALES).noneMatch(q -> q == quarters)) {
            throw new IllegalArgumentException("bad scale of " + quarters + " quarters");
        }
    }

    /** Whether it is a texture of the game's, rather than a picture of the finish's own. */
    public boolean game() {
        return strip == null;
    }

    /** {@code "scale"} as {@code finish.json} says it: 0.25, 0.5, 1, 2, 3 or 4. */
    public String scale() {
        return quarters % 4 == 0 ? String.valueOf(quarters / 4) : quarters == 2 ? "0.5" : "0.25";
    }

    /**
     * How many of the picture's pixels one of the texture's spans, each way, on a picture {@code times} the size of
     * the gun's texture.
     *
     * @throws IllegalArgumentException when that is not a whole number
     */
    public int step(int times) {
        if (quarters * times % 4 != 0) {
            throw new IllegalArgumentException("\"scale\" " + scale() + " of the tile " + marks + " marks would make "
                    + "one of the texture's pixels a part of one of " + CustomFinish.PAINT + "'s ("
                    + (times == 1 ? "it is the gun's texture's size" : "it is " + times + " times the gun's texture")
                    + "): \"scale\" is " + (times == 1 ? "1, 2, 3 or 4" : "0.5, 1, 2, 3 or 4") + " here");
        }
        return quarters * times / 4;
    }

    /** The same, its picture's frames having come, or gone. */
    public Tiling withStrip(@Nullable Strip other) {
        return new Tiling(marks, texture, other, colours, quarters);
    }

    /** Whether a name is one of a texture of the game's, as a block model names it: {@link #GAME}, no {@code ..}. */
    public static boolean isGame(String texture) {
        return texture.length() <= MAX_TEXTURE && GAME.matcher(texture).matches() && !texture.contains("..");
    }

    /** The game's resource of a texture of the game's: {@code minecraft:textures/block/lava_still.png}. */
    public static String resource(String texture) {
        int colon = texture.indexOf(':');
        return texture.substring(0, colon + 1) + "textures/" + texture.substring(colon + 1) + ".png";
    }

    /**
     * A colour of a list running dark to light at a place along it, 0 for the darkest to 1 for the lightest, between
     * two of them where it falls between; {@code 0xRRGGBB}.
     */
    public static int colourAt(int[] colours, double t) {
        double at = Math.max(0, Math.min(1, t)) * (colours.length - 1);
        int i = Math.min((int) at, colours.length - 2);
        return Picture.mix(colours[i], colours[i + 1], at - i) & 0xFFFFFF;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Tiling other && other.marks.equals(marks) && other.texture.equals(texture)
                && java.util.Objects.equals(other.strip, strip) && Arrays.equals(other.colours, colours)
                && other.quarters == quarters;
    }

    @Override
    public int hashCode() {
        return ((marks.hashCode() * 31 + texture.hashCode()) * 31 + Arrays.hashCode(colours)) * 31 + quarters;
    }

    @Override
    public String toString() {
        return "Tiling[" + marks + ", " + texture + (strip == null ? "" : ", " + strip) + (colours == null ? ""
                : ", " + colours.length + " colours") + ", scale " + scale() + "]";
    }

    /**
     * A picture's frames as a tile takes them, and how they play: frame by frame, each {@code width} by
     * {@code height}, in the order and for the ticks {@code finish.json}'s {@code "animation"} says.
     *
     * @param frameTime   ticks a frame, where the order does not say
     * @param order       which frame each step shows; empty for every frame in turn
     * @param ticks       for how many ticks each step shows, as {@code order}
     * @param size        how many bytes the frames are, packed
     * @param packed      the frames' pixels, ARGB row by row one frame after another, deflated; null while they are on
     *                    their way. Not to be changed
     */
    public record Strip(int width, int height, int count, int frameTime, boolean interpolate, int[] order,
                        int[] ticks, int size, @Nullable byte[] packed) {
        public static final int MAX_SIDE = 64;
        public static final int MAX_FRAMES = 64;
        /** The order lists at most this many steps. */
        public static final int MAX_STEPS = 128;
        public static final int MAX_TICKS = 600;
        /** All of a finish's own frames together have at most this many pixels, as an icon's. */
        public static final int MAX_PIXELS = Icon.MAX_PIXELS;
        /** Packed, a strip is at most this many bytes: as many as its pixels unpacked, and what packing adds. */
        public static final int MAX_PACKED = MAX_PIXELS * 4 + 4096;

        public Strip {
            if (width < 1 || width > MAX_SIDE || height < 1 || height > MAX_SIDE) {
                throw new IllegalArgumentException("a frame is 1 to " + MAX_SIDE + " pixels a side, not " + width
                        + "x" + height);
            }
            if (count < 1 || count > MAX_FRAMES || (long) width * height * count > MAX_PIXELS) {
                throw new IllegalArgumentException(count + " frames of " + width + "x" + height + ": at most "
                        + MAX_FRAMES + " frames, and " + MAX_PIXELS + " pixels together");
            }
            if (frameTime < 1 || frameTime > MAX_TICKS) {
                throw new IllegalArgumentException("\"frametime\" is 1 to " + MAX_TICKS + " ticks");
            }
            if (order.length != ticks.length || order.length > MAX_STEPS) {
                throw new IllegalArgumentException("\"frames\" lists at most " + MAX_STEPS + " frames");
            }
            order = order.clone();
            ticks = ticks.clone();
            for (int i = 0; i < order.length; i++) {
                if (order[i] < 0 || order[i] >= count) {
                    throw new IllegalArgumentException("\"frames\" names frame " + order[i] + "; the picture has "
                            + count + (count == 1 ? " frame" : " frames") + ", 0 to " + (count - 1));
                }
                if (ticks[i] < 1 || ticks[i] > MAX_TICKS) {
                    throw new IllegalArgumentException("a frame's \"time\" is 1 to " + MAX_TICKS + " ticks");
                }
            }
            if (size < 1 || size > MAX_PACKED || (packed != null && packed.length != size)) {
                throw new IllegalArgumentException("bad frames of " + size + " bytes");
            }
        }

        /** Frames of these pixels, ARGB row by row one frame after another, packed. */
        public static Strip of(int width, int height, int count, int frameTime, boolean interpolate, int[] order,
                               int[] ticks, int[] argb) {
            if (argb.length != width * height * count) {
                throw new IllegalArgumentException("the frames' pixels are not " + count + " of " + width + "x"
                        + height);
            }
            byte[] raw = new byte[argb.length * 4];
            for (int i = 0; i < argb.length; i++) {
                raw[i * 4] = (byte) (argb[i] >>> 24);
                raw[i * 4 + 1] = (byte) (argb[i] >>> 16);
                raw[i * 4 + 2] = (byte) (argb[i] >>> 8);
                raw[i * 4 + 3] = (byte) argb[i];
            }
            byte[] packed = Picture.deflate(raw);
            return new Strip(width, height, count, frameTime, interpolate, order, ticks, packed.length, packed);
        }

        public long pixels() {
            return (long) width * height * count;
        }

        /**
         * The frames' pixels, ARGB row by row one frame after another.
         *
         * @throws IllegalArgumentException when they are not here, or are not exactly that many
         */
        public int[] argb() {
            if (packed == null) {
                throw new IllegalArgumentException("the frames have not come");
            }
            int n = (int) pixels();
            byte[] raw = Picture.inflate(packed, n * 4, "the frames' data", count + " frames of " + width + "x"
                    + height);
            int[] argb = new int[n];
            for (int i = 0; i < n; i++) {
                argb[i] = (raw[i * 4] & 0xFF) << 24 | (raw[i * 4 + 1] & 0xFF) << 16 | (raw[i * 4 + 2] & 0xFF) << 8
                        | (raw[i * 4 + 3] & 0xFF);
            }
            return argb;
        }

        /** The same without its pixels, as it is said to be coming; or with these, as they came. */
        public Strip withPacked(@Nullable byte[] bytes) {
            return new Strip(width, height, count, frameTime, interpolate, order, ticks, size, bytes);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Strip s && s.width == width && s.height == height && s.count == count
                    && s.frameTime == frameTime && s.interpolate == interpolate && Arrays.equals(s.order, order)
                    && Arrays.equals(s.ticks, ticks) && s.size == size && Arrays.equals(s.packed, packed);
        }

        @Override
        public int hashCode() {
            return ((width * 31 + height) * 31 + count) * 31 + Arrays.hashCode(order);
        }

        @Override
        public String toString() {
            return count + (count == 1 ? " frame" : " frames") + " of " + width + "x" + height;
        }
    }

    /**
     * {@code "animation"} of an item of {@code "tiles"}, as the {@code "animation"} of a texture's {@code .mcmeta}
     * says it: how a picture's frames play and, where it says, how large one is.
     *
     * @param order which frame each step shows; empty for every frame in turn
     * @param ticks for how many ticks each step shows, as {@code order}
     * @param width a frame's width; 0 where it does not say
     * @param still whether there is no {@code "animation"} at all: the whole picture is then one frame, which does
     *              not move
     */
    public record Animation(int frameTime, boolean interpolate, int[] order, int[] ticks, int width, int height,
                            boolean still) {
        /** A picture without {@code "animation"}: one frame, the whole of it. */
        public static final Animation STILL = new Animation(1, false, new int[0], new int[0], 0, 0, true);

        public Animation(int frameTime, boolean interpolate, int[] order, int[] ticks, int width, int height) {
            this(frameTime, interpolate, order, ticks, width, height, false);
        }

        static Animation parse(JsonElement e, String where) {
            if (!e.isJsonObject()) {
                throw new IllegalArgumentException(where + ": \"animation\" is {\"frametime\": ..., \"frames\": [...]}"
                        + ", as in a texture's .mcmeta");
            }
            JsonObject json = e.getAsJsonObject();
            if (json.has("animation") && json.get("animation").isJsonObject()) {
                throw new IllegalArgumentException(where + ": \"animation\" holds another \"animation\": paste only "
                        + "what is inside the .mcmeta's \"animation\": {\"frametime\": 2}, not {\"animation\": "
                        + "{\"frametime\": 2}}");
            }
            int frameTime = json.has("frametime") ? whole(json.get("frametime"), where + ": \"frametime\"", 1,
                    Strip.MAX_TICKS) : 1;
            boolean interpolate = json.has("interpolate")
                    && CustomFinish.yesNo(json.get("interpolate"), where + ": \"interpolate\"");
            int width = json.has("width") ? whole(json.get("width"), where + ": \"width\"", 1, Strip.MAX_SIDE) : 0;
            int height = json.has("height") ? whole(json.get("height"), where + ": \"height\"", 1, Strip.MAX_SIDE)
                    : 0;
            int[] order = new int[0];
            int[] ticks = new int[0];
            if (json.has("frames")) {
                if (!json.get("frames").isJsonArray()) {
                    throw new IllegalArgumentException(where + ": \"frames\" is a list: [0, 1, {\"index\": 2, "
                            + "\"time\": 10}]");
                }
                JsonArray frames = json.getAsJsonArray("frames");
                if (frames.size() > Strip.MAX_STEPS) {
                    throw new IllegalArgumentException(where + ": \"frames\" lists at most " + Strip.MAX_STEPS
                            + " frames");
                }
                order = new int[frames.size()];
                ticks = new int[frames.size()];
                for (int i = 0; i < order.length; i++) {
                    JsonElement f = frames.get(i);
                    if (f.isJsonObject()) {
                        JsonObject o = f.getAsJsonObject();
                        if (!o.has("index")) {
                            throw new IllegalArgumentException(where + ": a frame of \"frames\" written as {} needs "
                                    + "\"index\"");
                        }
                        order[i] = whole(o.get("index"), where + ": \"index\"", 0, Strip.MAX_FRAMES - 1);
                        ticks[i] = o.has("time") ? whole(o.get("time"), where + ": \"time\"", 1, Strip.MAX_TICKS)
                                : frameTime;
                    } else {
                        order[i] = whole(f, where + ": a frame of \"frames\"", 0, Strip.MAX_FRAMES - 1);
                        ticks[i] = frameTime;
                    }
                }
            }
            return new Animation(frameTime, interpolate, order, ticks, width, height);
        }

        /**
         * The size of a frame of a picture of this size: without {@code "animation"} the whole picture; else what is
         * said, the picture's width or height where only the other is, and where neither is a square as wide as the
         * picture, frames one under another.
         */
        public int[] frameSize(int imageWidth, int imageHeight) {
            if (still) {
                return new int[]{imageWidth, imageHeight};
            }
            if (width > 0) {
                return new int[]{width, height > 0 ? height : imageHeight};
            }
            if (height > 0) {
                return new int[]{imageWidth, height};
            }
            return new int[]{imageWidth, imageWidth};
        }

        /**
         * A picture's frames as this says they play.
         *
         * @param argb the picture, ARGB row by row: its frames left to right, then top to bottom
         * @throws IllegalArgumentException when the frames do not fill the picture, or are too many or too large
         */
        public Strip strip(int[] argb, int imageWidth, int imageHeight) {
            int[] frame = frameSize(imageWidth, imageHeight);
            int fw = frame[0];
            int fh = frame[1];
            if (fw < 1 || fh < 1 || imageWidth % fw != 0 || imageHeight % fh != 0) {
                if (width == 0 && height == 0) {
                    throw new IllegalArgumentException("it is " + imageWidth + "x" + imageHeight + ": with "
                            + "\"animation\" and no \"width\" or \"height\" in it, a frame is a square as wide as "
                            + "the picture, frames one under another, so its height is a whole number of times "
                            + imageWidth);
                }
                throw new IllegalArgumentException("frames of " + fw + "x" + fh + " do not fill the picture, which is "
                        + imageWidth + "x" + imageHeight);
            }
            int across = imageWidth / fw;
            int count = across * (imageHeight / fh);
            if (fw > Strip.MAX_SIDE || fh > Strip.MAX_SIDE || count > Strip.MAX_FRAMES) {
                throw new IllegalArgumentException(count + " frames of " + fw + "x" + fh + ": a frame is at most "
                        + Strip.MAX_SIDE + " pixels a side, and there are at most " + Strip.MAX_FRAMES + " frames");
            }
            int[] frames = new int[argb.length];
            int per = fw * fh;
            for (int f = 0; f < count; f++) {
                int fx = (f % across) * fw;
                int fy = (f / across) * fh;
                for (int y = 0; y < fh; y++) {
                    System.arraycopy(argb, (fy + y) * imageWidth + fx, frames, f * per + y * fw, fw);
                }
            }
            return Strip.of(fw, fh, count, frameTime, interpolate, order, ticks, frames);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Animation a && a.frameTime == frameTime && a.interpolate == interpolate
                    && Arrays.equals(a.order, order) && Arrays.equals(a.ticks, ticks) && a.width == width
                    && a.height == height && a.still == still;
        }

        @Override
        public int hashCode() {
            return (frameTime * 31 + Arrays.hashCode(order)) * 31 + width;
        }
    }

    /**
     * An item of {@code "tiles"} as {@code finish.json} writes it, before the pictures it names are read.
     *
     * @param animation for a picture of the finish's own, how its frames play; null for a texture of the game's,
     *                  which plays as the game has it
     * @param quarters  {@code "scale"} in quarters; 0 where it does not say
     */
    public record Written(String marks, String texture, @Nullable Animation animation, @Nullable int[] colours,
                          int quarters) {
        public boolean game() {
            return animation == null;
        }

        /**
         * The tile, its picture's frames read, on a picture {@code times} the size of the gun's texture. A scale that
         * is not said is a texture of the game's as large as on a block, and a picture of the finish's own pixel for
         * pixel with {@code paint.png}.
         *
         * @param strip the frames of the picture it names; null for a texture of the game's
         * @throws IllegalArgumentException when its scale does not come to whole pixels of {@code paint.png}
         */
        public Tiling read(@Nullable Strip strip, int times) {
            int q = quarters != 0 ? quarters : game() ? GAME_QUARTERS : 4 / times;
            Tiling t = new Tiling(marks, texture, strip, colours, q);
            t.step(times);
            return t;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Written w && w.marks.equals(marks) && w.texture.equals(texture)
                    && java.util.Objects.equals(w.animation, animation) && Arrays.equals(w.colours, colours)
                    && w.quarters == quarters;
        }

        @Override
        public int hashCode() {
            return marks.hashCode() * 31 + texture.hashCode();
        }
    }

    /**
     * What a finish's folder holds for its tiles: how many times the gun's texture its painting is, and the frames of
     * each item's picture of its own, as the items are listed (null for a texture of the game's, and for a picture
     * that did not read).
     */
    public record Folder(int times, List<Strip> strips) {
        public Folder {
            if (times != 1 && times != 2 && times != 4) {
                throw new IllegalArgumentException("a painting is 1, 2 or 4 times the gun's texture");
            }
            strips = java.util.Collections.unmodifiableList(new ArrayList<>(strips));
        }

        /**
         * The tiles, with the frames read for them.
         *
         * @throws Unread when a picture of frames one of them names is not among them
         */
        public List<Tiling> read(List<Written> written) {
            List<Tiling> out = new ArrayList<>();
            for (int i = 0; i < written.size(); i++) {
                Written w = written.get(i);
                Strip strip = i < strips.size() ? strips.get(i) : null;
                if (!w.game() && strip == null) {
                    throw new Unread(w.texture() + " did not read");
                }
                out.add(w.read(w.game() ? null : strip, times));
            }
            return List.copyOf(out);
        }
    }

    /**
     * A tile has nothing to show: a picture it names did not read, or its marks are on none of the paint. Where the
     * picture's own reading was said, this is not said again.
     */
    public static final class Unread extends IllegalArgumentException {
        public Unread(String message) {
            super("\"tiles\": " + message);
        }
    }

    /**
     * {@code "tiles"} of a {@code finish.json}: [{"marks", "texture", "animation", "colours", "scale"}, ...], at most
     * {@value #MAX}.
     *
     * @param reserved the names of the files a finish's folder has for other things ({@code paint.png}), which are
     *                 no tile's
     * @throws IllegalArgumentException when anything in it is not what it may be, in words for its writer
     */
    public static List<Written> parseAll(JsonElement e, Set<String> reserved) {
        if (!e.isJsonArray()) {
            throw new IllegalArgumentException("\"tiles\" is a list: [{\"marks\": \"lava.png\", \"texture\": \""
                    + GAME_EXAMPLE + "\"}]");
        }
        JsonArray all = e.getAsJsonArray();
        if (all.size() > MAX) {
            throw new IllegalArgumentException("\"tiles\" lists at most " + MAX + " tiles");
        }
        List<Written> out = new ArrayList<>();
        Set<String> marks = new HashSet<>();
        for (int i = 0; i < all.size(); i++) {
            Written w = parse(all.get(i), "tile " + (i + 1) + " of \"tiles\"", reserved);
            if (!marks.add(w.marks())) {
                throw new IllegalArgumentException("tile " + (i + 1) + " of \"tiles\": " + w.marks() + " is the "
                        + "\"marks\" of another tile as well; each tile has a picture of marks of its own");
            }
            out.add(w);
        }
        java.util.Map<String, Animation> played = new java.util.HashMap<>();
        for (Written w : out) {
            if (w.game()) {
                continue;
            }
            if (marks.contains(w.texture())) {
                throw new IllegalArgumentException("\"tiles\": " + w.texture() + " is a picture of marks and of frames "
                        + "both; give the two pictures names of their own");
            }
            Animation before = played.putIfAbsent(w.texture(), w.animation());
            if (before != null && !before.equals(w.animation())) {
                throw new IllegalArgumentException("\"tiles\": two tiles take " + w.texture() + " with another "
                        + "\"animation\" each; a picture plays one way, so give both the same \"animation\"");
            }
        }
        return List.copyOf(out);
    }

    private static Written parse(JsonElement e, String where, Set<String> reserved) {
        if (!e.isJsonObject()) {
            throw new IllegalArgumentException(where + " is {\"marks\": \"lava.png\", \"texture\": \"" + GAME_EXAMPLE
                    + "\"}");
        }
        JsonObject json = e.getAsJsonObject();
        if (!json.has("marks") || !json.has("texture")) {
            throw new IllegalArgumentException(where + " needs \"marks\" (the picture in the finish's folder that marks "
                    + "where it goes) and \"texture\" (what goes there, like " + GAME_EXAMPLE + ")");
        }
        String marks = json.get("marks").getAsString();
        fileName(marks, where + ": \"marks\"", reserved);
        Laid laid = parseLaid(json, where, reserved);
        return new Written(marks, laid.texture(), laid.animation(), laid.colours(), laid.quarters());
    }

    /**
     * What is laid on something, as {@code finish.json} writes it for a tile and for a shape alike: the texture, how
     * the frames of a picture of the finish's own play (null for a texture of the game's), the colours it is laid on
     * (null for its own) and {@code "scale"} in quarters, 0 where it does not say. What a quarter is a quarter of is
     * the tile's or the shape's to say.
     */
    public record Laid(String texture, @Nullable Animation animation, @Nullable int[] colours, int quarters) {
        public boolean game() {
            return animation == null;
        }
    }

    /**
     * {@code "texture"}, {@code "animation"}, {@code "colours"} and {@code "scale"} of an object that has
     * {@code "texture"}.
     *
     * @param where what it is, to begin what is said of it ({@code tile 1 of "tiles"})
     */
    public static Laid parseLaid(JsonObject json, String where, Set<String> reserved) {
        String texture = json.get("texture").getAsString();
        Animation animation = null;
        if (texture.indexOf(':') >= 0) {
            texture = gameTexture(texture, where);
        } else if (texture.endsWith(".png")) {
            fileName(texture, where + ": \"texture\"", reserved);
            animation = json.has("animation") ? Animation.parse(json.get("animation"), where) : Animation.STILL;
        } else {
            throw new IllegalArgumentException(where + ": \"texture\" " + texture + " is neither a texture of the "
                    + "game's nor a picture of the finish's own. A texture of the game's is written with its "
                    + "namespace, like " + GAME_EXAMPLE + "; a picture in the finish's folder by its file's name, "
                    + "like flow.png");
        }
        // "animation" beside a texture of the game's does nothing: that is remarked on where the file is read
        int[] colours = null;
        if (json.has("colours")) {
            if (!json.get("colours").isJsonArray()) {
                throw new IllegalArgumentException(where + ": \"colours\" is a list: [\"#RRGGBB\", ...], dark to "
                        + "light");
            }
            JsonArray list = json.getAsJsonArray("colours");
            if (list.size() < 2 || list.size() > MAX_COLOURS) {
                throw new IllegalArgumentException(where + ": \"colours\" lists 2 to " + MAX_COLOURS + " colours, dark "
                        + "to light (leave it out for the texture's own)");
            }
            colours = new int[list.size()];
            for (int i = 0; i < colours.length; i++) {
                String c = list.get(i).getAsString();
                if (!COLOUR.matcher(c).matches()) {
                    throw new IllegalArgumentException(where + ": \"colours\": " + c + " is not a colour like "
                            + "\"#3E816B\"");
                }
                colours[i] = Integer.parseInt(c.substring(1), 16);
            }
        }
        int quarters = 0;
        if (json.has("scale")) {
            double scale = json.get("scale").getAsDouble();
            double q = scale * 4;
            if (q != Math.rint(q) || Arrays.stream(SCALES).noneMatch(s -> s == q)) {
                throw new IllegalArgumentException(where + ": \"scale\" is 0.25, 0.5, 1, 2, 3 or 4, not "
                        + json.get("scale"));
            }
            quarters = (int) q;
        }
        return new Laid(texture, animation, colours, quarters);
    }

    /** Whether a number of quarters is one {@code "scale"} may be: 0.25, 0.5, 1, 2, 3 or 4. */
    public static boolean isScale(int quarters) {
        return Arrays.stream(SCALES).anyMatch(q -> q == quarters);
    }

    /** {@code "scale"} as {@code finish.json} says it, from quarters. */
    public static String scale(int quarters) {
        return quarters % 4 == 0 ? String.valueOf(quarters / 4) : quarters == 2 ? "0.5" : "0.25";
    }

    private static void fileName(String name, String where, Set<String> reserved) {
        if (!FILE.matcher(name).matches()) {
            throw new IllegalArgumentException(where + " is a picture in the finish's folder, its name lower-case "
                    + "letters, digits and _ then .png, like lava.png; not " + name);
        }
        if (reserved.contains(name)) {
            throw new IllegalArgumentException(where + ": " + name + " is the finish's folder's for something else; "
                    + "give the picture another name");
        }
    }

    /**
     * A texture of the game's as a block model names it: written as the file in a resource pack
     * ({@code minecraft:textures/block/lava_still.png}), or with {@code .png} after its name, it is taken as the same.
     */
    private static String gameTexture(String texture, String where) {
        int colon = texture.indexOf(':');
        String path = texture.substring(colon + 1);
        if (path.startsWith("textures/") && path.endsWith(".png")) {
            texture = texture.substring(0, colon + 1) + path.substring("textures/".length(), path.length() - 4);
        } else if (path.endsWith(".png")) {
            texture = texture.substring(0, texture.length() - 4);
        }
        if (!isGame(texture)) {
            throw new IllegalArgumentException(where + ": \"texture\" " + texture + " is not a texture's name. A "
                    + "texture of the game's is written like " + GAME_EXAMPLE + ", lower-case");
        }
        return texture;
    }

    /** A whole number of a field, from {@code min} to {@code max}. */
    static int whole(JsonElement e, String what, int min, int max) {
        double v = e.getAsDouble();
        if (v != Math.rint(v) || v < min || v > max) {
            throw new IllegalArgumentException(what + " is a whole number, " + min + " to " + max + ", not " + e);
        }
        return (int) v;
    }
}
