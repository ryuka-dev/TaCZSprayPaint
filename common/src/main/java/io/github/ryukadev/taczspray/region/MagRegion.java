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
 *
 * <p>Each level reads the model anew, as the generator did: a face the texels of two levels name (an owner on the gun's
 * body, say) is two faces to {@link TexelsWriter}, which tells faces apart by identity, and is listed twice. 16 of the
 * shipped {@code mags.bin} have such repeats (901 records); sharing one {@link ModelFaces#load} between the levels
 * would change their bytes, which only {@code regionParity} would catch.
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
        return mark(base, geometry, bones, moving, RegionWork.unpaused());
    }

    /** {@link #mark(TextureAlpha, JsonObject, List, Set)}, counted as work. */
    public static List<PaintRegion.Texel> mark(TextureAlpha base, JsonObject geometry, List<String> bones,
                                               @Nullable Set<String> moving, RegionWork work) {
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
                    moving), work);
            for (PaintRegion.Texel t : found.texels()) {
                work.add(RegionWork.Kind.PASS, 1);
                texels.putIfAbsent(((long) t.x() << 32) | (t.y() & 0xffffffffL), t);
            }
            // one marking is held to the limit; the levels together are too
            if (texels.size() > RegionLimits.TEXELS) {
                throw new RegionWork.TooMuch("more than " + RegionLimits.TEXELS + " texels on the longer magazines");
            }
        }
        return new ArrayList<>(texels.values());
    }
}
