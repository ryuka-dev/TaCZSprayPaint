package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * What this mod says over the hotbar goes to the chat instead where it is wider than the window: over the hotbar a text
 * is one line, and cut at both ends. The server says most of it, and does not know how wide anyone's window is.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class OverHotbar {
    /** While a key is held the same is said several times a second: it goes to the chat once. */
    private static final long AGAIN_MS = 3000;
    private static String said = "";
    private static long at;

    private OverHotbar() {
    }

    @SubscribeEvent
    public static void told(ClientChatReceivedEvent.System event) {
        Component text = event.getMessage();
        if (!event.isOverlay() || !(text.getContents() instanceof TranslatableContents t)
                || !t.getKey().startsWith(TaczSpray.MOD_ID + ".")) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.font.width(text) <= mc.getWindow().getGuiScaledWidth()) {
            return;
        }
        event.setCanceled(true);
        String now = text.getString();
        if (!now.equals(said) || Util.getMillis() - at >= AGAIN_MS) {
            mc.getChatListener().handleSystemMessage(text, false);
            said = now;
        }
        at = Util.getMillis();
    }
}
