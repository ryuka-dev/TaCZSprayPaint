package io.github.ryukadev.taczspray.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: whether a can, a case or paint remover did anything, once its time is up or it was turned down
 * before it began. What it did, or why not, is told as ever; this is for the ring at the crosshair.
 */
public record SprayMessage(boolean worked) {
    void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(worked);
    }

    static SprayMessage decode(FriendlyByteBuf buf) {
        return new SprayMessage(buf.readBoolean());
    }
}
