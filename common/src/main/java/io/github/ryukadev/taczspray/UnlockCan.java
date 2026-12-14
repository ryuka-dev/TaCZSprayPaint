package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * What a can does in unlock mode, worked out on the player's record: a plain can draws once from the plain pool, a
 * case ten times, a series can from its series, a can of one finish unlocks it (refused when the player has it). No
 * gun is needed: a draw unlocks patterns for the player. The caller keeps the record and takes the can only on
 * {@link UnlockDraw.Done}.
 */
public final class UnlockCan {
    private static final double[] ANY_GRADE = {1, 1, 1, 1, 1};

    private UnlockCan() {
    }

    /** Why a can did nothing (the can is not taken). */
    public enum Refusal {
        /** The series the can is of, or the one plain cans draw from, is not on this server. */
        NO_SERIES,
        /** Nothing to draw from it here. */
        EMPTY,
        /** Duplicates are off and too few new patterns are left. */
        NOTHING_NEW,
        /** A can of one finish, which the player has. */
        HAD,
        /** A can of one finish this server does not have. */
        NO_LOOK,
        /** The player's record holds no more. */
        FULL,
        /** A case of one finish: in unlock mode one can unlocks the finish, so a case would only waste nine. */
        CASE_OF_ONE
    }

    public sealed interface Result permits Done, Refused {
    }

    /** @param pulls what the can gave, in order (one for a can of one finish, always new) */
    public record Done(UnlockRecord record, List<UnlockDraw.Pull> pulls) implements Result {
        public Done {
            pulls = List.copyOf(pulls);
        }
    }

    /** @param subject the series or the finish the refusal is about, or null */
    public record Refused(Refusal why, @Nullable String subject) implements Result {
    }

    /**
     * @param look   the finish a can of one finish gives, or null
     * @param series the series a series can draws from, or null (both null: a plain can)
     * @param rolls  1 for a can, 10 for a case
     */
    public static Result use(UnlockRecord record, @Nullable String look, @Nullable String series, int rolls,
                             FinishTable table, UnlockPools pools, UnlockRules rules, DoubleSupplier random) {
        if (look != null) {
            if (rolls != 1) {
                return new Refused(Refusal.CASE_OF_ONE, look);
            }
            UnlockPool one = UnlockPool.of("look", table, FinishTable.Pool.of(look), p -> { });
            if (!one.has(look)) {
                return new Refused(Refusal.NO_LOOK, look);
            }
            if (record.has(look)) {
                return new Refused(Refusal.HAD, look);
            }
            if (record.unlocked().size() >= UnlockRecord.MAX_UNLOCKED) {
                return new Refused(Refusal.FULL, look);
            }
            // placed as a draw from every finish would be: which patterns are bound to one gun is the whole table's
            UnlockPool every = UnlockPool.of("look", table, new FinishTable.Pool(null, ANY_GRADE), p -> { });
            UnlockRecord r = UnlockDraw.place(record.unlock(look), look, every);
            return new Done(r, List.of(new UnlockDraw.Pull(look, one.gradeOf(look), true, 0, false)));
        }
        UnlockPools.Entry entry = series != null ? pools.series(series) : pools.plain();
        if (entry == null) {
            if (series == null) {
                String missing = pools.missingPlainSeries();
                return missing != null ? new Refused(Refusal.NO_SERIES, missing) : new Refused(Refusal.EMPTY, null);
            }
            return new Refused(pools.empty(UnlockPool.seriesKey(series)) ? Refusal.EMPTY : Refusal.NO_SERIES, series);
        }
        UnlockDraw.Result drawn = UnlockDraw.draw(record, entry.pool(), rules, rolls, UnlockDraw.Payment.ITEM,
                entry.refunds(), random);
        if (drawn instanceof UnlockDraw.Done d) {
            return new Done(d.record(), d.pulls());
        }
        return new Refused(switch (((UnlockDraw.Refused) drawn).why()) {
            case NOTHING_NEW -> Refusal.NOTHING_NEW;
            case FULL -> Refusal.FULL;
            default -> Refusal.EMPTY;
        }, series);
    }
}
