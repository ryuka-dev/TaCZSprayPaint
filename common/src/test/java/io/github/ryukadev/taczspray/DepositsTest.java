package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class DepositsTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final DepositBatch.Rate ONE = new DepositBatch.Rate(1, 1);

    /** A scoreboard in memory. */
    static final class Board implements Scores {
        final Map<String, Kind> kinds = new HashMap<>();
        final Map<String, Map<String, Integer>> scores = new HashMap<>();

        @Override
        public Kind kind(String objective) {
            return kinds.getOrDefault(objective, Kind.MISSING);
        }

        @Override
        public void title(String objective, String titleKey, @javax.annotation.Nullable String named) {
            kinds.putIfAbsent(objective, Kind.WRITABLE);
        }

        @Override
        public List<DepositBatch.Row> rows(String objective) {
            List<DepositBatch.Row> rows = new ArrayList<>();
            scores.getOrDefault(objective, Map.of()).forEach((h, v) -> rows.add(new DepositBatch.Row(h, v)));
            return rows;
        }

        @Override
        public Integer get(String holder, String objective) {
            return scores.getOrDefault(objective, Map.of()).get(holder);
        }

        @Override
        public void set(String holder, String objective, int value) {
            scores.computeIfAbsent(objective, o -> new LinkedHashMap<>()).put(holder, value);
        }

        @Override
        public void reset(String holder, String objective) {
            scores.getOrDefault(objective, new HashMap<>()).remove(holder);
        }
    }

    private static Deposits.Outcome plan(Board b, Map<String, Long> known, Map<UUID, UnlockRecord> records) {
        NameIndex names = new NameIndex();
        names.put(A, "Ann", 1);
        return Deposits.plan(b, "kills", ONE, 1, 1_000_000, known,
                h -> Deposits.resolve(h, x -> null, records::containsKey, names),
                id -> Optional.of(records.computeIfAbsent(id, UnlockRecord::empty)));
    }

    @Test
    void aDepositTakesWhatItEntersAndMovesTheCounter() {
        Board b = new Board();
        b.kinds.put("kills", Scores.Kind.WRITABLE);
        b.set("Ann", "kills", 12);
        b.set("Stranger", "kills", 5);
        Map<String, Long> known = new HashMap<>();
        Map<UUID, UnlockRecord> records = new HashMap<>();
        Deposits.Planned p = assertInstanceOf(Deposits.Planned.class, plan(b, known, records));
        assertEquals(1, p.batch());
        Deposits.apply(b, p, known);
        assertEquals(0, b.get("Ann", "kills"));
        assertEquals(5, b.get("Stranger", "kills"));
        assertEquals(1, b.get("kills", Mirror.BATCH));
        assertEquals(Map.of("kills", 1L), known);
        assertEquals(12, p.plan().records().get(A).balance(Wallet.CREDITS));
    }

    @Test
    void aCounterThatWentMissingIsRefusedNotStartedAgain() {
        Board b = new Board();
        b.kinds.put("kills", Scores.Kind.WRITABLE);
        Deposits.Refused r = assertInstanceOf(Deposits.Refused.class, plan(b, Map.of("kills", 7L), new HashMap<>()));
        assertEquals(Deposits.Refusal.COUNTER_MISSING, r.why());
        assertEquals(7, r.last());
        b.set("kills", Mirror.BATCH, 7);
        assertEquals(8, assertInstanceOf(Deposits.Planned.class, plan(b, Map.of("kills", 7L), new HashMap<>())).batch());
        b.set("kills", Mirror.BATCH, 3);
        assertEquals(Deposits.Refusal.COUNTER_BAD,
                assertInstanceOf(Deposits.Refused.class, plan(b, Map.of("kills", 7L), new HashMap<>())).why());
        b.set("kills", Mirror.BATCH, Integer.MAX_VALUE);
        assertEquals(Deposits.Refusal.COUNTER_BAD,
                assertInstanceOf(Deposits.Refused.class, plan(b, Map.of(), new HashMap<>())).why());
    }

    @Test
    void objectivesThatCannotBeDepositedFrom() {
        Board b = new Board();
        assertEquals(Deposits.Refusal.NO_OBJECTIVE, ((Deposits.Refused) plan(b, Map.of(), new HashMap<>())).why());
        b.kinds.put("kills", Scores.Kind.READ_ONLY);
        assertEquals(Deposits.Refusal.READ_ONLY, ((Deposits.Refused) plan(b, Map.of(), new HashMap<>())).why());
        b.kinds.put("kills", Scores.Kind.TRIGGER);
        assertEquals(true, ((Deposits.Planned) plan(b, Map.of(), new HashMap<>())).trigger());
        Mirror.ensure(b, UnlockRules.DEFAULT);
        assertEquals(Deposits.Refusal.OURS, ((Deposits.Refused) Deposits.plan(b, Mirror.CREDITS, ONE, 1, 1, Map.of(),
                h -> null, id -> Optional.empty())).why());
    }

    @Test
    void holdersAreOnlyPlayersThisWorldKnows() {
        NameIndex names = new NameIndex();
        names.put(A, "Ann", 1);
        UUID other = UUID.randomUUID();
        assertEquals(new DepositBatch.Player(A), Deposits.resolve("Ann", x -> null, id -> false, names));
        assertEquals(new DepositBatch.Player(A), Deposits.resolve(A.toString(), x -> null, id -> false, names));
        assertInstanceOf(DepositBatch.Unknown.class, Deposits.resolve(other.toString(), x -> null, id -> false, names));
        assertEquals(new DepositBatch.Player(other), Deposits.resolve(other.toString(), x -> null, id -> true, names));
        assertInstanceOf(DepositBatch.Unknown.class, Deposits.resolve("ann", x -> null, id -> false, names));
        assertEquals(new DepositBatch.Player(other), Deposits.resolve("ann", x -> "ann".equals(x) ? other : null,
                id -> false, names));
    }

    @Test
    void theWorldsFileReadsBack() {
        Map<String, Long> known = new LinkedHashMap<>(Map.of("kills", 3L));
        known.put("votes.daily", 12L);
        assertEquals(known, Deposits.parseKnown(Deposits.formatKnown(known) + "bad\nx\t-1\n\tz\n"));
        assertNull(Deposits.parseKnown("").get("kills"));
    }

    @Test
    void theMirrorShowsOnlyWhereTheNameIsTheirs() {
        Board b = new Board();
        NameIndex names = new NameIndex();
        UUID other = UUID.randomUUID();
        names.put(A, "Foo", 1);
        names.put(other, "Foo", 2);
        UnlockRecord r = UnlockRecord.empty(A).withName("Foo").withBalance(Wallet.CREDITS, 5_000_000_000L);
        Mirror.show(b, names, r, false);
        assertNull(b.get("Foo", Mirror.CREDITS));
        Mirror.show(b, names, r, true);
        assertEquals(Integer.MAX_VALUE, b.get("Foo", Mirror.CREDITS));
        Mirror.renamed(b, names, "Foo", A);
        assertEquals(Integer.MAX_VALUE, b.get("Foo", Mirror.CREDITS));
        Mirror.renamed(b, names, "Foo", other);
        assertNull(b.get("Foo", Mirror.CREDITS));
    }
}
