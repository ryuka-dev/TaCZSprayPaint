package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.client.SkinTexels;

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
 * How each gun's texture is laid out on the installed TaCZ, by name: the gun's whole-gun texel directory under
 * {@code assets/taczspray/finishes/} ({@code regions.json} lists them per TaCZ release family). A {@link Picture} is
 * painted for one layout and fits no other, so the server checks a picture's against the gun's before offering it.
 *
 * <p>Read from the mod's own jar by class path, not through the game's resources: a dedicated server has no client
 * resources, but the files are in its jar all the same.
 */
public final class Layouts {
    private static final String DATA = "/assets/taczspray/finishes/";
    private final JsonObject regions;
    private final String tacz;

    private Layouts(JsonObject regions, String tacz) {
        this.regions = regions;
        this.tacz = tacz;
    }

    /**
     * @param tacz the installed TaCZ's version numbers ("1.1.8")
     * @throws IOException when the mod's jar has no {@code regions.json}
     */
    public static Layouts load(String tacz) throws IOException {
        try (InputStream in = Layouts.class.getResourceAsStream(DATA + "regions.json")) {
            if (in == null) {
                throw new IOException("the mod's jar has no " + DATA + "regions.json");
            }
            return new Layouts(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject(), tacz);
        } catch (RuntimeException e) {
            throw new IOException("regions.json does not read: " + e.getMessage());
        }
    }

    /** For tests: the layouts as this {@code regions.json} gives them. */
    static Layouts of(JsonObject regions, String tacz) {
        return new Layouts(regions, tacz);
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
        if (!Picture.LAYOUT.matcher(layout).matches()) {
            throw new IOException("bad layout name " + layout);
        }
        try (InputStream in = Layouts.class.getResourceAsStream(DATA + layout + "/main.bin")) {
            if (in == null) {
                throw new IOException("the mod has no layout " + layout);
            }
            return SkinTexels.size(in);
        }
    }

    /**
     * The width and height of the texture of the low-detail model that goes with a layout, which is another texture
     * laid out another way; null when that gun has no such model.
     */
    @Nullable
    public int[] farSize(String layout) throws IOException {
        if (!Picture.LAYOUT.matcher(layout).matches()) {
            throw new IOException("bad layout name " + layout);
        }
        try (InputStream in = Layouts.class.getResourceAsStream(DATA + layout + "/lod.bin")) {
            return in == null ? null : SkinTexels.size(in);
        }
    }

    private static String path(String gun) {
        return gun.substring(gun.indexOf(':') + 1);
    }
}
