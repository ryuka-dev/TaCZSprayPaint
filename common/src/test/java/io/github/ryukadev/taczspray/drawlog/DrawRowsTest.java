package io.github.ryukadev.taczspray.drawlog;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.UnlockDraw;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.Wallet;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawRowsTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final DrawRows.Who WHO = new DrawRows.Who(A, "a", DrawRows.UNLOCK, DrawRows.PLAYER);

    @Test
    void aTenWithCreditsIsTenRowsAndTheBalanceOnTheFirst() {
        UnlockRecord before = UnlockRecord.empty(A).withBalance(Wallet.CREDITS, 1000);
        UnlockRecord after = before.withBalance(Wallet.CREDITS, 100).unlock("tiger");
        List<UnlockDraw.Pull> pulls = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            pulls.add(new UnlockDraw.Pull(i == 0 ? "tiger" : "walnut", i == 0 ? 5 : 1, i == 0, i == 0 ? 0 : 1,
                    i == 0, UnlockDraw.Applied.NONE));
        }
        List<Row> rows = DrawRows.told(WHO, Payment.CREDITS_TEN, false, "plain", pulls, before, after, l -> 1, null, null);
        assertEquals(10, rows.size());
        Row first = rows.get(0);
        assertEquals(-900, first.number(DrawLogFormat.CREDITS, 0));
        assertEquals(100, first.number(DrawLogFormat.CREDITS_AFTER, -1));
        assertTrue(first.flag(DrawLogFormat.NEW));
        assertTrue(first.flag(DrawLogFormat.PITY));
        assertEquals("5", first.get(DrawLogFormat.GRADE));
        assertFalse(rows.get(1).has(DrawLogFormat.CREDITS));
        assertEquals("1", rows.get(1).get(DrawLogFormat.OWED));
        assertEquals("9", rows.get(9).get(DrawLogFormat.SLOT));
        assertFalse(first.has(DrawLogFormat.FREE));
    }

    @Test
    void whatTheLogDoesNotKeepMakesNoRow() {
        UnlockRecord r = UnlockRecord.empty(A).withBalance(Wallet.CREDITS, 10);
        assertEquals(List.of(), DrawRows.told(WHO, Payment.ADMIN, false, "", List.of(), r, r.nextRound(), l -> 1,
                null, null));
        assertEquals(List.of(), DrawRows.told(WHO, Payment.DEPOSIT, false, "", List.of(), r,
                r.withBalance(Wallet.CREDITS, 20), l -> 1, null, null));
    }

    @Test
    void anAdminsChangeSaysWhatMoved() {
        UnlockRecord before = UnlockRecord.empty(A).unlock("old");
        UnlockRecord after = before.withBalance(Wallet.PIGMENT, 50).unlock("x").unlock("y").lock("old");
        List<Row> rows = DrawRows.told(WHO, Payment.API, false, "", List.of(), before, after, l -> 3, "shop\tline", null);
        assertEquals(List.of(Kind.BALANCE, Kind.UNLOCK, Kind.LOCK), rows.stream().map(Row::kind).toList());
        assertEquals(50, rows.get(0).number(DrawLogFormat.PIGMENT, 0));
        assertEquals("shop\tline", rows.get(0).get(DrawLogFormat.NOTE));
        assertEquals("*", rows.get(1).get(DrawLogFormat.LOOK));
        assertEquals("2 patterns", rows.get(1).get(DrawLogFormat.NOTE));
        assertEquals("old", rows.get(2).get(DrawLogFormat.LOOK));
    }

    @Test
    void aRefundGoesWithItsDraw() {
        UnlockRecord before = UnlockRecord.empty(A);
        UnlockRecord after = before.withBalance(Wallet.PIGMENT, 4);
        List<Row> rows = DrawRows.told(WHO, Payment.REFUND, false, "plain", List.of(), before, after, l -> 1, null,
                "17");
        assertEquals(Kind.REFUND, rows.get(0).kind());
        assertEquals("17", rows.get(0).get(DrawLogFormat.REF));
        assertEquals(4, rows.get(0).number(DrawLogFormat.PIGMENT, 0));
        assertEquals(new Paid(Payment.ADMIN, "cmd:machine", false, null, null), Paid.admin("machine"));
    }

    @Test
    void anExchangeForAPatternNamesIt() {
        UnlockRecord before = UnlockRecord.empty(A).withBalance(Wallet.PIGMENT, 100);
        UnlockRecord after = before.withBalance(Wallet.PIGMENT, 50).unlock("tiger");
        Row r = DrawRows.told(WHO, Payment.PIGMENT, false, "plain", List.of(), before, after, l -> 3, null, null).get(0);
        assertEquals(Kind.EXCHANGE, r.kind());
        assertEquals("tiger", r.get(DrawLogFormat.LOOK));
        assertEquals("3", r.get(DrawLogFormat.GRADE));
        assertEquals(-50, r.number(DrawLogFormat.PIGMENT, 0));
    }

    @Test
    void aCaseIsTenRowsUnderItsNonceAndThePickReplacesTheOld() {
        DrawRows.Who who = new DrawRows.Who(A, "a", DrawRows.SPRAY, DrawRows.PLAYER);
        Finish old = new Finish("ak47_tiger", "tiger", 4, 2, 0.1, 7, 8);
        List<Finish> ten = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ten.add(new Finish("ak47_walnut", "walnut", 1, 1, 0.0312345678, i, 9));
        }
        String ref = DrawRows.ref(0xabcL);
        List<Row> rows = DrawRows.sprayed(who, Payment.CASE, true, "tacz:ak47", "plain", ten, old, ref);
        assertEquals(10, rows.size());
        assertTrue(rows.stream().allMatch(r -> r.get(DrawLogFormat.REF).equals("tabc")));
        assertFalse(rows.get(0).has(DrawLogFormat.REPLACED));
        assertEquals("0.031235", rows.get(0).get(DrawLogFormat.WEAR));
        assertEquals("0/9", rows.get(0).get(DrawLogFormat.NOS));
        assertTrue(rows.get(0).flag(DrawLogFormat.FREE));
        Row pick = DrawRows.picked(who, "tacz:ak47", ten.get(3), 3, ref, old);
        assertEquals("tiger:4:0.1", pick.get(DrawLogFormat.REPLACED));
        assertEquals("3", pick.get(DrawLogFormat.SLOT));
    }

    /** None of the ten: a pick that names none, under the same nonce. It is no payment and no finish anyone got. */
    @Test
    void aTenTurnedDownIsAPickOfNothing() {
        DrawRows.Who who = new DrawRows.Who(A, "a", DrawRows.SPRAY, DrawRows.PLAYER);
        Finish old = new Finish("ak47_tiger", "tiger", 4, 2, 0.1, 7, 8);
        Row kept = DrawRows.kept(who, "tacz:ak47", DrawRows.ref(0xabcL), old);
        assertEquals(Kind.PICK, kept.kind());
        assertEquals("tabc", kept.get(DrawLogFormat.REF));
        assertEquals("tacz:ak47", kept.get(DrawLogFormat.GUN));
        assertEquals("tiger:4:0.1", kept.get(DrawLogFormat.REPLACED));
        assertFalse(kept.has(DrawLogFormat.LOOK) || kept.has(DrawLogFormat.GRADE) || kept.has(DrawLogFormat.SLOT));
        assertFalse(DrawRows.kept(who, "tacz:ak47", "t1", null).has(DrawLogFormat.REPLACED));
        Tally tally = new Tally();
        tally.add(kept, 1);
        assertEquals(1, tally.rows);
        assertEquals(0, tally.paymentCount());
        for (long grade : tally.grades) {
            assertEquals(0, grade);
        }
        assertEquals(new Needs(true, false, false, true), Needs.of(kept, false), "the gun's tag changed");
    }
}
