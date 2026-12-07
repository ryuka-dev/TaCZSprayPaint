package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.CustomLook;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Map;
import java.util.Set;

/** The messages' encode and decode, for tests in other packages. */
public final class NetworkTestAccess {
    private NetworkTestAccess() {
    }

    public static CustomLook roundTrip(CustomLook look) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CustomLookMessage.of(look).encode(buf);
        CustomLook back = CustomLookMessage.decode(buf).look();
        if (buf.readableBytes() != 0) {
            throw new AssertionError(buf.readableBytes() + " bytes left over");
        }
        return back;
    }

    /**
     * A painted finish through the wire as the server sends it and the client puts it together: its message, then
     * its picture's parts.
     */
    public static CustomLook roundTripPainted(CustomLook look) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CustomLookMessage.of(look).encode(buf);
        CustomLookMessage message = CustomLookMessage.decode(buf);
        io.github.ryukadev.taczspray.PictureParts in =
                new io.github.ryukadev.taczspray.PictureParts(message.head().packed());
        byte[] whole = null;
        java.util.List<byte[]> parts = io.github.ryukadev.taczspray.PictureParts.split(look.picture().packed());
        for (int i = 0; i < parts.size(); i++) {
            new PicturePartMessage(look.look(), i, parts.get(i)).encode(buf);
            PicturePartMessage part = PicturePartMessage.decode(buf);
            whole = in.add(part.index(), part.part());
        }
        if (buf.readableBytes() != 0) {
            throw new AssertionError(buf.readableBytes() + " bytes left over");
        }
        return message.look().withPicture(new io.github.ryukadev.taczspray.Picture(message.head().layout(),
                message.head().width(), message.head().height(), whole));
    }

    public static Set<String> roundTripCatalog(Set<String> custom) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new CatalogMessage(Map.of("metal", Map.of("en_us", "Metal")), custom,
                io.github.ryukadev.taczspray.Finish.defaultBandUppers()).encode(buf);
        return CatalogMessage.decode(buf).custom();
    }

    /** A pick through the wire: [nonce, index] as the server reads them. */
    public static java.util.List<Object> choose(long nonce, int index) {
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        new ChooseMessage(nonce, index).encode(buf);
        ChooseMessage read = ChooseMessage.decode(buf);
        return java.util.List.of(read.nonce(), read.index());
    }
}
