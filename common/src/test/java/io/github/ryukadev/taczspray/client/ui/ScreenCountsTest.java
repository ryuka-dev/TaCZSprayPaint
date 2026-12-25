package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenCountsTest {
    @Test
    void aFrameMakesSoManyTexturesAndNoMore() {
        long before = ScreenCounts.textures();
        for (int frame = 0; frame < 3; frame++) {
            ScreenCounts.frame();
            for (int i = 0; i < ScreenCounts.TEXTURES; i++) {
                assertTrue(ScreenCounts.take());
            }
            assertFalse(ScreenCounts.take());
            assertFalse(ScreenCounts.take());
        }
        assertEquals(before + 3L * ScreenCounts.TEXTURES, ScreenCounts.textures());
    }

    /** What the screens promise: nobody touches it, nothing changes, and it works nothing out. */
    @Test
    void aScreenLeftAloneCountsNothing() {
        ScreenState s = new ScreenState(new PlayServer(Fixture.read("01")), Widths.FONT, ScreenState.Last.NONE);
        s.point(200, 120, 0);
        s.point(201, 120, 0);
        long explained = ScreenCounts.explained();
        long laid = ScreenCounts.laidOut();
        for (int i = 1; i <= 200; i++) {
            s.update(i * 50L);
            s.point(201, 120, i * 50L);
            s.draw(op -> {
            });
        }
        assertEquals(explained, ScreenCounts.explained());
        assertEquals(laid, ScreenCounts.laidOut());
        s.turn(1, 20_000);
        assertTrue(ScreenCounts.laidOut() > laid);
    }
}
