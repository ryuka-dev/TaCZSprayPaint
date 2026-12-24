package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.GameShuttingDownEvent;

/** What is put right once a tick, when no gun is being drawn; and what stops when the game shuts down. */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class BetweenFrames {
    private BetweenFrames() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            GunTextures.settle();
            HeldGuns.settle();
            LookResolver.tick();
            FinishTextures.instance().tidy();
            LaterReleases.settle();
            SharedPages.tick();
        }
    }

    @SubscribeEvent
    public static void shuttingDown(GameShuttingDownEvent event) {
        FinishTextures.instance().shutDown();
    }
}
