package io.github.ryukadev.taczspray;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code shapes.geo.json} in a painted finish's folder: the groups a finish's shapes are made of ({@link Shape}), as a
 * Bedrock model file with only those groups in it. A group is named {@code shape_...}, names the bone of the gun's
 * model it hangs on as its parent, and holds cubes; it is not turned itself and holds no other groups.
 *
 * <p>Nobody writes it by hand: the studio takes the groups out of the gun's model as Blockbench saves it
 * ({@link #extract}). Only the fields read here are read; the cubes' UV, and anything else an editor writes, is
 * passed over.
 */
public final class ShapeModel {
    public static final String FILE = "shapes.geo.json";
    /** The file is at most this large. */
    public static final int MAX_FILE = 64 << 10;

    /**
     * One shape's group.
     *
     * @param name  {@code shape_...}
     * @param bone  the bone of the gun's model it hangs on
     * @param cubes its cubes
     */
    public record Group(String name, String bone, List<Shape.Cube> cubes) {
        public Group {
            cubes = List.copyOf(cubes);
        }
    }

    /**
     * What the file holds for a finish whose {@code finish.json} lists some of its groups.
     *
     * @param groups the groups listed, each read and checked, by name, in the order the file has them
     * @param others the names of the file's other groups, which are not drawn and so are not checked; each once
     */
    public record Read(Map<String, Group> groups, List<String> others) {
        public Read {
            groups = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(groups));
            others = List.copyOf(others);
        }

        public static final Read NONE = new Read(Map.of(), List.of());
    }

    /** At most this much of a name a file gives is said back. */
    private static final int SHOWN = 64;

    private ShapeModel() {
    }

    /**
     * Every group of the file, each read and checked, by name, in the order it has them.
     *
     * @param bytes the file
     * @throws IllegalArgumentException when it is too large, not such a file, or a group or cube in it is not what it
     *                                  may be; in words for whoever made it, naming the group
     */
    public static Map<String, Group> read(byte[] bytes) {
        return read(bytes, null).groups();
    }

    /**
     * The groups of the file a finish's {@code finish.json} lists, each read and checked; the others are only named.
     * A group a finish does not draw is no reason to refuse it, whatever is wrong with it.
     *
     * @param bytes  the file
     * @param wanted the names of the groups {@code "shapes"} lists; null for every group the file has
     * @throws IllegalArgumentException when it is too large, not such a file, or a group or cube wanted is not what it
     *                                  may be; in words for whoever made it, naming the group
     */
    public static Read read(byte[] bytes, @Nullable Set<String> wanted) {
        if (bytes.length > MAX_FILE) {
            throw new IllegalArgumentException(FILE + " is over " + (MAX_FILE >> 10) + " KiB");
        }
        JsonArray bones;
        try {
            JsonElement file = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            bones = file.getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                    .getAsJsonArray("bones");
            if (bones == null) {
                throw new IllegalArgumentException("no bones");
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(FILE + " is not a model file with groups in it; save the model in "
                    + "Blockbench again to have it written afresh");
        }
        if (wanted == null && bones.size() > Shape.MAX) {
            throw new IllegalArgumentException(FILE + " has " + bones.size() + " groups; the shapes are at most "
                    + Shape.MAX);
        }
        Set<String> names = new HashSet<>();
        for (JsonElement e : bones) {
            String name = e.isJsonObject() ? lenient(e.getAsJsonObject(), "name") : null;
            if (name != null) {
                names.add(name);
            }
        }
        Map<String, Group> out = new LinkedHashMap<>();
        Set<String> others = new java.util.LinkedHashSet<>();
        int all = 0;
        for (JsonElement e : bones) {
            if (wanted != null) {
                String name = e.isJsonObject() ? lenient(e.getAsJsonObject(), "name") : null;
                if (name == null) {
                    // no group a finish could list, nor one to name
                    continue;
                }
                if (!wanted.contains(name)) {
                    others.add(shown(name));
                    continue;
                }
            }
            Group g = group(e, names);
            if (out.put(g.name(), g) != null) {
                throw new IllegalArgumentException("two groups are called " + g.name() + "; give each shape a name of "
                        + "its own");
            }
            all += g.cubes().size();
        }
        if (all > Shape.MAX_ALL_CUBES) {
            throw new IllegalArgumentException("the shapes' groups have " + all + " cubes together; at most "
                    + Shape.MAX_ALL_CUBES);
        }
        return new Read(out, List.copyOf(others));
    }

    /**
     * A field of a group that is a name: null where it is not there, or is null.
     *
     * @throws IllegalArgumentException when it is something else than a name (a list, an object)
     */
    @Nullable
    private static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (!e.isJsonPrimitive()) {
            throw new IllegalArgumentException("\"" + key + "\" of a group is a name");
        }
        return e.getAsString();
    }

    /** A name as it is said back: no more than {@value #SHOWN} characters of it. */
    static String shown(String name) {
        return name.length() > SHOWN ? name.substring(0, SHOWN) + "..." : name;
    }

    /** The same for a field a file gives, read leniently: null where it is no name. */
    @Nullable
    private static String lenient(JsonObject o, String key) {
        try {
            return text(o, key);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Group group(JsonElement e, Set<String> names) {
        String name = e.isJsonObject() ? lenient(e.getAsJsonObject(), "name") : null;
        if (name == null) {
            throw new IllegalArgumentException(FILE + ": a group without a name");
        }
        JsonObject bone = e.getAsJsonObject();
        String parent;
        try {
            parent = text(bone, "parent");
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("the group " + shown(name) + " says what it is inside as something "
                    + "else than a part's name; save the model in Blockbench again to have it written afresh");
        }
        if (parent != null && names.contains(parent)) {
            throw new IllegalArgumentException("the group " + shown(name) + " is inside " + shown(parent) + ": a "
                    + "shape's group holds cubes only. Take " + shown(name) + " out of it in Blockbench's Outliner");
        }
        if (!Shape.NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("the group " + shown(name) + " is no shape's: a shape's group is named "
                    + "shape_ then lower-case letters, digits and _ (up to 32 of them), like shape_xp");
        }
        if (parent == null) {
            throw new IllegalArgumentException("the group " + name + " is not inside any part of the gun: in "
                    + "Blockbench's Outliner, drag it into the folder of the part it goes with");
        }
        if (!Shape.isBone(parent)) {
            throw new IllegalArgumentException("the group " + name + " is inside " + shown(parent) + ", which is not "
                    + "a part of a gun's model: in Blockbench's Outliner, drag it into the folder of the part it goes "
                    + "with");
        }
        if (bone.has("rotation") && !zero(bone.get("rotation"))) {
            throw new IllegalArgumentException("the group " + name + " is turned itself: a shape's group is not, "
                    + "its cubes may be. Set the group's Rotation to 0 0 0 in Blockbench and turn its cubes instead");
        }
        JsonArray cubes = bone.has("cubes") && bone.get("cubes").isJsonArray() ? bone.getAsJsonArray("cubes")
                : new JsonArray();
        if (cubes.isEmpty() || cubes.size() > Shape.MAX_CUBES) {
            throw new IllegalArgumentException("the group " + name + " has " + cubes.size() + " cubes; a shape has 1 "
                    + "to " + Shape.MAX_CUBES);
        }
        List<Shape.Cube> out = new ArrayList<>();
        for (int i = 0; i < cubes.size(); i++) {
            try {
                out.add(cube(cubes.get(i)));
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException(name + ", cube " + (i + 1) + ": " + (ex instanceof
                        IllegalArgumentException ? ex.getMessage() : "its origin, size and rotation are numbers"));
            }
        }
        try {
            return new Group(name, parent, out);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(name + ": " + ex.getMessage());
        }
    }

    private static Shape.Cube cube(JsonElement e) {
        JsonObject c = e.getAsJsonObject();
        if (!c.has("origin") || !c.has("size")) {
            throw new IllegalArgumentException("it has no origin or no size");
        }
        float[] origin = three(c.get("origin"));
        float[] size = three(c.get("size"));
        float inflate = c.has("inflate") ? c.get("inflate").getAsFloat() : 0;
        float[] rotation = c.has("rotation") ? three(c.get("rotation")) : new float[3];
        boolean turned = rotation[0] != 0 || rotation[1] != 0 || rotation[2] != 0;
        float[] pivot = c.has("pivot") ? three(c.get("pivot")) : new float[3];
        if (turned && !c.has("pivot")) {
            throw new IllegalArgumentException("it is turned and has no pivot");
        }
        return new Shape.Cube(origin[0], origin[1], origin[2], size[0], size[1], size[2], inflate,
                pivot[0], pivot[1], pivot[2], rotation[0], rotation[1], rotation[2]);
    }

    private static float[] three(JsonElement e) {
        JsonArray a = e.getAsJsonArray();
        if (a.size() != 3) {
            throw new IllegalArgumentException("[x, y, z] has three numbers");
        }
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    private static boolean zero(JsonElement rotation) {
        try {
            float[] r = three(rotation);
            return r[0] == 0 && r[1] == 0 && r[2] == 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * The shapes' groups of a model Blockbench saved, as {@code shapes.geo.json} has them: each group named
     * {@code shape_...}, and whatever is inside one, with its parent, whether it is turned and its cubes' origin,
     * size, inflate, pivot and rotation. Nothing is judged here: what may not be is said when the file is read.
     *
     * @param modelJson the gun's model in the work folder, as the editor saved it
     * @return the file's text, or null when the model has no such group
     * @throws IllegalArgumentException when the model is not a model file (an editor may be writing it still)
     */
    @Nullable
    public static String extract(String modelJson) {
        JsonArray bones;
        try {
            bones = StudioFiles.loose(modelJson).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0)
                    .getAsJsonObject().getAsJsonArray("bones");
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("the model is not a Bedrock model file");
        }
        if (bones == null) {
            return null;
        }
        Map<String, String> parents = new LinkedHashMap<>();
        for (JsonElement e : bones) {
            String name = e.isJsonObject() ? lenient(e.getAsJsonObject(), "name") : null;
            if (name != null) {
                String parent = lenient(e.getAsJsonObject(), "parent");
                parents.put(name, parent == null ? "" : parent);
            }
        }
        JsonArray kept = new JsonArray();
        for (JsonElement e : bones) {
            String name = e.isJsonObject() ? lenient(e.getAsJsonObject(), "name") : null;
            if (name == null || !inShape(name, parents)) {
                continue;
            }
            JsonObject b = e.getAsJsonObject();
            JsonObject out = new JsonObject();
            out.add("name", b.get("name"));
            if (b.has("parent")) {
                out.add("parent", b.get("parent"));
            }
            if (b.has("rotation") && !zero(b.get("rotation"))) {
                out.add("rotation", b.get("rotation").deepCopy());
            }
            JsonArray cubes = new JsonArray();
            if (b.has("cubes") && b.get("cubes").isJsonArray()) {
                for (JsonElement ce : b.getAsJsonArray("cubes")) {
                    if (!ce.isJsonObject()) {
                        continue;
                    }
                    JsonObject c = ce.getAsJsonObject();
                    JsonObject cube = new JsonObject();
                    for (String key : new String[]{"origin", "size", "inflate", "pivot", "rotation"}) {
                        if (c.has(key)) {
                            cube.add(key, c.get(key).deepCopy());
                        }
                    }
                    cubes.add(cube);
                }
            }
            out.add("cubes", cubes);
            kept.add(out);
        }
        if (kept.isEmpty()) {
            return null;
        }
        JsonObject geometry = new JsonObject();
        JsonObject description = new JsonObject();
        description.addProperty("identifier", "geometry.shapes");
        geometry.add("description", description);
        geometry.add("bones", kept);
        JsonArray list = new JsonArray();
        list.add(geometry);
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.12.0");
        file.add("minecraft:geometry", list);
        return new GsonBuilder().setPrettyPrinting().create().toJson(file) + "\n";
    }

    /**
     * The groups of a model Blockbench saved that look meant as shapes and are not taken as any: named
     * {@code Shape_...} or {@code SHAPE_...}, the prefix in another case than {@code shape_}.
     *
     * @return their names, as said back; none when the model is not a model file
     */
    public static List<String> miscased(String modelJson) {
        JsonArray bones;
        try {
            bones = StudioFiles.loose(modelJson).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0)
                    .getAsJsonObject().getAsJsonArray("bones");
        } catch (RuntimeException e) {
            return List.of();
        }
        if (bones == null) {
            return List.of();
        }
        Set<String> out = new java.util.LinkedHashSet<>();
        for (JsonElement e : bones) {
            String name = e.isJsonObject() ? lenient(e.getAsJsonObject(), "name") : null;
            if (name != null && !name.startsWith(Shape.PREFIX)
                    && name.regionMatches(true, 0, Shape.PREFIX, 0, Shape.PREFIX.length())) {
                out.add(shown(name));
            }
        }
        return List.copyOf(out);
    }

    /** Whether a bone is a shape's group or inside one, going outward through its parents. */
    private static boolean inShape(String name, Map<String, String> parents) {
        String at = name;
        for (int i = 0; i < 64 && at != null && !at.isEmpty(); i++) {
            if (at.startsWith(Shape.PREFIX)) {
                return true;
            }
            at = parents.get(at);
        }
        return false;
    }
}
