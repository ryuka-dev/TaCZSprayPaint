package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.StudioFiles;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything of a gun in a gun pack that its regions are computed from, as the files' bytes: its display, its model
 * and texture, its far model and texture (when it has both), and the animation files the display names. Nothing here
 * reads a game or a loader: the files come from {@link Files}, so the bytes are what a cache can be keyed by.
 *
 * @param display    the display file
 * @param model      the model file
 * @param texture    the texture (PNG)
 * @param farModel   the far model file, or null when the gun has none that can be read
 * @param farTexture its texture, null with it
 * @param animations each animation file the display names, by the path it was read from, in the order named
 */
public record GunInputs(String gun, byte[] display, byte[] model, byte[] texture, @Nullable byte[] farModel,
                        @Nullable byte[] farTexture, Map<String, byte[]> animations) {
    /** The only namespace the generator reads resources of: the default gun pack's. */
    public static final String NAMESPACE = "tacz";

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
        animations = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(animations));
    }

    public static String displayPath(String gun) {
        return "display/guns/" + gun + "_display.json";
    }

    /**
     * @throws BadModelException when the display, the model, the texture or a named animation file is not there or
     *                           not readable as one
     */
    public static GunInputs read(String gun, Files files) {
        byte[] display = need(files.pack(displayPath(gun)), displayPath(gun));
        JsonObject disp = object(json(display, displayPath(gun)), displayPath(gun));
        String modelPath = resource(disp, "model", "geo_models", ".json");
        String texturePath = resource(disp, "texture", "textures", ".png");
        byte[] model = need(files.pack(modelPath), modelPath);
        byte[] texture = need(files.pack(texturePath), texturePath);
        byte[] farModel = null;
        byte[] farTexture = null;
        // a far model that cannot be read is no far model, as the generator had it (none written, half written,
        // not the default pack's, or a file not there)
        JsonElement lod = disp.get("lod");
        if (lod != null && lod.isJsonObject()) {
            try {
                String m = resource(lod.getAsJsonObject(), "model", "geo_models", ".json");
                String t = resource(lod.getAsJsonObject(), "texture", "textures", ".png");
                farModel = files.pack(m);
                farTexture = files.pack(t);
            } catch (BadModelException e) {
                farModel = null;
            }
            if (farModel == null || farTexture == null) {
                farModel = null;
                farTexture = null;
            }
        }
        Map<String, byte[]> animations = new LinkedHashMap<>();
        for (String path : animationPaths(disp)) {
            boolean internal = path.startsWith(INTERNAL);
            byte[] bytes = internal ? files.internalAnimation(path.substring(INTERNAL.length()))
                    : files.pack(path);
            animations.put(path, need(bytes, path));
        }
        return new GunInputs(gun, display, model, texture, farModel, farTexture, animations);
    }

    /** Marks a path among TaCZ's own animations in {@link #animationPaths}. */
    public static final String INTERNAL = "internal:";

    /**
     * The animation files a display names, in the generator's order: {@code animation}, {@code default_animation},
     * then TaCZ's own {@code <use_default_animation>_default.animation.json} (as {@link #INTERNAL} and its name).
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
            if (!own.isJsonPrimitive() || !own.getAsJsonPrimitive().isString()) {
                throw new BadModelException("use_default_animation is not a name");
            }
            paths.add(INTERNAL + own.getAsString() + "_default.animation.json");
        }
        return paths;
    }

    public JsonObject displayJson() {
        return object(json(display, displayPath(gun)), displayPath(gun));
    }

    private static JsonObject object(JsonElement e, String what) {
        if (!e.isJsonObject()) {
            throw new BadModelException(what + " is not an object");
        }
        return e.getAsJsonObject();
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
    public java.util.Set<String> moving() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        animations.forEach((path, bytes) -> files.put(path, json(bytes, path)));
        return Animations.moving(files);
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

    /** A gun pack's JSON as TaCZ reads it, a byte order mark at its start passed over. */
    static JsonElement json(byte[] bytes, String what) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        try {
            return StudioFiles.loose(text);
        } catch (RuntimeException e) {
            throw new BadModelException(what + " is not JSON: " + e.getMessage(), e);
        }
    }

    private static String resource(JsonObject o, String key, String folder, String ext) {
        JsonElement e = o.get(key);
        if (e == null) {
            throw new BadModelException("no " + key);
        }
        return resourcePath(e, folder, ext);
    }

    /** {@code tacz:gun/ak47} as the file {@code <folder>/gun/ak47<ext>}; another namespace is not read. */
    private static String resourcePath(JsonElement e, String folder, String ext) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new BadModelException("a resource is not a name");
        }
        String[] parts = e.getAsString().split(":", -1);
        if (parts.length != 2) {
            throw new BadModelException(e.getAsString() + " is not a resource name");
        }
        if (!parts[0].equals(NAMESPACE)) {
            throw new BadModelException("only the default gun pack's guns are read: " + e.getAsString());
        }
        if (parts[1].isEmpty() || Arrays.asList(parts[1].split("/", -1)).contains("..")) {
            throw new BadModelException("refusing the path " + e.getAsString());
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

    private static byte[] need(@Nullable byte[] bytes, String path) {
        if (bytes == null) {
            throw new BadModelException(path + " is not in the gun pack");
        }
        return bytes;
    }
}
