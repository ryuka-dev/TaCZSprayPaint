package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Messages go out a measured amount a tick, each player's in order. */
class OutboxTest {
    private static List<String> tick(Outbox<String, byte[]> outbox) {
        List<String> sent = new ArrayList<>();
        outbox.tick((player, message) -> sent.add(player + ":" + message.length));
        return sent;
    }

    private static List<byte[]> messages(int... sizes) {
        List<byte[]> out = new ArrayList<>();
        for (int size : sizes) {
            out.add(new byte[size]);
        }
        return out;
    }

    @Test
    void smallMessagesGoTogetherUpToTheMeasure() {
        Outbox<String, byte[]> outbox = new Outbox<>(100);
        outbox.put("ann", messages(30, 31, 32, 33, 34), m -> m.length);
        assertEquals(List.of("ann:30", "ann:31", "ann:32", "ann:33"), tick(outbox));
        // 126 went in a tick of 100: the next tick has 74 left to give
        assertEquals(List.of("ann:34"), tick(outbox));
        assertEquals(List.of(), tick(outbox));
        assertEquals(0, outbox.waiting("ann"));
    }

    @Test
    void aMessageLargerThanTheMeasureGoesWholeAndIsMadeUpFor() {
        Outbox<String, byte[]> outbox = new Outbox<>(100);
        outbox.put("ann", messages(450, 10, 10), m -> m.length);
        assertEquals(List.of("ann:450"), tick(outbox));
        assertEquals(List.of(), tick(outbox));
        assertEquals(List.of(), tick(outbox));
        assertEquals(List.of(), tick(outbox));
        assertEquals(2, outbox.waiting("ann"));
        assertEquals(List.of("ann:10", "ann:10"), tick(outbox));
    }

    @Test
    void theRateOverManyTicksIsTheMeasure() {
        Outbox<String, byte[]> outbox = new Outbox<>();
        int[] sizes = new int[40];
        java.util.Arrays.fill(sizes, PictureParts.PART);
        outbox.put("ann", messages(sizes), m -> m.length);
        int ticks = 0;
        while (outbox.waiting("ann") > 0) {
            tick(outbox);
            ticks++;
        }
        long bytes = 40L * PictureParts.PART;
        assertTrue(Math.abs(ticks - bytes / Outbox.BYTES_A_TICK) <= 8, ticks + " ticks for " + bytes + " bytes");
    }

    @Test
    void eachPlayerHasALineOfTheirOwn() {
        Outbox<String, byte[]> outbox = new Outbox<>(100);
        outbox.put("ann", messages(450, 10), m -> m.length);
        outbox.put("bob", messages(20, 21), m -> m.length);
        List<String> first = tick(outbox);
        assertTrue(first.containsAll(List.of("ann:450", "bob:20", "bob:21")) && first.size() == 3, first.toString());
        // a player who left is sent nothing more
        outbox.drop("ann");
        for (int i = 0; i < 6; i++) {
            assertEquals(List.of(), tick(outbox));
        }
    }

    @Test
    void aNewTellingTakesThePlaceOfWhatStillWaited() {
        Outbox<String, byte[]> outbox = new Outbox<>(100);
        outbox.put("ann", messages(450, 11, 12), m -> m.length);
        assertEquals(List.of("ann:450"), tick(outbox));
        outbox.put("ann", messages(13, 14), m -> m.length);
        assertEquals(2, outbox.waiting("ann"));
        // and does not get around the measure: what went out before it is still made up for
        assertEquals(List.of(), tick(outbox));
        assertEquals(List.of(), tick(outbox));
        assertEquals(List.of(), tick(outbox));
        assertEquals(List.of("ann:13", "ann:14"), tick(outbox));
    }
}
