package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What clicks and keys do, and what they do not. */
class ScreenStateTest {
    private static final String GUN = "tacz:ak47";
    private static final int LATER = ScreenState.GUARD;

    private long now = 1_000_000;

    private static PlayServer player() {
        return new PlayServer(Fixture.read("01"));
    }

    private ScreenState open(PlayServer server) {
        return new ScreenState(server, Widths.FONT, ScreenState.Last.NONE);
    }

    /** Clicks a node's middle, as a mouse would, scrolled to where it is seen. */
    private boolean click(ScreenState s, String key) {
        Node n = s.scene().node(key);
        assertNotNull(n, key + " is not there");
        s.cursor().scrollTo(s.scene().into(n, s.scroll()));
        return s.click(n.x() + n.w() / 2, n.y() + n.h() / 2 - (n.moving() ? s.scroll() : 0), now);
    }

    private static Chosen own(PlayServer server) {
        return Chosen.of(server.record.guns().get(GUN));
    }

    // --- previews

    @Test
    void aLookIsPreviewedAndThenApplied() {
        PlayServer server = player();
        ScreenState s = open(server);
        assertEquals(GUN, s.ui().gun());
        click(s, "look:waves");
        assertEquals(List.of(), server.asked);
        assertEquals("waves", s.scene().stage().pick().look());
        click(s, "layer:gun");
        assertEquals(List.of("choose GUN " + GUN + " LOOK waves"), server.asked);
        assertNull(s.ui().preview());
        assertEquals("waves", s.scene().stage().pick().look());
    }

    @Test
    void theSameLookClickedAgainStaysPreviewed() {
        ScreenState s = open(player());
        click(s, "look:waves");
        int laid = s.laidOut();
        now += ScreenState.DOUBLE;
        click(s, "look:waves");
        assertEquals(Chosen.look("waves"), s.ui().preview());
        assertEquals(laid, s.laidOut());
    }

    // --- a double click

    /** Where a node's middle is on the screen, scrolled to where it is seen: a mouse stays there. */
    private static double[] middle(ScreenState s, String key) {
        Node n = s.scene().node(key);
        assertNotNull(n, key + " is not there");
        s.cursor().scrollTo(s.scene().into(n, s.scroll()));
        return new double[]{n.x() + n.w() / 2, n.y() + n.h() / 2 - (n.moving() ? s.scroll() : 0)};
    }

    /** Points at it, scrolled to where it is seen. */
    private void see(ScreenState s, String key) {
        double[] at = middle(s, key);
        s.point(at[0], at[1], now);
    }

    @Test
    void aLookClickedTwiceIsPutOnTheGun() {
        PlayServer server = player();
        ScreenState s = open(server);
        double[] at = middle(s, "look:waves");
        assertTrue(s.click(at[0], at[1], now));
        now += ScreenState.DOUBLE - 1;
        assertTrue(s.click(at[0] + 3, at[1] - 3, now));
        assertEquals(List.of("choose GUN " + GUN + " LOOK waves"), server.asked);
        assertNull(s.ui().preview());
        // a third with them does not begin a preview again, nor take away what was put on
        now += ScreenState.GUARD - 1;
        assertFalse(s.click(at[0], at[1], now));
        assertNull(s.ui().preview());
        assertEquals(1, server.asked.size());
        now += 1;
        assertTrue(s.click(at[0], at[1], now));
        assertEquals(Chosen.look("waves"), s.ui().preview());
    }

    /** The first click scrolls the page until the whole cell is seen: the second is on another cell by then. */
    @Test
    void theSecondClickIsForTheSameLookThoughThePageMoved() {
        int moved = 0;
        for (String key : open(player()).scene().nodes().stream().map(Node::key)
                .filter(k -> k.startsWith(LooksPage.CELL)).toList()) {
            PlayServer server = player();
            ScreenState s = open(server);
            String look = key.substring(LooksPage.CELL.length());
            Node n = s.scene().node(key);
            // just enough of it to be clicked, at the bottom
            Scene.Scroll page = s.scene().scroll();
            s.cursor().scrollTo((int) (n.y() + 6 - page.top() - page.view()));
            double x = n.x() + n.w() / 2;
            double y = n.y() + 3 - s.scroll();
            int before = s.scroll();
            if (s.scene().at(x, y, before) != n) {
                continue;
            }
            s.click(x, y, now);
            moved += s.scroll() != before && s.scene().at(x, y, s.scroll()) != s.scene().node(key) ? 1 : 0;
            boolean can = s.scene().node("layer:gun").act().kind() == Act.Kind.APPLY
                    && s.scene().node("layer:gun").enabled();
            now += 100;
            s.click(x, y, now);
            assertEquals(can ? 1 : 0, server.asked.size(), key + ": " + server.asked);
            if (can) {
                assertTrue(server.asked.get(0).startsWith("choose GUN " + GUN), server.asked.get(0));
                assertTrue(server.asked.get(0).contains(look.equals("!") ? "PLAIN" : look), server.asked.get(0));
            } else {
                assertEquals(Chosen.look(look), s.ui().preview());
            }
            now += LATER;
        }
        assertTrue(moved > 3, "the page moved from under " + moved + " of them");
    }

    @Test
    void twoClicksThatAreNoDoubleOnePutNothingOn() {
        PlayServer server = player();
        ScreenState s = open(server);
        double[] at = middle(s, "look:waves");
        s.click(at[0], at[1], now);
        now += ScreenState.DOUBLE;
        s.click(at[0], at[1], now);
        assertEquals(Chosen.look("waves"), s.ui().preview());
        // elsewhere, the wheel in between, the preview ended in between
        s.click(at[0] + 6, at[1], now);
        s.click(at[0], at[1], now);
        s.wheel(0, now);
        s.click(at[0], at[1], now);
        s.back(now);
        s.click(at[0], at[1], now);
        assertEquals(List.of(), server.asked);
    }

