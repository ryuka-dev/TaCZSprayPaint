package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.TaczSpray;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

/** What is put right once a tick, when no gun is being drawn; and what stops when the game shuts down. */
@EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class BetweenFrames {
    private BetweenFrames() {
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre event) {
        GunTextures.settle();
        HeldGuns.settle();
        LookResolver.tick();
        FinishTextures.instance().tidy();
        LaterReleases.settle();
        SharedPages.tick();
    }

    @SubscribeEvent
    public static void shuttingDown(GameShuttingDownEvent event) {
        FinishTextures.instance().shutDown();
    }
}
