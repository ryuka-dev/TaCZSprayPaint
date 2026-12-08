package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The parts a gun's model has and which sits inside which, as the gun pack's own model file has them: every bone of
 * the geometry TaCZ draws, the cartridges and whatever else the model written for an editor leaves out included.
 * What a finish names in {@code "bone"} is asked here, so that what is said about it is true of the gun in the game.
 */
public final class Skeleton {
    /** No model known: nothing can be said about a name. */
    public static final Skeleton NONE = new Skeleton(Map.of());
    /** As far outward as a part's place is followed; a model that goes round in a circle ends here. */
    private static final int DEEPEST = 64;
    /** Bones a gun pack has for itself, which hold no part of the gun: never the name someone meant. */
    private static final Pattern NOT_A_PART = Pattern.compile("^(root|camera)$|view$", Pattern.CASE_INSENSITIVE);

    private final Map<String, String> inside;

    private Skeleton(Map<String, String> inside) {
        this.inside = inside;
    }

    /**
     * @param geoJson a gun pack's model file, as loose as TaCZ reads them; null when it was not to be found
     * @return its first geometry's bones, or {@link #NONE} when it does not read as a model
     */
    public static Skeleton of(@Nullable String geoJson) {
        if (geoJson == null) {
            return NONE;
        }
        try {
            JsonElement read = StudioFiles.loose(geoJson);
            JsonArray bones = read.getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                    .getAsJsonArray("bones");
            Map<String, String> inside = new HashMap<>();
            for (JsonElement e : bones) {
                JsonObject bone = e.getAsJsonObject();
                if (bone.has("name")) {
                    inside.put(bone.get("name").getAsString(),
                            bone.has("parent") ? bone.get("parent").getAsString() : "");
                }
            }
            return inside.isEmpty() ? NONE : new Skeleton(Map.copyOf(inside));
        } catch (RuntimeException e) {
            // a gun pack's file can be anything: no model is known, and nothing is said about names
            return NONE;
        }
    }

    public boolean isEmpty() {
        return inside.isEmpty();
    }

    public boolean has(String part) {
        return inside.containsKey(part);
    }

    /** The parts a part is inside, the nearest first, outward to the outermost. */
    public List<String> around(String part) {
        List<String> out = new ArrayList<>();
        String at = inside.get(part);
        while (at != null && !at.isEmpty() && out.size() < DEEPEST && !out.contains(at)) {
            out.add(at);
            at = inside.get(at);
        }
        return out;
    }

    /**
     * Whether TaCZ shows a part only at times: a cartridge, a shell or the like, or anything inside one. An item on
     * such a part is drawn only while the part is shown.
     */
    public boolean shownAtTimes(String part) {
        if (cartridges(part)) {
            return true;
        }
        for (String around : around(part)) {
            if (cartridges(around)) {
                return true;
            }
        }
        return false;
    }

    /** A folder named for two things at once holds more than a cartridge: what is in it goes by its own name. */
    private static boolean cartridges(String part) {
        return StudioFiles.leftOut(part) && !part.contains("_and_");
    }

    /** The part someone who wrote {@code written} probably meant; null when none is close. */
    @Nullable
    public String meant(String written) {
        return Words.meant(written, inside.keySet().stream().filter(n -> !NOT_A_PART.matcher(n).find()).toList());
    }

    /** {@link #around} without the bones a gun pack has for itself, which nobody is to pick. */
    public List<String> partsAround(String part) {
        return around(part).stream().filter(n -> !NOT_A_PART.matcher(n).find()).toList();
    }
}
