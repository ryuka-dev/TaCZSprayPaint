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
     * under 650 KB; a texture is bounded by {@link TextureAlpha#MAX_BYTES}.
     */
    public static final int MAX_DISPLAY_BYTES = 1 << 20;
    public static final int MAX_MODEL_BYTES = 16 << 20;
    public static final int MAX_ANIMATION_BYTES = 16 << 20;
    /** A resource path as Minecraft allows it. */
    private static final Pattern PATH = Pattern.compile("[a-z0-9/._-]+");

    /** A gun pack's files, and TaCZ's own animations. */
    public interface Files {
        /** The file at {@code path} under the pack's {@code assets/tacz/}, or null when there is none. */
        @Nullable
        byte[] pack(String path);

        /** The file {@code name} among TaCZ's own animations ({@code assets/tacz/animations/}), or null. */
        @Nullable
        byte[] internalAnimation(String name);
    }

    public GunInputs {
        animations = Collections.unmodifiableMap(new LinkedHashMap<>(animations));
    }

    public static String displayPath(String gun) {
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
        byte[] display = need(files.pack(displayPath), displayPath, MAX_DISPLAY_BYTES);
        JsonObject disp = object(json(display, displayPath), displayPath);
        String modelPath = resourcePath(field(disp, "model"), "geo_models", ".json");
        byte[] model = need(files.pack(modelPath), modelPath, MAX_MODEL_BYTES);
        String texturePath = resourcePath(field(disp, "texture"), "textures", ".png");
        byte[] texture = need(files.pack(texturePath), texturePath, TextureAlpha.MAX_BYTES);
        byte[][] far = far(disp, files);
        Map<String, byte[]> animations = new LinkedHashMap<>();
        for (String path : animationPaths(disp)) {
            boolean internal = path.startsWith(INTERNAL);
            byte[] bytes = internal ? files.internalAnimation(path.substring(INTERNAL.length())) : files.pack(path);
            animations.put(path, need(bytes, path, MAX_ANIMATION_BYTES));
        }
        return new GunInputs(gun, display, model, texture, far[0], far[1], animations);
    }

    /**
     * The far model and texture, or two nulls, as the generator's {@code render.load(gun, lod=True)} and the
     * exceptions its caller passes over (a key missing, another namespace, a file not there).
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
        byte[] model = files.pack(modelPath);
        if (model == null) {
            return none;
        }
        need(model, modelPath, MAX_MODEL_BYTES);
        JsonElement file = json(model, modelPath);
        if (!file.isJsonObject()) {
            throw new BadModelException(modelPath + " is not an object");
        }
        if (!file.getAsJsonObject().has("minecraft:geometry")) {
            return none;   // an older format the generator did not read
        }
        if (!lod.has("texture")) {
            return none;
        }
        String texturePath = farPath(lod.get("texture"), "textures", ".png");
        if (texturePath == null) {
            return none;
        }
        byte[] texture = files.pack(texturePath);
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
                throw new BadModelException("use_default_animation is not one of " + OWN_ANIMATIONS + ": " + own);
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
        return geometry(model, "the model");
    }

    @Nullable
    public JsonObject farGeometry() {
        return farModel == null ? null : geometry(farModel, "the far model");
    }

    /** The bones the gun's animations move ({@link Animations}). */
    public Set<String> moving() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        animations.forEach((path, bytes) -> files.put(path, json(bytes, path)));
        return Animations.moving(files);
    }

    /**
     * A digest of everything here (SHA-256, hex): equal for equal contents, to key a cache of what is computed from
     * them by.
     */
    public String key() {
        MessageDigest d;
        try {
            d = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        field(d, gun.getBytes(StandardCharsets.UTF_8));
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

    private static JsonObject geometry(byte[] bytes, String what) {
        JsonElement file = json(bytes, what);
        if (file.isJsonObject()) {
            JsonElement all = file.getAsJsonObject().get("minecraft:geometry");
            if (all != null && all.isJsonArray() && !all.getAsJsonArray().isEmpty()
                    && all.getAsJsonArray().get(0).isJsonObject()) {
                return all.getAsJsonArray().get(0).getAsJsonObject();
            }
        }
        throw new BadModelException(what + " has no geometry");
    }

    /** A gun pack's JSON as TaCZ reads it: UTF-8 (strictly), a byte order mark at its start passed over. */
    static JsonElement json(byte[] bytes, String what) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new BadModelException(what + " is not UTF-8", e);
        }
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        try {
            return StudioFiles.loose(text);
        } catch (RuntimeException e) {
            throw new BadModelException(what + " is not JSON: " + e.getMessage(), e);
        }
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
            throw new BadModelException(path + " is " + bytes.length + " bytes, past " + limit);
        }
        return bytes;
    }
}
