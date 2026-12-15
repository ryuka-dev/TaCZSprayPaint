package io.github.ryukadev.taczspray.drawlog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.helpers.NOPLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawLogWriterTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    @TempDir
    Path tmp;

    private DrawLogWriter writer(Path dir, TestClock clock, Cleanup.Limits limits) {
        return new DrawLogWriter(dir, clock, NOPLogger.NOP_LOGGER, () -> limits);
    }

    /** Every row in the folder, oldest file first. */
    static List<Row> rows(Path dir) throws IOException {
        List<Row> out = new ArrayList<>();
        for (DrawLogFormat.LogFile f : LogFiles.list(dir)) {
            List<String> lines = Files.readAllLines(dir.resolve(f.name()), StandardCharsets.UTF_8);
            List<String> columns = DrawLogFormat.columns(lines.get(0), lines.get(1));
            for (String l : lines.subList(2, lines.size())) {
                Row r = DrawLogFormat.parse(columns, l);
                if (r != null && r.kind() != null) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    private static List<String> kinds(List<Row> rows) {
        return rows.stream().map(r -> r.get(DrawLogFormat.KIND)).toList();
    }

    private static Row draw() {
        return Row.of(Kind.DRAW).player(A, "a").set(DrawLogFormat.LOOK, "amethyst");
    }

    @Test
    void runsAreNumberedOnAndOneStoppedRunIsNotACrash() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.write(List.of(draw(), draw(), draw()));
        w.write(draw());
        w.stop();
        DrawLogWriter again = writer(dir, clock, Cleanup.Limits.NONE);
        again.start(Row.of(Kind.START));
        again.stop();
        List<Row> rows = rows(dir);
        assertEquals(List.of("start", "draw", "draw", "draw", "draw", "stop", "start", "stop"), kinds(rows));
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(i + 1, rows.get(i).seq());
        }
        // the three of one payment share the first one's number; the run is its start's
        assertEquals(List.of("2", "2", "2", "5"), rows.subList(1, 5).stream().map(r -> r.get(DrawLogFormat.REF)).toList());
        assertEquals(1, rows.get(3).number(DrawLogFormat.RUN, -1));
        assertEquals(7, rows.get(7).number(DrawLogFormat.RUN, -1));
        assertEquals("2026-12-15T18:00:00+08:00", rows.get(0).get(DrawLogFormat.TIME));
        assertTrue(Files.readString(dir.resolve("draws-2026-12-15.tsv")).startsWith(DrawLogFormat.HEADER + "\n"));
    }

    @Test
    void aRunThatWasKilledIsSaidToHaveCrashed() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.write(draw());
        // killed: no stop, and half a line written
        Files.writeString(dir.resolve("draws-2026-12-15.tsv"), "2026-12-15T18:00:00+08:00\t3\t1\tdr",
                java.nio.file.StandardOpenOption.APPEND);
        DrawLogWriter again = writer(dir, clock, Cleanup.Limits.NONE);
        again.start(Row.of(Kind.START));
        again.write(draw());
        List<Row> rows = rows(dir);
        assertEquals(List.of("start", "draw", "crash", "start", "draw"), kinds(rows));
        assertEquals("after 2", rows.get(2).get(DrawLogFormat.NOTE));
        // the cut line's number is used again, its row is not in the log
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), rows.stream().map(Row::seq).toList());
    }

    @Test
    void aLogThatCannotBeWrittenLosesRowsAndSaysSoWhenItCanAgain() throws IOException {
        Path blocker = tmp.resolve("world");
        Files.writeString(blocker, "a file where the folder should be");
        Path dir = blocker.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        assertTrue(w.failing());
        w.write(draw());
        clock.seconds(1);
        w.write(draw());
        assertEquals(3, w.lastSeq());
        Files.delete(blocker);
        // not tried again at once
        w.write(draw());
        assertFalse(Files.exists(dir));
        clock.seconds(6);
        w.write(draw());
        assertFalse(w.failing());
        w.stop();
        List<Row> rows = rows(dir);
        assertEquals(List.of("gap", "draw", "stop"), kinds(rows));
        assertEquals("missing 1-4", rows.get(0).get(DrawLogFormat.NOTE));
        assertEquals(List.of(5L, 6L, 7L), rows.stream().map(Row::seq).toList());
        assertEquals(4, DrawLogJudge.missingIn(rows.get(0).get(DrawLogFormat.NOTE)));
    }

    @Test
    void theStopIsTriedAtOnce() throws IOException {
        Path blocker = tmp.resolve("world");
        Files.writeString(blocker, "x");
        Path dir = blocker.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        Files.delete(blocker);
        w.stop();
        assertEquals(List.of("gap", "stop"), kinds(rows(dir)));
    }

    @Test
    void aNewDayHasItsOwnFileAndOldDaysGo() throws IOException {
        Path dir = tmp.resolve("drawlog");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("draws-2026-06-01.tsv"), "old");
        Files.writeString(dir.resolve("draws-2026-06-01.tsv.bak"), "not ours");
        Files.writeString(dir.resolve("notes.txt"), "not ours");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, new Cleanup.Limits(180, 0));
        w.start(Row.of(Kind.START));
        // the newest file before this run is that old one: the clock may be wrong, nothing goes this run
        assertTrue(Files.exists(dir.resolve("draws-2026-06-01.tsv")));
        clock.seconds(24 * 3600);
        w.write(draw());
        w.stop();
        assertTrue(Files.exists(dir.resolve("draws-2026-06-01.tsv")));
        // the next run starts from the files this one wrote: the old one goes then
        writer(dir, clock, new Cleanup.Limits(180, 0)).start(Row.of(Kind.START));
        assertFalse(Files.exists(dir.resolve("draws-2026-06-01.tsv")));
        assertTrue(Files.exists(dir.resolve("draws-2026-06-01.tsv.bak")));
        assertTrue(Files.exists(dir.resolve("notes.txt")));
        assertEquals(List.of("start"), kinds(rowsOf(dir.resolve("draws-2026-12-15.tsv"))));
        // the next run went on in the file with the newest row
        assertEquals(List.of("draw", "stop", "start"), kinds(rowsOf(dir.resolve("draws-2026-12-16.tsv"))));
    }

    @Test
    void aFileWithOtherColumnsIsNotWrittenInto() throws IOException {
        Path dir = tmp.resolve("drawlog");
        Files.createDirectories(dir);
        String older = DrawLogFormat.HEADER + "\nseq\tkind\n5\tstop\n";
        Files.writeString(dir.resolve("draws-2026-12-15.tsv"), older);
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.stop();
        assertEquals(older, Files.readString(dir.resolve("draws-2026-12-15.tsv")));
        List<Row> mine = rowsOf(dir.resolve("draws-2026-12-15-2.tsv"));
        assertEquals(List.of("start", "stop"), kinds(mine));
        // carried on from the other file's numbers, and it had stopped
        assertEquals(6, mine.get(0).seq());
    }

    @Test
    void tooMuchTogetherDeletesTheOldestButNeverTheOneBeingWritten() throws IOException {
        Path dir = tmp.resolve("drawlog");
        Files.createDirectories(dir);
        Files.write(dir.resolve("draws-2026-12-10.tsv"), new byte[600]);
        Files.write(dir.resolve("draws-2026-12-12.tsv"), new byte[600]);
        Files.write(dir.resolve("draws-2026-12-14.tsv"), new byte[600]);
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, new Cleanup.Limits(0, 1200));
        w.start(Row.of(Kind.START));
        assertFalse(Files.exists(dir.resolve("draws-2026-12-10.tsv")));
        assertFalse(Files.exists(dir.resolve("draws-2026-12-12.tsv")));
        assertTrue(Files.exists(dir.resolve("draws-2026-12-14.tsv")));
        assertTrue(Files.exists(dir.resolve("draws-2026-12-15.tsv")));
    }

    @Test
    void cleanupPlansByDateThenSize() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        DrawLogFormat.LogFile open = new DrawLogFormat.LogFile(today, 1);
        List<Cleanup.Found> found = List.of(
                new Cleanup.Found(new DrawLogFormat.LogFile(today.minusDays(180), 1), 10),
                new Cleanup.Found(new DrawLogFormat.LogFile(today.minusDays(179), 1), 10),
                new Cleanup.Found(new DrawLogFormat.LogFile(today.minusDays(1), 1), 10),
                new Cleanup.Found(open, 1000));
        List<Cleanup.Delete> plan = Cleanup.plan(found, today, new Cleanup.Limits(180, 0), open);
        assertEquals(List.of(today.minusDays(180)), plan.stream().map(d -> d.file().date()).toList());
        assertTrue(plan.get(0).old());
        // over the size even with every other file gone: the open one stays
        plan = Cleanup.plan(found, today, new Cleanup.Limits(0, 100), open);
        assertEquals(3, plan.size());
        assertFalse(plan.stream().anyMatch(d -> d.file().equals(open)));
        assertEquals(List.of(), Cleanup.plan(found, today, Cleanup.Limits.NONE, open));
    }

    private static List<Row> rowsOf(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<String> columns = DrawLogFormat.columns(lines.get(0), lines.get(1));
        List<Row> out = new ArrayList<>();
        for (String l : lines.subList(2, lines.size())) {
            Row r = DrawLogFormat.parse(columns, l);
            if (r != null && r.kind() != null) {
                out.add(r);
            }
        }
        return out;
    }

    @Test
    void aNewestFileWithOnlyItsHeaderDoesNotHideACrash() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.write(draw());
        // killed; then a day later the next file got its header and nothing more (the disk filled)
        Files.writeString(dir.resolve("draws-2026-12-16.tsv"), DrawLogFormat.header(DrawLogFormat.COLUMNS));
        clock.seconds(2 * 24 * 3600);
        DrawLogWriter again = writer(dir, clock, Cleanup.Limits.NONE);
        again.start(Row.of(Kind.START));
        List<Row> mine = rowsOf(dir.resolve("draws-2026-12-17.tsv"));
        assertEquals(List.of("crash", "start"), kinds(mine));
        assertEquals(3, mine.get(0).seq());
    }

    @Test
    void aFileAnotherProgramHoldsIsLeftForTheNextOne() throws IOException {
        Path dir = tmp.resolve("drawlog");
        // a folder where the file would be: opening it to write fails, as a file a spreadsheet keeps locked does
        Files.createDirectories(dir.resolve("draws-2026-12-15.tsv"));
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        assertFalse(w.failing());
        w.stop();
        assertEquals(List.of("start", "stop"), kinds(rowsOf(dir.resolve("draws-2026-12-15-2.tsv"))));
    }

    @Test
    void everyFileHoldsRowsNewerThanTheFilesBeforeIt() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        clock.seconds(24 * 3600);
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.write(draw());
        // the clock goes back across midnight, then comes back
        clock.now = clock.now.minusSeconds(24 * 3600);
        w.write(draw());
        clock.now = clock.now.plusSeconds(24 * 3600);
        w.write(draw());
        w.stop();
        assertEquals(List.of("start", "draw"), kinds(rowsOf(dir.resolve("draws-2026-12-16.tsv"))));
        assertEquals(List.of("draw"), kinds(rowsOf(dir.resolve("draws-2026-12-15.tsv"))));
        // not after the rows of before the clock went back
        assertEquals(List.of("draw", "stop"), kinds(rowsOf(dir.resolve("draws-2026-12-16-2.tsv"))));
        // a restart the same day goes on in the file with the newest row
        DrawLogWriter again = writer(dir, clock, Cleanup.Limits.NONE);
        again.start(Row.of(Kind.START));
        again.stop();
        assertEquals(List.of("draw", "stop", "start", "stop"), kinds(rowsOf(dir.resolve("draws-2026-12-16-2.tsv"))));
    }

    @Test
    void aFileOfAFutureDayMakesOneNewFileNotOneEachRestart() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        // the clock ran a year ahead for one run
        clock.now = clock.now.plusSeconds(365L * 24 * 3600);
        DrawLogWriter ahead = writer(dir, clock, Cleanup.Limits.NONE);
        ahead.start(Row.of(Kind.START));
        ahead.stop();
        clock.now = clock.now.minusSeconds(365L * 24 * 3600);
        for (int i = 0; i < 3; i++) {
            DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
            w.start(Row.of(Kind.START));
            w.stop();
        }
        assertEquals(List.of("draws-2026-12-15.tsv", "draws-2027-12-15.tsv"),
                LogFiles.list(dir).stream().map(DrawLogFormat.LogFile::name).toList());
        assertEquals(6, rowsOf(dir.resolve("draws-2026-12-15.tsv")).size());
    }

    @Test
    void aClockRunFarAheadDeletesNothingThisRunEvenAtTheDayChange() throws IOException {
        Path dir = tmp.resolve("drawlog");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("draws-2026-12-10.tsv"), "x");
        Files.writeString(dir.resolve("draws-2026-12-14.tsv"), "x");
        TestClock clock = new TestClock();
        clock.now = clock.now.plusSeconds(3L * 365 * 24 * 3600);
        DrawLogWriter w = writer(dir, clock, new Cleanup.Limits(180, 0));
        w.start(Row.of(Kind.START));
        clock.seconds(24 * 3600);
        w.write(draw());
        w.stop();
        assertTrue(Files.exists(dir.resolve("draws-2026-12-10.tsv")));
        assertTrue(Files.exists(dir.resolve("draws-2026-12-14.tsv")));
    }

    @Test
    void rowsHeldInAFlushThatFailsAreAllCountedMissing() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.hold();
        w.write(draw());
        w.write(draw());
        w.write(draw());
        w.failNextFlush();
        w.release();
        assertTrue(w.failing());
        clock.seconds(6);
        w.write(draw());
        w.stop();
        List<Row> rows = rows(dir);
        assertEquals(List.of("start", "gap", "draw", "stop"), kinds(rows));
        assertEquals("missing 2-4", rows.get(1).get(DrawLogFormat.NOTE));
    }

    @Test
    void heldRowsGoOutTogether() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogWriter w = writer(dir, clock, Cleanup.Limits.NONE);
        w.start(Row.of(Kind.START));
        w.hold();
        w.write(draw());
        w.write(draw());
        assertEquals(List.of("start"), kinds(rows(dir)));
        w.release();
        assertEquals(List.of("start", "draw", "draw"), kinds(rows(dir)));
        w.stop();
    }
}
