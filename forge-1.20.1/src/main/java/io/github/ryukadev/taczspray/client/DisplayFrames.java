package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Starts each frame of {@link PaintedDisplays}' choosing, before anything is drawn. Knows no TaCZ class, so that it
 * loads with any TaCZ release, including those before 1.2.0 that have no display blocks.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class DisplayFrames {
    /** Display slots, by identity: TaCZ's {@code DisplayGunSlot}. */
    private static final DisplayAdmission<Object> admission = new DisplayAdmission<>();
    private static boolean on;

    private DisplayFrames() {
    }

    @SubscribeEvent
    public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        int limit = PlayerSettings.paintedDisplayGuns();
        on = limit > 0;
        if (on) {
            admission.frame(limit);
        }
    }

    /** Whether painted guns on display blocks are drawn with their paint at all: the player's limit is not 0. */
    static boolean on() {
        return on;
    }

    /** How many painted guns on display blocks the last frame drew with their paint. For a diagnostic. */
    public static int drawnLastFrame() {
        return admission.drawnLast();
    }

    static DisplayAdmission<Object> admission() {
        return admission;
    }
}
