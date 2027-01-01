package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * One {@code /taczspray deposit}: scores in an objective turned into credits, worked out before anything changes
 * (the caller commits the records, the scores taken and the batch counter together, then tells events and templates).
 * Only the points a deposit uses are taken from a score, so what is left over waits for the next one; a player who
 * gets nothing loses nothing.
 *
 * <p>Every deposit has a batch number, one more each time, kept with the scores (in the world's scoreboard) and in
 * each player's record: a world rolled back to before a deposit has its scores back and its counter back, and gives
 * the same number again, which records that saw it refuse ({@link Wallet#deposit}). Those scores are taken all the
 * same (they were entered before the rollback), before the minimum is looked at.
 */
public final class DepositBatch {
    private DepositBatch() {
    }

    /** Points to credits: {@code points} points give {@code credits} credits ("1:10", "50:1"). */
    public record Rate(int points, int credits) {
        public static final int MOST = 1_000_000;

        public Rate {
            if (points < 1 || points > MOST || credits < 1 || credits > MOST) {
                throw new IllegalArgumentException("a rate is two whole numbers from 1 to " + MOST + ", as 1:1");
            }
        }

        /** {@code "<points>:<credits>"}. */
        public static Rate parse(String text) {
            String[] parts = text.trim().split(":", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("a rate is written <points>:<credits>, as 1:1 (not " + text + ")");
            }
            try {
                return new Rate(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("a rate is written <points>:<credits>, as 1:1 (not " + text + ")");
            }
        }

        @Override
        public String toString() {
            return points + ":" + credits;
        }
    }

    /** One line of the objective: who holds the score, and the score. */
    public record Row(String holder, int score) {
    }

    /** Why a line gave nothing (and lost nothing, except {@link #SEEN}). */
    public enum Skip {
        /** Not a player this server knows (an entity's UUID, a name never seen). */
        NOT_A_PLAYER,
        /** A name more than one known player had. */
        AMBIGUOUS,
        /** The player's record cannot be changed now. */
        UNAVAILABLE,
        /** Below the minimum, or too few points for one rate's worth, or the balance is full. */
        TOO_LITTLE,
        /** The record holds as many deposit sources as it can. */
        FULL,
        /** Entered before a rollback: the points are taken, nothing is entered. */
        SEEN;

        /** What the command says of it: a sentence's part with the number of lines. */
        public String key() {
            return "taczspray.unlock.deposit.skip." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Who a score holder is, as the caller resolved it. */
    public sealed interface Who permits Player, Unknown {
    }

    public record Player(UUID id) implements Who {
    }

    public record Unknown(Skip why) implements Who {
    }

    /**
     * @param records the changed records, to commit
     * @param take    points to take from each holder's score
     * @param entered credits entered, by player
     * @param seen    points taken without entering, by player (logged one by one)
     * @param skipped holders skipped, by reason (those with a score above 0)
     */
    public record Plan(Map<UUID, UnlockRecord> records, Map<String, Integer> take, Map<UUID, Long> entered,
                       Map<UUID, Long> seen, Map<Skip, Integer> skipped) {
        public long credits() {
            return entered.values().stream().mapToLong(Long::longValue).sum();
        }

        /** The lines whose points were left where they are, by reason, in the reasons' order; none with no line. */
        public Map<Skip, Integer> leftAlone() {
            Map<Skip, Integer> out = new java.util.EnumMap<>(Skip.class);
            skipped.forEach((why, lines) -> {
                if (why != Skip.SEEN && lines > 0) {
                    out.put(why, lines);
                }
            });
            return out;
        }
    }

    /**
     * @param resolve  who a holder is (holders starting with {@code #} are never asked)
     * @param record   a player's record now, or empty when it cannot be changed
     * @param minimum  points a player needs at least, all their lines together
     * @param most     credits one player gets from one deposit at most
     */
    public static Plan plan(List<Row> rows, String source, long batch, Rate rate, int minimum, long most,
                            Function<String, Who> resolve, Function<UUID, Optional<UnlockRecord>> record) {
        if (!UnlockRecord.SOURCE.matcher(source).matches()) {
            throw new IllegalArgumentException("not a deposit source: " + UnlockRecord.quote(source));
        }
        Map<UUID, List<Row>> byPlayer = new LinkedHashMap<>();
        Map<Skip, Integer> skipped = new LinkedHashMap<>();
        for (Row row : rows) {
            if (row.score() <= 0 || row.holder().startsWith("#")) {
                continue;
            }
            Who who = resolve.apply(row.holder());
            if (who instanceof Player p) {
                byPlayer.computeIfAbsent(p.id(), x -> new ArrayList<>()).add(row);
            } else {
                skipped.merge(((Unknown) who).why(), 1, Integer::sum);
            }
        }
        Map<UUID, UnlockRecord> records = new LinkedHashMap<>();
        Map<String, Integer> take = new LinkedHashMap<>();
        Map<UUID, Long> entered = new LinkedHashMap<>();
        Map<UUID, Long> seen = new LinkedHashMap<>();
        byPlayer.forEach((id, lines) -> {
            Optional<UnlockRecord> now = record.apply(id);
            if (now.isEmpty()) {
                skipped.merge(Skip.UNAVAILABLE, lines.size(), Integer::sum);
                return;
            }
            UnlockRecord r = now.get();
            long points = lines.stream().mapToLong(Row::score).sum();
            Long last = r.batches().get(source);
            boolean wasSeen = last != null && batch <= last;
            long room = wasSeen ? most : Math.min(most, UnlockRecord.MOST - r.balance(Wallet.CREDITS));
            long units = Math.min(points / rate.points(), Math.max(0, room) / rate.credits());
            if (!wasSeen && (points < minimum || units == 0)) {
                skipped.merge(Skip.TOO_LITTLE, lines.size(), Integer::sum);
                return;
            }
            if (!wasSeen && last == null && r.batches().size() >= UnlockRecord.MAX_KEYS) {
                skipped.merge(Skip.FULL, lines.size(), Integer::sum);
                return;
            }
            long used = units * rate.points();
            if (used == 0) {
                return;
            }
            if (wasSeen) {
                seen.put(id, used);
                skipped.merge(Skip.SEEN, lines.size(), Integer::sum);
            } else {
                long credits = units * rate.credits();
                Wallet.Deposit d = Wallet.deposit(r, source, batch, credits);
                records.put(id, ((Wallet.Entered) d).record());
                entered.put(id, credits);
            }
            for (Row line : lines) {
                int here = (int) Math.min(line.score(), used);
                if (here > 0) {
                    take.merge(line.holder(), here, Integer::sum);
                    used -= here;
                }
            }
        });
        return new Plan(records, take, entered, seen, skipped);
    }

    /** The number to give, once the counter (when there is one) is read; null when the deposit must be refused. */
    @Nullable
    public static Long nextBatch(@Nullable Integer counter, boolean depositedBefore) {
        if (counter == null) {
            return depositedBefore ? null : 1L;
        }
        return counter < 0 ? null : (long) counter + 1;
    }
}
