package io.github.ryukadev.taczspray.client;

import com.tacz.guns.client.model.FunctionalBedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import io.github.ryukadev.taczspray.mixin.BedrockModelAccess;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The bones of a TaCZ gun's model as what a finish draws on them needs them: which bone each hangs on, and whether
 * TaCZ draws a bone's cubes just now.
 *
 * <p>Which bone one hangs on is read from the bones' children ({@link Parents}), not from the bone itself: a model in
 * the older file format notes no parent on its bones (every supported TaCZ release loads it so). Read once for each
 * model, and again only for another model. Render thread only.
 */
final class GunBones {
    private static final Map<BedrockModelAccess, Map<BedrockPart, BedrockPart>> PARENTS = new WeakHashMap<>();

    private GunBones() {
    }

    /**
     * The bone a bone hangs on in the model; null for one that hangs on none. One not found going down from the bones
     * drawn first is taken as it notes its parent itself.
     */
    @Nullable
    static BedrockPart parent(BedrockModelAccess model, BedrockPart bone) {
        BedrockPart found = PARENTS.computeIfAbsent(model, m -> Parents.of(m.taczspray$shouldRender(),
                p -> p.children)).get(bone);
        return found != null ? found : bone.getParent();
    }

    /**
     * Whether TaCZ draws the bone's cubes, and so those of the bones that hang on it, just now: it shows, and is not
     * one TaCZ draws by a renderer of its own at the moment (the hands, the muzzle flash, a shell, an attachment).
     */
    static boolean drawn(BedrockPart bone) {
        if (!bone.visible) {
            return false;
        }
        // as TaCZ asks it for every frame: it only says whether the bone is drawn by a renderer, and which
        return !(bone instanceof FunctionalBedrockPart functional && functional.functionalRenderer != null
                && functional.functionalRenderer.apply(bone) != null);
    }
}
