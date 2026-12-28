package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: whether a can, a case or paint remover did anything, once its time is up or it was turned down
 * before it began. What it did, or why not, is told as ever; this is for the ring at the crosshair.
 */
public record SprayMessage(boolean worked) implements CustomPacketPayload {
    public static final Type<SprayMessage> TYPE = new Type<>(TaczSpray.id("sprayed"));
    static final StreamCodec<FriendlyByteBuf, SprayMessage> CODEC = StreamCodec.ofMember(SprayMessage::encode,
            SprayMessage::decode);

    void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(worked);
    }

    static SprayMessage decode(FriendlyByteBuf buf) {
        return new SprayMessage(buf.readBoolean());
    }

    @Override
    public Type<SprayMessage> type() {
        return TYPE;
    }
}