    @Test
    void aLookNotHadIsNotUnlockedByADoubleClick() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        String look = lacked(server, 1);
        double[] at = middle(s, "look:" + look);
        for (int k = 0; k < 5; k++) {
            s.click(at[0], at[1], now);
            now += 50;
        }
        assertEquals(List.of(), server.asked);
        assertNull(s.ui().box());
        assertEquals(Chosen.look(look), s.ui().preview());
    }

    /** What others are sent of it is said once it is previewed, and is to be read: only its button puts it on. */
    @Test
    void aRandomPickOfAllIsNotPutOnBeforeWhatItSendsIsSaid() {
        PlayServer server = player();
        ScreenState s = open(server);
        assertFalse(server.facts().alone());
        double[] at = middle(s, "random:unlocked");
        s.click(at[0], at[1], now);
        s.click(at[0], at[1], now);
        assertEquals(List.of(), server.asked);
        assertNotNull(s.scene().node("looks:privacy"));
        now += LATER;
        for (int k = 0; k < 6; k++) {
            s.click(at[0], at[1], now);
        }
        assertEquals(List.of(), server.asked, "with its button alone");
    }

    /** Whatever moves the page, or turns it, ends what the click before may have begun. */
    @Test
    void aPageTurnedBetweenTwoClicksMakesThemTwo() {
        for (int how = 0; how < 3; how++) {
            PlayServer server = player();
            ScreenState s = open(server);
            double[] at = middle(s, "look:waves");
            s.click(at[0], at[1], now);
            switch (how) {
                case 0 -> s.edge(true, now);
                case 1 -> s.page(1, now);
                default -> {
                    s.tab(1, now);
                    s.tab(0, now);
                }
            }
            s.click(at[0], at[1], now);
            assertEquals(List.of(), server.asked, "way " + how);
            now += LATER;
        }
        // nor is one there passed over, as another right after what was put on is
        PlayServer server = player();
        ScreenState s = open(server);
        double[] at = middle(s, "look:waves");
        s.click(at[0], at[1], now);
        s.click(at[0], at[1], now);
        assertEquals(1, server.asked.size());
        s.click(at[0], at[1], now);
        assertNull(s.ui().preview());
        s.tab(1, now);
        s.tab(0, now);
        s.click(at[0], at[1], now);
        assertNotNull(s.ui().preview());
    }

    // --- the keys for what a click does

    @Test
    void theStarKeyIsForWhatIsLookedAt() {
        PlayServer server = player();
        ScreenState s = open(server);
        boolean had = server.record.favorites().contains("waves");
        s.point(0, 0, now);
        assertFalse(s.star(now), "nothing is looked at");
        see(s, "look:waves");
        assertTrue(s.star(now));
        assertEquals(!had, server.record.favorites().contains("waves"));
        // on its star the same; on the gun as it is, and on a look not had, nothing, whatever is previewed
        see(s, "star:waves");
        assertTrue(s.star(now));
        assertEquals(had, server.record.favorites().contains("waves"));
        click(s, "look:waves");
        List<String> asked = List.copyOf(server.asked);
        see(s, "look:!");
        assertFalse(s.star(now));
        see(s, "look:" + lacked(server, 1));
        assertFalse(s.star(now));
        assertEquals(asked, server.asked);
        // the mouse still where it clicked: what is under it, though the focus went elsewhere, or another is previewed
        now += LATER;
        double[] sakura = middle(s, "look:sakura");
        s.point(sakura[0], sakura[1], now);
        s.click(sakura[0], sakura[1], now);
        s.click(sakura[0], sakura[1], now);
        assertNull(s.ui().preview(), "put on");
        boolean liked = server.record.favorites().contains("sakura");
        assertTrue(s.star(now));
        assertEquals(!liked, server.record.favorites().contains("sakura"));
        now += LATER;
        click(s, "look:waves");
        double[] star = middle(s, "star:sakura");
        s.point(star[0], star[1], now);
        s.click(star[0], star[1], now);
        assertEquals(liked, server.record.favorites().contains("sakura"));
        assertTrue(s.star(now));
        assertEquals(!liked, server.record.favorites().contains("sakura"));
        assertEquals("waves", s.ui().preview().look());
        // on no cell, the one previewed
        s.point(0, 0, now);
        assertTrue(s.star(now));
        assertEquals(!had, server.record.favorites().contains("waves"));
    }

    @Test
    void theStarKeySaysWhenThereIsNoRoom() {
        PlayServer server = player();
        List<String> many = new java.util.ArrayList<>();
        for (int k = 0; k < UnlockRecord.MAX_FAVORITES; k++) {
            many.add("some_" + k);
        }
        for (String look : many) {
            server.record = server.record.unlock(look);
        }
        server.record = server.record.withFavorites(many);
        ScreenState s = open(server);
        s.point(0, 0, now);
        see(s, "look:waves");
        assertFalse(s.star(now));
        assertEquals(List.of(), server.asked);
        assertEquals(Texts.NOTE_FAVORITES_FULL, ((Ui.Note.Told) s.ui().note()).key());
        assertNotNull(s.takeSaid());
    }

    @Test
    void aTabByItsPlace() {
        ScreenState s = open(PlayServer.rich(Fixture.read("01")));
        s.tab(2, now);
        assertEquals(Tab.DRAW, s.ui().tab());
        click(s, "draw:trade");
        s.tab(0, now);
        assertEquals(Tab.DRAW, s.ui().tab(), "not under a box");
        assertFalse(s.edge(true, now));
        s.back(now);
        s.tab(3, now);
        s.tab(-1, now);
        assertEquals(Tab.DRAW, s.ui().tab());
        s.tab(1, now);
        assertEquals(Tab.GUNS, s.ui().tab());
    }

    @Test
    void toTheTopAndToTheEnd() {
        ScreenState s = open(player());
        assertTrue(s.edge(true, now));
        assertEquals(s.scene().scroll().most(), s.scroll());
        assertNull(s.focused(), "the focus goes along only when it is on what scrolls");
        s.cursor().focus(s.scene().node("look:waves"));
        assertTrue(s.edge(true, now));
        assertEquals(s.scene().scroll().most(), s.scroll());
        List<Node> moving = s.scene().nodes().stream()
                .filter(n -> n.moving() && n.role() != Node.Role.STAR).toList();
        assertEquals(moving.get(moving.size() - 1), s.focused());
        assertTrue(s.edge(false, now));
        assertEquals(0, s.scroll());
        assertEquals(moving.get(0), s.focused());
        assertTrue(s.scene().seen(s.focused(), 0));
    }

    @Test
    void pointingAtALookShowsItUntilOneIsPreviewed() {
        ScreenState s = open(player());
        String shown = s.scene().stage().pick().look();
        s.point(0, 0, now);
        point(s, "look:waves");
        assertEquals("waves", s.scene().stage().pick().look());
        assertNull(s.ui().preview());
        assertEquals(Act.Kind.CLEAR, s.scene().node("layer:gun").act().kind());
        s.point(0, 0, now);
        assertEquals(shown, s.scene().stage().pick().look());
        click(s, "look:waves");
        point(s, "look:sakura");
        assertEquals("waves", s.scene().stage().pick().look());
    }

    private void point(ScreenState s, String key) {
        Node n = s.scene().node(key);
        s.point(n.x() + n.w() / 2, n.y() + n.h() / 2 - (n.moving() ? s.scroll() : 0), now);
    }

    @Test
    void theFocusShowsALookAsTheMouseDoes() {
        ScreenState s = open(player());
        s.cursor().focus(s.scene().node("look:!"));
        assertTrue(s.go(Sweep.Way.RIGHT, now));
        String look = s.focused().key().substring(LooksPage.CELL.length());
        assertEquals(look, s.scene().stage().pick().look());
        assertNull(s.ui().preview());
    }

    @Test
    void whoeverMovesTheFocusItselfIsToldWhereItWouldGo() {
        ScreenState s = open(player());
        s.cursor().focus(s.scene().node("look:!"));
        for (Sweep.Way way : Sweep.Way.values()) {
            String from = s.focused().key();
            int scroll = s.scroll();
            Node to = s.toward(way);
            assertEquals(from, s.focused().key());
            assertEquals(scroll, s.scroll());
            if (to != null) {
                s.focus(to.key(), now);
                assertEquals(to.key(), s.focused().key());
                assertEquals(s.focused(), s.looked());
            }
        }
        String at = s.focused().key();
        s.focus("no such thing", now);
        assertEquals(at, s.focused().key());
    }

    @Test
    void whatEndsAPreview() {
        ScreenState s = open(player());
        click(s, "look:waves");
        assertTrue(s.back(now));
        assertNull(s.ui().preview());
        assertFalse(s.back(now));

        click(s, "look:waves");
        click(s, "stage:leave");
        assertNull(s.ui().preview());

        click(s, "look:waves");
        click(s, "tab:guns");
        assertNull(s.ui().preview());
        click(s, "tab:looks");
        assertNull(s.ui().preview());

        click(s, "look:waves");
        click(s, "layer:default");
        assertNull(s.ui().preview());
    }

    @Test
    void anotherGunForThePreviewKeepsIt() {
        PlayServer server = player();
        ScreenState s = open(server);
        String look = server.facts().table().looks().entrySet().stream()
                .filter(e -> !e.getValue().guns().contains(GUN) && server.record.has(e.getKey()))
                .map(Map.Entry::getKey).findFirst().orElseThrow();
        click(s, "look:" + look);
        assertFalse(s.scene().node("layer:gun").enabled());
        click(s, "stage:other");
        assertEquals(Chosen.look(look), s.ui().preview());
        assertTrue(server.facts().table().on(look, s.ui().gun()));
        assertTrue(s.scene().node("layer:gun").enabled());
    }

    // --- the layers

    /** The second click of a double one on "apply" is on "clear" by then. */
    @Test
    void whatWasJustAppliedIsNotClearedByTheSameClick() {
        PlayServer server = player();
        ScreenState s = open(server);
        click(s, "look:waves");
        assertTrue(click(s, "layer:gun"));
        assertEquals(Act.Kind.CLEAR, s.scene().node("layer:gun").act().kind());
        now += LATER - 1;
        assertFalse(click(s, "layer:gun"));
        s.cursor().focus(s.scene().node("layer:gun"));
        assertFalse(s.press(true, now));
        assertEquals(Chosen.look("waves"), own(server));
        now += 1;
        assertTrue(click(s, "layer:gun"));
        assertNull(own(server));
    }

    /** It counts from when the button changes, which may be long after the click when the server is slow. */
    @Test
    void theWaitBeginsWhenTheButtonChanges() {
        PlayServer server = player();
        ScreenState s = open(server);
        click(s, "layer:gun");
        assertFalse(s.scene().node("layer:gun").enabled(), "there is nothing left to clear");
        now += 10_000;
        s.update(now);
        // the choice comes by another way, a command say
        click(s, "look:waves");
        server.record = server.record.withGun(GUN, new UnlockRecord.Look("waves"));
        s.update(now);
        now += 5_000;
        s.back(now);
        assertFalse(click(s, "layer:gun"));
        now += LATER;
        assertTrue(click(s, "layer:gun"));
    }

    @Test
    void theGunAsItIs() {
        PlayServer server = player();
        ScreenState s = open(server);
        click(s, "look:!");
        assertFalse(click(s, "layer:type"));
        assertFalse(click(s, "layer:default"));
        assertEquals(List.of(), server.asked);
        assertTrue(click(s, "layer:gun"));
        assertEquals(UnlockRecord.Plain.PLAIN, server.record.guns().get(GUN));
        assertNull(s.scene().stage().pick());
        now += LATER;
        click(s, "layer:gun");
        assertNull(server.record.guns().get(GUN));
    }

    @Test
    void aChoiceForMoreGunsSaysWhyThisOneDoesNotShowIt() {
        PlayServer server = player();
        ScreenState s = open(server);
        click(s, "look:waves");
        click(s, "layer:type");
        assertNotNull(s.scene().node(Notes.CLEAR));
        assertNotNull(s.takeSaid());
        now += LATER;
        click(s, Notes.CLEAR);
        assertNull(own(server));
        assertEquals("waves", s.scene().stage().pick().look());
        assertNull(s.scene().node(Notes.NOTE));
    }

    // --- spending

    @Test
    void aLookIsUnlockedAfterBeingAskedAbout() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        String look = lacked(server, 1);
        long price = server.rules.price(look);
        click(s, "look:" + look);
        click(s, "stage:unlock");
        assertEquals(Dialogs.NO, s.focused().key());
        assertEquals(List.of(), server.asked);
        click(s, Dialogs.YES);
        assertEquals(List.of("unlock " + look + " " + price), server.asked);
        assertFalse(click(s, Dialogs.YES));
        s.ended(server.answer(), now);
        assertNull(s.ui().box());
        // the preview stays, and what it can now be put on
        assertEquals(Chosen.look(look), s.ui().preview());
        assertTrue(s.scene().node("layer:gun").enabled());
        assertNotNull(s.scene().node(Notes.NOTE));
        assertEquals(1, server.asked.size());
    }

    /** The player of picture 06 before the exchange: nothing yet that goes on every gun. */
    private static PlayServer beginner() {
        PlayServer server = new PlayServer(Fixture.read("06"));
        server.record = UnlockRecord.empty(server.record.player()).unlock("amethyst")
                .withGun(GUN, new UnlockRecord.Look("amethyst"))
                .withBalance(Wallet.CREDITS, 240).withBalance(Wallet.PIGMENT, 640);
        return server;
    }

    private void unlock(PlayServer server, ScreenState s, String look) {
        click(s, "look:" + look);
        click(s, "stage:unlock");
        click(s, Dialogs.YES);
        s.ended(server.answer(), now);
        assertEquals(new Ui.Note.Unlocked(look), s.ui().note());
    }

    @Test
    void aLookUnlockedIsPutOnNothingAndStaysPreviewed() {
        PlayServer server = beginner();
        ScreenState s = open(server);
        assertEquals("tacz:m1911", s.ui().gun());
        unlock(server, s, "violetscale");
        assertNull(server.record.fallback());
        assertEquals(beginner().record.guns(), server.record.guns());
        assertEquals(Chosen.look("violetscale"), s.ui().preview());
        assertEquals(server.facts().words().say(Texts.NOTE_BOUGHT, server.facts().words().look("violetscale")),
                s.scene().node(Notes.NOTE).speech());
    }

    @Test
    void aLookThatOnlyChancePicksIsStillPreviewed() {
        PlayServer server = beginner();
        UnlockRecord.Choice chance = new PlayServer(Fixture.read("26")).record.types().get("pistol");
        server.record = server.record.withFallback(chance);
        ScreenState s = open(server);
        // the only one had that goes on this gun, so chance picks it
        unlock(server, s, "violetscale");
        assertEquals(chance, server.record.fallback());
        assertEquals(Chosen.look("violetscale"), s.ui().preview());
    }

    @Test
    void aLookUnlockedIsStillPreviewedOnAGunThatIsPainted() {
        PlayServer server = beginner();
        server.painted = Map.of("tacz:m1911", "gold");
        ScreenState s = open(server);
        unlock(server, s, "violetscale");
        assertEquals(Chosen.look("violetscale"), s.ui().preview());
    }

    private static String lacked(PlayServer server, int grade) {
        return server.facts().table().looks().keySet().stream().sorted()
                .filter(l -> !server.record.has(l) && server.rules.price(l) > 0
                        && server.facts().table().grade(l) >= grade && server.facts().table().on(l, GUN))
                .findFirst().orElseThrow();
    }

    /** Enter pressed again and again on whatever has the focus when a box opens never pays. */
    @Test
    void enterInABoxThatJustOpenedSpendsNothing() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        click(s, "look:" + lacked(server, 1));
        s.cursor().focus(s.scene().node("stage:unlock"));
        s.press(true, now);
        assertNotNull(s.ui().box());
        s.press(true, now);
        assertNull(s.ui().box());
        assertEquals("stage:unlock", s.focused().key());
        s.turn(-1, now);
        assertEquals(Tab.DRAW, s.ui().tab());
        s.cursor().focus(s.scene().node(DrawPage.TRADE));
        s.press(true, now);
        s.press(true, now);
        assertEquals(List.of(), server.asked);
    }

    /** Three seconds of Enter, as the keyboard repeats it, with an answer and a closed result in between. */
    @Test
    void enterHeldDrawsOnce() {
        PlayServer server = PlayServer.rich(Fixture.read("07"));
        ScreenState s = open(server);
        s.turn(-1, now);
        s.cursor().focus(s.scene().node(DrawPage.ONE));
        for (int i = 0; i < 90; i++) {
            s.press(i == 0, now);
            if (server.asking()) {
                s.ended(server.answer(), now);
            }
            now += 33;
        }
        assertEquals(List.of("draw plain 1 100"), server.asked);
    }

    /** Enter pressed twice to leave the results of a draw: the second is this screen's, its focus still on the draw. */
    @Test
    void leavingTheResultsDoesNotDrawAgain() {
        PlayServer server = PlayServer.rich(Fixture.read("07"));
        ScreenState s = open(server);
        click(s, "tab:draw");
        s.cursor().focus(s.scene().node(DrawPage.ONE));
        assertTrue(s.press(true, now));
        s.ended(server.answer(), now);
        s.returned(now += 4000);
        assertFalse(s.press(true, now += 150));
        assertFalse(click(s, DrawPage.TEN));
        assertEquals(List.of("draw plain 1 100"), server.asked);
        // the rest of the screen does not wait, and neither does it for long
        assertTrue(click(s, "pool:series.metal"));
        now += LATER;
        assertTrue(click(s, DrawPage.ONE));
        assertEquals(2, server.asked.size());
    }

    /** In a small window "use on" lies partly over the draw: the second click of a double one is this screen's. */
    @Test
    void puttingALookOnWithADoubleClickDoesNotDraw() {
        Fixture f = Fixture.read("07");
        PlayServer server = PlayServer.rich(f.as(f.facts.words(), 320, 240));
        ScreenState s = open(server);
        click(s, "tab:draw");
        Node draw = s.scene().node(DrawPage.ONE);
        ResultState result = ResultState.reveal(server, Widths.FONT, new Got("waves", 3, true, false, 0, false), null, now);
        Node put = result.scene().node(ResultScenes.PUT_ON);
        float x = (Math.max(draw.x(), put.x()) + Math.min(draw.right(), put.right())) / 2;
        float y = (Math.max(draw.y(), put.y()) + Math.min(draw.bottom(), put.bottom())) / 2;
        assertTrue(draw.x() < x && x < draw.right() && put.x() < x && x < put.right(), "no longer one over the other");
        assertTrue(draw.y() < y && y < draw.bottom() && put.y() < y && y < put.bottom(), "no longer one over the other");
        now += LATER;
        assertTrue(result.click(x, y, now));
        assertTrue(result.closed());
        s.returned(now);
        List<String> asked = List.copyOf(server.asked);
        assertFalse(s.click(x, y, now += 120));
        assertEquals(asked, server.asked);
        assertTrue(s.click(x, y, now += LATER));
        assertEquals("draw plain 1 100", server.asked.get(server.asked.size() - 1));
    }

    /** The server's rules can come to nothing while it has yet to answer: the box has nothing to say, the answer does. */
    @Test
    void aBoxClosesWithoutRules() {
        for (String box : List.of("trade", "unlock")) {
            PlayServer server = PlayServer.rich(Fixture.read("01"));
            Rules rules = server.rules;
            ScreenState s = open(server);
            if (box.equals("trade")) {
                click(s, "tab:draw");
                click(s, DrawPage.TRADE);
            } else {
                click(s, "look:" + lacked(server, 1));
                click(s, "stage:unlock");
            }
            assertNotNull(s.ui().box(), box);
            assertTrue(click(s, Dialogs.YES));
            assertNotNull(s.ui().box(), box);
            server.rules = null;
            s.update(now);
            assertNull(s.ui().box());
            assertTrue(s.ui().asking());
            server.rules = rules;
            Asking.Result r = server.reply(UnlockWire.Status.LIMITED, "");
            s.ended(r, now);
            assertEquals(new Ui.Note.Told(Texts.NOTE_LIMITED, List.of()), s.ui().note());
            assertNotNull(s.scene().node(Notes.NOTE));
        }
    }

    @Test
    void nothingIsAskedTwiceWhileTheFirstIsUnderWay() {
        PlayServer server = PlayServer.rich(Fixture.read("07"));
        ScreenState s = open(server);
        click(s, "tab:draw");
        click(s, DrawPage.TEN);
        assertFalse(click(s, DrawPage.TEN));
        assertFalse(click(s, DrawPage.ONE));
        assertFalse(s.scene().node(DrawPage.TRADE).enabled());
        assertEquals(1, server.asked.size());
        // closed and opened again: still waiting
        ScreenState again = open(server);
        click(again, "tab:draw");
        assertFalse(click(again, DrawPage.ONE));
        server.slow = true;
        again.update(now);
        assertEquals(Fixture.read("07").facts.words().say(Texts.NOTE_LATE), again.scene().node(Notes.NOTE).speech());
        again.ended(server.answer(), now);
        assertNull(again.scene().node(Notes.NOTE));
        assertTrue(click(again, DrawPage.ONE));
    }

    @Test
    void aSeriesIsDrawnFromByItsWholeKey() {
        PlayServer server = PlayServer.rich(Fixture.read("07"));
        ScreenState s = open(server);
        click(s, "tab:draw");
        click(s, "pool:series.metal");
        click(s, DrawPage.TEN);
        assertEquals(List.of("draw series.metal 10 1400"), server.asked);
    }

    @Test
    void anAnswerThatDoesNotComeIsLookedUp() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        String look = lacked(server, 1);
        click(s, "look:" + look);
        click(s, "stage:unlock");
        click(s, Dialogs.YES);
        s.ended(server.lose(), now);
        assertEquals(new Ui.Note.Unlocked(look), s.ui().note());

        click(s, "look:" + lacked(server, 1));
        click(s, "stage:unlock");
        click(s, Dialogs.YES);
        s.ended(server.reply(UnlockWire.Status.UNAVAILABLE, ""), now);
        assertEquals(new Ui.Note.Told(Texts.NOTE_CHECK, List.of()), s.ui().note());
        assertNull(s.ui().box());
    }

    @Test
    void whatIsTurnedDownIsSaid() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        click(s, "look:" + lacked(server, 1));
        click(s, "stage:unlock");
        click(s, Dialogs.YES);
        s.takeSaid();
        s.ended(server.reply(UnlockWire.Status.REFUSED, "taczspray.unlock.price_changed"), now);
        assertEquals("taczspray.unlock.price_changed", s.scene().node(Notes.NOTE).speech());
        assertEquals("taczspray.unlock.price_changed", s.takeSaid());
        s.ended(new Wishes.Outcome(Wishes.Whole.FAVORITES, UnlockWire.Status.REFUSED, "taczspray.unlock.request.full"), now);
        assertEquals("taczspray.unlock.request.full", s.scene().node(Notes.NOTE).speech());
        s.ended(new Wishes.Outcome(Wishes.Whole.FAVORITES, UnlockWire.Status.DONE, ""), now);
        assertEquals("taczspray.unlock.request.full", s.scene().node(Notes.NOTE).speech());
    }

    /** What the button in the box says is what is paid, or nothing is. */
    @Test
    void aBoxClosesWhenItsPriceChanges() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        String look = lacked(server, 1);
        click(s, "look:" + look);
        click(s, "stage:unlock");
        UnlockRules d = UnlockRules.DEFAULT;
        server.rules = Fixture.rules(UnlockRules.DEFAULT);
        s.update(now);
        assertNotNull(s.ui().box(), "the same rules sent again");
        server.rules = Fixture.rules(new UnlockRules(d.craftCans(), d.duplicates(), d.price(), d.tenPrice(), d.pity(),
                d.pigment(), true, 10, true, List.of(21L, 51L, 151L, 601L, 0L), Map.of(), Map.of()));
        s.update(now);
        assertNull(s.ui().box());
        assertEquals(new Ui.Note.Told(Texts.NOTE_PRICE, List.of()), s.ui().note());
        assertEquals(List.of(), server.asked);
    }

    @Test
    void aBoxClosesWhenTheLookIsHadByAnotherWay() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        String look = lacked(server, 1);
        click(s, "look:" + look);
        click(s, "stage:unlock");
        server.record = server.record.unlock(look);
        s.update(now);
        assertNull(s.ui().box());
        assertEquals(new Ui.Note.Unlocked(look), s.ui().note());
    }

    // --- pigment for credits

    @Test
    void pigmentForWhatTenDrawsLack() {
        PlayServer server = player();
        server.record = server.record.withBalance(Wallet.CREDITS, 350).withBalance(Wallet.PIGMENT, 640);
        ScreenState s = open(server);
        click(s, "tab:draw");
        click(s, DrawPage.TRADE);
        assertEquals(new Ui.Box.Trade(65), s.ui().box());
        click(s, "box:more");
        assertEquals(new Ui.Box.Trade(66), s.ui().box());
        click(s, "box:most");
        assertEquals(new Ui.Box.Trade(640), s.ui().box());
        assertFalse(click(s, "box:most"));
        assertTrue(s.erase(now));
        assertEquals(new Ui.Box.Trade(64), s.ui().box());
        s.digit(9, now);
        // more than there is
        assertEquals(new Ui.Box.Trade(640), s.ui().box());
        for (int i = 0; i < 5; i++) {
            s.erase(now);
        }
        assertEquals(new Ui.Box.Trade(0), s.ui().box());
        assertFalse(click(s, Dialogs.YES));
        s.digit(7, now);
        click(s, Dialogs.YES);
        assertEquals(List.of("trade 7 70"), server.asked);
        s.ended(server.answer(), now);
        assertNull(s.ui().box());
        assertEquals(420, server.record.balance(Wallet.CREDITS));
    }

    @Test
    void pigmentThatIsNotEnough() {
        PlayServer server = player();
        server.record = server.record.withBalance(Wallet.CREDITS, 0).withBalance(Wallet.PIGMENT, 12);
        ScreenState s = open(server);
        click(s, "tab:draw");
        click(s, DrawPage.TRADE);
        assertEquals(new Ui.Box.Trade(12), s.ui().box());
        server.record = server.record.withBalance(Wallet.PIGMENT, 5);
        s.update(now);
        assertEquals(new Ui.Box.Trade(5), s.ui().box());
    }

    // --- one step back

    @Test
    void escapeLeavesTheBoxThenThePreviewThenTheScreen() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        click(s, "look:" + lacked(server, 1));
        click(s, "stage:unlock");
        assertTrue(s.back(now));
        assertNull(s.ui().box());
        assertNotNull(s.ui().preview());
        assertTrue(s.back(now));
        assertNull(s.ui().preview());
        assertFalse(s.back(now));
    }

    // --- the focus

    @Test
    void theFocusOutlivesTheWindow() {
        PlayServer server = player();
        ScreenState s = open(server);
        for (String key : List.of("look:waves", "layer:gun", "tab:guns", "random:unlocked")) {
            for (int width : new int[]{427, 320, 640, 480}) {
                s.cursor().focus(s.scene().node(key));
                server.width = width;
                s.update(now);
                assertEquals(key, s.focused().key());
                Node n = s.focused();
                assertTrue(!n.moving() || s.scene().seen(n, s.scroll()));
            }
        }
    }

    @Test
    void aLookJustUnlockedKeepsTheFocus() {
        PlayServer server = PlayServer.rich(Fixture.read("01"));
        ScreenState s = open(server);
        String look = lacked(server, 1);
        s.cursor().focus(s.scene().node("look:" + look));
        s.press(true, now);
        server.record = server.record.unlock(look);
        s.update(now);
        assertEquals("look:" + look, s.focused().key());
    }

    // --- the guns

    @Test
    void searchingAndChoosingAGun() {
        PlayServer server = player();
        ScreenState s = open(server);
        click(s, "tab:guns");
        int all = guns(s);
        s.search("870", now);
        assertTrue(guns(s) < all);
        click(s, "gun:tacz:m870");
        assertEquals("tacz:m870", s.ui().gun());
        assertEquals("870", s.search());
        s.search("no such gun", now);
        assertEquals(0, guns(s));
        s.search("", now);
        assertEquals(all, guns(s));
        click(s, "stage:swap");
        assertEquals(Tab.LOOKS, s.ui().tab());
        assertEquals("tacz:m870", s.last().gun());
        assertEquals("tacz:m870", new ScreenState(noGuns(server), Widths.FONT, s.last()).ui().gun());
    }

    private static PlayServer noGuns(PlayServer server) {
        server.carried = List.of();
        server.held = null;
        return server;
    }

    private static int guns(ScreenState s) {
        return (int) s.scene().nodes().stream().filter(n -> n.key().startsWith(GunsPage.GUN)).count();
    }

    @Test
    void aGunThatWentAwayIsNotShown() {
        PlayServer server = player();
        ScreenState s = new ScreenState(noGuns(server), Widths.FONT, new ScreenState.Last("gone:gun", Tab.GUNS));
        assertTrue(server.facts().table().typeOf().containsKey(s.ui().gun()));
        assertEquals(Tab.GUNS, s.ui().tab());
    }

    /** Guns come and go behind the screen: the row the keys are on stays where it is, not out of view. */
    @Test
    void theRowWithTheFocusStaysWhenGunsCarriedGo() {
        PlayServer server = player();
        server.carried = List.of(GUN, "tacz:m870", "tacz:m4a1", "tacz:m1911", "tacz:p90", "tacz:aug");
        ScreenState s = open(server);
        s.tab(1, now);
        assertEquals(Tab.GUNS, s.ui().tab());
        List<Node> rows = s.scene().nodes().stream().filter(n -> n.key().startsWith(GunsPage.GUN)).toList();
        for (Node row : rows.subList(rows.size() / 2, rows.size() / 2 + 12)) {
            server.carried = List.of(GUN, "tacz:m870", "tacz:m4a1", "tacz:m1911", "tacz:p90", "tacz:aug");
            s.update(now);
            s.focus(row.key(), now);
            float at = s.focused().y() - s.scroll();
            server.carried = List.of(GUN);
            s.update(now);
            assertEquals(row.key(), s.focused().key());
            assertEquals(at, s.focused().y() - s.scroll(), 0.5);
            assertTrue(s.scene().seen(s.focused(), s.scroll()));
        }
    }

    // --- work

    /** While nothing changes nothing is laid out, and no gun's look is asked for. */
    @Test
    void aStillScreenDoesNoWork() {
        for (String number : List.of("01", "06", "07")) {
            PlayServer server = new PlayServer(Fixture.read(number));
            ScreenState s = open(server);
            for (Tab tab : Tab.values()) {
                click(s, tab.node());
                s.point(300, 200, now);
                int laid = s.laidOut();
                int asked = s.explained();
                for (int i = 0; i < 600; i++) {
                    s.update(now += 16);
                    s.point(300, 200, now);
                    s.drawn();
                }
                assertEquals(laid, s.laidOut());
                assertEquals(asked, s.explained());
                // scrolling moves what was laid out
                s.point(5, 5, now);
                laid = s.laidOut();
                s.wheel(-1, now);
                assertEquals(laid, s.laidOut());
            }
        }
    }

    // --- anything at all

    /** A server full of someone's clicking: nothing throws, nothing is asked that the server would not take. */
    @Test
    void whateverIsPressed() {
        for (int seed = 0; seed < 6; seed++) {
            Random r = new Random(seed);
            PlayServer server = seed % 2 == 0 ? player() : PlayServer.rich(Fixture.read("12"));
            if (seed == 5) {
                server.rules = Fixture.rules(UnlockRules.DEFAULT, List.of(new Series("one", Map.of("*", "One"),
                        Set.of("waves"), null, new Series.Prices(1, 2))));
            }
            Rules rules = server.rules;
            ScreenState s = open(server);
            for (int i = 0; i < 4000; i++) {
                now += r.nextInt(300);
                List<Node> nodes = s.scene().nodes();
                switch (r.nextInt(12)) {
                    case 0, 1, 2 -> click(s, nodes.get(r.nextInt(nodes.size())).key());
                    case 3 -> s.click(r.nextInt(server.width), r.nextInt(server.height), now);
                    case 4, 5 -> s.go(Sweep.Way.values()[r.nextInt(6)], now);
                    case 6 -> s.press(r.nextBoolean(), now);
                    case 7 -> {
                        s.back(now);
                        s.page(r.nextBoolean() ? 1 : -1, now);
                    }
                    case 8 -> {
                        s.digit(r.nextInt(10), now);
                        s.wheel(r.nextInt(7) - 3, now);
                        s.point(r.nextInt(server.width), r.nextInt(server.height), now);
                    }
                    case 9 -> {
                        server.width = 320 + r.nextInt(400);
                        server.height = 240 + r.nextInt(200);
                        s.search(r.nextInt(4) == 0 ? "ak" : "", now);
                    }
                    case 10 -> {
                        server.carried = r.nextInt(3) == 0 ? List.of() : List.of(GUN, "tacz:m870");
                        server.painted = r.nextInt(3) == 0 ? Map.of(GUN, "sakura") : Map.of();
                        if (r.nextInt(20) == 0) {
                            server.record = server.record.withBalance(Wallet.CREDITS, 5000);
                        }
                        if (r.nextInt(server.rules == null ? 2 : 10) == 0) {
                            server.rules = server.rules == null ? rules : null;
                            s.update(now);
                        }
                    }
                    default -> {
                        if (server.asking()) {
                            s.ended(server.rules == null ? server.reply(UnlockWire.Status.LIMITED, "")
                                    : r.nextInt(5) == 0 ? server.lose() : r.nextInt(5) == 0
                                    ? server.reply(UnlockWire.Status.LIMITED, "") : server.answer(), now);
                        }
                        s.update(now);
                    }
                }
                Node focus = s.focused();
                assertTrue(focus == null || s.scene().nodes().contains(focus));
                assertEquals(s.scroll(), s.scene().clamp(s.scroll()));
            }
            assertTrue(server.asked.size() > 50, seed + ": " + server.asked.size());
        }
    }

    // --- what a draw gave

    @Test
    void theButtonsUnderAReelWaitAMoment() {
        PlayServer server = player();
        Got got = new Got("waves", 3, true, false, 0, false);
        ResultState s = ResultState.reveal(server, Widths.FONT, got, null, now);
        assertEquals(ResultScenes.GO_ON, s.focused().key());
        assertFalse(s.press(true, now + LATER - 1));
        assertFalse(s.closed());
        assertFalse(s.press(false, now + LATER));
        s.go(Sweep.Way.LEFT);
        assertEquals(ResultScenes.PUT_ON_ALL, s.focused().key());
        s.go(Sweep.Way.LEFT);
        assertEquals(ResultScenes.PUT_ON, s.focused().key());
        assertTrue(s.press(true, now + LATER));
        assertTrue(s.closed());
        assertEquals(List.of("choose GUN " + GUN + " LOOK waves"), server.asked);
    }

    @Test
    void tenAreLookedAtOneByOne() {
        PlayServer server = player();
        List<Got> got = List.of("brass", "waves", "rust").stream()
                .map(l -> new Got(l, 2, true, false, 0, false)).toList();
        ResultState s = ResultState.ten(server, Widths.FONT, got, null, now);
        now += LATER;
        assertEquals(ResultScenes.GO_ON, s.focused().key());
        Node second = s.scene().node("pull:1");
        assertTrue(s.click(second.x() + 5, second.y() + 5, now));
        assertEquals("waves", s.shown().look());
        assertTrue(s.scene().node("pull:1").picked());
        Node put = s.scene().node(ResultScenes.PUT_ON);
        assertTrue(s.click(put.x() + 5, put.y() + 5, now));
        assertFalse(s.closed());
        assertEquals(List.of("choose GUN " + s.gun() + " LOOK waves"), server.asked);
        // the button tells it was done, and asks for nothing twice
        put = s.scene().node(ResultScenes.PUT_ON);
        assertFalse(put.enabled());
        assertTrue(s.scene().drawn(0).stream().anyMatch(op -> op instanceof Op.Button b
                && b.node().equals(ResultScenes.PUT_ON) && b.label().equals(server.facts().words().say(Texts.IN_USE))));
        assertFalse(s.click(put.x() + 5, put.y() + 5, now));
        assertEquals(1, server.asked.size());
        Node third = s.scene().node("pull:2");
        s.click(third.x() + 5, third.y() + 5, now);
        assertTrue(s.scene().node(ResultScenes.PUT_ON).enabled(), "another look can still be put on");
    }

    private static final String ALL = ResultScenes.PUT_ON_ALL;

    private static Got got(String look, int grade) {
        return new Got(look, grade, true, false, 0, false);
    }

    private static void press(ResultState s, String key, long now) {
        Node n = s.scene().node(key);
        assertTrue(s.click(n.x() + 5, n.y() + 5, now), key + ": " + n);
    }

    /** What every gun had comes back, also when that was nothing or a random pick. */
    @Test
    void aLookIsPutOnEveryGunAndTakenBack() {
        for (UnlockRecord.Choice before : java.util.Arrays.asList(null, UnlockRecord.Random.FAVORITES,
                new UnlockRecord.Look("brass"))) {
            PlayServer server = player();
            server.record = server.record.withFallback(before).withGun(GUN, null).withType("rifle", null);
            ResultState s = ResultState.reveal(server, Widths.FONT, got("waves", 3), null, now);
            List<Float> places = s.scene().nodes().stream().map(Node::x).toList();
            press(s, ALL, now += LATER);
            assertEquals(new UnlockRecord.Look("waves"), server.record.fallback());
            assertFalse(s.closed(), "or it could not be taken back");
            assertEquals(server.facts().words().say(Texts.TAKE_BACK), s.scene().node(ALL).speech());
            assertEquals(server.facts().words().say(Texts.TAKE_BACK), s.takeSaid());
            assertTrue(s.scene().node(ResultScenes.TEXT).speech()
                    .contains(server.facts().words().say(Texts.ON_EVERY_GUN)));
            assertEquals(places, s.scene().nodes().stream().map(Node::x).toList(), "nothing moves under the mouse");
            press(s, ALL, now += LATER);
            assertEquals(before, server.record.fallback());
            assertEquals(server.facts().words().say(Texts.PUT_ON_ALL), s.scene().node(ALL).speech());
            // and once more
            press(s, ALL, now += LATER);
            assertEquals(new UnlockRecord.Look("waves"), server.record.fallback());
        }
    }

    @Test
    void aDoubleClickDoesNotTakeBackWhatItPutOn() {
        PlayServer server = player();
        server.record = server.record.withFallback(null);
        ResultState s = ResultState.reveal(server, Widths.FONT, got("waves", 3), null, now);
        press(s, ALL, now += LATER);
        Node n = s.scene().node(ALL);
        assertFalse(s.click(n.x() + 5, n.y() + 5, now + 120));
        assertEquals(new UnlockRecord.Look("waves"), server.record.fallback());
        press(s, ALL, now += LATER);
        assertFalse(s.click(n.x() + 5, n.y() + 5, now + 120), "nor put on again what it took back");
        assertNull(server.record.fallback());
    }

    /** Of ten, one after another: each is taken back to what was there when it was put on. */
    @Test
    void ofTenTheLastPutOnEveryGunIsTakenBackFirst() {
        PlayServer server = player();
        server.record = server.record.withFallback(null);
        ResultState s = ResultState.ten(server, Widths.FONT, List.of(got("brass", 2), got("waves", 3)), null, now);
        press(s, ALL, now += LATER);
        press(s, "pull:1", now += 100);
        press(s, ALL, now += 100);
        assertEquals(new UnlockRecord.Look("waves"), server.record.fallback());
        press(s, "pull:0", now += 100);
        assertEquals(server.facts().words().say(Texts.PUT_ON_ALL), s.scene().node(ALL).speech(), "waves is on them now");
        press(s, "pull:1", now += 100);
        press(s, ALL, now += LATER);
        assertEquals(new UnlockRecord.Look("brass"), server.record.fallback());
        press(s, "pull:0", now += 100);
        press(s, ALL, now += LATER);
        assertNull(server.record.fallback());
    }

    /** A gun with a choice of its own keeps it: without a word it would look as if nothing was done. */
    @Test
    void aGunThatKeepsItsOwnSaysSo() {
        PlayServer server = player();
        server.record = server.record.withGun(GUN, new UnlockRecord.Look("brass"));
        Words words = server.facts().words();
        String why = words.say(Texts.NOTE_OWN, words.say(Texts.where(io.github.ryukadev.taczspray.LookPick.Layer.DEFAULT)),
                words.look("brass"), words.look("waves"));
        for (ResultState s : List.of(ResultState.reveal(server, Widths.FONT, got("waves", 3), GUN, now),
                ResultState.ten(server, Widths.FONT, List.of(got("waves", 3)), GUN, now))) {
            server.record = server.record.withFallback(null);
            s.update();
            press(s, ALL, now += LATER);
            assertEquals(new UnlockRecord.Look("waves"), server.record.fallback());
            assertEquals(new UnlockRecord.Look("brass"), server.record.guns().get(GUN));
            String still = words.say(Texts.STILL, words.look("brass"));
            assertTrue(s.scene().drawn(0).toString().contains(still), () -> s.scene().drawn(0).toString());
            assertTrue(s.takeSaid().contains(why), "in full where there is room");
            assertFalse(s.scene().node(ALL).tip().isEmpty());
        }
    }

    /** One that has it for its own choice too shows it: nothing is kept from it. */
    @Test
    void aGunWithTheSameForItsOwnSaysNothingOfThat() {
        PlayServer server = player();
        server.record = server.record.withFallback(null).withGun(GUN, new UnlockRecord.Look("waves"));
        ResultState s = ResultState.ten(server, Widths.FONT, List.of(got("waves", 3)), GUN, now);
        press(s, ALL, now += LATER);
        assertTrue(s.scene().drawn(0).toString().contains(server.facts().words().say(Texts.ON_EVERY_GUN)));
        assertEquals(server.facts().words().say(Texts.TAKE_BACK), s.takeSaid());
    }

    /** The paint of a spray can goes before every choice. */
    @Test
    void aSprayedGunKeepsItsPaintAndSaysSo() {
        PlayServer server = player();
        server.record = server.record.withFallback(null).withGun(GUN, null);
        server.painted = Map.of(GUN, "gold");
        ResultState s = ResultState.reveal(server, Widths.FONT, got("waves", 3), GUN, now);
        press(s, ALL, now += LATER);
        Words words = server.facts().words();
        assertTrue(s.scene().node(ResultScenes.TEXT).speech().contains(words.say(Texts.STILL, words.look("gold"))));
        assertTrue(s.takeSaid().contains(words.say(Texts.NOTE_PAINTED)));
    }

    /** The game shows it as done before the server says so, and the server may say no. */
    @Test
    void whatTheServerDidNotTakeBackCanBeTakenBackAgain() {
        PlayServer server = player();
        server.record = server.record.withFallback(UnlockRecord.Random.FAVORITES).withGun(GUN, null)
                .withType("rifle", null);
        ResultState s = ResultState.reveal(server, Widths.FONT, got("waves", 3), null, now);
        press(s, ALL, now += LATER);
        press(s, ALL, now += LATER);
        assertEquals(UnlockRecord.Random.FAVORITES, server.record.fallback());
        server.record = server.record.withFallback(new UnlockRecord.Look("waves"));
        s.update();
        assertEquals(server.facts().words().say(Texts.TAKE_BACK), s.scene().node(ALL).speech());
        press(s, ALL, now += LATER);
        assertEquals(UnlockRecord.Random.FAVORITES, server.record.fallback());
    }

    /** Changed by somebody else since (a command, another screen), there is nothing to take back. */
    @Test
    void whatWasChangedElsewhereIsNotTakenBack() {
        PlayServer server = player();
        ResultState s = ResultState.reveal(server, Widths.FONT, got("waves", 3), null, now);
        press(s, ALL, now += LATER);
        server.record = server.record.withFallback(new UnlockRecord.Look("brass"));
        s.update();
        assertEquals(server.facts().words().say(Texts.PUT_ON_ALL), s.scene().node(ALL).speech());
        press(s, ALL, now += LATER);
        press(s, ALL, now += LATER);
        assertEquals(new UnlockRecord.Look("brass"), server.record.fallback());
    }

    @Test
    void aLookForOneGunOrOnEveryGunAlreadyIsNotPutOnEveryGun() {
        PlayServer server = player();
        ResultState s = ResultState.reveal(server, Widths.FONT, got("amethyst", 5), null, now);
        Node n = s.scene().node(ALL);
        assertFalse(n.enabled());
        assertEquals(server.facts().words().say(Texts.BOUND, server.facts().words().gun(GUN)), n.why());
        server.record = server.record.withFallback(new UnlockRecord.Look("waves"));
        s = ResultState.reveal(server, Widths.FONT, got("waves", 3), null, now);
        assertFalse(s.scene().node(ALL).enabled());
        assertFalse(s.click(s.scene().node(ALL).x() + 5, s.scene().node(ALL).y() + 5, now + LATER));
        assertEquals(List.of(), server.asked);
    }

    /** Whatever the window. */
    @Test
    void theButtonsStayOnTheScreenAndApart() {
        for (int[] size : new int[][]{{320, 240}, {427, 240}, {480, 270}, {640, 360}, {960, 540}}) {
            Fixture f = Fixture.read("07");
            PlayServer server = PlayServer.rich(f.as(f.facts.words(), size[0], size[1]));
            for (ResultState s : List.of(ResultState.reveal(server, Widths.FONT, got("waves", 3), null, now),
                    ResultState.ten(server, Widths.FONT, List.of(got("waves", 3), got("brass", 2)), null, now))) {
                float end = 0;
                for (String key : List.of(ResultScenes.PUT_ON, ALL, ResultScenes.GO_ON)) {
                    Node n = s.scene().node(key);
                    assertTrue(n.x() >= end && n.right() <= size[0] && n.bottom() <= size[1], key + " " + n);
                    end = n.right() + 1;
                }
            }
        }
    }
}
