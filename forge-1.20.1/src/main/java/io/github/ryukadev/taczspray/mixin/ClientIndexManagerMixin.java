package io.github.ryukadev.taczspray.mixin;

import com.tacz.guns.client.resource.ClientIndexManager;
import io.github.ryukadev.taczspray.client.ClientRegions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The client's index epoch: TaCZ reads its index of guns afresh (joining a world, a server's data reloaded or
 * changed). Every TaCZ release has this method; 1.2.0's own revision counter is not used, so that all count alike.
 */
@Mixin(value = ClientIndexManager.class, remap = false)
public abstract class ClientIndexManagerMixin {
    @Inject(method = "reload", at = @At("TAIL"))
    private static void taczspray$indexReloaded(CallbackInfo ci) {
        ClientRegions.indexReloaded();
    }
}
