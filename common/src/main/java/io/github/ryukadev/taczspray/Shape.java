package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A shape a painted finish adds to its gun: a few cubes, drawn on the gun's model where they are put in it, hung on
 * one of its bones so that they go with that bone's animations, with a texture laid over their faces. What fills a
 * glass magazine is one: a box a little smaller than the glass, lit as brightly as a lamp, with a liquid on it.
 *
 * <p>The cubes are drawn in a model editor, as a group named {@code shape_...} under the bone it goes with, and come
 * to the finish's folder as {@code shapes.geo.json} ({@link ShapeModel}); what goes on their faces is the group's
 * item of {@code "shapes"} in {@code finish.json}, written as a tile's texture is ({@link Tiling.Laid}).
 *
 * <p>Everything here comes from a file or from a server, and is checked the same way both times. Whether the gun's
 * model has such a bone only the game knows: that is asked where the game is.
 *
 * @param name     the group's name, {@code shape_xp}
 * @param bone     the bone of the gun's model it hangs on
 * @param cubes    its cubes, 1 to {@value #MAX_CUBES}
 * @param texture  a texture of the game's, {@code minecraft:block/lava_still}; or a picture in the finish's folder
 * @param strip    with a picture of the finish's own, its frames and how they play; null for a texture of the game's.
 *                 On its way to a client before its frames have come, its pixels are not there
 * @param colours  null for the texture's own colours; else 2 to {@value Tiling#MAX_COLOURS} colours, dark to light
 * @param quarters how many quarters of a model unit one of the texture's pixels spans, each way: one of 1, 2, 4, 8,
 *                 12 and 16
 * @param light    the block light it is drawn with at least, 0 to {@value #MAX_LIGHT}: where it is darker, it is drawn
 *                 as lit as this, and where it is lighter, as lit as it is there
 */
public record Shape(String name, String bone, List<Cube> cubes, String texture, @Nullable Tiling.Strip strip,
                    @Nullable int[] colours, int quarters, int light) {
    /** A finish has at most this many. */
    public static final int MAX = 4;
    /** One has at most this many cubes, */
    public static final int MAX_CUBES = 16;
    /** and all of a finish's together at most this many. */
    public static final int MAX_ALL_CUBES = 32;
    public static final int MAX_LIGHT = 15;
    /** A texture's pixel spans a model unit, as a block's does: a block is 16 units and its textures 16 pixels. */
    public static final int DEFAULT_QUARTERS = 4;
    /** No coordinate lies further from the model's origin than this. */
    public static final double MAX_AWAY = Inside.MAX_AWAY;
    /** A cube is at least this thick each way, inflated; and at most {@link #MAX_SIDE}. */
    public static final double MIN_SIDE = 0.01;
    public static final double MAX_SIDE = 64;
    public static final double MAX_INFLATE = 4;
    public static final double MAX_TURN = 360;
    /** A shape's group: {@code shape_}, then lower-case letters, digits and _. */
    public static final Pattern NAME = Pattern.compile("shape_[a-z0-9_]{1,32}");
    /** What a group's name begins with to be a shape at all. */
    public static final String PREFIX = "shape_";
    public static final int MAX_NAME = 38;
    private static final Pattern BONE = Pattern.compile("[A-Za-z0-9_]{1," + Inside.MAX_BONE + "}");
    private static final String EXAMPLE = "{\"shape_xp\": {\"texture\": \"minecraft:block/lava_still\", \"light\": 15}}";

    public Shape {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("bad shape name " + ShapeModel.shown(name));
        }
        if (!BONE.matcher(bone).matches()) {
            throw new IllegalArgumentException(name + " hangs on " + ShapeModel.shown(bone)
                    + ", which is not a bone's name");
        }
        if (bone.startsWith(PREFIX)) {
            throw new IllegalArgumentException(name + " is inside " + bone + ": a shape's group holds cubes only, not "
                    + "other groups");
        }
        if (cubes.isEmpty() || cubes.size() > MAX_CUBES) {
            throw new IllegalArgumentException(name + " has " + cubes.size() + " cubes; a shape has 1 to " + MAX_CUBES);
        }
        cubes = List.copyOf(cubes);
        boolean game = texture.indexOf(':') >= 0;
        if (game ? !Tiling.isGame(texture) : !Tiling.FILE.matcher(texture).matches()) {
            throw new IllegalArgumentException("bad texture " + texture);
        }
        if (game != (strip == null)) {
            throw new IllegalArgumentException(game ? "a texture of the game's plays as the game has it"
                    : "a picture of the finish's own comes with its frames");
        }
        if (colours != null) {
            if (colours.length < 2 || colours.length > Tiling.MAX_COLOURS) {
                throw new IllegalArgumentException("\"colours\" lists 2 to " + Tiling.MAX_COLOURS
                        + " colours, dark to light (leave it out for the texture's own)");
            }
            colours = colours.clone();
            for (int i = 0; i < colours.length; i++) {
                colours[i] &= 0xFFFFFF;
            }
        }
        if (!Tiling.isScale(quarters)) {
            throw new IllegalArgumentException("bad scale of " + quarters + " quarters");
        }
        if (light < 0 || light > MAX_LIGHT) {
            throw new IllegalArgumentException("\"light\" is 0 to " + MAX_LIGHT);
        }
    }

    /** Whether a name can be a bone's of a gun's model, for a shape to hang on: not a shape's group. */
    public static boolean isBone(String name) {
        return BONE.matcher(name).matches() && !name.startsWith(PREFIX);
    }

    /** Whether it takes a texture of the game's, rather than a picture of the finish's own. */
    public boolean game() {
        return strip == null;
    }

    /** {@code "scale"} as {@code finish.json} says it: 0.25, 0.5, 1, 2, 3 or 4. */
    public String scale() {
        return Tiling.scale(quarters);
    }

    /** How many model units one of the texture's pixels spans, each way. */
    public double unitsPerPixel() {
        return quarters / 4.0;
    }

    /** The same, its picture's frames having come, or gone. */
    public Shape withStrip(@Nullable Tiling.Strip other) {
        return new Shape(name, bone, cubes, texture, other, colours, quarters, light);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Shape s && s.name.equals(name) && s.bone.equals(bone) && s.cubes.equals(cubes)
                && s.texture.equals(texture) && Objects.equals(s.strip, strip) && Arrays.equals(s.colours, colours)
                && s.quarters == quarters && s.light == light;
    }

    @Override
    public int hashCode() {
        return ((name.hashCode() * 31 + cubes.hashCode()) * 31 + texture.hashCode()) * 31 + light;
    }

    @Override
    public String toString() {
        return "Shape[" + name + " on " + bone + ", " + cubes.size() + (cubes.size() == 1 ? " cube, " : " cubes, ")
                + texture + (strip == null ? "" : ", " + strip) + (colours == null ? ""
                : ", " + colours.length + " colours") + ", scale " + scale() + ", light " + light + "]";
    }

    /**
     * One of a shape's cubes, as a Bedrock model file has it (as Blockbench writes it): its corner nearest the origin
     * and its size, in model units with y upwards, inflated by {@code inflate} each way, and turned about its pivot by
     * {@code rx}, {@code ry} and {@code rz} degrees, as TaCZ turns the cubes of a gun's model.
     */
    public record Cube(float ox, float oy, float oz, float sx, float sy, float sz, float inflate, float px, float py,
                       float pz, float rx, float ry, float rz) {
        public Cube {
            float[] all = {ox, oy, oz, sx, sy, sz, inflate, px, py, pz, rx, ry, rz};
            for (float v : all) {
                if (!Float.isFinite(v)) {
                    throw new IllegalArgumentException("a cube's numbers are all numbers, and finite");
                }
            }
            for (float at : new float[]{ox, oy, oz, px, py, pz, ox + sx, oy + sy, oz + sz}) {
                if (Math.abs(at) > MAX_AWAY) {
                    throw new IllegalArgumentException("a cube lies " + at + " from the model's origin; within "
                            + (int) MAX_AWAY + " each way");
                }
            }
            if (Math.abs(inflate) > MAX_INFLATE) {
                throw new IllegalArgumentException("a cube's Inflate is " + inflate + "; within " + (int) MAX_INFLATE
                        + " either way");
            }
            for (float side : new float[]{sx + 2 * inflate, sy + 2 * inflate, sz + 2 * inflate}) {
                if (!(side >= MIN_SIDE && side <= MAX_SIDE)) {
                    throw new IllegalArgumentException("a cube is " + side + " thick one way, Inflate taken in; each "
                            + "way it is " + MIN_SIDE + " to " + (int) MAX_SIDE);
                }
            }
            for (float turn : new float[]{rx, ry, rz}) {
                if (Math.abs(turn) > MAX_TURN) {
                    throw new IllegalArgumentException("a cube is turned " + turn + " degrees; within "
                            + (int) MAX_TURN + " either way");
                }
            }
        }

        /** A cube not turned: its pivot is then of no account. */
        public Cube(float ox, float oy, float oz, float sx, float sy, float sz, float inflate) {
            this(ox, oy, oz, sx, sy, sz, inflate, 0, 0, 0, 0, 0, 0);
        }

        public boolean turned() {
            return rx != 0 || ry != 0 || rz != 0;
        }
    }

    /**
     * A shape's item of {@code "shapes"} as {@code finish.json} writes it, before its group's cubes and its picture's
     * frames are read.
     *
     * @param quarters {@code "scale"} in quarters of a model unit; 0 where it does not say
     */
    public record Written(String name, String texture, @Nullable Tiling.Animation animation, @Nullable int[] colours,
                          int quarters, int light) {
        public boolean game() {
            return animation == null;
        }

        /**
         * The shape, its group's cubes and its picture's frames read.
         *
         * @param strip the frames of the picture it names; null for a texture of the game's
         */
        public Shape read(ShapeModel.Group group, @Nullable Tiling.Strip strip) {
            return new Shape(name, group.bone(), group.cubes(), texture, strip, colours,
                    quarters != 0 ? quarters : DEFAULT_QUARTERS, light);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Written w && w.name.equals(name) && w.texture.equals(texture)
                    && Objects.equals(w.animation, animation) && Arrays.equals(w.colours, colours)
                    && w.quarters == quarters && w.light == light;
        }

        @Override
        public int hashCode() {
            return name.hashCode() * 31 + texture.hashCode();
        }
    }

    /**
     * What a finish's folder holds for its shapes: the groups of {@code shapes.geo.json} its {@code "shapes"} lists,
     * by name, the frames of the pictures of its own they take, by the picture's name, and the names of the file's
     * other groups, which are not read.
     */
    public record Folder(Map<String, ShapeModel.Group> groups, Map<String, Tiling.Strip> strips, List<String> others) {
        public static final Folder NONE = new Folder(Map.of(), Map.of());

        public Folder {
            groups = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(groups));
            strips = Map.copyOf(strips);
            others = List.copyOf(others);
        }

        /** A folder whose file has no groups but those read. */
        public Folder(Map<String, ShapeModel.Group> groups, Map<String, Tiling.Strip> strips) {
            this(groups, strips, List.of());
        }
    }

    /**
     * {@code "shapes"} of a {@code finish.json}: {"shape_xp": {"texture", "animation", "colours", "scale", "light"},
     * ...}, at most {@value #MAX}, in the order written.
     *
     * @param reserved the names of the files a finish's folder has for other things, which are no shape's picture
     * @throws IllegalArgumentException when anything in it is not what it may be, in words for its writer
     */
    public static List<Written> parseAll(JsonElement e, Set<String> reserved) {
        if (!e.isJsonObject()) {
            throw new IllegalArgumentException("\"shapes\" is {\"shape_...\": {...}}, each shape by the name of its "
                    + "group in Blockbench: " + EXAMPLE);
        }
        JsonObject all = e.getAsJsonObject();
        if (all.size() > MAX) {
            throw new IllegalArgumentException("\"shapes\" lists at most " + MAX + " shapes");
        }
        List<Written> out = new ArrayList<>();
        Map<String, Tiling.Animation> played = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : all.entrySet()) {
            String name = entry.getKey();
            String where = "\"shapes\": " + ShapeModel.shown(name);
            if (!NAME.matcher(name).matches()) {
                throw new IllegalArgumentException(where + ": a shape is named as its group in Blockbench is, shape_ "
                        + "then lower-case letters, digits and _ (up to 32 of them), like shape_xp");
            }
            if (!entry.getValue().isJsonObject() || !entry.getValue().getAsJsonObject().has("texture")) {
                throw new IllegalArgumentException(where + " is {\"texture\": what goes on its faces, like "
                        + "minecraft:block/lava_still}");
            }
            JsonObject json = entry.getValue().getAsJsonObject();
            Tiling.Laid laid = Tiling.parseLaid(json, where, reserved);
            int light = json.has("light") ? Tiling.whole(json.get("light"), where + ": \"light\"", 0, MAX_LIGHT) : 0;
            if (!laid.game()) {
                Tiling.Animation before = played.putIfAbsent(laid.texture(), laid.animation());
                if (before != null && !before.equals(laid.animation())) {
                    throw new IllegalArgumentException("\"shapes\": two shapes take " + laid.texture() + " with "
                            + "another \"animation\" each; a picture plays one way, so give both the same "
                            + "\"animation\"");
                }
            }
            out.add(new Written(name, laid.texture(), laid.animation(), laid.colours(), laid.quarters(), light));
        }
        return List.copyOf(out);
    }

    /**
     * The shapes {@code finish.json} lists, each with its group's cubes from {@code shapes.geo.json}.
     *
     * @param groups the groups {@code shapes.geo.json} has, by name
     * @param strips the frames of the pictures of the finish's own they take, by the picture's name
     * @throws IllegalArgumentException when one has no group, or its picture's frames are not among them
     */
    public static List<Shape> read(List<Written> written, Map<String, ShapeModel.Group> groups,
                                   Map<String, Tiling.Strip> strips) {
        return read(written, groups, strips, List.of());
    }

    /**
     * The same where the file has other groups too, which are named when one listed is not there.
     *
     * @param others the names of the file's groups {@code finish.json} does not list
     */
    public static List<Shape> read(List<Written> written, Map<String, ShapeModel.Group> groups,
                                   Map<String, Tiling.Strip> strips, List<String> others) {
        List<Shape> out = new ArrayList<>();
        java.util.Set<String> all = new java.util.LinkedHashSet<>(groups.keySet());
        all.addAll(others);
        for (Written w : written) {
            ShapeModel.Group group = groups.get(w.name());
            if (group == null) {
                String meant = Words.meant(w.name(), all);
                throw new Ungrouped("\"shapes\": " + w.name() + " is not a group in the model ("
                        + ShapeModel.FILE + (all.isEmpty() ? " has none" : " has " + String.join(", ", all)) + ")"
                        + (meant != null ? ". The closest name is " + meant
                        : ". Make a group of that name in Blockbench, under the part it goes with, and save the "
                        + "model"));
            }
            Tiling.Strip strip = null;
            if (!w.game()) {
                strip = strips.get(w.texture());
                if (strip == null) {
                    throw new Tiling.Unread(w.texture() + " did not read");
                }
            }
            out.add(w.read(group, strip));
        }
        return List.copyOf(out);
    }

    /** A shape {@code finish.json} lists whose group the model does not have. */
    public static final class Ungrouped extends IllegalArgumentException {
        public Ungrouped(String message) {
            super(message);
        }
    }

    /**
     * @throws IllegalArgumentException when shapes are more than a finish may have, together or one by one, or two
     *                                  have one name
     */
    public static void checkAll(List<Shape> shapes) {
        if (shapes.size() > MAX) {
            throw new IllegalArgumentException("at most " + MAX + " shapes");
        }
        int cubes = 0;
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Shape s : shapes) {
            cubes += s.cubes().size();
            if (!names.add(s.name())) {
                throw new IllegalArgumentException("two shapes are called " + s.name());
            }
        }
        if (cubes > MAX_ALL_CUBES) {
            throw new IllegalArgumentException("the shapes have " + cubes + " cubes together; at most "
                    + MAX_ALL_CUBES);
        }
    }
}
