package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.LookOrder;
import io.github.ryukadev.taczspray.Mode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * The finish a gun is drawn with, in {@link LookOrder}'s order: the studio's painting, the finish on the gun, the
 * holder's choice. Until worlds have an unlock mode every world is in spray mode, and the holder is never asked.
 */
final class LookResolver {
    private LookResolver() {
    }

    /** @param holder the player holding the gun as it is drawn; null when nobody is, or it is not known */
    @Nullable
    static Finish of(ItemStack gun, @Nullable Entity holder) {
        return LookOrder.resolve(Mode.SPRAY, () -> Studio.preview(gun), () -> FinishTag.of(gun),
                holder != null, () -> null);
    }
}
