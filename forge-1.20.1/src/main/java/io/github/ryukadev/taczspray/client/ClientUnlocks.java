package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.client.ui.Asking;
import io.github.ryukadev.taczspray.client.ui.Endings;
import io.github.ryukadev.taczspray.client.ui.Wishes;
import io.github.ryukadev.taczspray.net.Network;
import io.github.ryukadev.taczspray.net.UnlockBytes;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RecipesUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntFunction;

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
    /** The numbers of requests go on from one connection to the next: no answer is taken for another's. */
    private static int nonce;
    private static final Asking ASKING = new Asking();
    private static final Wishes WISHES = new Wishes();
    private static final Endings ENDINGS = new Endings(ASKING, WISHES, CanResults::show);
    private static int ticks;
    @Nullable
    private static Consumer<UnlockWire.CanResult> canWatch;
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
            answered(r.nonce(), r);
        } catch (UnlockWire.Bad e) {
            warn("answer", e);
            // whoever waits for it is told that it came, and that what it says is not known
            UnlockWire.answeredNonce(bytes).ifPresent(n -> answered(n, null));
        }
    }

    private static void answered(int nonce, @Nullable UnlockWire.Reply reply) {
        ASKING.answered(nonce, reply);
        WISHES.answered(nonce, reply, ticks);
    }

    /** What a can the player used gave: {@link #projection} has it already. */
    public static void can(byte[] bytes) {
        try {
            UnlockWire.CanResult result = UnlockWire.decodeCanResult(bytes);
            if (canWatch != null) {
                canWatch.accept(result);
            }
            CanResults.show(result);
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
        clear();
    }

    private static void clear() {
        PROJECTION.clear();
        REPLIED.clear();
        ASKING.clear();
        WISHES.clear();
        LookResolver.forget();
        PackGuns.forget();
    }

    /** Development checks: told of what each can gave, as it arrives. */
    public static void watchCans(Consumer<UnlockWire.CanResult> watch) {
        canWatch = watch;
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

    /**
     * What draws and exchanges go by on this server; null when it is not known (spray mode, or a server that could not
     * send it): nothing can be offered at a price then. A new one with each catalog.
     */
    @Nullable
    public static RulesWire.Rules rules() {
        return PROJECTION.rules();
    }

    /** The player's own view: their choices and round. Null until the server has sent it. */
    @Nullable
    public static UnlockProjection.View own() {
        var player = Minecraft.getInstance().player;
        return player == null ? null : PROJECTION.view(player.getUUID());
    }

    /** The one draw or exchange under way. Sent with {@link #spend}; how it ended is told by {@link #endings}. */
    public static Asking asking() {
        return ASKING;
    }

    /** Whether the server has not answered what {@link #asking} waits for in a while. */
    public static boolean slow() {
        return ASKING.slow(ticks);
    }

    /**
     * Asks for a draw or an exchange, unless one is under way, or the server's {@link #rules} are not known: a price is
     * shown from them, and is part of what is asked.
     *
     * @param request makes it from its number
     * @return whether it was sent
     */
    public static boolean spend(IntFunction<UnlockWire.Request> request) {
        if (rules() == null || ASKING.waiting() != null) {
            return false;
        }
        return ASKING.ask(request.apply(nextNonce()), ticks, ClientUnlocks::send);
    }

    /**
     * Tells how requests ended, each tick, to the screen that says it is open: from its {@code init} on (each time) to
     * its {@code removed}.
     */
    public static Endings endings() {
        return ENDINGS;
    }

    /** What the player wants chosen or favoured: sent in turn, within what the server takes. */
    public static Wishes wishes() {
        return WISHES;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ticks++;
        UnlockProjection.View own = own();
        if (own != null) {
            UnlockWire.Request next = WISHES.next(ticks, own.config(), ClientUnlocks::nextNonce);
            if (next != null) {
                ask(next);
            }
        }
        ENDINGS.tick();
    }

    /** A number for the next request, which its answer carries back. */
    public static int nextNonce() {
        return ++nonce;
    }

    public static void ask(UnlockWire.Request request) {
        send(UnlockWire.encode(request));
    }

    private static void send(byte[] request) {
        Network.sendToServer(new UnlockBytes.Request(request));
    }

    /** The answer to the request of this number, when it came (and is among the last few). */
    @Nullable
    public static UnlockWire.Reply replied(int nonce) {
        return REPLIED.get(nonce);
    }

    /** The server sent the recipes: as a player joins, after the catalog, and as its data packs are read anew. */
    @SubscribeEvent
    public static void recipes(RecipesUpdatedEvent event) {
        ScreenFacts.recipes();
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
        clear();
        FinishesScreen.forget();
        warned = false;
    }
}
