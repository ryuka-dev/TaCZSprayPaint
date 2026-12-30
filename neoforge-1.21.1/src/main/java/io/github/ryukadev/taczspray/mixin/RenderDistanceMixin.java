package io.github.ryukadev.taczspray.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.util.RenderDistance;
import io.github.ryukadev.taczspray.client.GunTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * TaCZ draws a gun that is not in the player's hands with its low-detail model, however large it is on the screen,
 * unless a setting says otherwise. On the stage of this mod's screens it is the model looked at in the hand, and
 * elsewhere in them the same one from when it is measured to when it is drawn.
 */
@Mixin(value = RenderDistance.class, remap = false)
public class RenderDistanceMixin {
    @Inject(method = "inRenderHighPolyModelDistance", at = @At("HEAD"), cancellable = true)
    private static void taczspray$inScreens(PoseStack pose, CallbackInfoReturnable<Boolean> near) {
        Boolean full = GunTextures.fullModel();
        if (full != null) {
            near.setReturnValue(full);
        }
    }
}
