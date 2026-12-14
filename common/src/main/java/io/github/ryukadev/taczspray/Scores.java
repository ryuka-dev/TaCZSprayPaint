package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The world's scoreboard, as unlock mode uses it: deposits read and take scores, the batch counter is kept in it, and
 * the balances are shown in it. Each loader gives one over its own scoreboard; tests give one in memory. Server thread
 * only.
 */
public interface Scores {
    /** What an objective is to a deposit. */
    enum Kind {
        MISSING,
        /** A score commands set (dummy and the like). */
        WRITABLE,
        /** A trigger: writable, and players set their own with {@code /trigger}. */
        TRIGGER,
        /** Kept by the game (level, health, statistics): never taken from. */
        READ_ONLY
    }

    Kind kind(String objective);

    /** Makes a dummy objective, when there is none of that name, titled by a translation key. */
    void create(String objective, String titleKey);

    /** Every holder's score in the objective. */
    List<DepositBatch.Row> rows(String objective);

    @Nullable
    Integer get(String holder, String objective);

    void set(String holder, String objective, int value);

    /** Removes the holder's score in this one objective. */
    void reset(String holder, String objective);
}
