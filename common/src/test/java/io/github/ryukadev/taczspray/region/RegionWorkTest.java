package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionWorkTest {
    @Test
    void theCheckpointComesEveryStep() {
        int[] calls = {0};
        RegionWork work = new RegionWork(() -> calls[0]++);
        int w = RegionWork.Kind.SOLVE.weight;
        long steps = 10 * RegionWork.STEP / w + 1;
        for (long i = 0; i < steps; i++) {
            work.add(RegionWork.Kind.SOLVE, 1);
        }
        // at least a step apart, and less than a step and a solve
        assertTrue(calls[0] <= 10 && calls[0] >= steps * w / (RegionWork.STEP + w), "checkpoints: " + calls[0]);
        assertEquals(steps, work.count(RegionWork.Kind.SOLVE));
        assertEquals(steps * RegionWork.Kind.SOLVE.weight, work.done());
    }

    @Test
    void pastTheLimitIsRefusedAndNothingOverflows() {
        RegionWork work = new RegionWork(RegionCheckpoint.NONE, 1000);
        work.add(RegionWork.Kind.DECODE, 250);   // 1000 units: at the limit, not past it
        assertThrows(RegionWork.TooMuch.class, () -> work.add(RegionWork.Kind.DECODE, 1));
        RegionWork big = new RegionWork(RegionCheckpoint.NONE);
        assertThrows(RegionWork.TooMuch.class, () -> big.add(RegionWork.Kind.CUBE, Long.MAX_VALUE / 2));
        assertThrows(IllegalArgumentException.class, () -> big.add(RegionWork.Kind.CUBE, -1));
        assertThrows(RegionWork.TooMuch.class, () -> big.expect(RegionWork.Kind.CUBE, Long.MAX_VALUE));
        assertEquals(0, big.done());
        big.expect(RegionWork.Kind.CUBE, RegionLimits.WORK / RegionWork.Kind.CUBE.weight);
        assertThrows(RegionWork.TooMuch.class,
                () -> big.expect(RegionWork.Kind.CUBE, RegionLimits.WORK / RegionWork.Kind.CUBE.weight + 1));
    }

    /** A model file long enough to pass several checkpoints while it is read. */
    private static byte[] longFile() {
        StringBuilder b = new StringBuilder("{\"a\": [ // a comment\n");
        for (int i = 0; i < 200_000; i++) {
            b.append(i).append(", /* and another */ ");
        }
        b.append("1,],}");
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void readingAFileIsCountedAndPausedAndReadTheSame() {
        byte[] file = longFile();
        int[] calls = {0};
        RegionWork work = new RegionWork(() -> calls[0]++);
        JsonElement paused = GunInputs.json(file, "the file", work);
        assertEquals(GunInputs.json(file, "the file"), paused);
        assertTrue(work.count(RegionWork.Kind.PARSE) >= 3L * file.length, "every pass counted");
        // decoding is one piece; the passes after it come in pieces
        long rest = work.done() - (long) file.length * RegionWork.Kind.PARSE.weight;
        assertTrue(calls[0] >= rest / (RegionWork.STEP + (1 << 16) * RegionWork.Kind.PARSE.weight),
                "checkpoints while reading: " + calls[0]);
    }

    @Test
    void whatTheCheckpointThrowsWhileReadingComesOutAsItIs() {
        byte[] file = longFile();
        RegionCheckpoint.Stopped stop = new RegionCheckpoint.Stopped();
        int[] calls = {0};
        // stopped at each checkpoint in turn: in each pass over the text, and in the parser's reading
        for (int at = 1; at <= 5; at++) {
            int stopAt = at;
            calls[0] = 0;
            RegionWork work = new RegionWork(() -> {
                if (++calls[0] == stopAt) {
                    throw stop;
                }
            });
            assertSame(stop, assertThrows(RegionCheckpoint.Stopped.class,
                    () -> GunInputs.json(file, "the file", work)));
        }
        RegionWork small = new RegionWork(RegionCheckpoint.NONE, 3L * file.length * RegionWork.Kind.PARSE.weight);
        // refused by the expectation before it starts; a limit it passes midway is refused as too much, not as JSON
        assertThrows(RegionWork.TooMuch.class, () -> GunInputs.json(file, "the file", small));
        RegionWork midway = new RegionWork(RegionCheckpoint.NONE, 4L * file.length * RegionWork.Kind.PARSE.weight);
        midway.add(RegionWork.Kind.PARSE, file.length);
        RegionWork.TooMuch e = assertThrows(RegionWork.TooMuch.class,
                () -> GunInputs.json(file, "the file", midway));
        assertTrue(e.getMessage().startsWith("more work"), e.getMessage());
    }

    @Test
    void anythingTheCheckpointThrowsWhileReadingComesOutAsItIs() {
        byte[] file = longFile();
        IllegalStateException odd = new IllegalStateException("not a stop");
        RegionWork work = new RegionWork(() -> {
            throw odd;
        });
        assertSame(odd, assertThrows(IllegalStateException.class, () -> GunInputs.json(file, "the file", work)));
    }

    @Test
    void decodedAPieceAtATimeAsInOneGo() {
        java.util.SplittableRandom r = new java.util.SplittableRandom(7);
        String[] bits = {"a", "\u00e9", "\u4e2d", "\ud83d\ude00", "\n"};
        for (int i = 0; i < 200; i++) {
            StringBuilder b = new StringBuilder();
            int n = r.nextInt(1, 70_000);
            while (b.length() < n) {
                b.append(bits[r.nextInt(bits.length)]);
            }
            byte[] bytes = b.toString().getBytes(StandardCharsets.UTF_8);
            if (i % 3 == 1) {
                bytes[r.nextInt(bytes.length)] = (byte) r.nextInt(256);   // now and then broken
            } else if (i % 3 == 2) {
                bytes = java.util.Arrays.copyOf(bytes, bytes.length - 1);   // or cut in a character
            }
            String whole;
            try {
                whole = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            } catch (java.nio.charset.CharacterCodingException e) {
                whole = null;
            }
            String pieces;
            try {
                pieces = GunInputs.utf8(bytes, RegionWork.unpaused());
            } catch (java.nio.charset.CharacterCodingException e) {
                pieces = null;
            }
            assertEquals(whole, pieces);
        }
    }

    @Test
    void theCountedMedianIsTheListsMedian() {
        java.util.SplittableRandom r = new java.util.SplittableRandom(11);
        double[] pool = {-0.0, 0.0, 1.5, 1.5, 2.0, Double.NaN, 1e-300, 3.25};
        for (int i = 0; i < 2000; i++) {
            int m = r.nextInt(1, 9);
            double[] value = new double[m];
            long[] count = new long[m];
            java.util.List<Double> all = new java.util.ArrayList<>();
            for (int k = 0; k < m; k++) {
                value[k] = pool[r.nextInt(pool.length)];
                count[k] = r.nextInt(4);
                for (int c = 0; c < count[k]; c++) {
                    all.add(value[k]);
                }
            }
            if (all.isEmpty()) {
                continue;
            }
            double[] sorted = all.stream().mapToDouble(Double::doubleValue).toArray();
            java.util.Arrays.sort(sorted);
            double want = sorted[sorted.length / 2];
            double got = PaintRegion.median(value, count, sorted.length);
            assertEquals(Double.doubleToRawLongBits(want), Double.doubleToRawLongBits(got));
        }
    }
}
