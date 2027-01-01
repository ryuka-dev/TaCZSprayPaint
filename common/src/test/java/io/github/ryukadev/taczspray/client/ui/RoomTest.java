package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.UnlockOutcome;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.BinaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What gives way where a page has little room. */
class RoomTest {
    private static final int[][] SIZES = {{320, 240}, {427, 240}, {480, 270}};
    /** The pictures with the rows of the settings under a gun. */
    private static final List<String> ROWS = List.of("01", "02", "03", "04", "05", "06", "12", "13", "15", "16", "17", "18",
            "19", "20", "21", "23", "24", "25", "26", "27", "28", "30", "31", "32", "33", "36", "37", "38");

    private static long rows(Scene s) {
        return s.nodes().stream().filter(n -> n.key().startsWith("odds:look:") || n.key().equals("odds:more"))
                .map(Node::y).distinct().count();
    }

    private static List<Op.Text> texts(List<Op> ops) {
        return ops.stream().filter(o -> o instanceof Op.Text).map(o -> (Op.Text) o).toList();
    }

    /** In every language, in the narrowest window and the usual ones. */
    private static void everywhere(String number, BiConsumer<Fixture, String> test) {
        everywhere(Fixture.read(number), SIZES, test);
    }

    private static void everywhere(Fixture f, int[][] sizes, BiConsumer<Fixture, String> test) {
        for (Map.Entry<String, Words> words : Languages.words(f).entrySet()) {
            for (int[] size : sizes) {
                test.accept(f.as(words.getValue(), size[0], size[1]), words.getKey() + " " + size[0]);
            }
        }
    }

    /**
     * On the page of the draws both chances of each grade, how far the guarantee is, the chance of something new and that
     * the guarantee gives no pigment are seen without scrolling, in every language: the rows of looks give way.
     */
    @Test
    void theChancesComeBeforeMoreLooks() {
        everywhere("22", (f, where) -> {
            Scene s = f.scene();
            assertNull(s.scroll(), where);
            assertTrue(rows(s) >= 1, where);
            assertTrue(s.node("odds:next").bottom() - 2 <= f.facts.height() - (f.facts.width() < 400 ? 16 : 6), where);
            List<Op.Text> texts = texts(s.under());
            Node rarest = s.node("odds:5");
            Node commonest = s.node("odds:1");
            for (Node grade : List.of(rarest, commonest)) {
                List<Op.Text> of = texts.stream().filter(t -> t.y() >= grade.y() && t.y() < grade.bottom()
                        && t.x() > grade.x() && t.text().endsWith("%")).toList();
                assertEquals(2, of.size(), where + ": " + of);
            }
            // what the two are stands over them, whole
            StringBuilder over = new StringBuilder();
            texts.stream().filter(t -> t.runs().get(0).colour() == Tone.HINT && t.x() >= rarest.x()
                    && t.y() < rarest.y() && t.y() > s.node("odds:more").bottom()).forEach(t -> over.append(t.text()));
            for (String heading : List.of(Texts.COLUMN_BASE, Texts.COLUMN_LONG)) {
                for (String word : f.facts.words().say(heading).split(" ")) {
                    assertTrue(over.indexOf(word) >= 0, where + " " + word + " in " + over);
                }
            }
        });
    }

    /**
     * In the table of chances nothing runs into what is beside it: not two numbers, two headings, nor a grade's name. Not
     * where it scrolls either, which leaves it less room: with a note over it.
     */
    @Test
    void theColumnsOfChancesStandApart() {
        List<String> close = new ArrayList<>();
        int[] scrolled = {0};
        everywhere("22", (f, where) -> {
            for (Ui ui : List.of(f.ui(), f.ui().note(new Ui.Note.Told("The server did not answer. Whether anything was "
                    + "drawn is not known; what was is in the list of unlocked finishes.", List.of())))) {
                Scene s = Pages.scene(f.facts, f.wrap, new Explained(f.facts), GunIndex.of(null, f.facts), ui);
                scrolled[0] += s.scroll() == null ? 0 : 1;
                float from = s.node("odds:more").bottom();
                float to = s.node("odds:1").bottom();
                List<Beside> table = Stream.concat(texts(s.under()).stream(), texts(s.moving()).stream())
                        .filter(t -> t.y() > from && t.y() < to && t.x() >= s.node("odds:1").x()).map(Beside::of).toList();
                assertTrue(table.size() >= 3 * Finish.GRADES + 1, where + " " + table);
                close.addAll(close(where + (ui.note() == null ? "" : " with a note"), table));
            }
        });
        assertEquals(List.of(), close);
        assertTrue(scrolled[0] > 0);
    }

