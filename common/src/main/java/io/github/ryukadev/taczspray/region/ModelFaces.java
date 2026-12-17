package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A gun's model rebuilt in 3D as TaCZ reads it ({@code BedrockModel}, {@code BedrockPart}, {@code BedrockCubePerFace},
 * {@code BedrockPolygon}, {@code FaceUVsItem}): every face of every cube that has a texture rectangle, in the model's
 * space (sixteenths of a block), bone by bone and cube by cube in the order of the file. The numbers are those of the
 * generator the shipped regions were made with ({@code load_faces}), to the last bit.
 */
public final class ModelFaces {
    /** BedrockCubePerFace's eight corners, as offsets from the lower to the upper corner. */
    private static final int[][] CORNERS = {
            {0, 0, 0}, {1, 0, 0}, {1, 1, 0}, {0, 1, 0}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}};
    /** Its six faces: the corners (1-based, in BedrockPolygon's order) and the key of the face's UV in the file. */
    private static final int[][] POLYGONS = {{6, 5, 1, 2}, {3, 4, 8, 7}, {1, 5, 8, 4}, {2, 1, 4, 3}, {6, 2, 3, 7},
            {5, 6, 7, 8}};
    private static final String[] POLYGON_UV = {"up", "down", "east", "north", "west", "south"};
    /** A face shorter than this along either edge has no area to paint and is left out. */
    private static final double DEGENERATE = 1e-6;
    /**
     * How large a model is read: bones, how deep they nest, cubes and faces. The default gun packs' largest has 236
     * bones, 25 deep, 1772 cubes and 7017 faces.
     */
    public static final int MAX_BONES = 4096;
    public static final int DEEPEST = 512;
    public static final int MAX_CUBES = 32768;
    public static final int MAX_FACES = 65536;
    /** The longest bone name read; the default packs' and the third-party packs' measured have at most 43 characters. */
    public static final int MAX_NAME = 256;

    private ModelFaces() {
    }

    /**
     * @param geometry the model file's {@code minecraft:geometry} entry (an object with {@code bones})
     * @throws BadModelException when the model is not as TaCZ writes them, or has box UV
     */
    public static List<Face> load(JsonObject geometry) {
        return load(geometry, RegionWork.unpaused());
    }

    /** {@link #load(JsonObject)}, counted as work. */
    public static List<Face> load(JsonObject geometry, RegionWork work) {
        List<JsonObject> bones = bones(geometry);
        Map<String, JsonObject> byName = new HashMap<>();
        for (JsonObject b : bones) {
            byName.put(name(b), b);   // a name given twice: the later one, as a lookup by name finds it
        }
        Map<String, double[]> world = new HashMap<>();
        List<Face> faces = new ArrayList<>();
        int index = 0;
        for (JsonObject b : bones) {
            String bone = name(b);
            JsonArray cubes = array(b, "cubes");
            if (cubes == null) {
                continue;
            }
            for (JsonElement c : cubes) {
                JsonObject cube = object(c, bone + "'s cube");
                work.add(RegionWork.Kind.CUBE, 1);
                index++;
                if (index > MAX_CUBES) {
                    throw new BadModelException("the model has more than " + MAX_CUBES + " cubes");
                }
                // read where the generator first used it: a bone without cubes may have no usable pivot
                double[] bp = vec(b, "pivot", true);
                JsonElement uvs = cube.get("uv");
                if (uvs == null || !uvs.isJsonObject()) {
                    throw new BadModelException(bone + " has box UV, which is not supported");
                }
                JsonObject uv = uvs.getAsJsonObject();
                double[] o = vec(cube, "origin", false);
                double[] s = vec(cube, "size", false);
                if (cube.getAsJsonArray("size").size() != 3) {
                    throw new BadModelException(bone + "'s cube size is not three numbers");
                }
                double inflate = cube.has("inflate") ? number(cube.get("inflate"), "inflate") + 0.0 : 0 + 0.0;
                double[] m;
                double[] start;
                double[] rotation = rotation(cube);
                if (rotation != null) {
                    double[] cp = vec(cube, "pivot", false);
                    m = Blas.mm4(boneMatrix(bone, byName, world, new HashSet<>()),
                            partMatrix(cp[0] - bp[0], bp[1] - cp[1], cp[2] - bp[2], rotation));
                    start = new double[]{o[0] - cp[0], (cp[1] - o[1]) - s[1], o[2] - cp[2]};
                } else {
                    m = boneMatrix(bone, byName, world, new HashSet<>());
                    start = new double[]{o[0] - bp[0], (bp[1] - o[1]) - s[1], o[2] - bp[2]};
                }
                double[] lo = new double[3];
                double[] hi = new double[3];
                for (int i = 0; i < 3; i++) {
                    lo[i] = start[i] - inflate;
                    hi[i] = (start[i] + s[i]) + inflate;
                }
                double[][] corner = new double[8][];
                for (int k = 0; k < 8; k++) {
                    double[] at = new double[3];
                    for (int i = 0; i < 3; i++) {
                        at[i] = lo[i] + (hi[i] - lo[i]) * CORNERS[k][i];
                    }
                    corner[k] = Blas.mv4(m, at[0], at[1], at[2], 1.0);
                }
                for (int p = 0; p < POLYGONS.length; p++) {
                    JsonElement f = uv.get(POLYGON_UV[p]);
                    if (falsy(f)) {
                        continue;
                    }
                    JsonObject fuv = object(f, bone + "'s face " + POLYGON_UV[p]);
                    if (noWidth(fuv, bone)) {
                        continue;
                    }
                    double[] size = pair(fuv, "uv_size");
                    double[] at = pair(fuv, "uv");
                    double[][] v = new double[4][];
                    for (int i = 0; i < 4; i++) {
                        v[i] = corner[POLYGONS[p][i] - 1];
                    }
                    Face face = Face.of(faces.size(), bone, v, at[0], at[1], at[0] + size[0], at[1] + size[1]);
                    if (face.la() > DEGENERATE && face.lb() > DEGENERATE) {
                        if (faces.size() == MAX_FACES) {
                            throw new BadModelException("the model has more than " + MAX_FACES + " faces");
                        }
                        faces.add(face);
                    }
                }
            }
        }
        return faces;
    }

    /** The bones of a model, in the order of the file. */
    static List<JsonObject> bones(JsonObject geometry) {
        JsonArray bones = array(geometry, "bones");
        if (bones == null) {
            throw new BadModelException("the model has no bones");
        }
        if (bones.size() > MAX_BONES) {
            throw new BadModelException("the model has " + bones.size() + " bones, past " + MAX_BONES);
        }
        List<JsonObject> out = new ArrayList<>(bones.size());
        for (JsonElement b : bones) {
            JsonObject bone = object(b, "a bone");
            name(bone);
            out.add(bone);
        }
        return out;
    }

    static String name(JsonObject bone) {
        JsonElement name = bone.get("name");
        if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString()) {
            throw new BadModelException("a bone has no name");
        }
        return boneName(name.getAsString());
    }

    /**
     * A bone's name as read, refused past {@link #MAX_NAME} characters: every rule is matched against every name, and
     * names go into messages.
     */
    private static String boneName(String name) {
        if (name.length() > MAX_NAME) {
            throw new BadModelException("a bone's name is " + name.length() + " characters long, past " + MAX_NAME
                    + ": " + GunInputs.shown(name));
        }
        return name;
    }

    /** The bone's parent, or null for a root (none, or an empty name, as the generator took it). */
    @Nullable
    static String parent(JsonObject bone) {
        JsonElement p = bone.get("parent");
        if (p == null || p.isJsonNull()) {
            return null;
        }
        if (!p.isJsonPrimitive() || !p.getAsJsonPrimitive().isString()) {
            throw new BadModelException(name(bone) + "'s parent is not a name");
        }
        String parent = boneName(p.getAsString());
        return parent.isEmpty() ? null : parent;
    }

    /** The bone's place in the model: its parent's, times its own pivot and rotation. */
    private static double[] boneMatrix(String name, Map<String, JsonObject> byName, Map<String, double[]> world,
                                       Set<String> path) {
        double[] known = world.get(name);
        if (known != null) {
            return known;
        }
        JsonObject b = byName.get(name);
        if (b == null) {
            throw new BadModelException("no bone named " + name);
        }
        if (!path.add(name)) {
            throw new BadModelException("bone " + name + " is its own ancestor");
        }
        if (path.size() > DEEPEST) {
            throw new BadModelException("bone " + name + " is under more than " + DEEPEST + " others");
        }
        double[] p = vec(b, "pivot", true);
        String parent = parent(b);
        double[] m;
        if (parent != null) {
            JsonObject pb = byName.get(parent);
            if (pb == null) {
                throw new BadModelException("no bone named " + parent);
            }
            double[] pp = vec(pb, "pivot", true);
            // BedrockModel.convertPivot
            m = Blas.mm4(boneMatrix(parent, byName, world, path),
                    partMatrix(p[0] - pp[0], pp[1] - p[1], p[2] - pp[2], rotation(b)));
        } else {
            m = partMatrix(p[0], 24 - p[1], p[2], rotation(b));
        }
        world.put(name, m);
        return m;
    }

    /**
     * BedrockPart.translateAndRotateAndScale: moved to the pivot, then turned about Z, Y and X (in that order) by the
     * angles in degrees as written; no rotation at all when the part has none.
     */
    static double[] partMatrix(double x, double y, double z, @Nullable double[] rotation) {
        double[] m = {1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z, 0, 0, 0, 1};
        if (rotation != null) {
            m = Blas.mm4(Blas.mm4(Blas.mm4(m, rot(2, rotation[2])), rot(1, rotation[1])), rot(0, rotation[0]));
        }
        return m;
    }

    /** Turning about the axis (0 x, 1 y, 2 z) by {@code degrees}: cosines on the diagonal, -sin above, sin below. */
    private static double[] rot(int axis, double degrees) {
        double c = Trig.cos(degrees);
        double s = Trig.sin(degrees);
        double[] m = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        int i = axis == 0 ? 1 : axis == 1 ? 2 : 0;
        int j = axis == 0 ? 2 : axis == 1 ? 0 : 1;
        m[i * 4 + i] = c;
        m[i * 4 + j] = -s;
        m[j * 4 + i] = s;
        m[j * 4 + j] = c;
        return m;
    }

    /** A part's rotation in degrees, or null when it has none (none written, or an empty list). */
    @Nullable
    private static double[] rotation(JsonObject part) {
        JsonElement r = part.get("rotation");
        if (r == null || r.isJsonNull()) {
            return null;
        }
        if (!r.isJsonArray()) {
            throw new BadModelException("a rotation is not a list");
        }
        JsonArray a = r.getAsJsonArray();
        if (a.isEmpty()) {
            return null;
        }
        if (a.size() != 3) {
            throw new BadModelException("a rotation is not three angles");
        }
        return new double[]{number(a.get(0), "rotation"), number(a.get(1), "rotation"), number(a.get(2), "rotation")};
    }

    private static double[] vec(JsonObject o, String key, boolean zeroWhenMissing) {
        JsonElement e = o.get(key);
        if (e == null && zeroWhenMissing) {
            return new double[]{0, 0, 0};
        }
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() < 3) {
            throw new BadModelException(key + " is not three numbers");
        }
        JsonArray a = e.getAsJsonArray();
        return new double[]{number(a.get(0), key), number(a.get(1), key), number(a.get(2), key)};
    }

    /**
     * Whether the face's texture rectangle has no width or no height, checked as the generator checked it: the first
     * size, and the second only when the first is not nought, each only as far as it is there.
     */
    private static boolean noWidth(JsonObject fuv, String bone) {
        JsonElement e = fuv.get("uv_size");
        if (e == null || !e.isJsonArray()) {
            throw new BadModelException(bone + "'s uv_size is not two numbers");
        }
        JsonArray a = e.getAsJsonArray();
        for (int i = 0; i < 2; i++) {
            if (a.size() <= i) {
                throw new BadModelException(bone + "'s uv_size is not two numbers");
            }
            JsonElement x = a.get(i);
            if (x.isJsonPrimitive() && x.getAsJsonPrimitive().isNumber() && x.getAsDouble() == 0) {
                return true;
            }
        }
        return false;
    }

    /** Exactly two numbers, as the generator unpacked them. */
    private static double[] pair(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 2) {
            throw new BadModelException(key + " is not two numbers");
        }
        JsonArray a = e.getAsJsonArray();
        return new double[]{number(a.get(0), key), number(a.get(1), key)};
    }

    static double number(JsonElement e, String what) {
        if (e == null || !e.isJsonPrimitive() || !((JsonPrimitive) e).isNumber()) {
            throw new BadModelException(what + " is not a number");
        }
        double d = e.getAsDouble();
        if (!Double.isFinite(d)) {
            throw new BadModelException(what + " is not finite");
        }
        return d;
    }

    @Nullable
    private static JsonArray array(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (!e.isJsonArray()) {
            throw new BadModelException(key + " is not a list");
        }
        return e.getAsJsonArray();
    }

    /** What the generator's {@code if not x} skipped: nothing, null, false, 0, an empty string, list or object. */
    private static boolean falsy(@Nullable JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return true;
        }
        if (e.isJsonObject()) {
            return e.getAsJsonObject().size() == 0;
        }
        if (e.isJsonArray()) {
            return e.getAsJsonArray().isEmpty();
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        return p.isBoolean() ? !p.getAsBoolean() : p.isNumber() ? p.getAsDouble() == 0 : p.getAsString().isEmpty();
    }

    private static JsonObject object(JsonElement e, String what) {
        if (e == null || !e.isJsonObject()) {
            throw new BadModelException(what + " is not an object");
        }
        return e.getAsJsonObject();
    }

    /** The bones by name, the later of two with one name winning; for {@link BoneRules}. */
    static Map<String, JsonObject> byName(List<JsonObject> bones) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        bones.forEach(b -> out.put(name(b), b));
        return out;
    }
}
