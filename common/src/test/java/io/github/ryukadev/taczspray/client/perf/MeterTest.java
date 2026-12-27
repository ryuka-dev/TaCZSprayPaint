package io.github.ryukadev.taczspray.client.perf;

import io.github.ryukadev.taczspray.client.region.AheadGate;
import io.github.ryukadev.taczspray.client.region.RegionService.AheadStats;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeterTest {
    private static final long MS = 1_000_000L;

    @Test
    void partsOfACompositionDoNotCountTwiceTowardsTheFrame() {
        Meter m = new Meter();
        m.add(Meter.Seg.READ, 2 * MS);
        m.add(Meter.Seg.PAINT, 3 * MS);
        m.add(Meter.Seg.COMPOSE, 6 * MS);
        m.add(Meter.Seg.REPAINT, MS);
        m.frame();
        m.frame();
        assertEquals(2, m.frames());
        assertEquals(1, m.busyFrames());
        assertEquals(7 * MS, m.worstFrameNanos());
        assertEquals(1, m.framesOver(5));
        assertEquals(0, m.framesOver(16));
        assertEquals(6 * MS, m.mostNanos(Meter.Seg.COMPOSE));
    }

    @Test
    void theWindowIsTakenApartFromReset() {
        Meter m = new Meter();
        m.add(Meter.Seg.COMPOSE, 4 * MS);
        m.add(Meter.Seg.COMPOSE, 2 * MS);
        m.reset();
        long[] w = new long[3];
        m.takeWindow(w);
        assertEquals(2, w[0]);
        assertEquals(6 * MS, w[1]);
        assertEquals(4 * MS, w[2]);
        m.takeWindow(w);
        assertEquals(0, w[0]);
        assertEquals(0, m.count(Meter.Seg.COMPOSE));
    }

    @Test
    void waitsRememberTheLastReason() {
        Meter m = new Meter();
        m.waited(Meter.Wait.GAP);
        assertEquals(Meter.Wait.GAP, m.lastWait());
        m.served();
        assertNull(m.lastWait());
        assertEquals(1, m.waits(Meter.Wait.GAP));
        assertEquals(1, m.servedCount());
    }

    @Test
    void flagsKeepOnlyKnownNamesWithSignsOrNumbers() {
        String kept = PerfText.flags(List.of("-Xmx4G", "-Xms1024m", "-XX:+UseG1GC", "-XX:-UseFMA",
                "-XX:MaxGCPauseMillis=37", "-XX:HeapDumpPath=C:/Users/someone/dump", "-Dsecret=1",
                "-XX:StartFlightRecording=filename=C:/x.jfr", "-Xlog:gc:file=C:/gc.log", "-XX:+HeapDumpOnOutOfMemoryError",
                "-XX:ActiveProcessorCount=2"));
        assertEquals("-Xmx4G -Xms1024m -XX:+UseG1GC -XX:-UseFMA -XX:MaxGCPauseMillis=37 -XX:ActiveProcessorCount=2",
                kept);
        assertEquals("none", PerfText.flags(List.of("-Dfoo=bar")));
    }

    /** Work there was none of has no line of its own. */
    @Test
    void linesOnlyForWhatThereWas() {
        Meter m = new Meter();
        int none = lines(m).size();
        assertTrue(none <= 9, lines(m).toString());
        m.served();
        assertEquals(none, lines(m).size());
        m.shared();
        m.add(Meter.Seg.PAGE, 1_000_000);
        assertEquals(none + 1, lines(m).size());
        assertTrue(lines(m).stream().anyMatch(l -> l.startsWith("drawn from textures they share: 1 of 1;")),
                lines(m).toString());
    }

    private static List<String> lines(Meter m) {
        return PerfText.lines(m, new SwapLog(8, System::nanoTime), new SwapLog(8, System::nanoTime), "h", "m", "g", "t",
                gun -> 0.5, System.nanoTime());
    }

    @Test
    void swapsAreGradedByTheDrawTime() {
        SwapLogTest.Clocked c = new SwapLogTest.Clocked(8);
        long f = SwapLog.finishKey("a", "a", 0, 0, 0);
        c.frame(0, 0, new SwapLogTest.Stack("tacz:ak47", f));
        // W1, painted 0.2 s after shown with a 0.5 s draw: B
        SwapLogTest.Stack m4 = new SwapLogTest.Stack("tacz:m4a1", f);
        c.frame(10, 1, m4);
        c.frame(400, 1, m4);
        c.drawn(400, "tacz:m4a1", f, false, false);
        c.frame(600, 1, m4);
        c.drawn(600, "tacz:m4a1", f, true, false);
        SwapLog s = c.log;
        String line = PerfText.swapLine(s, gun -> 0.5);
        assertTrue(line.contains("W1 0/1/0"), line);
        assertTrue(PerfText.swapLine(s, gun -> 0.1).contains("W1 0/0/1"));
    }

    @Test
    void othersInTheLogDoNotChangeThePlayersOwnLine() {
        SwapLogTest.Clocked c = new SwapLogTest.Clocked(8);
        long f = SwapLog.finishKey("a", "a", 0, 0, 0);
        c.frame(0, 0, new SwapLogTest.Stack("tacz:ak47", f));
        SwapLogTest.Stack m4 = new SwapLogTest.Stack("tacz:m4a1", f);
        c.frame(10, 1, m4);
        c.frame(400, 1, m4);
        c.drawn(400, "tacz:m4a1", f, true, false);
        String alone = PerfText.swapLine(c.log, gun -> 0.5);
        for (int i = 0; i < 5; i++) {
            c.log.record(SwapLog.Kind.W4, 0, 1, 2, SwapLog.GIVE_UP, "tacz:ak47", SwapLog.Outcome.NEVER_PAINTED);
        }
        // the ring of 8 keeps the player's change, and the W4 beside it are not counted
        assertEquals(alone, PerfText.swapLine(c.log, gun -> 0.5));
    }

    @Test
    void whatIsUnderWayIsOneLine() {
        SwapLogTest.Clocked c = new SwapLogTest.Clocked(8);
        c.log.makings(k -> MakingTest.of(5, 1320, 1, false, 10, 2, 13, 2, 1290, 20));
        long f = SwapLog.finishKey("a", "a", 0, 0, 0);
        c.frame(0, 0, new SwapLogTest.Stack("tacz:ak47", f));
        SwapLogTest.Stack m4 = new SwapLogTest.Stack("tacz:m4a1", f);
        for (int at = 1000; at <= 1320; at += 10) {
            c.frame(at, 1, m4);
            if (at >= 1300) {
                c.drawn(at, "tacz:m4a1", f, at == 1320, false);
            }
        }
        assertEquals("under way: 1 finishes to read, 2 textures to compose, 3 handed over, 4 to upload (5 MB); swaps "
                + "shown: 1, 0 composed before, 1 could be painted at once, of those 1 were not; 1 made to wait, "
                + "0 never painted, 0 put off for memory or a file",
                PerfText.underWay(new PerfText.Queue(1, 2, 3, 4, 5L << 20), c.log));
    }

    @Test
    void whatWasWorkedOutAheadIsToldApart() {
        assertEquals("worked out ahead: nothing", PerfText.ahead(null));
        AheadStats s = new AheadStats(AheadGate.State.TITLE, 70, 0, 12, 40, 18, 1, 2, 1, false, 1, true, 5, 1_500_000,
                12_000_000, 34_567, 0, false, null);
        assertEquals("worked out ahead: working (gate title), 70 guns, 0 to look at, 12 regions to work out; 40 found on "
                + "disk, 18 worked out, 1 refused, 2 given up (1 for good); stopped 5 times, median 1.5 ms, longest "
                + "12.0 ms; work 34567", PerfText.ahead(s));
        AheadStats over = new AheadStats(AheadGate.State.SHUT, 70, 0, 12, 40, 18, 1, 2, 1, true, 0, false, 0, 0, 0, 1, 3,
                false, "nothing can be kept on disk");
        String line = PerfText.ahead(over);
        assertTrue(line.contains("idle (gate shut)") && line.contains(", disk share used up;")
                && line.endsWith("; work 1; 3 rounds; no more in this game: nothing can be kept on disk"), line);
        AheadStats few = new AheadStats(AheadGate.State.SHUT, 70, 0, 12, 40, 18, 1, 2, 1, false, 0, false, 0, 0, 0, 1, 0,
                true, null);
        assertTrue(PerfText.ahead(few).endsWith("; on the title screen only, as this computer has few processors"),
                PerfText.ahead(few));
    }
}
