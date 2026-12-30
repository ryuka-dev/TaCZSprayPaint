package io.github.ryukadev.taczspray.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.ryukadev.taczspray.DrawLog;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.drawlog.DrawLogFormat;
import io.github.ryukadev.taczspray.drawlog.DrawLogJudge.Status;
import io.github.ryukadev.taczspray.drawlog.DrawLogQueries;
import io.github.ryukadev.taczspray.drawlog.DrawLogSession;
import io.github.ryukadev.taczspray.drawlog.Kind;
import io.github.ryukadev.taczspray.drawlog.Payment;
import io.github.ryukadev.taczspray.drawlog.Row;
import io.github.ryukadev.taczspray.drawlog.Tally;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Reading the draw log, under {@code /taczspray}: for admins (permission 2) {@code log <player> [count]},
 * {@code log recent [count]} and {@code log stats [days]}; for players {@code history} (their own rows of the last 3
 * days, at most once every 30 seconds, without whether each was saved yet; settings.toml
 * {@code [draw_log] player_history}). The answer comes when the log has been read, a little each tick.
 */
final class LogCommands {
    private static final int DEFAULT_ROWS = 10;
    private static final int MOST_ROWS = 100;
    private static final int DEFAULT_DAYS = 30;
    private static final int MOST_DAYS = 366;
    private static final int HISTORY_DAYS = 3;
    private static final SimpleCommandExceptionType OFF = new SimpleCommandExceptionType(
            Component.translatable("taczspray.log.off"));
    private static final SimpleCommandExceptionType BUSY = new SimpleCommandExceptionType(
            Component.translatable("taczspray.log.busy"));

