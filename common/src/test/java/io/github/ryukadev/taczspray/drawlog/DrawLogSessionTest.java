package io.github.ryukadev.taczspray.drawlog;

import io.github.ryukadev.taczspray.drawlog.DrawLogJudge.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.helpers.NOPLogger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawLogSessionTest {
    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000ff");
    private static final UUID GUEST = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    @TempDir
    Path tmp;

    private static Row spray(UUID u) {
        return Row.of(Kind.DRAW).player(u, "p").set(DrawLogFormat.MODE, DrawRows.SPRAY)
                .set(DrawLogFormat.PAY, Payment.CAN.code());
    }

    @Test
    void rowsSayWhatTheyNeedAndASaveSaysWhatItTookIn() throws IOException {
        Path dir = tmp.resolve("drawlog");
        TestClock clock = new TestClock();
        DrawLogSession s = new DrawLogSession(dir, clock, NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        s.start(HOST, "host", DrawRows.SPRAY);
        s.write(spray(HOST));
        s.write(spray(GUEST));
        // a full save: the guest's file, then the world; a row written while it goes on is not in it
        s.saveGoingOn();
        s.playerSaved(GUEST);
        s.saveGoingOn();
        s.write(spray(HOST));
        s.saveDone();
        // nothing to say at the end of a tick without a save, nor for a player with nothing waiting
        s.saveDone();
        s.playerSaved(GUEST);
        s.saveGoingOn();
        s.worldClosed();
        s.stop();
        List<Row> rows = DrawLogWriterTest.rows(dir);
        assertEquals(List.of("start", "draw", "draw", "saving", "saved", "draw", "save", "saving", "save", "stop"),
                rows.stream().map(r -> r.get(DrawLogFormat.KIND)).toList());
        assertEquals("world", rows.get(1).get(DrawLogFormat.NEEDS));
        assertEquals("inv", rows.get(2).get(DrawLogFormat.NEEDS));
        assertEquals("upto=3", rows.get(3).get(DrawLogFormat.NOTE));
        assertEquals("upto=3", rows.get(6).get(DrawLogFormat.NOTE));
        assertEquals("upto=7", rows.get(8).get(DrawLogFormat.NOTE));
        assertFalse(rows.get(0).has(DrawLogFormat.NEEDS));
        Map<Long, Status> st = DrawLogJudge.collect(rows, true, false);
        assertEquals(Status.OK, st.get(2L));
        assertEquals(Status.OK, st.get(3L));
        // in the save on the way down
        assertEquals(Status.OK, st.get(6L));
    }

    @Test
    void theOverworldClosingWithoutASeenSaveTakesEverythingIn() throws IOException {
        Path dir = tmp.resolve("drawlog");
        DrawLogSession s = new DrawLogSession(dir, new TestClock(), NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        s.start(null, null, DrawRows.SPRAY);
        s.write(Row.of(Kind.DEPOSIT));
        s.worldClosed();
        s.stop();
        List<Row> rows = DrawLogWriterTest.rows(dir);
        assertEquals("upto=2", rows.get(2).get(DrawLogFormat.NOTE));
        assertTrue(DrawLogJudge.collect(rows, true, false).get(2L) == Status.OK);
    }

    @Test
    void aSaveLeftBegunByAPauseIsForgottenWhenTheServerStops() throws IOException {
        Path dir = tmp.resolve("drawlog");
        DrawLogSession s = new DrawLogSession(dir, new TestClock(), NOPLogger.NOP_LOGGER, () -> Cleanup.Limits.NONE);
        s.start(HOST, "host", DrawRows.SPRAY);
        s.saveGoingOn();
        // drawn while paused, then saved and quit without the game going on
        s.write(spray(HOST));
        s.stopping();
        s.saveGoingOn();
        s.worldClosed();
        s.stop();
        List<Row> rows = DrawLogWriterTest.rows(dir);
        assertEquals("upto=3", rows.get(rows.size() - 2).get(DrawLogFormat.NOTE));
        assertEquals(Status.OK, DrawLogJudge.collect(rows, true, false).get(3L));
    }

    @Test
    void theCooldownStartsOnlyOnceALookIsQueued() {
        TestClock clock = new TestClock();
        DrawLogSession s = new DrawLogSession(tmp.resolve("x"), clock, NOPLogger.NOP_LOGGER,
                () -> Cleanup.Limits.NONE);
        assertTrue(s.historyAllowed(GUEST));
        assertTrue(s.historyAllowed(GUEST));
        s.historyQueued(GUEST);
        assertFalse(s.historyAllowed(GUEST));
        assertEquals(30, s.historyWait(GUEST));
        clock.seconds(30);
        assertTrue(s.historyAllowed(GUEST));
    }
}
