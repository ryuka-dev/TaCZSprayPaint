package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunPreviewTest {
    private static final UUID ME = new UUID(1, 1);
    private static final String AK = "tacz:ak47";
    private static final List<String> LOOKS = List.of("ash", "birch", "camo", "dusk", "ember", "frost");

    private static LookTable table() {
        Map<String, LookTable.Entry> looks = new HashMap<>();
        for (String look : LOOKS) {
            looks.put(look, new LookTable.Entry(Set.of(AK), false, 1, 0, Map.of()));
        }
        return new LookTable(Map.of(AK, "rifle"), looks);
    }

    /** What a random pick is shown to give before it is chosen is what it gives once it is, in every round. */
    @Test
    void aRandomPickShownAheadIsTheOneThatComes() {
        UnlockWire.Mine mine = new UnlockWire.Mine(Map.of(), Map.of(), LOOKS);
        Set<String> seen = new HashSet<>();
        for (int round = 0; round < 40; round++) {
            // the view as the server sends it while no choice takes from all unlocked: without them
            UnlockProjection.View now = new UnlockProjection.View(round, UnlockWire.Config.NONE, List.of());
            LookPick.Outcome shown = GunPreview.with(ME, now, now.config(), mine, table(), AK,
                    UnlockWire.Layer.TYPE, "rifle", UnlockRecord.Random.UNLOCKED);
            UnlockProjection.View then = new UnlockProjection.View(round, new UnlockWire.Config(List.of(), Map.of(),
                    Map.of("rifle", UnlockRecord.Random.UNLOCKED), null), LOOKS);
            assertEquals(LookPick.explain(then, table(), ME, AK), shown);
            assertEquals(LookPick.Layer.TYPE, shown.layer());
            seen.add(shown.pick().look());
        }
        assertTrue(seen.size() > 1, "rounds differ: " + seen);
    }

    @Test
    void whatIsLeftWhenAChoiceIsClearedIsShownToo() {
        UnlockWire.Mine mine = new UnlockWire.Mine(Map.of(), Map.of(), LOOKS);
        UnlockWire.Config config = new UnlockWire.Config(List.of(), Map.of(AK, UnlockRecord.Plain.PLAIN), Map.of(),
                new UnlockRecord.Look("dusk"));
        UnlockProjection.View view = new UnlockProjection.View(3, config, List.of());
        LookPick.Outcome now = GunPreview.of(ME, view, config, mine, table(), AK);
        assertNull(now.pick());
        assertEquals(LookPick.Layer.GUN, now.layer(), "the gun's own choice is to be drawn as it is");
        LookPick.Outcome cleared = GunPreview.with(ME, view, config, mine, table(), AK, UnlockWire.Layer.GUN, AK, null);
        assertEquals("dusk", cleared.pick().look());
        assertEquals(LookPick.Layer.DEFAULT, cleared.layer());
    }

    @Test
    void nothingIsShownBeforeTheServerHasSentThePlayersOwn() {
        UnlockProjection.View view = new UnlockProjection.View(0, UnlockWire.Config.NONE, List.of());
        assertEquals(LookPick.Outcome.NO_VIEW, GunPreview.of(ME, view, view.config(), null, table(), AK));
        assertEquals(LookPick.Outcome.NO_VIEW, GunPreview.of(ME, null, UnlockWire.Config.NONE,
                new UnlockWire.Mine(Map.of(), Map.of(), List.of()), table(), AK));
    }
}
