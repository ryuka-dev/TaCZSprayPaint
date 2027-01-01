package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The files of a gun the mod has no rules for: another gun pack's, or one TaCZ has added since. They are read as {@link
 * GunInputs} reads the default guns', but from the display file and the namespaces the pack uses, and less strictly
 * where the paint can do without: an animation file that is not there or not Bedrock's leaves it unknown what moves
 * ({@link #moving}), and a far model that cannot be read is none.
 *
 * @param files      the files, under the gun's whole id
 * @param display    the display file's id ({@code <namespace>:<path>}, for {@code display/guns/<path>.json})
 * @param texture    where TaCZ binds the texture ({@code <namespace>:textures/<path>.png})
 * @param farTexture likewise the far model's; null when there is none
 * @param unread     an animation the display names was not read
 */
public record PackGun(GunInputs files, String display, String texture, @Nullable String farTexture, boolean unread) {
    /**
     * Raised whenever what is read here, or what it is read as, changes, or what becomes of it: the steps of {@link
     * PackRegions} and their order, what it leaves bare and what it refuses, {@link BoxUv}. Part of {@link #key} alone:
     * the default guns' regions are not made again. The guess has its own ({@link ShellGuess#VERSION}).
     */
    public static final int VERSION = 1;
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]{1,64}");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_./-]{1,256}");
    /** What a resource named without a namespace is of. */
    private static final String MINECRAFT = "minecraft";

    /** A file of a pack's: {@code assets/<namespace>/<path>}. */
    private record Resource(String namespace, String path) {
        @Override
        public String toString() {
            return namespace + ":" + path;
        }
    }

    /** Whether this is an id a gun or a display may have: {@code <namespace>:<path>}, no longer than a server sends. */
    public static boolean isId(String id) {
        return ID.matcher(id).matches();
    }

    /**
     * @param gun     the gun's id
     * @param display its display file's id
     * @throws BadModelException when the display, model or texture is not there, not readable as one, or past its size
     *                           limit, or the files together hold more than a gun's may
     */
    public static PackGun read(String gun, String display, GunInputs.Files files) {
        if (!isId(gun)) {
            throw new BadModelException("not a gun's id: " + GunInputs.shown(gun));
        }
        if (!isId(display)) {
            throw new BadModelException("not a display's id: " + GunInputs.shown(display));
        }
        Resource displayFile = resource(display, "display/guns", ".json");
        byte[] displayBytes = need(files, displayFile, GunInputs.MAX_DISPLAY_BYTES);
        JsonElement e = GunInputs.json(displayBytes, displayFile.toString());
        if (!e.isJsonObject()) {
            throw new BadModelException(displayFile + " is not an object");
        }
        JsonObject disp = e.getAsJsonObject();
        byte[] model = need(files, resource(named(disp, "model"), "geo_models", ".json"), GunInputs.MAX_MODEL_BYTES);
        Resource texture = resource(named(disp, "texture"), "textures", ".png");
        byte[] textureBytes = need(files, texture, TextureAlpha.MAX_BYTES);

        byte[] farModel = null;
        byte[] farBytes = null;
        Resource farTexture = null;
        if (disp.get("lod") instanceof JsonObject lod) {
            try {
                farModel = need(files, resource(named(lod, "model"), "geo_models", ".json"),
                        GunInputs.MAX_MODEL_BYTES);
                farTexture = resource(named(lod, "texture"), "textures", ".png");
                farBytes = need(files, farTexture, TextureAlpha.MAX_BYTES);
            } catch (BadModelException none) {
                farModel = null;
                farBytes = null;
                farTexture = null;
            }
        }

        Map<String, byte[]> animations = new LinkedHashMap<>();
        boolean unread = false;
        for (String key : new String[]{"animation", "default_animation"}) {
            if (!disp.has(key) || disp.get(key).isJsonNull()) {
                continue;
            }
            try {
                Resource path = resource(named(disp, key), "animations", ".animation.json");
                animations.put(path.toString(), need(files, path, GunInputs.MAX_ANIMATION_BYTES));
            } catch (BadModelException missing) {
                unread = true;   // not there, or a glTF one
            }
        }
        if (disp.get("use_default_animation") instanceof com.google.gson.JsonPrimitive own && own.isString()) {
            String name = own.getAsString().toLowerCase(java.util.Locale.ROOT);
            byte[] bytes = GunInputs.OWN_ANIMATIONS.contains(name)
                    ? files.internalAnimation(name + "_default.animation.json", GunInputs.MAX_ANIMATION_BYTES) : null;
            if (bytes == null) {
                unread = true;
            } else {
                animations.put(GunInputs.INTERNAL + name, bytes);
            }
        }
        GunInputs in = new GunInputs(gun, displayBytes, model, textureBytes, farModel, farBytes, animations);
        try {
            in.checkValues();
        } catch (BadModelException tooMany) {
            if (animations.isEmpty()) {
                throw tooMany;
            }
            in = new GunInputs(gun, displayBytes, model, textureBytes, farModel, farBytes, Map.of());
            in.checkValues();
            unread = true;
        }
        return new PackGun(in, display, texture.toString(), farTexture == null ? null : farTexture.toString(), unread);
    }

    /**
     * The bones the gun's animations move; every bone the models have when an animation was not read or does not read:
     * each then keeps its paint to itself, as if it could move away from the ones over it.
     */
    Set<String> moving(JsonObject geometry, @Nullable JsonObject far, RegionWork work) {
        if (!unread) {
            try {
                return files.moving(work);
            } catch (RegionWork.TooMuch e) {
                throw e;
            } catch (BadModelException e) {
                // not laid out as Bedrock's are
            }
        }
        Set<String> all = new HashSet<>();
        ModelFaces.bones(geometry).forEach(b -> all.add(ModelFaces.name(b)));
        if (far != null) {
            ModelFaces.bones(far).forEach(b -> all.add(ModelFaces.name(b)));
        }
        return all;
    }

    /**
     * A digest of everything here but the gun's id, for {@code RegionCache}: never one of {@link GunInputs#key}'s. Two
     * guns drawn from one display file have the same regions, and what an override says of either is in the rules
     * ({@link PackRegions#rules}).
     */
    public String key() {
        MessageDigest d;
        try {
            d = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        for (String part : new String[]{"taczspray pack gun", Integer.toString(VERSION), display,
                Boolean.toString(unread), files.filesKey()}) {
            byte[] b = part.getBytes(StandardCharsets.UTF_8);
            d.update(ByteBuffer.allocate(4).putInt(b.length).array());
            d.update(b);
        }
        return HexFormat.of().formatHex(d.digest());
    }

    private static String named(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new BadModelException("no " + key);
        }
        return e.getAsString();
    }

    /**
     * {@code pack:gun/m4} as the file {@code <folder>/gun/m4<ext>} of {@code pack}'s; a name without a namespace is
     * {@code minecraft}'s, as the game takes it. No part of the path may be empty, {@code .} or {@code ..}.
     */
    private static Resource resource(String name, String folder, String ext) {
        int colon = name.indexOf(':');
        String namespace = colon < 0 ? MINECRAFT : name.substring(0, colon);
        String path = name.substring(colon + 1);
        if (!NAMESPACE.matcher(namespace).matches() || namespace.equals(".") || namespace.equals("..")
                || !PATH.matcher(path).matches()) {
            throw new BadModelException("not a resource's name: " + GunInputs.shown(name));
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new BadModelException("refusing the path " + GunInputs.shown(name));
            }
        }
        return new Resource(namespace, folder + "/" + path + ext);
    }

    private static byte[] need(GunInputs.Files files, Resource of, int limit) {
        byte[] bytes = files.pack(of.namespace(), of.path(), limit);
        if (bytes == null) {
            throw new BadModelException(of + " is not in the game's resources");
        }
        if (bytes.length > limit) {
            throw GunInputs.Files.tooLong(of.toString(), limit);
        }
        return bytes;
    }
}
