package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DepositBatchTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final DepositBatch.Rate ONE = new DepositBatch.Rate(1, 1);

    private static Function<String, DepositBatch.Who> names(Map<String, UUID> known) {
        return h -> known.containsKey(h) ? new DepositBatch.Player(known.get(h))
                : new DepositBatch.Unknown(DepositBatch.Skip.NOT_A_PLAYER);
    }

    private static Function<UUID, Optional<UnlockRecord>> records(Map<UUID, UnlockRecord> rs) {
        return id -> Optional.of(rs.computeIfAbsent(id, UnlockRecord::empty));
    }

    @Test
    void ratesReadBothWays() {
        assertEquals(new DepositBatch.Rate(1, 10), DepositBatch.Rate.parse("1:10"));
        assertEquals(new DepositBatch.Rate(50, 1), DepositBatch.Rate.parse(" 50 : 1 "));
        for (String bad : List.of("1", "0:1", "1:0", "a:b", "1:2:3", "-1:1", "1000001:1")) {
            assertThrows(IllegalArgumentException.class, () -> DepositBatch.Rate.parse(bad), bad);
        }
    }

    @Test
    void onlyWhatIsUsedIsTakenAndTheRestWaits() {
        Map<UUID, UnlockRecord> rs = new HashMap<>();
        DepositBatch.Plan p = DepositBatch.plan(List.of(new DepositBatch.Row("Ann", 125), new DepositBatch.Row("Bob", 30)),
                "kills", 1, new DepositBatch.Rate(50, 3), 1, 1_000_000, names(Map.of("Ann", A, "Bob", B)), records(rs));
        // 125 points at 50:3 is two lots: 100 points taken, 6 credits; Bob's 30 is not one lot and loses nothing
        assertEquals(Map.of("Ann", 100), p.take());
        assertEquals(Map.of(A, 6L), p.entered());
        assertEquals(6, p.records().get(A).balance(Wallet.CREDITS));
        assertEquals(1L, p.records().get(A).batches().get("kills"));
        assertEquals(1, p.skipped().get(DepositBatch.Skip.TOO_LITTLE));
    }

    @Test
    void theMostPerDepositAndAFullBalanceLeaveTheRestInTheScore() {
        Map<UUID, UnlockRecord> rs = new HashMap<>();
        rs.put(A, UnlockRecord.empty(A).withBalance(Wallet.CREDITS, UnlockRecord.MOST - 5));
        DepositBatch.Plan p = DepositBatch.plan(List.of(new DepositBatch.Row("Ann", 100), new DepositBatch.Row("Bob", 100)),
                "kills", 1, ONE, 1, 40, names(Map.of("Ann", A, "Bob", B)), records(rs));
        assertEquals(Map.of("Ann", 5, "Bob", 40), p.take());
        assertEquals(UnlockRecord.MOST, p.records().get(A).balance(Wallet.CREDITS));
    }

    @Test
    void linesOfOnePlayerAreEnteredOnce() {
        // a renamed player's old line, and their UUID's: one deposit, the points taken from each line in turn
        UUID[] who = {A};
        DepositBatch.Plan p = DepositBatch.plan(List.of(new DepositBatch.Row("OldAnn", 7), new DepositBatch.Row("Ann", 5),
                        new DepositBatch.Row(A.toString(), 3)), "kills", 4, new DepositBatch.Rate(2, 1), 1, 1_000_000,
                h -> new DepositBatch.Player(who[0]), records(new HashMap<>()));
        assertEquals(Map.of(A, 7L), p.entered());
        assertEquals(Map.of("OldAnn", 7, "Ann", 5, A.toString(), 2), p.take());
    }

    @Test
    void aBatchEnteredBeforeARollbackIsTakenNotEnteredEvenBelowTheMinimum() {
        Map<UUID, UnlockRecord> rs = new HashMap<>();
        rs.put(A, UnlockRecord.empty(A).withBatch("kills", 5).withBalance(Wallet.CREDITS, 20));
        DepositBatch.Plan p = DepositBatch.plan(List.of(new DepositBatch.Row("Ann", 5)), "kills", 5, ONE, 10, 1_000_000,
                names(Map.of("Ann", A)), records(rs));
        assertEquals(Map.of("Ann", 5), p.take());
        assertEquals(Map.of(A, 5L), p.seen());
        assertTrue(p.records().isEmpty());
        assertEquals(1, p.skipped().get(DepositBatch.Skip.SEEN));
    }

    @Test
    void fakePlayersUnknownsAndRecordsThatCannotChangeLoseNothing() {
        DepositBatch.Plan p = DepositBatch.plan(List.of(new DepositBatch.Row("#taczspray.batch", 9),
                        new DepositBatch.Row("Nobody", 9), new DepositBatch.Row("Ann", 9), new DepositBatch.Row("Bob", 0)),
                "kills", 1, ONE, 1, 1_000_000, names(Map.of("Ann", A, "Bob", B)), id -> Optional.empty());
        assertTrue(p.take().isEmpty());
        assertEquals(1, p.skipped().get(DepositBatch.Skip.NOT_A_PLAYER));
        assertEquals(1, p.skipped().get(DepositBatch.Skip.UNAVAILABLE));
        assertNull(p.skipped().get(DepositBatch.Skip.TOO_LITTLE));
    }

    @Test
    void theReasonsForLeavingLinesAloneAreCountedApart() {
        Map<UUID, UnlockRecord> rs = new HashMap<>();
        rs.put(A, UnlockRecord.empty(A).withBatch("kills", 5));
        DepositBatch.Plan p = DepositBatch.plan(List.of(new DepositBatch.Row("Bob", 3), new DepositBatch.Row("Zoe", 9),
                        new DepositBatch.Row("Max", 9), new DepositBatch.Row("Ann", 9), new DepositBatch.Row("Twin", 9)),
                "kills", 5, ONE, 5, 1_000_000, h -> h.equals("Twin")
                        ? new DepositBatch.Unknown(DepositBatch.Skip.AMBIGUOUS)
                        : names(Map.of("Ann", A, "Bob", B)).apply(h), records(rs));
        // Ann's points are taken (a rollback), so hers is not a line left alone
        assertEquals(1, p.skipped().get(DepositBatch.Skip.SEEN));
        assertEquals("{NOT_A_PLAYER=2, AMBIGUOUS=1, TOO_LITTLE=1}", p.leftAlone().toString());
        assertEquals("taczspray.unlock.deposit.skip.too_little", DepositBatch.Skip.TOO_LITTLE.key());
    }

    @Test
    void theBatchNumber() {
        assertEquals(1L, DepositBatch.nextBatch(null, false));
        assertNull(DepositBatch.nextBatch(null, true));
        assertEquals(8L, DepositBatch.nextBatch(7, true));
        assertNull(DepositBatch.nextBatch(-3, true));
        assertThrows(IllegalArgumentException.class, () -> DepositBatch.plan(List.of(), "", 1, ONE, 1, 1,
                h -> null, id -> Optional.empty()));
    }
}
