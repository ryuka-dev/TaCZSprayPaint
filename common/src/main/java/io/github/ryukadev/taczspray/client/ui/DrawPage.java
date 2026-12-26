package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.OddsView;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

/** The pools with their prices, and what a draw from the one picked gives, by the rules the server draws by. */
final class DrawPage {
    static final String POOL = "pool:";
    static final String ONE = "draw:one";
    static final String TEN = "draw:ten";
    static final String TRADE = "draw:trade";
    private static final int NARROW = 118;
    private static final int POOL_HIGH = 27;
    private static final int TILE = 26;
    private static final int TILE_GAP = 3;
    private static final int TIGHTEST = 3;
    /** At least so much between two columns of the table of odds. */
    private static final int APART = 5;
    /** From the table's edge to the grades' names; the least of it leaves a gap to the coloured bar. */
    private static final int INDENT = 9;
    private static final int LEAST_INDENT = 6;
    /** Looks named beside the pointer take lines this wide, and so many in all: more would not fit the window. */
    private static final int NAMES_WIDE = 280;
    private static final int NAMES_HIGH = 20;

    /** A column of the table of odds, in order from the left. */
    private enum Column {
        HAD(Texts.COLUMN_HAD, Tone.SUB), REFUND(Texts.COLUMN_REFUND, Tone.SUB), BASE(Texts.COLUMN_BASE, Tone.WHITE),
        LONG(Texts.COLUMN_LONG, Tone.HINT);

        final String text;
        final int colour;

        Column(String text, int colour) {
            this.text = text;
            this.colour = colour;
        }
    }

    private final Pen pen;
    private final Ui ui;
    private final Set<String> has;
    private final int left;
    private final float x;
    private final float right;
    private final int width;
    /** What a draw gives is higher than the window: it scrolls, beside a bar. */
    private final boolean scrolls;
    /** How much of its air what a draw gives does without, to be seen whole: from 0 to {@link #TIGHTEST}. */
    private final int tight;

    DrawPage(Pen pen, Ui ui) {
        this(pen, ui, pen.facts.unlocked(), false, 0);
    }

    private DrawPage(Pen pen, Ui ui, Set<String> has, boolean scrolls, int tight) {
        this.pen = pen;
        this.ui = ui;
        this.has = has;
        this.scrolls = scrolls;
        this.tight = tight;
        this.left = width(pen);
        this.x = Pen.EDGE + left + 8;
        this.right = pen.width - 6 - (scrolls ? 9 : 0);
        this.width = (int) (right - x);
    }

    static int width(Pen pen) {
        return pen.narrow ? NARROW : LeftColumn.width(pen.width);
    }

    /** The pool drawn from: the one picked, or the first when there is none of that name; null when there is none. */
    @Nullable
    static UnlockPools.Entry picked(@Nullable Rules rules, String key) {
        List<UnlockPools.Entry> open = rules == null ? List.of() : rules.open();
        for (UnlockPools.Entry e : open) {
            if (e.pool().key().equals(key)) {
                return e;
            }
        }
        return open.isEmpty() ? null : open.get(0);
    }

