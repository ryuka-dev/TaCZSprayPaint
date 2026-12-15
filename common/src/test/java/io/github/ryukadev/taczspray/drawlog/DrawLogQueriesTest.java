package io.github.ryukadev.taczspray.drawlog;

import io.github.ryukadev.taczspray.drawlog.DrawLogJudge.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.helpers.NOPLogger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawLogQueriesTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @TempDir
    Path tmp;

    private static Row draw(UUID u, String look, long credits) {
        return Row.of(Kind.DRAW).player(u, u.equals(A) ? "a" : "b").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                .set(DrawLogFormat.PAY, Payment.CREDITS.code()).set(DrawLogFormat.LOOK, look)
                .set(DrawLogFormat.GRADE, 2).set(DrawLogFormat.SLOT, 0).set(DrawLogFormat.CREDITS, credits);
    }

    /** Two runs: the first killed (A's last draw not saved), the second going on. */
    private Path twoRuns(TestClock clock) throws IOException {
        Path dir = tmp.resolve("drawlog");
        DrawLogSession first = new DrawLogSession(dir, clock, NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        first.start(null, null, DrawRows.UNLOCK);
        first.write(draw(A, "a1", -100));
        first.write(draw(B, "b1", -100));
        first.recordWritten(A);
        first.recordWritten(B);
        clock.seconds(60);
        first.write(draw(A, "a2", -100));
        // killed
        clock.seconds(60);
        return dir;
    }

    private static void drain(DrawLogQueries q, TestClock clock) {
        for (int i = 0; i < 10_000 && q.waiting() > 0; i++) {
            q.tick(1_000_000);
            clock.nanos += 50_000_000;
        }
        assertEquals(0, q.waiting());
    }

    @Test
    void aPlayersRowsComeNewestFirstWithWhetherTheyStayed() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogSession now = new DrawLogSession(dir, clock, NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        now.start(null, null, DrawRows.UNLOCK);
        now.write(draw(A, "a3", -100));
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        assertTrue(now.queries().rows(A, 10, null, true, got::add));
        drain(now.queries(), clock);
        DrawLogQueries.RowsResult r = got.get(0);
        assertNull(r.error());
        assertTrue(r.complete());
        assertEquals(List.of("a3", "a2", "a1"), r.rows().stream().map(f -> f.row().get(DrawLogFormat.LOOK)).toList());
        assertEquals(List.of(Status.PENDING, Status.VOID, Status.OK),
                r.rows().stream().map(DrawLogQueries.Found::status).toList());
    }

    @Test
    void recentIsAnyonesAndStopsAtAsManyAsAsked() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        q.rows(null, 2, null, true, got::add);
        drain(q, clock);
        assertEquals(List.of("a2", "b1"), got.get(0).rows().stream().map(f -> f.row().get(DrawLogFormat.LOOK))
                .toList());
        // not running: what the last run had not saved cannot be told
        assertEquals(Status.UNCHECKED, got.get(0).rows().get(0).status());
    }

    @Test
    void sinceLeavesOutOlderRows() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        q.rows(A, 10, clock.now().minusSeconds(90), false, got::add);
        drain(q, clock);
        assertEquals(List.of("a2"), got.get(0).rows().stream().map(f -> f.row().get(DrawLogFormat.LOOK)).toList());
    }

    @Test
    void manyRowsAreReadInPiecesUnderTheBudget() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogSession s = new DrawLogSession(dir, clock, NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        s.start(null, null, DrawRows.UNLOCK);
        for (int i = 0; i < 3000; i++) {
            s.write(draw(i % 3 == 0 ? A : B, "l" + i, -10));
        }
        // a line cut short at the end is not read
        Files.writeString(dir.resolve("draws-2026-12-15.tsv"), "2026-12-15T18:00:00+08:00\t9999\t1\tdraw\t" + A,
                StandardOpenOption.APPEND);
        assertTrue(Files.size(dir.resolve("draws-2026-12-15.tsv")) > 5 * DrawLogQueries.CHUNK);
        // each read of the clock costs a millisecond: one piece a tick
        clock.step = 1_000_000;
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        s.queries().rows(A, 2000, null, true, got::add);
        int ticks = 0;
        while (s.queries().waiting() > 0) {
            s.queries().tick(3_000_000);
            ticks++;
        }
        assertTrue(ticks > 5, "ticks " + ticks);
        List<String> looks = got.get(0).rows().stream().map(f -> f.row().get(DrawLogFormat.LOOK)).toList();
        assertEquals(1000, looks.size());
        assertEquals("l2997", looks.get(0));
        assertEquals("l0", looks.get(999));
        assertEquals(0, got.get(0).bad());
    }

    @Test
    void adminsAreAnsweredFirstAndTheQueuesAreBounded() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        List<String> order = new ArrayList<>();
        for (int i = 0; i < DrawLogQueries.MOST_PLAYER_WAITING; i++) {
            assertTrue(q.rows(A, 1, null, false, r -> order.add("player")));
        }
        assertFalse(q.rows(A, 1, null, false, r -> order.add("player")));
        assertTrue(q.rows(A, 1, null, true, r -> order.add("admin")));
        clock.step = 0;
        q.tick(1);
        clock.nanos += 1;
        drain(q, clock);
        assertEquals("admin", order.get(0));
        q.rows(A, 1, null, true, r -> order.add("dropped"));
        q.clear();
        assertEquals(0, q.waiting());
        assertFalse(order.contains("dropped"));
    }

    @Test
    void statsSumWhatStayedApartFromWhatWentBack() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogSession now = new DrawLogSession(dir, clock, NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        now.start(null, null, DrawRows.UNLOCK);
        now.write(Row.of(Kind.REFUND).player(A, "a").set(DrawLogFormat.MODE, DrawRows.UNLOCK)
                .set(DrawLogFormat.PAY, Payment.REFUND.code()).set(DrawLogFormat.PIGMENT, 7));
        now.write(DrawRows.deposit("kills", 1, 3, 90, "Server"));
        List<DrawLogQueries.StatsResult> got = new ArrayList<>();
        now.queries().stats(LocalDate.of(2026, 12, 1), true, got::add);
        drain(now.queries(), clock);
        DrawLogQueries.StatsResult r = got.get(0);
        assertNull(r.error());
        assertNull(r.readUntil());
        // a1, b1 stayed; a2 went back with the killed run
        assertEquals(2L, r.kept().payments.get("credits"));
        assertEquals(200, r.kept().creditsSpent);
        assertEquals(1L, r.back().payments.get("credits"));
        assertEquals(100, r.back().creditsSpent);
        assertEquals(7, r.kept().pigmentRefunded);
        assertEquals(90, r.kept().creditsDeposited);
        assertEquals(2, r.kept().grades[2]);
        assertEquals(1L, r.payments().get(Status.VOID));
        assertEquals(0, r.gaps());
    }

    @Test
    void aFolderWithoutALogAnswersEmpty() {
        TestClock clock = new TestClock();
        DrawLogQueries q = new DrawLogQueries(tmp.resolve("none"), clock, NOPLogger.NOP_LOGGER);
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        q.rows(A, 5, null, true, got::add);
        drain(q, clock);
        assertNotNull(got.get(0));
        assertEquals(List.of(), got.get(0).rows());
    }

    @Test
    void aPlayerIsFoundByTheNameInTheirNewestRow() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        q.rowsByName("A", 10, true, got::add);
        q.rowsByName("nobody", 10, true, got::add);
        drain(q, clock);
        assertEquals(A, got.get(0).who());
        assertEquals(List.of("a2", "a1"), got.get(0).rows().stream().map(f -> f.row().get(DrawLogFormat.LOOK))
                .toList());
        assertNull(got.get(1).who());
        assertEquals(List.of(), got.get(1).rows());
    }

    @Test
    void onlyPaymentsCountAsPayments() {
        Tally t = new Tally();
        t.add(draw(A, "x", -10).set(DrawLogFormat.SEQ, 5).set(DrawLogFormat.REF, 5), 1);
        t.add(draw(A, "y", 0).set(DrawLogFormat.SLOT, 1).set(DrawLogFormat.SEQ, 6).set(DrawLogFormat.REF, 5), 1);
        t.add(Row.of(Kind.REFUND).set(DrawLogFormat.PAY, "refund").set(DrawLogFormat.REF, 5)
                .set(DrawLogFormat.SEQ, 7).set(DrawLogFormat.PIGMENT, 3), 1);
        // one admin change of a balance and an unlock: once
        t.add(Row.of(Kind.BALANCE).set(DrawLogFormat.PAY, "admin").set(DrawLogFormat.SEQ, 8)
                .set(DrawLogFormat.REF, 8).set(DrawLogFormat.CREDITS, 5), 1);
        t.add(Row.of(Kind.UNLOCK).set(DrawLogFormat.PAY, "admin").set(DrawLogFormat.SEQ, 9)
                .set(DrawLogFormat.REF, 8), 1);
        t.add(Row.of(Kind.PICK).set(DrawLogFormat.PAY, "none").set(DrawLogFormat.SLOT, 0).set(DrawLogFormat.SEQ, 10),
                1);
        t.add(Row.of(Kind.GIVE).set(DrawLogFormat.PAY, "admin").set(DrawLogFormat.SEQ, 11)
                .set(DrawLogFormat.REF, 11), 1);
        assertEquals(java.util.Map.of("credits", 1L, "admin", 1L), t.payments);
        assertEquals(3, t.pigmentRefunded);
        assertEquals(5, t.creditsAdded);
    }

    /** Day files with the header and rows given, as the writer would leave them. */
    private static void file(Path dir, String name, List<Row> rows) throws IOException {
        Files.createDirectories(dir);
        StringBuilder b = new StringBuilder(DrawLogFormat.header(DrawLogFormat.COLUMNS));
        rows.forEach(r -> b.append(DrawLogFormat.format(r)));
        Files.writeString(dir.resolve(name), b.toString());
    }

    @Test
    void aPlayersQueryReadingOnWhileAnAdminsOpensManyFilesKeepsItsFile() throws IOException {
        Path dir = tmp.resolve("drawlog");
        long seq = 0;
        for (int day = 9; day <= 15; day++) {
            List<Row> rows = new ArrayList<>();
            for (int i = 0; i < 400; i++) {
                Row r = draw(i == 0 ? A : B, "d" + day + "_" + i, -1).set(DrawLogFormat.SEQ, ++seq)
                        .set(DrawLogFormat.NEEDS, "rec");
                rows.add(r);
            }
            file(dir, "draws-2026-12-" + (day < 10 ? "0" : "") + day + ".tsv", rows);
        }
        TestClock clock = new TestClock();
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        List<DrawLogQueries.RowsResult> mine = new ArrayList<>();
        // the player's own rows are few: their query reads file after file
        q.rows(A, 7, null, false, mine::add);
        clock.step = 400_000;
        q.tick(1_000_000);
        assertTrue(mine.isEmpty());
        List<DrawLogQueries.StatsResult> stats = new ArrayList<>();
        q.stats(LocalDate.of(2026, 12, 1), true, stats::add);
        for (int i = 0; i < 10_000 && q.waiting() > 0; i++) {
            q.tick(1_000_000);
        }
        assertEquals(1, stats.size());
        assertNull(mine.get(0).error());
        assertEquals(7, mine.get(0).rows().size());
        assertEquals("d15_0", mine.get(0).rows().get(0).row().get(DrawLogFormat.LOOK));
    }

    @Test
    void playersGetATurnWhileAdminsKeepAsking() throws IOException {
        TestClock clock = new TestClock();
        Path dir = twoRuns(clock);
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        List<DrawLogQueries.RowsResult> mine = new ArrayList<>();
        q.rows(A, 1, null, false, mine::add);
        clock.step = 200_000;
        for (int i = 0; i < 50 && mine.isEmpty(); i++) {
            q.stats(LocalDate.of(2026, 12, 1), true, r -> { });
            q.tick(1_000_000);
        }
        assertEquals(1, mine.size());
    }

    @Test
    void rowsAreJudgedInTheOrderTheyWereWrittenWhateverTheFilesAreCalled() throws IOException {
        // the clock went back across midnight: rows 3 to 5 went into a file of the day before rows 1 and 2
        Path dir = tmp.resolve("drawlog");
        file(dir, "draws-2026-12-16.tsv", List.of(Row.of(Kind.START).set(DrawLogFormat.SEQ, 1).set(DrawLogFormat.RUN, 1),
                draw(A, "before", -1).set(DrawLogFormat.SEQ, 2).set(DrawLogFormat.NEEDS, "world")));
        file(dir, "draws-2026-12-15.tsv", List.of(draw(A, "after", -1).set(DrawLogFormat.SEQ, 3)
                        .set(DrawLogFormat.NEEDS, "world"),
                Row.of(Kind.SAVING).set(DrawLogFormat.SEQ, 4).set(DrawLogFormat.NOTE, "upto=3"),
                Row.of(Kind.SAVE).set(DrawLogFormat.SEQ, 5).set(DrawLogFormat.NOTE, "upto=3")));
        TestClock clock = new TestClock();
        DrawLogQueries q = new DrawLogQueries(dir, clock, NOPLogger.NOP_LOGGER);
        q.liveRun(1);
        List<DrawLogQueries.RowsResult> got = new ArrayList<>();
        q.rows(A, 10, null, true, got::add);
        drain(q, clock);
        assertEquals(List.of("after", "before"), got.get(0).rows().stream().map(f -> f.row().get(DrawLogFormat.LOOK))
                .toList());
        assertEquals(List.of(Status.OK, Status.OK), got.get(0).rows().stream().map(DrawLogQueries.Found::status)
                .toList());
    }
}
