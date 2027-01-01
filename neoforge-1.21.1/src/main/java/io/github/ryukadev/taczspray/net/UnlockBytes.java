package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockWire;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Unlock mode's messages: each carries the bytes {@link UnlockWire} made, read whole and decoded on the game thread,
 * so a message that does not decode is refused alone and never drops the connection (and a request from the host of
 * a single-player world, which is not encoded at all, is checked the same).
 */
public final class UnlockBytes {
    /** What a client may send: the game's own bound for a client's payload (each request is checked again). */
    static final int MOST_FROM_CLIENT = 32_767;
    /** What the server may send: a message is at most the budget, with room to spare. */
    static final int MOST_FROM_SERVER = UnlockWire.BUDGET + 4096;

    private UnlockBytes() {
    }

    private static StreamCodec<ByteBuf, byte[]> array(int most) {
        return ByteBufCodecs.byteArray(most);
    }

    /** The server's views of the players: a {@link UnlockWire.Looks}. */
    public record Looks(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Looks> TYPE = new Type<>(TaczSpray.id("unlock_looks"));
        static final StreamCodec<ByteBuf, Looks> CODEC = array(MOST_FROM_SERVER).map(Looks::new, Looks::bytes);

        @Override
        public Type<Looks> type() {
            return TYPE;
        }
    }

    /** A player's own balances, pity and looks: a {@link UnlockWire.Mine}. */
    public record Mine(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Mine> TYPE = new Type<>(TaczSpray.id("unlock_mine"));
        static final StreamCodec<ByteBuf, Mine> CODEC = array(MOST_FROM_SERVER).map(Mine::new, Mine::bytes);

        @Override
        public Type<Mine> type() {
            return TYPE;
        }
    }

    /** Client to server: a {@link UnlockWire.Request}. */
    public record Request(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(TaczSpray.id("unlock_request"));
        static final StreamCodec<ByteBuf, Request> CODEC = array(MOST_FROM_CLIENT).map(Request::new, Request::bytes);

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    /** The answer to a request: a {@link UnlockWire.Reply}. */
    public record Reply(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(TaczSpray.id("unlock_reply"));
        static final StreamCodec<ByteBuf, Reply> CODEC = array(MOST_FROM_SERVER).map(Reply::new, Reply::bytes);

        @Override
        public Type<Reply> type() {
            return TYPE;
        }
    }

    /** What a can gave the player: a {@link UnlockWire.CanResult}. */
    public record Can(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Can> TYPE = new Type<>(TaczSpray.id("unlock_can"));
        static final StreamCodec<ByteBuf, Can> CODEC = array(MOST_FROM_SERVER).map(Can::new, Can::bytes);

        @Override
        public Type<Can> type() {
            return TYPE;
        }
    }
}