    void draw() {
        Rules rules = pen.facts.rules();
        UnlockPools.Entry pool = picked(rules, ui.pool());
        if (rules != null) {
            pools(rules.open(), pool, buttons(rules, pool));
            draw(rules, pool);
        }
        pen.fill(x - 4, Pen.HEADER + 1, pen.width, pen.height - (pen.narrow ? 14 : 0), Tone.AREA);
        float y = told(pen.top);
        if (pool == null) {
            String none = pen.say(rules == null ? Texts.NO_RULES : Texts.NOTHING_TO_DRAW);
            List<String> lines = pen.wrap.wrap(none, width);
            pen.lines(lines, x, y, Tone.SUB, 10);
            pen.node("draw:none", Node.Group.RIGHT, Node.Role.LINE, x, y, width, 10 * lines.size()).says(none)
                    .add(Act.READ);
            return;
        }
        OddsView view = OddsView.of(pool.pool(), rules.rules(), pool.prices().price(), pool.prices().tenPrice(),
                pool.refunds(), pen.facts.pity(pool.pool().key()), has::contains);
        for (int tight = 0; tight <= TIGHTEST; tight++) {
            // the last line's letters end two above the next one
            DrawPage tried = new DrawPage(new Pen(pen.facts, pen.wrap), ui, has, false, tight);
            if (tried.odds(view, pool, y) - 2 <= pen.bottom) {
                new DrawPage(pen, ui, has, false, tight).odds(view, pool, y);
                return;
            }
        }
        pen.beginMoving();
        DrawPage in = new DrawPage(pen, ui, has, true, TIGHTEST);
        float end = in.odds(view, pool, y);
        pen.scrolls(new Scene.Scroll(new Op.Clip(x - 2, y - 2, in.right + 2, pen.bottom), y, (int) Math.ceil(end - y),
                right - 6));
    }

    /** What came of a request, over the rest. @return below it */
    private float told(float y) {
        String told = Notes.told(pen, ui);
        if (told == null) {
            return y;
        }
        return Notes.draw(pen, new Notes.Said(told, null), x, y, right, Node.Group.RIGHT, true) + 4;
    }

    // --- the pools

    private void pools(List<UnlockPools.Entry> open, @Nullable UnlockPools.Entry picked, float below) {
        // a price that is wider than its line takes two, in all of them
        int high = POOL_HIGH + (open.stream().anyMatch(e -> price(e).size() > 1) ? 9 : 0);
        int room = Math.max(1, (int) (below - pen.top) / (high + 3));
        int from = 0;
        int to = open.size();
        if (open.size() > room) {
            // the last place is for going on to those there is no room for
            int show = Math.max(1, room - 1);
            from = Math.floorDiv(open.indexOf(picked), show) * show;
            to = Math.min(open.size(), from + show);
        }
        float y = pen.top;
        for (UnlockPools.Entry e : open.subList(from, to)) {
            pool(e, e == picked, y, high);
            y += high + 3;
        }
        if (to - from < open.size() && room > 1) {
            String more = pen.say(Texts.MORE_POOLS, open.size() - (to - from));
            String next = open.get(to % open.size()).pool().key();
            pen.fill(Pen.EDGE, y, Pen.EDGE + left, y + high, Tone.ROW);
            pen.text(pen.wrap.fit(more, left - 14), Pen.EDGE + 7, y + 10, Tone.HINT);
            pen.node("pools:more", Node.Group.LEFT, Node.Role.CELL, Pen.EDGE, y, left, high).says(more)
                    .add(Act.of(Act.Kind.POOL, next));
        }
    }

    /** What a draw from it costs, in as many words as there is room for: in one line, or in two. */
    private List<String> price(UnlockPools.Entry e) {
        int room = left - 36;
        String price = pen.amount(e.prices().price());
        String credits = pen.facts.creditsName();
        String per = pen.say(Texts.PER, credits, price);
        if (pen.width(per) <= room) {
            return List.of(per);
        }
        List<String> lines = pen.wrap.wrap(pen.say(Texts.PRICE_SHORT, price, credits), room);
        return lines.size() <= 2 ? lines : List.of(price, pen.wrap.fit(credits, room));
    }

    private void pool(UnlockPools.Entry e, boolean picked, float y, int high) {
        float x = Pen.EDGE;
        String key = e.pool().key();
        pen.fill(x, y, x + left, y + high, picked ? Tone.ROW_ON : Tone.ROW);
        if (picked) {
            pen.fill(x, y, x + 3, y + high, Tone.solid(Tone.WHITE));
            pen.frame(x - 1, y - 1, x + left + 1, y + high + 1, Tone.solid(Tone.WHITE));
        }
        List<String> four = four(e.pool());
        for (int i = 0; i < four.size(); i++) {
            pen.swatch(four.get(i), x + 7 + i % 2 * 11, y + 3 + i / 2 * 11, 11, 11, 1);
        }
        String name = pen.pool(key);
        String cut = pen.wrap.fit(name, left - 36);
        String per = pen.say(Texts.PER, pen.facts.creditsName(), pen.amount(e.prices().price()));
        pen.text(cut, x + 34, y + 4, Tone.WHITE);
        pen.lines(price(e), x + 34, y + 15, Tone.HINT, 9);
        Pen.Making node = pen.node(POOL + key, Node.Group.LEFT, Node.Role.CELL, x, y, left, high).says(name, per)
                .picked(picked);
        if (!cut.equals(name)) {
            node.tip(name, Tone.WHITE);
        }
        node.tip(per, Tone.SUB).add(Act.of(Act.Kind.POOL, key));
    }

