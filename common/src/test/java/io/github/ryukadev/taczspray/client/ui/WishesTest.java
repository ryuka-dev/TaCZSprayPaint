package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.RequestCheck;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.client.ui.Wishes.Layered;
import io.github.ryukadev.taczspray.client.ui.Wishes.Whole;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WishesTest {
    private static final String AK = "tacz:ak47";
    private static final String M4 = "tacz:m4a1";
    private static final UnlockWire.Config NONE = UnlockWire.Config.NONE;

    private final Wishes wishes = new Wishes();
    private int nonce;

    private static UnlockRecord.Choice look(String look) {
        return new UnlockRecord.Look(look);
    }

    private static UnlockWire.Config favorites(String... looks) {
        return new UnlockWire.Config(List.of(looks), Map.of(), Map.of(), null);
    }

    private UnlockWire.Request next(int tick, UnlockWire.Config config) {
        return wishes.next(tick, config, () -> ++nonce);
    }

    private void answer(UnlockWire.Request q, UnlockWire.Status status, String reason, int tick) {
        wishes.answered(q.nonce(), new UnlockWire.Reply(q.nonce(), status, reason, List.of(), List.of()), tick);
    }

    @Test
    void ofEachTargetOnlyTheLastIsSentAndOneAtATime() {
        wishes.choose(UnlockWire.Layer.GUN, AK, look("gold"));
        wishes.choose(UnlockWire.Layer.GUN, M4, look("gold"));
        wishes.choose(UnlockWire.Layer.GUN, AK, look("camo"));
        UnlockWire.Request first = next(0, NONE);
        assertEquals(new UnlockWire.Choose(1, UnlockWire.Layer.GUN, AK, look("camo")), first);
        assertNull(next(1, NONE), "the first is under way");
        answer(first, UnlockWire.Status.DONE, "", 2);
        assertEquals(new Wishes.Outcome(new Layered(UnlockWire.Layer.GUN, AK), UnlockWire.Status.DONE, ""),
                wishes.take());
        assertEquals(new UnlockWire.Choose(2, UnlockWire.Layer.GUN, M4, look("gold")), next(2, NONE));
        assertNull(wishes.take());
    }

    @Test
    void whatTheServerHadNoTimeForIsSentAgainAsItIsWantedByThen() {
        wishes.choose(UnlockWire.Layer.DEFAULT, null, look("gold"));
        UnlockWire.Request first = next(0, NONE);
        wishes.choose(UnlockWire.Layer.DEFAULT, null, null);
        answer(first, UnlockWire.Status.LIMITED, "", 10);
        assertNull(wishes.take(), "it is not over");
        for (int t = 10; t < 10 + Wishes.AGAIN; t++) {
            assertNull(next(t, NONE), "too soon");
        }
        assertEquals(new UnlockWire.Choose(2, UnlockWire.Layer.DEFAULT, null, null), next(10 + Wishes.AGAIN, NONE));
        answer(new UnlockWire.Reroll(2), UnlockWire.Status.LIMITED, "", 40);
        assertEquals(new UnlockWire.Choose(3, UnlockWire.Layer.DEFAULT, null, null), next(60, NONE),
                "nothing newer was wanted: the same again");
    }

    @Test
    void whatGoesUnansweredIsNotSentAgain() {
        wishes.choose(UnlockWire.Layer.GUN, AK, look("gold"));
        next(0, NONE);
        for (int t = 1; t < 5000; t++) {
            assertNull(next(t, NONE));
        }
        assertTrue(wishes.pending(new Layered(UnlockWire.Layer.GUN, AK)));
        wishes.answered(2, null, 5000);
        assertEquals(new Wishes.Outcome(new Layered(UnlockWire.Layer.GUN, AK), null, ""), wishes.take(),
                "something asked later was answered: its own answer will not come");
        assertNull(next(5001, NONE));
    }

    @Test
    void aRefusedOneIsDroppedAndToldWhy() {
        wishes.choose(UnlockWire.Layer.GUN, AK, look("gold"));
        UnlockWire.Request q = next(0, NONE);
        assertEquals(look("gold"), wishes.over(NONE).guns().get(AK), "shown as wanted meanwhile");
        answer(q, UnlockWire.Status.REFUSED, RequestCheck.Reason.NOT_UNLOCKED.key(), 1);
        assertEquals(RequestCheck.Reason.NOT_UNLOCKED.key(), wishes.take().reason());
        assertSame(NONE, wishes.over(NONE), "and then as the server has it");
        assertNull(next(2, NONE));
    }

    /** The whole list is replaced: one made from what a screen opened with would undo what came in since. */
    @Test
    void favouritesAreMadeFromWhatTheServerHasWhenTheyAreSent() {
        wishes.favorite("gold", true);
        wishes.favorite("camo", false);
        UnlockWire.Request q = next(0, favorites("camo", "rust"));
        assertEquals(new UnlockWire.Favorites(1, List.of("rust", "gold")), q);
        wishes.favorite("wood", true);
        assertEquals(List.of("rust", "gold", "wood"), wishes.over(favorites("camo", "rust")).favorites());
        answer(q, UnlockWire.Status.LIMITED, "", 0);
        // marked meanwhile elsewhere
        assertEquals(new UnlockWire.Favorites(2, List.of("rust", "wood2", "gold", "wood")),
                next(Wishes.AGAIN, favorites("camo", "rust", "wood2")));
    }

    @Test
    void aStarTakenBackBeforeItWasSentIsNotSent() {
        wishes.favorite("gold", true);
        wishes.favorite("gold", false);
        wishes.choose(UnlockWire.Layer.GUN, AK, null);
        assertEquals(new UnlockWire.Choose(1, UnlockWire.Layer.GUN, AK, null), next(0, NONE));
        assertFalse(wishes.pending(Whole.FAVORITES));
    }

    /** The same: a gun pack may give a gun any id, and one no record can hold would be waited for in vain. */
    @Test
    void whatTheServerWouldNotReadIsRefusedHereAndHoldsNothingUp() {
        String gun = "somepack:" + "g".repeat(129);
        String type = "t".repeat(65);
        wishes.choose(UnlockWire.Layer.GUN, gun, look("gold"));
        wishes.choose(UnlockWire.Layer.TYPE, type, look("gold"));
        wishes.favorite("No Look", true);
        wishes.choose(UnlockWire.Layer.GUN, AK, look("gold"));
        UnlockWire.Request q = next(0, NONE);
        assertEquals(new UnlockWire.Choose(1, UnlockWire.Layer.GUN, AK, look("gold")), q);
        UnlockWire.decodeRequest(UnlockWire.encode(q));
        assertEquals(new Wishes.Outcome(new Layered(UnlockWire.Layer.GUN, gun), UnlockWire.Status.REFUSED,
                RequestCheck.Reason.NO_GUN.key()), wishes.take());
        assertEquals(new Wishes.Outcome(new Layered(UnlockWire.Layer.TYPE, type), UnlockWire.Status.REFUSED,
                RequestCheck.Reason.NO_TYPE.key()), wishes.take());
        assertEquals(new Wishes.Outcome(Whole.FAVORITES, UnlockWire.Status.REFUSED,
                RequestCheck.Reason.NOT_HERE.key()), wishes.take());
        assertNull(wishes.take());
        assertFalse(wishes.pending(new Layered(UnlockWire.Layer.GUN, gun)));
        // the longest that can be held is asked for
        String longest = "p".repeat(64) + ":" + "g".repeat(128);
        wishes.choose(UnlockWire.Layer.TYPE, "t".repeat(64), look("gold"));
        wishes.choose(UnlockWire.Layer.GUN, longest, look("gold"));
        answer(q, UnlockWire.Status.DONE, "", 0);
        UnlockWire.decodeRequest(UnlockWire.encode(next(0, NONE)));
        wishes.answered(2, null, 0);
        UnlockWire.decodeRequest(UnlockWire.encode(next(0, NONE)));
    }

    /** The server does not read a longer list, and answers nothing it does not read: it would be waited for in vain. */
    @Test
    void moreFavouritesThanARecordHoldsAreRefusedHere() {
        String[] full = IntStream.range(0, UnlockRecord.MAX_FAVORITES).mapToObj(i -> "look" + i).toArray(String[]::new);
        wishes.favorite("gold", true);
        assertNull(next(0, favorites(full)));
        assertEquals(new Wishes.Outcome(Whole.FAVORITES, UnlockWire.Status.REFUSED, RequestCheck.Reason.FULL.key()),
                wishes.take());
        assertFalse(wishes.pending(Whole.FAVORITES));
    }

    @Test
    void theChoicesShownAreTheSameObjectUntilSomethingChanges() {
        UnlockWire.Config has = favorites("rust");
        assertSame(has, wishes.over(has));
        wishes.choose(UnlockWire.Layer.TYPE, "rifle", UnlockRecord.Random.UNLOCKED);
        UnlockWire.Config over = wishes.over(has);
        assertEquals(Map.of("rifle", UnlockRecord.Random.UNLOCKED), over.types());
        assertEquals(List.of("rust"), over.favorites());
        assertSame(over, wishes.over(has));
        next(0, has);
        assertSame(over, wishes.over(has), "sent is no change either");
        wishes.reroll();
        assertEquals(over, wishes.over(has), "nothing of the choices");
    }

    @Test
    void theEndOfTheConnectionDropsAll() {
        wishes.choose(UnlockWire.Layer.GUN, AK, look("gold"));
        next(0, NONE);
        wishes.reroll();
        wishes.clear();
        assertNull(next(1, NONE));
        assertNull(wishes.take());
        assertSame(NONE, wishes.over(NONE));
    }

    @Test
    void whatNoServerTakesIsNotWanted() {
        assertThrows(IllegalArgumentException.class,
                () -> wishes.choose(UnlockWire.Layer.TYPE, "rifle", UnlockRecord.Plain.PLAIN));
        assertThrows(IllegalArgumentException.class, () -> wishes.choose(UnlockWire.Layer.DEFAULT, "x", null));
        assertThrows(IllegalArgumentException.class, () -> wishes.choose(UnlockWire.Layer.GUN, null, null));
        wishes.choose(UnlockWire.Layer.GUN, AK, UnlockRecord.Plain.PLAIN);
        assertSame(UnlockRecord.Plain.PLAIN, wishes.over(NONE).guns().get(AK));
    }
}
