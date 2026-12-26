package io.github.ryukadev.taczspray.item;

import io.github.ryukadev.taczspray.DrawLog;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.ResultLine;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.TenChoice;
import io.github.ryukadev.taczspray.TenPull;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.net.ChoiceMessage;
import io.github.ryukadev.taczspray.net.ChooseMessage;
import io.github.ryukadev.taczspray.net.Network;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** The server's side of picking from a ten-pull ({@link TenPull}). */
public final class TenPullChoices {
    private TenPullChoices() {
    }

    /** Whether a ten may be turned down as a whole here, now. */
    public static boolean mayKeep() {
        return TenChoice.mayKeep(WorldMode.current(), Settings.keepOriginal());
    }

    /**
     * The player picked one: the gun is the one carrying this nonce, wherever it now is in the player's inventory; it
     * gets that finish and the ten are gone, or, for {@link ChooseMessage#KEEP}, only the ten are gone. A nonce no
     * carried gun has (the gun was dropped, or already picked) is told to the player and changes nothing, as is keeping
     * the gun as it was where the owner does not allow it: the screen may have been opened before they said so.
     */
    public static void choose(ServerPlayer player, long nonce, int index) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            TenPull pull = TenPull.of(stack);
            if (pull != null && pull.nonce() == nonce) {
                answer(player, stack, pull, index);
                return;
            }
        }
        player.displayClientMessage(Component.translatable("taczspray.message.choice_gone"), true);
    }

    private static void answer(ServerPlayer player, ItemStack gun, TenPull pull, int index) {
        TenChoice choice = TenChoice.of(index, pull.finishes().size(), mayKeep());
        if (choice == TenChoice.MAY_NOT_KEEP) {
            player.displayClientMessage(Component.translatable("taczspray.message.keep_off"), false);
            return;
        }
        String id = FinishTables.gunId(gun);
        Finish before = FinishTag.of(gun);
        Finish picked = choice == TenChoice.PICK ? pull.finishes().get(index) : null;
        if (picked != null) {
            FinishTag.write(picked, gun);
        }
        TenPull.remove(gun);
        player.getInventory().setChanged();
        if (picked != null) {
            DrawLog.picked(player, id, picked, index, pull.nonce(), before);
        } else {
            DrawLog.kept(player, id, pull.nonce(), before);
        }
        player.sendSystemMessage(picked == null ? Component.translatable("taczspray.message.kept_original")
                : ResultLine.of(picked, FinishTables.lookName(picked.look(), player.getLanguage()),
                FinishTables.wear().shown()));
    }

    /** {@code /taczspray choose}: the ten of the gun in the main hand, else the off hand, shown again. */
    public static int reopen(ServerPlayer player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            TenPull pull = TenPull.of(stack);
            if (pull != null) {
                Network.sendTo(player, new ChoiceMessage(stack, pull, false, mayKeep()));
                return 1;
            }
        }
        player.displayClientMessage(Component.translatable("taczspray.command.no_pending"), false);
        return 0;
    }
}
