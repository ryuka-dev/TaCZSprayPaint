package io.github.ryukadev.taczspray;

import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** The server's scoreboard as unlock mode uses it. Server thread only. */
public final class WorldScores implements Scores {
    private final Scoreboard board;

    public WorldScores(Scoreboard board) {
        this.board = board;
    }

    @Override
    public Kind kind(String objective) {
        Objective o = board.getObjective(objective);
        if (o == null) {
            return Kind.MISSING;
        }
        if (o.getCriteria().isReadOnly()) {
            return Kind.READ_ONLY;
        }
        return o.getCriteria() == ObjectiveCriteria.TRIGGER ? Kind.TRIGGER : Kind.WRITABLE;
    }

    @Override
    public void create(String objective, String titleKey) {
        if (board.getObjective(objective) == null) {
            board.addObjective(objective, ObjectiveCriteria.DUMMY, Component.translatable(titleKey),
                    ObjectiveCriteria.RenderType.INTEGER, false, null);
        }
    }

    @Override
    public List<DepositBatch.Row> rows(String objective) {
        Objective o = board.getObjective(objective);
        List<DepositBatch.Row> rows = new ArrayList<>();
        if (o != null) {
            for (PlayerScoreEntry e : board.listPlayerScores(o)) {
                rows.add(new DepositBatch.Row(e.owner(), e.value()));
            }
        }
        return rows;
    }

    @Nullable
    @Override
    public Integer get(String holder, String objective) {
        Objective o = board.getObjective(objective);
        ReadOnlyScoreInfo info = o == null ? null : board.getPlayerScoreInfo(ScoreHolder.forNameOnly(holder), o);
        return info == null ? null : info.value();
    }

    @Override
    public void set(String holder, String objective, int value) {
        Objective o = board.getObjective(objective);
        if (o != null) {
            board.getOrCreatePlayerScore(ScoreHolder.forNameOnly(holder), o).set(value);
        }
    }

    @Override
    public void reset(String holder, String objective) {
        Objective o = board.getObjective(objective);
        if (o != null) {
            board.resetSinglePlayerScore(ScoreHolder.forNameOnly(holder), o);
        }
    }
}
