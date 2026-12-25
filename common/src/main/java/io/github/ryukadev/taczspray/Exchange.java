package io.github.ryukadev.taczspray;

import java.math.BigInteger;
import java.util.Map;

/**
 * What pigment buys, unlock mode: credits at the owner's rate, or a pattern of the player's choice at its grade's price.
 * Each checks everything first and gives the record after, or the reason nothing happened. Choosing a pattern does not
 * touch the pity. Credits never buy pigment or patterns.
 */
public final class Exchange {
    private Exchange() {
    }

    public enum Refusal {
        /** The owner turned this exchange off. */
        OFF,
        /** It gives or takes something else now than the player was shown. */
        PRICE_CHANGED,
        /** Not that much pigment. */
        PIGMENT,
        /** The pattern is not in a pool that can be chosen from, or its grade cannot be chosen. */
        NOT_CHOOSABLE,
        /** The player has it already. */
        HAD,
        /** Nothing to exchange, or too little for one credit. */
        NOTHING,
        /** The player's record holds no more unlocked looks. */
        FULL
    }

    public sealed interface Result permits Done, Refused {
    }

    /** @param applied what the pattern unlocked was put on (nothing when pigment became credits) */
    public record Done(UnlockRecord record, long pigment, long credits, UnlockDraw.Applied applied)
            implements Result {
    }

    public record Refused(Refusal why) implements Result {
    }

    /** Credits for {@code pigment} pigment, rounded down, at most what a balance holds; 0 when the exchange is off. */
    public static long creditsFor(UnlockRules rules, long pigment) {
        if (!rules.creditsExchange()) {
            return 0;
        }
        BigInteger exact = BigInteger.valueOf(pigment).multiply(BigInteger.valueOf(rules.price()))
                .multiply(BigInteger.valueOf(rules.creditsPercent())).divide(BigInteger.valueOf(100));
        return exact.min(BigInteger.valueOf(UnlockRecord.MOST)).longValueExact();
    }

    /** @param seen the credits the player was shown it gives, or {@link UnlockDraw#UNSEEN} */
    public static Result toCredits(UnlockRecord r, UnlockRules rules, long pigment, long seen) {
        if (!rules.creditsExchange() || rules.creditsPercent() == 0) {
            return new Refused(Refusal.OFF);
        }
        if (pigment <= 0) {
            return new Refused(Refusal.NOTHING);
        }
        long credits = creditsFor(rules, pigment);
        if (seen != UnlockDraw.UNSEEN && seen != credits) {
            return new Refused(Refusal.PRICE_CHANGED);
        }
        if (pigment > r.balance(Wallet.PIGMENT)) {
            return new Refused(Refusal.PIGMENT);
        }
        if (credits == 0) {
            // too little for one credit: nothing taken for nothing
            return new Refused(Refusal.NOTHING);
        }
        UnlockRecord paid = Wallet.take(r, Wallet.PIGMENT, pigment);
        return new Done(Wallet.add(paid, Wallet.CREDITS, credits), pigment, credits, UnlockDraw.Applied.NONE);
    }

    /**
     * @param pool a pool patterns may be chosen from: the plain pool, or a series whose file allows it (the caller
     *             decides which)
     * @param bound the looks bound to one gun, to that gun, of the whole table ({@link UnlockPools#bound})
     * @param seen  the pigment the player was shown it takes, or {@link UnlockDraw#UNSEEN}
     */
    public static Result toPattern(UnlockRecord r, UnlockRules rules, UnlockPool pool, Map<String, String> bound,
                                   String look, long seen) {
        if (!rules.patternExchange()) {
            return new Refused(Refusal.OFF);
        }
        int grade = pool.gradeOf(look);
        long price = rules.patternPrice(grade);
        if (grade == 0 || price <= 0) {
            return new Refused(Refusal.NOT_CHOOSABLE);
        }
        if (r.has(look)) {
            return new Refused(Refusal.HAD);
        }
        if (r.unlocked().size() >= UnlockRecord.MAX_UNLOCKED) {
            return new Refused(Refusal.FULL);
        }
        if (seen != UnlockDraw.UNSEEN && seen != price) {
            return new Refused(Refusal.PRICE_CHANGED);
        }
        UnlockRecord paid = Wallet.take(r, Wallet.PIGMENT, price);
        if (paid == null) {
            return new Refused(Refusal.PIGMENT);
        }
        UnlockRecord unlocked = paid.unlock(look);
        UnlockRecord placed = UnlockDraw.place(unlocked, look, bound);
        return new Done(placed, price, 0, UnlockDraw.applied(unlocked, placed));
    }
}
