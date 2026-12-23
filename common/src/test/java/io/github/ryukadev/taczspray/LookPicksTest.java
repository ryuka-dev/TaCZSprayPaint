package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The picks a client keeps: worked out once, again only when the player's view or the table is a new one. */
class LookPicksTest {
    private static final UUID ME = new UUID(1, 1);
    private static final UUID YOU = new UUID(1, 2);
    private static final String AK = "tacz:ak47";
    private static final LookTable TABLE = new LookTable(Map.of(AK, "rifle"), Map.of(
            "walnut", new LookTable.Entry(Set.of(AK), false, 1, 0, Map.of()),
            "sakura", new LookTable.Entry(Set.of(AK), false, 2, 0.1, Map.of())));

    private static byte[] views(boolean reset, UUID player, UnlockRecord.Choice fallback) {
        return UnlockWire.encode(new UnlockWire.Looks(reset, List.of(new UnlockWire.Entry(player, false, 0,
                new UnlockWire.Config(List.of(), Map.of(), Map.of(), fallback), List.of()))));
    }

    private static UnlockProjection projection() {
        UnlockProjection p = new UnlockProjection();
        p.acceptTable(UnlockWire.encodeTable(TABLE));
        p.acceptLooks(views(true, ME, new UnlockRecord.Look("walnut")));
        p.acceptLooks(views(false, YOU, new UnlockRecord.Look("sakura")));
        return p;
    }

    @Test
    void aPickIsWorkedOutOnce() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        double[] bands = Finish.defaultBandUppers();
        Finish first = picks.finish(p, ME, AK, bands);
        assertEquals("ak47_walnut", first.id());
        assertSame(first, picks.finish(p, ME, AK, bands));
        assertEquals(1, picks.worked());
        assertEquals("sakura", picks.pick(p, YOU, AK).look());
        assertEquals(2, picks.worked());
        assertNull(picks.pick(p, new UUID(9, 9), AK), "a player the server sent no view of");
    }

    @Test
    void explainAnswersAsPickDoesAndKeepsNothing() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        for (UUID who : new UUID[]{ME, YOU}) {
            LookPick.Outcome o = picks.explain(p, who, AK);
            assertEquals(picks.pick(p, who, AK), o.pick());
        }
        int kept = picks.size();
        long worked = picks.worked();
        picks.explain(p, ME, AK);
        assertEquals(kept, picks.size());
        assertEquals(worked, picks.worked());
        assertEquals(LookPick.Outcome.NO_VIEW, picks.explain(p, java.util.UUID.randomUUID(), AK));
    }

    @Test
    void aPlayersNewViewCostsOnlyTheirPicks() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        picks.pick(p, ME, AK);
        picks.pick(p, YOU, AK);
        p.acceptLooks(views(false, YOU, new UnlockRecord.Look("walnut")));
        assertEquals("walnut", picks.pick(p, YOU, AK).look());
        assertEquals("walnut", picks.pick(p, ME, AK).look());
        assertEquals(3, picks.worked(), "mine was kept");
    }

    @Test
    void aNewTableCostsEveryPick() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        picks.pick(p, ME, AK);
        picks.pick(p, YOU, AK);
        p.acceptTable(UnlockWire.encodeTable(TABLE));
        picks.pick(p, ME, AK);
        assertEquals(1, picks.size(), "the picks of the old table are let go at once, not as they are asked for");
        picks.pick(p, YOU, AK);
        assertEquals(4, picks.worked());
        // a table that did not read leaves none: nothing to pick from
        try {
            p.acceptTable(new byte[]{9});
        } catch (UnlockWire.Bad expected) {
            // refused
        }
        assertNull(picks.pick(p, ME, AK));
    }

    @Test
    void otherWearBandsGiveTheFinishItsBandAnew() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        assertEquals(2, picks.finish(p, YOU, AK, Finish.defaultBandUppers()).band());
        assertEquals(1, picks.finish(p, YOU, AK, new double[]{0.2, 0.4, 0.6, 0.8, 1.0}).band());
        assertEquals(1, picks.worked());
    }

    @Test
    void bandsThatAreNoBandsGiveNoFinish() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        assertNull(picks.finish(p, YOU, AK, new double[]{0.5, 1.0}));
        assertNull(picks.finish(p, YOU, AK, new double[]{0.2, 0.4, 0.6, 0.8, 0.9}));
        assertEquals(2, picks.finish(p, YOU, AK, Finish.defaultBandUppers()).band());
    }

    /** The names a client gives itself can be guessed before it gives them: they are known by their form alone. */
    @Test
    void aNameOfThisClientsOwnIsKnownBeforeItIsGiven() {
        for (String own : new String[]{"_pack1_walnut", "_pack999999_gold", "_pack0_x", "_pack12_", "_pack7_a_b"}) {
            assertTrue(LookPicks.isOwn(own), own);
        }
        for (String other : new String[]{"ak47_walnut", "_pack_walnut", "_pack1", "_packa_walnut", "_pack1234567_gold",
                "pack1_walnut", "a_pack1_walnut", "_pack1walnut", "", "_pack"}) {
            assertFalse(LookPicks.isOwn(other), other);
        }
    }

    @Test
    void aTableThatCallsAFinishSoGivesNone() {
        String gun = "some:_pack1";
        UnlockProjection p = new UnlockProjection();
        p.acceptTable(UnlockWire.encodeTable(new LookTable(Map.of(), Map.of(
                "walnut", new LookTable.Entry(Set.of(gun, AK, "tacz:m4"), false, 1, 0,
                        Map.of("tacz:m4", new LookTable.Odd("_pack2_walnut", 0)))))));
        p.acceptLooks(views(true, ME, new UnlockRecord.Look("walnut")));
        LookPicks picks = new LookPicks();
        double[] bands = Finish.defaultBandUppers();
        assertEquals("_pack1_walnut", picks.pick(p, ME, gun).id(), "what the gun's name and the look's come to");
        assertNull(picks.finish(p, ME, gun, bands));
        assertEquals("_pack2_walnut", picks.pick(p, ME, "tacz:m4").id());
        assertNull(picks.finish(p, ME, "tacz:m4", bands));
        assertEquals("ak47_walnut", picks.finish(p, ME, AK, bands).id());
    }

    @Test
    void atMostSoManyAreKeptAndLeavingForgetsThem() {
        UnlockProjection p = projection();
        LookPicks picks = new LookPicks();
        for (int i = 0; i < LookPicks.MOST + 100; i++) {
            picks.pick(p, ME, "tacz:gun_" + i);
        }
        assertEquals(LookPicks.MOST, picks.size());
        picks.pick(p, ME, "tacz:gun_" + (LookPicks.MOST + 99));
        assertEquals(LookPicks.MOST + 100, picks.worked(), "the latest is kept");
        picks.clear();
        assertEquals(0, picks.size());
        assertTrue(picks.worked() > 0);
    }
}
