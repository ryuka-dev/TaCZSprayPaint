package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.PackGun;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Which gun and cover each region's directory name stands for, as {@code finishes/regions.json} names them for the
 * TaCZ release being played: a gun's shell and full regions, one name for every release or one for each family of
 * releases whose models differ.
 *
 * <p>The guns that file does not know have no directories: a region of one is called what it is ({@link #other}), which
 * no directory can be, and is read back out of its name.
 */
public final class RegionNames {
    private static final String OTHER = "pack ";

    /**
     * What a region is: a gun and how much of it is painted.
     *
     * @param gun     its short name ({@code ak47}); its whole id for one the mod has no rules for
     * @param display null for a gun the mod has rules for; the id of the display file such another is drawn from
     */
    public record Target(String gun, GunSpec.Cover cover, @Nullable String display) {
        public Target(String gun, GunSpec.Cover cover) {
            this(gun, cover, null);
        }
    }

    private final Map<String, Target> targets;

    private RegionNames(Map<String, Target> targets) {
        this.targets = targets;
    }

    /**
     * @param regions {@code finishes/regions.json}
     * @param choose  the family among a gun's names that the release being played reads (null for none)
     * @throws IllegalArgumentException for a file not laid out as that one is
     */
    public static RegionNames read(JsonObject regions, Function<Set<String>, String> choose) {
        Map<String, Target> out = new HashMap<>();
        for (Map.Entry<String, JsonElement> gun : regions.entrySet()) {
            if (!gun.getValue().isJsonObject()) {
                throw new IllegalArgumentException("regions.json " + gun.getKey() + ": not an object");
            }
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                JsonElement name = gun.getValue().getAsJsonObject().get(cover.key());
                if (name == null) {
                    continue;
                }
                String dir;
                if (name.isJsonPrimitive()) {
                    dir = name.getAsString();
                } else if (name.isJsonObject()) {
                    String family = choose.apply(name.getAsJsonObject().keySet());
                    if (family == null) {
                        continue;
                    }
                    dir = name.getAsJsonObject().get(family).getAsString();
                } else {
                    throw new IllegalArgumentException("regions.json " + gun.getKey() + "." + cover.key());
                }
                out.put(dir, new Target(gun.getKey(), cover));
            }
        }
        return new RegionNames(Collections.unmodifiableMap(out));
    }

    /**
     * What the region of a gun the mod has no rules for is called.
     *
     * @param gun     the gun's id, {@code <namespace>:<path>}
     * @param display the id of the display file it is drawn from
     */
    public static String other(String gun, String display, GunSpec.Cover cover) {
        return OTHER + cover.key() + " " + gun + " " + display;
    }

    /** What a region is, by what it is called; null for a name that is none of this release's. */
    @Nullable
    public Target target(String region) {
        Target known = targets.get(region);
        if (known != null || !region.startsWith(OTHER)) {
            return known;
        }
        String[] parts = region.split(" ", -1);
        if (parts.length != 4 || !PackGun.isId(parts[2]) || !PackGun.isId(parts[3])) {
            return null;
        }
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            if (cover.key().equals(parts[1])) {
                return new Target(parts[2], cover, parts[3]);
            }
        }
        return null;
    }

    /** The guns the mod has rules for that have regions in this release, by their short names, each with its covers. */
    public Map<String, Set<GunSpec.Cover>> guns() {
        Map<String, Set<GunSpec.Cover>> out = new TreeMap<>();
        for (Target t : targets.values()) {
            out.computeIfAbsent(t.gun(), g -> EnumSet.noneOf(GunSpec.Cover.class)).add(t.cover());
        }
        return out;
    }

    /** Every region of the guns the mod has rules for. */
    public Set<String> names() {
        return targets.keySet();
    }
}
