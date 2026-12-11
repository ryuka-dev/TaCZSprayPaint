package io.github.ryukadev.taczspray.mixin;

import com.tacz.guns.block.entity.GunDisplayBlockEntity;
import com.tacz.guns.client.renderer.block.DisplayGunMeshGroup;
import io.github.ryukadev.taczspray.client.PaintedDisplays;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * TaCZ's gun pegboards and display cases ask this, slot by slot, whether a gun is drawn from a cached mesh; answered
 * false, the block draws it the regular way. Painted guns are answered as {@link PaintedDisplays} decides. Applied only
 * where TaCZ has this method as written here ({@link TaczSprayMixinPlugin}).
 */
@Mixin(value = DisplayGunMeshGroup.class, remap = false)
public abstract class DisplayGunMeshGroupMixin {
    @Inject(method = "tryRender", at = @At("HEAD"), cancellable = true)
    private static void taczspray$paintedDrawnRegularly(GunDisplayBlockEntity owner, int index, int overlay,
                                                        @Nullable DisplayGunMeshGroup.MovingDisplay display,
                                                        CallbackInfoReturnable<Boolean> cir) {
        if (PaintedDisplays.drawnRegularly(owner, index, overlay, display == null ? null : display.pose().center())) {
            cir.setReturnValue(false);
        }
    }
}
