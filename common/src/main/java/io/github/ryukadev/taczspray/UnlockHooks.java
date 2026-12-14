package io.github.ryukadev.taczspray;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The parts of {@code [unlock]} that join unlock mode to the rest of a server: how scores become credits
 * ({@code [unlock.deposit]}) and the commands run when something happens ({@code [unlock.commands]}). Read with the
 * rules; a wrong value is reported and its default used.
 *
 * @param rate       points to credits
 * @param minimum    points a player needs at least for a deposit to take any
 * @param most       credits one player gets from one deposit at most (the rest waits in the score)
 * @param tellPlayer whether a player who is on is told what a deposit gave them
 * @param onUnlock   commands run when a player unlocks a pattern
 * @param onDuplicate commands run when a draw gives a pattern the player has
 * @param onBalance  commands run when a balance changes
 */
public record UnlockHooks(DepositBatch.Rate rate, int minimum, long most, boolean tellPlayer, List<String> onUnlock,
                          List<String> onDuplicate, List<String> onBalance) {
    public static final int MOST_COMMANDS = 16;
    public static final int LONGEST_COMMAND = 1024;
    public static final UnlockHooks DEFAULT = new UnlockHooks(new DepositBatch.Rate(1, 1), 1, UnlockRules.MOST, true,
            List.of(), List.of(), List.of());

    public UnlockHooks {
        onUnlock = List.copyOf(onUnlock);
        onDuplicate = List.copyOf(onDuplicate);
        onBalance = List.copyOf(onBalance);
    }

    public boolean anyCommands() {
        return !onUnlock.isEmpty() || !onDuplicate.isEmpty() || !onBalance.isEmpty();
    }

    /** From the file's values, keyed as under {@code [unlock]} ({@code "deposit.rate"}, {@code "commands.on_unlock"}...). */
    public static UnlockHooks read(Map<String, ?> values, Consumer<String> problems) {
        UnlockHooks d = DEFAULT;
        DepositBatch.Rate rate = d.rate;
        Object r = values.get("deposit.rate");
        if (r != null) {
            try {
                rate = DepositBatch.Rate.parse(String.valueOf(r));
            } catch (IllegalArgumentException e) {
                problems.accept("[unlock] deposit.rate = " + r + ": " + e.getMessage() + "; using " + d.rate);
            }
        }
        return new UnlockHooks(rate,
                (int) whole(values, "deposit.minimum", d.minimum, 0, Integer.MAX_VALUE, problems),
                whole(values, "deposit.most_per_deposit", d.most, 1, UnlockRules.MOST, problems),
                bool(values, "deposit.notify", d.tellPlayer, problems),
                commands(values, "commands.on_unlock", problems),
                commands(values, "commands.on_duplicate", problems),
                commands(values, "commands.on_balance", problems));
    }

    private static long whole(Map<String, ?> values, String key, long fallback, long least, long most,
                              Consumer<String> problems) {
        Object v = values.get(key);
        if (v == null) {
            return fallback;
        }
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.doubleValue() >= least
                && n.doubleValue() <= most) {
            return n.longValue();
        }
        problems.accept("[unlock] " + key + " = " + v + ": should be a whole number from " + least + " to " + most
                + "; using " + fallback);
        return fallback;
    }

    private static boolean bool(Map<String, ?> values, String key, boolean fallback, Consumer<String> problems) {
        Object v = values.get(key);
        if (v == null || v instanceof Boolean) {
            return v == null ? fallback : (Boolean) v;
        }
        problems.accept("[unlock] " + key + " = " + v + ": should be true or false; using " + fallback);
        return fallback;
    }

    private static List<String> commands(Map<String, ?> values, String key, Consumer<String> problems) {
        Object v = values.get(key);
        if (v == null) {
            return List.of();
        }
        if (!(v instanceof List<?> list)) {
            problems.accept("[unlock] " + key + " = " + v + ": should be a list of commands, as ['say hi']; none run");
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            String c = o instanceof String s ? s.strip() : null;
            if (c != null && c.startsWith("/")) {
                c = c.substring(1);
            }
            if (c == null || c.isEmpty() || c.length() > LONGEST_COMMAND || c.contains("\n")) {
                problems.accept("[unlock] " + key + ": " + o + " is not a command of one line up to "
                        + LONGEST_COMMAND + " characters; left out");
                continue;
            }
            if (out.size() == MOST_COMMANDS) {
                problems.accept("[unlock] " + key + ": at most " + MOST_COMMANDS + " commands; the rest are left out");
                break;
            }
            out.add(c);
        }
        return out;
    }
}
