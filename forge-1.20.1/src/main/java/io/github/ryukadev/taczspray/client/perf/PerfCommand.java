package io.github.ryukadev.taczspray.client.perf;

import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * {@code /taczspray perf}: what this mod's work has cost on this computer since the game started or since {@code
 * /taczspray perf reset}, to paste into a report; also written to the log. Under the same name as the server's
 * {@code /taczspray}: the game runs a client command only when it is one of the client's, and sends anything else to
 * the server.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class PerfCommand {
    private PerfCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(TaczSpray.MOD_ID)
                .then(Commands.literal("perf").executes(c -> show())
                        .then(Commands.literal("reset").executes(c -> reset()))));
    }

    private static int show() {
        Minecraft mc = Minecraft.getInstance();
        for (String line : PerfWatch.report()) {
            mc.gui.getChat().addMessage(Component.literal(line));
            TaczSpray.LOG.info("[perf] {}", line);
        }
        return 1;
    }

    private static int reset() {
        Meter.RENDER.reset();
        SwapLog.RENDER.reset();
        SwapLog.OTHERS.reset();
        Minecraft.getInstance().gui.getChat().addMessage(Component.literal("Counting afresh from now."));
        return 1;
    }
}
