package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;

/**
 * Turns {@code [wear] show} on or off as an owner does, for development checks in a singleplayer world: the line in the
 * settings file, {@code /reload} once the game has read the file again, then waits for the client to be told.
 */
final class WearSwitch {
    enum State { WAITING, DONE, FAILED }

    /** A reload reads the gun packs again. */
    private static final int PATIENCE = 1200;
    private final boolean show;
    private boolean asked;
    private int waited;

    private WearSwitch(boolean show) {
        this.show = show;
    }

    static WearSwitch to(boolean show) {
        WearSwitch s = new WearSwitch(show);
        try {
            SettingsEdit.set("wear", "show", String.valueOf(show));
        } catch (IOException e) {
            TaczSpray.LOG.error("[wear] could not edit the settings file", e);
            s.waited = PATIENCE;
        }
        return s;
    }

    /** Once a client tick, until it is no longer waiting. */
    State tick(Minecraft mc) {
        if (asked && ClientCatalog.wear().shown() == show) {
            return State.DONE;
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (++waited > PATIENCE || server == null) {
            return State.FAILED;
        }
        if (!asked && Settings.wearShown() == show) {
            asked = true;
            server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "reload"));
        }
        return State.WAITING;
    }
}
