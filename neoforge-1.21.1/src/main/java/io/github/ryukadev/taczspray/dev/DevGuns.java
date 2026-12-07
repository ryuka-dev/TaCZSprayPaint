package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Guns for the development tools, made the way TaCZ's gun smith table makes them. Not part of the mod's behaviour. */
final class DevGuns {
    private DevGuns() {
    }

    /** Whether the installed TaCZ has this gun (older releases have fewer). */
    static boolean exists(String gunId) {
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        return id != null && TimelessAPI.getCommonGunIndex(id).isPresent();
    }

    /**
     * A gun as crafted: on the first fire mode its data lists. Left on {@code UNKNOWN} (the builder's default), guns
     * whose animation scripts pick their idle pose by fire mode, such as the SPAS-12, hold their arms in the model's
     * rest pose.
     */
    static ItemStack make(String gunId) {
        return make(gunId, Map.of());
    }

    /** A gun as crafted, with these attachments on it; nothing checks that the gun takes them. */
    static ItemStack make(String gunId, Map<AttachmentType, ResourceLocation> attachments) {
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        GunItemBuilder builder = GunItemBuilder.create().setId(id);
        attachments.forEach(builder::putAttachment);
        // -Dtaczspray.dev.ammo=<rounds>: a loaded gun, one round chambered, so that its cartridges are drawn
        int rounds = Integer.getInteger("taczspray.dev.ammo", 0);
        if (rounds > 0) {
            builder.setAmmoCount(rounds).setAmmoInBarrel(true);
        }
        TimelessAPI.getCommonGunIndex(id)
                .map(index -> index.getGunData().getFireModeSet())
                .filter(modes -> !modes.isEmpty())
                .map(modes -> modes.get(0))
                .ifPresent(builder::setFireMode);
        // TaCZ makes the attachments' items from the registries, so it builds a gun with any only when given them
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ItemStack stack = attachments.isEmpty() || server == null ? builder.build()
                : builder.build(server.registryAccess());
        if (!stack.isEmpty()) {
            return stack;
        }
        return server == null ? stack : builder.forceBuild(server.registryAccess());
    }
}
