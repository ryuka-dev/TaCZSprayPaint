package io.github.ryukadev.taczspray;

import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What a player does with their credits and pigment, however they ask (a command, or the screen through a request):
 * draws, exchanges, a new round of random picks. Each gives an outcome and says nothing itself; the command words it
 * in chat, a request answers with it. The world must be in unlock mode (the caller checks).
 */
public final class UnlockActions {
    private UnlockActions() {
    }

    /** An argument of a refusal: the command makes it a chat component, a reply sends it as text. */
    public sealed interface Arg permits Num, Text, Currency, Look {
    }

    public record Num(long n) implements Arg {
    }

    public record Text(String text) implements Arg {
    }

    /** A currency's name ({@code credits} or {@code pigment}), as the player's language and the owner have it. */
    public record Currency(String key) implements Arg {
    }

    /** A look's name. */
    public record Look(String look) implements Arg {
    }

    public sealed interface Outcome permits Drawn, Exchanged, Rerolled, Refused, Unavailable {
    }

    /** @param pulls what the draw gave, with the pigment other mods had their say on (already added) */
    public record Drawn(String pool, List<UnlockDraw.Pull> pulls, long cost) implements Outcome {
    }

    /** @param look the pattern unlocked, or null for pigment turned into credits */
    public record Exchanged(long pigment, long credits, @Nullable String look) implements Outcome {
    }

    public record Rerolled() implements Outcome {
    }

    /** @param key the refusal's translation key */
    public record Refused(String key, List<Arg> args) implements Outcome {
        public Refused {
            args = List.copyOf(args);
        }
    }

    /** The player's record cannot be changed now (read-only this run, or no world). */
    public record Unavailable() implements Outcome {
    }

    /**
     * Draws {@code count} times (1, or 10 at the ten-draw price) from the pool, paid with credits.
     *
     * @param pool a series' id, {@code plain}, or null for the plain pool
     */
    public static Outcome draw(ServerPlayer player, int count, @Nullable String pool) {
        UnlockPools pools = FinishTables.pools();
        UnlockPools.Entry entry = pool == null || pool.equals(UnlockPool.PLAIN) ? pools.plain() : pools.series(pool);
        if (entry == null) {
            return new Refused("taczspray.unlock.no_pool", List.of(new Text(pool == null ? UnlockPool.PLAIN : pool)));
        }
        Series.Prices prices = entry.prices();
        String key = entry.pool().key();
        if (prices == null) {
            return new Refused("taczspray.unlock.no_credit_draws", List.of(new Text(String.valueOf(pool))));
        }
        UnlockRules rules = FinishTables.unlock();
        UnlockDraw.Result[] result = new UnlockDraw.Result[1];
        DrawRandom.Stream random = DrawRandom.next();
        Optional<Bank.Change> done = Bank.change(player.getUUID(), r -> {
            result[0] = UnlockDraw.draw(r, entry.pool(), rules, prices.price(), prices.tenPrice(), count,
                    UnlockDraw.Payment.CREDITS, entry.refunds(), false, random);
            return result[0] instanceof UnlockDraw.Done d ? d.record() : r;
        });
        if (done.isEmpty()) {
            return new Unavailable();
        }
        if (result[0] instanceof UnlockDraw.Refused no) {
            UnlockRecord r = done.get().after();
            long cost = count == 10 ? prices.tenPrice() : prices.price() * count;
            return switch (no.why()) {
                case CREDITS -> new Refused("taczspray.unlock.too_few", List.of(new Num(cost),
                        new Currency(Wallet.CREDITS), new Num(r.balance(Wallet.CREDITS))));
                case NOTHING_NEW -> new Refused("taczspray.message.nothing_new", List.of());
                case FULL -> new Refused("taczspray.message.records_full", List.of());
                case EMPTY -> new Refused("taczspray.message.nothing_to_unlock", List.of());
            };
        }
        UnlockDraw.Done d = (UnlockDraw.Done) result[0];
        // other mods have their say on the pigment, the draw is told, then the pigment is added and told
        List<UnlockDraw.Pull> pulls = Bank.refundAmounts(player.getUUID(), key, d.pulls());
        Bank.tell(done.get(), "draw", "draw", key, pulls, d.cost());
        Bank.payRefund(player.getUUID(), key, pulls);
        return new Drawn(key, pulls, d.cost());
    }

    public static Outcome toCredits(ServerPlayer player, long pigment) {
        UnlockRules rules = FinishTables.unlock();
        Exchange.Result[] result = new Exchange.Result[1];
        Optional<Bank.Change> done = Bank.change(player.getUUID(), r -> {
            result[0] = Exchange.toCredits(r, rules, pigment);
            return result[0] instanceof Exchange.Done d ? d.record() : r;
        });
        if (done.isEmpty()) {
            return new Unavailable();
        }
        if (result[0] instanceof Exchange.Refused no) {
            return refusal(no);
        }
        Exchange.Done d = (Exchange.Done) result[0];
        Bank.tell(done.get(), "exchange", "exchange", "", List.of(), 0);
        return new Exchanged(d.pigment(), d.credits(), null);
    }

    public static Outcome toPattern(ServerPlayer player, String look) {
        UnlockPool from = choosableFrom(look);
        if (from == null) {
            return new Refused("taczspray.unlock.exchange.not_here", List.of(new Look(look)));
        }
        UnlockRules rules = FinishTables.unlock();
        Exchange.Result[] result = new Exchange.Result[1];
        Optional<Bank.Change> done = Bank.change(player.getUUID(), r -> {
            result[0] = Exchange.toPattern(r, rules, from, look);
            return result[0] instanceof Exchange.Done d ? d.record() : r;
        });
        if (done.isEmpty()) {
            return new Unavailable();
        }
        if (result[0] instanceof Exchange.Refused no) {
            return refusal(no);
        }
        Exchange.Done d = (Exchange.Done) result[0];
        Bank.tell(done.get(), "exchange", "exchange", from.key(), List.of(), 0);
        return new Exchanged(d.pigment(), 0, look);
    }

    public static Outcome reroll(UUID player) {
        return Bank.change(player, UnlockRecord::nextRound).isEmpty() ? new Unavailable() : new Rerolled();
    }

    private static Refused refusal(Exchange.Refused no) {
        return new Refused("taczspray.unlock.exchange." + no.why().name().toLowerCase(java.util.Locale.ROOT),
                List.of(new Currency(Wallet.PIGMENT), new Currency(Wallet.CREDITS)));
    }

    /** The pool a pattern can be chosen from: the plain pool, else a series credits can draw from; null when none. */
    @Nullable
    public static UnlockPool choosableFrom(String look) {
        UnlockPools pools = FinishTables.pools();
        UnlockPools.Entry plain = pools.plain();
        if (plain != null && plain.pool().gradeOf(look) > 0) {
            return plain.pool();
        }
        for (UnlockPools.Entry e : pools.all().values()) {
            if (e.prices() != null && e.pool().gradeOf(look) > 0) {
                return e.pool();
            }
        }
        return null;
    }
}
