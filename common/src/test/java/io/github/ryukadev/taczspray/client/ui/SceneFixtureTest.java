package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonArray;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The screens laid out here are, operation by operation, the approved pictures of them. */
class SceneFixtureTest {
    @Test
    void everyPictureIsHere() {
        assertEquals(41, Fixture.numbers().size());
    }

    @TestFactory
    Stream<DynamicTest> asDrawn() {
        return Fixture.numbers().stream().map(Fixture::read).filter(f -> f.scene() != null)
                .map(f -> DynamicTest.dynamicTest(f.toString(), () -> compare(f)));
    }

    private static void compare(Fixture f) {
        Scene scene = f.scene();
        int at = scene.clamp(f.scroll());
        List<Op> drawn = scene.drawn(at);
        if (scene.focus() != null) {
            drawn.addAll(scene.ring(scene.node(scene.focus()), at));
        }
        String hover = f.json.has("hover") ? "layer:" + f.json.get("hover").getAsString() : null;
        List<Op> got = drawn.stream().map(o -> o instanceof Op.Button b ? new Op.Button(b.label(), b.x(), b.y(), b.w(),
                b.h(), b.face() == Op.Face.ON && b.node().equals(hover) ? Op.Face.HOVER : b.face(), "") : o).toList();
        List<Op> want = seen(f.ops());
        for (int i = 0; i < Math.max(got.size(), want.size()); i++) {
            Op g = i < got.size() ? got.get(i) : null;
            Op w = i < want.size() ? want.get(i) : null;
            if (g == null || !g.equals(w)) {
                StringBuilder said = new StringBuilder("operation " + i + " of " + want.size() + " (got "
                        + got.size() + ")");
                for (int j = Math.max(0, i - 2); j < i + 4; j++) {
                    said.append("\n  ").append(j).append(" want ").append(j < want.size() ? want.get(j) : null)
                            .append("\n  ").append(j).append(" got  ").append(j < got.size() ? got.get(j) : null);
                }
                fail(said.toString());
            }
        }
        if (f.staged() != null) {
            Scene.Stage s = scene.stage();
            String look = s.painted() ? f.facts.painted().get(s.gun()) : s.pick() == null ? "" : s.pick().look();
            assertEquals(f.staged(), s.gun() + " " + look);
        }
    }

    /** What a picture drew of what scrolls, without what lies wholly outside: a scene leaves that out. */
    private static List<Op> seen(List<Op> ops) {
        List<Op> out = new ArrayList<>();
        Op.Clip clip = null;
        for (Op o : ops) {
            if (o instanceof Op.Clip c) {
                clip = c;
            } else if (o instanceof Op.Unclip) {
                clip = null;
            } else if (clip != null && (o.bottom() <= clip.y0() || o.top() >= clip.y1())) {
                continue;
            }
            out.add(o);
        }
        return out;
    }

    @Test
    void theLinesOnItems() {
        Fixture f = Fixture.read("14");
        List<List<List<Op.Run>>> want = new ArrayList<>();
        for (var tip : f.json.getAsJsonArray("tips")) {
            List<List<Op.Run>> lines = new ArrayList<>();
            tip.getAsJsonArray().forEach(l -> lines.add(Fixture.runs((JsonArray) l)));
            want.add(lines.subList(1, lines.size()));
        }
        String gun = "tacz:ak47";
        assertEquals(6, want.size());
        assertEquals(want.get(0), Tips.gun(with(f, "waves", null), f.wrap, gun, true));
        assertEquals(want.get(1), Tips.gun(with(f, "waves", "sakura"), f.wrap, gun, true));
        assertEquals(want.get(2), Tips.gun(with(f, "waves", null), f.wrap, gun, false));
        assertEquals(want.get(3), Tips.gun(f.facts, f.wrap, "other:gun", true));
        assertEquals(want.get(4), Tips.can(f.facts, f.wrap, false));
        assertEquals(want.get(5), Tips.can(f.facts, f.wrap, true));
    }

    /** The player of the picture with a look for the gun's type, none of its own, and perhaps paint on it. */
    private static Facts with(Fixture f, String look, String paint) {
        Facts a = f.facts;
        var config = new io.github.ryukadev.taczspray.UnlockWire.Config(a.config().favorites(), java.util.Map.of(),
                java.util.Map.of("rifle", new io.github.ryukadev.taczspray.UnlockRecord.Look(look)), null);
        return new Facts(a.language(), 0, a.width(), a.height(), a.player(), a.view(), config, a.mine(), a.table(),
                a.rules(), a.words(), a.types(), a.carried(), a.held(),
                paint == null ? java.util.Map.of() : java.util.Map.of("tacz:ak47", paint), a.plain(), a.alone(), a.craft());
    }

    /** The screen that is not opened in spray mode: the game writes these two lines itself. */
    @Test
    void theLinesInSprayMode() {
        Fixture f = Fixture.read("35");
        List<Op> ops = f.ops();
        assertEquals(((Op.Text) ops.get(0)).text(), f.facts.words().say(Texts.SPRAY_WORLD));
        assertEquals(((Op.Text) ops.get(1)).text(),
                f.facts.words().say(Texts.SPRAY_ADMIN, "saves/…/taczspray/mode.toml"));
        assertTrue(ops.size() == 2);
    }
}