    /** An owner may call the currencies something of up to 32 characters, one word or several. */
    private static final List<String> LONG_NAMES = List.of("W".repeat(32), "Commemorative Spray Paint Tokens",
            "\u6F06".repeat(32));

    /** However the currencies are called, their names lie on no tab, and are told in full where they were cut. */
    @Test
    void theTabsCanBePressedWhateverTheCurrenciesAreCalled() {
        List<String> wrong = new ArrayList<>();
        for (String number : List.of("01", "04", "22")) {
            for (String name : LONG_NAMES) {
                for (List<String> names : List.of(List.of(name, name + "!".repeat(32 - name.length())),
                        List.of(name, "Ink"), List.of("Ink", name))) {
                    Fixture f = Fixture.read(number).calling(names.get(0), names.get(1));
                    everywhere(f, new int[][]{{320, 240}, {400, 240}, {427, 240}, {480, 270}}, (g, where) -> {
                        String at = number + " " + where + " " + names;
                        Scene s = g.scene();
                        for (Tab tab : Tab.values()) {
                            Node n = s.node(tab.node());
                            for (float x : new float[]{n.x() + 1, n.x() + n.w() / 2, n.right() - 1}) {
                                if (s.at(x, n.y() + n.h() / 2, 0) != n) {
                                    wrong.add(at + ": " + tab + " at " + x);
                                }
                            }
                        }
                        Fits.problems(s, g.facts, g.wrap).stream()
                                .filter(p -> s.scroll() == null || !cutGrade(g, p)).forEach(p -> wrong.add(at + ": " + p));
                        for (String of : names) {
                            assertTrue(s.node("balances").speech().contains(of), at);
                        }
                        List<String> cut = balances(s);
                        if (names.contains("Ink")) {
                            assertTrue(cut.contains("Ink"), at + " " + cut);
                        } else {
                            // two as long as each other are cut to about the same
                            assertTrue(Math.abs(Widths.FONT.width(cut.get(0)) - Widths.FONT.width(cut.get(1))) <= 12,
                                    at + " " + cut);
                        }
                        String tip = tip(s.node("balances"));
                        assertTrue(tip.contains(names.get(0).replace(" ", "")) && tip.contains(names.get(1).replace(" ", "")),
                                at + " " + tip);
                    });
                }
            }
        }
        assertEquals(List.of(), wrong.stream().map(w -> w.length() > 220 ? w.substring(0, 220) : w).limit(40).toList());
    }

    /** What the currencies are called beside the amounts. */
    private static List<String> balances(Scene s) {
        Node n = s.node("balances");
        List<Op.Run> runs = texts(s.under()).stream().filter(t -> t.x() == n.x() && t.y() == n.y() + 2).findFirst()
                .orElseThrow().runs();
        return List.of(runs.get(0).text().strip(), runs.get(2).text().strip());
    }

    /** Whether that is a grade's name cut in the table of chances: where a page scrolls, one may have to give way. */
    private static boolean cutGrade(Fixture f, String problem) {
        return IntStream.rangeClosed(1, Finish.GRADES).mapToObj(g -> f.facts.words().say(Texts.grade(g)))
                .anyMatch(g -> problem.startsWith("cut: ") && problem.endsWith(Wrap.MORE)
                        && g.startsWith(problem.substring(5, problem.length() - Wrap.MORE.length())));
    }

