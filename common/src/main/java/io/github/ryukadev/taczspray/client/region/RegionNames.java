package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.region.GunSpec;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Which gun and cover each region's directory name stands for, as {@code finishes/regions.json} names them for the
 * TaCZ release being played: a gun's shell and full regions, one name for every release or one for each family of
 * releases whose models differ.
 */
public final class RegionNames {
    /** What a region is: a gun and how much of it is painted. */
    public record Target(String gun, GunSpec.Cover cover) {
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

    /** The gun and cover a region's directory stands for in this release; null for a name not among them. */
    @Nullable
    public Target target(String region) {
        return targets.get(region);
    }

    public Set<String> names() {
        return targets.keySet();
    }
}
