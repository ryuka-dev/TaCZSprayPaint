package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.UnlockWire;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** What a can or a case gave the player in unlock mode, shown to them: a line in the chat for each. Game thread. */
public final class CanResults {
    private CanResults() {
    }

    public static void show(UnlockWire.CanResult result) {
        for (UnlockWire.Pull p : result.pulls()) {
            Minecraft.getInstance().gui.getChat().addMessage(line(p));
        }
    }

    /** One pull as a chat line: the finish and its grade, new or one the player had. */
    static Component line(UnlockWire.Pull p) {
        return Component.translatable(p.fresh() ? "taczspray.message.unlocked" : "taczspray.message.duplicate",
                ClientCatalog.lookName(p.look()), Component.translatable("taczspray.grade." + p.grade()));
    }
}