    /** Four of a pool's looks for its picture: one of each grade in turn, the rarest first. */
    static List<String> four(UnlockPool pool) {
        List<String> out = new ArrayList<>();
        for (int turn = 0; out.size() < 4 && turn < pool.size(); turn++) {
            for (int g = Finish.GRADES; g >= 1 && out.size() < 4; g--) {
                List<String> in = pool.looks().getOrDefault(g, List.of());
                if (turn < in.size()) {
                    out.add(in.get(turn));
                }
            }
        }
        return out;
    }

    // --- the buttons

    /** Where the buttons begin. */
    private float buttons(Rules rules, @Nullable UnlockPools.Entry pool) {
        int high = rules.trades() ? 22 : 0;
        if (pool != null) {
            List<String> lacks = lacks(pool);
            high += 42 + (lacks.isEmpty() ? 0 : 2 + 10 * lacks.size());
        }
        return pen.bottom - high;
    }

    /** That there is too little for ten draws, between the buttons; no lines when there is enough. */
    private List<String> lacks(UnlockPools.Entry pool) {
        long lacks = pool.prices().tenPrice() - pen.facts.credits();
        if (lacks <= 0) {
            return List.of();
        }
        String full = pen.say(Texts.SHORT_TEN, pen.facts.creditsName(), pen.amount(lacks));
        String brief = pen.say(Texts.SHORT_TEN, pen.facts.creditsName(), Amounts.brief(lacks));
        return pen.wrap.wrap(pen.width(brief) > left ? full : Amounts.first(pen, left, full, brief), left);
    }

    /** From the bottom up: ten draws, one, and pigment for credits. */
    private void draw(Rules rules, @Nullable UnlockPools.Entry pool) {
        float x = Pen.EDGE;
        float y = pen.bottom;
        String credits = pen.facts.creditsName();
        if (pool != null) {
            long ten = pool.prices().tenPrice();
            long one = pool.prices().price();
            long missing = missing(pool.pool());
            BinaryOperator<String> sayTen = (n, of) -> pen.say(Texts.DRAW_TEN, of, n);
            BinaryOperator<String> sayOne = (n, of) -> pen.say(Texts.DRAW_ONE, of, n);
            // the currency's name on both or on neither: what it is stands by the pool
            boolean named = Amounts.named(pen, left, sayTen, ten, credits)
                    && Amounts.named(pen, left, sayOne, one, credits);
            String name = named ? credits : "";
            String tenLabel = Amounts.button(pen, left, sayTen, ten, name);
            String oneLabel = Amounts.button(pen, left, sayOne, one, name);
            y -= 20;
            drawButton(TEN, tenLabel, y, ten, 10, missing);
            List<String> lacks = lacks(pool);
            if (!lacks.isEmpty()) {
                y -= 2 + 10 * lacks.size();
                pen.lines(lacks, x, y, Tone.SHORT, 10);
            }
            y -= 22;
            drawButton(ONE, oneLabel, y, one, 1, missing);
        }
        if (!rules.trades()) {
            return;
        }
        y -= 22;
        String pigment = pen.facts.pigmentName();
        String full = pen.say(Texts.CONVERT, pigment, credits);
        String label = Amounts.first(pen, left - 8, full, pen.say(Texts.CONVERT_SHORT, pigment));
        boolean cut = pen.width(label) > left - 8;
        if (cut) {
            int room = left - 8 - pen.width(pen.say(Texts.CONVERT_SHORT, ""));
            label = pen.say(Texts.CONVERT_SHORT, pen.wrap.fit(pigment, room));
        }
        boolean on = pen.facts.pigment() > 0 && !ui.asking();
        pen.button(label, x, y, left, 16, on, TRADE);
        Pen.Making node = pen.node(TRADE, Node.Group.LEFT, Node.Role.BUTTON, x, y, left, 16).says(full);
        if (cut) {
            node.tip(full, Tone.WHITE);
        }
        node.off(on ? null : pen.say(ui.asking() ? Texts.WAITING : Texts.NO_PIGMENT, pigment))
                .add(Act.of(Act.Kind.ASK_CREDITS));
    }

