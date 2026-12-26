package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockPools;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the screen does for each look must stay little: a server may have thousands of them. */
class ManyTest {
    /** The mouse going from cell to cell changes what is beside the gun, and nothing is laid out for the other cells. */
    @Test
    void pointingAtACellIsNotTheWholePageAgain() {
        AtomicInteger named = new AtomicInteger();
        Facts facts = Many.facts(900, 300, 4, named);
        ScreenState s = new ScreenState(new PlayServer(facts), Widths.FONT, ScreenState.Last.NONE);
        s.drawn();
        assertTrue(named.get() >= 900, "every look has a cell, which says its name");
        List<Node> cells = s.scene().nodes().stream().filter(n -> n.key().startsWith("look:")
                && n.bottom() < facts.height() - 20).toList();
        assertTrue(cells.size() > 3, cells.size() + " cells");
        s.point(-1, -1, 0);
        s.drawn();
        int laid = s.laidOut();
        for (Node n : cells) {
            named.set(0);
            s.point(n.x() + 4, n.y() + 4, 0);
            s.drawn();
            assertTrue(named.get() < 20, named + " names for one cell");
        }
        assertTrue(s.laidOut() - laid >= cells.size() - 1, "the gun's side says which look it is");
    }

    /** A page kept while only what is pointed at changes is the page that would be laid out. */
    @Test
    void aPageKeptIsThePageLaidOutAnew() {
        for (String number : List.of("01", "02", "04", "21")) {
            Fixture f = Fixture.read(number);
            Explained explained = new Explained(f.facts);
            Pages.Beside kept = new Pages.Beside();
            List<String> looks = new ArrayList<>(List.of("none"));
            looks.addAll(f.facts.view().unlocked().subList(0, 5));
            for (String look : looks) {
                Ui ui = f.ui().hover(look.equals("none") ? null : LooksPage.CELL + look);
                for (Ui at : List.of(ui, ui.search("ak"), ui)) {
                    assertEquals(Pages.scene(f.facts, f.wrap, explained, GunIndex.of(null, f.facts), at),
                            Pages.scene(f.facts, f.wrap, explained, GunIndex.of(null, f.facts), at, kept),
                            number + " " + look + " " + at.search());
                }
            }
        }
    }

    /** How a look is had is what going through all the pools gives. */
    @Test
    void howALookIsHadIsLookedUp() {
        Facts facts = Many.facts(60, 0, 5);
        UnlockPools pools = facts.rules().pools();
        for (int i = 0; i < 60; i++) {
            String look = Many.look(i);
            boolean any = pools.all().values().stream().anyMatch(e -> has(e, look));
            boolean priced = pools.all().values().stream().anyMatch(e -> e.prices() != null && has(e, look));
            assertEquals(any, pools.gives(look));
            assertEquals(priced, pools.creditsGive(look));
        }
        assertEquals(false, pools.gives("elsewhere"));
        assertEquals(false, pools.creditsGive("elsewhere"));
    }

    private static boolean has(UnlockPools.Entry e, String look) {
        return e.pool().looks().values().stream().anyMatch(l -> l.contains(look));
    }
}
