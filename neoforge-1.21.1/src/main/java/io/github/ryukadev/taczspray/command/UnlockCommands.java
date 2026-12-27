package io.github.ryukadev.taczspray.command;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.ryukadev.taczspray.Bank;
import io.github.ryukadev.taczspray.DepositBatch;
import io.github.ryukadev.taczspray.DrawLog;
import io.github.ryukadev.taczspray.drawlog.Paid;
import io.github.ryukadev.taczspray.Deposits;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.Mirror;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.Scores;
import io.github.ryukadev.taczspray.OddsView;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockActions;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockDraw;
import io.github.ryukadev.taczspray.UnlockHooks;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.WorldScores;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ObjectiveArgument;
import net.minecraft.commands.arguments.ScoreHolderArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Unlock mode's commands, under {@code /taczspray}. For admins (permission 2): {@code credits|pigment get|add|take|set},
 * {@code deposit}, {@code unlock}, {@code lock}, {@code show}, {@code odds admin|export}, {@code reroll <players>}.
 * For players: {@code draw}, {@code exchange}, {@code odds}, {@code reroll}; hidden in a spray-mode world.
 *
 * <p>A player is named as the scoreboard names them: a name (matched as written, then in any case when only one
 * player had it), a UUID this world knows, or a selector. Players who are not on are found by the names they last
 * joined with. Each command works its changes out for every player first and changes nothing when one cannot be
 * made, then commits them, then tells the rest of the server ({@link Bank}).
 */
final class UnlockCommands {
    private static final double[] ANY_GRADE = {1, 1, 1, 1, 1};
    /** Trigger objectives deposited from this run, each warned of once. */
    private static final java.util.Set<String> TRIGGERS_WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Patterns listed for a grade when hovering, at most. */
    private static final int MOST_HOVERED = 40;
    private static final SimpleCommandExceptionType SPRAY_MODE = new SimpleCommandExceptionType(
            Component.translatable("taczspray.unlock.spray_mode"));
    private static final SimpleCommandExceptionType NOBODY = new SimpleCommandExceptionType(
            Component.translatable("taczspray.unlock.nobody"));
    private static final DynamicCommandExceptionType NO_POOL = new DynamicCommandExceptionType(
            p -> Component.translatable("taczspray.unlock.no_pool", p));
    private static final DynamicCommandExceptionType NO_LOOK = new DynamicCommandExceptionType(
            l -> Component.translatable("taczspray.command.no_look", l));
    private static final SimpleCommandExceptionType UNAVAILABLE = new SimpleCommandExceptionType(
            Component.translatable("taczspray.message.records_unavailable"));

