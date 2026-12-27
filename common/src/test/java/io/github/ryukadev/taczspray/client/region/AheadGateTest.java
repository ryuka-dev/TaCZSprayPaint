package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.client.region.AheadGate.Facts;
import io.github.ryukadev.taczspray.client.region.AheadGate.Prewarm;
import io.github.ryukadev.taczspray.client.region.AheadGate.Screen;
import io.github.ryukadev.taczspray.client.region.AheadGate.State;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AheadGateTest {
    private static final boolean[] EITHER = {false, true};
    private static final Facts AT_TITLE = title(Prewarm.DEFAULT_GUNS);
    private static final Facts ON_SCREEN = world(Prewarm.DEFAULT_GUNS, Screen.OTHER);

    private final AtomicLong nanos = new AtomicLong(5);
    private final AheadGate gate = new AheadGate(nanos::get);

    private static Facts title(Prewarm prewarm) {
        return new Facts(prewarm, Screen.TITLE, false, false, false, false, false, false, false, false);
    }

    private static Facts world(Prewarm prewarm, Screen screen) {
        return new Facts(prewarm, screen, true, true, false, true, false, true, false, false);
    }

    /** The next tick comes so much after the last. */
    private void tick(Facts f, long millis) {
        nanos.addAndGet(millis * 1_000_000);
        gate.tick(() -> f);
    }

    /** The game goes on so for a while, ticking as it does. */
    private void rest(Facts f, long millis) {
        for (long left = millis; left > 0; left -= 50) {
            tick(f, Math.min(left, 50));
        }
    }

    /** Every combination there is, against what each state needs, said once more another way. */
    @Test
    void whatItMayBeWithTheGameDoingAnything() {
        int title = 0;
        int screens = 0;
        for (Prewarm p : Prewarm.values()) {
            for (Screen on : Screen.values()) {
                for (int bits = 0; bits < 1 << 8; bits++) {
                    boolean world = (bits & 1) != 0;
                    boolean player = (bits & 2) != 0;
                    boolean server = (bits & 4) != 0;
                    boolean connection = (bits & 8) != 0;
                    boolean overlay = (bits & 16) != 0;
                    boolean catalog = (bits & 32) != 0;
                    boolean loop = (bits & 64) != 0;
                    boolean few = (bits & 128) != 0;
                    Facts f = new Facts(p, on, world, player, server, connection, overlay, catalog, loop, few);
                    State want = State.SHUT;
                    if (!overlay && on != Screen.LOADING) {
                        if (world && player && loop) {
                            want = State.LOOP;
                        } else if (world && player && catalog && on == Screen.OTHER && p != Prewarm.OFF && !few) {
                            want = State.SCREEN;
                        } else if ((bits & 15) == 0 && on == Screen.TITLE && p != Prewarm.OFF && p != Prewarm.IN_GAME) {
                            want = State.TITLE;
                        }
                    }
                    assertEquals(want, AheadGate.of(f), f.toString());
                    title += want == State.TITLE ? 1 : 0;
                    screens += want == State.SCREEN ? 1 : 0;
                }
            }
        }
        assertEquals(2 * 8, title, "the mod's own guns or all, whatever a catalogue left over, the switch or the"
                + " processors say");
        assertEquals(3 * 4, screens, "any but off, on a server of one's own or another's, with processors to spare");
    }

    @Test
    void itOpensOnceTheGameHasBeenAtRestForASecond() {
        tick(AT_TITLE, 0);
        rest(AT_TITLE, 999);
        assertFalse(gate.open());
        tick(AT_TITLE, 1);
        assertEquals(State.TITLE, gate.state());
    }

    /** It may shut of itself between two looks: what is done while it is open goes by the one that found it so. */
    @Test
    void whatIsDoneWhileItIsOpenIsToldWhatItIsOpenIn() {
        AtomicLong each = new AtomicLong();
        AheadGate gate = new AheadGate(() -> nanos.addAndGet(each.get()));
        List<State> told = new ArrayList<>();
        gate.ifOpen(told::add);
        assertEquals(List.of(), told, "shut");
        gate.tick(() -> AT_TITLE);
        for (int i = 0; i < 20; i++) {
            nanos.addAndGet(50_000_000);
            gate.tick(() -> AT_TITLE);
        }
        // from here each look comes 0.3 seconds after the one before
        each.set(300_000_000);
        gate.ifOpen(told::add);
        assertEquals(List.of(State.TITLE), told);
        gate.ifOpen(told::add);
        assertEquals(List.of(State.TITLE), told, "shut of itself since");
    }

    @Test
    void aScreenPassedThroughStartsTheSecondAgain() {
        tick(ON_SCREEN, 0);
        rest(ON_SCREEN, 900);
        tick(world(Prewarm.DEFAULT_GUNS, Screen.NONE), 50);
        tick(ON_SCREEN, 50);
        rest(ON_SCREEN, 900);
        assertFalse(gate.open());
        tick(ON_SCREEN, 100);
        assertEquals(State.SCREEN, gate.state());
        // and so does one state following another
        tick(AT_TITLE, 50);
        assertFalse(gate.open());
        rest(AT_TITLE, 1000);
        assertEquals(State.TITLE, gate.state());
    }

    @Test
    void itShutsOnTheTickThatFindsTheGameAtWork() {
        tick(ON_SCREEN, 0);
        rest(ON_SCREEN, 1000);
        assertTrue(gate.open());
        tick(world(Prewarm.DEFAULT_GUNS, Screen.NONE), 50);
        assertFalse(gate.open());
        assertEquals(nanos.get(), gate.shutAt());
    }

    @Test
    void itShutsAsAScreenOpensAndOnlyTicksOpenIt() {
        tick(ON_SCREEN, 0);
        rest(ON_SCREEN, 1000);
        nanos.addAndGet(7);
        gate.shut(() -> ON_SCREEN);
        assertFalse(gate.open(), "whatever the screen that comes is");
        assertEquals(nanos.get(), gate.shutAt());
        tick(ON_SCREEN, 400);
        assertFalse(gate.open(), "a tick only starts the second");
        rest(ON_SCREEN, 950);
        assertFalse(gate.open());
        rest(ON_SCREEN, 50);
        assertTrue(gate.open());
    }

    /** The game's thread is held up, and no screen says so: in every state, as if it had shut half a second in. */
    @Test
    void itIsShutWhileNoTickComes() {
        Facts loop = new Facts(Prewarm.OFF, Screen.NONE, true, true, false, true, false, true, true, false);
        for (Facts f : List.of(AT_TITLE, ON_SCREEN, loop)) {
            tick(f, 50);
            rest(f, 1000);
            long ticked = nanos.get();
            nanos.addAndGet(500_000_000);
            assertTrue(gate.open());
            nanos.addAndGet(1);
            assertFalse(gate.open());
            assertEquals(State.SHUT, gate.state());
            nanos.addAndGet(2_000_000_000);
            assertEquals(ticked + 500_000_000, gate.shutAt());
            assertFalse(gate.entering(), "a game that says nothing enters no world");
            // the tick that comes at last begins the second, whatever went before
            tick(f, 0);
            assertFalse(gate.open());
            assertEquals(ticked + 500_000_000, gate.shutAt());
            rest(f, 950);
            assertFalse(gate.open());
            rest(f, 50);
            assertTrue(gate.open());
            // nor does a screen opening meanwhile have it shut any later
            long again = nanos.get();
            nanos.addAndGet(700_000_000);
            gate.shut();
            assertEquals(again + 500_000_000, gate.shutAt());
        }
    }

    /** Ticks that come slowly are ticks all the same, but the second of rest is one without a gap in it. */
    @Test
    void aGapInTheTicksStartsTheSecondAgain() {
        tick(AT_TITLE, 0);
        tick(AT_TITLE, 499);
        tick(AT_TITLE, 501);
        assertFalse(gate.open());
        tick(AT_TITLE, 500);
        assertFalse(gate.open());
        tick(AT_TITLE, 500);
        assertTrue(gate.open());
        tick(AT_TITLE, 500);
        assertTrue(gate.open());
    }

    @Test
    void factsThatCannotBeHadCountAsShut() {
        tick(ON_SCREEN, 0);
        rest(ON_SCREEN, 1000);
        assertTrue(gate.open());
        gate.tick(() -> {
            throw new NoSuchFieldError("a screen another mod changed");
        });
        assertFalse(gate.open());
        for (int i = 0; i < 100; i++) {
            nanos.addAndGet(50_000_000);
            gate.tick(() -> {
                throw new IllegalStateException();
            });
            assertFalse(gate.open());
        }
        gate.shut(() -> {
            throw new IllegalStateException();
        });
        assertFalse(gate.open());
    }

    @Test
    void aWorldIsBeingEnteredFromTheLoadingScreenToThePlayer() {
        tick(AT_TITLE, 0);
        assertFalse(gate.entering());
        // the game draws the screen it loads behind without a tick between
        gate.shut(() -> new Facts(Prewarm.DEFAULT_GUNS, Screen.LOADING, false, false, false, false, false, false, false,
                false));
        assertTrue(gate.entering());
        // and closes the one before after that
        gate.shut();
        assertTrue(gate.entering());
        tick(new Facts(Prewarm.DEFAULT_GUNS, Screen.LOADING, true, false, true, true, false, false, false, false), 50);
        assertTrue(gate.entering());
        tick(world(Prewarm.DEFAULT_GUNS, Screen.NONE), 50);
        assertFalse(gate.entering());
        assertFalse(gate.open());
    }

    @Test
    void onlyThePlayerTurnsItOff() {
        assertFalse(gate.off(), "nothing is known yet");
        tick(world(Prewarm.OFF, Screen.OTHER), 50);
        assertTrue(gate.off());
        gate.tick(() -> {
            throw new IllegalStateException();
        });
        assertTrue(gate.off(), "as it was");
        tick(world(Prewarm.IN_GAME, Screen.NONE), 50);
        assertFalse(gate.off(), "shut, but not for good");
        tick(new Facts(Prewarm.OFF, Screen.NONE, true, true, false, true, false, true, true, false), 50);
        assertFalse(gate.off(), "the switch goes before the setting");
    }

    private static Facts withFew(Facts f) {
        return new Facts(f.prewarm(), f.screen(), f.world(), f.player(), f.server(), f.connection(), f.overlay(),
                f.catalog(), f.loop(), true);
    }

    @Test
    void withFewProcessorsTheTitleScreenIsTheOnlyTime() {
        assertTrue(AheadGate.few(1) && AheadGate.few(2));
        assertFalse(AheadGate.few(3));
        assertFalse(gate.titleOver(), "nothing is known yet");
        tick(withFew(AT_TITLE), 0);
        rest(withFew(AT_TITLE), 1000);
        assertEquals(State.TITLE, gate.state());
        assertFalse(gate.titleOver());
        // from the moment a world is entered on, which comes without a tick
        gate.shut(() -> withFew(new Facts(Prewarm.DEFAULT_GUNS, Screen.LOADING, false, false, false, false, false, false,
                false, false)));
        assertTrue(gate.titleOver());
        assertFalse(gate.off(), "the player did not turn it off");
        tick(withFew(ON_SCREEN), 50);
        rest(withFew(ON_SCREEN), 2000);
        assertFalse(gate.open());
        assertTrue(gate.titleOver());
        // and back
        tick(withFew(AT_TITLE), 50);
        assertFalse(gate.titleOver());
        rest(withFew(AT_TITLE), 1000);
        assertEquals(State.TITLE, gate.state());
        // the switch goes before it, as before the setting
        tick(new Facts(Prewarm.OFF, Screen.NONE, true, true, false, true, false, true, true, true), 50);
        assertFalse(gate.titleOver());
        tick(ON_SCREEN, 50);
        assertFalse(gate.titleOver(), "with processors to spare it never is");
    }

    @Test
    void whatThePlayerWroteIsReadAsWritten() {
        for (Prewarm p : Prewarm.values()) {
            assertEquals(p, Prewarm.of(p.key(), Prewarm.OFF));
        }
        assertEquals(Prewarm.OFF, Prewarm.of("everything", Prewarm.OFF));
        assertEquals(Prewarm.IN_GAME, Prewarm.of(null, Prewarm.IN_GAME));
        for (boolean overlay : EITHER) {
            assertEquals(State.SHUT, AheadGate.of(new Facts(Prewarm.OFF, Screen.TITLE, false, false, false, false,
                    overlay, false, true, false)), "the switch is for worlds only");
        }
    }
}
