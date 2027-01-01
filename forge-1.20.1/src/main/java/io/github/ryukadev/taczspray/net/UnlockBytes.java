package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.UnlockWire;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Unlock mode's messages: each carries the bytes {@link UnlockWire} made, read whole and decoded on the game thread,
 * so a message that does not decode is refused alone and never drops the connection.
 */
public final class UnlockBytes {
    /** What a client may send: the game's own bound on a payload from a client (each request is checked again). */
    static final int MOST_FROM_CLIENT = 32_767;
    /** What the server may send: a message is at most the budget, with room to spare. */
    static final int MOST_FROM_SERVER = UnlockWire.BUDGET + 4096;

    private UnlockBytes() {
    }

    /** The server's views of the players: a {@link UnlockWire.Looks}. */
    public record Looks(byte[] bytes) {
        void encode(FriendlyByteBuf buf) {
            buf.writeByteArray(bytes);
        }

        static Looks decode(FriendlyByteBuf buf) {
            return new Looks(buf.readByteArray(MOST_FROM_SERVER));
        }
    }

    /** A player's own balances, pity and looks: a {@link UnlockWire.Mine}. */
    public record Mine(byte[] bytes) {
        void encode(FriendlyByteBuf buf) {
            buf.writeByteArray(bytes);
        }

        static Mine decode(FriendlyByteBuf buf) {
            return new Mine(buf.readByteArray(MOST_FROM_SERVER));
        }
    }

    /** Client to server: a {@link UnlockWire.Request}. */
    public record Request(byte[] bytes) {
        void encode(FriendlyByteBuf buf) {
            buf.writeByteArray(bytes);
        }

        static Request decode(FriendlyByteBuf buf) {
            return new Request(buf.readByteArray(MOST_FROM_CLIENT));
        }
    }

    /** The answer to a request: a {@link UnlockWire.Reply}. */
    public record Reply(byte[] bytes) {
        void encode(FriendlyByteBuf buf) {
            buf.writeByteArray(bytes);
        }

        static Reply decode(FriendlyByteBuf buf) {
            return new Reply(buf.readByteArray(MOST_FROM_SERVER));
        }
    }

    /** What a can gave the player: a {@link UnlockWire.CanResult}. */
    public record Can(byte[] bytes) {
        void encode(FriendlyByteBuf buf) {
            buf.writeByteArray(bytes);
        }

        static Can decode(FriendlyByteBuf buf) {
            return new Can(buf.readByteArray(MOST_FROM_SERVER));
        }
    }
}
