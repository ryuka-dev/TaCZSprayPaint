package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.UnlockRecord;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * In every language and window: nothing lies outside, no text on another or less than a space from it, only names are
 * cut, the gun can be seen.
 */
class SceneWidthTest {
    private static final int[][] SIZES = {{320, 240}, {427, 240}, {480, 270}};
    private static final int LEAST_GUN = 23;

    private final Set<String> problems = new TreeSet<>();

    @Test
    void everyLanguageFits() {
        Set<String> tried = new TreeSet<>();
        Widths.FONT.unknown.clear();
        for (String number : Fixture.numbers()) {
            Fixture f = Fixture.read(number);
            if (f.scene() == null) {
                continue;
            }
            for (Map.Entry<String, Words> words : Languages.words(f).entrySet()) {
                tried.add(words.getKey());
                for (int[] size : SIZES) {
                    Fixture as = f.as(words.getValue(), size[0], size[1]);
                    check(as, words.getKey() + " " + as.number + " " + size[0]);
                }
            }
        }
        assertEquals(Languages.all(), tried);
        assertEquals(Set.of(), Widths.FONT.unknown, "how wide the game's font draws these is not in ui/widths.json");
        assertEquals("", String.join("\n", problems));
    }

    /** What a cell says under its look has the cell's width alone, and few of the pictures' looks have it. */
    @Test
    void whatACellSaysFitsIt() {
        Fixture f = Fixture.read("01");
        for (Map.Entry<String, Words> words : Languages.words(f).entrySet()) {
            for (int[] size : SIZES) {
                Fixture as = f.as(words.getValue(), size[0], size[1]);
                float cell = (float) as.scene().nodes().stream().filter(n -> n.key().startsWith(LooksPage.CELL))
                        .mapToDouble(Node::w).min().orElseThrow();
                // the strip across a look keeps two pixels at both ends
                Map.of(Texts.DRAW_ONLY, 0, Texts.CAN_ONLY, 0, Texts.NOT_HERE, 4).forEach((key, less) -> {
                    String says = words.getValue().say(key);
                    if (as.wrap.width(says) > cell - less) {
                        problems.add(words.getKey() + " " + size[0] + ": wider than the " + (cell - less)
                                + " of a cell: " + says);
                    }
                });
            }
        }
        assertEquals("", String.join("\n", problems));
    }

    /** A language may have the currency's name last: where that is left out, nothing is left of it. */
    @Test
    void aButtonWithoutTheCurrencyEndsWithItsNumber() {
        Fixture f = Fixture.read("07");
        Words last = saying(f, Set.of(Texts.DRAW_TEN, Texts.DRAW_ONE), with -> (with[0].equals("") ? ""
                : "more than there is room for on any button ") + with[1] + " " + with[0]);
        List<String> labels = f.as(last, 427, 240).scene().under().stream().filter(Op.Button.class::isInstance)
                .map(b -> ((Op.Button) b).label()).filter(l -> l.matches("[\\d., ]+")).toList();
        assertEquals(2, labels.size());
        labels.forEach(l -> assertEquals(l.strip(), l));
    }

    /** The amount's label goes above its field where it does not fit beside it: the box is higher by those lines. */
    @Test
    void theBoxIsAsHighAsItsLabelTakes() {
        Fixture f = Fixture.read("29");
        String label = "So many of the points that duplicates gave are to be exchanged";
        Op.Fill plain = box(f.as(saying(f, Set.of(Texts.AMOUNT), with -> "N"), 320, 240).scene());
        Op.Fill higher = box(f.as(saying(f, Set.of(Texts.AMOUNT), with -> label), 320, 240).scene());
        int lines = f.wrap.wrap(label, (int) (plain.x1() - plain.x0()) - 24).size();
        assertEquals(plain.y1() - plain.y0() + 10 * lines + 2, higher.y1() - higher.y0());
    }

    private static Op.Fill box(Scene s) {
        return s.over().stream().filter(o -> o instanceof Op.Fill r && r.argb() == Tone.BOX_EDGE)
                .map(Op.Fill.class::cast).findFirst().orElseThrow();
    }

    /** The picture's words, but for these keys. */
    private static Words saying(Fixture f, Set<String> keys, Function<Object[], String> says) {
        Words names = f.facts.words();
        return (Words) Proxy.newProxyInstance(Words.class.getClassLoader(), new Class<?>[]{Words.class},
                (self, method, args) -> method.getName().equals("say") && keys.contains((String) args[0])
                        ? says.apply((Object[]) args[1]) : method.invoke(names, args));
    }

