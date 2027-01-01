package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ten as they turn over: each where it stays, and nothing told of one before its turn. */
class TurningTest {
    @Test
    void eachTurnsOverWhereItStays() {
        Fixture f = Fixture.read("11");
        List<Got> got = f.pulls();
        List<Op.Swatch> all = swatches(ResultScenes.ten(f.facts, f.wrap, got, 0, null, false));
        assertEquals(10, all.size());
        for (int turned = 0; turned < 10; turned++) {
            Scene s = ResultScenes.turning(f.facts, f.wrap, got, turned);
            assertEquals(all.subList(0, turned), swatches(s), "turned " + turned);
        }
    }

    @Test
    void nothingIsToldBeforeItsTurn() {
        Fixture f = Fixture.read("11");
        List<Got> got = f.pulls();
        for (int turned = 0; turned < 10; turned++) {
            Scene s = ResultScenes.turning(f.facts, f.wrap, got, turned);
            Set<String> seen = new HashSet<>();
            got.subList(0, turned).forEach(g -> seen.add(f.facts.words().look(g.look())));
            for (Op op : s.drawn(0)) {
                if (op instanceof Op.Text t) {
                    String said = t.runs().get(0).text();
                    for (Got g : got.subList(turned, 10)) {
                        String name = f.facts.words().look(g.look());
                        assertFalse(said.equals(name) && !seen.contains(name), turned + ": " + said);
                    }
                    assertFalse(said.startsWith(f.facts.words().say(Texts.TEN_NEW)), "how many are new");
                }
            }
            assertNull(s.stage());
            assertTrue(s.nodes().size() <= turned && s.nodes().stream().noneMatch(n -> n.key().startsWith("result:")),
                    "nothing to press: " + s.nodes());
        }
    }

    /** A count past the last is still no reason to show the sums: that is the other scene's. */
    @Test
    void theLastTurnsWithTheResult() {
        Fixture f = Fixture.read("11");
        assertEquals(9, swatches(ResultScenes.turning(f.facts, f.wrap, f.pulls(), 10)).size());
    }

    private static List<Op.Swatch> swatches(Scene s) {
        return s.drawn(0).stream().filter(Op.Swatch.class::isInstance).map(Op.Swatch.class::cast).toList();
    }
}
