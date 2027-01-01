package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which bones each default gun's two regions paint, as the mod's own {@code guns.json} writes them (the file the shipped
 * regions were made from, carried in the jar as {@value #RESOURCE}): the shell (receiver, handguard, stock, grip) per
 * gun, with a version per TaCZ release where the models differ; the whole gun, which is the model's root less the
 * ammunition a few guns leave bare; and, for the shell's far model, how the two models are laid over each other
 * ({@link LodFit}).
 *
 * <p>Releases are named as the file names them: the version of TaCZ the default gun pack was unpacked from
 * ({@link #RELEASES}).
 */
public final class GunSpec {
    /** Where the jar carries the file. */
    public static final String RESOURCE = "/taczspray-region/guns.json";
    /** The releases a key may name after its "@", as the file's generator knew them. */
    public static final Set<String> RELEASES = Set.of("1.1.6", "1.1.7", "1.1.8", "1.2.0");
    private static final Set<String> KEYS = Set.of("shell", "note", "lod", "full");

    private final Map<String, JsonObject> guns;

    private GunSpec(Map<String, JsonObject> guns) {
        this.guns = guns;
    }

    /** A gun's two regions. */
    public enum Cover {
        SHELL("shell"), FULL("full");

        private final String key;

        Cover(String key) {
            this.key = key;
        }

        /** As the data names it ("shell", "full"). */
        public String key() {
            return key;
        }

        /** @throws IllegalArgumentException for a name that is neither */
        public static Cover of(String key) {
            for (Cover c : values()) {
                if (c.key.equals(key)) {
                    return c;
                }
            }
            throw new IllegalArgumentException("not a cover: " + key);
        }
    }

    /**
     * The bones a region paints: those under {@code include}, less those under {@code exclude}, less what is never seen
     * or never painted ({@link BoneRules}).
     */
    public record Region(List<String> include, List<String> exclude) {
        public Region {
            include = List.copyOf(include);
            exclude = List.copyOf(exclude);
        }
    }

    /**
     * How the shell's far model is laid over the near model, where the bounding boxes do not line up.
     *
     * @param sameSpace the two models are taken to be in one space: neither moved nor scaled
     * @param facing    when not null, only near faces whose normal makes a dot product of at least this with the far
     *                  face's are looked at (all of them when none does)
     */
    public record LodFit(boolean sameSpace, @Nullable Double facing) {
    }

    /** The file the jar carries. */
    public static GunSpec shipped() {
        try (InputStream in = GunSpec.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("the jar has no " + RESOURCE);
            }
            return read(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Reads and checks the file as its generator did ({@code regions.check_spec}): a key or value it does not know is
     * refused, as a misspelt one would silently change nothing.
     *
     * @throws IllegalArgumentException for a file that is not one
     */
    public static GunSpec read(byte[] json) {
        JsonElement root;
        try {
            root = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("guns.json is not JSON: " + e.getMessage(), e);
        }
        if (!root.isJsonObject()) {
            throw new IllegalArgumentException("guns.json is not an object");
        }
        Map<String, JsonObject> guns = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> g : root.getAsJsonObject().entrySet()) {
            String gun = g.getKey();
            if (!g.getValue().isJsonObject()) {
                throw new IllegalArgumentException("guns.json " + gun + ": not an object");
            }
            JsonObject entry = g.getValue().getAsJsonObject();
            for (Map.Entry<String, JsonElement> kv : entry.entrySet()) {
                String key = kv.getKey();
                int at = key.indexOf('@');
                String base = at < 0 ? key : key.substring(0, at);
                String release = at < 0 ? "" : key.substring(at + 1);
                if (!KEYS.contains(base) || (!release.isEmpty() && !RELEASES.contains(release))
                        || (base.equals("full") && !release.isEmpty()) || (at >= 0 && release.isEmpty())) {
                    throw new IllegalArgumentException("guns.json " + gun + ": unknown key " + key);
                }
                JsonElement value = kv.getValue();
                switch (base) {
                    case "shell" -> region(gun, key, value);
                    case "lod" -> {
                        if (value.isJsonNull()) {
                            throw new IllegalArgumentException("guns.json " + gun + "." + key
                                    + ": null; leave the key out for the bounding-box fit");
                        }
                        lodFit(gun, value);
                    }
                    case "full" -> fullExclude(gun, value);
                    default -> {
                        // a note, for people
                    }
                }
            }
            if (!entry.has("shell")) {
                throw new IllegalArgumentException("guns.json " + gun + ": no shell");
            }
            guns.put(gun, entry);
        }
        return new GunSpec(Collections.unmodifiableMap(guns));
    }

    /** The guns the file has, in its order. */
    public Set<String> guns() {
        return guns.keySet();
    }

    /**
     * The gun's rules as they decide its regions, written out the same way every time (its entry without the notes for
     * people): part of a cache key, so that a region kept from other rules is not taken for these.
     *
     * @throws IllegalArgumentException when the spec has no such gun
     */
    public String rules(String gun) {
        JsonObject entry = guns.get(gun);
        if (entry == null) {
            throw new IllegalArgumentException("guns.json has no " + gun);
        }
        JsonObject ruled = new JsonObject();
        for (Map.Entry<String, JsonElement> kv : entry.entrySet()) {
            if (!kv.getKey().equals("note") && !kv.getKey().startsWith("note@")) {
                ruled.add(kv.getKey(), kv.getValue());
            }
        }
        return ruled.toString();
    }

    public boolean has(String gun) {
        return guns.containsKey(gun);
    }

    /**
     * The region as the generator chose it for a release: the shell written for it ("shell@release", else "shell"), or
     * the whole gun ({@code full_region}: the model's roots, less the ammunition "full" names).
     *
     * @param geometry the gun's near model, whose roots the whole gun starts from
     * @throws IllegalArgumentException for a gun the file does not have
     * @throws BadModelException        when the model's bones cannot be read
     */
    public Region region(String gun, Cover cover, String release, JsonObject geometry) {
        JsonObject entry = entry(gun);
        if (cover == Cover.SHELL) {
            return region(gun, "shell", forRelease(entry, "shell", release));
        }
        JsonElement full = entry.get("full");
        return new Region(roots(geometry), full == null ? List.of() : fullExclude(gun, full));
    }

    /**
     * How the far model of this cover is fitted: the shell's "lod@release", else "lod"; null (the bounding boxes) when
     * neither is written, and always for the whole gun.
     */
    @Nullable
    public LodFit lodFit(String gun, Cover cover, String release) {
        JsonObject entry = entry(gun);
        if (cover != Cover.SHELL) {
            return null;
        }
        JsonElement value = forRelease(entry, "lod", release);
        return value == null ? null : lodFit(gun, value);
    }

    /**
     * The model's roots as the generator took them ({@code root_of}): a bone named "root" when there is one, else every
     * bone without a parent, in the file's order.
     */
    public static List<String> roots(JsonObject geometry) {
        List<JsonObject> bones = ModelFaces.bones(geometry);
        for (JsonObject b : bones) {
            if (ModelFaces.name(b).equals("root")) {
                return List.of("root");
            }
        }
        List<String> out = new ArrayList<>();
        for (JsonObject b : bones) {
            if (ModelFaces.parent(b) == null) {
                out.add(ModelFaces.name(b));
            }
        }
        return out;
    }

    /**
     * The bones a region paints ({@code regions.painted_bones}): those under its include, less those never seen, never
     * painted and under its exclude.
     *
     * @throws BadModelException when a bone named is not in the model
     */
    public static Set<String> paintedBones(JsonObject geometry, Region region) {
        Set<String> out = new HashSet<>(BoneRules.subtree(geometry, region.include()));
        out.removeAll(BoneRules.hidden(geometry, BoneRules.HIDDEN));
        out.removeAll(BoneRules.hidden(geometry, BoneRules.UNPAINTED));
        if (!region.exclude().isEmpty()) {
            out.removeAll(BoneRules.subtree(geometry, region.exclude()));
        }
        return out;
    }

    private JsonObject entry(String gun) {
        JsonObject entry = guns.get(gun);
        if (entry == null) {
            throw new IllegalArgumentException("guns.json has no " + gun);
        }
        return entry;
    }

    @Nullable
    private static JsonElement forRelease(JsonObject entry, String key, String release) {
        JsonElement e = entry.get(key + "@" + release);
        return e != null ? e : entry.get(key);
    }

    private static Region region(String gun, String key, JsonElement value) {
        if (!value.isJsonObject()) {
            throw shellShape(gun, key);
        }
        JsonObject o = value.getAsJsonObject();
        for (String k : o.keySet()) {
            if (!k.equals("include") && !k.equals("exclude")) {
                throw shellShape(gun, key);
            }
        }
        if (!o.has("include")) {
            throw shellShape(gun, key);
        }
        List<String> include = names(o.get("include"), gun + "." + key + ".include");
        List<String> exclude = o.has("exclude") ? names(o.get("exclude"), gun + "." + key + ".exclude") : List.of();
        return new Region(include, exclude);
    }

    private static IllegalArgumentException shellShape(String gun, String key) {
        return new IllegalArgumentException("guns.json " + gun + "." + key
                + ": want {\"include\": [...], \"exclude\": [...]}");
    }

    private static List<String> fullExclude(String gun, JsonElement value) {
        if (!value.isJsonObject() || !value.getAsJsonObject().keySet().equals(Set.of("exclude"))) {
            throw new IllegalArgumentException("guns.json " + gun + ".full: want {\"exclude\": [bone, ...]}");
        }
        return names(value.getAsJsonObject().get("exclude"), gun + ".full.exclude");
    }

    private static List<String> names(JsonElement e, String what) {
        if (!e.isJsonArray()) {
            throw new IllegalArgumentException("guns.json " + what + ": not a list");
        }
        List<String> out = new ArrayList<>();
        for (JsonElement n : (JsonArray) e) {
            if (!n.isJsonPrimitive() || !n.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("guns.json " + what + ": not a bone's name: " + n);
            }
            out.add(n.getAsString());
        }
        return out;
    }

    /** {@code regions.lod_fit}: only "scale": "none" and "facing" from 0 to 1, at least one of them. */
    private static LodFit lodFit(String gun, JsonElement value) {
        if (!value.isJsonObject() || value.getAsJsonObject().size() == 0) {
            throw lodShape(gun, value);
        }
        JsonObject o = value.getAsJsonObject();
        for (String k : o.keySet()) {
            if (!k.equals("scale") && !k.equals("facing")) {
                throw lodShape(gun, value);
            }
        }
        boolean same = false;
        if (o.has("scale")) {
            JsonElement s = o.get("scale");
            if (!s.isJsonPrimitive() || !s.getAsJsonPrimitive().isString() || !s.getAsString().equals("none")) {
                throw new IllegalArgumentException("guns.json " + gun + ": lod's scale can only be \"none\": " + value);
            }
            same = true;
        }
        Double facing = null;
        if (o.has("facing")) {
            JsonElement f = o.get("facing");
            if (!f.isJsonPrimitive() || !((JsonPrimitive) f).isNumber()) {
                throw new IllegalArgumentException("guns.json " + gun + ": lod's facing is a number from 0 to 1: "
                        + value);
            }
            double d = f.getAsDouble();
            if (!(d >= 0 && d <= 1)) {
                throw new IllegalArgumentException("guns.json " + gun + ": lod's facing is a number from 0 to 1: "
                        + value);
            }
            facing = d;
        }
        return new LodFit(same, facing);
    }

    private static IllegalArgumentException lodShape(String gun, JsonElement value) {
        return new IllegalArgumentException("guns.json " + gun + ": lod takes only \"scale\" and \"facing\": " + value);
    }
}
