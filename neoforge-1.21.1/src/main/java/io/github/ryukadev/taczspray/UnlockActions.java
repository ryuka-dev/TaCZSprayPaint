package io.github.ryukadev.taczspray;

import io.github.ryukadev.taczspray.UnlockOutcome.Currency;
import io.github.ryukadev.taczspray.UnlockOutcome.Drawn;
import io.github.ryukadev.taczspray.UnlockOutcome.Exchanged;
import io.github.ryukadev.taczspray.UnlockOutcome.Look;
import io.github.ryukadev.taczspray.UnlockOutcome.Num;
import io.github.ryukadev.taczspray.UnlockOutcome.Refused;
import io.github.ryukadev.taczspray.UnlockOutcome.Rerolled;
import io.github.ryukadev.taczspray.UnlockOutcome.Text;
import io.github.ryukadev.taczspray.UnlockOutcome.Unavailable;
import io.github.ryukadev.taczspray.drawlog.Paid;
import io.github.ryukadev.taczspray.drawlog.Payment;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What a player does with their credits and pigment, however they ask (a command, or the screen through a request):
 * draws, exchanges, a new round of random picks. Each gives an outcome and says nothing itself; the command words it
 * in chat, a request answers with it ({@link UnlockRequests}). The world must be in unlock mode (the caller
 * checks).
 */
public final class UnlockActions {
    private UnlockActions() {
    }

    /**
     * Draws {@code count} times (1, or 10 at the ten-draw price) from the pool, paid with credits, at any price.
     *
     * @param pool as a player types it: a series' id, {@code plain}, or null for the plain pool
     */
    public static UnlockOutcome draw(ServerPlayer player, int count, @Nullable String pool) {
        return drawFrom(player, count, pool == null || pool.equals(UnlockPool.PLAIN) ? UnlockPool.PLAIN
                : UnlockPool.seriesKey(pool), UnlockDraw.UNSEEN);
    }

    /**
     * The same from the pool of this key ({@link UnlockPool#key}).
     *
     * @param seen what the player was shown it costs, or {@link UnlockDraw#UNSEEN}: at another price nothing is drawn
     */
    public static UnlockOutcome drawFrom(ServerPlayer player, int count, String key, long seen) {
        UnlockPools pools = FinishTables.pools();
        UnlockPools.Entry entry = pools.all().get(key);
        if (entry == null) {
            return new Refused("taczspray.unlock.no_pool", List.of(new Text(UnlockPool.word(key))));
        }
        Series.Prices prices = entry.prices();
        if (prices == null) {
            return new Refused("taczspray.unlock.no_currency_draws", List.of(new Text(UnlockPool.word(key)),
                    new Currency(Wallet.CREDITS)));
        }
        UnlockRules rules = FinishTables.unlock();
        UnlockDraw.Result[] result = new UnlockDraw.Result[1];
        DrawRandom.Stream random = DrawRandom.next();
        Optional<Bank.Change> done = Bank.change(player.getUUID(), r -> {
            result[0] = UnlockDraw.draw(r, entry.pool(), pools, rules, prices.price(), prices.tenPrice(), count,
                    seen, UnlockDraw.Payment.CREDITS, entry.refunds(), false, random);
            return result[0] instanceof UnlockDraw.Done d ? d.record() : r;
        });
        if (done.isEmpty()) {
            return new Unavailable();
        }
        if (result[0] instanceof UnlockDraw.Refused no) {
            UnlockRecord r = done.get().after();
            long cost = count == 10 ? prices.tenPrice() : prices.price() * count;
            return switch (no.why()) {
                case PRICE_CHANGED -> UnlockOutcome.PRICE_CHANGED;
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
        String ref = Bank.tell(done.get(), "draw", "draw", key, pulls, d.cost(),
                Paid.player(count == 10 ? Payment.CREDITS_TEN : Payment.CREDITS));
        Bank.payRefund(player.getUUID(), key, pulls, ref);
        return new Drawn(key, pulls, d.cost());
    }

    public static UnlockOutcome toCredits(ServerPlayer player, long pigment) {
        return toCredits(player, pigment, UnlockDraw.UNSEEN);
    }

    /** @param seen the credits the player was shown it gives, or {@link UnlockDraw#UNSEEN} */
    public static UnlockOutcome toCredits(ServerPlayer player, long pigment, long seen) {
        UnlockRules rules = FinishTables.unlock();
        Exchange.Result[] result = new Exchange.Result[1];
        Optional<Bank.Change> done = Bank.change(player.getUUID(), r -> {
            result[0] = Exchange.toCredits(r, rules, pigment, seen);
            return result[0] instanceof Exchange.Done d ? d.record() : r;
        });
        if (done.isEmpty()) {
            return new Unavailable();
        }
        if (result[0] instanceof Exchange.Refused no) {
            return refusal(no);
        }
        Exchange.Done d = (Exchange.Done) result[0];
        Bank.tell(done.get(), "exchange", "exchange", "", List.of(), 0, Paid.player(Payment.PIGMENT));
        return new Exchanged(d.pigment(), d.credits(), null, d.applied());
    }

    public static UnlockOutcome toPattern(ServerPlayer player, String look) {
        return toPattern(player, look, UnlockDraw.UNSEEN);
    }

    /** @param seen the pigment the player was shown it takes, or {@link UnlockDraw#UNSEEN} */
    public static UnlockOutcome toPattern(ServerPlayer player, String look, long seen) {
        UnlockPools pools = FinishTables.pools();
        UnlockPools.Choosable choosable = pools.choosableFrom(look);
        if (choosable == null) {
            return new Refused("taczspray.unlock.exchange.look_not_here", List.of(new Look(look),
                    new Currency(Wallet.PIGMENT)));
        }
        UnlockRules rules = FinishTables.unlock();
        Exchange.Result[] result = new Exchange.Result[1];
        Optional<Bank.Change> done = Bank.change(player.getUUID(), r -> {
            result[0] = Exchange.toPattern(r, rules, pools, look, seen);
            return result[0] instanceof Exchange.Done d ? d.record() : r;
        });
        if (done.isEmpty()) {
            return new Unavailable();
        }
        if (result[0] instanceof Exchange.Refused no) {
            return refusal(no);
        }
        Exchange.Done d = (Exchange.Done) result[0];
        Bank.tell(done.get(), "exchange", "exchange", choosable.pool().key(), List.of(), 0,
                Paid.player(Payment.PIGMENT));
        return new Exchanged(d.pigment(), 0, look, d.applied());
    }

    public static UnlockOutcome reroll(UUID player) {
        return Bank.change(player, UnlockRecord::nextRound).isEmpty() ? new Unavailable() : new Rerolled();
    }

    private static Refused refusal(Exchange.Refused no) {
        if (no.why() == Exchange.Refusal.PRICE_CHANGED) {
            return UnlockOutcome.PRICE_CHANGED;
        }
        return new Refused("taczspray.unlock.exchange." + no.why().name().toLowerCase(java.util.Locale.ROOT),
                List.of(new Currency(Wallet.PIGMENT), new Currency(Wallet.CREDITS)));
    }

    /** The pool a pattern can be chosen from: the plain pool, else a series credits can draw from; null when none. */
    @Nullable
    public static UnlockPool choosableFrom(String look) {
        UnlockPools.Choosable from = FinishTables.pools().choosableFrom(look);
        return from == null ? null : from.pool();
    }
}
