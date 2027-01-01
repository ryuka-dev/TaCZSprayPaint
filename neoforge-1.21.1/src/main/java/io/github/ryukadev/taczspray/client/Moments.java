package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Moment;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.Timeline;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * When something happens to the gun in the player's own hand that its finish answers ({@link Moment}): the clocks
 * the finish's time lines play on.
 *
 * <p>TaCZ inspects by playing one of the gun's animations, named {@code inspect} and on ({@code inspect_empty},
 * {@code inspect_xmag}); that it begins to is told here ({@code AnimationControllerMixin}), and that is all there is
 * to go by. A gun pack that names its inspection otherwise goes without. Only what the player's own gun does is ever played.
 *
 * <p>Whatever goes wrong costs the time lines, not the guns: it is logged once and none is played until restart.
 * Render thread only.
 */
public final class Moments {
    private static final String INSPECTING = "inspect";
    /** The animation of a gun taken into the hand: whatever was playing was another gun's. */
    private static final String DRAWING = "draw";

    private static final MomentClock<Finish> CLOCK = new MomentClock<>();
    private static boolean broken;

    private Moments() {
    }

    /** One of TaCZ's animation controllers begins to play an animation. */
    public static void begins(AnimationController controller, String animation) {
        if (broken || animation == null
                || !(animation.startsWith(INSPECTING) || animation.startsWith(DRAWING))) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null || !mc.isSameThread() || !controller.containPrototype(animation)) {
                return;
            }
            ItemStack held = player.getMainHandItem();
            // the player's own gun, as first person draws it
            Finish finish = FinishTextures.finishOf(held, Holder.own(player.getUUID()));
            if (finish == null || !plays(held, controller)) {
                return;
            }
            if (animation.startsWith(DRAWING)) {
                CLOCK.stop();
                return;
            }
            start(finish, Moment.INSPECT);
        } catch (RuntimeException | LinkageError e) {
            broke(e);
        }
    }

    private static void start(Finish finish, Moment moment) {
        Timeline timeline = FinishTextures.instance().reactions(finish).on(moment);
        if (!timeline.isEmpty()) {
            CLOCK.began(finish, moment, timeline.seconds(), Util.getMillis());
        }
    }

    private static void broke(Throwable e) {
        broken = true;
        TaczSpray.LOG.error("Telling what happens to the gun in hand failed; until restart finishes do nothing of "
                + "their own when inspected", e);
    }

    /** Whether it is this gun's animations the controller plays. */
    private static boolean plays(ItemStack gun, AnimationController controller) {
        GunDisplayInstance display = TimelessAPI.getGunDisplay(gun).orElse(null);
        return display != null && display.getAnimationStateMachine() != null
                && display.getAnimationStateMachine().getAnimationController() == controller;
    }

    /**
     * Which of this gun's finish's time lines are playing, and how far each is: the gun as drawn for {@code holder},
     * whose finish is the one an inspection of the player's own gun may have begun on.
     */
    public static Reactions.Playing playing(ItemStack gun, Holder holder) {
        return playing(broken || gun.isEmpty() ? null : FinishTextures.finishOf(gun, holder));
    }

    /** As {@link #playing(ItemStack, Holder)}, for the finish such a gun was found to be drawn with (null for none). */
    public static Reactions.Playing playing(@Nullable Finish finish) {
        return broken || finish == null ? Reactions.Playing.NOTHING : CLOCK.playing(finish, Util.getMillis());
    }
}