    /** How many of the pool's looks the player does not have: without duplicates no more can be drawn. */
    private long missing(UnlockPool pool) {
        return pool.looks().values().stream().flatMap(List::stream).filter(l -> !has.contains(l)).count();
    }

    private void drawButton(String key, String label, float y, long price, int draws, long missing) {
        long lacks = price - pen.facts.credits();
        String credits = pen.facts.creditsName();
        String why = missing < draws && !pen.facts.rules().rules().duplicates() ? pen.say(Texts.NOTHING_LEFT)
                : lacks > 0 ? pen.say(draws == 1 ? Texts.SHORT_ONE : Texts.SHORT_TEN, credits, pen.amount(lacks))
                : ui.asking() ? pen.say(Texts.WAITING) : null;
        pen.button(label, Pen.EDGE, y, left, 20, why == null, key);
        pen.node(key, Node.Group.LEFT, Node.Role.BUTTON, Pen.EDGE, y, left, 20)
                .says(pen.say(draws == 1 ? Texts.DRAW_ONE : Texts.DRAW_TEN, credits, pen.amount(price)))
                .spends().off(why).add(new Act(Act.Kind.DRAW, "", draws));
    }

    // --- what a draw gives

    /** @return where it ends */
    private float odds(OddsView view, UnlockPools.Entry entry, float y) {
        UnlockPool pool = entry.pool();
        boolean refunds = pen.facts.rules().refunds(entry);
        int had = pool.size() - view.personal().missing();
        String name = pen.pool(pool.key());
        List<Op.Run> count = null;
        for (String word : List.of(pen.say(Texts.HAD), pen.say(Texts.COLUMN_HAD))) {
            if (count == null || pen.width(name) + 6 + pen.width(count) > width) {
                count = List.of(Pen.run(word + " ", Tone.HINT), Pen.run(had + " / " + pool.size(), Tone.SUB));
            }
        }
        pen.text(pen.wrap.fit(name, width - pen.width(count) - 6), x, y, Tone.WHITE);
        pen.right(count, right, y);
        y += tight >= 3 ? 11 : 13;

        int high = tight >= 2 ? 10 : tight == 1 ? 11 : pen.height >= 260 ? 14 : 12;
        int line = tight >= 2 ? 9 : 10;
        int under = tight >= 3 ? 2 : 5;
        String grade = pen.gradeName(view.pityGrade());
        String pigment = pen.facts.pigmentName();
        int left = view.personal().untilPity();
        List<String> pity = !view.pity() ? List.of() : pen.wrap.wrap(pen.say(Texts.PITY, left, grade), width);
        List<String> next = pen.wrap.wrap(pen.say(Texts.NEXT_NEW, Amounts.percent(view.personal().nextNew(), 1)),
                width);
        List<String> pityNote = !view.pity() || !refunds ? List.of()
                : pen.wrap.wrap(pen.say(Texts.PITY_NOTE, pigment), width);
        Chances chances = chances(view, pool, refunds);
        int tail = chances.head() + Finish.GRADES * high + under + (view.pity() ? 8 : 0)
                + line * (pity.size() + next.size() + pityNote.size());
        y = strip(pool, y, tail);
        y = table(chances, y, high) + under;
        if (view.pity()) {
            y = pen.lines(pity, x, y, Tone.WHITE, line);
            pen.fill(x, y, right, y + 5, Tone.BLACK);
            int done = Math.min(view.pityDraws(), pen.facts.pity(pool.key()));
            pen.fill(x + 1, y + 1, x + 1 + (float) Math.rint((width - 2) * (double) done / view.pityDraws()), y + 4,
                    Tone.solid(Tone.grade(view.pityGrade())));
            y += 8;
        }
        float from = y;
        y = pen.lines(next, x, y, Tone.SUB, line);
        y = pen.lines(pityNote, x, y, Tone.HINT, line);
        pen.node("odds:next", Node.Group.RIGHT, Node.Role.LINE, x, from, width, y - from)
                .says(String.join(" ", pity), String.join(" ", next), String.join(" ", pityNote)).add(Act.READ);
        return y;
    }

