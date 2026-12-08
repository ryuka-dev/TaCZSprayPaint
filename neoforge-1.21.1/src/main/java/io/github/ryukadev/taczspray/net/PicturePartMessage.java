package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.PictureParts;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client, after the {@link CustomLookMessage} of a finish painted by hand: the next part of its picture's
 * packed pixels, in order from 0.
 *
 * @param look  the finish, {@code custom_<folder>}
 * @param index which part, from 0
 * @param part  at most {@link PictureParts#PART} bytes
 */
public record PicturePartMessage(String look, int index, byte[] part) implements CustomPacketPayload {
    public static final Type<PicturePartMessage> TYPE = new Type<>(TaczSpray.id("picture_part"));
    static final StreamCodec<FriendlyByteBuf, PicturePartMessage> CODEC = StreamCodec.ofMember(PicturePartMessage::encode, PicturePartMessage::decode);

    private static final int MAX_ID = 64;

    public PicturePartMessage {
        if (!CustomLook.isValid(look) || index < 0 || part.length == 0 || part.length > PictureParts.PART) {
            throw new IllegalArgumentException("bad picture part " + index + " for " + look);
        }
    }

    void encode(FriendlyByteBuf buf) {
        buf.writeUtf(look, MAX_ID);
        buf.writeVarInt(index);
        buf.writeByteArray(part);
    }

    static PicturePartMessage decode(FriendlyByteBuf buf) {
        return new PicturePartMessage(buf.readUtf(MAX_ID), buf.readVarInt(), buf.readByteArray(PictureParts.PART));
    }

    @Override
    public Type<PicturePartMessage> type() {
        return TYPE;
    }
}
