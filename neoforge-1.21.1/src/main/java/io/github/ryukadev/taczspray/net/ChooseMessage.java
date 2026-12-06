package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.TenPull;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: which of a ten-pull's finishes to keep. The server finds the gun by the nonce among what the
 * player carries and checks the index; anything else is ignored.
 */
public record ChooseMessage(long nonce, int index) implements CustomPacketPayload {
    public static final Type<ChooseMessage> TYPE = new Type<>(TaczSpray.id("choose"));
    static final StreamCodec<FriendlyByteBuf, ChooseMessage> CODEC = StreamCodec.ofMember(ChooseMessage::encode, ChooseMessage::decode);

    void encode(FriendlyByteBuf buf) {
        buf.writeLong(nonce);
        buf.writeVarInt(index);
    }

    static ChooseMessage decode(FriendlyByteBuf buf) {
        long nonce = buf.readLong();
        int index = buf.readVarInt();
        if (index < 0 || index >= TenPull.SIZE) {
            throw new IllegalArgumentException("bad pick " + index);
        }
        return new ChooseMessage(nonce, index);
    }

    @Override
    public Type<ChooseMessage> type() {
        return TYPE;
    }
}
