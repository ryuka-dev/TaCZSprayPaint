package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientRegions;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Runs client commands one after another in a world and then closes the game, off unless it is started with {@code
 * -Dtaczspray.bakecheck=regions_bake_4+regions_check+perf} (each after {@code /taczspray}, a space as {@code _}
 * and a {@code _} of a gun pack's name as {@code __}): each
 * once no bake and no region check is under way any more, so that what it tells is of what came before it. {@code
 * reload} loads the resources again as F3+T does, at once. Everything is in the log. Not part of the mod's behaviour.
 */
public final class BakeCheck {
    private static final String PROPERTY = "taczspray.bakecheck";
    /** Ticks in the world before the first, and between two. */
    private static final int SETTLE = 200;
    private static final int BETWEEN = 40;

    private final Deque<String> commands;
    private int wait = SETTLE;

    private BakeCheck(List<String> commands) {
        this.commands = new ArrayDeque<>(commands);
    }

    public static boolean enabled() {
        return System.getProperty(PROPERTY) != null;
    }

    public static void start() {
        BakeCheck c = new BakeCheck(List.of(System.getProperty(PROPERTY).split("\\+")));
        MinecraftForge.EVENT_BUS.addListener(c::tick);
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || --wait > 0) {
            return;
        }
        boolean reload = "reload".equals(commands.peek());
        if (!reload && (ClientRegions.checking() || ClientRegions.baking() || mc.getOverlay() != null)) {
            return;
        }
        String next = commands.poll();
        if (next == null) {
            TaczSpray.LOG.info("[bakecheck] done");
            mc.stop();
            return;
        }
        TaczSpray.LOG.info("[bakecheck] {}", next);
        if (reload) {
            mc.reloadResourcePacks();
        } else {
            mc.player.connection.sendCommand(TaczSpray.MOD_ID + " " + next.replace("default_guns", "default__guns")
                    .replace("__", "\n").replace('_', ' ').replace('\n', '_'));
        }
        wait = BETWEEN;
    }
}
