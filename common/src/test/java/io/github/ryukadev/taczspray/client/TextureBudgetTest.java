package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which composed textures are kept: busy ones always, a few idle ones, and the rest within the bytes. */
class TextureBudgetTest {
    private static final long BUSY = 1000;

    @Test
    void aWallOfGunsAllDrawnEachFrameKeepsEveryTexture() {
        TextureBudget<Integer> budget = new TextureBudget<>(1_000_000, 24, BUSY);
        long now = 0;
        // 40 guns, more than the 24 idle ones kept, drawn frame after frame: none is let go
        for (int gun = 0; gun < 40; gun++) {
            budget.add(gun, 1000, now);
            assertEquals(List.of(), budget.overflow(now));
        }
        for (int frame = 0; frame < 100; frame++) {
            now += 16;
            for (int gun = 0; gun < 40; gun++) {
                budget.used(gun, now);
            }
            assertEquals(List.of(), budget.overflow(now), "frame " + frame);
        }
        assertEquals(40, budget.size());
    }

    @Test
    void idleTexturesBeyondTheKeptOnesGoEldestFirst() {
        TextureBudget<Integer> budget = new TextureBudget<>(1_000_000, 2, BUSY);
        budget.add(1, 10, 0);
        budget.add(2, 10, 100);
        budget.add(3, 10, 200);
        budget.add(4, 10, 300);
        assertEquals(List.of(), budget.overflow(500), "all four drawn in the last second");
        assertEquals(List.of(1, 2), budget.overflow(1300), "1 to 4 idle: the two drawn longest ago go");
        assertEquals(2, budget.size());
        assertEquals(20, budget.bytes());
    }

    @Test
    void drawingATextureAgainMakesItTheLastToGo() {
        TextureBudget<Integer> budget = new TextureBudget<>(1_000_000, 1, BUSY);
        budget.add(1, 10, 0);
        budget.add(2, 10, 0);
        budget.used(1, 50);
        assertEquals(List.of(2), budget.overflow(2000));
    }

    @Test
    void overTheBytesIdleOnesGoEvenWithinTheKeptOnes() {
        TextureBudget<Integer> budget = new TextureBudget<>(100, 24, BUSY);
        budget.add(1, 60, 0);
        budget.add(2, 60, 5000);
        assertEquals(List.of(1), budget.overflow(5000), "1 is idle and the two together are over");
        assertEquals(60, budget.bytes());
    }

    @Test
    void busyTexturesStayOverTheBytesAndLeaveNoRoomForMore() {
        TextureBudget<Integer> budget = new TextureBudget<>(100, 24, BUSY);
        budget.add(1, 60, 0);
        assertTrue(budget.roomFor(0));
        budget.add(2, 60, 0);
        assertEquals(List.of(), budget.overflow(10), "both are being drawn: neither is taken from its gun");
        assertFalse(budget.roomFor(10), "over the bytes and nothing idle: a new gun waits");
        assertTrue(budget.roomFor(1010), "once one is idle it can go for a new one");
        assertEquals(List.of(1), budget.overflow(1010), "the eldest goes, and the rest fits again");
        assertTrue(budget.roomFor(1010));
    }

    @Test
    void aSmallIdleTextureMakesNoRoomWhenTheBusyOnesAreOverOnTheirOwn() {
        TextureBudget<Integer> budget = new TextureBudget<>(100, 24, BUSY);
        budget.add(1, 0, 0);
        budget.add(2, 5, 0);
        budget.add(3, 120, 2000);
        assertFalse(budget.roomFor(2000), "letting the two idle ones go would still leave 120 being drawn");
    }

    @Test
    void aLowerCeilingLeavesTheRestForOthers() {
        TextureBudget<Integer> budget = new TextureBudget<>(100, 24, BUSY);
        budget.add(1, 70, 0);
        assertFalse(budget.roomFor(0, 60), "70 being drawn is over a ceiling of 60");
        assertTrue(budget.roomFor(0), "but under all the bytes there are");
        assertTrue(budget.roomFor(0, 1000), "a ceiling above all the bytes is all the bytes");
        budget.add(2, 40, 0);
        assertFalse(budget.roomFor(0, 1000));
    }

    @Test
    void replacingOrRemovingKeepsTheBytesRight() {
        TextureBudget<String> budget = new TextureBudget<>(1000, 24, BUSY);
        budget.add("a", 100, 0);
        budget.add("a", 30, 0);
        assertEquals(30, budget.bytes());
        budget.add("b", 50, 0);
        budget.removeIf(k -> k.equals("a"));
        assertEquals(50, budget.bytes());
        budget.remove("b");
        budget.remove("b");
        assertEquals(0, budget.bytes());
        budget.add("c", 5, 0);
        budget.clear();
        assertEquals(0, budget.size());
        assertEquals(0, budget.bytes());
    }

    @Test
    void badSettingsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(1, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<Integer>(1, 1, 1).add(1, -1, 0));
    }
}
