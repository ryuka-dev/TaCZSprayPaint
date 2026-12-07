package io.github.ryukadev.taczspray.mixin;

import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.api.client.animation.ObjectAnimation;
import io.github.ryukadev.taczspray.client.Inspection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells when TaCZ begins to play one of a gun's animations: an inspection is one, and TaCZ has no other word of it.
 * Every animation, run alone or from a queue, begins in this method. A TaCZ without it only goes without what
 * finishes do when inspected.
 */
@Mixin(value = AnimationController.class, remap = false)
public abstract class AnimationControllerMixin {
    @Inject(method = "run", at = @At("HEAD"), require = 0)
    private void taczspray$begins(int track, String animationName, ObjectAnimation.PlayType playType,
                                  float transitionTimeS, CallbackInfo ci) {
        Inspection.begins((AnimationController) (Object) this, animationName);
    }
}
