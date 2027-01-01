package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.item.TenPullChoices;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * The mod's messages. Server and client must run the same protocol version, or the client cannot join. Handlers run
 * on the game thread; the client-bound ones name client classes only inside their lambdas, so a dedicated server never
 * loads them.
 */
public final class Network {
    // 2: the server owner's own finishes (CustomLookMessage, CatalogMessage's list of them)
    // 3: the gun in RevealMessage, wear bands in CatalogMessage, ten-pulls (ChoiceMessage, ChooseMessage)
    // 4: finishes painted by hand (a picture's head in CustomLookMessage, its pixels in PicturePartMessages)
    // 5: tiles and shapes of a painted finish (in CustomLookMessage; the frames of their own after its pictures'
    // parts)
    // 6: the world's mode and whether wear shows in CatalogMessage; what came of a spray (SprayMessage)
    private static final String PROTOCOL = "6";

    private Network() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar(PROTOCOL);
        r.playToClient(RevealMessage.TYPE, RevealMessage.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.RevealScreen.open(m));
        r.playToClient(CatalogMessage.TYPE, CatalogMessage.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientCatalog.accept(m));
        r.playToClient(CustomLookMessage.TYPE, CustomLookMessage.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientCatalog.accept(m));
        r.playToClient(PicturePartMessage.TYPE, PicturePartMessage.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientCatalog.accept(m));
        r.playToClient(ChoiceMessage.TYPE, ChoiceMessage.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.PickScreen.open(m));
        r.playToServer(ChooseMessage.TYPE, ChooseMessage.CODEC, (m, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                TenPullChoices.choose(player, m.nonce(), m.index());
            }
        });
        r.playToClient(UnlockBytes.Looks.TYPE, UnlockBytes.Looks.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientUnlocks.looks(m.bytes()));
        r.playToClient(UnlockBytes.Mine.TYPE, UnlockBytes.Mine.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientUnlocks.mine(m.bytes()));
        r.playToClient(UnlockBytes.Reply.TYPE, UnlockBytes.Reply.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientUnlocks.reply(m.bytes()));
        r.playToClient(UnlockBytes.Can.TYPE, UnlockBytes.Can.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.ClientUnlocks.can(m.bytes()));
        r.playToClient(SprayMessage.TYPE, SprayMessage.CODEC,
                (m, context) -> io.github.ryukadev.taczspray.client.SprayRing.answered(m.worked(), m.slot()));
        r.playToServer(UnlockBytes.Request.TYPE, UnlockBytes.Request.CODEC, (m, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                io.github.ryukadev.taczspray.UnlockSync.request(player, m.bytes());
            }
        });
    }

    public static void sendToServer(CustomPacketPayload message) {
        PacketDistributor.sendToServer(message);
    }

    public static void sendTo(ServerPlayer player, CustomPacketPayload message) {
        PacketDistributor.sendToPlayer(player, message);
    }

    public static void sendToAll(CustomPacketPayload message) {
        PacketDistributor.sendToAllPlayers(message);
    }
}
