package io.github.ryukadev.taczspray.drawlog;

import io.github.ryukadev.taczspray.drawlog.DrawLogJudge.Status;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The judge on crashes and saves: players' own files and records on a dedicated server, a host's full saves, gaps,
 * mismatched and dropped records.
 */
class DrawLogJudgeTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000ff");

    /** A log being made, numbered as the writer numbers it, each result row told its needs as the session does. */
    private static final class Log {
        final List<Row> rows = new ArrayList<>();
        long seq;
        UUID host;

        /** As written, its needs as it says. */
        Row raw(Row r) {
            r.set(DrawLogFormat.SEQ, ++seq);
            rows.add(r);
            return r;
        }

        Row add(Row r) {
            r.set(DrawLogFormat.SEQ, ++seq);
            Kind k = r.kind();
            if (k != null && k.result() && !r.has(DrawLogFormat.NEEDS)) {
                Needs n = Needs.of(r, r.uuid() != null && r.uuid().equals(host));
                r.set(DrawLogFormat.NEEDS, n.format());
            }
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

        /** A full save that began after the rows so far (and finished, unless killed first). */
        long saving() {
            long upto = seq;
            add(Row.of(Kind.SAVING).set(DrawLogFormat.NOTE, "upto=" + upto));
            return upto;
        }

        void save(long upto) {
            add(Row.of(Kind.SAVE).set(DrawLogFormat.NOTE, "upto=" + upto));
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

    // --- dedicated servers: the players' own files and records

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
    void s3ACrashThatThrowsStillSavesOnTheWayDown() {
        Log log = new Log();
        log.start();
        long draw = log.spray(A);
        log.saving();
        log.saved(A, "inv");
        log.save(log.seq);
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
        // no state of its own for half: the can was taken, the record went back; the row says rolled back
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
        log.save(log.saving());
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
    void aDepositSummaryNeedsAFullSave() {
        Log log = new Log();
        log.start();
        long dep = log.add(DrawRows.deposit("kills", 3, 2, 50, "Server")).seq();
        log.save(log.saving());
        long late = log.add(DrawRows.deposit("kills", 4, 2, 50, "Server")).seq();
        log.start();
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.OK, s.get(dep));
        assertEquals(Status.VOID, s.get(late));
    }

    @Test
    void aRowThatDoesNotSayWhatItNeedsCannotBeTold() {
        Log log = new Log();
        log.start();
        long none = log.raw(Row.of(Kind.DRAW).player(A, "a")).seq();
        long later = log.raw(Row.of(Kind.DRAW).player(A, "a").set(DrawLogFormat.NEEDS, "inv+moon")).seq();
        long ok = log.raw(Row.of(Kind.DRAW).player(A, "a").set(DrawLogFormat.NEEDS, "inv")).seq();
        log.saved(A, "inv");
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.UNCHECKED, s.get(none));
        assertEquals(Status.UNCHECKED, s.get(later));
        assertEquals(Status.OK, s.get(ok));
    }

    // --- a single-player or LAN host: only a full save that took the row in

    @Test
    void aHostsRowIsSavedByTheFullSaveThatTookItIn() {
        Log log = new Log();
        log.host = HOST;
        log.start();
        long draw = log.can(HOST, false);
        long upto = log.saving();
        log.saved(HOST, "inv");
        log.saved(HOST, "rec");
        log.save(upto);
        log.start();
        assertEquals(Status.OK, log.judge(true).get(draw));
    }

    @Test
    void theHostsOwnFileIsNotWhatTheHostIsLoadedFrom() {
        Log log = new Log();
        log.host = HOST;
        log.start();
        long draw = log.spray(HOST);
        log.saved(HOST, "inv");
        log.start();
        assertEquals(Status.VOID, log.judge(true).get(draw));
    }

    @Test
    void aRowWrittenDuringOrAfterTheSaveIsNotInIt() {
        // a template the owner set up runs at the end of the saving tick, or the host draws in the pause menu
        Log log = new Log();
        log.host = HOST;
        log.start();
        long upto = log.saving();
        long during = log.credits(HOST);
        log.saved(HOST, "rec");
        log.save(upto);
        log.start();
        assertEquals(Status.VOID, log.judge(true).get(during));
    }

    @Test
    void killedWhileASaveWasGoingOnOrPausedCannotBeTold() {
        // pausing saves at once and then no tick ends until the game goes on: the save row never came
        Log log = new Log();
        log.host = HOST;
        log.start();
        long before = log.spray(HOST);
        long rec = log.credits(HOST);
        log.saving();
        log.saved(HOST, "rec");
        long whilePaused = log.spray(HOST);
        log.start();
        Map<Long, Status> s = log.judge(true);
        assertEquals(Status.UNCHECKED, s.get(before));
        assertEquals(Status.UNCHECKED, s.get(rec));
        assertEquals(Status.VOID, s.get(whilePaused));
    }

    @Test
    void aRecordNotWrittenInTheSaveGoesBackEvenIfLevelDatMayHaveBeen() {
        Log log = new Log();
        log.host = HOST;
        log.start();
        long rec = log.credits(HOST);
        log.saving();
        log.start();
        assertEquals(Status.VOID, log.judge(true).get(rec));
    }

    @Test
    void theStopConfirmsNothingWithoutTheSaveOnTheWayDown() {
        Log log = new Log();
        log.host = HOST;
        log.start();
        long draw = log.spray(HOST);
        long upto = log.saving();
        log.stop();
        assertEquals(Status.UNCHECKED, log.judge(false).get(draw));
        log.rows.remove(log.rows.size() - 1);
        log.seq--;
        // the overworld closed after its last save returned
        log.save(upto);
        log.stop();
        assertEquals(Status.OK, log.judge(false).get(draw));
    }

    // --- needs

    @Test
    void whatEachRowNeeds() {
        Row strip = Row.of(Kind.STRIP).player(A, "a").set(DrawLogFormat.MODE, DrawRows.SPRAY)
                .set(DrawLogFormat.PAY, Payment.REMOVER.code());
        assertEquals("inv", Needs.of(strip, false).format());
        assertEquals("world", Needs.of(strip, true).format());
        Row exchange = Row.of(Kind.EXCHANGE).player(A, "a").set(DrawLogFormat.MODE, DrawRows.UNLOCK);
        assertEquals("rec", Needs.of(exchange, false).format());
        assertEquals("rec+world", Needs.of(exchange, true).format());
        Row can = Row.of(Kind.DRAW).player(A, "a").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                .set(DrawLogFormat.PAY, Payment.SERIES_CASE.code());
        assertEquals("inv+rec", Needs.of(can, false).format());
        assertEquals("rec+world", Needs.of(can, true).format());
        Row machine = Row.of(Kind.DRAW).player(A, "a").set(DrawLogFormat.MODE, DrawRows.SPRAY)
                .set(DrawLogFormat.BY, DrawRows.MACHINE).machine(true);
        assertEquals("world", Needs.of(machine, false).format());
        // the text says nothing: an admin named machine is an admin
        Row named = Row.of(Kind.BALANCE).player(A, "a").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                .set(DrawLogFormat.BY, DrawRows.MACHINE);
        assertEquals("rec", Needs.of(named, false).format());
        assertNull(Needs.of(Row.of(Kind.SAVE), false));
        assertEquals(new Needs(true, true, true, true), Needs.parse("inv+rec+world"));
        assertEquals(Needs.UNKNOWN, Needs.parse("inv,rec"));
    }

    @Test
    void manyRowsWaitingForeverCostNoMoreEach() {
        // a player whose record is never written: their rows wait to the end while everyone else's are saved
        Log log = new Log();
        log.start();
        List<Long> never = new ArrayList<>();
        List<Long> saved = new ArrayList<>();
        long started = System.currentTimeMillis();
        for (int i = 0; i < 60_000; i++) {
            never.add(log.credits(A));
            saved.add(log.credits(B));
            log.saved(B, "rec");
            if (i % 20 == 0) {
                log.save(log.saving());
            }
        }
        log.marker(Kind.DROPPED, A);
        log.stop();
        Map<Long, Status> s = log.judge(false);
        long took = System.currentTimeMillis() - started;
        assertEquals(Status.DROPPED, s.get(never.get(0)));
        assertEquals(Status.DROPPED, s.get(never.get(never.size() - 1)));
        assertEquals(Status.OK, s.get(saved.get(saved.size() - 1)));
        // waiting rows are indexed: linear in the rows, not in rows times markers (which would take minutes here)
        org.junit.jupiter.api.Assertions.assertTrue(took < 20_000, "took " + took + " ms");
    }
}
