package io.github.ryukadev.taczspray.api;

import io.github.ryukadev.taczspray.Bank;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.drawlog.Paid;

import java.util.List;
import java.util.UUID;

/**
 * Paint credits and pigment for other mods (a shop, a quest): read a balance, give, or take all-or-nothing. Server
 * thread only, unlock mode only (in spray mode nothing is kept: balances are 0 and changes are refused). Each change
 * shows in the scoreboard, posts {@link BalanceChangedEvent} with the cause given, and runs the owner's commands.
 */
public final class UnlockBalances {
    public static final String CREDITS = Wallet.CREDITS;
    public static final String PIGMENT = Wallet.PIGMENT;

    private UnlockBalances() {
    }

    public static long get(UUID player, String currency) {
        check(currency);
        return WorldMode.current() == Mode.UNLOCK ? UnlockStore.get(player).balance(currency) : 0;
    }

    /** Adds up to the most a balance holds; false when the record cannot be changed now. */
    public static boolean give(UUID player, String currency, long amount, String cause) {
        check(currency);
        if (amount < 0 || amount > UnlockRecord.MOST || WorldMode.current() != Mode.UNLOCK) {
            return false;
        }
        return Bank.change(player, r -> Wallet.add(r, currency, Math.min(amount, UnlockRecord.MOST - r.balance(currency))))
                .map(c -> {
                    Bank.tell(c, cause, "command", "", List.of(), 0, Paid.api(cause));
                    return true;
                }).orElse(false);
    }

    /** Takes {@code amount}, or nothing when the balance is short; false when nothing was taken. */
    public static boolean take(UUID player, String currency, long amount, String cause) {
        check(currency);
        if (amount < 0 || amount > UnlockRecord.MOST || WorldMode.current() != Mode.UNLOCK) {
            return false;
        }
        boolean[] taken = {false};
        return Bank.change(player, r -> {
            UnlockRecord after = Wallet.take(r, currency, amount);
            taken[0] = after != null;
            return after != null ? after : r;
        }).map(c -> {
            if (taken[0]) {
                Bank.tell(c, cause, "command", "", List.of(), 0, Paid.api(cause));
            }
            return taken[0];
        }).orElse(false);
    }

    private static void check(String currency) {
        if (!Wallet.currency(currency)) {
            throw new IllegalArgumentException("no currency " + currency + " (credits or pigment)");
        }
    }
}