    /** The lines beside the pointer as one text without its spaces: they are broken anywhere. */
    private static String tip(Node n) {
        StringBuilder out = new StringBuilder();
        n.tip().forEach(l -> l.forEach(r -> out.append(r.text().replace(" ", ""))));
        return out.toString();
    }

    /** What the button that exchanges pigment says fits it, and says so of all of it beside the pointer. */
    @Test
    void theExchangeFitsItsButton() {
        int[] cut = {0};
        for (String name : LONG_NAMES) {
            everywhere(Fixture.read("22").calling("Ink", name), SIZES, (f, where) -> {
                Scene s = f.scene();
                Node n = s.node(DrawPage.TRADE);
                String label = says(s, DrawPage.TRADE);
                assertTrue(Widths.FONT.width(label) <= n.w() - 8, where + " " + label);
                assertTrue(n.speech().contains(name), where);
                if (!label.contains(name)) {
                    cut[0]++;
                    assertTrue(label.contains(Wrap.MORE), where + " " + label);
                    assertTrue(tip(n).contains(name.replace(" ", "")), where + " " + tip(n));
                }
            });
        }
        assertTrue(cut[0] > 0);
    }

    /** A grade called something longer than there is room for is cut, not its chances, and is told in full by the mouse. */
    @Test
    void aLongGradeGivesWayToItsChances() {
        String name = "Extraordinarily modified";
        everywhere("22", (named, where) -> {
            Words of = named.facts.words();
            Fixture f = named.as((Words) Proxy.newProxyInstance(Words.class.getClassLoader(), new Class<?>[]{Words.class},
                    (self, method, args) -> args[0].equals(Texts.grade(3)) ? name : method.invoke(of, args)),
                    named.facts.width(), named.facts.height());
            Scene s = f.scene();
            Node grade = s.node("odds:3");
            List<Beside> row = texts(s.under()).stream().filter(t -> t.y() >= grade.y() && t.y() < grade.bottom()
                    && t.x() >= grade.x()).map(Beside::of).toList();
            assertEquals(List.of(), close(where, row));
            assertEquals(2, row.stream().filter(b -> b.says.endsWith("%")).count(), where + " " + row);
            assertTrue(row.stream().allMatch(b -> b.x0 > grade.x() + 4), where + " " + row);
            boolean whole = row.stream().anyMatch(b -> b.says.equals(name));
            assertEquals(!whole, grade.tip().get(0).get(0).text().equals(name), where + " " + row);
        });
    }

    /** Nor does anything in the rows of the settings: what is set, the plate of the one in use, and the button. */
    @Test
    void whatIsInARowStandsApart() {
        List<String> close = new ArrayList<>();
        for (String number : ROWS) {
            everywhere(number, (f, where) -> {
                Scene s = f.scene();
                List<Beside> column = new ArrayList<>();
                int right = Pen.EDGE + LeftColumn.width(f.facts.width());
                for (Op o : s.under()) {
                    if (o instanceof Op.Button b && b.x() + b.w() <= right) {
                        column.add(new Beside(b.label(), b.x(), b.y(), b.x() + b.w(), b.y() + b.h()));
                    } else if (o instanceof Op.Text t && t.x() < right && t.y() < f.facts.height() - 12) {
                        // the letters of a plate are the only dark ones
                        column.add(t.runs().get(0).colour() == Tone.INK
                                ? new Beside(t.text(), t.x() - 3, t.y(), t.x() + Widths.FONT.width(t.text()) + 2, t.y() + 8)
                                : Beside.of(t));
                    }
                }
                assertTrue(column.size() > 6, where + " " + column);
                close.addAll(close(number + " " + where, column));
            });
        }
        assertEquals(List.of(), close);
    }

    /** Something on a line, and where it is. */
    private record Beside(String says, float x0, float y0, float x1, float y1) {
        static Beside of(Op.Text t) {
            return new Beside(t.text(), t.x(), t.y(), t.x() + Widths.FONT.width(t.text()), t.y() + 8);
        }
    }

