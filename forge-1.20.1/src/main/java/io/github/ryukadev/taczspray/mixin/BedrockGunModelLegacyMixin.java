package io.github.ryukadev.taczspray.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.BedrockGunModel;
import io.github.ryukadev.taczspray.client.GunExtras;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TaCZ 1.1.6 to 1.1.8: the same as {@link BedrockGunModelMixin}, for the method those releases draw a gun by. They
 * draw into the game's shared buffers whatever buffers they are handed, so those are what the glass goes into.
 */
@Mixin(value = BedrockGunModel.class, remap = false)
public abstract class BedrockGunModelLegacyMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;II)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lcom/tacz/guns/client/model/BedrockAnimatedModel;render("
                            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                            + "Lnet/minecraft/client/renderer/RenderType;II)V"))
    private void taczspray$extras(PoseStack pose, ItemStack stack, ItemDisplayContext context, RenderType type,
                                  int light, int overlay, CallbackInfo ci) {
        GunExtras.after(this, pose, context, light, overlay, 1f,
                Minecraft.getInstance().renderBuffers().bufferSource());
    }
}
