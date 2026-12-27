package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The balances shown in the scoreboard, for data packs to read ({@code taczspray.credits}, {@code taczspray.pigment}):
 * a copy, written each time a balance changes; the record stays the balance, and a score changed by hand is written
 * over at the next change. A player's line is their name. Unlock mode only.
 */
public final class Mirror {
    public static final String PREFIX = "taczspray.";
    public static final String CREDITS = PREFIX + Wallet.CREDITS;
    public static final String PIGMENT = PREFIX + Wallet.PIGMENT;
    /** Each deposit source's batch counter: the holder is the source objective's name. */
    public static final String BATCH = PREFIX + "batch";

    private Mirror() {
    }

    /** Whether the objective is one of this mod's (which nothing may be deposited from). */
    public static boolean ours(String objective) {
        return objective.startsWith(PREFIX);
    }

    /**
     * What is added to a title's translation key while it shows the owner's name for a currency: no language file has
     * such a key, so the name that goes with it is shown, and the title can still be told from one set by a command.
     */
    public static final String NAMED = ".named";

    /**
     * Makes the two balance objectives and the batch counter, where they are not there yet, and has the first two go by
     * the owner's names. A title is one for everybody, so of names by language it takes {@link UnlockRules#nameForAll}.
     */
    public static void ensure(Scores scores, UnlockRules rules) {
        scores.title(CREDITS, "taczspray.currency.credits", UnlockRules.nameForAll(rules.creditsNames()));
        scores.title(PIGMENT, "taczspray.currency.pigment", UnlockRules.nameForAll(rules.pigmentNames()));
        scores.title(BATCH, "taczspray.objective.batch", null);
    }

    /**
     * Shows the record's balances under its name: not when it has none, nor (for a player who is not on) when the
     * name is now another player's.
     */
    public static void show(Scores scores, NameIndex names, UnlockRecord r, boolean online) {
        String name = r.name();
        if (name.isEmpty() || (!online && !names.owns(name, r.player()))) {
            return;
        }
        scores.set(name, CREDITS, clamp(r.balance(Wallet.CREDITS)));
        scores.set(name, PIGMENT, clamp(r.balance(Wallet.PIGMENT)));
    }

    /** A player now goes by another name: their old lines go, unless the old name is someone else's now. */
    public static void renamed(Scores scores, NameIndex names, @Nullable String old, UUID player) {
        if (old == null || old.isEmpty()) {
            return;
        }
        UUID now = names.find(old);
        if (now == null || now.equals(player)) {
            scores.reset(old, CREDITS);
            scores.reset(old, PIGMENT);
        }
    }

    public static int clamp(long n) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, n));
    }
}
