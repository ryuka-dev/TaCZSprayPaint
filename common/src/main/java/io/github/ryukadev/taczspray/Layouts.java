package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.region.LayoutKey;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * How each gun's texture is laid out on the installed TaCZ, by name: the gun's whole-gun region directory under
 * {@code assets/taczspray/finishes/} ({@code regions.json} lists them per TaCZ release family). A {@link Picture} is
 * painted for one layout and fits no other, so the server checks a picture's against the gun's before offering it.
 *
 * <p>The names are frozen in {@code layouts.json}, with the size of each layout's texture and far texture and the
 * {@link LayoutKey}s of the default gun packs' guns laid out that way, near and far apart (written by {@code ./gradlew
 * :common:freezeLayouts}). A server reads sizes from it and never a gun pack; a client checks that a gun's models in
 * the gun packs it has are laid out as one of those (or as the paper a picture says it was painted on) before it
 * paints a picture on them. A name says where to find the papers a picture painted for it fits; whether it fits a gun
 * is the keys' to say, so two names with a paper in common take each other's pictures.
 *
 * <p>Read from the mod's own jar by class path, not through the game's resources: a dedicated server has no client
 * resources, but the files are in its jar all the same.
 */
public final class Layouts {
    private static final String DATA = "/assets/taczspray/finishes/";
    /** The version of {@code layouts.json} read here. */
    static final int TABLE = 2;
    private final JsonObject regions;
    private final JsonObject table;
    private final String tacz;

    private Layouts(JsonObject regions, JsonObject table, String tacz) {
        this.regions = regions;
        this.table = table;
        this.tacz = tacz;
    }

    /**
     * @param tacz the installed TaCZ's version numbers ("1.1.8")
     * @throws IOException when the mod's jar has no {@code regions.json} or {@code layouts.json}, or one does not read
     */
    public static Layouts load(String tacz) throws IOException {
        return of(read("regions.json"), read("layouts.json"), tacz);
    }

    /**
     * The layouts as these files give them.
     *
     * @throws IOException when {@code table} is not a {@code layouts.json} this reads
     */
    static Layouts of(JsonObject regions, JsonObject table, String tacz) throws IOException {
        try {
            if (table.get("v").getAsInt() != TABLE || table.get("key").getAsInt() != LayoutKey.VERSION) {
                throw new IOException("layouts.json is of another version (" + table.get("v") + ", key "
                        + table.get("key") + ")");
            }
            JsonObject layouts = table.getAsJsonObject("layouts");
            if (layouts == null) {
                throw new IOException("layouts.json has no layouts");
            }
            return new Layouts(regions, layouts, tacz);
        } catch (RuntimeException e) {
            throw new IOException("layouts.json does not read: " + e);
        }
    }

