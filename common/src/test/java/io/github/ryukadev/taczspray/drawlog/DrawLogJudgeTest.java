package io.github.ryukadev.taczspray.drawlog;

import io.github.ryukadev.taczspray.drawlog.DrawLogJudge.Status;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The judge on the cases of the design's review (critique-2 S1 to S13) that do not depend on the two open decisions
 * (a host's rows, and whether rows say what they need): every run here is a dedicated server's, no row says.
 */
class DrawLogJudgeTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    /** A log being made, numbered as the writer numbers it. */
    private static final class Log {
        final List<Row> rows = new ArrayList<>();
        long seq;

        Row add(Row r) {
            r.set(DrawLogFormat.SEQ, ++seq);
            rows.add(r);
            return r;
        }

        long start() {
            return add(Row.of(Kind.START)).seq();
        }

        void stop() {
            add(Row.of(Kind.STOP));
        }

        void crash() {
            add(Row.of(Kind.CRASH));
        }

        void save() {
            add(Row.of(Kind.SAVE));
        }

        void saved(UUID u, String what) {
            add(DrawLogWriter.saved(u, what));
        }

        void marker(Kind k, UUID u) {
            add(Row.of(k).set(DrawLogFormat.UUID, u));
        }

        /** A spray-mode can on a gun (the player's file). */
        long spray(UUID u) {
            return add(Row.of(Kind.DRAW).player(u, "p").set(DrawLogFormat.MODE, DrawRows.SPRAY)
                    .set(DrawLogFormat.PAY, Payment.CAN.code())).seq();
        }

        /** An unlock-mode draw with credits (the record). */
        long credits(UUID u) {
            return add(Row.of(Kind.DRAW).player(u, "p").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                    .set(DrawLogFormat.PAY, Payment.CREDITS.code())).seq();
        }

        /** An unlock-mode can (the record and the player's file). */
        long can(UUID u, boolean free) {
            return add(Row.of(Kind.DRAW).player(u, "p").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                    .set(DrawLogFormat.PAY, Payment.CAN.code()).flag(DrawLogFormat.FREE, free)).seq();
        }

        /** Cans given in unlock mode (only the player's file). */
        long give(UUID u) {
            return add(Row.of(Kind.GIVE).player(u, "p").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                    .set(DrawLogFormat.PAY, Payment.ADMIN.code())).seq();
        }

        Map<Long, Status> judge(boolean live) {
            return DrawLogJudge.collect(rows, true, live);
        }
    }

    @Test
    void s1KilledWhileOnAfterADraw() {
        Log log = new Log();
        log.start();
        long saved = log.spray(A);
        log.saved(A, "inv");
        long lost = log.spray(A);
        log.start();
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.OK, s.get(saved));
        assertEquals(Status.VOID, s.get(lost));
    }

    @Test
    void s2DrewLeftThenKilled() {
        Log log = new Log();
        log.start();
        long draw = log.credits(A);
        log.saved(A, "rec");
        log.crash();
        log.start();
        assertEquals(Status.OK, log.judge(true).get(draw));
    }

    @Test
    void s3ACrashThatThrowsStillStopsAndSaves() {
        Log log = new Log();
        log.start();
        long draw = log.spray(A);
        log.saved(A, "inv");
        log.stop();
        log.start();
        assertEquals(Status.OK, log.judge(true).get(draw));
    }

    @Test
    void s7FileWrittenRecordNotThenKilledGoesBackWhole() {
        Log log = new Log();
        log.start();
        long can = log.can(A, false);
        log.saved(A, "inv");
        log.start();
        // the known limit: the can was taken, the record went back; the row says rolled back
        assertEquals(Status.VOID, log.judge(true).get(can));
    }

    @Test
    void s8ARecordNeverWrittenIsDroppedAtTheStop() {
        Log log = new Log();
        log.start();
        long draw = log.credits(A);
        long other = log.credits(B);
        log.saved(B, "rec");
        log.marker(Kind.DROPPED, A);
        log.stop();
        Map<Long, Status> s = log.judge(false);
        assertEquals(Status.DROPPED, s.get(draw));
        assertEquals(Status.OK, s.get(other));
    }

    @Test
    void aFileNotWrittenByTheStopCannotBeTold() {
        Log log = new Log();
        log.start();
        long draw = log.spray(A);
        log.stop();
        assertEquals(Status.UNCHECKED, log.judge(false).get(draw));
    }

    @Test
    void s10CansGivenNeedOnlyThePlayersFile() {
        Log log = new Log();
        log.start();
        long give = log.give(A);
        log.saved(A, "inv");
        log.start();
        assertEquals(Status.OK, log.judge(true).get(give));
    }

    @Test
    void aFreeCanNeedsOnlyTheRecord() {
        Log log = new Log();
        log.start();
        long free = log.can(A, true);
        long paid = log.can(A, false);
        log.saved(A, "rec");
        log.start();
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.OK, s.get(free));
        assertEquals(Status.VOID, s.get(paid));
    }

    @Test
    void s12AnOfflineRecordNotWrittenBeforeTheKill() {
        Log log = new Log();
        log.start();
        long admin = log.add(Row.of(Kind.BALANCE).player(A, "a").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                .set(DrawLogFormat.PAY, Payment.ADMIN.code())).seq();
        log.save();
        log.start();
        assertEquals(Status.VOID, log.judge(true).get(admin));
    }

    @Test
    void s5AMismatchAfterACrashLeavesTheRecordsRowsUnchecked() {
        Log log = new Log();
        log.start();
        long spray = log.spray(A);
        long draw = log.credits(A);
        long can = log.can(A, false);
        long others = log.credits(B);
        log.crash();
        log.start();
        log.marker(Kind.MISMATCH, A);
        Map<Long, Status> s = log.judge(true);
        // the record kept them, perhaps: cannot be told
        assertEquals(Status.UNCHECKED, s.get(draw));
        assertEquals(Status.UNCHECKED, s.get(can));
        // the inventory went back with the world either way
        assertEquals(Status.VOID, s.get(spray));
        assertEquals(Status.VOID, s.get(others));
    }

    @Test
    void s4ARecordTakenBackWithoutAMismatchStaysVoid() {
        Log log = new Log();
        log.start();
        long draw = log.credits(A);
        log.start();
        // the record was matched (taken back) and written again: no mismatch comes after
        log.saved(A, "rec");
        log.marker(Kind.MISMATCH, A);
        assertEquals(Status.VOID, log.judge(true).get(draw));
    }

    @Test
    void aGapMakesWhatWasWaitingUncheckedInsteadOfVoid() {
        Log log = new Log();
        log.start();
        long before = log.spray(A);
        log.seq = 9;
        log.add(Row.of(Kind.GAP).set(DrawLogFormat.NOTE, "missing 3-9"));
        long after = log.spray(B);
        log.start();
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.UNCHECKED, s.get(before));
        assertEquals(Status.VOID, s.get(after));
        DrawLogJudge j = new DrawLogJudge((row, b, now) -> { }, true);
        log.rows.forEach(j::feed);
        assertEquals(1, j.gaps());
        assertEquals(7, j.missing());
    }

    @Test
    void aNumberSkippedIsAGapWhenEveryRowIsRead() {
        Log log = new Log();
        log.start();
        long before = log.spray(A);
        log.seq += 3;
        log.spray(B);
        log.start();
        List<Status> seen = new ArrayList<>();
        DrawLogJudge j = new DrawLogJudge((row, b, now) -> {
            if (row.seq() == before) {
                seen.add(now);
            }
        }, true);
        log.rows.forEach(j::feed);
        assertEquals(List.of(Status.PENDING, Status.UNCHECKED), seen);
        assertEquals(1, j.gaps());
        assertEquals(3, j.missing());
        // one player's rows only: the numbers between are other rows
        assertEquals(Status.VOID, DrawLogJudge.collect(log.rows, false, true).get(before));
    }

    @Test
    void theRunGoingNowIsPending() {
        Log log = new Log();
        log.start();
        long draw = log.credits(A);
        assertEquals(Status.PENDING, log.judge(true).get(draw));
        assertEquals(Status.UNCHECKED, log.judge(false).get(draw));
    }

    @Test
    void aDepositSummaryNeedsAWorldSave() {
        Log log = new Log();
        log.start();
        long dep = log.add(DrawRows.deposit("kills", 3, 2, 50, "Server")).seq();
        log.save();
        long late = log.add(DrawRows.deposit("kills", 4, 2, 50, "Server")).seq();
        log.start();
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.OK, s.get(dep));
        assertEquals(Status.VOID, s.get(late));
    }

    @Test
    void whatEachRowNeedsWhenItIsNotTheHosts() {
        assertEquals(new DrawLogJudge.Needs(true, false, 0), DrawLogJudge.byKind(Row.of(Kind.STRIP).player(A, "a")
                .set(DrawLogFormat.MODE, DrawRows.SPRAY).set(DrawLogFormat.PAY, Payment.REMOVER.code())));
        assertEquals(new DrawLogJudge.Needs(false, true, 0), DrawLogJudge.byKind(Row.of(Kind.EXCHANGE)
                .player(A, "a").set(DrawLogFormat.MODE, DrawRows.UNLOCK)));
        assertEquals(new DrawLogJudge.Needs(false, false, 1), DrawLogJudge.byKind(Row.of(Kind.DRAW).player(A, "a")
                .set(DrawLogFormat.MODE, DrawRows.SPRAY).set(DrawLogFormat.BY, DrawRows.MACHINE)));
        assertEquals(DrawLogJudge.Needs.NONE, DrawLogJudge.byKind(Row.of(Kind.SAVE)));
    }
}