    /**
     * The pool's looks, as many rows as there is room for above the rest, and one where there is none: what is said of
     * the chances is of more use than more looks. The last cell says how many are left out.
     */
    private float strip(UnlockPool pool, float y, int tail) {
        int step = TILE + TILE_GAP;
        int across = (width + TILE_GAP) / step;
        int size = pool.size();
        int fit = scrolls ? 1 : Math.max(1, Math.floorDiv(pen.bottom - (int) y - 3 - tail, step));
        int rows = Math.min(fit, Math.min(3, -Math.floorDiv(-size, across)));
        int room = across * rows;
        // the last cell is for the rest
        int show = size > room ? room - 1 : size;
        int off = Math.floorDiv(width - across * TILE - (across - 1) * TILE_GAP, 2);
        Map<Integer, List<String>> rest = new TreeMap<>(Comparator.reverseOrder());
        int i = 0;
        for (int g = Finish.GRADES; g >= 1; g--) {
            List<String> of = pool.looks().getOrDefault(g, List.of());
            int here = Math.min(of.size(), show - i);
            for (String look : of.subList(0, here)) {
                look(look, g, x + off + i % across * step, y + i / across * step);
                i++;
            }
            if (here < of.size()) {
                rest.put(g, of.subList(here, of.size()));
            }
        }
        if (show < size) {
            more(rest, size - show, x + off + i % across * step, y + i / across * step);
        }
        return y + rows * step + 3;
    }

    private void look(String look, int grade, float x, float y) {
        boolean had = has.contains(look);
        pen.tile(look, grade, x, y, TILE, TILE, had ? 1 : Tone.FAINT, false, 3);
        if (!had) {
            pen.icon(Op.Mark.LOCK, x + TILE / 2 - 3, y + (TILE - 3) / 2 - 4, Tone.MARK, true);
        }
        Pen.Making node = pen.node("odds:look:" + look, Node.Group.RIGHT, Node.Role.LINE, x, y, TILE, TILE)
                .says(pen.look(look), pen.gradeName(grade), pen.say(had ? Texts.HAD : Texts.LACKED));
        pen.about(look).forEach(node::tip);
        node.add(Act.READ);
    }

    /** The looks there are no cells for, by grade, the rarest first: named as far as the lines go. */
    private void more(Map<Integer, List<String>> rest, int count, float at, float y) {
        pen.fill(at, y, at + TILE, y + TILE, Tone.EMPTY);
        pen.centred("+" + count, at + TILE / 2f, y + 9, Tone.SUB);
        Pen.Making node = pen.node("odds:more", Node.Group.RIGHT, Node.Role.LINE, at, y, TILE, TILE)
                .says(pen.say(Texts.MORE_LOOKS, count));
        rest.forEach((grade, looks) -> {
            List<String> lines = names(looks, NAMES_HIGH / rest.size());
            node.says(pen.gradeName(grade), String.join(" ", lines));
            lines.forEach(l -> node.tip(List.of(Pen.run(l, Tone.gradeText(grade)))));
        });
        node.add(Act.READ);
    }

