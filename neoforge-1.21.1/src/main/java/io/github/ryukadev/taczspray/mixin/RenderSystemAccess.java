package io.github.ryukadev.taczspray.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Which ways the game's two lights shine on what it draws now: a shape lit fully faces the first of them, so that it
 * is drawn without light and shade, as TaCZ draws a part of a gun that glows ({@code client.GunShapes}).
 */
@Mixin(RenderSystem.class)
public interface RenderSystemAccess {
    @Accessor("shaderLightDirections")
    static Vector3f[] taczspray$lights() {
        throw new AssertionError();
    }
}
