package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * {@code /taczspray deposit}: checks the objective, numbers the batch, plans it ({@link DepositBatch}), and once the
 * caller has committed the records, takes the scores and moves the counter. The counter lives in this mod's own
 * objective ({@link Mirror#BATCH}, holder = the source's name), out of reach of a {@code reset} of the source; this
 * world's last batch per source is also kept in its own file, only to tell a counter that went missing from one never
 * there.
 */
public final class Deposits {
    /** The longest objective name a counter can be kept under (a scoreboard holder's name). */
    public static final int LONGEST_SOURCE = 40;

    private Deposits() {
    }

    /** Why a deposit did nothing at all. */
    public enum Refusal {
        /** There is no such objective. */
        NO_OBJECTIVE,
        /** The game keeps it (level, health, statistics...). */
        READ_ONLY,
        /** One of this mod's own. */
        OURS,
        /** A name a counter cannot be kept under. */
        BAD_NAME,
        /** This world deposited from it before, and its counter is gone (see {@link Refused#last}). */
        COUNTER_MISSING,
        /** The counter is below 0, at the highest a score can be, or behind the last batch this world gave. */
        COUNTER_BAD
    }

    public sealed interface Outcome permits Refused, Planned {
    }

    /** @param last the last batch this world knows of, for the owner to set the counter back to (-1: unknown) */
    public record Refused(Refusal why, long last) implements Outcome {
    }

    /** A deposit planned: commit {@link DepositBatch.Plan#records()}, then {@link #apply}. */
    public record Planned(DepositBatch.Plan plan, String source, long batch, boolean trigger) implements Outcome {
    }

    /**
     * @param known   this world's last batch from each source (from its own file)
     * @param resolve who a holder is
     * @param record  a player's record when it can be changed
     */
    public static Outcome plan(Scores scores, String source, DepositBatch.Rate rate, int minimum, long most,
                              Map<String, Long> known, Function<String, DepositBatch.Who> resolve,
                              Function<UUID, Optional<UnlockRecord>> record) {
        if (Mirror.ours(source)) {
            return new Refused(Refusal.OURS, -1);
        }
        Scores.Kind kind = scores.kind(source);
        if (kind == Scores.Kind.MISSING) {
            return new Refused(Refusal.NO_OBJECTIVE, -1);
        }
        if (kind == Scores.Kind.READ_ONLY) {
            return new Refused(Refusal.READ_ONLY, -1);
        }
        if (source.length() > LONGEST_SOURCE || !UnlockRecord.SOURCE.matcher(source).matches()) {
            return new Refused(Refusal.BAD_NAME, -1);
        }
        Long last = known.get(source);
        Integer counter = scores.get(source, Mirror.BATCH);
        if (counter != null && last != null && counter < last) {
            // set back by hand, or a scoreboard from elsewhere: every batch from here on would be one seen before
            return new Refused(Refusal.COUNTER_BAD, last);
        }
        Long batch = DepositBatch.nextBatch(counter, last != null);
        if (batch == null) {
            return counter == null ? new Refused(Refusal.COUNTER_MISSING, last == null ? -1 : last)
                    : new Refused(Refusal.COUNTER_BAD, last == null ? -1 : last);
        }
        if (batch > Integer.MAX_VALUE) {
            return new Refused(Refusal.COUNTER_BAD, last == null ? -1 : last);
        }
        DepositBatch.Plan plan = DepositBatch.plan(scores.rows(source), source, batch, rate, minimum, most, resolve,
                record);
        return new Planned(plan, source, batch, kind == Scores.Kind.TRIGGER);
    }

    /** Once the records are committed: the scores used are taken, the counter moves on, the world's file notes it. */
    public static void apply(Scores scores, Planned planned, Map<String, Long> known) {
        planned.plan().take().forEach((holder, points) -> {
            Integer now = scores.get(holder, planned.source());
            if (now != null) {
                scores.set(holder, planned.source(), now - points);
            }
        });
        scores.set(planned.source(), Mirror.BATCH, (int) planned.batch());
        known.put(planned.source(), planned.batch());
    }

    /** The world's file of sources and their last batch: {@code source<TAB>batch} a line; bad lines are left out. */
    public static Map<String, Long> parseKnown(String text) {
        Map<String, Long> known = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] f = line.strip().split("\t", -1);
            if (f.length == 2 && UnlockRecord.SOURCE.matcher(f[0]).matches()) {
                try {
                    long b = Long.parseLong(f[1]);
                    if (b >= 0) {
                        known.put(f[0], b);
                    }
                } catch (NumberFormatException e) {
                    // left out
                }
            }
        }
        return known;
    }

    public static String formatKnown(Map<String, Long> known) {
        StringBuilder out = new StringBuilder();
        known.forEach((s, b) -> out.append(s).append('\t').append(b).append('\n'));
        return out.toString();
    }

    /** Who a holder is: a player on (name as written), a known UUID, a name the index has; else nobody. */
    public static DepositBatch.Who resolve(String holder, Function<String, UUID> online,
                                           Function<UUID, Boolean> hasRecord, NameIndex names) {
        UUID on = online.apply(holder);
        if (on != null) {
            return new DepositBatch.Player(on);
        }
        UUID id = uuid(holder);
        if (id != null) {
            return hasRecord.apply(id) || names.knows(id) ? new DepositBatch.Player(id)
                    : new DepositBatch.Unknown(DepositBatch.Skip.NOT_A_PLAYER);
        }
        UUID named = names.find(holder);
        if (named != null) {
            return new DepositBatch.Player(named);
        }
        return new DepositBatch.Unknown(names.ambiguous(holder) ? DepositBatch.Skip.AMBIGUOUS
                : DepositBatch.Skip.NOT_A_PLAYER);
    }

    @Nullable
    private static UUID uuid(String s) {
        if (s.length() != 36) {
            return null;
        }
        try {
            UUID id = UUID.fromString(s);
            return id.toString().equalsIgnoreCase(s) ? id : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
