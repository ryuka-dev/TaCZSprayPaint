package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Putting what is drawn together by kind changes no pixel: everything is drawn once, and of two things that touch the
 * one that was drawn first still is. Where things are is told here apart from what is tested.
 */
class LayersTest {
    private record Drawn(Op op, int layer, List<float[]> where) {
        boolean touches(Drawn o) {
            for (float[] a : where) {
                for (float[] b : o.where) {
                    if (Math.max(a[0], b[0]) < Math.min(a[2], b[2]) && Math.max(a[1], b[1]) < Math.min(a[3], b[3])) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static List<float[]> where(Op op) {
        if (op instanceof Op.Fill f) {
            return List.of(new float[]{f.x0(), f.y0(), f.x1(), f.y1()});
        } else if (op instanceof Op.Frame f) {
            return List.of(new float[]{f.x0(), f.y0(), f.x1(), f.y0() + 1}, new float[]{f.x0(), f.y1() - 1, f.x1(), f.y1()},
                    new float[]{f.x0(), f.y0(), f.x0() + 1, f.y1()}, new float[]{f.x1() - 1, f.y0(), f.x1(), f.y1()});
        } else if (op instanceof Op.Text t) {
            // letters are 8 high at most, their shadow one further right and down
            return List.of(new float[]{t.x(), t.y(), t.x() + Widths.FONT.width(t.text()) * t.scale(),
                    t.y() + 9 * t.scale()});
        } else if (op instanceof Op.Button b) {
            return List.of(new float[]{b.x(), b.y(), b.x() + b.w(), b.y() + b.h()});
        } else if (op instanceof Op.Edit e) {
            return List.of(new float[]{e.x() - 1, e.y() - 1, e.x() + e.w() + 1, e.y() + e.h() + 1});
        } else if (op instanceof Op.Swatch s) {
            return List.of(new float[]{s.x(), s.y(), s.x() + s.w(), s.y() + s.h()});
        } else if (op instanceof Op.Silhouette s) {
            return List.of(new float[]{s.x(), s.y(), s.x() + s.w(), s.y() + s.h()});
        } else if (op instanceof Op.Icon i) {
            int out = i.outlined() ? 1 : 0;
            int w = i.mark() == Op.Mark.LOCK ? 7 : 9;
            int h = i.mark() == Op.Mark.LOCK ? 8 : 9;
            return List.of(new float[]{i.x() - out, i.y() - out, i.x() + w + out, i.y() + h + out});
        } else if (op instanceof Op.Gun g) {
            return List.of(new float[]{g.x0() - 4, g.y0() - 2, g.x1() + 4, g.y1() + 2});
        } else if (op instanceof Op.Bar b) {
            return List.of(new float[]{b.x(), b.y0(), b.x() + 6, b.y1()});
        }
        // a clip: everything after it is after it
        return List.of(new float[]{-10_000, -10_000, 10_000, 10_000});
    }

    /** What a button says is drawn over it: at {@code rint(x + w / 2 - width / 2)}, {@code y + floor((h - 8) / 2)}. */
    private static List<Op> apart(List<Op> ops) {
        List<Op> out = new ArrayList<>();
        for (Op op : ops) {
            out.add(op);
            if (op instanceof Op.Button b) {
                out.add(new Op.Text(List.of(new Op.Run(b.label(), b.face() == Op.Face.OFF ? 0xA0A0A0 : 0xFFFFFF)),
                        (float) Math.rint(b.x() + b.w() / 2 - Widths.FONT.width(b.label()) / 2f),
                        b.y() + (float) Math.floor((b.h() - 8) / 2), 1, true));
            }
        }
        return out;
    }

    private static Layers.Kind kind(Op op) {
        return op instanceof Op.Text ? Layers.Kind.TEXT : op instanceof Op.Button ? Layers.Kind.BUTTON
                : op instanceof Op.Swatch || op instanceof Op.Silhouette ? Layers.Kind.PICTURE
                : op instanceof Op.Gun || op instanceof Op.Edit ? Layers.Kind.OWN
                : op instanceof Op.Clip || op instanceof Op.Unclip ? Layers.Kind.CLIP : Layers.Kind.FILL;
    }

    private static void check(String what, List<Op> ops) {
        List<Layers.Layer> layers = new Layers(Widths.FONT).of(ops);
        List<Drawn> now = new ArrayList<>();
        for (int l = 0; l < layers.size(); l++) {
            for (Op op : layers.get(l).ops()) {
                assertEquals(kind(op), layers.get(l).kind(), what);
                now.add(new Drawn(op, l, where(op)));
            }
        }
        List<Op> want = apart(ops);
        assertEquals(want.size(), now.size(), what + ": as many things");
        // where each is drawn now, in the order they were drawn in; of two alike, the first is the first
        List<Drawn> before = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        boolean[] taken = new boolean[now.size()];
        for (Op op : want) {
            int found = 0;
            while (found < now.size() && (taken[found] || !now.get(found).op().equals(op))) {
                found++;
            }
            assertTrue(found < now.size(), () -> what + ": not drawn: " + op);
            taken[found] = true;
            before.add(now.get(found));
            at.add(found);
        }
        for (int i = 0; i < before.size(); i++) {
            for (int j = i + 1; j < before.size(); j++) {
                Drawn a = before.get(i);
                Drawn b = before.get(j);
                if (a.touches(b)) {
                    assertTrue(at.get(i) < at.get(j), () -> what + ": " + b.op() + " was drawn over " + a.op());
                    // letters of a layer are as near as each other: one over another would be hidden in part
                    assertTrue(kind(a.op()) != Layers.Kind.TEXT || kind(b.op()) != Layers.Kind.TEXT
                            || a.layer() < b.layer(), () -> what + ": letters on letters: " + a.op() + " " + b.op());
                }
            }
        }
    }

    @TestFactory
    Stream<DynamicTest> everyPictureIsDrawnTheSame() {
        return Fixture.numbers().stream().map(Fixture::read).filter(f -> f.scene() != null)
                .map(f -> DynamicTest.dynamicTest(f.toString(), () -> {
                    Scene scene = f.scene();
                    int most = scene.scroll() == null ? 0 : scene.scroll().most();
                    for (int at = 0; at <= most; at += Math.max(1, most / 5)) {
                        List<Op> ops = scene.drawn(at);
                        check(f + " at " + at, List.copyOf(ops));
                        // and with the line around each thing that can have the focus
                        for (Node n : scene.nodes()) {
                            if (scene.seen(n, at)) {
                                List<Op> ringed = new ArrayList<>(ops);
                                ringed.addAll(scene.ring(n, at));
                                check(f + " at " + at + " on " + n.key(), ringed);
                            }
                        }
                    }
                }));
    }

    @Test
    void aPageTakesLessThanHalfTheCalls() {
        for (String number : List.of("01", "04", "05", "07", "28")) {
            List<Op> ops = Fixture.read(number).scene().drawn(0);
            List<Layers.Kind> kinds = apart(ops).stream().map(LayersTest::kind).toList();
            // a picture has a texture of its own: it is a call whatever is around it
            int before = 0;
            for (int i = 0; i < kinds.size(); i++) {
                before += i == 0 || kinds.get(i) != kinds.get(i - 1) && kinds.get(i) != Layers.Kind.PICTURE ? 1 : 0;
            }
            long now = new Layers(Widths.FONT).of(ops).stream().filter(l -> l.kind() != Layers.Kind.PICTURE).count();
            assertTrue(now * 2 < before, number + ": " + now + " of " + before);
        }
    }

    @Test
    void theSameListIsSortedOnce() {
        ScreenState s = new ScreenState(new PlayServer(Fixture.read("01")), Widths.FONT, ScreenState.Last.NONE);
        Layers layers = new Layers(Widths.FONT);
        List<Op> drawn = s.drawn();
        List<Layers.Layer> sorted = layers.of(drawn);
        s.update(100);
        s.point(200, 120, 100);
        assertSame(drawn, s.drawn());
        assertSame(sorted, layers.of(s.drawn()));
        s.wheel(-1, 200);
        assertNotSame(drawn, s.drawn());
        assertNotSame(sorted, layers.of(s.drawn()));
        // the line around what has the focus comes with the first key
        List<Op> scrolled = s.drawn();
        s.go(Sweep.Way.DOWN, 300);
        assertNotSame(scrolled, s.drawn());
    }
}
