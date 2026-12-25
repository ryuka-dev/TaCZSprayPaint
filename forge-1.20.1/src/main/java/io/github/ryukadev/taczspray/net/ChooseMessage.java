package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.TenPull;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: which of a ten-pull's finishes to keep, or {@link #KEEP} for none of them. The server finds the
 * gun by the nonce among what the player carries, and says whether none is allowed; anything else is refused here.
 */
public record ChooseMessage(long nonce, int index) {
    /** The gun stays as it was and the ten are gone. */
    public static final int KEEP = TenPull.SIZE;

    public ChooseMessage {
        if (index < 0 || index > KEEP) {
            throw new IllegalArgumentException("bad pick " + index);
        }
    }

    void encode(FriendlyByteBuf buf) {
        buf.writeLong(nonce);
        buf.writeVarInt(index);
    }

    static ChooseMessage decode(FriendlyByteBuf buf) {
        return new ChooseMessage(buf.readLong(), buf.readVarInt());
    }
}
