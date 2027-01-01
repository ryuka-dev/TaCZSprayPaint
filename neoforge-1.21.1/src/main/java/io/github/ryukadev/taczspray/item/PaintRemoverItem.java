package io.github.ryukadev.taczspray.item;

import io.github.ryukadev.taczspray.DrawLog;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

/** Takes the finish off the off-hand gun, leaving it exactly as it was before it was sprayed. One a use. */
public final class PaintRemoverItem extends PaintingItem {
    public PaintRemoverItem(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    protected Component refusal(Player player, ItemStack self, ItemStack gun) {
        return FinishTag.of(gun) != null ? null : Component.translatable("taczspray.message.no_paint");
    }

    @Override
    protected int apply(ServerPlayer player, ItemStack self, ItemStack gun) {
        Finish removed = FinishTag.of(gun);
        FinishTag.remove(gun);
        player.getInventory().setChanged();
        if (removed != null) {
            DrawLog.stripped(player, FinishTables.gunId(gun), removed);
        }
        player.displayClientMessage(Component.translatable("taczspray.message.removed"), true);
        return 1;
    }

    @Override
    protected SoundEvent sound() {
        return SoundEvents.BUCKET_EMPTY;
    }

    @Override
    protected int mistColour(Level level) {
        return 0xD8E4E8;
    }
}
