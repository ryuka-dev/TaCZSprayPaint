package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.StudioFiles;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Everything of a gun in a gun pack that its regions are computed from, as the files' bytes: its display, its model
 * and texture, its far model and texture (when it has both), and the animation files the display names. Nothing here
 * reads a game or a loader: the files come from {@link Files}.
 *
 * <p>Being a record of arrays, two of these are equal only when they are the same object; {@link #key()} is the one
 * to cache by, a digest of the contents. The arrays are not copied: they are not to be changed once read.
 *
 * @param display    the display file
 * @param model      the model file
 * @param texture    the texture (PNG)
 * @param farModel   the far model file, or null when the gun has none the generator would read
 * @param farTexture its texture, null with it
 * @param animations each animation file the display names, by the path it was read from, in the order named
 */
public record GunInputs(String gun, byte[] display, byte[] model, byte[] texture, @Nullable byte[] farModel,
                        @Nullable byte[] farTexture, Map<String, byte[]> animations) {
    /** The only namespace the generator reads resources of: the default gun pack's. */
    public static final String NAMESPACE = "tacz";
    /** Marks a path among TaCZ's own animations in {@link #animationPaths}. */
    public static final String INTERNAL = "internal:";
    /** The default animations TaCZ has ({@code DefaultAnimationType}: {@code rifle}, {@code pistol}). */
    public static final Set<String> OWN_ANIMATIONS = Set.of("rifle", "pistol");
    /**
     * As long a file as is read. The default gun packs' largest display is under 10 KB, model under 750 KB, animation
     * under 650 KB (third-party packs measured: display 20 KB, model 940 KB, far model 960 KB); a texture is bounded by
     * {@link TextureAlpha#MAX_BYTES}. What a file's tree takes in memory is bounded by the values it may hold
     * ({@link RegionLimits#FILE_VALUES}), not by these.
     */
    public static final int MAX_DISPLAY_BYTES = 256 << 10;
    public static final int MAX_MODEL_BYTES = 4 << 20;
    public static final int MAX_ANIMATION_BYTES = 4 << 20;
    /**
     * How deep a file's arrays and objects may nest, checked before it is parsed (the parser and the tree recurse).
     * The default gun packs' deepest file nests 10 deep.
     */
    public static final int MAX_JSON_DEPTH = 64;
    /**
     * Changes whenever what is read here, or what {@link #key()} covers, changes: a part of the key, so that results
     * cached under an older reading are not taken for this one's.
     */
    public static final int KEY_VERSION = 1;
    /** A resource path as Minecraft allows it. */
    private static final Pattern PATH = Pattern.compile("[a-z0-9/._-]+");
    /** A gun's name: one part of a resource path. */
    private static final Pattern GUN = Pattern.compile("[a-z0-9._-]+");

    /**
     * A gun pack's files, and TaCZ's own animations. Each read stops at {@code maxBytes} and one byte more: a file
     * longer than {@code maxBytes} is not read whole but refused, with a {@link BadModelException}.
     */
    public interface Files {
        /** The file at {@code path} under the pack's {@code assets/tacz/}, or null when there is none. */
        @Nullable
        byte[] pack(String path, int maxBytes);

        /**
         * The file at {@code path} under the packs' {@code assets/<namespace>/}, or null when there is none: for guns of
         * other gun packs ({@link PackGun}). The default gun pack's guns are read through {@link #pack(String, int)}.
         */
        @Nullable
        default byte[] pack(String namespace, String path, int maxBytes) {
            return namespace.equals(NAMESPACE) ? pack(path, maxBytes) : null;
        }

        /** The file {@code name} among TaCZ's own animations ({@code assets/tacz/animations/}), or null. */
        @Nullable
        byte[] internalAnimation(String name, int maxBytes);

        /**
         * For implementations: at most {@code maxBytes} of {@code in}, reading one byte more to tell a file that is
         * longer, which is refused.
         */
        static byte[] readAtMost(java.io.InputStream in, int maxBytes, String path) throws java.io.IOException {
            byte[] bytes = in.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw tooLong(path, maxBytes);
            }
            return bytes;
        }

        static BadModelException tooLong(String path, int maxBytes) {
            return new BadModelException(path + " is longer than " + maxBytes + " bytes");
        }
    }

    public GunInputs {
        animations = Collections.unmodifiableMap(new LinkedHashMap<>(animations));
    }

    /**
     * @throws BadModelException for a gun whose name is not one part of a resource path ({@code [a-z0-9._-]}, not
     *                           {@code .} or {@code ..})
     */
    public static String displayPath(String gun) {
        if (!GUN.matcher(gun).matches() || gun.equals(".") || gun.equals("..")) {
            throw new BadModelException("not a gun's name: " + shown(gun));
        }
        return "display/guns/" + gun + "_display.json";
    }

    /**
     * Reads what the generator read, in its order: a far model it would pass over (no {@code lod}, no model or
     * texture named, another namespace, a file not there, a model file without {@code minecraft:geometry}) is none.
     *
     * @throws BadModelException when the display, the model, the texture or a named animation file is not there, not
     *                           readable as one, or past its size limit; or the far model is there and not JSON
     */
    public static GunInputs read(String gun, Files files) {
        String displayPath = displayPath(gun);
        byte[] display = need(files.pack(displayPath, MAX_DISPLAY_BYTES), displayPath, MAX_DISPLAY_BYTES);
        JsonObject disp = object(json(display, displayPath), displayPath);
        String modelPath = resourcePath(field(disp, "model"), "geo_models", ".json");
        byte[] model = need(files.pack(modelPath, MAX_MODEL_BYTES), modelPath, MAX_MODEL_BYTES);
        String texturePath = resourcePath(field(disp, "texture"), "textures", ".png");
        byte[] texture = need(files.pack(texturePath, TextureAlpha.MAX_BYTES), texturePath, TextureAlpha.MAX_BYTES);
        byte[][] far = far(disp, files);
        Map<String, byte[]> animations = new LinkedHashMap<>();
        for (String path : animationPaths(disp)) {
            boolean internal = path.startsWith(INTERNAL);
            byte[] bytes = internal ? files.internalAnimation(path.substring(INTERNAL.length()), MAX_ANIMATION_BYTES)
                    : files.pack(path, MAX_ANIMATION_BYTES);
            animations.put(path, need(bytes, path, MAX_ANIMATION_BYTES));
        }
        GunInputs in = new GunInputs(gun, display, model, texture, far[0], far[1], animations);
        in.checkValues();
        return in;
    }

    /**
     * An upper bound on the values (arrays, objects, numbers, strings and the like) a JSON file holds, counted over its
     * bytes before it is read into a tree: one more than its {@code [}, {@code {}, {@code ,} and {@code ;} wherever they
     * are. A value is the file itself or follows one of those; strings are counted through too, since the lenient
     * reading lets an unquoted word hold a quote and so a string cannot be told from the rest before it is read.
     */
    public static long values(byte[] json) {
        long n = 1;
        for (byte b : json) {
            if (b == '[' || b == '{' || b == ',' || b == ';') {
                n++;
            }
        }
        return n;
    }

    /**
     * @throws BadModelException when the JSON files together may hold more than {@link RegionLimits#GUN_VALUES}
     *                           values ({@link #values})
     */
    public void checkValues() {
        long n = values(display) + values(model) + (farModel == null ? 0 : values(farModel));
        for (byte[] a : animations.values()) {
            n += values(a);
        }
        if (n > RegionLimits.GUN_VALUES) {
            throw new BadModelException(gun + "'s files hold more than " + RegionLimits.GUN_VALUES + " values (" + n
                    + ")");
        }
    }

    /**
     * The far model and texture, or two nulls, as the generator's {@code render.load(gun, lod=True)} and the
     * exceptions its caller passes over (a key missing, another namespace, a file not there), checked in its order.
     * What it failed on instead (a far model file that is not JSON, its geometry neither an object nor a list with
     * something in it) is refused; a geometry that is a list but not a usable one is refused when it is read.
     */
    private static byte[][] far(JsonObject disp, Files files) {
        byte[][] none = {null, null};
        if (!disp.has("lod")) {
            return none;
        }
        JsonObject lod = object(disp.get("lod"), "the display's lod");
        if (!lod.has("model")) {
            return none;
        }
        String modelPath = farPath(lod.get("model"), "geo_models", ".json");
        if (modelPath == null) {
            return none;
        }
        byte[] model = files.pack(modelPath, MAX_MODEL_BYTES);
        if (model == null) {
            return none;
        }
        need(model, modelPath, MAX_MODEL_BYTES);
        JsonElement file = json(model, modelPath);
        if (!file.isJsonObject()) {
            throw new BadModelException(modelPath + " is not an object");
        }
        JsonElement geometry = file.getAsJsonObject().get("minecraft:geometry");
        // geo["minecraft:geometry"][0]: a KeyError (passed over) when there is none, or it is an object; a non-empty
        // list or string goes on (a string fails later); anything else fails there
        if (geometry == null || geometry.isJsonObject()) {
            return none;   // an older format the generator did not read
        }
        boolean goesOn = geometry.isJsonArray() ? !geometry.getAsJsonArray().isEmpty()
                : geometry.isJsonPrimitive() && geometry.getAsJsonPrimitive().isString() && !geometry.getAsString().isEmpty();
        if (!goesOn) {
            throw new BadModelException(modelPath + ": minecraft:geometry is not a list of geometries");
        }
        if (!lod.has("texture")) {
            return none;
        }
        String texturePath = farPath(lod.get("texture"), "textures", ".png");
        if (texturePath == null) {
            return none;
        }
        byte[] texture = files.pack(texturePath, TextureAlpha.MAX_BYTES);
        if (texture == null) {
            return none;
        }
        return new byte[][]{model, need(texture, texturePath, TextureAlpha.MAX_BYTES)};
    }

    /** The path of a far model's file, or null for another namespace (which the generator passed over). */
    @Nullable
    private static String farPath(JsonElement e, String folder, String ext) {
        try {
            return resourcePath(e, folder, ext);
        } catch (OtherNamespace other) {
            return null;
        }
    }

    /**
     * The animation files a display names, in the generator's order: {@code animation}, {@code default_animation},
     * then TaCZ's own {@code <use_default_animation>_default.animation.json} (as {@link #INTERNAL} and its name).
     *
     * @throws BadModelException for a name that is not a resource name, or a default animation TaCZ does not have
     */
    public static List<String> animationPaths(JsonObject display) {
        List<String> paths = new ArrayList<>();
        for (String key : new String[]{"animation", "default_animation"}) {
            if (truthy(display.get(key))) {
                paths.add(resourcePath(display.get(key), "animations", ".animation.json"));
            }
        }
        JsonElement own = display.get("use_default_animation");
        if (truthy(own)) {
            if (!own.isJsonPrimitive() || !own.getAsJsonPrimitive().isString()
                    || !OWN_ANIMATIONS.contains(own.getAsString())) {
                throw new BadModelException("use_default_animation is not one of " + OWN_ANIMATIONS + ": "
                        + (own.isJsonPrimitive() ? shown(own.getAsString()) : "a " + kind(own)));
            }
            paths.add(INTERNAL + own.getAsString() + "_default.animation.json");
        }
        return paths;
    }

    public JsonObject displayJson() {
        return object(json(display, displayPath(gun)), displayPath(gun));
    }

    /** The model's geometry (its {@code minecraft:geometry}'s first entry). */
    public JsonObject geometry() {
        return geometry(RegionWork.unpaused());
    }

    /** {@link #geometry()}, its parsing counted as work as it goes. */
    public JsonObject geometry(RegionWork work) {
        return geometry(model, "the model", work);
    }

    @Nullable
    public JsonObject farGeometry() {
        return farGeometry(RegionWork.unpaused());
    }

    /** {@link #farGeometry()}, its parsing counted as work as it goes. */
    @Nullable
    public JsonObject farGeometry(RegionWork work) {
        return farModel == null ? null : geometry(farModel, "the far model", work);
    }

    /** The bones the gun's animations move ({@link Animations}): one file's tree at a time. */
    public Set<String> moving() {
        return moving(RegionWork.unpaused());
    }

    /** {@link #moving()}, each file's parsing counted as work as it is parsed. */
    public Set<String> moving(RegionWork work) {
        Set<String> names = new java.util.HashSet<>();
        animations.forEach((path, bytes) -> names.addAll(Animations.moving(path, json(bytes, path, work))));
        return names;
    }

    /**
     * The full-detail texture where TaCZ binds it, the file {@link #texture} was read from ({@code
     * tacz:textures/gun/uv/ak47.png}: TaCZ's display loader turns {@code tacz:gun/uv/ak47} into that). A function of
     * {@link #display}, which {@link #key} covers.
     */
    public String textureName() {
        String path = displayPath(gun);
        JsonObject disp = object(json(display, path), path);
        return NAMESPACE + ":" + resourcePath(field(disp, "texture"), "textures", ".png");
    }

    /**
     * The far model's texture as {@link #textureName}, the file {@link #farTexture} was read from; null when there is
     * no far model the generator would read.
     */
    @Nullable
    public String farTextureName() {
        if (farTexture == null) {
            return null;
        }
        String path = displayPath(gun);
        JsonObject disp = object(json(display, path), path);
        String texture = farPath(object(disp.get("lod"), "the display's lod").get("texture"), "textures", ".png");
        return texture == null ? null : NAMESPACE + ":" + texture;
    }

    /**
     * A digest of everything here (SHA-256, hex): equal for equal contents, to key a cache of what is computed from
     * them by.
     */
    public String key() {
        return digest(gun);
    }

    /**
     * {@link #key} of the files alone, whichever gun they are read for: the same for two guns drawn from the same
     * files, and never a {@link #key}.
     */
    String filesKey() {
        return digest(null);
    }

    private String digest(@Nullable String of) {
        MessageDigest d;
        try {
            d = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        d.update(ByteBuffer.allocate(4).putInt(KEY_VERSION).array());
        field(d, of == null ? null : of.getBytes(StandardCharsets.UTF_8));
        for (byte[] b : new byte[][]{display, model, texture, farModel, farTexture}) {
            field(d, b);
        }
        d.update(ByteBuffer.allocate(4).putInt(animations.size()).array());
        animations.forEach((path, bytes) -> {
            field(d, path.getBytes(StandardCharsets.UTF_8));
            field(d, bytes);
        });
        return HexFormat.of().formatHex(d.digest());
    }

    /** A field of the digest: its length (-1 for none) and its bytes, so that no two different contents run alike. */
    private static void field(MessageDigest d, @Nullable byte[] b) {
        d.update(ByteBuffer.allocate(4).putInt(b == null ? -1 : b.length).array());
        if (b != null) {
            d.update(b);
        }
    }

    private static JsonObject object(JsonElement e, String what) {
        if (e == null || !e.isJsonObject()) {
            throw new BadModelException(what + " is not an object");
        }
        return e.getAsJsonObject();
    }

    /**
     * Whether a far model file is one {@link #far} passes over as no far model at all: its geometry missing or an
     * object (an older format). Such a file is read only to tell.
     */
    static boolean passedOverFar(byte[] model, RegionWork work) {
        JsonElement file = json(model, "the far model", work);
        if (!file.isJsonObject()) {
            return false;
        }
        JsonElement geometry = file.getAsJsonObject().get("minecraft:geometry");
        return geometry == null || geometry.isJsonObject();
    }

    static JsonObject geometry(byte[] bytes, String what, RegionWork work) {
        JsonElement file = json(bytes, what, work);
        if (file.isJsonObject()) {
            JsonElement all = file.getAsJsonObject().get("minecraft:geometry");
            if (all != null && all.isJsonArray() && !all.getAsJsonArray().isEmpty()
                    && all.getAsJsonArray().get(0).isJsonObject()) {
                return all.getAsJsonArray().get(0).getAsJsonObject();
            }
        }
        throw new BadModelException(what + " has no geometry");
    }

    /**
     * A gun pack's JSON as TaCZ reads it: UTF-8 (strictly), a byte order mark at its start passed over, comments and
     * trailing commas allowed; nested at most {@link #MAX_JSON_DEPTH} deep.
     */
    static JsonElement json(byte[] bytes, String what) {
        return json(bytes, what, RegionWork.unpaused());
    }

    /**
     * {@link #json(byte[], String)}, counted as work as it goes: a {@link RegionWork.Kind#PARSE} for each character
     * each pass goes through (decoding, counting how deep it nests, taking out what strict JSON lacks, parsing), and
     * one for each array and object of what was read.
     */
    static JsonElement json(byte[] bytes, String what, RegionWork work) {
        work.expect(RegionWork.Kind.PARSE, 4L * bytes.length);
        long values = values(bytes);
        if (values > RegionLimits.FILE_VALUES) {
            throw new BadModelException(what + " holds more than " + RegionLimits.FILE_VALUES + " values (" + values
                    + ")");
        }
        String text;
        try {
            text = utf8(bytes, work);
        } catch (CharacterCodingException e) {
            throw new BadModelException(what + " is not UTF-8", e);
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        int depth = depth(text, work);
        if (depth > MAX_JSON_DEPTH) {
            throw new BadModelException(what + " nests " + depth + " deep, past " + MAX_JSON_DEPTH);
        }
        JsonElement parsed;
        // what the meter or its checkpoint throws (too much, stopped, or anything else) comes out as it is: only what
        // the parser finds in the text is the file's fault
        RuntimeException[] counted = new RuntimeException[1];
        try {
            parsed = StudioFiles.loose(text, read -> {
                try {
                    work.add(RegionWork.Kind.PARSE, read);
                } catch (RuntimeException e) {
                    counted[0] = e;
                    throw e;
                }
            });
        } catch (RuntimeException e) {
            if (counted[0] != null) {
                throw counted[0];
            }
            throw new BadModelException(what + " is not JSON: " + shown(String.valueOf(e.getMessage())), e);
        }
        // counted again on what was read: the scan above passes over a lenient literal's quote as a string's start
        if (treeDepth(parsed, work) > MAX_JSON_DEPTH) {
            throw new BadModelException(what + " nests past " + MAX_JSON_DEPTH);
        }
        return parsed;
    }

    /**
     * UTF-8, strictly (what {@code CharsetDecoder.decode} does in one go), a piece at a time, each piece counted as it
     * is decoded.
     */
    static String utf8(byte[] bytes, RegionWork work) throws CharacterCodingException {
        java.nio.charset.CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer in = ByteBuffer.wrap(bytes);
        java.nio.CharBuffer out = java.nio.CharBuffer.allocate(bytes.length);   // UTF-8 has a byte or more a char
        while (true) {
            int from = in.position();
            in.limit(Math.min(bytes.length, from + (1 << 16)));
            boolean last = in.limit() == bytes.length;
            java.nio.charset.CoderResult r = decoder.decode(in, out, last);
            if (r.isError()) {
                r.throwException();
            }
            work.add(RegionWork.Kind.PARSE, in.position() - from);
            if (last) {
                break;
            }
        }
        java.nio.charset.CoderResult r = decoder.flush(out);
        if (r.isError()) {
            r.throwException();
        }
        return out.flip().toString();
    }

    /** How deep arrays and objects nest in a tree, walked without recursion; past the limit it stops. */
    static int treeDepth(JsonElement root, RegionWork work) {
        java.util.ArrayDeque<JsonElement> stack = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<Integer> depths = new java.util.ArrayDeque<>();
        stack.push(root);
        depths.push(1);
        int deepest = 0;
        while (!stack.isEmpty()) {
            JsonElement e = stack.pop();
            int d = depths.pop();
            work.add(RegionWork.Kind.PARSE, 1);
            if (!e.isJsonArray() && !e.isJsonObject()) {
                continue;
            }
            deepest = Math.max(deepest, d);
            if (deepest > MAX_JSON_DEPTH) {
                return deepest;
            }
            if (e.isJsonArray()) {
                for (JsonElement child : e.getAsJsonArray()) {
                    stack.push(child);
                    depths.push(d + 1);
                }
            } else {
                for (java.util.Map.Entry<String, JsonElement> child : e.getAsJsonObject().entrySet()) {
                    stack.push(child.getValue());
                    depths.push(d + 1);
                }
            }
        }
        return deepest;
    }

    /**
     * How deep the text's brackets nest, outside strings and comments as {@link StudioFiles#loose} reads them; past
     * {@link #MAX_JSON_DEPTH} it stops counting.
     */
    static int depth(String text) {
        return depth(text, RegionWork.unpaused());
    }

    static int depth(String text, RegionWork work) {
        int n = text.length();
        int depth = 0;
        int deepest = 0;
        int told = 0;
        for (int i = 0; i < n; i++) {
            if (i - told >= 1 << 16) {
                work.add(RegionWork.Kind.PARSE, i - told);
                told = i;
            }
            char c = text.charAt(i);
            if (c == '"') {
                for (i++; i < n && text.charAt(i) != '"'; i++) {
                    if (text.charAt(i) == '\\') {
                        i++;
                    }
                }
            } else if (text.startsWith("//", i)) {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 1;
            } else if (c == '[' || c == '{') {
                deepest = Math.max(deepest, ++depth);
                if (deepest > MAX_JSON_DEPTH) {
                    return deepest;
                }
            } else if (c == ']' || c == '}') {
                depth--;
            }
        }
        return deepest;
    }

    /** Text from a file, for a message: at most 40 characters of it, quoted. */
    static String shown(String text) {
        return '"' + (text.length() > 40 ? text.substring(0, 40) + "..." : text) + '"';
    }

    /** What a JSON value is, for a message (never the value itself: printing it recurses through it). */
    static String kind(JsonElement e) {
        return e.isJsonArray() ? "list" : e.isJsonObject() ? "object" : e.isJsonNull() ? "null" : "value";
    }

    private static JsonElement field(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null) {
            throw new BadModelException("no " + key);
        }
        return e;
    }

    /** A resource of a namespace the generator does not read. */
    private static final class OtherNamespace extends BadModelException {
        OtherNamespace(String name) {
            super("only the default gun pack's guns are read: " + name);
        }
    }

    /**
     * {@code tacz:gun/ak47} as the file {@code <folder>/gun/ak47<ext>}. The path is one Minecraft allows ({@code
     * [a-z0-9/._-]}), without empty, {@code .} or {@code ..} parts.
     *
     * @throws OtherNamespace for another namespace
     */
    private static String resourcePath(JsonElement e, String folder, String ext) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new BadModelException("a resource is not a name");
        }
        String name = e.getAsString();
        String[] parts = name.split(":", -1);
        if (parts.length != 2) {
            throw new BadModelException(name + " is not a resource name");
        }
        if (!parts[0].equals(NAMESPACE)) {
            throw new OtherNamespace(name);
        }
        if (!PATH.matcher(parts[1]).matches()) {
            throw new BadModelException("refusing the path " + name);
        }
        for (String part : parts[1].split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new BadModelException("refusing the path " + name);
            }
        }
        return folder + "/" + parts[1] + ext;
    }

    private static boolean truthy(@Nullable JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return false;
        }
        if (e.isJsonPrimitive()) {
            var p = e.getAsJsonPrimitive();
            return p.isBoolean() ? p.getAsBoolean() : p.isNumber() ? p.getAsDouble() != 0 : !p.getAsString().isEmpty();
        }
        return e.isJsonObject() ? e.getAsJsonObject().size() > 0 : !e.getAsJsonArray().isEmpty();
    }

    private static byte[] need(@Nullable byte[] bytes, String path, int limit) {
        if (bytes == null) {
            throw new BadModelException(path + " is not in the gun pack");
        }
        if (bytes.length > limit) {
            throw Files.tooLong(path, limit);
        }
        return bytes;
    }
}
