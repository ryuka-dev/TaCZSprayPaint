package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

/**
 * The client's part of {@link DrawLogCheck} run 3: pauses the game (the single-player server saves at once and then
 * ticks no more) and kills the process a while later, still paused. Client only. Not part of the mod's behaviour.
 */
final class DrawLogCheckPause {
    private static final int WAIT = 200;
    private static volatile int countdown = -1;

    private DrawLogCheckPause() {
    }

    static void start() {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && countdown > 0 && --countdown == 0) {
                TaczSpray.LOG.info("[logcheck] killing the process while paused (paused: {})",
                        Minecraft.getInstance().isPaused());
                Runtime.getRuntime().halt(3);
            }
        });
    }

    /** From any thread. */
    static void pause() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            mc.pauseGame(false);
            countdown = WAIT;
        });
    }
}