    private LogCommands() {
    }

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("log").requires(s -> s.hasPermission(2))
                .then(Commands.literal("recent").executes(c -> recent(c, DEFAULT_ROWS))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, MOST_ROWS))
                                .executes(c -> recent(c, IntegerArgumentType.getInteger(c, "count")))))
                .then(Commands.literal("stats").executes(c -> stats(c, DEFAULT_DAYS))
                        .then(Commands.argument("days", IntegerArgumentType.integer(1, MOST_DAYS))
                                .executes(c -> stats(c, IntegerArgumentType.getInteger(c, "days")))))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                        .executes(c -> player(c, DEFAULT_ROWS))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, MOST_ROWS))
                                .executes(c -> player(c, IntegerArgumentType.getInteger(c, "count"))))));
        root.then(Commands.literal("history").requires(s -> Settings.playerHistory())
                .executes(LogCommands::history));
    }

    private static DrawLogSession session() throws CommandSyntaxException {
        DrawLogSession s = DrawLog.session();
        if (s == null) {
            throw OFF.create();
        }
        return s;
    }

    private static CommandSyntaxException fail(Component message) {
        return new SimpleCommandExceptionType(message).create();
    }

    // --- admins

    private static int player(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        DrawLogSession s = session();
        String name = StringArgumentType.getString(c, "player");
        UUID who = resolve(c.getSource().getServer(), name);
        CommandSourceStack source = c.getSource();
        Consumer<DrawLogQueries.RowsResult> give = answer(source, r -> {
            if (r.who() == null && r.error() == null) {
                // a name not found in as much as one query reads is not "no such player"
                source.sendSystemMessage(Component.translatable(r.complete() ? "taczspray.log.unknown_player"
                        : "taczspray.log.unknown_player_partial", name).withStyle(ChatFormatting.RED));
                return;
            }
            source.sendSystemMessage(Component.translatable("taczspray.log.head", name));
            rows(source, r, true, false);
        });
        // a name nobody on has and this world's names do not know: the log's own rows say whose it was
        boolean queued = who != null ? s.queries().rows(who, count, null, true, give)
                : s.queries().rowsByName(name, count, true, give);
        if (!queued) {
            throw BUSY.create();
        }
        return 1;
    }

    private static int recent(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        DrawLogSession s = session();
        CommandSourceStack source = c.getSource();
        if (!s.queries().rows(null, count, null, true, answer(source, r -> {
            source.sendSystemMessage(Component.translatable("taczspray.log.head_recent"));
            rows(source, r, true, true);
        }))) {
            throw BUSY.create();
        }
        return 1;
    }

    private static int stats(CommandContext<CommandSourceStack> c, int days) throws CommandSyntaxException {
        DrawLogSession s = session();
        CommandSourceStack source = c.getSource();
        LocalDate from = LocalDate.now(ZoneId.systemDefault()).minusDays(days - 1L);
        if (!s.queries().stats(from, true, answer(source, r -> stats(source, r, days)))) {
            throw BUSY.create();
        }
        source.sendSystemMessage(Component.translatable("taczspray.log.reading", days)
                .withStyle(ChatFormatting.GRAY));
        return 1;
    }

    // --- players

    private static int history(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        if (!Settings.playerHistory()) {
            throw fail(Component.translatable("taczspray.log.history_off"));
        }
        DrawLogSession s = session();
        if (!s.historyAllowed(player.getUUID())) {
            throw fail(Component.translatable("taczspray.log.history_wait", s.historyWait(player.getUUID())));
        }
        CommandSourceStack source = c.getSource();
        Instant since = Instant.now().minus(Duration.ofDays(HISTORY_DAYS));
        if (!s.queries().rows(player.getUUID(), DEFAULT_ROWS, since, false, answer(source, r -> {
            if (r.rows().isEmpty() && r.error() == null) {
                source.sendSystemMessage(Component.translatable("taczspray.log.history_none", HISTORY_DAYS));
                return;
            }
            source.sendSystemMessage(Component.translatable("taczspray.log.history_head", HISTORY_DAYS, DEFAULT_ROWS));
            rows(source, r, false, false);
        }))) {
            throw BUSY.create();
        }
        s.historyQueued(player.getUUID());
        return 1;
    }

    // --- answers

    /** An answer, given only if whoever asked is still there. */
    private static <T> Consumer<T> answer(CommandSourceStack source, Consumer<T> give) {
        return r -> {
            if (source.getEntity() instanceof ServerPlayer p && p.hasDisconnected()) {
                return;
            }
            give.accept(r);
        };
    }

    private static void rows(CommandSourceStack source, DrawLogQueries.RowsResult r, boolean admin, boolean names) {
        if (r.error() != null) {
            // the details (a path, the exception) are in the server's log, for the owner
            source.sendSystemMessage((admin ? Component.translatable("taczspray.log.failed", r.error())
                    : Component.translatable("taczspray.log.failed_player")).withStyle(ChatFormatting.RED));
            return;
        }
        if (r.rows().isEmpty()) {
            source.sendSystemMessage(Component.translatable("taczspray.log.none"));
        }
        String language = language(source);
        // oldest first, as chat reads
        for (int i = r.rows().size() - 1; i >= 0; i--) {
            source.sendSystemMessage(line(r.rows().get(i), admin, names, language));
        }
        if (admin && !r.complete()) {
            source.sendSystemMessage(Component.translatable("taczspray.log.incomplete")
                    .withStyle(ChatFormatting.YELLOW));
        }
        if (admin && r.gaps() > 0) {
            source.sendSystemMessage(Component.translatable("taczspray.log.gaps", r.gaps())
                    .withStyle(ChatFormatting.YELLOW));
        }
        if (admin && r.bad() > 0) {
            source.sendSystemMessage(Component.translatable("taczspray.log.bad", r.bad())
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    /**
     * One row: when, (whose,) what, and for admins whether it stayed, with every value on hovering. A player sees only
     * that a row went back, never that it is not saved yet.
     */
    private static Component line(DrawLogQueries.Found f, boolean admin, boolean names, String language) {
        Row row = f.row();
        String t = row.get(DrawLogFormat.TIME);
        String time = t.length() >= 19 ? t.substring(5, 10) + " " + t.substring(11, 19) : t;
        Component what = describe(row, language);
        Component status = status(f.status(), admin);
        MutableComponent line = names
                ? Component.translatable("taczspray.log.line_who", time, row.get(DrawLogFormat.NAME), what, status)
                : Component.translatable("taczspray.log.line", time, what, status);
        if (admin) {
            MutableComponent hover = Component.empty();
            boolean first = true;
            for (Map.Entry<String, String> e : row.values().entrySet()) {
                if (!first) {
                    hover.append("\n");
                }
                first = false;
                hover.append(e.getKey() + ": " + e.getValue());
            }
            line.withStyle(st -> st.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)));
        }
        return line;
    }

    private static Component status(Status status, boolean admin) {
        return switch (status) {
            case OK -> Component.empty();
            case PENDING -> admin ? Component.translatable("taczspray.log.status.pending")
                    .withStyle(ChatFormatting.GRAY) : Component.empty();
            case UNCHECKED -> admin ? Component.translatable("taczspray.log.status.unchecked")
                    .withStyle(ChatFormatting.YELLOW) : Component.empty();
            case VOID -> Component.translatable("taczspray.log.status.void").withStyle(ChatFormatting.RED);
            case DROPPED -> Component.translatable("taczspray.log.status.dropped").withStyle(ChatFormatting.RED);
        };
    }

    private static Component describe(Row row, String language) {
        Kind kind = row.kind();
        String look = row.get(DrawLogFormat.LOOK);
        if (kind == null) {
            return Component.literal(row.get(DrawLogFormat.KIND));
        }
        Component credits = UnlockCommands.currency(Wallet.CREDITS, language);
        Component pigment = UnlockCommands.currency(Wallet.PIGMENT, language);
        return switch (kind) {
            case DRAW -> Component.translatable(row.flag(DrawLogFormat.NEW) ? "taczspray.log.draw_new"
                    : "taczspray.log.draw", pay(row, pigment), look(look, language),
                    grade(row.get(DrawLogFormat.GRADE)));
            case EXCHANGE -> look.isEmpty()
                    ? Component.translatable("taczspray.log.exchange_to_credits",
                    -row.number(DrawLogFormat.PIGMENT, 0), pigment, row.number(DrawLogFormat.CREDITS, 0), credits)
                    : Component.translatable("taczspray.log.exchange_to_pattern",
                    -row.number(DrawLogFormat.PIGMENT, 0), pigment, look(look, language));
            case REFUND -> Component.translatable("taczspray.log.refunded", row.number(DrawLogFormat.PIGMENT, 0),
                    pigment);
            case BALANCE -> Component.translatable("taczspray.log.balance_change", signed(row, DrawLogFormat.CREDITS),
                    credits, signed(row, DrawLogFormat.PIGMENT), pigment);
            case UNLOCK -> look.equals("*")
                    ? Component.translatable("taczspray.log.unlock_many", count(row.get(DrawLogFormat.NOTE)))
                    : Component.translatable("taczspray.log.unlock", look(look, language));
            case LOCK -> Component.translatable("taczspray.log.lock", look(look, language));
            case DEPOSIT -> Component.translatable("taczspray.log.deposited", row.get(DrawLogFormat.POOL),
                    row.number(DrawLogFormat.CREDITS, 0), credits);
            case PICK -> look.isEmpty() ? Component.translatable("taczspray.log.kept")
                    : Component.translatable("taczspray.log.pick", look(look, language),
                    grade(row.get(DrawLogFormat.GRADE)));
            case STRIP -> {
                String[] was = row.get(DrawLogFormat.REPLACED).split(":");
                yield Component.translatable("taczspray.log.strip", look(was[0], language),
                        grade(was.length > 1 ? was[1] : ""));
            }
            case GIVE -> Component.translatable("taczspray.log.give", row.get(DrawLogFormat.NOTE));
            default -> Component.literal(kind.code());
        };
    }

    private static Component pay(Row row, Component pigment) {
        Payment p = row.pay();
        return p == null ? Component.literal(row.get(DrawLogFormat.PAY)) : pay(p.code(), pigment);
    }

    /** A payment by its word in the log; an exchange by what is exchanged, as the owner calls it. */
    private static Component pay(String code, Component pigment) {
        return code.equals(Payment.PIGMENT.code()) ? Component.translatable("taczspray.log.pay.exchange", pigment)
                : Component.translatable("taczspray.log.pay." + code);
    }

    private static Component look(String look, String language) {
        return look.isEmpty() ? Component.literal("?") : FinishTables.lookName(look, language);
    }

    private static Component grade(String grade) {
        return grade.matches("[1-5]") ? Component.translatable("taczspray.grade." + grade) : Component.literal("?");
    }

    private static String signed(Row row, String column) {
        long n = row.number(column, 0);
        return n > 0 ? "+" + n : String.valueOf(n);
    }

    private static String count(String note) {
        int space = note.indexOf(' ');
        return space > 0 ? note.substring(0, space) : note;
    }

    private static void stats(CommandSourceStack source, DrawLogQueries.StatsResult r, int days) {
        if (r.error() != null) {
            source.sendSystemMessage(Component.translatable("taczspray.log.failed", r.error())
                    .withStyle(ChatFormatting.RED));
            return;
        }
        Tally k = r.kept();
        Tally b = r.back();
        String language = language(source);
        Component credits = UnlockCommands.currency(Wallet.CREDITS, language);
        Component pigment = UnlockCommands.currency(Wallet.PIGMENT, language);
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.head", r.from().toString(), days));
        MutableComponent paid = Component.empty();
        boolean first = true;
        for (Map.Entry<String, Long> e : k.payments.entrySet()) {
            if (e.getValue() == 0) {
                continue;
            }
            if (!first) {
                paid.append(", ");
            }
            first = false;
            paid.append(pay(e.getKey(), pigment)).append(" " + e.getValue());
        }
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.payments", k.paymentCount(), paid));
        if (k.free > 0) {
            source.sendSystemMessage(Component.translatable("taczspray.log.stats.free", k.free));
        }
        MutableComponent grades = Component.empty();
        for (int g = 1; g <= 5; g++) {
            if (g > 1) {
                grades.append(", ");
            }
            grades.append(Component.translatable("taczspray.grade." + g)).append(" " + k.grades[g]);
        }
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.grades", grades, k.pity, k.fresh));
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.credits_total", credits, pigment,
                k.creditsSpent, k.creditsDeposited, k.creditsExchanged, k.creditsAdded, k.creditsTaken));
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.pigment_total", pigment,
                k.pigmentRefunded, k.pigmentSpent, k.pigmentAdded, k.pigmentTaken));
        long back = r.payments().getOrDefault(Status.VOID, 0L) + r.payments().getOrDefault(Status.DROPPED, 0L);
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.back_total", back, b.creditsSpent,
                credits, b.pigmentRefunded, pigment).withStyle(back > 0 ? ChatFormatting.RED : ChatFormatting.GRAY));
        source.sendSystemMessage(Component.translatable("taczspray.log.stats.open",
                r.payments().getOrDefault(Status.UNCHECKED, 0L), r.payments().getOrDefault(Status.PENDING, 0L))
                .withStyle(ChatFormatting.GRAY));
        if (r.gaps() > 0 || r.bad() > 0) {
            source.sendSystemMessage(Component.translatable("taczspray.log.stats.gaps", r.gaps(), r.missing(),
                    r.bad()).withStyle(ChatFormatting.YELLOW));
        }
        if (r.readUntil() != null) {
            source.sendSystemMessage(Component.translatable("taczspray.log.stats.partial", r.readUntil().toString())
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    // ---

    private static String language(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer p ? p.getLanguage() : "en_us";
    }

    /**
     * A player by UUID, by the name they are on with, or by a name this world's unlock records know; null when none
     * (then the log is searched by name). Never asks anyone outside the server: a name lookup can wait on the network.
     */
    @Nullable
    private static UUID resolve(MinecraftServer server, String name) {
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException e) {
            // a name
        }
        ServerPlayer on = server.getPlayerList().getPlayerByName(name);
        if (on != null) {
            return on.getUUID();
        }
        return UnlockStore.names().findIgnoringCase(name);
    }
}
