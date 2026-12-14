package io.github.ryukadev.taczspray;

import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.net.Network;
import io.github.ryukadev.taczspray.net.UnlockBytes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Unlock mode between the server and its clients: every player's view goes to everyone, a player's own balances and
 * looks to them, and what a client asks for is checked and done. Only in unlock mode; a spray-mode world sends
 * nothing. The records stay {@link UnlockStore}'s: this keeps only what was sent ({@link SyncState}).
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class UnlockSync {
    private static final SyncState STATE = new SyncState();
    /** Requests: ten at once, one more each second. A draw counts twice. */
    private static final RateLimit REQUESTS = new RateLimit(10, 20);
    /** Lines in the log about one player's refused requests: a few, then one a minute. */
    private static final RateLimit LOGGED = new RateLimit(3, 1200);
    private static final Pattern ARG = Pattern.compile("[ -~]{0,64}");
    @Nullable
    private static MinecraftServer server;
    /** The facts requests are checked against and views filtered by; null until needed after a start or reload. */
    @Nullable
    private static UnlockFacts facts;
    /** Bytes of views and own data sent since the start, every copy counted: a counter for checks only. */
    private static long sentBytes;

    private UnlockSync() {
    }

    /** The record of the player changed ({@link UnlockStore#listen}). */
    public static void changed(UUID player) {
        if (WorldMode.current() == Mode.UNLOCK) {
            STATE.changed(player);
        }
    }

    /**
     * The guns of the server's gun packs and where each look of the finish table can go, worked out at the first need
     * after a start or a reload.
     */
    public static UnlockFacts facts() {
        UnlockFacts f = facts;
        if (f == null) {
            Map<String, String> guns = new LinkedHashMap<>();
            TimelessAPI.getAllCommonGunIndex().forEach(e -> guns.put(e.getKey().toString(), e.getValue().getType()));
            f = UnlockFacts.of(FinishTables.current(), guns);
            facts = f;
            STATE.facts(f);
        }
        return f;
    }

    /** The data packs (the finish table, the gun packs) were read again: the facts are worked out again. */
    public static void reloaded() {
        facts = null;
        if (WorldMode.current() == Mode.UNLOCK) {
            facts();
        }
    }

    /** Bytes of views and own data sent since the start (each copy counted), for a check. */
    public static long sentBytes() {
        return sentBytes;
    }

    /** The digest of every view sent, for a check that a client holds the same. */
    public static String digest() {
        return STATE.digest();
    }

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        server = event.getServer();
        clear();
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        clear();
        server = null;
    }

    private static void clear() {
        sentBytes = 0;
        STATE.clear();
        REQUESTS.clear();
        LOGGED.clear();
        facts = null;
    }

    /** After {@link UnlockStore#joined} matched the stamps: everyone's view to the player, theirs to everyone next. */
    @SubscribeEvent
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (WorldMode.current() != Mode.UNLOCK || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        facts();
        for (byte[] message : STATE.joined(player.getUUID())) {
            Network.sendTo(player, new UnlockBytes.Looks(message));
        }
    }

    @SubscribeEvent
    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        STATE.left(id);
        REQUESTS.forget(id);
        LOGGED.forget(id);
    }

    /**
     * Respawning (not leaving the End) is a new round of random picks. Here and not at the clone: the new player is in
     * the list only now, and the stamp the change raises must go on them.
     */
    @SubscribeEvent
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || WorldMode.current() != Mode.UNLOCK
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UnlockStore.change(player.getUUID(), UnlockRecord::nextRound);
    }

    /** At the end of the tick, after the commands {@link Bank#tick} runs: what changed goes out together. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || WorldMode.current() != Mode.UNLOCK) {
            return;
        }
        MinecraftServer s = event.getServer();
        SyncState.Flush flush = STATE.flush(UnlockStore::get, id -> s.getPlayerList().getPlayer(id) != null,
                problem -> TaczSpray.LOG.error("Unlock mode: {}", problem));
        int on = s.getPlayerList().getPlayerCount();
        for (byte[] message : flush.toAll()) {
            Network.sendToAll(new UnlockBytes.Looks(message));
            sentBytes += (long) message.length * on;
        }
        flush.mine().forEach((id, bytes) -> {
            ServerPlayer player = s.getPlayerList().getPlayer(id);
            if (player != null) {
                Network.sendTo(player, new UnlockBytes.Mine(bytes));
                sentBytes += bytes.length;
            }
        });
    }

    // --- requests

    /** A client's request, on the game thread: decoded, checked, done, and answered. */
    public static void request(ServerPlayer player, byte[] bytes) {
        MinecraftServer s = server;
        // a request queued before the player left is dropped: nothing is done, kept or answered for someone gone
        if (s == null || player.hasDisconnected()) {
            return;
        }
        UUID id = player.getUUID();
        int tick = s.getTickCount();
        UnlockWire.Request q;
        try {
            if (bytes.length > UnlockWire.MOST_REQUEST) {
                throw new UnlockWire.Bad("a request of " + bytes.length + " bytes");
            }
            q = UnlockWire.decodeRequest(bytes);
        } catch (UnlockWire.Bad e) {
            REQUESTS.take(id, 1, tick);
            log(id, tick, "a request that does not read: " + e.getMessage());
            return;
        }
        if (!REQUESTS.take(id, q instanceof UnlockWire.Draw ? 2 : 1, tick)) {
            reply(player, q.nonce(), UnlockWire.Status.LIMITED, "", List.of(), List.of());
            return;
        }
        if (WorldMode.current() != Mode.UNLOCK) {
            reply(player, q.nonce(), UnlockWire.Status.REFUSED, "taczspray.unlock.spray_mode", List.of(), List.of());
            return;
        }
        UnlockWire.Reply answer = answer(player, q, tick);
        // the balances the request changed arrive before the answer
        byte[] own = STATE.own(id, UnlockStore.get(id));
        if (own != null) {
            Network.sendTo(player, new UnlockBytes.Mine(own));
        }
        Network.sendTo(player, new UnlockBytes.Reply(UnlockWire.encode(answer)));
    }

    private static UnlockWire.Reply answer(ServerPlayer player, UnlockWire.Request q, int tick) {
        UnlockActions.Outcome outcome;
        if (q instanceof UnlockWire.Choose || q instanceof UnlockWire.Favorites) {
            RequestCheck.Outcome[] checked = new RequestCheck.Outcome[1];
            UnlockFacts f = facts();
            boolean done = UnlockStore.change(player.getUUID(), r -> {
                checked[0] = RequestCheck.apply(r, q, f);
                return checked[0] instanceof RequestCheck.Changed c ? c.record() : r;
            }).isPresent();
            if (!done) {
                return new UnlockWire.Reply(q.nonce(), UnlockWire.Status.UNAVAILABLE, "", List.of(), List.of());
            }
            if (checked[0] instanceof RequestCheck.Refused no) {
                if (no.why() == RequestCheck.Reason.INVALID) {
                    log(player.getUUID(), tick, "a request the record did not take (a check is missing): "
                            + no.detail());
                }
                return new UnlockWire.Reply(q.nonce(), UnlockWire.Status.REFUSED, no.why().key(), List.of(),
                        List.of());
            }
            return new UnlockWire.Reply(q.nonce(), UnlockWire.Status.DONE, "", List.of(), List.of());
        } else if (q instanceof UnlockWire.Reroll) {
            outcome = UnlockActions.reroll(player.getUUID());
        } else if (q instanceof UnlockWire.ExchangeCredits e) {
            outcome = UnlockActions.toCredits(player, e.pigment());
        } else if (q instanceof UnlockWire.ExchangePattern e) {
            outcome = UnlockActions.toPattern(player, e.look());
        } else {
            UnlockWire.Draw d = (UnlockWire.Draw) q;
            outcome = UnlockActions.draw(player, d.ten() ? 10 : 1, d.series());
        }
        return reply(q.nonce(), outcome);
    }

    /** An action's outcome as an answer: names go as ids and numbers, the client words them. */
    private static UnlockWire.Reply reply(int nonce, UnlockActions.Outcome o) {
        if (o instanceof UnlockActions.Drawn d) {
            List<UnlockWire.Pull> pulls = new ArrayList<>();
            d.pulls().forEach(p -> pulls.add(new UnlockWire.Pull(p.look(), p.grade(), p.fresh(), p.pigment())));
            return new UnlockWire.Reply(nonce, UnlockWire.Status.DONE, "", List.of("n:" + d.cost()), pulls);
        }
        if (o instanceof UnlockActions.Exchanged e) {
            List<String> args = new ArrayList<>(List.of("n:" + e.pigment(), "n:" + e.credits()));
            if (e.look() != null) {
                args.add(arg("l:" + e.look()));
            }
            return new UnlockWire.Reply(nonce, UnlockWire.Status.DONE, "", args, List.of());
        }
        if (o instanceof UnlockActions.Rerolled) {
            return new UnlockWire.Reply(nonce, UnlockWire.Status.DONE, "", List.of(), List.of());
        }
        if (o instanceof UnlockActions.Refused no) {
            List<String> args = new ArrayList<>();
            for (UnlockActions.Arg a : no.args()) {
                if (a instanceof UnlockActions.Num n) {
                    args.add("n:" + n.n());
                } else if (a instanceof UnlockActions.Text t) {
                    args.add(arg("t:" + t.text()));
                } else if (a instanceof UnlockActions.Currency c) {
                    args.add("c:" + c.key());
                } else {
                    args.add(arg("l:" + ((UnlockActions.Look) a).look()));
                }
            }
            return new UnlockWire.Reply(nonce, UnlockWire.Status.REFUSED, no.key(), args, List.of());
        }
        return new UnlockWire.Reply(nonce, UnlockWire.Status.UNAVAILABLE, "", List.of(), List.of());
    }

    /** An argument as the wire takes it: a request's own text is cut down to what can be sent. */
    private static String arg(String s) {
        String cut = s.length() > 64 ? s.substring(0, 64) : s;
        return ARG.matcher(cut).matches() ? cut : cut.replaceAll("[^ -~]", "?");
    }

    private static void reply(ServerPlayer player, int nonce, UnlockWire.Status status, String reason,
                              List<String> args, List<UnlockWire.Pull> pulls) {
        Network.sendTo(player, new UnlockBytes.Reply(UnlockWire.encode(new UnlockWire.Reply(nonce, status, reason,
                args, pulls))));
    }

    private static void log(UUID player, int tick, String what) {
        if (LOGGED.take(player, 1, tick)) {
            TaczSpray.LOG.warn("Unlock mode: {} sent {}", player, what);
        }
    }
}
