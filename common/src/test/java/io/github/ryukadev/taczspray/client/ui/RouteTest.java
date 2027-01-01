package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.Wallet;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The keys it tells do take the focus there. */
class RouteTest {
    private static ScreenState open(String number) {
        return new ScreenState(new PlayServer(Fixture.read(number)), Widths.FONT, ScreenState.Last.NONE);
    }

    @TestFactory
    Stream<DynamicTest> theKeysLeadThere() {
        return Stream.of("01", "02", "04", "07", "08", "12", "20", "33").map(n -> DynamicTest.dynamicTest(n, () -> {
            ScreenState s = open(n);
            // one after another, so that each begins where the last ended, whatever was left behind in the groups
            for (Node to : List.copyOf(s.scene().nodes())) {
                List<Sweep.Way> way = Route.to(s, to.key());
                assertNotNull(way, to.key());
                way.forEach(w -> s.go(w, 0));
                assertEquals(to.key(), s.focused() == null ? null : s.focused().key(), way.toString());
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> everyNodeIsComeToOnAScreenJustOpened() {
        return Stream.of("01", "07", "20").map(n -> DynamicTest.dynamicTest(n, () -> {
            for (Node to : List.copyOf(open(n).scene().nodes())) {
                ScreenState s = open(n);
                List<Sweep.Way> way = Route.to(s, to.key());
                assertNotNull(way, to.key());
                way.forEach(w -> s.go(w, 0));
                assertEquals(to.key(), s.focused() == null ? null : s.focused().key(), way.toString());
            }
        }));
    }

    @Test
    void whatIsNotThereHasNone() {
        assertNull(Route.to(open("01"), "look:no_such_look"));
    }

    @Test
    void thereAlreadyIsNoKey() {
        ScreenState s = open("01");
        Route.to(s, "tab:guns").forEach(w -> s.go(w, 0));
        assertEquals(List.of(), Route.to(s, "tab:guns"));
    }

    @Test
    void whatADrawGaveIsGoneThroughToo() {
        PlayServer server = new PlayServer(Fixture.read("11"));
        ResultState s = ResultState.ten(server, Widths.FONT, new Approved.Server(Widths.DIR).picture("11").got(), null, 0);
        for (Node n : List.copyOf(s.scene().nodes())) {
            List<Sweep.Way> way = Route.to(s, n.key());
            assertNotNull(way, n.key());
            way.forEach(s::go);
            assertEquals(n.key(), s.focused().key());
        }
    }

    /** The visit the check in the game makes, with the same buttons: what it needs is there, and does what it says. */
    @Test
    void aWholeVisitWithTheKeys() {
        PlayServer server = new PlayServer(Fixture.read("01"));
        server.record = server.record.withBalance(Wallet.CREDITS, 9000).withBalance(Wallet.PIGMENT, 3000);
        ScreenState s = new ScreenState(server, Widths.FONT, ScreenState.Last.NONE);
        Visit v = new Visit(server, s);
        assertNull(s.focused());
        for (String page : List.of("tab:looks", "tab:guns", "tab:draw")) {
            v.press(page);
            for (Node n : List.copyOf(s.scene().nodes())) {
                v.focus(n.key());
            }
        }
        v.press("tab:looks");
        UnlockRecord r = server.record;
        v.press("look:waves");
        v.press("layer:type");
        r = v.is(r.withType("rifle", new UnlockRecord.Look("waves")));
        v.press("layer:gun");
        r = v.is(r.withGun("tacz:ak47", null));
        v.press("look:!");
        v.press("layer:gun");
        r = v.is(r.withGun("tacz:ak47", UnlockRecord.Plain.PLAIN));
        v.press("look:marble");
        v.press("star:marble");
        assertTrue(server.record.favorites().contains("marble"));
        r = server.record;
        v.press("random:unlocked");
        v.press("layer:default");
        r = v.is(r.withFallback(UnlockRecord.Random.UNLOCKED));
        v.press(v.node(Act.Kind.REROLL));
        r = v.is(r.nextRound());
        // the box
        String look = s.scene().nodes().stream().map(Node::act).filter(a -> a.kind() == Act.Kind.PREVIEW)
                .map(Act::on).filter(l -> UnlockRecord.LOOK.matcher(l).matches() && !server.record.has(l)
                        && Fixture.LOOKS.on(l, "tacz:ak47")).findFirst().orElseThrow();
        v.press("look:" + look);
        v.press(v.node(Act.Kind.ASK_LOOK));
        s.press(true, v.later());
        assertNull(s.scene().node("box:no"), "Enter straight on the box closes it");
        r = v.is(r);
        v.press(v.node(Act.Kind.ASK_LOOK));
        v.press("box:yes");
        assertTrue(server.record.has(look));
        assertTrue(s.back(v.later()), "the preview is left, not the screen");
        // the guns
        s.turn(1, v.later());
        v.focus("guns:search");
        s.search("870", v.later());
        v.press("gun:tacz:m870");
        assertEquals("tacz:m870", s.last().gun());
        // the draws
        v.press("tab:draw");
        v.press("pool:series.metal");
        r = server.record;
        v.press("draw:trade");
        s.press(true, v.later());
        r = v.is(r);
        v.press("draw:trade");
        for (int k = 0; k < 4; k++) {
            s.erase(v.later());
        }
        s.digit(5, v.later());
        s.digit(0, v.later());
        v.press("box:yes");
        assertEquals(r.balance(Wallet.PIGMENT) - 50, server.record.balance(Wallet.PIGMENT));
        long credits = server.record.balance(Wallet.CREDITS);
        v.press("draw:one");
        assertEquals(credits - 140, server.record.balance(Wallet.CREDITS));
        v.press("draw:ten");
        assertEquals(credits - 140 - 1400, server.record.balance(Wallet.CREDITS));
    }

    private static final class Visit {
        private final PlayServer server;
        private final ScreenState s;
        private long now = 1;

        Visit(PlayServer server, ScreenState s) {
            this.server = server;
            this.s = s;
        }

        /** After a button that has just come takes a press. */
        long later() {
            return now += 2 * ScreenState.GUARD;
        }

        void focus(String node) {
            List<Sweep.Way> way = Route.to(s, node);
            assertNotNull(way, node);
            way.forEach(w -> s.go(w, later()));
            assertEquals(node, s.focused().key());
        }

        void press(String node) {
            focus(node);
            assertTrue(s.press(true, later()), () -> node + " does nothing: " + s.focused());
            if (server.asking()) {
                s.ended(server.answer(), later());
            }
        }

        String node(Act.Kind kind) {
            return s.scene().nodes().stream().filter(n -> n.act().kind() == kind).findFirst().orElseThrow().key();
        }

        UnlockRecord is(UnlockRecord r) {
            assertEquals(r, server.record);
            return r;
        }
    }
}
