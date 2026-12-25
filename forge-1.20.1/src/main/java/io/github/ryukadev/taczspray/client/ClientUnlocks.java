package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.net.Network;
import io.github.ryukadev.taczspray.net.UnlockBytes;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * This client's copy of what the server says of unlock mode: every player's view, the player's own data, which guns
 * each look goes on, and the answers to the player's requests. Read only; the server decides everything. Game thread.
 * An answer comes after what its request changed: when {@link #replied} has it, {@link #projection} is up to date.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class ClientUnlocks {
    /** Answers kept, newest last, for whoever asked to look theirs up. */
    private static final int REPLIES = 32;
    private static final UnlockProjection PROJECTION = new UnlockProjection();
    private static final Map<Integer, UnlockWire.Reply> REPLIED = new LinkedHashMap<>();
    private static int nonce;
    /** A message that did not read is logged once a connection. */
    private static boolean warned;

    private ClientUnlocks() {
    }

    public static void looks(byte[] bytes) {
        try {
            PROJECTION.acceptLooks(bytes);
        } catch (UnlockWire.Bad e) {
            warn("views", e);
        }
    }

    public static void mine(byte[] bytes) {
        try {
            PROJECTION.acceptMine(bytes);
        } catch (UnlockWire.Bad e) {
            warn("own data", e);
        }
    }

    public static void reply(byte[] bytes) {
        try {
            UnlockWire.Reply r = UnlockWire.decodeReply(bytes);
            REPLIED.remove(r.nonce());
            REPLIED.put(r.nonce(), r);
            while (REPLIED.size() > REPLIES) {
                REPLIED.remove(REPLIED.keySet().iterator().next());
            }
        } catch (UnlockWire.Bad e) {
            warn("answer", e);
        }
    }

    /** What a can the player used gave: {@link #projection} has it already. */
    public static void can(byte[] bytes) {
        try {
            CanResults.show(UnlockWire.decodeCanResult(bytes));
        } catch (UnlockWire.Bad e) {
            warn("can's result", e);
        }
    }

    /** The table and the rules of a {@code CatalogMessage}: empty when the server sent none (spray mode). */
    public static void catalog(byte[] table, byte[] rules) {
        PROJECTION.acceptCatalog(table, rules, ClientUnlocks::warn);
    }

    /** The server is in spray mode (a server behind a proxy, joined without leaving the last): nothing of it is kept. */
    public static void sprayMode() {
        PROJECTION.clear();
        REPLIED.clear();
        LookResolver.forget();
        PackGuns.forget();
    }

    private static void warn(String what, UnlockWire.Bad e) {
        if (!warned) {
            warned = true;
            TaczSpray.LOG.warn("Unlock mode: the server's {} did not read and were left out: {}", what, e.getMessage());
        }
    }

    public static UnlockProjection projection() {
        return PROJECTION;
    }

    /** Which guns each look of the server's table goes on (unlock mode). */
    public static Map<String, Set<String>> gunsOfLook() {
        return PROJECTION.gunsOfLook();
    }

    /** A number for the next request, which its answer carries back. */
    public static int nextNonce() {
        return ++nonce;
    }

    public static void ask(UnlockWire.Request request) {
        Network.sendToServer(new UnlockBytes.Request(UnlockWire.encode(request)));
    }

    /** The answer to the request of this number, when it came (and is among the last few). */
    @Nullable
    public static UnlockWire.Reply replied(int nonce) {
        return REPLIED.get(nonce);
    }

    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        forget();
    }

    /** Before anything the server sends: behind a proxy, this may be another server than the last, never left. */
    @SubscribeEvent
    public static void loggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        forget();
    }

    private static void forget() {
        PROJECTION.clear();
        REPLIED.clear();
        LookResolver.forget();
        PackGuns.forget();
        warned = false;
    }
}
