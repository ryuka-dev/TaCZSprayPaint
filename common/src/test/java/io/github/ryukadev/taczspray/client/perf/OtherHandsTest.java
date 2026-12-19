package io.github.ryukadev.taczspray.client.perf;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Changes of the gun in others' hands: W4 in the same log, by thing, by the same rules as the player's own. */
class OtherHandsTest {
    private long now = 1_000_000_000L;
    private final SwapLog log = new SwapLog(16, () -> now);
    private final OtherHands hands = new OtherHands(log, () -> now);

    /** Stacks as plain objects: what gun and finish each is. */
    private final Map<Object, String> gun = new HashMap<>();
    private final Map<Object, Long> finish = new HashMap<>();
    private final SwapLog.Hand read = new SwapLog.Hand() {
        @Override
        public String gunId(Object stack) {
            return gun.get(stack);
        }

        @Override
        public long finishKey(Object stack) {
            return finish.getOrDefault(stack, 0L);
        }
    };

    private Object stack(String id, long f) {
        Object s = new Object();
        gun.put(s, id);
        finish.put(s, f);
        return s;
    }

    @Test
    void firstLookIsNoChange() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:ak47", 7), read);
        assertFalse(hands.waiting());
        assertEquals(0, log.written());
    }

    @Test
    void aPaintedGunTakenIsRecordedOnceDrawnPainted() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:glock_17", 0), read);
        Object ak = stack("tacz:ak47", 7);
        hands.frame();
        hands.observe(who, ak, read);
        assertTrue(hands.waiting());
        now += 5_000_000L;
        hands.drawn(who, ak, false);
        // drawn again in the same frame: counted once
        hands.drawn(who, ak, false);
        hands.frame();
        hands.observe(who, ak, read);
        now += 5_000_000L;
        hands.drawn(who, ak, true);
        assertFalse(hands.waiting());
        assertEquals(1, log.size());
        assertEquals(SwapLog.Kind.W4, log.kind(0));
        assertEquals(SwapLog.Outcome.PAINTED_LATER, log.outcome(0));
        assertEquals(1, log.plainFrames(0));
        assertEquals("tacz:ak47", log.gun(0));
    }

    @Test
    void theSameGunHandedBackIsNoChange() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:ak47", 7), read);
        hands.frame();
        hands.observe(who, stack("tacz:ak47", 7), read);
        assertFalse(hands.waiting());
    }

    @Test
    void aGunWithoutFinishIsNotWatched() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:ak47", 7), read);
        hands.frame();
        hands.observe(who, stack("tacz:m4a1", 0), read);
        assertFalse(hands.waiting());
    }

    @Test
    void anotherDrawnStackDoesNotCount() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:glock_17", 0), read);
        Object ak = stack("tacz:ak47", 7);
        hands.frame();
        hands.observe(who, ak, read);
        hands.drawn(who, stack("tacz:ak47", 7), true);
        hands.drawn(new Object(), ak, true);
        assertTrue(hands.waiting());
        hands.drawn(who, ak, true);
        assertEquals(SwapLog.Outcome.PAINTED_AT_ONCE, log.outcome(0));
    }

    @Test
    void neverDrawnIsUnseenAfterGivingUp() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:glock_17", 0), read);
        Object ak = stack("tacz:ak47", 7);
        hands.frame();
        hands.observe(who, ak, read);
        for (int i = 0; i <= SwapLog.GIVE_UP; i++) {
            hands.frame();
            hands.observe(who, ak, read);
        }
        assertFalse(hands.waiting());
        assertEquals(SwapLog.Outcome.UNSEEN, log.outcome(0));
    }

    @Test
    void anotherChangeBeforeShownIsSkipped() {
        Object who = new Object();
        hands.frame();
        hands.observe(who, stack("tacz:glock_17", 0), read);
        hands.frame();
        hands.observe(who, stack("tacz:ak47", 7), read);
        hands.frame();
        hands.observe(who, stack("tacz:m4a1", 9), read);
        assertEquals(SwapLog.Outcome.SKIPPED, log.outcome(0));
        assertTrue(hands.waiting());
    }

    @Test
    void watchesAtMostSoMany() {
        for (int i = 0; i < OtherHands.MOST + 5; i++) {
            Object who = new Object();
            hands.frame();
            hands.observe(who, stack("tacz:glock_17", 0), read);
            hands.observe(who, stack("tacz:ak47", 7), read);
        }
        hands.forget();
        assertFalse(hands.waiting());
    }
}
