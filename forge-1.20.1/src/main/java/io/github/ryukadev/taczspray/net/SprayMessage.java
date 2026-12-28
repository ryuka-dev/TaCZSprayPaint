package io.github.ryukadev.taczspray.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: whether a can, a case or paint remover did anything, once its time is up or it was turned down
 * before it began. What it did, or why not, is told as ever; this is for the ring at the crosshair.
 *
 * @param slot of the hotbar, the one it was in: from afar the player may be using another by the time it is told
 */
public record SprayMessage(boolean worked, int slot) {
    void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(worked);
        buf.writeByte(slot);
    }

    static SprayMessage decode(FriendlyByteBuf buf) {
        return new SprayMessage(buf.readBoolean(), buf.readByte());
    }
}
