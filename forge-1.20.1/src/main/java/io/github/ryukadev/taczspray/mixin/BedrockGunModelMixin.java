package io.github.ryukadev.taczspray.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.BedrockGunModel;
import io.github.ryukadev.taczspray.client.GunExtras;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TaCZ 1.2.0 and later: once a gun's model is drawn (its parts, the hands, the attachments) and before TaCZ lets go
 * of the mask its sight draws behind its lens, the gun's glass and the item inside it are drawn
 * ({@link GunExtras}). Earlier releases draw a gun by another method ({@link BedrockGunModelLegacyMixin});
 * {@link TaczSprayMixinPlugin} applies the one that fits.
 */
@Mixin(value = BedrockGunModel.class, remap = false)
public abstract class BedrockGunModelMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFF"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lcom/tacz/guns/client/model/BedrockAnimatedModel;render("
                            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                            + "Lnet/minecraft/client/renderer/RenderType;IIFFFF"
                            + "Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void taczspray$extras(PoseStack pose, ItemStack stack, ItemDisplayContext context, RenderType type,
                                  int light, int overlay, float red, float green, float blue, float alpha,
                                  MultiBufferSource buffers, CallbackInfo ci) {
        GunExtras.after(this, pose, context, light, overlay, alpha, buffers);
    }
}
