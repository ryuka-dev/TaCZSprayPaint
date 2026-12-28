package io.github.ryukadev.taczspray.item;

import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.TenPull;
import io.github.ryukadev.taczspray.client.SprayRing;
import io.github.ryukadev.taczspray.net.Network;
import io.github.ryukadev.taczspray.net.SprayMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.List;

/**
 * An item held in the main hand and worked on the TaCZ gun in the off hand: hold use for {@link #USE_TICKS}, with
 * sound and coloured mist at the gun; letting go early does nothing. One is used up each time the work is done (not in
 * creative mode); a gun can be worked on again and again, one item each time. Whether the gun can be worked on is the
 * server's call when the time is up; the client only decides whether to start the motion. The server also tells the
 * client what came of it ({@link SprayMessage}), for the ring that shows how much longer to hold ({@link SprayRing}).
 */
public abstract class PaintingItem extends Item {
    public static final int USE_TICKS = 30;
    public static final int STACK = 16;

    protected PaintingItem(Properties properties) {
        super(properties.stacksTo(STACK));
    }

    /**
     * Client and server: why this item cannot work on this TaCZ gun, or null when it can. The client only decides
     * whether to start the motion and may know less; the server's answer stands.
     */
    @Nullable
    protected abstract Component refusal(Player player, ItemStack self, ItemStack gun);

    /**
     * Server only, when the time is up and {@link #refusal} said yes: change the gun, tell the player. How many of
     * this item that used up (outside creative mode); 0 when nothing changed.
     */
    protected abstract int apply(ServerPlayer player, ItemStack self, ItemStack gun);

    /**
     * Whether this item works on its own, with no gun in the off hand (a can in an unlock-mode world). Asked on both
     * sides; the client knows the world's mode from the server.
     */
    protected boolean standsAlone(Level level) {
        return false;
    }

    /**
     * Server only, when the time is up, for an item that {@link #standsAlone}: do it and tell the player. How many of
     * this item that used up (outside creative mode); 0 when nothing happened.
     */
    protected int applyAlone(ServerPlayer player, ItemStack self) {
        return 0;
    }

    /** The translation key of the line that says how to use it. */
    protected String descriptionKey() {
        return getDescriptionId() + ".desc";
    }

    protected abstract SoundEvent sound();

    /** The mist's colour this tick, 0xRRGGBB. */
    protected abstract int mistColour(Level level);

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack self = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(self);
        }
        if (standsAlone(level)) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(self);
        }
        ItemStack gun = player.getOffhandItem();
        Component no = noGun(gun);
        boolean told = no == null;
        if (told) {
            no = refusal(player, self, gun);
        }
        if (no != null) {
            if (player instanceof ServerPlayer server) {
                server.displayClientMessage(no, true);
                if (told) {
                    // the client may have found nothing against it and begun
                    tell(server, false);
                }
            }
            return InteractionResultHolder.fail(self);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(self);
    }

    /** Client and server alike: why nothing can be done to what is in the off hand whatever is used, or null. */
    @Nullable
    private static Component noGun(ItemStack gun) {
        if (FinishTables.gunId(gun) == null) {
            return Component.translatable("taczspray.message.gun_in_off_hand");
        }
        return TenPull.of(gun) != null ? Component.translatable("taczspray.message.pending") : null;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (!level.isClientSide || !(entity instanceof Player player)) {
            return;
        }
        int used = getUseDuration(stack, entity) - remaining;
        SprayRing.used(player, used, getUseDuration(stack, entity));
        if (used % 6 == 0) {
            level.playLocalSound(player.getX(), player.getEyeY(), player.getZ(), sound(), SoundSource.PLAYERS,
                    0.35f, 1.4f + level.random.nextFloat() * 0.3f, false);
        }
        // a puff of mist a little in front of the player, low and to the off-hand side, where the gun is held
        Vec3 look = player.getLookAngle();
        Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? -0.35 : 0.35);
        Vec3 at = player.getEyePosition().add(look.scale(0.7)).add(side).add(0, -0.35, 0);
        int rgb = mistColour(level);
        DustParticleOptions dust = new DustParticleOptions(
                new Vector3f((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f), 0.8f);
        for (int i = 0; i < 2; i++) {
            level.addParticle(dust, at.x + (level.random.nextDouble() - 0.5) * 0.25,
                    at.y + (level.random.nextDouble() - 0.5) * 0.15, at.z + (level.random.nextDouble() - 0.5) * 0.25,
                    0, 0, 0);
        }
    }

    /** Let go with time left: nothing is done. */
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
        if (level.isClientSide) {
            SprayRing.released(entity, remaining);
        }
    }

    /** After either of the others, and by itself when the item left the hand or the server ended it. */
    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int remaining) {
        if (entity.level().isClientSide) {
            SprayRing.stopped(entity);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level.isClientSide) {
            SprayRing.timeUp(entity);
        } else if (entity instanceof ServerPlayer player) {
            int used = work(level, player, stack);
            if (!player.getAbilities().instabuild) {
                stack.shrink(used);
            }
            // after whatever shows what came of it
            tell(player, used > 0);
        }
        return stack;
    }

    /**
     * Tells the player's client what came of it, for the ring. What was done is done, and used up, whether or not that
     * can be sent: when it cannot, the ring goes by itself after a moment.
     */
    private static void tell(ServerPlayer player, boolean worked) {
        try {
            Network.sendTo(player, new SprayMessage(worked, player.getInventory().selected));
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("What came of a use by {} could not be sent", player.getUUID(), e);
        }
    }

    /** Server only, when the time is up: how many of this item it takes; 0 when nothing was done. */
    private int work(Level level, ServerPlayer player, ItemStack stack) {
        if (standsAlone(level)) {
            return applyAlone(player, stack);
        }
        ItemStack gun = player.getOffhandItem();
        // checked again: the gun may have been swapped while spraying
        Component no = noGun(gun);
        if (no == null) {
            no = refusal(player, stack, gun);
        }
        if (no != null) {
            player.displayClientMessage(no, true);
            return 0;
        }
        return apply(player, stack, gun);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(descriptionKey()).withStyle(ChatFormatting.GRAY));
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return USE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }
}
