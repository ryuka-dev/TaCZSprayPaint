package io.github.ryukadev.taczspray.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.ryukadev.taczspray.client.ClientRegions;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.CloseableResourceManager;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * The client's resource epoch ({@code ClientRegions.EPOCH}): where the resource manager starts swapping its packs,
 * where the new ones are in place, where the whole reload is over, and where it closes. Runs on whichever thread asked
 * for the reload (the server's, for a gun pack reloaded by command), so it only counts.
 */
@Mixin(ReloadableResourceManager.class)
public abstract class ReloadableResourceManagerMixin {
    @Inject(method = "createReload", at = @At("HEAD"))
    private void taczspray$reloadBegins(Executor background, Executor main, CompletableFuture<Unit> waiting,
                                        List<PackResources> packs, CallbackInfoReturnable<ReloadInstance> cir) {
        if (taczspray$ours()) {
            ClientRegions.EPOCH.reloadBegins();
        }
    }

    /** The game's own resource manager, not one another mod made for itself. */
    private boolean taczspray$ours() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null || mc.getResourceManager() == null || mc.getResourceManager() == (Object) this;
    }

    @WrapOperation(method = "createReload", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/packs/resources/CloseableResourceManager;close()V"))
    private void taczspray$closeOld(CloseableResourceManager old, Operation<Void> original) {
        try {
            original.call(old);
        } catch (Throwable t) {
            if (taczspray$ours()) {
                ClientRegions.EPOCH.swapFailed();
            }
            throw t;
        }
    }

    @WrapOperation(method = "createReload", at = @At(value = "NEW",
            target = "(Lnet/minecraft/server/packs/PackType;Ljava/util/List;)Lnet/minecraft/server/packs/resources/MultiPackResourceManager;"))
    private MultiPackResourceManager taczspray$openNew(PackType type, List<PackResources> packs,
                                                       Operation<MultiPackResourceManager> original) {
        try {
            if (io.github.ryukadev.taczspray.dev.EpochCheck.swapFault() && taczspray$ours()) {
                throw new IllegalStateException("epochcheck: the new packs would not open");
            }
            return original.call(type, packs);
        } catch (Throwable t) {
            if (taczspray$ours()) {
                ClientRegions.EPOCH.swapFailed();
            }
            throw t;
        }
    }

    @Inject(method = "createReload", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.PUTFIELD,
            target = "Lnet/minecraft/server/packs/resources/ReloadableResourceManager;resources:Lnet/minecraft/server/packs/resources/CloseableResourceManager;",
            shift = At.Shift.AFTER))
    private void taczspray$swapped(Executor background, Executor main, CompletableFuture<Unit> waiting,
                                   List<PackResources> packs, CallbackInfoReturnable<ReloadInstance> cir) {
        if (taczspray$ours()) {
            ClientRegions.EPOCH.swapped();
        }
    }

    @WrapOperation(method = "createReload", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;"))
    private ReloadInstance taczspray$started(net.minecraft.server.packs.resources.ResourceManager resources,
                                             List<net.minecraft.server.packs.resources.PreparableReloadListener> listeners, Executor background, Executor main,
                                             CompletableFuture<Unit> waiting, boolean profiled,
                                             Operation<ReloadInstance> original) {
        if (!taczspray$ours()) {
            return original.call(resources, listeners, background, main, waiting, profiled);
        }
        ReloadInstance reload;
        try {
            reload = original.call(resources, listeners, background, main, waiting, profiled);
        } catch (Throwable t) {
            ClientRegions.EPOCH.reloadDone();
            throw t;
        }
        reload.done().whenComplete((v, e) -> {
            ClientRegions.EPOCH.reloadDone();
            ClientRegions.firstLoadDone();
        });
        return reload;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void taczspray$close(CallbackInfo ci) {
        if (taczspray$ours()) {
            ClientRegions.close();
        }
    }
}
