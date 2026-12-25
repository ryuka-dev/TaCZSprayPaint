package io.github.ryukadev.taczspray;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.util.DefaultGunAttachments;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Guns as TaCZ makes new ones. How one looks takes more than its id: some are held by their way of firing, and since
 * TaCZ 1.2.0 a part a gun comes with may be an attachment put on every new one. The AKM's stock is.
 */
public final class NewGuns {
    private static final boolean PARTS = there("com.tacz.guns.util.DefaultGunAttachments");

    private NewGuns() {
    }

    /** To go on building one of that kind from: with what it comes with, on the first way of firing its data lists. */
    public static GunItemBuilder start(ResourceLocation id) {
        GunItemBuilder builder = GunItemBuilder.create().setId(id);
        if (PARTS) {
            builder.putAllVirtualAttachment(DefaultGunAttachments.defaults(id));
        }
        TimelessAPI.getCommonGunIndex(id).ifPresent(index -> {
            List<FireMode> modes = index.getGunData().getFireModeSet();
            if (modes != null && !modes.isEmpty()) {
                builder.setFireMode(modes.get(0));
            }
        });
        return builder;
    }

    private static boolean there(String name) {
        try {
            Class.forName(name, false, NewGuns.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }
}