    /** What the pictures do not show: a look put on every gun, where the gun in hand keeps another. */
    @Test
    void whatWasPutOnEveryGunFitsInEveryLanguage() {
        Widths.FONT.unknown.clear();
        for (String number : List.of("09", "11")) {
            Fixture f = Fixture.read(number);
            for (Map.Entry<String, Words> words : Languages.words(f).entrySet()) {
                for (int[] size : SIZES) {
                    for (UnlockRecord.Choice own : Arrays.asList(null, UnlockRecord.Plain.PLAIN,
                            new UnlockRecord.Look("damascus"))) {
                        Fixture as = f.as(words.getValue(), size[0], size[1]);
                        PlayServer server = PlayServer.rich(as);
                        server.record = server.record.withFallback(null).withType("rifle", null)
                                .withGun("tacz:ak47", own);
                        Got got = new Got("waves", 3, true, false, 0, false);
                        ResultState s = number.equals("09") ? ResultState.reveal(server, Widths.FONT, got, "tacz:ak47", 0)
                                : ResultState.ten(server, Widths.FONT, List.of(got), "tacz:ak47", 0);
                        Node all = s.scene().node(ResultScenes.PUT_ON_ALL);
                        assertTrue(s.click(all.x() + 5, all.y() + 5, 10_000));
                        check(as, s.scene(), words.getKey() + " " + number + " " + size[0] + " on all, its own " + own);
                    }
                }
            }
        }
        assertEquals(Set.of(), Widths.FONT.unknown, "how wide the game's font draws these is not in ui/widths.json");
        assertEquals("", String.join("\n", problems));
    }

    private void check(Fixture f, String where) {
        check(f, f.scene(), where);
    }

    private void check(Fixture f, Scene s, String where) {
        Fits.problems(s, f.facts, f.wrap).forEach(p -> problems.add(where + ": " + p));
        List<List<Op>> parts = List.of(s.under(), s.moving(), s.over());
        for (List<Op> part : parts) {
            boolean moving = part == s.moving();
            for (Op op : part) {
                float[] r = box(f, op);
                float x0 = moving ? s.scroll().clip().x0() : 0;
                float x1 = moving ? s.scroll().clip().x1() : s.width();
                if (r != null && (r[0] < x0 || r[2] > x1 || !moving && (r[1] < 0 || r[3] > s.height()))) {
                    problems.add(where + ": outside: " + name(op));
                }
                if (op instanceof Op.Text t && t.text().endsWith(Wrap.MORE)) {
                    cut(f, where, t.runs().get(t.runs().size() - 1).text());
                }
                if (op instanceof Op.Button b) {
                    if (f.wrap.width(b.label()) > b.w() - 2) {
                        problems.add(where + ": a label wider than its button: " + b.label());
                    }
                }
            }
            for (int i = 0; i < part.size(); i++) {
                for (int j = i + 1; j < part.size(); j++) {
                    if (on(solid(f, part.get(i)), solid(f, part.get(j)))) {
                        problems.add(where + ": on each other: " + name(part.get(i)) + " / " + name(part.get(j)));
                    }
                }
            }
        }
        if (s.stage() != null && !f.page.equals("reveal")) {
            float high = (float) s.under().stream().filter(Op.Gun.class::isInstance)
                    .mapToDouble(g -> g.bottom() - g.top()).max().orElse(0);
            if (high < LEAST_GUN) {
                problems.add(where + ": the gun has only " + high);
            }
        }
        nodes(f, where, s);
    }

    /** Every node's middle is its own, and none lies on another but a star on its cell. */
    private void nodes(Fixture f, String where, Scene s) {
        for (Node n : s.nodes()) {
            int at = s.into(n, 0);
            float y = n.y() + n.h() / 2 - (n.moving() ? at : 0);
            Node hit = s.at(n.x() + n.w() / 2, y, at);
            if (hit != n) {
                problems.add(where + ": pointing at the middle of " + n.key() + " is " + (hit == null ? null : hit.key()));
            }
        }
    }

    private void cut(Fixture f, String where, String text) {
        String stem = text.substring(0, text.length() - Wrap.MORE.length());
        List<String> names = new ArrayList<>();
        f.facts.table().looks().keySet().forEach(l -> names.add(f.facts.words().look(l)));
        f.facts.table().typeOf().keySet().forEach(g -> names.add(f.facts.words().gun(g)));
        f.facts.types().forEach(t -> names.add(f.facts.words().say(Texts.layer(LookPick.Layer.TYPE), f.facts.words().type(t))));
        // a name's second line is cut where it does not fit
        if (names.stream().noneMatch(n -> n.contains(stem) || n.replace(" ", "").contains(stem.replace(" ", "")))) {
            problems.add(where + ": cut: " + text);
        }
    }

    private static float[] box(Fixture f, Op op) {
        if (op instanceof Op.Fill r) {
            return new float[]{r.x0(), r.y0(), r.x1(), r.y1()};
        }
        if (op instanceof Op.Text t) {
            return new float[]{t.x(), t.y(), t.x() + f.wrap.width(t.text()) * t.scale() - 1, t.y() + 8 * t.scale()};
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
    private static float[] solid(Fixture f, Op op) {
        return op instanceof Op.Fill ? null : box(f, op);
    }

    private static boolean on(float[] a, float[] b) {
        return a != null && b != null && a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    private static String name(Op op) {
        return op instanceof Op.Text t ? "\"" + t.text() + "\"" : op instanceof Op.Button b ? "[" + b.label() + "]"
                : op.toString();
    }
}
