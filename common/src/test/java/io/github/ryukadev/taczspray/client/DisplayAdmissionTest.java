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
            out[i] = a.draws(slots.get(i), i + 1 + shift, i, () -> true);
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
                drawn[i] = a.draws(guns.get(i), 1 + i / 8, i, () -> true);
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
    void theNearBoardIsDrawnWhenTheFarOneIsAskedAboutFirst() {
        // two full pegboards, the near one at 2 and the far one at 5, and room for one board and a quarter
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        List<Object> near = slots(32);
        List<Object> far = slots(32);
        for (int f = 0; f < 6; f++) {
            a.frame(32);
            int fromFar = 0;
            for (int i = 0; i < 32; i++) {
                fromFar += a.draws(far.get(i), 5, 100 + i, () -> true) ? 1 : 0;
            }
            int fromNear = 0;
            for (int i = 0; i < 32; i++) {
                fromNear += a.draws(near.get(i), 2, i, () -> true) ? 1 : 0;
            }
            if (f > 0) {
                assertEquals(32, fromNear, "frame " + f + ": the near board, whole");
                assertTrue(fromFar <= 8, "frame " + f + ": no more than the reach in all, " + fromFar + " far");
            }
        }
    }

    @Test
    void theOrderTheyAreAskedInDoesNotMatter() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        List<Object> guns = slots(200);
        java.util.Random random = new java.util.Random(7);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            order.add(i);
        }
        boolean[] last = null;
        for (int f = 0; f < 8; f++) {
            java.util.Collections.shuffle(order, random);
            a.frame(20);
            boolean[] drawn = new boolean[200];
            for (int i : order) {
                // ten guns a block: as far as each other
                drawn[i] = a.draws(guns.get(i), 1 + i / 10, i, () -> true);
            }
            if (f > 0) {
                for (int i = 0; i < 20; i++) {
                    assertTrue(drawn[i], "frame " + f + ": gun " + i + " is among the nearest 20");
                }
                assertTrue(count(drawn) <= DisplayAdmission.reach(20), "frame " + f);
            }
            if (f > 1) {
                assertEquals(java.util.Arrays.toString(last), java.util.Arrays.toString(drawn), "frame " + f);
            }
            last = drawn;
        }
    }

    @Test
    void aGunWhoseTextureIsNotReadyIsDrawnAsTaczDrawsIt() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        Object gun = new Object();
        a.frame(4);
        assertFalse(a.draws(gun, 1, 0, () -> false));
        a.frame(4);
        assertTrue(a.draws(gun, 1, 0, () -> true));
    }

    @Test
    void eachSlotIsDecidedOnceAFrame() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        Object gun = new Object();
        AtomicInteger asked = new AtomicInteger();
        a.frame(4);
        assertTrue(a.draws(gun, 1, 0, () -> asked.incrementAndGet() > 0));
        // the shadow pass and the main pass: the same answer, and the texture asked for once
        assertTrue(a.draws(gun, 1, 0, () -> asked.incrementAndGet() < 0));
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
                a.draws(guns.get(i), i + 1, i, () -> asked.incrementAndGet() > 0);
            }
        }
        assertEquals(2, asked.get(), "only those that came in have their textures composed");
    }

    @Test
    void noLimitDrawsNothing() {
        DisplayAdmission<Object> a = new DisplayAdmission<>();
        assertFalse(a.draws(new Object(), 1, 0, () -> true), "before the first frame");
        assertThrows(IllegalArgumentException.class, () -> a.frame(0));
    }

    @Test
    void twoAdmissionsDoNotShareTheirPlaces() {
        // the display blocks' and the guns on others' own: what one admits is as it would be without the other
        List<Object> guns = slots(6);
        DisplayAdmission<Object> alone = new DisplayAdmission<>();
        DisplayAdmission<Object> displays = new DisplayAdmission<>();
        DisplayAdmission<Object> others = new DisplayAdmission<>();
        for (int f = 0; f < 4; f++) {
            alone.frame(2);
            displays.frame(2);
            others.frame(1);
            for (int i = 0; i < 3; i++) {
                // the others' nearer than any display: they must not take the displays' places
                assertEquals(alone.draws(guns.get(i), i + 5, i, () -> true),
                        displays.draws(guns.get(i), i + 5, i, () -> true));
                others.draws(guns.get(i + 3), i, i + 3, () -> true);
            }
        }
        assertEquals(alone.drawnLast(), displays.drawnLast());
        assertEquals(3, displays.known());
        assertEquals(3, others.known());
    }
}
