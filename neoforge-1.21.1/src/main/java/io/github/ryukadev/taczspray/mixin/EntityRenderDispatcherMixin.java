package io.github.ryukadev.taczspray.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.ryukadev.taczspray.client.HeldGuns;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Bounds each entity's drawing for {@link HeldGuns}: whatever living thing was entered inside it, and never left
 * (another mod cut its drawing short at its start), is left when it ends, so that nothing drawn after it (a gun on the
 * ground, in an item frame) is taken to be on that thing.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Inject(method = RENDER, at = @At("HEAD"))
    private void taczspray$beginEntity(Entity entity, double x, double y, double z, float yaw, float partialTick,
                                       PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        HeldGuns.beginEntity(entity);
    }

    @Inject(method = RENDER, at = @At("RETURN"))
    private void taczspray$endEntity(Entity entity, double x, double y, double z, float yaw, float partialTick,
                                     PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        HeldGuns.endEntity();
    }
}
