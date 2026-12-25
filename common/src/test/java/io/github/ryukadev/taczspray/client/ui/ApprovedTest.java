package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockRecord;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the check in the game judges by is right about the pictures, and tells what is not one. */
class ApprovedTest {
    private static final Approved.Server SERVER = new Approved.Server(Widths.DIR);

    /** A game with one player, at the state a picture is come to from. */
    private static final class Game {
        final PlayServer server;
        final ScreenState screen;
        long now = 1_000_000;

        Game(Approved of) {
            server = new PlayServer(Fixture.read(of.number()));
            server.record = of.before(Fixture.PLAYER);
            screen = new ScreenState(server, Widths.FONT, ScreenState.Last.NONE);
            // where the mouse is as the screen opens is not somewhere it was moved to
            screen.point(0, 0, now);
        }

        void go(Approved to) {
            Approved.Step step;
            for (int k = 0; (step = to.next(screen)) != null; k++) {
                assertFalse(k > 40, () -> "it goes on and on: " + to.next(screen));
                now += ScreenState.GUARD;
                if (step instanceof Approved.Step.Press p) {
                    screen.click(p.x(), p.y(), now);
                } else if (step instanceof Approved.Step.Point p) {
                    screen.point(p.x(), p.y(), now);
                } else if (step instanceof Approved.Step.Wheel w) {
                    screen.point(w.x(), w.y(), now);
                    screen.wheel(w.notches(), now);
                }
                if (server.asking()) {
                    screen.ended(server.answer(), now);
                }
            }
        }
    }

    private static Stream<Approved> pictures() {
        return SERVER.numbers().stream().map(SERVER::picture);
    }

    @TestFactory
    Stream<DynamicTest> aPictureIsAsDrawn() {
        return pictures().filter(Approved::drawn).map(a -> DynamicTest.dynamicTest(a.number() + " " + a.title(),
                () -> assertEquals(List.of(), a.asDrawn(Widths.FONT))));
    }

    /** One that nothing leads to: what was unlocked stays previewed, and its note goes with the preview. */
    private static final String NOWHERE = "06";

    @Test
    void onlyOnePictureIsNotComeTo() {
        Approved a = SERVER.picture(NOWHERE);
        Game game = new Game(a);
        game.go(a);
        assertNotNull(a.reached(game.screen), "it is come to now: it belongs with the others");
    }

    @TestFactory
    Stream<DynamicTest> aPictureIsComeToWithTheMouse() {
        return pictures().filter(a -> a.tabbed() && !a.number().equals(NOWHERE))
                .map(a -> DynamicTest.dynamicTest(a.number() + " " + a.title(), () -> {
                    Game game = new Game(a);
                    game.go(a);
                    assertNull(a.reached(game.screen));
                    assertEquals(List.of(), a.against(game.screen, Widths.FONT));
                }));
    }

    @Test
    void anotherPlayerIsNotThePicture() {
        Approved a = SERVER.picture("01");
        Game game = new Game(a);
        game.go(a);
        UnlockRecord as = game.server.record;
        for (UnlockRecord other : List.of(as.withBalance("pigment", 641), as.withFavorites(List.of("gold")),
                as.unlock("tiger"), as.withGun("tacz:ak47", new UnlockRecord.Look("waves")))) {
            game.server.record = other;
            game.screen.update(++game.now);
            assertNull(a.reached(game.screen), "it is the same page");
            assertFalse(a.against(game.screen, Widths.FONT).isEmpty(), other.toString());
        }
        game.server.record = as;
        game.screen.update(++game.now);
        assertEquals(List.of(), a.against(game.screen, Widths.FONT));
    }

    @Test
    void anotherPageIsNotThePicture() {
        Approved a = SERVER.picture("01");
        Game game = new Game(a);
        SERVER.picture("02").next(game.screen);
        game.go(SERVER.picture("02"));
        assertNotNull(a.reached(game.screen));
        assertFalse(a.against(game.screen, Widths.FONT).isEmpty());
    }

    @Test
    void anotherFontIsNotThePicture() {
        Metrics narrow = text -> Math.max(0, Widths.FONT.width(text) - 1);
        long told = pictures().filter(Approved::drawn).filter(a -> !a.asDrawn(narrow).isEmpty()).count();
        assertEquals(pictures().filter(Approved::drawn).count(), told);
    }

    @Test
    void theirOwnServerIsNotAnother() {
        assertEquals(List.of(), SERVER.against(Fixture.LOOKS, Fixture.RULES));
        assertFalse(SERVER.against(io.github.ryukadev.taczspray.LookTable.NONE, null).isEmpty());
    }

    @TestFactory
    Stream<DynamicTest> whatADrawGaveIsThePicture() {
        return pictures().filter(a -> a.page().equals("reveal") || a.page().equals("ten"))
                .map(a -> DynamicTest.dynamicTest(a.number() + " " + a.title(), () -> {
                    PlayServer server = new PlayServer(Fixture.read(a.number()));
                    ResultState s = a.page().equals("ten") ? ResultState.ten(server, Widths.FONT, a.got(), null, 0)
                            : ResultState.reveal(server, Widths.FONT, a.got().get(0), null, 0);
                    if (a.page().equals("ten")) {
                        Node n = s.scene().node(ResultScenes.PULL + a.picked());
                        assertTrue(s.click(n.x() + 1, n.y() + 1, ScreenState.GUARD));
                    }
                    assertEquals(List.of(), a.against(s, Widths.FONT));
                    assertEquals(List.of(), Approved.problems(s, Widths.FONT));
                }));
    }

    @Test
    void anotherDrawIsNotThePicture() {
        Approved a = SERVER.picture("09");
        PlayServer server = new PlayServer(Fixture.read("09"));
        for (String other : List.of("10", "34")) {
            ResultState s = ResultState.reveal(server, Widths.FONT, SERVER.picture(other).got().get(0), null, 0);
            assertFalse(a.against(s, Widths.FONT).isEmpty(), other);
        }
        server.held = Fixture.LOOKS.typeOf().keySet().stream().filter(g -> !g.equals("tacz:ak47")
                && Fixture.LOOKS.on("titanium", g)).findFirst().orElseThrow();
        server.carried = List.of(server.held);
        assertFalse(a.against(ResultState.reveal(server, Widths.FONT, a.got().get(0), null, 0), Widths.FONT).isEmpty());
    }
}