    /** What of these is on one line with less than four between. */
    private static List<String> close(String where, List<Beside> all) {
        List<String> out = new ArrayList<>();
        for (Beside a : all) {
            for (Beside b : all) {
                boolean line = Math.min(a.y1, b.y1) - Math.max(a.y0, b.y0) > 1;
                if (a != b && line && (a.x0 < b.x0 || a.x0 == b.x0 && a.y0 < b.y0) && b.x0 - a.x1 < 4) {
                    out.add(where + ": " + a.says + "|" + b.says + " " + (b.x0 - a.x1));
                }
            }
        }
        return out;
    }

    /** What a draw costs says of what: in the row of the pool, since the buttons have no room for it in most. */
    @Test
    void aPriceSaysOfWhat() {
        everywhere("22", (f, where) -> {
            Scene s = f.scene();
            for (Node n : s.nodes()) {
                if (n.key().startsWith(DrawPage.POOL)) {
                    String says = String.join("", texts(s.under()).stream().filter(t -> t.y() >= n.y()
                            && t.y() < n.bottom() && t.x() < n.right()).map(Op.Text::text).toList());
                    for (String word : f.facts.creditsName().split(" ")) {
                        assertTrue(says.contains(word), where + " " + word + " in " + says);
                    }
                }
            }
            assertTrue(says(s, DrawPage.TEN).contains("1000"), where + " " + says(s, DrawPage.TEN));
            assertTrue(says(s, DrawPage.ONE).contains("100"), where + " " + says(s, DrawPage.ONE));
        });
    }

    /** A button that spends says what it does, in the narrowest window too. */
    @Test
    void aButtonThatSpendsSaysWhatItDoes() {
        everywhere("05", (f, where) -> {
            String full = f.facts.words().say(Texts.PRICE, "", "");
            String verb = full.substring(0, full.indexOf(" \u00B7"));
            String label = says(f.scene(), "box:yes");
            assertTrue(label.startsWith(verb) && label.contains("600"), where + " " + label);
        });
    }

    private static String says(Scene s, String node) {
        return Stream.concat(s.under().stream(), s.over().stream()).filter(o -> o instanceof Op.Button b
                && b.node().equals(node)).map(o -> ((Op.Button) o).label()).findFirst().orElseThrow();
    }

    /** The name of what is spent goes first, then digits of the amount; what the button does never. */
    @Test
    void whatAButtonLeavesOut() {
        Fixture f = Fixture.read("22");
        Pen pen = new Pen(f.facts, f.wrap);
        BinaryOperator<String> say = (n, of) -> "Unlock \u00B7 " + n + " " + of;
        String full = "Unlock \u00B7 123456 Pigment";
        for (String label : List.of(full, "Unlock \u00B7 123456", "Unlock \u00B7 124k", "Unlock")) {
            int room = pen.width(label) + 6;
            assertEquals(label, Amounts.button(pen, room, say, 123_456, "Pigment"));
            assertNotEquals(label, Amounts.button(pen, label.equals("Unlock") ? 9999 : room - 1, say, 123_456, "Pigment"));
        }
        assertEquals("9999", Amounts.brief(9999));
        assertEquals("10k", Amounts.brief(9999 + 1));
    }

    /** Under ten pulls neither a name nor its grade lies on the gun, however long it is. */
    @Test
    void whatIsWrittenOfAPullIsBesideItsGun() {
        everywhere("11", (named, where) -> {
            Fixture f = named.as(new Long(named.facts.words()), named.facts.width(), named.facts.height());
            Scene s = f.scene();
            Op.Gun gun = (Op.Gun) s.under().stream().filter(o -> o instanceof Op.Gun).findFirst().orElseThrow();
            assertTrue(gun.x1() - gun.x0() >= 100, where);
            for (Op.Text t : texts(s.under())) {
                float end = t.x() + Widths.FONT.width(t.text());
                assertFalse(t.y() < gun.y0() + 20 && t.y() + 8 > gun.y0() && end > gun.x0() && t.x() < gun.x1(),
                        where + " " + t.text());
            }
        });
    }

