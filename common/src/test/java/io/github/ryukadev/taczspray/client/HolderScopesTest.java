package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The living things being drawn: left by identity, never deeper than eight, emptied between frames. */
class HolderScopesTest {
    /** Equal to every other: the stack must go by identity, as entities are equal by their id. */
    private static final class Thing {
        @Override
        public boolean equals(Object o) {
            return o instanceof Thing;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    @Test
    void entersAndLeavesInOrder() {
        HolderScopes<Thing> s = new HolderScopes<>();
        Thing a = new Thing();
        Thing b = new Thing();
        assertNull(s.top());
        s.enter(a);
        s.enter(b);
        assertSame(b, s.top());
        s.exit(b);
        assertSame(a, s.top());
        s.exit(a);
        assertNull(s.top());
        assertEquals(0, s.depth());
    }

    @Test
    void leavingTakesWhatWasLeftAbove() {
        HolderScopes<Thing> s = new HolderScopes<>();
        Thing outer = new Thing();
        Thing threw = new Thing();
        Thing deeper = new Thing();
        s.enter(outer);
        s.enter(threw);
        s.enter(deeper);
        // the inner two threw and never left; the outer one leaving takes them with it
        s.exit(outer);
        assertNull(s.top());
        assertEquals(0, s.depth());
    }

    @Test
    void leavingGoesByIdentityNotEquality() {
        HolderScopes<Thing> s = new HolderScopes<>();
        Thing a = new Thing();
        Thing b = new Thing();
        s.enter(a);
        s.enter(b);
        // a is equal to b but is not b: the top is b, so a is found below it and both go
        s.exit(a);
        assertEquals(0, s.depth());
        s.enter(a);
        s.enter(b);
        s.exit(b);
        assertSame(a, s.top());
    }

    @Test
    void leavingOneNotThereDoesNothing() {
        HolderScopes<Thing> s = new HolderScopes<>();
        Thing a = new Thing();
        s.enter(a);
        s.exit(new Thing());
        assertSame(a, s.top());
        s.settle();
        // dropped since: its end does nothing
        s.exit(a);
        assertEquals(0, s.depth());
    }

    @Test
    void moreThanEightDeepDropsWhatWasLeft() {
        HolderScopes<Thing> s = new HolderScopes<>();
        for (int i = 0; i < HolderScopes.DEEPEST; i++) {
            assertFalse(s.enter(new Thing()));
        }
        assertEquals(HolderScopes.DEEPEST, s.depth());
        Thing next = new Thing();
        assertTrue(s.enter(next));
        assertEquals(1, s.depth());
        assertSame(next, s.top());
        assertEquals(1, s.dropped());
    }

    @Test
    void settleEmptiesAndTellsWhetherAnythingWasLeft() {
        HolderScopes<Thing> s = new HolderScopes<>();
        assertFalse(s.settle());
        s.enter(new Thing());
        assertTrue(s.settle());
        assertNull(s.top());
        assertFalse(s.settle());
    }

    @Test
    void truncateCutsBackWhatAThingCutShortLeft() {
        HolderScopes<Thing> s = new HolderScopes<>();
        Thing outer = new Thing();
        s.enter(outer);
        int mark = s.depth();
        // a thing whose drawing someone cut short: entered, never left
        s.enter(new Thing());
        s.enter(new Thing());
        s.truncate(mark);
        assertEquals(1, s.depth());
        assertSame(outer, s.top());
        // not below the present depth: nothing left
        s.truncate(5);
        assertEquals(1, s.depth());
        s.truncate(-1);
        assertEquals(0, s.depth());
        assertNull(s.top());
    }
}
