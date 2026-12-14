package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The bones a gun's animations move: those any animation in its animation files names, whatever it does with them.
 * The files are the display's own {@code animation}, its {@code default_animation}, and TaCZ's own default rifle or
 * pistol animation when the display asks for one ({@code use_default_animation}). The animation TaCZ adds at run time
 * for a jammed gun is not among them: it moves the bolts and slides the gun's own animations move already.
 */
public final class Animations {
    private Animations() {
    }

    /** The bones one animation file names, {@code path} only for messages. */
    public static Set<String> moving(String path, JsonElement file) {
        Set<String> names = new HashSet<>();
        if (!file.isJsonObject()) {
            throw new BadModelException(path + " is not an animation file");
        }
        JsonElement animations = file.getAsJsonObject().get("animations");
        if (animations == null) {
            return names;
        }
        if (!animations.isJsonObject()) {
            throw new BadModelException(path + ": animations is not an object");
        }
        for (Map.Entry<String, JsonElement> a : animations.getAsJsonObject().entrySet()) {
            if (!a.getValue().isJsonObject()) {
                throw new BadModelException(path + ": animation " + GunInputs.shown(a.getKey()) + " is not an object");
            }
            JsonElement bones = a.getValue().getAsJsonObject().get("bones");
            if (bones == null) {
                continue;
            }
            if (!bones.isJsonObject()) {
                throw new BadModelException(path + ": animation " + GunInputs.shown(a.getKey())
                        + "'s bones are not an object");
            }
            names.addAll(((JsonObject) bones).keySet());
        }
        return names;
    }
}
