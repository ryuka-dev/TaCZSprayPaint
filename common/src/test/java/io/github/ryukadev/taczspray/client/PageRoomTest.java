package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageRoomTest {
    @Test
    void aPageHoldsAsManyAsFitAndNoMore() {
        PageRoom room = new PageRoom(1024, 128);
        for (int i = 0; i < 16; i++) {
            assertNotEquals(PageRoom.NONE, room.take(256, 200));
        }
        assertEquals(PageRoom.NONE, room.take(1, 1));
        assertEquals(PageRoom.NONE, new PageRoom(1024, 128).take(1025, 1));
        assertEquals(PageRoom.NONE, new PageRoom(1024, 128).take(0, 1));
    }

    @Test
    void whatIsTakenLiesInThePageAndNeverOverlapsAndAllOfItIsRoomAgainOnceGivenBack() {
        Random random = new Random(7);
        PageRoom room = new PageRoom(2048, 128);
        record Taken(int at, int w, int h) {
        }
        List<Taken> taken = new ArrayList<>();
        int refused = 0;
        for (int step = 0; step < 20_000; step++) {
            if (taken.isEmpty() || random.nextInt(100) < 55) {
                int w = 1 + random.nextInt(512);
                int h = 1 + random.nextInt(512);
                int at = room.take(w, h);
                if (at == PageRoom.NONE) {
                    refused++;
                    continue;
                }
                int x = PageRoom.x(at);
                int y = PageRoom.y(at);
                assertTrue(x + w <= 2048 && y + h <= 2048);
                for (Taken t : taken) {
                    int tx = PageRoom.x(t.at);
                    int ty = PageRoom.y(t.at);
                    assertFalse(x < tx + t.w && tx < x + w && y < ty + t.h && ty < y + h,
                            () -> "overlap at " + x + ", " + y);
                }
                taken.add(new Taken(at, w, h));
            } else {
                Taken t = taken.remove(random.nextInt(taken.size()));
                room.give(t.at, t.w, t.h);
            }
        }
        assertTrue(refused > 0, "never full: nothing was tried");
        taken.forEach(t -> room.give(t.at, t.w, t.h));
        assertTrue(room.empty());
        assertEquals(0, room.take(2048, 2048));
    }

    @Test
    void whatWasNotTakenIsNotGivenBack() {
        PageRoom room = new PageRoom(1024, 128);
        assertThrows(IllegalStateException.class, () -> room.give(0, 128, 128));
        int at = room.take(128, 128);
        room.take(128, 128);
        room.give(at, 128, 128);
        assertThrows(IllegalStateException.class, () -> room.give(at, 128, 128));
    }
}
