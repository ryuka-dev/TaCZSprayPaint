package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.net.Network;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;

import java.util.concurrent.TimeUnit;

/**
 * A server far away, for development checks in a single-player world: whatever goes to it or comes from it is that
 * much later, in the order it was sent. Not part of the mod's behaviour.
 */
final class DevLag extends ChannelDuplexHandler {
    private volatile long ms;
    private volatile boolean loseAnswers;
    private volatile int lost;
    /** Both ways, on the connection's own thread. */
    private int under;

    private DevLag() {
    }

    static DevLag on(Connection connection) {
        DevLag lag = new DevLag();
        connection.channel().pipeline().addBefore("packet_handler", "taczspray_lag", lag);
        return lag;
    }

    /** Each way, from now on. */
    void set(long ms) {
        this.ms = ms;
    }

    /** What the server says came of a spray does not arrive. */
    void loseAnswers(boolean lose) {
        loseAnswers = lose;
    }

    int lost() {
        return lost;
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) {
        if (loseAnswers && answer(message)) {
            lost++;
            return;
        }
        later(context, () -> context.fireChannelRead(message));
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
        later(context, () -> context.writeAndFlush(message, promise));
    }

    private void later(ChannelHandlerContext context, Runnable then) {
        if (ms == 0 && under == 0) {
            then.run();
            return;
        }
        under++;
        // as long for all that is under way, so that none overtakes another; the check changes it when nothing is
        context.executor().schedule(() -> {
            under--;
            then.run();
        }, ms, TimeUnit.MILLISECONDS);
    }

    private static boolean answer(Object message) {
        return message instanceof ClientboundCustomPayloadPacket p && p.getIdentifier().equals(TaczSpray.id("main"))
                && p.getData().readUnsignedByte() == Network.SPRAYED;
    }
}
