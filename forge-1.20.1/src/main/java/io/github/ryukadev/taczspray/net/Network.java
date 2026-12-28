package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockSync;
import io.github.ryukadev.taczspray.item.TenPullChoices;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.Supplier;

/** The mod's one channel. Server and client must run the same protocol version, or the client cannot join. */
public final class Network {
    // 2: the server owner's own finishes (CustomLookMessage, CatalogMessage's list of them)
    // 3: the gun in RevealMessage, wear bands in CatalogMessage, ten-pulls (ChoiceMessage, ChooseMessage)
    // 4: finishes painted by hand (a picture's head in CustomLookMessage, its pixels in PicturePartMessages)
    // 5: tiles and shapes of a painted finish (in CustomLookMessage; the frames of their own after its pictures'
    // parts)
    // 6: the world's mode and whether wear shows in CatalogMessage; what came of a spray (SprayMessage)
    private static final String PROTOCOL = "6";
    /** The number of {@link SprayMessage} on the channel. */
    public static final int SPRAYED = 11;
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(TaczSpray.id("main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private Network() {
    }

    public static void register() {
        CHANNEL.registerMessage(0, RevealMessage.class, RevealMessage::encode, RevealMessage::decode,
                Network::onReveal, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, CatalogMessage.class, CatalogMessage::encode, CatalogMessage::decode,
                Network::onCatalog, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, CustomLookMessage.class, CustomLookMessage::encode, CustomLookMessage::decode,
                Network::onCustomLook, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(3, ChoiceMessage.class, ChoiceMessage::encode, ChoiceMessage::decode,
                Network::onChoice, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(4, ChooseMessage.class, ChooseMessage::encode, ChooseMessage::decode,
                Network::onChoose, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(5, PicturePartMessage.class, PicturePartMessage::encode, PicturePartMessage::decode,
                Network::onPicturePart, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(6, UnlockBytes.Looks.class, UnlockBytes.Looks::encode, UnlockBytes.Looks::decode,
                Network::onLooks, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(7, UnlockBytes.Mine.class, UnlockBytes.Mine::encode, UnlockBytes.Mine::decode,
                Network::onMine, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(8, UnlockBytes.Request.class, UnlockBytes.Request::encode,
                UnlockBytes.Request::decode, Network::onRequest, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(9, UnlockBytes.Reply.class, UnlockBytes.Reply::encode, UnlockBytes.Reply::decode,
                Network::onReply, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(10, UnlockBytes.Can.class, UnlockBytes.Can::encode, UnlockBytes.Can::decode,
                Network::onCan, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(SPRAYED, SprayMessage.class, SprayMessage::encode, SprayMessage::decode,
                Network::onSpray, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void sendToServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    public static void sendTo(ServerPlayer player, Object message) {
        if (player instanceof FakePlayer) {
            // a machine's: what is sent goes to a connection nobody reads, which keeps it all
            return;
        }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    public static void sendToAll(Object message) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), message);
    }

    // DistExecutor keeps the client-only screen class off a dedicated server
    @SuppressWarnings("removal")
    private static void onReveal(RevealMessage message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.RevealScreen.open(message)));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onChoice(ChoiceMessage message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.PickScreen.open(message)));
        context.get().setPacketHandled(true);
    }

    private static void onChoose(ChooseMessage message, Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        if (player != null) {
            context.get().enqueueWork(() -> TenPullChoices.choose(player, message.nonce(), message.index()));
        }
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onCatalog(CatalogMessage message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientCatalog.accept(message)));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onCustomLook(CustomLookMessage message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientCatalog.accept(message)));
        context.get().setPacketHandled(true);
    }

    private static void onRequest(UnlockBytes.Request message, Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        if (player != null) {
            context.get().enqueueWork(() -> UnlockSync.request(player, message.bytes()));
        }
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onLooks(UnlockBytes.Looks message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientUnlocks.looks(message.bytes())));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onMine(UnlockBytes.Mine message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientUnlocks.mine(message.bytes())));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onReply(UnlockBytes.Reply message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientUnlocks.reply(message.bytes())));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onCan(UnlockBytes.Can message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientUnlocks.can(message.bytes())));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onSpray(SprayMessage message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.SprayRing.answered(message.worked(), message.slot())));
        context.get().setPacketHandled(true);
    }

    @SuppressWarnings("removal")
    private static void onPicturePart(PicturePartMessage message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> io.github.ryukadev.taczspray.client.ClientCatalog.accept(message)));
        context.get().setPacketHandled(true);
    }
}
