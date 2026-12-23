package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.TextureBudget.Group;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which composed textures are kept: busy ones always, a few idle ones, and the rest within the bytes. */
class TextureBudgetTest {
    private static final long BUSY = 1000;

    private static <K> TextureBudget<K> budget(long max, long idle) {
        return new TextureBudget<>(max, new long[]{idle, idle, idle}, 0, BUSY);
    }

    @Test
    void aWallOfGunsAllDrawnEachFrameKeepsEveryTexture() {
        TextureBudget<Integer> budget = budget(1_000_000, 24_000);
        long now = 0;
        // 40 guns, more than are kept idle, drawn frame after frame: none is let go
        for (int gun = 0; gun < 40; gun++) {
            budget.add(gun, 1000, Group.OWN, now);
            assertEquals(List.of(), budget.overflow(now));
        }
        for (int frame = 0; frame < 100; frame++) {
            now += 16;
            for (int gun = 0; gun < 40; gun++) {
                budget.used(gun, Group.OWN, now);
            }
            assertEquals(List.of(), budget.overflow(now), "frame " + frame);
        }
        assertEquals(40, budget.size());
    }

    @Test
    void idleTexturesBeyondTheKeptOnesGoEldestFirst() {
        TextureBudget<Integer> budget = budget(1_000_000, 20);
        budget.add(1, 10, Group.OWN, 0);
        budget.add(2, 10, Group.OWN, 100);
        budget.add(3, 10, Group.OWN, 200);
        budget.add(4, 10, Group.OWN, 300);
        assertEquals(List.of(), budget.overflow(500), "all four drawn in the last second");
        assertEquals(List.of(1, 2), budget.overflow(1300), "1 to 4 idle: the two drawn longest ago go");
        assertEquals(2, budget.size());
        assertEquals(20, budget.bytes());
    }

    @Test
    void drawingATextureAgainMakesItTheLastToGo() {
        TextureBudget<Integer> budget = budget(1_000_000, 10);
        budget.add(1, 10, Group.OWN, 0);
        budget.add(2, 10, Group.OWN, 0);
        budget.used(1, Group.OWN, 50);
        assertEquals(List.of(2), budget.overflow(2000));
    }

    @Test
    void overTheBytesIdleOnesGoEvenWithinTheKeptOnes() {
        TextureBudget<Integer> budget = budget(100, 1_000_000);
        budget.add(1, 60, Group.OWN, 0);
        budget.add(2, 60, Group.OWN, 5000);
        assertEquals(List.of(1), budget.overflow(5000), "1 is idle and the two together are over");
        assertEquals(60, budget.bytes());
    }

    @Test
    void busyTexturesStayOverTheBytesAndLeaveNoRoomForMore() {
        TextureBudget<Integer> budget = budget(100, 1_000_000);
        budget.add(1, 60, Group.OWN, 0);
        assertTrue(budget.roomFor(0));
        budget.add(2, 60, Group.OWN, 0);
        assertEquals(List.of(), budget.overflow(10), "both are being drawn: neither is taken from its gun");
        assertFalse(budget.roomFor(10), "over the bytes and nothing idle: a new gun waits");
        assertTrue(budget.roomFor(1010), "once one is idle it can go for a new one");
        assertEquals(List.of(1), budget.overflow(1010), "the eldest goes, and the rest fits again");
        assertTrue(budget.roomFor(1010));
    }

    @Test
    void aSmallIdleTextureMakesNoRoomWhenTheBusyOnesAreOverOnTheirOwn() {
        TextureBudget<Integer> budget = budget(100, 1_000_000);
        budget.add(1, 0, Group.OWN, 0);
        budget.add(2, 5, Group.OWN, 0);
        budget.add(3, 120, Group.OWN, 2000);
        assertFalse(budget.roomFor(2000), "letting the two idle ones go would still leave 120 being drawn");
    }

    @Test
    void aLowerCeilingLeavesTheRestForOthers() {
        TextureBudget<Integer> budget = budget(100, 1_000_000);
        budget.add(1, 70, Group.OWN, 0);
        assertFalse(budget.roomFor(0, 60), "70 being drawn is over a ceiling of 60");
        assertTrue(budget.roomFor(0), "but under all the bytes there are");
        assertTrue(budget.roomFor(0, 1000), "a ceiling above all the bytes is all the bytes");
        budget.add(2, 40, Group.OWN, 0);
        assertFalse(budget.roomFor(0, 1000));
    }

    @Test
    void replacingOrRemovingKeepsTheBytesRight() {
        TextureBudget<String> budget = budget(1000, 1_000_000);
        budget.add("a", 100, Group.OWN, 0);
        budget.add("a", 30, Group.OWN, 0);
        assertEquals(30, budget.bytes());
        budget.add("b", 50, Group.OWN, 0);
        budget.removeIf(k -> k.equals("a"));
        assertEquals(50, budget.bytes());
        budget.remove("b");
        budget.remove("b");
        assertEquals(0, budget.bytes());
        budget.add("c", 5, Group.OWN, 0);
        budget.clear();
        assertEquals(0, budget.size());
        assertEquals(0, budget.bytes());
    }