    /** These looks by name in so many lines, no name in two of them, and how many more there are. */
    private List<String> names(List<String> looks, int high) {
        String and = pen.say(Texts.AND);
        int size = looks.size();
        List<String> lines = new ArrayList<>();
        String line = "";
        int i = 0;
        for (; i < size; i++) {
            boolean last = lines.size() + 1 == high;
            int room = NAMES_WIDE - (last ? pen.width(" +" + size) : 0);
            String name = pen.look(looks.get(i)) + (i + 1 < size ? and : "");
            if (!line.isEmpty() && pen.width(line + name) > room) {
                if (last) {
                    break;
                }
                lines.add(line.strip());
                line = "";
            }
            line = pen.wrap.fit(line + name, room);
        }
        lines.add(i < size ? line.strip() + " +" + (size - i) : line);
        return lines;
    }

    /**
     * The table of chances as this width has it.
     *
     * @param all   what can be told of a grade, by the pointer where there is no column of it
     * @param use   the columns
     * @param heads their headings, each in one line or two; none when they are above the table instead
     * @param above the headings in the order of the columns, where there is no room over these
     * @param cells by grade, commonest first
     * @param names of the grades, cut where they would run into the first column
     * @param indent where they begin
     * @param first how wide they are with that and what is after them
     */
    private record Chances(List<Column> all, List<Column> use, Map<Column, List<String>> heads, List<String> above,
                           List<Map<Column, String>> cells, List<String> names, int indent, int first) {
        /** How many lines the headings take. */
        int deep() {
            return above.size() + use.stream().mapToInt(c -> heads.get(c).size()).max().orElse(0);
        }

        /** How high they are. */
        int head() {
            return 11 + 9 * (deep() - 1);
        }
    }

    private Chances chances(OddsView view, UnlockPool pool, boolean refunds) {
        List<Column> use = new ArrayList<>(List.of(Column.values()));
        if (!refunds) {
            use.remove(Column.REFUND);
        }
        if (!view.pity()) {
            // the same as the chance of one draw
            use.remove(Column.LONG);
        }
        List<Column> every = List.copyOf(use);
        List<Map<Column, String>> cells = new ArrayList<>();
        int first = 0;
        for (int g = 1; g <= Finish.GRADES; g++) {
            List<String> of = pool.looks().getOrDefault(g, List.of());
            Map<Column, String> c = new EnumMap<>(Column.class);
            c.put(Column.HAD, of.stream().filter(has::contains).count() + " / " + of.size());
            c.put(Column.REFUND, "+" + pen.amount(pen.facts.rules().rules().pigment().get(g - 1)));
            c.put(Column.BASE, Amounts.percent(view.base()[g - 1], 2));
            c.put(Column.LONG, Amounts.percent(view.longRun()[g - 1], 2));
            cells.add(c);
            first = Math.max(first, pen.width(pen.gradeName(g)));
        }
        int names = first;
        first += INDENT + 3;
        Map<Column, List<String>> heads = new EnumMap<>(Column.class);
        for (Column c : use) {
            heads.put(c, List.of(pen.say(c.text, pen.facts.pigmentName())));
        }
        // what a duplicate gives goes first, then what is had; the chances stay, their headings in two lines
        for (Column drop : new Column[]{Column.REFUND, Column.HAD}) {
            if (wide(first, use, heads, cells) > width) {
                use.remove(drop);
            }
        }
        List<String> above = List.of();
        if (wide(first, use, heads, cells) > width) {
            String all = use.stream().map(c -> heads.get(c).get(0)).collect(Collectors.joining(" \u00B7 "));
            heads.replaceAll((c, l) -> halves(l.get(0)));
            // the last column has nothing beside it
            if (wide(first, use, heads, cells) - 9 > width) {
                heads.replaceAll((c, l) -> List.of());
                above = pen.wrap.wrap(all, width);
            }
        }
        // what the columns leave beside them, four after the names and three at the right edge
        int room = width - use.stream().mapToInt(c -> need(c, heads, cells)).sum() - APART * (use.size() - 1) - 7;
        int indent = Math.max(LEAST_INDENT, Math.min(INDENT, room - names));
        List<String> grades = new ArrayList<>();
        for (int g = 1; g <= Finish.GRADES; g++) {
            grades.add(pen.wrap.fit(pen.gradeName(g), room - indent));
        }
        return new Chances(every, use, heads, above, cells, grades, indent, indent + Math.min(names, room - indent) + 3);
    }

