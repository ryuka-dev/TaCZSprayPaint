package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * What someone who puts gun packs together wrote of guns the mod does not know: which bones are a gun's shell, which
 * its whole paint leaves bare, how its far model is fitted, or that it is not painted at all. A JSON object of gun ids
 * ({@code <namespace>:<path>}), each either {@code false} or an object with any of
 *
 * <pre>
 * "shell": {"include": [bone, ...], "exclude": [bone, ...]}
 * "full":  {"exclude": [bone, ...]}
 * "lod":   {"scale": "none", "facing": 0 to 1}
 * "note":  anything, for people
 * </pre>
 *
 * as the mod's own {@code guns.json} writes them ({@link GunSpec}). Bones are named as the model has them, each with
 * what is under it. The file is a player's to edit, so it is held to limits, and a gun written wrongly costs that gun
 * only, with the reason said.
 */
public final class OverrideFile {
    /** A file longer than this is not read. */
    public static final int MAX_BYTES = 256 << 10;
    /** At most this many guns in a file, and bones in a list. */
    public static final int MAX_GUNS = 4096;
    public static final int MAX_BONES = 512;
    private static final Pattern GUN = Pattern.compile("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}");

    /**
     * One gun's entry.
     *
     * @param shell   the bones its shell paints; null when it says nothing of them
     * @param bare    the bones the whole gun leaves bare; null when it says nothing of them
     * @param lod     how the shell's far model is fitted; null for the bounding boxes
     * @param painted false for a gun that shows no finish
     * @param rules   what it says, written out the same way for the same entry: part of a region's cache key
     * @param file    the name of the file it is in, for what is said of it; no part of the key
     */
    public record Gun(@Nullable GunSpec.Region shell, @Nullable List<String> bare, @Nullable GunSpec.LodFit lod,
                      boolean painted, String rules, String file) {
    }

    private OverrideFile() {
    }

    /**
     * The guns of a file, in its order. What cannot be read of it is passed over and told to {@code said}, one line for
     * each gun (or one for the file, when none of it can be).
     *
     * @param file its name
     */
    public static Map<String, Gun> read(byte[] json, String file, Consumer<String> said) {
        JsonElement root;
        try {
            if (json.length > MAX_BYTES) {
                throw new BadModelException("is longer than " + MAX_BYTES + " bytes");
            }
            root = GunInputs.json(json, "the file");
            if (!root.isJsonObject()) {
                throw new BadModelException("is not an object of guns");
            }
            if (root.getAsJsonObject().size() > MAX_GUNS) {
                throw new BadModelException("has more than " + MAX_GUNS + " guns");
            }
        } catch (BadModelException e) {
            said.accept("not read: " + e.getMessage());
            return Map.of();
        }
        Map<String, Gun> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
            String gun = e.getKey();
            try {
                if (!GUN.matcher(gun).matches()) {
                    throw new BadModelException("not a gun's id (<namespace>:<name>)");
                }
                out.put(gun, gun(e.getValue(), file));
            } catch (BadModelException bad) {
                said.accept(GunInputs.shown(gun) + " left out: " + bad.getMessage());
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static Gun gun(JsonElement e, String file) {
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && !e.getAsBoolean()) {
            return new Gun(null, null, null, false, "false", file);
        }
        if (!e.isJsonObject()) {
            throw new BadModelException("want false, or an object with \"shell\", \"full\" or \"lod\"");
        }
        GunSpec.Region shell = null;
        List<String> bare = null;
        GunSpec.LodFit lod = null;
        JsonObject ruled = new JsonObject();
        for (Map.Entry<String, JsonElement> kv : e.getAsJsonObject().entrySet()) {
            JsonElement value = kv.getValue();
            switch (kv.getKey()) {
                case "shell" -> {
                    JsonObject o = object(value, "shell", "include", "exclude");
                    if (!o.has("include")) {
                        throw new BadModelException("\"shell\" names no bones to \"include\"");
                    }
                    shell = new GunSpec.Region(bones(o.get("include"), "shell.include"),
                            o.has("exclude") ? bones(o.get("exclude"), "shell.exclude") : List.of());
                    if (shell.include().isEmpty()) {
                        throw new BadModelException("\"shell.include\" is empty");
                    }
                }
                case "full" -> {
                    JsonObject o = object(value, "full", "exclude");
                    if (!o.has("exclude")) {
                        throw new BadModelException("\"full\" names no bones to \"exclude\"");
                    }
                    bare = bones(o.get("exclude"), "full.exclude");
                }
                case "lod" -> lod = lod(object(value, "lod", "scale", "facing"));
                case "note" -> {
                    continue;
                }
                default -> throw new BadModelException("does not know " + GunInputs.shown(kv.getKey())
                        + " (\"shell\", \"full\", \"lod\" and \"note\" are what there is)");
            }
            ruled.add(kv.getKey(), value);
        }
        if (ruled.size() == 0) {
            throw new BadModelException("says nothing");
        }
        return new Gun(shell, bare, lod, true, ruled.toString(), file);
    }

    private static JsonObject object(JsonElement e, String what, String... known) {
        if (!e.isJsonObject()) {
            throw new BadModelException("\"" + what + "\" is not an object");
        }
        for (String key : e.getAsJsonObject().keySet()) {
            if (!List.of(known).contains(key)) {
                throw new BadModelException("\"" + what + "\" does not know " + GunInputs.shown(key));
            }
        }
        return e.getAsJsonObject();
    }

    private static List<String> bones(JsonElement e, String what) {
        if (!e.isJsonArray()) {
            throw new BadModelException("\"" + what + "\" is not a list of bones");
        }
        JsonArray a = e.getAsJsonArray();
        if (a.size() > MAX_BONES) {
            throw new BadModelException("\"" + what + "\" names more than " + MAX_BONES + " bones");
        }
        List<String> out = new ArrayList<>(a.size());
        for (JsonElement n : a) {
            if (!n.isJsonPrimitive() || !n.getAsJsonPrimitive().isString()
                    || n.getAsString().isEmpty() || n.getAsString().length() > ModelFaces.MAX_NAME) {
                throw new BadModelException("\"" + what + "\" has something that is not a bone's name");
            }
            out.add(n.getAsString());
        }
        return out;
    }

    private static GunSpec.LodFit lod(JsonObject o) {
        if (o.size() == 0) {
            throw new BadModelException("\"lod\" says nothing");
        }
        JsonElement scale = o.get("scale");
        if (scale != null && !(scale.isJsonPrimitive() && scale.getAsJsonPrimitive().isString()
                && scale.getAsString().equals("none"))) {
            throw new BadModelException("\"lod.scale\" can only be \"none\"");
        }
        Double facing = null;
        if (o.has("facing")) {
            facing = ModelFaces.number(o.get("facing"), "\"lod.facing\"");
            if (!(facing >= 0 && facing <= 1)) {
                throw new BadModelException("\"lod.facing\" is a number from 0 to 1");
            }
        }
        return new GunSpec.LodFit(scale != null, facing);
    }
}
