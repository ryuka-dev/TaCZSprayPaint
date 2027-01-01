package io.github.ryukadev.taczspray;

import com.mojang.brigadier.ParseResults;
import io.github.ryukadev.taczspray.api.BalanceChangedEvent;
import io.github.ryukadev.taczspray.api.FinishLockedEvent;
import io.github.ryukadev.taczspray.api.FinishUnlockedEvent;
import io.github.ryukadev.taczspray.api.PigmentRefundEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import io.github.ryukadev.taczspray.drawlog.Paid;
import io.github.ryukadev.taczspray.drawlog.Payment;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Unlock mode's changes as the rest of the server sees them: every change of a record that unlocks something or moves a
 * balance goes through here, which writes the scoreboard copy of the balances, tells other mods (the events in
 * {@code api}) and queues the owner's commands ({@code [unlock.commands]}), run at the end of the tick in order.
 * Commands those commands run change records as any other, but queue no commands of their own. Server thread only.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class Bank {
    /** Commands waiting at most; more are dropped (and said so). */
    private static final int MOST_QUEUED = 10_000;
    /** Commands run at the end of one tick at most; the rest wait for the next. */
    private static final int MOST_PER_TICK = 256;
    private static final long WARN_EVERY_MS = 60_000;

    private record Queued(UUID player, String trigger, String command) {
    }

    private static final ArrayDeque<Queued> QUEUE = new ArrayDeque<>();
    private static final Map<String, Long> LAST_WARNED = new HashMap<>();
    private static boolean running;

    private Bank() {
    }

    /** A record before and after one change. */
    public record Change(UnlockRecord before, UnlockRecord after) {
    }

    /** {@link UnlockStore#change}, keeping the record as it was too; empty when it cannot be changed. */
    public static Optional<Change> change(UUID player, UnaryOperator<UnlockRecord> change) {
        UnlockRecord[] before = new UnlockRecord[1];
        return UnlockStore.change(player, r -> {
            before[0] = r;
            return change.apply(r);
        }).map(after -> new Change(before[0], after));
    }

    /**
     * Tells the server about a committed change: the patterns it unlocked (from {@code pulls} when it was a draw, with
     * their pool; else whatever is new in the record), the duplicates, and each balance that moved.
     *
     * @param cause what moved the balances ({@code draw}, {@code refund}, {@code exchange}, {@code deposit},
     *              {@code command}; see {@link BalanceChangedEvent})
     * @param how   how patterns were unlocked ({@code can}, {@code draw}, {@code exchange}, {@code command})
     */
    /** @return the draw log's ref of the rows this change wrote (null when none) */
    @Nullable
    public static String tell(Change change, String cause, String how, String pool, List<UnlockDraw.Pull> pulls,
                              long cost, Paid paid) {
        return tell(change, cause, how, pool, pulls, cost, pool, paid);
    }

    /**
     * @param detail what {@link BalanceChangedEvent#getDetail()} says: the objective of a deposit, else the pool
     * @param paid   how it was paid and who started it, for the draw log (written first, before anyone else hears of
     *               it, so that a handler that throws cannot keep it out)
     */
    @Nullable
    public static String tell(Change change, String cause, String how, String pool, List<UnlockDraw.Pull> pulls,
                              long cost, String detail, Paid paid) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        UUID id = change.after().player();
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(id);
        String ref = DrawLog.told(id, online, change, running ? paid.byTemplate() : paid, pool, pulls);
        UnlockHooks hooks = FinishTables.hooks();
        if (pulls.isEmpty()) {
            Set<String> fresh = new LinkedHashSet<>(change.after().unlocked());
            fresh.removeAll(change.before().unlocked());
            // an admin unlocking many at once: other mods hear of each, the owner's commands do not run hundreds of times
            boolean templates = fresh.size() == 1 || !how.equals("command");
            for (String look : fresh) {
                unlocked(id, online, change.after(), look, gradeOf(look), pool, how, hooks, templates);
            }
            Set<String> gone = new LinkedHashSet<>(change.before().unlocked());
            gone.removeAll(change.after().unlocked());
            for (String look : gone) {
                post(new FinishLockedEvent(id, online, look));
            }
        }
        for (UnlockDraw.Pull p : pulls) {
            if (p.fresh()) {
                unlocked(id, online, change.after(), p.look(), p.grade(), pool, how, hooks, true);
            } else {
                Map<String, String> v = values(change.after(), online);
                v.put("look", p.look());
                v.put("grade", String.valueOf(p.grade()));
                v.put("pool", pool);
                v.put("refund", String.valueOf(p.pigment()));
                v.put("cost", String.valueOf(cost));
                queue(id, "on_duplicate", hooks.onDuplicate(), v);
            }
        }
        for (String currency : List.of(Wallet.CREDITS, Wallet.PIGMENT)) {
            long before = change.before().balance(currency);
            long after = change.after().balance(currency);
            if (before != after) {
                post(new BalanceChangedEvent(id, online, currency, before, after, cause, detail));
                Map<String, String> v = values(change.after(), online);
                v.put("currency", currency);
                v.put("amount", String.valueOf(Math.abs(after - before)));
                v.put("change", String.valueOf(after - before));
                v.put("balance", String.valueOf(after));
                v.put("source", cause);
                v.put("cost", String.valueOf(cost));
                v.put("pool", pool);
                queue(id, "on_balance", hooks.onBalance(), v);
            }
        }
        if (server != null && WorldMode.current() == Mode.UNLOCK) {
            // the record as it is now: a handler, or a second step of the same change, may have moved it since
            Mirror.show(new WorldScores(server.getScoreboard()), UnlockStore.names(), UnlockStore.get(id),
                    online != null);
        }
        return ref;
    }

    /**
     * Posts an event; a handler that throws is logged and the change stands (it is committed already), as if the
     * handler had not been there. Returns whether every handler ran.
     */
    private static boolean post(net.minecraftforge.eventbus.api.Event event) {
        try {
            MinecraftForge.EVENT_BUS.post(event);
            return true;
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("A handler of {} threw; the change it was told of stands", event.getClass().getSimpleName(), e);
            return false;
        }
    }

    /**
     * The pigment the duplicates of a committed draw give, after other mods had their say ({@link PigmentRefundEvent}):
     * the pulls with what each gives. Nothing is added yet ({@link #payRefund}), so the draw can be told first.
     */
    public static List<UnlockDraw.Pull> refundAmounts(UUID player, String pool, List<UnlockDraw.Pull> pulls) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(player);
        List<UnlockDraw.Pull> given = new ArrayList<>();
        long total = 0;
        for (UnlockDraw.Pull p : pulls) {
            long amount = p.pigment();
            if (amount > 0) {
                PigmentRefundEvent e = new PigmentRefundEvent(player, online, p.look(), p.grade(), pool, amount);
                if (post(e)) {
                    long asked = e.getAmount();
                    amount = asked < 0 ? amount : Math.min(asked, UnlockRecord.MOST);
                }
            }
            given.add(p.withPigment(amount));
        }
        return given;
    }

    /**
     * Adds what {@link #refundAmounts} gave to the record as it is now, and tells of it.
     *
     * @param drawRef the draw log's ref of the draw that owed it, for the refund's row
     */
    public static void payRefund(UUID player, String pool, List<UnlockDraw.Pull> given, @Nullable String drawRef) {
        long total = 0;
        for (UnlockDraw.Pull p : given) {
            total = Math.min(UnlockRecord.MOST, total + p.pigment());
        }
        if (total > 0) {
            long add = total;
            change(player, r -> Wallet.add(r, Wallet.PIGMENT, Math.min(add, UnlockRecord.MOST - r.balance(Wallet.PIGMENT))))
                    .ifPresentOrElse(c -> tell(c, "refund", "draw", pool, List.of(), 0, Paid.refund(drawRef)),
                            () -> TaczSpray.LOG.error("{}'s record could not take the {} pigment a draw gave", player,
                                    add));
        }
    }

    private static void unlocked(UUID id, @Nullable ServerPlayer online, UnlockRecord r, String look, int grade,
                                 String pool, String how, UnlockHooks hooks, boolean templates) {
        post(new FinishUnlockedEvent(id, online, look, grade, pool, how));
        Map<String, String> v = values(r, online);
        v.put("look", look);
        v.put("grade", String.valueOf(grade));
        v.put("pool", pool);
        v.put("source", how);
        if (templates) {
            queue(id, "on_unlock", hooks.onUnlock(), v);
        }
    }

    static int gradeOf(String look) {
        FinishTable table = FinishTables.current();
        return UnlockPool.of("look", table, FinishTable.Pool.of(look), p -> { }).gradeOf(look);
    }

    private static Map<String, String> values(UnlockRecord r, @Nullable ServerPlayer online) {
        String name = online != null ? online.getGameProfile().getName() : r.name();
        Map<String, String> v = new LinkedHashMap<>();
        v.put("name", Templates.scoreName(name.isEmpty() ? null : name, r.player()));
        v.put("uuid", r.player().toString());
        v.put("player", Templates.player(name.isEmpty() ? null : name, r.player()));
        v.put("credits", String.valueOf(r.balance(Wallet.CREDITS)));
        v.put("pigment", String.valueOf(r.balance(Wallet.PIGMENT)));
        return v;
    }

    private static void queue(UUID player, String trigger, List<String> commands, Map<String, String> values) {
        if (running || commands.isEmpty()) {
            return;
        }
        for (String c : commands) {
            if (QUEUE.size() >= MOST_QUEUED) {
                warn("queue", "More than {} [unlock.commands] are waiting: the rest of this change's are dropped",
                        MOST_QUEUED);
                return;
            }
            QUEUE.add(new Queued(player, trigger, Templates.fill(c, values)));
        }
    }

    /** Whether the owner's command templates are running now (what they change is theirs, not a player's). */
    public static boolean runningTemplates() {
        return running;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || QUEUE.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        running = true;
        try {
            for (int i = 0; i < MOST_PER_TICK && !QUEUE.isEmpty(); i++) {
                Queued q = QUEUE.poll();
                run(server, q);
            }
        } finally {
            running = false;
        }
    }

    private static void run(MinecraftServer server, Queued q) {
        ServerPlayer online = server.getPlayerList().getPlayer(q.player());
        CommandSourceStack source;
        if (online != null) {
            source = online.createCommandSourceStack();
        } else {
            ServerLevel world = server.overworld();
            source = server.createCommandSourceStack().withLevel(world)
                    .withPosition(Vec3.atBottomCenterOf(world.getSharedSpawnPos()));
        }
        // what a command says to its source goes to the log when it is a failure, and nowhere when it is not
        source = source.withPermission(2).withSource(new Said(q));
        try {
            ParseResults<CommandSourceStack> parsed = server.getCommands().getDispatcher().parse(q.command(), source);
            if (parsed.getReader().canRead() || !parsed.getExceptions().isEmpty()) {
                warn(q.trigger(), "settings.toml [unlock.commands] {}: \"{}\" is not a command this server knows, "
                        + "or needs more than permission level 2 (they run at 2)", q.trigger(), q.command());
                return;
            }
            server.getCommands().performCommand(parsed, q.command());
        } catch (RuntimeException e) {
            warn(q.trigger(), "settings.toml [unlock.commands] {}: \"{}\" failed: {}", q.trigger(), q.command(),
                    e.toString());
        }
    }

    /** Where a queued command's messages go: its failures to the log, at most once a minute per trigger. */
    private record Said(Queued q) implements net.minecraft.commands.CommandSource {
        @Override
        public void sendSystemMessage(net.minecraft.network.chat.Component message) {
            warn(q.trigger(), "settings.toml [unlock.commands] {}: \"{}\" failed: {}", q.trigger(), q.command(),
                    message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return false;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    /** A warning, at most once a minute for each kind. */
    private static void warn(String kind, String message, Object... args) {
        long now = System.currentTimeMillis();
        Long last = LAST_WARNED.get(kind);
        if (last == null || now - last >= WARN_EVERY_MS) {
            LAST_WARNED.put(kind, now);
            TaczSpray.LOG.warn(message, args);
        }
    }

    /** Unlock mode keeps its scoreboard objectives. */
    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        objectives(event.getServer());
    }

    /** In unlock mode the objectives are there, and go by the names the owner gives the currencies now. */
    static void objectives(MinecraftServer server) {
        if (WorldMode.current() == Mode.UNLOCK) {
            Mirror.ensure(new WorldScores(server.getScoreboard()), FinishTables.unlock());
        }
    }

    /** A player who renamed: their old lines go (when the name is no one else's) and their balances show anew. */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOW)
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || WorldMode.current() != Mode.UNLOCK) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        WorldScores scores = new WorldScores(server.getScoreboard());
        UnlockRecord r = UnlockStore.get(player.getUUID());
        Mirror.renamed(scores, UnlockStore.names(), UnlockStore.previousName(player.getUUID()), player.getUUID());
        Mirror.show(scores, UnlockStore.names(), r, true);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        QUEUE.clear();
        LAST_WARNED.clear();
        running = false;
    }
}
