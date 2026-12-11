package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which painted guns on display blocks are drawn the regular way: the nearest, steadily, never too many at once. */
class DisplayAdmissionTest {
    private static List<Object> slots(int n) {
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new Object());
        }
        return out;
    }

    /** One frame: each slot at distance (i + 1) + shift; returns which were drawn. */
    private static boolean[] frame(DisplayAdmission<Object> a, int limit, List<Object> slots, double shift) {
        a.frame(limit);
        boolean[] out = new boolean[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            out[i] = a.draws(slots.get(i), i + 1 + shift, () -> true);
        }
        return out;
    }

    private static int count(boolean[] drawn) {
        int n = 0;
        for (boolean d : drawn) {
            n += d ? 1 : 0;
        }
        return n;
    }

    @Test
    void aFewGunsAreAllDrawn() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        List<Object> guns = slots(8);
        for (int f = 0; f < 3; f++) {
            assertEquals(8, count(frame(a, 128, guns, 0)));
        }
    }

    @Test
    void aWallSettlesOnTheNearestAndStaysThere() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        List<Object> guns = slots(100);
        boolean[] first = frame(a, 10, guns, 0);
        assertEquals(10, count(first), "the first frame knows no distances: no more than the limit come in");
        for (int f = 0; f < 5; f++) {
            boolean[] drawn = frame(a, 10, guns, 0);
            for (int i = 0; i < guns.size(); i++) {
                assertEquals(i < 10, drawn[i], "frame " + f + ", gun " + i);
            }
        }
    }

    @Test
    void gunsNearTheBoundDoNotFlickerAsThePlayerMovesALittle() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        List<Object> guns = slots(100);
        frame(a, 20, guns, 0);
        frame(a, 20, guns, 0);
        boolean[] before = frame(a, 20, guns, 0);
        // the player steps back and forth: the guns' order stays, their distances change a little
        for (int f = 0; f < 20; f++) {
            boolean[] now = frame(a, 20, guns, (f % 2) * 0.5);
            for (int i = 0; i < guns.size(); i++) {
                assertEquals(before[i], now[i], "gun " + i + " changed in frame " + f);
            }
        }
    }

    @Test
    void turningToANewWallDrawsNoMoreThanTheReachInOneFrame() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        frame(a, 16, slots(4), 0);
        frame(a, 16, slots(4), 0);
        // four in view last frame: no bound at all; then a thousand come into view at once
        assertEquals(16, count(frame(a, 16, slots(1000), 0)));
    }

    @Test
    void theGunsOfOneBlockComeInTogether() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        // five boards of 8 guns, each board's guns all as far as each other, and room for two boards
        List<Object> guns = slots(40);
        for (int f = 0; f < 4; f++) {
            a.frame(16);
            boolean[] drawn = new boolean[40];
            for (int i = 0; i < 40; i++) {
                drawn[i] = a.draws(guns.get(i), 1 + i / 8, () -> true);
            }
            assertEquals(16, count(drawn), "frame " + f);
            if (f > 0) {
                for (int board = 0; board < 5; board++) {
                    for (int i = board * 8 + 1; i < board * 8 + 8; i++) {
                        assertEquals(drawn[board * 8], drawn[i], "board " + board + " split in frame " + f);
                    }
                }
            }
        }
    }

    @Test
    void aGunWhoseTextureIsNotReadyIsDrawnAsTaczDrawsIt() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        Object gun = new Object();
        a.frame(4);
        assertFalse(a.draws(gun, 1, () -> false));
        a.frame(4);
        assertTrue(a.draws(gun, 1, () -> true));
    }

    @Test
    void eachSlotIsDecidedOnceAFrame() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        Object gun = new Object();
        AtomicInteger asked = new AtomicInteger();
        a.frame(4);
        assertTrue(a.draws(gun, 1, () -> asked.incrementAndGet() > 0));
        // the shadow pass and the main pass: the same answer, and the texture asked for once
        assertTrue(a.draws(gun, 1, () -> asked.incrementAndGet() < 0));
        assertEquals(1, asked.get());
    }

    @Test
    void gunsOutsideTheLimitAreNotAskedForTheirTexture() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        List<Object> guns = slots(10);
        AtomicInteger asked = new AtomicInteger();
        for (int f = 0; f < 3; f++) {
            a.frame(2);
            asked.set(0);
            for (int i = 0; i < 10; i++) {
                a.draws(guns.get(i), i + 1, () -> asked.incrementAndGet() > 0);
            }
        }
        assertEquals(2, asked.get(), "only those that came in have their textures composed");
    }

    @Test
    void noLimitDrawsNothing() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        assertFalse(a.draws(new Object(), 1, () -> true), "before the first frame");
        assertThrows(IllegalArgumentException.class, () -> a.frame(0));
    }
}
