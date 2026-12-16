package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The texels only the longer magazines use, for finishes painted by hand ({@code skingen.mag_region}): each level
 * marked as the gun looks with it on ({@link PaintRegion.Selection#magazine}), joined; a texel two levels use is the
 * lower level's. Texels the gun's body uses too are the body's and not here.
 */
public final class MagRegion {
    private MagRegion() {
    }

    /**
     * @param bones  the whole gun's region (its roots: the generator gives no exclude here)
     * @param moving the bones the gun's animations move
     * @return the texels, in the order first marked; none when the model has no longer magazine of its own
     */
    public static List<PaintRegion.Texel> mark(TextureAlpha base, JsonObject geometry, List<String> bones,
                                               @Nullable Set<String> moving) {
        Set<String> names = new HashSet<>();
        for (JsonObject b : ModelFaces.bones(geometry)) {
            names.add(ModelFaces.name(b));
        }
        Map<Long, PaintRegion.Texel> texels = new LinkedHashMap<>();
        for (String level : BoneRules.MAG_LEVELS) {
            if (!names.contains(level)) {
                continue;
            }
            PaintRegion.Result found = PaintRegion.mark(base, geometry, PaintRegion.Selection.magazine(bones, level,
                    moving));
            for (PaintRegion.Texel t : found.texels()) {
                texels.putIfAbsent(((long) t.x() << 32) | (t.y() & 0xffffffffL), t);
            }
        }
        return new ArrayList<>(texels.values());
    }
}
