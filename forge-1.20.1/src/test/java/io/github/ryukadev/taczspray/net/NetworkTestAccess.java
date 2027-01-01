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
     * A painted finish through the wire as the server sends it and the client takes it in: its message, then the
     * parts of its picture, of the one for the far model when it has one, and of its tiles' frames.
     */
    public static CustomLook roundTripPainted(CustomLook look) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CustomLookMessage.of(look).encode(buf);
        CustomLookMessage message = CustomLookMessage.decode(buf);
        io.github.ryukadev.taczspray.LookInbox inbox = new io.github.ryukadev.taczspray.LookInbox();
        inbox.list(Set.of(look.look()));
        CustomLook whole = inbox.look(message.look(), message.head(), message.far());
        java.util.List<byte[]> parts = io.github.ryukadev.taczspray.PictureParts.split(look);
        for (int i = 0; i < parts.size(); i++) {
            new PicturePartMessage(look.look(), i, parts.get(i)).encode(buf);
            PicturePartMessage part = PicturePartMessage.decode(buf);
            whole = inbox.part(part.look(), part.index(), part.part());
        }
        if (buf.readableBytes() != 0) {
            throw new AssertionError(buf.readableBytes() + " bytes left over");
        }
        return whole;
    }

    /** A catalog as a client reads it once it has been sent. */
    static CatalogMessage roundTrip(CatalogMessage m) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        m.encode(buf);
        CatalogMessage back = CatalogMessage.decode(buf);
        if (buf.readableBytes() != 0) {
            throw new AssertionError(buf.readableBytes() + " bytes left over");
        }
        return back;
    }

    public static Set<String> roundTripCatalog(Set<String> custom) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new CatalogMessage(Map.of("metal", Map.of("en_us", "Metal")), custom,
                io.github.ryukadev.taczspray.Finish.defaultBandUppers(), io.github.ryukadev.taczspray.Mode.UNLOCK, new byte[] {1, 2, 3},
                io.github.ryukadev.taczspray.WearDisplay.SHOWN, new byte[] {4, 5})
                .encode(buf);
        CatalogMessage back = CatalogMessage.decode(buf);
        if (back.mode() != io.github.ryukadev.taczspray.Mode.UNLOCK) {
            throw new AssertionError("the mode did not come through");
        }
        if (!java.util.Arrays.equals(back.table(), new byte[] {1, 2, 3})) {
            throw new AssertionError("the table of guns did not come through");
        }
        if (!java.util.Arrays.equals(back.rules(), new byte[] {4, 5})) {
            throw new AssertionError("the rules did not come through");
        }
        return back.custom();
    }

    /** A pick through the wire: [nonce, index] as the server reads them. */
    public static java.util.List<Object> choose(long nonce, int index) {
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        new ChooseMessage(nonce, index).encode(buf);
        ChooseMessage read = ChooseMessage.decode(buf);
        return java.util.List.of(read.nonce(), read.index());
    }
}
