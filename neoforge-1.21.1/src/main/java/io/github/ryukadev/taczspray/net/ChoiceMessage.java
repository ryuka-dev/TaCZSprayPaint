package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.TenPull;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: a gun's ten-pull to pick from, opening the screen for it.
 *
 * @param gun     the gun as it is (to show each of the ten on it)
 * @param pull    the ten and the nonce a pick must name
 * @param fresh   just rolled (the ten turn over one by one), or reopened later (shown at once)
 * @param mayKeep whether the gun may be left as it is and the ten given up ({@link ChooseMessage#KEEP}): for the screen
 *                to offer it; the server checks when it is asked
 */
public record ChoiceMessage(ItemStack gun, TenPull pull, boolean fresh, boolean mayKeep) implements CustomPacketPayload {
    public static final Type<ChoiceMessage> TYPE = new Type<>(TaczSpray.id("choice"));
    static final StreamCodec<RegistryFriendlyByteBuf, ChoiceMessage> CODEC = StreamCodec.ofMember(ChoiceMessage::encode, ChoiceMessage::decode);

    public ChoiceMessage {
        gun = gun.copy();
    }

    void encode(RegistryFriendlyByteBuf buf) {
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, gun);
        buf.writeLong(pull.nonce());
        pull.finishes().forEach(f -> RevealMessage.writeFinish(buf, f));
        buf.writeBoolean(fresh);
        buf.writeBoolean(mayKeep);
    }

    static ChoiceMessage decode(RegistryFriendlyByteBuf buf) {
        ItemStack gun = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        long nonce = buf.readLong();
        List<Finish> finishes = new ArrayList<>(TenPull.SIZE);
        for (int i = 0; i < TenPull.SIZE; i++) {
            finishes.add(RevealMessage.readFinish(buf));
        }
        return new ChoiceMessage(gun, new TenPull(nonce, finishes), buf.readBoolean(), buf.readBoolean());
    }

    @Override
    public Type<ChoiceMessage> type() {
        return TYPE;
    }
}
