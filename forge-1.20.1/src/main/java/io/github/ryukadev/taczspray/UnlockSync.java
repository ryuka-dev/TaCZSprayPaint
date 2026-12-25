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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Unlock mode between the server and its clients: every player's view goes to everyone, a player's own balances and
 * looks to them, and what a client asks for is checked and done. Only in unlock mode; a spray-mode world sends
 * nothing. The records stay {@link UnlockStore}'s: this keeps only what was sent ({@link SyncState}).
 *
 * <p>The order a client can count on, all on one connection: changes go out at the end of the tick they were made in;
 * the answer to a request, and what a can gave, come after what changed, the player's own data ({@code Mine}) and their
 * view ({@code Looks}) first, then the {@code Reply} or the {@code Can}. A screen that gets either reads the new
 * state from the client's copy already.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class UnlockSync {
    private static final SyncState STATE = new SyncState();
    private static final UnlockRequests REQUESTS = new UnlockRequests();
    private static final UnlockRequests.Log LOG = new UnlockRequests.Log() {
        @Override
        public void warn(String line) {
            TaczSpray.LOG.warn("Unlock mode: {}", line);
        }

        @Override
        public void error(String line, RuntimeException e) {
            TaczSpray.LOG.error("Unlock mode: {}", line, e);
        }
    };
    @Nullable
    private static MinecraftServer server;
    /** The facts requests are checked against and views filtered by; null until needed after a start or reload. */
    @Nullable
    private static UnlockFacts facts;
    /** The facts' table of which guns each look goes on, as the catalog sends it; null with the facts. */
    @Nullable
    private static byte[] table;
    /** {@link #table} without the guns of other gun packs, once a catalog needed it. */
    @Nullable
    private static byte[] lessTable;
    /** Why the table is not sent, when it is not; told with the catalog ({@link FinishTables}). */
    @javax.annotation.Nullable
    private static String tableProblem;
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
            f = UnlockFacts.of(FinishTables.current(), guns, PackPatterns.looks(FinishTables.custom().values()));
            facts = f;
            if (!f.table().packGuns().isEmpty() || f.gunsWithoutLooks() > 0) {
                TaczSpray.LOG.info("Unlock mode: {} guns of other gun packs may show the {} patterns (experimental); "
                        + "{} guns of the server's can show no finish", f.table().packGuns().size(),
                        f.table().packLooks().size(), f.gunsWithoutLooks());
            }
            if (f.table().pairs() > UnlockWire.MOST_TABLE_PAIRS) {
                // a new array each time: the problem is told once for each table worked out
                table = new byte[0];
                tableProblem = "the table of which guns each look goes on has " + f.table().pairs()
                        + " looks on guns, more than a client takes in (" + UnlockWire.MOST_TABLE_PAIRS
                        + "): sent without it";
            } else {
                table = UnlockWire.encodeTable(f.table());
                tableProblem = null;
            }
            STATE.facts(f);
        }
        return f;
    }

    /** Which guns each look goes on, encoded for the catalog once for every player joining. */
    public static byte[] table() {
        facts();
        return table;
    }

    /** {@link #table} without the guns of other gun packs, for a catalog it does not fit in; null when it has none. */
    @Nullable
    public static byte[] tableWithoutPackGuns() {
        LookTable all = facts().table();
        if (lessTable == null && table.length > 0 && !all.packGuns().isEmpty()) {
            lessTable = UnlockWire.encodeTable(all.withoutPackGuns());
        }
        return lessTable;
    }

    /** Why {@link #table} is empty though the server has looks; null when it is not left out. */
    @javax.annotation.Nullable
    public static String tableProblem() {
        facts();
        return tableProblem;
    }

    /** The data packs (the finish table, the gun packs) were read again: the facts are worked out again. */
    public static void reloaded() {
        facts = null;
        table = null;
        lessTable = null;
        tableProblem = null;
        if (WorldMode.current() == Mode.UNLOCK) {
            facts();
        }
    }

    /** Bytes of views and own data sent since the start (each copy counted), for a check. */
    public static long sentBytes() {
        return sentBytes;
    }

    /** The player's view as clients are sent it now, for a check of what they pick from it. */
    public static UnlockProjection.View view(UnlockRecord r) {
        facts();
        return STATE.view(r);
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
        facts = null;
        table = null;
        lessTable = null;
        tableProblem = null;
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

    /** A client's request, on the game thread: read, checked, done and answered ({@link UnlockRequests}). */
    public static void request(ServerPlayer player, byte[] bytes) {
        MinecraftServer s = server;
        // a request queued before the player left is dropped: nothing is done, kept or answered for someone gone
        if (s == null || player.hasDisconnected()) {
            return;
        }
        UUID id = player.getUUID();
        Optional<UnlockWire.Reply> answer = REQUESTS.handle(id, bytes, s.getTickCount(), new UnlockRequests.Server() {
            @Override
            public boolean unlockMode() {
                return WorldMode.current() == Mode.UNLOCK;
            }

            @Override
            public UnlockFacts facts() {
                return UnlockSync.facts();
            }

            @Override
            public boolean change(UnaryOperator<UnlockRecord> change) {
                return UnlockStore.change(id, change).isPresent();
            }

            @Override
            public UnlockOutcome draw(boolean ten, String pool, long seen) {
                return UnlockActions.drawFrom(player, ten ? 10 : 1, pool, seen);
            }

            @Override
            public UnlockOutcome toCredits(long pigment, long seen) {
                return UnlockActions.toCredits(player, pigment, seen);
            }

            @Override
            public UnlockOutcome toPattern(String look, long seen) {
                return UnlockActions.toPattern(player, look, seen);
            }

            @Override
            public UnlockOutcome reroll() {
                return UnlockActions.reroll(id);
            }
        }, LOG);
        answer.ifPresent(reply -> UnlockRequests.answer(reply, () -> sendAhead(player),
                message -> Network.sendTo(player, new UnlockBytes.Reply(message)),
                e -> TaczSpray.LOG.error("Unlock mode: the answer to {} could not be sent", id, e)));
    }

    /**
     * What a player's action changed goes out now, for the message about it to come after: their own data to them,
     * their view to everyone (as the end of the tick would have sent it; it is not sent again then). Nothing when it
     * changed nothing.
     */
    private static void sendAhead(ServerPlayer player) {
        UUID id = player.getUUID();
        SyncState.Early early = STATE.early(id, () -> UnlockStore.get(id),
                problem -> TaczSpray.LOG.error("Unlock mode: {}", problem));
        if (early.mine() != null) {
            Network.sendTo(player, new UnlockBytes.Mine(early.mine()));
        }
        if (early.looks() != null) {
            Network.sendToAll(new UnlockBytes.Looks(early.looks()));
            sentBytes += (long) early.looks().length * player.server.getPlayerList().getPlayerCount();
        }
    }

    /**
     * Tells the player what a can gave, after what it changed. False when that could not be sent: the can has done its
     * work all the same, and the caller says what it gave another way.
     *
     * @param pool the pool's key; "" for a can of one finish
     */
    public static boolean canResult(ServerPlayer player, String pool, List<UnlockDraw.Pull> pulls) {
        return UnlockRequests.tell(() -> sendAhead(player),
                () -> UnlockWire.encode(new UnlockWire.CanResult(pool, UnlockRequests.pulls(pulls))),
                message -> Network.sendTo(player, new UnlockBytes.Can(message)),
                e -> TaczSpray.LOG.error("Unlock mode: what a can gave {} could not be sent", player.getUUID(), e));
    }
}
