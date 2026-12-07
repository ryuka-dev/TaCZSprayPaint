package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.Timeline;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * When the player inspects the gun in hand: the clock its finish's {@code on_inspect} time line plays on.
 *
 * <p>TaCZ inspects by playing one of the gun's animations, named {@code inspect} and on ({@code inspect_empty},
 * {@code inspect_xmag}); that it begins to is told here ({@code AnimationControllerMixin}), and that is all there is
 * to go by. A gun pack that names its inspection otherwise goes without. Only the player's own inspection is ever
 * played, by TaCZ as by this.
 *
 * <p>Whatever goes wrong costs the time lines, not the guns: it is logged once and none is played until restart.
 * Render thread only.
 */
public final class Inspection {
    private static final String INSPECTING = "inspect";
    /** The animation of a gun taken into the hand: whatever was playing was another gun's. */
    private static final String DRAWING = "draw";

    private static final InspectionClock<Finish> CLOCK = new InspectionClock<>();
    private static boolean broken;

    private Inspection() {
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
            Finish finish = FinishTextures.finishOf(held);
            if (finish == null || !plays(held, controller)) {
                return;
            }
            if (animation.startsWith(DRAWING)) {
                CLOCK.stop();
                return;
            }
            Timeline timeline = FinishTextures.instance().onInspect(finish);
            if (!timeline.isEmpty()) {
                CLOCK.began(finish, timeline.seconds(), Util.getMillis());
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            TaczSpray.LOG.error("Telling when a gun is inspected failed; until restart finishes do nothing of "
                    + "their own when inspected", e);
        }
    }

    /** Whether it is this gun's animations the controller plays. */
    private static boolean plays(ItemStack gun, AnimationController controller) {
        GunDisplayInstance display = TimelessAPI.getGunDisplay(gun).orElse(null);
        return display != null && display.getAnimationStateMachine() != null
                && display.getAnimationStateMachine().getAnimationController() == controller;
    }

    /** Seconds since the inspection of this gun began; NaN when its finish's time line is not playing. */
    public static double seconds(ItemStack gun) {
        Finish finish = broken || gun.isEmpty() ? null : FinishTextures.finishOf(gun);
        return finish == null ? Double.NaN : CLOCK.seconds(finish, Util.getMillis());
    }
}