    /** A heading as two lines, broken between words where that makes it narrowest; one that is a single word as it is. */
    private List<String> halves(String text) {
        List<String> best = List.of(text);
        int width = pen.width(text);
        for (int at = text.indexOf(' '); at > 0; at = text.indexOf(' ', at + 1)) {
            List<String> halves = List.of(text.substring(0, at), text.substring(at + 1));
            int wide = Math.max(pen.width(halves.get(0)), pen.width(halves.get(1)));
            if (wide < width) {
                best = halves;
                width = wide;
            }
        }
        return best;
    }

    /** What is left of the width beside the columns. */
    private double spare(Chances t) {
        return width - t.first() - t.use().stream().mapToInt(c -> need(c, t.heads(), t.cells())).sum();
    }

    private float table(Chances t, float y, int high) {
        List<Column> use = t.use();
        Map<Column, List<String>> heads = t.heads();
        double spare = spare(t);
        double at = x + t.first();
        Map<Column, Float> ends = new HashMap<>();
        int deep = t.deep();
        for (Column c : use) {
            at += spare / use.size() + need(c, heads, t.cells());
            ends.put(c, (float) Math.rint(at));
        }
        ends.put(use.get(use.size() - 1), right - 3);
        for (int i = use.size() - 2; i >= 0; i--) {
            Column next = use.get(i + 1);
            ends.merge(use.get(i), ends.get(next) - need(next, heads, t.cells()) - APART, Math::min);
        }
        for (Column c : use) {
            List<String> head = heads.get(c);
            for (int i = 0; i < head.size(); i++) {
                pen.right(head.get(i), ends.get(c), y + 9 * (i + deep - head.size()), Tone.HINT);
            }
        }
        for (int i = 0; i < t.above().size(); i++) {
            String line = t.above().get(i);
            pen.text(line, Math.max(x, right - 3 - pen.width(line)), y + 9 * i, Tone.HINT);
        }
        y += t.head();
        for (int g = Finish.GRADES; g >= 1; g--) {
            if (g % 2 == 1) {
                pen.fill(x, y, right, y + high, Tone.STRIPE);
            }
            pen.fill(x, y, x + 4, y + high, Tone.solid(Tone.grade(g)));
            float text = y + (high - 8) / 2;
            String name = pen.gradeName(g);
            pen.text(t.names().get(g - 1), x + t.indent(), text, Tone.gradeText(g));
            Pen.Making node = pen.node("odds:" + g, Node.Group.RIGHT, Node.Role.LINE, x, y, width, high).says(name);
            if (!t.names().get(g - 1).equals(name)) {
                node.tip(name, Tone.gradeText(g));
            }
            for (Column c : t.all()) {
                String cell = t.cells().get(g - 1).get(c);
                if (use.contains(c)) {
                    pen.right(cell, ends.get(c), text, c.colour);
                }
                String said = pen.say(c.text, pen.facts.pigmentName()) + " " + cell;
                node.says(said).tip(said, c.colour);
            }
            node.add(Act.READ);
            y += high;
        }
        return y;
    }

    private int wide(int first, List<Column> use, Map<Column, List<String>> heads, List<Map<Column, String>> cells) {
        return first + use.stream().mapToInt(c -> need(c, heads, cells) + 9).sum();
    }

    private int need(Column c, Map<Column, List<String>> heads, List<Map<Column, String>> cells) {
        int most = 0;
        for (String h : heads.get(c)) {
            most = Math.max(most, pen.width(h));
        }
        for (Map<Column, String> row : cells) {
            most = Math.max(most, pen.width(row.get(c)));
        }
        return most;
    }
}