    private static JsonObject read(String name) throws IOException {
        try (InputStream in = Layouts.class.getResourceAsStream(DATA + name)) {
            if (in == null) {
                throw new IOException("the mod's jar has no " + DATA + name);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException(name + " does not read: " + e.getMessage());
        }
    }

    public String tacz() {
        return tacz;
    }

    /**
     * The layout of a gun's texture on the installed TaCZ, or null when the mod has no data for that gun on it.
     *
     * @param gun TaCZ's gun id, {@code tacz:ak47}
     */
    @Nullable
    public String of(String gun) {
        JsonObject of = gun.startsWith("tacz:") ? regions.getAsJsonObject(path(gun)) : null;
        if (of == null || !of.has("full")) {
            return null;
        }
        JsonElement full = of.get("full");
        if (full.isJsonPrimitive()) {
            return full.getAsString();
        }
        JsonObject byFamily = full.getAsJsonObject();
        String family = ReleaseFamily.choose(byFamily.keySet(), tacz);
        return family == null ? null : byFamily.get(family).getAsString();
    }

    /** Every gun the mod has a layout for on the installed TaCZ, by its id ({@code tacz:ak47}), with that layout. */
    Map<String, String> guns() {
        Map<String, String> out = new TreeMap<>();
        for (String path : regions.keySet()) {
            String layout = of("tacz:" + path);
            if (layout != null) {
                out.put("tacz:" + path, layout);
            }
        }
        return out;
    }

    /** The TaCZ release families a layout of this gun serves ("1.1.7", "1.1.8"), for telling an owner; may be empty. */
    public Set<String> familiesOf(String gun, String layout) {
        Set<String> out = new TreeSet<>(ReleaseFamily::compare);
        JsonObject of = regions.getAsJsonObject(path(gun));
        if (of != null && of.has("full") && of.get("full").isJsonObject()) {
            of.getAsJsonObject("full").entrySet().forEach(e -> {
                if (e.getValue().getAsString().equals(layout)) {
                    out.add(e.getKey());
                }
            });
        }
        return out;
    }

    /** The width and height of the texture a layout is of. */
    public int[] size(String layout) throws IOException {
        int[] size = pair(entry(layout), "size");
        if (size == null) {
            throw new IOException("layouts.json gives no size for " + layout);
        }
        return size;
    }

    /**
     * The width and height of the texture of the low-detail model that goes with a layout, which is another texture
     * laid out another way; null when that gun has no such model.
     */
    @Nullable
    public int[] farSize(String layout) throws IOException {
        return pair(entry(layout), "far");
    }

    /**
     * Whether a gun whose near model is laid out as {@code key} says ({@link LayoutKey.Keys#near}) is laid out as
     * {@code layout} is: as one of the default gun packs' guns of that layout. A picture painted for the layout lands
     * where it was painted only then (or on the paper it says it was painted on).
     */
    public boolean fitsNear(String layout, String key) throws IOException {
        return keys(layout, "near_keys").has(key);
    }

    /** The same for the far model ({@link LayoutKey.Keys#far}) and a picture painted for it. */
    public boolean fitsFar(String layout, String key) throws IOException {
        return keys(layout, "far_keys").has(key);
    }

    /**
     * Whether a picture painted for one layout fits a gun of the other: whether some default gun pack's gun of the one
     * and some of the other have their near models laid out alike. Layouts are named after their regions, which may
     * differ where their textures are laid out the same.
     */
    public boolean sameNear(String a, String b) throws IOException {
        if (a.equals(b)) {
            entry(a);
            return true;
        }
        JsonObject theirs = keys(b, "near_keys");
        for (String key : keys(a, "near_keys").keySet()) {
            if (theirs.has(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The TaCZ releases whose default gun pack has a gun whose near model is laid out as {@code layout} the way
     * {@code key} says, for telling an owner; empty when none has.
     */
    public Set<String> releasesOf(String layout, String key) throws IOException {
        JsonObject keys = keys(layout, "near_keys");
        Set<String> out = new TreeSet<>();
        if (keys.has(key)) {
            keys.getAsJsonArray(key).forEach(e -> out.add(e.getAsString()));
        }
        return out;
    }

    private JsonObject keys(String layout, String which) throws IOException {
        JsonElement keys = entry(layout).get(which);
        if (keys == null) {
            return new JsonObject();
        }
        if (!keys.isJsonObject()) {
            throw new IOException("layouts.json's " + which + " of " + layout + " is not a table");
        }
        return keys.getAsJsonObject();
    }

    private JsonObject entry(String layout) throws IOException {
        if (!Picture.LAYOUT.matcher(layout).matches()) {
            throw new IOException("bad layout name " + layout);
        }
        JsonElement e = table.get(layout);
        if (e == null || !e.isJsonObject()) {
            throw new IOException("the mod has no layout " + layout);
        }
        return e.getAsJsonObject();
    }

    @Nullable
    private static int[] pair(JsonObject entry, String key) throws IOException {
        JsonElement e = entry.get(key);
        if (e == null || e.isJsonNull()) {
            return null;
        }
        try {
            int w = e.getAsJsonArray().get(0).getAsInt();
            int h = e.getAsJsonArray().get(1).getAsInt();
            if (w < 1 || h < 1 || e.getAsJsonArray().size() != 2) {
                throw new IllegalArgumentException("not a size");
            }
            return new int[]{w, h};
        } catch (RuntimeException x) {
            throw new IOException("layouts.json's " + key + " is not a width and height");
        }
    }

    private static String path(String gun) {
        return gun.substring(gun.indexOf(':') + 1);
    }
}