    @Test
    void whatWasDrawnForOthersNeverTakesThePlaceOfThePlayersOwn() {
        TextureBudget<String> budget = new TextureBudget<>(1000, new long[]{30, 20, 10}, 0, BUSY);
        budget.add("own 1", 10, Group.OWN, 0);
        budget.add("own 2", 10, Group.OWN, 0);
        for (int i = 0; i < 5; i++) {
            budget.add("other " + i, 10, Group.OTHERS, 100 + i);
        }
        budget.add("frame", 20, Group.WORLD, 200);
        assertEquals(List.of("other 0", "other 1", "other 2", "frame"), budget.overflow(5000));
        assertEquals(40, budget.bytes());
    }

    @Test
    void drawnForTwoItCountsForTheNearerWhileBothLast() {
        TextureBudget<String> budget = new TextureBudget<>(1000, new long[]{10, 0, 0}, 0, BUSY);
        budget.add("a", 10, Group.OWN, 0);
        budget.used("a", Group.WORLD, 500);
        assertEquals(List.of(), budget.overflow(5000), "in the hand until just before: the player's own");
        budget.used("a", Group.WORLD, 5000);
        assertEquals(List.of("a"), budget.overflow(7000), "in the hand long before: the world's");
    }

    @Test
    void whatIsBeingComposedHoldsItsBytesUntilItIsMadeOrComesToNothing() {
        TextureBudget<String> budget = budget(100, 1000);
        budget.reserve("a", 60, Group.WORLD, 0);
        budget.reserve("b", 60, Group.OWN, 0);
        assertFalse(budget.roomFor(60_000), "still being composed, however long");
        assertEquals(List.of(), budget.overflow(60_000));
        budget.remove("b");
        assertTrue(budget.roomFor(60_000));
        budget.add("a", 40, Group.WORLD, 60_000);
        assertEquals(40, budget.bytes());
        assertFalse(budget.roomFor(60_000, 40));
        assertTrue(budget.roomFor(61_000, 40), "made and idle: it can go");
    }

    @Test
    void spareIsRoomBesideAllOfTheGroupsOwn() {
        TextureBudget<String> budget = new TextureBudget<>(100, new long[]{50, 50, 50}, 0, BUSY);
        budget.add("a", 30, Group.OWN, 0);
        assertTrue(budget.spare(Group.OWN, 20));
        assertFalse(budget.spare(Group.OWN, 21));
        assertTrue(budget.spare(Group.OTHERS, 50));
        budget.add("b", 45, Group.WORLD, 0);
        assertFalse(budget.spare(Group.OTHERS, 50), "over all the bytes there are");
    }

    @Test
    void whatIsDrawnOfLateOrBeingComposedIsTold() {
        TextureBudget<String> budget = budget(1000, 100);
        budget.add("a", 10, Group.OWN, 0);
        budget.add("b", 10, Group.WORLD, 0);
        budget.reserve("c", 10, Group.OTHERS, 0);
        assertEquals(List.of("a", "b", "c"), budget.drawn(BUSY - 1));
        budget.used("a", Group.OTHERS, BUSY);
        assertEquals(java.util.Set.of("a", "c"), java.util.Set.copyOf(budget.drawn(BUSY)));
        assertEquals(List.of("c"), budget.drawn(10 * BUSY));
        assertEquals(3, budget.size(), "told only");
    }

    @Test
    void badSettingsAreRefused() {
        long[] some = {1, 1, 1};
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(0, some, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(1, new long[]{1, -1, 1}, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(1, new long[]{1, 1}, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new TextureBudget<>(1, some, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new TextureBudget<Integer>(1, some, 0, 1).add(1, -1, Group.OWN, 0));
    }

    @Test
    void lookingWhetherOneIsIdleChangesNothing() {
        TextureBudget<String> budget = new TextureBudget<>(100, new long[]{100, 100, 100}, 0, BUSY);
        budget.add("a", 60, Group.OWN, 0);
        budget.add("b", 40, Group.OWN, 1);
        assertFalse(budget.idle("a", BUSY - 1));
        assertTrue(budget.idle("a", BUSY));
        assertFalse(budget.idle("c", BUSY), "not kept");
        budget.add("c", 40, Group.OWN, 5000);
        assertEquals(List.of("a"), budget.overflow(5000), "still the eldest");
    }

    @Test
    void whileThereIsPlentyNothingGoesForBeingIdle() {
        TextureBudget<String> budget = new TextureBudget<>(1000, new long[]{10, 10, 10}, 100, BUSY);
        budget.add("a", 40, Group.OTHERS, 0);
        budget.add("b", 40, Group.OTHERS, 1);
        assertEquals(List.of(), budget.overflow(5000), "80 in all, idle, beyond their group's 10, and under 100");
        assertTrue(budget.kept(Group.OWN, 20));
        assertFalse(budget.kept(Group.OWN, 21), "over the easy bytes and over the group's");
        assertFalse(budget.spare(Group.OWN, 11), "told apart from what the group is sure to keep");
        budget.add("c", 40, Group.OWN, 5000);
        assertEquals(List.of("a"), budget.overflow(5000), "120 in all: the eldest goes, and 80 is under again");
    }
}
