package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Whether a scene can be read as it is laid out, for tests and for the development check in the game: nothing lies
 * outside the window, no text on another or so near that both read as one, only names are cut, the gun is large enough
 * to be seen, and whatever can be pressed can be pointed at.
 */
final class Fits {
    /** How high the gun is drawn at the least. */
    private static final int LEAST_GUN = 23;
    /** What is empty between two things beside each other at the least: a space of the game's font. */
    private static final int LEAST_GAP = 4;
    /** Two things are beside each other when they have so much of their height in common: half a line. */
    private static final int BESIDE = 4;
    /** How high a plate is, and where the text on it begins. */
    private static final int PLATE = 11;
    private static final int PLATE_LEFT = 3;
    private static final int PLATE_TOP = 2;

    private final Scene scene;
    private final Facts facts;
    private final Wrap wrap;
    private final List<String> problems = new ArrayList<>();

    private Fits(Scene scene, Facts facts, Wrap wrap) {
        this.scene = scene;
        this.facts = facts;
        this.wrap = wrap;
    }

    /** What is wrong with it, each in a line; none when nothing is. */
    static List<String> problems(Scene scene, Facts facts, Wrap wrap) {
        Fits f = new Fits(scene, facts, wrap);
        f.part(scene.under(), false);
        f.part(scene.moving(), true);
        f.part(scene.over(), false);
        f.gun();
        f.nodes();
        return f.problems;
    }

    private void part(List<Op> part, boolean moving) {
        for (Op op : part) {
            float[] r = box(op);
            float x0 = moving ? scene.scroll().clip().x0() : 0;
            float x1 = moving ? scene.scroll().clip().x1() : scene.width();
            if (r != null && (r[0] < x0 || r[2] > x1 || !moving && (r[1] < 0 || r[3] > scene.height()))) {
                problems.add("outside: " + name(op));
            }
            if (op instanceof Op.Text t && t.text().endsWith(Wrap.MORE)) {
                cut(t.runs().get(t.runs().size() - 1).text());
            }
            if (op instanceof Op.Button b && wrap.width(b.label()) > b.w() - 2) {
                problems.add("a label wider than its button: " + b.label());
            }
        }
        for (int i = 0; i < part.size(); i++) {
            for (int j = i + 1; j < part.size(); j++) {
                if (on(solid(part.get(i)), solid(part.get(j)))) {
                    problems.add("on each other: " + name(part.get(i)) + " / " + name(part.get(j)));
                }
            }
        }
        gaps(part);
    }

    /**
     * Texts, buttons and plates beside each other are a space apart. What is a picture is not looked at, as those are put
     * close on purpose: a mark by its own text, the star on a cell beside the plate there, a gun or a pattern by its
     * name. Nor is a text and what it stands on: the label of a button, a cell, a row.
     */
    private void gaps(List<Op> part) {
        List<Op> of = new ArrayList<>();
        List<float[]> at = new ArrayList<>();
        for (int i = 0; i < part.size(); i++) {
            Op op = part.get(i);
            if (op instanceof Op.Text || op instanceof Op.Button) {
                float[] plate = op instanceof Op.Text t && i > 0 ? plate(part.get(i - 1), t) : null;
                of.add(op);
                at.add(plate == null ? box(op) : plate);
            }
        }
        for (int i = 0; i < of.size(); i++) {
            for (int j = i + 1; j < of.size(); j++) {
                float[] a = at.get(i);
                float[] b = at.get(j);
                float gap = Math.max(a[0], b[0]) - Math.min(a[2], b[2]);
                if (Math.min(a[3], b[3]) - Math.max(a[1], b[1]) >= BESIDE && gap < LEAST_GAP
                        && !on(box(of.get(i)), box(of.get(j)))) {
                    problems.add("only " + gap + " apart: " + name(of.get(i)) + " / " + name(of.get(j)));
                }
            }
        }
    }

    /** The ground of a text that has one of its own ({@link Pen#plate}). */
    @Nullable
    private float[] plate(Op under, Op.Text t) {
        return under instanceof Op.Fill f && f.y1() - f.y0() == PLATE && t.x() - f.x0() == PLATE_LEFT
                && t.y() - f.y0() == PLATE_TOP ? box(f) : null;
    }

    /** A result's gun is on a stage of its own, not in the scene. */
    private void gun() {
        double high = scene.under().stream().filter(Op.Gun.class::isInstance).mapToDouble(g -> g.bottom() - g.top()).max()
                .orElse(LEAST_GUN);
        if (high < LEAST_GUN) {
            problems.add("the gun has only " + high);
        }
    }

    /** Every node's middle is its own, and none lies on another but a star on its cell. */
    private void nodes() {
        for (Node n : scene.nodes()) {
            int at = scene.into(n, 0);
            float y = n.y() + n.h() / 2 - (n.moving() ? at : 0);
            Node hit = scene.at(n.x() + n.w() / 2, y, at);
            if (hit != n) {
                problems.add("pointing at the middle of " + n.key() + " is " + (hit == null ? null : hit.key()));
            }
        }
    }

    private void cut(String text) {
        String stem = text.substring(0, text.length() - Wrap.MORE.length());
        List<String> names = new ArrayList<>();
        Words words = Words.clean(facts.words());
        facts.table().looks().keySet().forEach(l -> names.add(words.look(l)));
        facts.table().typeOf().keySet().forEach(g -> names.add(words.gun(g)));
        facts.types().forEach(t -> names.add(words.say(Texts.layer(LookPick.Layer.TYPE), words.type(t))));
        names.add(facts.creditsName());
        names.add(facts.pigmentName());
        // a name's second line is cut where it does not fit
        if (names.stream().noneMatch(n -> n.contains(stem) || n.replace(" ", "").contains(stem.replace(" ", "")))) {
            problems.add("cut: " + text);
        }
    }

    @Nullable
    private float[] box(Op op) {
        if (op instanceof Op.Fill r) {
            return new float[]{r.x0(), r.y0(), r.x1(), r.y1()};
        }
        if (op instanceof Op.Text t) {
            return new float[]{t.x(), t.y(), t.x() + wrap.width(t.text()) * t.scale() - 1, t.y() + 8 * t.scale()};
        }
        if (op instanceof Op.Button b) {
            return new float[]{b.x(), b.y(), b.x() + b.w(), b.y() + b.h()};
        }
        if (op instanceof Op.Icon i) {
            return new float[]{i.x(), i.y(), i.x() + 7, i.y() + 8};
        }
        if (op instanceof Op.Edit e) {
            return new float[]{e.x() - 1, e.y() - 1, e.x() + e.w() + 1, e.y() + e.h() + 1};
        }
        return null;
    }

    /** What nothing written may lie on. */
    @Nullable
    private float[] solid(Op op) {
        return op instanceof Op.Fill ? null : box(op);
    }

    private static boolean on(@Nullable float[] a, @Nullable float[] b) {
        return a != null && b != null && a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    private static String name(Op op) {
        return op instanceof Op.Text t ? "\"" + t.text() + "\"" : op instanceof Op.Button b ? "[" + b.label() + "]"
                : op.toString();
    }
}