    /** Every look called something that is wider than most places for it. */
    private record Long(Words of) implements Words {
        @Override
        public String say(String key, Object... args) {
            return of.say(key, args);
        }

        @Override
        public String modsButton() {
            return of.modsButton();
        }

        @Override
        public String look(String look) {
            return "Golden Marble of the Morning Light over the Northern Sea (" + of.look(look) + ")";
        }

        @Override
        public String gun(String gun) {
            return of.gun(gun);
        }

        @Override
        public String type(String type) {
            return of.type(type);
        }

        @Override
        public String series(String pool) {
            return of.series(pool);
        }

        @Override
        public String told(String key, List<UnlockOutcome.Arg> args) {
            return of.told(key, args);
        }
    }

    /** That a pull is new is still read when it has the focus: the line around it goes under that. */
    @Test
    void theFocusDoesNotCutWhatIsNew() {
        Fixture f = Fixture.read("11");
        Scene s = f.scene();
        String word = f.facts.words().say(Texts.NEW);
        int seen = 0;
        for (Node n : s.nodes()) {
            if (n.act().kind() != Act.Kind.PULL) {
                continue;
            }
            List<Op> ring = s.ring(n, 0);
            boolean fresh = f.pulls().get((int) n.act().n()).fresh();
            assertEquals(fresh, texts(ring).stream().anyMatch(t -> t.text().equals(word)), n.key());
            if (fresh) {
                seen++;
                assertTrue(ring.get(0) instanceof Op.Frame && ring.get(ring.size() - 1) instanceof Op.Text);
            }
        }
        assertTrue(seen > 0);
    }

    /**
     * Nor anything else that is written, wherever the focus is: the plate of the look in use, on the gun as it is too, the
     * star, a gun's second line are drawn once more over the line.
     */
    @Test
    void theFocusCutsNothingWritten() {
        Set<String> kept = new TreeSet<>();
        for (Fixture f : Fixture.everywhere()) {
            Scene s = f.scene();
            for (Node n : s.nodes()) {
                List<Op> ring = s.ring(n, 0);
                List<Op> over = ring.stream().filter(o -> !(o instanceof Op.Frame)).toList();
                assertTrue(ring.size() > over.size());
                for (Op o : f.json.has("box") ? s.over() : n.moving() ? s.moving() : s.under()) {
                    boolean written = o instanceof Op.Text || o instanceof Op.Icon;
                    if (!written || ring.stream().noneMatch(r -> r instanceof Op.Frame line && crosses(line, o))) {
                        continue;
                    }
                    assertTrue(over.contains(o), f + " " + n.key() + " " + o);
                    kept.add(n.role() == Node.Role.STAR ? "star alone" : o instanceof Op.Icon ? "star"
                            : n.key().equals(LooksPage.CELL + LooksPage.PLAIN) ? "plain" : n.key().split(":")[0]);
                }
            }
        }
        assertEquals(Set.of("look", "plain", "star", "star alone", "gun", "carried", "pull"), kept);
    }

    /** Whether a frame's line, which is one wide, goes through where something is written. */
    private static boolean crosses(Op.Frame f, Op o) {
        float x0 = o instanceof Op.Icon i ? i.x() : ((Op.Text) o).x();
        float x1 = o instanceof Op.Icon ? x0 + 7 : x0 + Widths.FONT.width(((Op.Text) o).text()) - 1;
        float y0 = o instanceof Op.Icon i ? i.y() : ((Op.Text) o).y();
        float y1 = y0 + 8;
        boolean within = x0 >= f.x0() + 1 && x1 <= f.x1() - 1 && y0 >= f.y0() + 1 && y1 <= f.y1() - 1;
        return !within && x0 < f.x1() && x1 > f.x0() && y0 < f.y1() && y1 > f.y0();
    }

