package io.github.ryukadev.taczspray.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import io.github.ryukadev.taczspray.client.SharedPages;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * TaCZ 1.2.0 and later: where a model takes the buffer it is drawn into, a painted gun's low-detail one may take that
 * of the page its texture is copied to ({@link SharedPages}). It only saves time: where it does not apply (an earlier
 * TaCZ has no such method; another mod has it) guns are drawn with their own textures. Its priority is below the
 * default for that: another mod's redirect of the same call then takes this one's place instead of failing.
 */
@Mixin(value = BedrockModel.class, remap = false, priority = 900)
public abstract class SharedPagesMixin {
    @Redirect(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
            + "Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V",
            require = 0,
            at = @At(value = "INVOKE", remap = true, target = "Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer taczspray$sharedPage(MultiBufferSource buffers, RenderType type) {
        return SharedPages.buffer(buffers, type);
    }
}
