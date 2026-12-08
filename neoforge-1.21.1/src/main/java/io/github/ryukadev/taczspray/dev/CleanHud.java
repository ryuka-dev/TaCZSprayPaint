package io.github.ryukadev.taczspray.dev;

import net.minecraft.commands.Commands;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Recording help, part of the dev kit ({@code -Dtaczspray.devkit=true}): the client command {@code /hidehud} toggles
 * every HUD layer off and on (hotbar, crosshair, health, chat, TaCZ's ammo counter), unlike F1 leaving the hand and
 * the held gun drawn, so a gun inspect can be filmed clean. Screens are not HUD layers and still open. Not part of the
 * mod's behaviour.
 */
public final class CleanHud {
    private static boolean hidden;
    private static boolean started;

    private CleanHud() {
    }

    public static void start() {
        if (started) {
            return;
        }
        started = true;
        NeoForge.EVENT_BUS.addListener(CleanHud::commands);
        NeoForge.EVENT_BUS.addListener(CleanHud::overlay);
    }

    /** Hides or shows the overlays without the command, for the dev checks that photograph the held gun. */
    static void hide(boolean hide) {
        hidden = hide;
    }

    private static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hidehud").executes(context -> {
            hidden = !hidden;
            return 1;
        }));
    }

    private static void overlay(RenderGuiLayerEvent.Pre event) {
        if (hidden) {
            event.setCanceled(true);
        }
    }
}