    /** What is left out of a page is told: how many looks have no cell. */
    @Test
    void aPageOfThousandsOfLooksEnds() {
        for (int count : new int[]{LooksPage.MOST, LooksPage.MOST + 1, 2 * LooksPage.MOST}) {
            for (int had : new int[]{0, 40, 1500}) {
                Facts facts = Many.facts(count, Math.min(count, had), 3);
                Scene s = Pages.scene(facts, new Wrap(Widths.FONT), new Explained(facts), GunIndex.of(null, facts),
                        new Ui(Tab.LOOKS, facts.firstGun(null), null, null, null, null, "plain", "", false, false));
                long cells = s.nodes().stream().filter(n -> n.key().startsWith(LooksPage.CELL + "look")).count();
                assertEquals(LooksPage.MOST, cells);
                Node more = s.node("looks:more");
                assertEquals(count > LooksPage.MOST, more != null);
                if (more != null) {
                    assertTrue(more.speech().contains(Integer.toString(count - LooksPage.MOST)), more.speech());
                    assertEquals(s.scroll().total(), more.bottom() + 3 - s.scroll().top(), 0.01);
                }
            }
        }
    }

    /** Beside the pointer the looks there are no cells for take no more lines than a window has. */
    @Test
    void theLooksLeftOutAreNamedInLinesThatFit() {
        Facts facts = Many.facts(2000, 40, 3);
        Scene s = Pages.scene(facts, new Wrap(Widths.FONT), new Explained(facts), GunIndex.of(null, facts),
                new Ui(Tab.DRAW, facts.firstGun(null), null, null, null, null, "plain", "", false, false));
        List<List<Op.Run>> tip = s.node("odds:more").tip();
        assertTrue(tip.size() >= 5 && tip.size() * 10 <= 220, tip.stream().map(l -> l.get(0).text()).toList().toString());
        for (List<Op.Run> l : tip) {
            assertTrue(l.stream().mapToInt(r -> Widths.FONT.width(r.text())).sum() <= 290, l.toString());
        }
    }

    /** Beside the pointer is said only what a row of the guns has no room for: it lies on the next row. */
    @Test
    void aRowThatSaysItAllIsNotSaidAgain() {
        int[] silent = {0};
        int[] idle = {0};
        int[] cut = {0};
        for (String number : List.of("04", "21")) {
            for (int[] size : SIZES) {
                Fixture f = Fixture.read(number);
                f = f.as(f.facts.words(), size[0], size[1]);
                for (Node n : f.scene().nodes()) {
                    if (!n.key().startsWith(GunsPage.GUN)) {
                        continue;
                    }
                    String gun = n.key().substring(GunsPage.GUN.length());
                    Explained.Shown shown = new Explained(f.facts).of(gun);
                    String says = String.join("|", row(f, n));
                    boolean all = says.contains(f.facts.words().gun(gun))
                            && (shown.look() == null || says.contains(f.facts.words().look(shown.look())));
                    if (f.facts.takes(gun) && shown.steps().stream().anyMatch(Explained.Step::idle)) {
                        idle[0]++;
                        assertFalse(n.tip().isEmpty(), number + " " + size[0] + " " + says);
                    } else if (!all) {
                        cut[0]++;
                        assertFalse(n.tip().isEmpty(), number + " " + size[0] + " " + says);
                    } else if (n.tip().isEmpty()) {
                        silent[0]++;
                        assertTrue(shown.look() == null || shown.decided() == null || says.contains(" · "), says);
                    } else {
                        // by which setting: left out where there is no room
                        assertFalse(says.contains(" · "), number + " " + size[0] + " " + says);
                    }
                }
            }
        }
        assertTrue(silent[0] > 20 && idle[0] > 0 && cut[0] > 0, silent[0] + " " + idle[0] + " " + cut[0]);
    }

    /** The texts in a row. */
    private static List<String> row(Fixture f, Node n) {
        return f.scene().moving().stream().filter(o -> o instanceof Op.Text && o.top() >= n.y() && o.bottom() <= n.bottom() + 1)
                .map(o -> ((Op.Text) o).text()).toList();
    }
}