    private UnlockCommands() {
    }

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        for (String currency : List.of(Wallet.CREDITS, Wallet.PIGMENT)) {
            root.then(Commands.literal(currency).requires(UnlockCommands::admin)
                    .then(Commands.literal("get").then(Commands.argument("target", ScoreHolderArgument.scoreHolder())
                            .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS)
                            .executes(c -> get(c, currency))))
                    .then(amount("add", currency, (r, n) -> Wallet.add(r, currency, Math.min(n,
                            UnlockRecord.MOST - r.balance(currency)))))
                    .then(amount("take", currency, (r, n) -> Wallet.take(r, currency, n)))
                    .then(amount("set", currency, (r, n) -> Wallet.set(r, currency, n))));
        }
        root.then(Commands.literal("deposit").requires(UnlockCommands::admin)
                .then(Commands.argument("targets", ScoreHolderArgument.scoreHolders())
                        .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS)
                        .then(Commands.argument("objective", ObjectiveArgument.objective())
                                .executes(c -> deposit(c, null))
                                .then(Commands.argument("rate", StringArgumentType.greedyString())
                                        .executes(c -> deposit(c, StringArgumentType.getString(c, "rate")))))));
        root.then(Commands.literal("unlock").requires(UnlockCommands::admin)
                .then(Commands.argument("targets", ScoreHolderArgument.scoreHolders())
                        .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS)
                        .then(Commands.literal("all").executes(c -> unlockAll(c, null))
                                .then(pool().executes(c -> unlockAll(c, StringArgumentType.getString(c, "pool")))))
                        .then(look().executes(c -> lockOrUnlock(c, true)))));
        root.then(Commands.literal("lock").requires(UnlockCommands::admin)
                .then(Commands.argument("targets", ScoreHolderArgument.scoreHolders())
                        .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS)
                        .then(look().executes(c -> lockOrUnlock(c, false)))));
        root.then(Commands.literal("show").requires(UnlockCommands::admin)
                .then(Commands.argument("target", ScoreHolderArgument.scoreHolder())
                        .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS).executes(UnlockCommands::show)));
        root.then(Commands.literal("draw").requires(UnlockCommands::unlockMode)
                .executes(c -> draw(c, 1, null))
                .then(Commands.literal("ten").executes(c -> draw(c, 10, null))
                        .then(pool().executes(c -> draw(c, 10, StringArgumentType.getString(c, "pool")))))
                .then(pool().executes(c -> draw(c, 1, StringArgumentType.getString(c, "pool")))));
        root.then(Commands.literal("exchange").requires(UnlockCommands::unlockMode)
                .then(Commands.literal("credits").then(Commands.argument("pigment",
                                LongArgumentType.longArg(1, UnlockRecord.MOST))
                        .executes(c -> toCredits(c, LongArgumentType.getLong(c, "pigment")))))
                .then(Commands.literal("pattern").then(Commands.argument("look", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(choosable(c.getSource()), b))
                        .executes(UnlockCommands::toPattern))));
        root.then(Commands.literal("odds").requires(UnlockCommands::unlockMode)
                .executes(c -> odds(c, null, false))
                .then(Commands.literal("admin").requires(UnlockCommands::admin)
                        .executes(c -> odds(c, null, true))
                        .then(pool().executes(c -> odds(c, StringArgumentType.getString(c, "pool"), true))))
                .then(Commands.literal("export").requires(UnlockCommands::admin)
                        .executes(c -> export(c, null))
                        .then(pool().executes(c -> export(c, StringArgumentType.getString(c, "pool")))))
                .then(pool().executes(c -> odds(c, StringArgumentType.getString(c, "pool"), false))));
        root.then(Commands.literal("reroll").requires(UnlockCommands::unlockMode)
                .executes(UnlockCommands::rerollSelf)
                .then(Commands.argument("targets", ScoreHolderArgument.scoreHolders()).requires(UnlockCommands::admin)
                        .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS).executes(UnlockCommands::rerollOthers)));
    }

    // --- who may

    /**
     * Hidden once the world is known to be in spray mode. Before that (a data pack's functions are built before the
     * world's mode is read) they are let through, and each says at run time when the world is not in unlock mode.
     */
    private static boolean unlockMode(CommandSourceStack source) {
        return WorldMode.known() != Mode.SPRAY;
    }

    /** Admins see these in either mode, and are told when the world is in spray mode. */
    private static boolean admin(CommandSourceStack source) {
        return source.hasPermission(2);
    }

    /** A failure as a command error, so {@code execute store success} sees 0. */
    private static CommandSyntaxException fail(Component message) {
        return new SimpleCommandExceptionType(message).create();
    }

    /** Whether the argument was {@code *} or a selector (which may name holders that are not players). */
    private static boolean expanded(CommandContext<CommandSourceStack> c, String argument) {
        for (ParsedCommandNode<CommandSourceStack> n : c.getNodes()) {
            if (n.getNode().getName().equals(argument)) {
                String text = n.getRange().get(c.getInput());
                return text.equals("*") || text.startsWith("@");
            }
        }
        return false;
    }

    private static void needUnlock(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        if (WorldMode.current() != Mode.UNLOCK) {
            CommandSourceStack source = c.getSource();
            // someone who may change it is told where
            throw admin(source) ? fail(Component.translatable("taczspray.unlock.spray_mode.admin",
                    WorldMode.fileToTell(source.getServer()))) : SPRAY_MODE.create();
        }
    }

    // --- players

    private record Target(UUID id, String label) {
    }

    /**
     * The players the holders are. A holder that is not a player this world knows fails the command when it was
     * named ({@code strict}); from {@code *} or a selector it is left out (fake players, entities).
     */
    private static List<Target> targets(CommandContext<CommandSourceStack> c, Collection<String> holders,
                                        boolean strict) throws CommandSyntaxException {
        MinecraftServer server = c.getSource().getServer();
        Map<UUID, Target> out = new LinkedHashMap<>();
        for (String holder : holders) {
            DepositBatch.Who who = Deposits.resolve(holder, name -> online(server, name), UnlockStore::exists,
                    UnlockStore.names());
            if (who instanceof DepositBatch.Unknown unknown) {
                UUID loose = anyCase(server, holder);
                if (loose != null) {
                    who = new DepositBatch.Player(loose);
                } else if (strict) {
                    boolean ambiguous = unknown.why() == DepositBatch.Skip.AMBIGUOUS
                            || UnlockStore.names().countIgnoringCase(holder) > 1
                            || server.getPlayerList().getPlayers().stream()
                            .filter(p -> p.getGameProfile().getName().equalsIgnoreCase(holder)).count() > 1;
                    throw fail(Component.translatable(ambiguous ? "taczspray.unlock.ambiguous"
                            : "taczspray.unlock.not_a_player", holder));
                } else {
                    continue;
                }
            }
            UUID id = ((DepositBatch.Player) who).id();
            out.putIfAbsent(id, new Target(id, label(server, id)));
        }
        return new ArrayList<>(out.values());
    }

    @Nullable
    private static UUID online(MinecraftServer server, String name) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getGameProfile().getName().equals(name)) {
                return p.getUUID();
            }
        }
        return null;
    }

    /** A name in any case: the one player on, else the one the index has; null when none or more than one. */
    @Nullable
    private static UUID anyCase(MinecraftServer server, String name) {
        List<UUID> on = server.getPlayerList().getPlayers().stream()
                .filter(p -> p.getGameProfile().getName().equalsIgnoreCase(name)).map(ServerPlayer::getUUID).toList();
        if (on.size() == 1) {
            return on.get(0);
        }
        return on.isEmpty() ? UnlockStore.names().findIgnoringCase(name) : null;
    }

    private static String label(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) {
            return p.getGameProfile().getName();
        }
        String name = UnlockStore.get(id).name();
        return name.isEmpty() ? id.toString() : name;
    }

    private static List<String> names(Collection<net.minecraft.world.scores.ScoreHolder> holders) {
        return holders.stream().map(net.minecraft.world.scores.ScoreHolder::getScoreboardName).toList();
    }

    private static Component currency(String currency, CommandSourceStack source) {
        return currency(currency, source.getEntity() instanceof ServerPlayer p ? p.getLanguage() : "en_us");
    }

    /** A currency by the owner's name for it, or the mod's own. */
    static Component currency(String currency, String language) {
        UnlockRules rules = FinishTables.unlock();
        String own = UnlockRules.nameFor(currency.equals(Wallet.CREDITS) ? rules.creditsNames() : rules.pigmentNames(),
                language);
        return own != null ? Component.literal(own) : Component.translatable("taczspray.currency." + currency);
    }

    /** Several things in a row, with the language's own separator between them. */
    private static MutableComponent listed(List<Component> items) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                out.append(Component.translatable("taczspray.unlock.list_separator"));
            }
            out.append(items.get(i));
        }
        return out;
    }

    private static int clamp(long n) {
        return Mirror.clamp(n);
    }

    // --- balances

    private static int get(CommandContext<CommandSourceStack> c, String currency) throws CommandSyntaxException {
        needUnlock(c);
        List<Target> one = targets(c, List.of(ScoreHolderArgument.getName(c, "target").getScoreboardName()), true);
        if (one.isEmpty()) {
            throw NOBODY.create();
        }
        Target t = one.get(0);
        long balance = UnlockStore.get(t.id()).balance(currency);
        c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.balance", t.label(), balance,
                currency(currency, c.getSource())), false);
        return clamp(balance);
    }

    private interface Amount {
        /** The record with the change, or null when it cannot be made (too little to take). */
        @Nullable
        UnlockRecord apply(UnlockRecord r, long amount);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> amount(String verb, String currency, Amount change) {
        return Commands.literal(verb).then(Commands.argument("targets", ScoreHolderArgument.scoreHolders())
                .suggests(ScoreHolderArgument.SUGGEST_SCORE_HOLDERS)
                .then(Commands.argument("amount", LongArgumentType.longArg(0, UnlockRecord.MOST))
                        .executes(c -> balance(c, verb, currency, change))));
    }

    private static int balance(CommandContext<CommandSourceStack> c, String verb, String currency, Amount change)
            throws CommandSyntaxException {
        needUnlock(c);
        long amount = LongArgumentType.getLong(c, "amount");
        List<Target> targets = targets(c, names(ScoreHolderArgument.getNamesWithDefaultWildcard(c, "targets")),
                !expanded(c, "targets"));
        if (targets.isEmpty()) {
            throw NOBODY.create();
        }
        // everything first: one that cannot be changed, or is short, changes no one
        Map<UUID, UnlockRecord> next = new LinkedHashMap<>();
        for (Target t : targets) {
            Optional<UnlockRecord> now = UnlockStore.editable(t.id());
            if (now.isEmpty()) {
                throw fail(Component.translatable("taczspray.unlock.unavailable", t.label()));
            }
            UnlockRecord after = change.apply(now.get(), amount);
            if (after == null) {
                throw fail(Component.translatable("taczspray.unlock.short", t.label(),
                        now.get().balance(currency), currency(currency, c.getSource())));
            }
            next.put(t.id(), after);
        }
        // all committed before anything is told: a handler of the events cannot stop the rest half-way
        long total = 0;
        List<Bank.Change> changes = new ArrayList<>();
        for (Map.Entry<UUID, UnlockRecord> e : next.entrySet()) {
            UnlockRecord planned = e.getValue();
            Bank.change(e.getKey(), r -> planned).ifPresent(changes::add);
            total = Math.min(Long.MAX_VALUE / 2, total + planned.balance(currency));
        }
        Paid paid = Paid.admin(c.getSource().getTextName());
        DrawLog.batch(() -> changes.forEach(ch -> Bank.tell(ch, "command", "command", "", List.of(), 0, paid)));
        TaczSpray.LOG.info("{} {} {} {} for {}", c.getSource().getTextName(), verb, amount, currency,
                targets.stream().map(Target::label).toList());
        Component what = currency(currency, c.getSource());
        if (targets.size() == 1) {
            long now = next.values().iterator().next().balance(currency);
            c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.balance", targets.get(0).label(),
                    now, what), true);
        } else {
            c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.balances_changed",
                    targets.size(), what), true);
        }
        return clamp(total);
    }

    // --- deposit

    private static int deposit(CommandContext<CommandSourceStack> c, @Nullable String rateText)
            throws CommandSyntaxException {
        needUnlock(c);
        CommandSourceStack source = c.getSource();
        UnlockHooks hooks = FinishTables.hooks();
        DepositBatch.Rate rate = hooks.rate();
        if (rateText != null) {
            try {
                rate = DepositBatch.Rate.parse(rateText);
            } catch (IllegalArgumentException e) {
                throw fail(Component.translatable("taczspray.unlock.bad_rate", rateText,
                        currency(Wallet.CREDITS, source)));
            }
        }
        String objective = ObjectiveArgument.getObjective(c, "objective").getName();
        Collection<String> holders = names(ScoreHolderArgument.getNamesWithDefaultWildcard(c, "targets"));
        MinecraftServer server = source.getServer();
        WorldScores scores = new WorldScores(server.getScoreboard());
        Mirror.ensure(scores, FinishTables.unlock());
        java.util.Set<String> wanted = new java.util.HashSet<>(holders);
        Scores only = new Only(scores, objective, wanted);
        Deposits.Outcome outcome = Deposits.plan(only, objective, rate, hooks.minimum(), hooks.most(),
                UnlockStore.depositSources(), h -> Deposits.resolve(h, n -> online(server, n), UnlockStore::exists,
                        UnlockStore.names()), UnlockStore::editable);
        if (outcome instanceof Deposits.Refused no) {
            throw fail(Component.translatable("taczspray.unlock.deposit." + no.why().name()
                    .toLowerCase(Locale.ROOT), objective, no.last() < 0 ? "?" : String.valueOf(no.last()),
                    Mirror.BATCH));
        }
        Deposits.Planned planned = (Deposits.Planned) outcome;
        if (planned.trigger() && TRIGGERS_WARNED.add(objective)) {
            TaczSpray.LOG.warn("/taczspray deposit from {}: a trigger objective, which players can set themselves with "
                    + "/trigger (said once a run)", objective);
        }
        List<Bank.Change> changes = new ArrayList<>();
        planned.plan().records().forEach((id, after) -> Bank.change(id, r -> after).ifPresent(changes::add));
        // a player who is not on has no file of their own saved before the scoreboard: their record and this
        // world's sources are written now, so a crash before the next save cannot lose what the scores gave
        changes.forEach(ch -> {
            if (server.getPlayerList().getPlayer(ch.after().player()) == null) {
                UnlockStore.writeNow(ch.after().player());
            }
        });
        Deposits.apply(scores, planned, UnlockStore.depositSources());
        UnlockStore.depositSourcesChanged();
        for (Bank.Change ch : changes) {
            Bank.tell(ch, "deposit", "command", "", List.of(), 0, objective, Paid.deposit(source.getTextName()));
            UUID id = ch.after().player();
            long got = planned.plan().entered().getOrDefault(id, 0L);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && hooks.tellPlayer() && got > 0) {
                p.sendSystemMessage(Component.translatable("taczspray.unlock.deposited_you", got,
                        currency(Wallet.CREDITS, p.createCommandSourceStack())));
            }
            TaczSpray.LOG.debug("deposit {} batch {}: {} +{}", objective, planned.batch(), id, got);
        }
        planned.plan().seen().forEach((id, points) -> TaczSpray.LOG.warn("deposit {} batch {}: {} was given batch {} "
                        + "before (a world rolled back to before it): {} points taken, nothing entered", objective,
                planned.batch(), id, UnlockStore.get(id).batches().get(objective), points));
        long credits = planned.plan().credits();
        int players = planned.plan().entered().size();
        if (!changes.isEmpty()) {
            // one row for the whole deposit: one a player would outgrow the draws a timed deposit runs beside
            DrawLog.deposited(objective, planned.batch(), players, credits, DrawLog.by(source.getTextName()));
        }
        Map<DepositBatch.Skip, Integer> skipped = planned.plan().leftAlone();
        int seen = planned.plan().seen().size();
        long points = planned.plan().take().values().stream().mapToLong(Integer::longValue).sum();
        // a deposit run every tick from a function would fill the log: one that moved nothing is only DEBUG
        if (points > 0) {
            TaczSpray.LOG.info("deposit {} batch {} at {}: {} credits to {} players, {} points taken; {} taken without "
                    + "entering; skipped {}", objective, planned.batch(), rate, credits, players, points, seen, skipped);
        } else {
            TaczSpray.LOG.debug("deposit {} batch {}: nothing to take; skipped {}", objective, planned.batch(), skipped);
        }
        int skippedCount = skipped.values().stream().mapToInt(Integer::intValue).sum();
        source.sendSuccess(() -> Component.translatable(seen > 0 ? "taczspray.unlock.deposited_seen"
                : "taczspray.unlock.deposited", objective, planned.batch(), credits,
                currency(Wallet.CREDITS, source), players, skippedCount, seen), false);
        if (skippedCount > 0) {
            source.sendSuccess(() -> Component.translatable("taczspray.unlock.deposit.skipped", listed(skipped.entrySet()
                    .stream().map(e -> (Component) Component.translatable(e.getKey().key(), e.getValue())).toList())),
                    false);
        }
        return clamp(credits);
    }

    /** The scoreboard with the source objective's rows narrowed to the holders the command named. */
    private record Only(Scores all, String objective, java.util.Set<String> holders) implements Scores {
        @Override
        public Kind kind(String o) {
            return all.kind(o);
        }

        @Override
        public void title(String o, String titleKey, @Nullable String named) {
            all.title(o, titleKey, named);
        }

        @Override
        public List<DepositBatch.Row> rows(String o) {
            List<DepositBatch.Row> rows = all.rows(o);
            return o.equals(objective) ? rows.stream().filter(r -> holders.contains(r.holder())).toList() : rows;
        }

        @Nullable
        @Override
        public Integer get(String holder, String o) {
            return all.get(holder, o);
        }

        @Override
        public void set(String holder, String o, int value) {
            all.set(holder, o, value);
        }

        @Override
        public void reset(String holder, String o) {
            all.reset(holder, o);
        }
    }

    // --- unlocks

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> look() {
        return Commands.argument("look", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(FinishTables.current().looks(), b));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> pool() {
        return Commands.argument("pool", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(poolNames(), b));
    }

    private static List<String> poolNames() {
        List<String> names = new ArrayList<>();
        FinishTables.pools().all().keySet().forEach(k -> names.add(k.startsWith("series.") ? k.substring(7) : k));
        return names;
    }

    private static UnlockPool every() {
        return UnlockPool.of("look", FinishTables.current(), new FinishTable.Pool(null, ANY_GRADE), p -> { });
    }

    private static UnlockPools.Entry entry(@Nullable String pool) throws CommandSyntaxException {
        UnlockPools pools = FinishTables.pools();
        UnlockPools.Entry e = pool == null || pool.equals(UnlockPool.PLAIN) ? pools.plain() : pools.series(pool);
        if (e == null) {
            throw NO_POOL.create(pool == null ? UnlockPool.PLAIN : pool);
        }
        return e;
    }

    private static int lockOrUnlock(CommandContext<CommandSourceStack> c, boolean unlock) throws CommandSyntaxException {
        needUnlock(c);
        String look = StringArgumentType.getString(c, "look");
        if (!FinishTables.current().looks().contains(look)) {
            String meant = io.github.ryukadev.taczspray.CustomLook.meant(look, FinishTables.current().looks());
            throw meant != null ? fail(Component.translatable("taczspray.command.no_look_try", look, meant))
                    : NO_LOOK.create(look);
        }
        UnlockPools pools = FinishTables.pools();
        return each(c, unlock ? "unlocked_for" : "locked_for", look, r -> {
            if (!unlock) {
                return r.lock(look);
            }
            return r.has(look) || r.unlocked().size() >= UnlockRecord.MAX_UNLOCKED ? r
                    : UnlockDraw.place(r.unlock(look), look, pools);
        });
    }

    private static int unlockAll(CommandContext<CommandSourceStack> c, @Nullable String pool)
            throws CommandSyntaxException {
        needUnlock(c);
        UnlockPool from = pool == null ? every() : entry(pool).pool();
        UnlockPools pools = FinishTables.pools();
        List<String> looks = new ArrayList<>();
        from.looks().values().forEach(looks::addAll);
        return each(c, "unlocked_all_for", pool == null ? "*" : pool, r -> {
            UnlockRecord out = r;
            for (String look : looks) {
                if (!out.has(look) && out.unlocked().size() < UnlockRecord.MAX_UNLOCKED) {
                    out = UnlockDraw.place(out.unlock(look), look, pools);
                }
            }
            return out;
        });
    }

    /** One change for each target; the number of players it changed (failing when none). */
    private static int each(CommandContext<CommandSourceStack> c, String said, String what,
                            UnaryOperator<UnlockRecord> change) throws CommandSyntaxException {
        List<Target> targets = targets(c, names(ScoreHolderArgument.getNamesWithDefaultWildcard(c, "targets")),
                !expanded(c, "targets"));
        Map<UUID, UnlockRecord> next = new LinkedHashMap<>();
        for (Target t : targets) {
            Optional<UnlockRecord> now = UnlockStore.editable(t.id());
            if (now.isEmpty()) {
                throw fail(Component.translatable("taczspray.unlock.unavailable", t.label()));
            }
            UnlockRecord after = change.apply(now.get());
            if (!after.equals(now.get())) {
                next.put(t.id(), after);
            }
        }
        if (next.isEmpty()) {
            throw fail(Component.translatable("taczspray.unlock.nothing_changed"));
        }
        List<Bank.Change> changes = new ArrayList<>();
        next.forEach((id, after) -> Bank.change(id, r -> after).ifPresent(changes::add));
        Paid paid = Paid.admin(c.getSource().getTextName());
        DrawLog.batch(() -> changes.forEach(ch -> Bank.tell(ch, "command", "command", "", List.of(), 0, paid)));
        int n = next.size();
        TaczSpray.LOG.info("{}: {} {} for {} players", c.getSource().getTextName(), said, what, n);
        c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock." + said, what, n), true);
        return n;
    }

    private static int show(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        needUnlock(c);
        List<Target> one = targets(c, List.of(ScoreHolderArgument.getName(c, "target").getScoreboardName()), true);
        if (one.isEmpty()) {
            throw NOBODY.create();
        }
        Target t = one.get(0);
        UnlockRecord r = UnlockStore.get(t.id());
        CommandSourceStack s = c.getSource();
        s.sendSuccess(() -> Component.translatable("taczspray.unlock.show.who", t.label(), t.id().toString()), false);
        s.sendSuccess(() -> Component.translatable("taczspray.unlock.show.balances",
                r.balance(Wallet.CREDITS), currency(Wallet.CREDITS, s), r.balance(Wallet.PIGMENT),
                currency(Wallet.PIGMENT, s)), false);
        Component unlocked = Component.translatable("taczspray.unlock.show.unlocked", r.unlocked().size(),
                FinishTables.current().looks().size());
        Component which = unlockedByGrade(r, s);
        s.sendSuccess(() -> r.unlocked().isEmpty() ? unlocked : unlocked.copy().withStyle(st -> st.withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_TEXT, which))), false);
        String language = s.getEntity() instanceof ServerPlayer p ? p.getLanguage() : "en_us";
        if (!r.pity().isEmpty()) {
            Component pity = listed(r.pity().entrySet().stream()
                    .map(e -> counted(poolTitle(e.getKey(), language), e.getValue())).toList());
            s.sendSuccess(() -> Component.translatable("taczspray.unlock.show.pity", pity), false);
        }
        if (!r.batches().isEmpty()) {
            Component batches = listed(r.batches().entrySet().stream()
                    .map(e -> counted(Component.literal(e.getKey()), e.getValue())).toList());
            s.sendSuccess(() -> Component.translatable("taczspray.unlock.show.batches", batches), false);
        }
        return r.unlocked().size();
    }

    private static Component counted(Component what, long count) {
        return Component.empty().append(what).append(" " + count);
    }

    /** What a player has unlocked, a line for each grade, rarest first; last how many are not on this server now. */
    private static Component unlockedByGrade(UnlockRecord r, CommandSourceStack source) {
        String language = source.getEntity() instanceof ServerPlayer p ? p.getLanguage() : "en_us";
        Map<Integer, List<String>> byGrade = every().looks();
        List<Component> lines = new ArrayList<>();
        int here = 0;
        for (int g = 5; g >= 1; g--) {
            List<String> had = byGrade.getOrDefault(g, List.of()).stream().filter(r::has).toList();
            if (had.isEmpty()) {
                continue;
            }
            here += had.size();
            MutableComponent names = listed(had.stream().limit(MOST_HOVERED)
                    .map(look -> FinishTables.lookName(look, language)).toList());
            if (had.size() > MOST_HOVERED) {
                names.append(Component.translatable("taczspray.unlock.odds.more", had.size() - MOST_HOVERED));
            }
            lines.add(Component.translatable("taczspray.unlock.show.grade",
                    Component.translatable("taczspray.grade." + g), had.size(), names));
        }
        if (here < r.unlocked().size()) {
            lines.add(Component.translatable("taczspray.unlock.show.not_here", r.unlocked().size() - here));
        }
        MutableComponent out = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            out.append(i == 0 ? "" : "\n").append(lines.get(i));
        }
        return out;
    }

    private static int rerollSelf(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        needUnlock(c);
        ServerPlayer player = c.getSource().getPlayerOrException();
        if (UnlockActions.reroll(player.getUUID()) instanceof UnlockOutcome.Unavailable) {
            throw UNAVAILABLE.create();
        }
        c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.rerolled"), false);
        return 1;
    }

    private static int rerollOthers(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        needUnlock(c);
        return each(c, "rerolled_for", "", UnlockRecord::nextRound);
    }

    // --- draws and exchanges

    /** A refusal or an unavailable record as the command's failure. */
    private static CommandSyntaxException failed(UnlockOutcome o, CommandSourceStack source) {
        if (o instanceof UnlockOutcome.Refused no) {
            String language = source.getEntity() instanceof ServerPlayer p ? p.getLanguage() : "en_us";
            Object[] args = no.args().stream().map(a -> {
                if (a instanceof UnlockOutcome.Num n) {
                    return (Object) n.n();
                }
                if (a instanceof UnlockOutcome.Text t) {
                    return t.text();
                }
                if (a instanceof UnlockOutcome.Currency cur) {
                    return currency(cur.key(), source);
                }
                return FinishTables.lookName(((UnlockOutcome.Look) a).look(), language);
            }).toArray();
            return fail(Component.translatable(no.key(), args));
        }
        return UNAVAILABLE.create();
    }

    private static int draw(CommandContext<CommandSourceStack> c, int count, @Nullable String pool)
            throws CommandSyntaxException {
        needUnlock(c);
        ServerPlayer player = c.getSource().getPlayerOrException();
        UnlockOutcome o = UnlockActions.draw(player, count, pool);
        if (!(o instanceof UnlockOutcome.Drawn drawn)) {
            throw failed(o, c.getSource());
        }
        String language = player.getLanguage();
        for (UnlockDraw.Pull p : drawn.pulls()) {
            Component name = FinishTables.lookName(p.look(), language);
            Component grade = Component.translatable("taczspray.grade." + p.grade());
            player.sendSystemMessage(p.fresh() ? Component.translatable("taczspray.message.unlocked", name, grade)
                    : p.pigment() > 0 ? Component.translatable("taczspray.unlock.duplicate_pigment", name, grade,
                    p.pigment(), currency(Wallet.PIGMENT, c.getSource()))
                    : Component.translatable("taczspray.message.duplicate", name, grade));
        }
        return drawn.pulls().size();
    }

    private static int toCredits(CommandContext<CommandSourceStack> c, long pigment) throws CommandSyntaxException {
        needUnlock(c);
        ServerPlayer player = c.getSource().getPlayerOrException();
        UnlockOutcome o = UnlockActions.toCredits(player, pigment);
        if (!(o instanceof UnlockOutcome.Exchanged d)) {
            throw failed(o, c.getSource());
        }
        c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.exchanged_credits", d.pigment(),
                currency(Wallet.PIGMENT, c.getSource()), d.credits(), currency(Wallet.CREDITS, c.getSource())), false);
        return clamp(d.credits());
    }

    private static List<String> choosable(CommandSourceStack source) {
        UnlockRules rules = FinishTables.unlock();
        UnlockRecord r = source.getEntity() instanceof ServerPlayer p ? UnlockStore.get(p.getUUID()) : null;
        List<String> out = new ArrayList<>();
        for (String look : FinishTables.current().looks()) {
            UnlockPool from = UnlockActions.choosableFrom(look);
            if (from != null && rules.patternPrice(from.gradeOf(look)) > 0 && (r == null || !r.has(look))) {
                out.add(look);
            }
        }
        return out;
    }

    private static int toPattern(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        needUnlock(c);
        ServerPlayer player = c.getSource().getPlayerOrException();
        String look = StringArgumentType.getString(c, "look");
        UnlockOutcome o = UnlockActions.toPattern(player, look);
        if (!(o instanceof UnlockOutcome.Exchanged d)) {
            throw failed(o, c.getSource());
        }
        c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.exchanged_pattern",
                FinishTables.lookName(look, player.getLanguage()), d.pigment(),
                currency(Wallet.PIGMENT, c.getSource())), false);
        return 1;
    }

    // --- odds

    private static int odds(CommandContext<CommandSourceStack> c, @Nullable String pool, boolean admin)
            throws CommandSyntaxException {
        needUnlock(c);
        UnlockPools.Entry entry = entry(pool);
        UnlockRules rules = FinishTables.unlock();
        Series.Prices prices = entry.prices() != null ? entry.prices()
                : new Series.Prices(rules.price(), rules.tenPrice());
        UnlockRecord mine = c.getSource().getEntity() instanceof ServerPlayer p ? UnlockStore.get(p.getUUID()) : null;
        OddsView v = OddsView.of(entry.pool(), rules, prices.price(), prices.tenPrice(), entry.refunds(), mine, admin);
        CommandSourceStack s = c.getSource();
        String language = s.getEntity() instanceof ServerPlayer p ? p.getLanguage() : "en_us";
        Component title = poolTitle(entry.pool().key(), language);
        s.sendSuccess(() -> Component.translatable("taczspray.unlock.odds.head", title, v.size()), false);
        for (int g = 5; g >= 1; g--) {
            int grade = g;
            List<OddsView.LookChance> in = v.looks().stream().filter(l -> l.grade() == grade).toList();
            if (in.isEmpty()) {
                continue;
            }
            // each pattern's chance on hovering
            MutableComponent each = Component.empty();
            for (int i = 0; i < in.size() && i < MOST_HOVERED; i++) {
                OddsView.LookChance l = in.get(i);
                if (i > 0) {
                    each.append("\n");
                }
                each.append(FinishTables.lookName(l.look(), language)).append(" " + percent(l.base()));
            }
            if (in.size() > MOST_HOVERED) {
                each.append("\n").append(Component.translatable("taczspray.unlock.odds.more", in.size() - MOST_HOVERED));
            }
            Component line = Component.translatable("taczspray.unlock.odds.grade",
                    Component.translatable("taczspray.grade." + grade), in.size(), percent(v.base()[grade - 1]),
                    percent(v.longRun()[grade - 1])).withStyle(st -> st.withHoverEvent(
                    new HoverEvent(HoverEvent.Action.SHOW_TEXT, each)));
            s.sendSuccess(() -> line, false);
        }
        if (v.pity()) {
            s.sendSuccess(() -> Component.translatable("taczspray.unlock.odds.pity",
                    Component.translatable("taczspray.grade." + v.pityGrade()), v.pityDraws()), false);
        }
        if (v.personal() != null) {
            OddsView.Personal me = v.personal();
            s.sendSuccess(() -> v.pity() ? Component.translatable("taczspray.unlock.odds.mine_pity", me.missing(),
                    percent(me.nextNew()), me.untilPity())
                    : Component.translatable("taczspray.unlock.odds.mine", me.missing(), percent(me.nextNew())), false);
        }
        if (v.admin() != null) {
            OddsView.Admin a = v.admin();
            s.sendSuccess(() -> Component.translatable("taczspray.unlock.odds.admin", String.format(Locale.ROOT,
                    "%.2f", a.pigmentPerDraw()), String.format(Locale.ROOT, "%.2f", a.creditsPerDraw()),
                    String.format(Locale.ROOT, "%.1f", a.limit()), Double.isInfinite(a.breakEven()) ? "-"
                            : String.format(Locale.ROOT, "%.1f", a.breakEven()), currency(Wallet.PIGMENT, s),
                    currency(Wallet.CREDITS, s)), false);
            // nothing to say of a pool credits do not draw from: its duplicates give nothing anyway
            if (!a.refunds() && entry.prices() != null) {
                s.sendSuccess(() -> a.least() == null
                        ? Component.translatable("taczspray.unlock.odds.no_refunds")
                        : Component.translatable("taczspray.unlock.odds.no_refunds_price", a.least().price(),
                                a.least().tenPrice()), false);
            }
        }
        return v.size();
    }

    /** A pool as players know it: a series' own name, or "plain cans". */
    private static Component poolTitle(String key, String language) {
        if (key.startsWith("series.")) {
            Series series = FinishTables.series().get(key.substring(7));
            return Component.literal(series == null ? key.substring(7) : series.name(language));
        }
        return Component.translatable("taczspray.unlock.pool.plain");
    }

    private static String percent(double p) {
        return String.format(Locale.ROOT, "%.3f%%", p * 100);
    }

    /** Every pattern's chance, to {@code <world>/taczspray/odds-<pool>.txt}, for the owner to publish. */
    private static int export(CommandContext<CommandSourceStack> c, @Nullable String pool)
            throws CommandSyntaxException {
        needUnlock(c);
        UnlockPools.Entry entry = entry(pool);
        UnlockRules rules = FinishTables.unlock();
        Series.Prices prices = entry.prices() != null ? entry.prices()
                : new Series.Prices(rules.price(), rules.tenPrice());
        OddsView v = OddsView.of(entry.pool(), rules, prices.price(), prices.tenPrice(), entry.refunds(), null, false);
        StringBuilder out = new StringBuilder();
        out.append("# ").append(v.pool()).append(": ").append(v.size()).append(" patterns");
        if (v.pity()) {
            out.append("; pity: grade ").append(v.pityGrade()).append(" or better within ").append(v.pityDraws())
                    .append(" draws");
        }
        out.append("\n# pattern\tgrade\tchance\tin the long run\tgun\n");
        for (OddsView.LookChance l : v.looks()) {
            out.append(l.look()).append('\t').append(l.grade()).append('\t')
                    .append(String.format(Locale.ROOT, "%.6f%%", l.base() * 100)).append('\t')
                    .append(String.format(Locale.ROOT, "%.6f%%", l.longRun() * 100)).append('\t')
                    .append(l.gun() == null ? "" : l.gun()).append('\n');
        }
        Path file = c.getSource().getServer().getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID)
                .resolve("odds-" + v.pool() + ".txt").normalize();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw fail(Component.translatable("taczspray.unlock.export_failed", e.toString()));
        }
        c.getSource().sendSuccess(() -> Component.translatable("taczspray.unlock.exported", file.toString()), true);
        return v.looks().size();
    }
}
