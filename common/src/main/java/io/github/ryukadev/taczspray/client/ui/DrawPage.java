package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.OddsView;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRules;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private final int left;
    private final float x;
    private final float right;
    private final int width;
    /** What a draw gives is higher than the window: it scrolls, beside a bar. */
    private final boolean scrolls;

    DrawPage(Pen pen, Ui ui) {
        this(pen, ui, false);
    }

    private DrawPage(Pen pen, Ui ui, boolean scrolls) {
        this.pen = pen;
        this.ui = ui;
        this.scrolls = scrolls;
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
        // the last line's letters end two above the next one
        if (new DrawPage(new Pen(pen.facts, pen.wrap), ui).odds(rules.rules(), pool, y) - 2 <= pen.bottom) {
            odds(rules.rules(), pool, y);
            return;
        }
        pen.beginMoving();
        DrawPage in = new DrawPage(pen, ui, true);
        float end = in.odds(rules.rules(), pool, y);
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
        int room = Math.max(1, (int) (below - pen.top) / (POOL_HIGH + 3));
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
            pool(e, e == picked, y);
            y += POOL_HIGH + 3;
        }
        if (to - from < open.size() && room > 1) {
            String more = pen.say(Texts.MORE_POOLS, open.size() - (to - from));
            String next = open.get(to % open.size()).pool().key();
            pen.fill(Pen.EDGE, y, Pen.EDGE + left, y + POOL_HIGH, Tone.ROW);
            pen.text(pen.wrap.fit(more, left - 14), Pen.EDGE + 7, y + 10, Tone.HINT);
            pen.node("pools:more", Node.Group.LEFT, Node.Role.CELL, Pen.EDGE, y, left, POOL_HIGH).says(more)
                    .add(Act.of(Act.Kind.POOL, next));
        }
    }

    private void pool(UnlockPools.Entry e, boolean picked, float y) {
        float x = Pen.EDGE;
        String key = e.pool().key();
        pen.fill(x, y, x + left, y + POOL_HIGH, picked ? Tone.ROW_ON : Tone.ROW);
        if (picked) {
            pen.fill(x, y, x + 3, y + POOL_HIGH, Tone.solid(Tone.WHITE));
            pen.frame(x - 1, y - 1, x + left + 1, y + POOL_HIGH + 1, Tone.solid(Tone.WHITE));
        }
        List<String> four = four(e.pool());
        for (int i = 0; i < four.size(); i++) {
            pen.swatch(four.get(i), x + 7 + i % 2 * 11, y + 3 + i / 2 * 11, 11, 11, 1);
        }
        String name = pen.pool(key);
        String cut = pen.wrap.fit(name, left - 36);
        String price = pen.amount(e.prices().price());
        String credits = pen.facts.creditsName();
        String per = pen.say(Texts.PER, credits, price);
        pen.text(cut, x + 34, y + 4, Tone.WHITE);
        pen.text(Amounts.first(pen, left - 36, per, pen.say(Texts.PRICE_SHORT, price, credits), price), x + 34, y + 15,
                Tone.HINT);
        Pen.Making node = pen.node(POOL + key, Node.Group.LEFT, Node.Role.CELL, x, y, left, POOL_HIGH).says(name, per)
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
                List<String> in = pool.looks().getOrDefault(g, List.of()).stream().sorted().toList();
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
            // the currency's name goes first, from both: what it is stands by the pool
            String tenLabel = pen.say(Texts.DRAW_TEN, credits, pen.amount(ten));
            String oneLabel = pen.say(Texts.DRAW_ONE, credits, pen.amount(one));
            if (pen.width(tenLabel) + 8 > left || pen.width(oneLabel) + 8 > left) {
                tenLabel = bare(Texts.DRAW_TEN, ten);
                oneLabel = bare(Texts.DRAW_ONE, one);
            }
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
        boolean on = pen.facts.pigment() > 0 && !ui.asking();
        pen.button(label, x, y, left, 16, on, TRADE);
        pen.node(TRADE, Node.Group.LEFT, Node.Role.BUTTON, x, y, left, 16).says(full)
                .off(on ? null : pen.say(ui.asking() ? Texts.WAITING : Texts.NO_PIGMENT, pigment))
                .add(Act.of(Act.Kind.ASK_CREDITS));
    }

    /** How many of the pool's looks the player does not have: without duplicates no more can be drawn. */
    private long missing(UnlockPool pool) {
        return pool.looks().values().stream().flatMap(List::stream).filter(l -> !pen.facts.has(l)).count();
    }

    private String bare(String key, long amount) {
        return Amounts.first(pen, left - 8, bare(pen.say(key, "", pen.amount(amount))),
                bare(pen.say(key, "", Amounts.brief(amount))));
    }

    /** Without the spaces that stood around the name left out, which may have been the last word. */
    private static String bare(String label) {
        return label.replace("  ", " ").strip();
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
    private float odds(UnlockRules rules, UnlockPools.Entry entry, float y) {
        UnlockPool pool = entry.pool();
        Rules both = pen.facts.rules();
        OddsView view = OddsView.of(pool, rules, entry.prices().price(), entry.prices().tenPrice(), entry.refunds(),
                pen.facts.pity(pool.key()), pen.facts::has);
        boolean refunds = both.refunds(entry);
        int had = pool.size() - view.personal().missing();
        List<Op.Run> count = List.of(Pen.run(pen.say(Texts.COLUMN_HAD) + " ", Tone.HINT),
                Pen.run(had + " / " + pool.size(), Tone.SUB));
        pen.text(pen.wrap.fit(pen.pool(pool.key()), width - pen.width(count) - 6), x, y, Tone.WHITE);
        pen.right(count, right, y);
        y += 13;

        int high = pen.height >= 260 ? 14 : 12;
        String grade = pen.gradeName(view.pityGrade());
        String pigment = pen.facts.pigmentName();
        int left = view.personal().untilPity();
        List<String> pity = !view.pity() ? List.of() : pen.wrap.wrap(pen.say(Texts.PITY, left, grade), width);
        List<String> next = pen.wrap.wrap(pen.say(Texts.NEXT_NEW, Amounts.percent(view.personal().nextNew(), 1)), width);
        List<String> pityNote = !view.pity() || !refunds ? List.of()
                : pen.wrap.wrap(pen.say(Texts.PITY_NOTE, pigment), width);
        int tail = 11 + Finish.GRADES * high + 5 + (view.pity() ? 8 : 0)
                + 10 * (pity.size() + next.size() + pityNote.size());
        y = strip(pool, y, tail);
        y = table(view, pool, refunds, y, high);
        y += 5;
        if (view.pity()) {
            y = pen.lines(pity, x, y, Tone.WHITE, 10);
            pen.fill(x, y, right, y + 5, Tone.BLACK);
            int done = Math.min(view.pityDraws(), pen.facts.pity(pool.key()));
            pen.fill(x + 1, y + 1, x + 1 + (float) Math.rint((width - 2) * (double) done / view.pityDraws()), y + 4,
                    Tone.solid(Tone.grade(view.pityGrade())));
            y += 8;
        }
        float from = y;
        y = pen.lines(next, x, y, Tone.SUB, 10);
        y = pen.lines(pityNote, x, y, Tone.HINT, 10);
        pen.node("odds:next", Node.Group.RIGHT, Node.Role.LINE, x, from, width, y - from)
                .says(String.join(" ", pity), String.join(" ", next), String.join(" ", pityNote)).add(Act.READ);
        return y;
    }

    /** The pool's looks, as many as there is room for above the rest; the last cell says how many are left out. */
    private float strip(UnlockPool pool, float y, int tail) {
        int step = TILE + TILE_GAP;
        int across = (width + TILE_GAP) / step;
        List<String> looks = new ArrayList<>();
        pool.looks().values().forEach(looks::addAll);
        looks.sort(Comparator.comparing((String l) -> -pool.gradeOf(l)).thenComparing(Comparator.naturalOrder()));
        int rows = Math.min(3, -Math.floorDiv(-looks.size(), across));
        if (!scrolls) {
            rows = Math.min(rows, Math.max(0, Math.floorDiv(pen.bottom - (int) y - 3 - tail, step)));
        }
        int room = across * rows;
        int off = Math.floorDiv(width - across * TILE - (across - 1) * TILE_GAP, 2);
        for (int i = 0; i < Math.min(room, looks.size()); i++) {
            float at = x + off + i % across * step;
            float ty = y + i / across * step;
            if (i == room - 1 && room < looks.size()) {
                more(looks.subList(i, looks.size()), pool, at, ty);
                break;
            }
            String look = looks.get(i);
            boolean has = pen.facts.has(look);
            pen.tile(look, pool.gradeOf(look), at, ty, TILE, TILE, has ? 1 : Tone.FAINT, false, 3);
            if (!has) {
                pen.icon(Op.Mark.LOCK, at + TILE / 2 - 3, ty + (TILE - 3) / 2 - 4, Tone.MARK, true);
            }
            Pen.Making node = pen.node("odds:look:" + look, Node.Group.RIGHT, Node.Role.LINE, at, ty, TILE, TILE)
                    .says(pen.look(look), pen.gradeName(pool.gradeOf(look)), pen.say(has ? Texts.HAD : Texts.LACKED));
            pen.about(look).forEach(node::tip);
            node.add(Act.READ);
        }
        return y + rows * step + 3;
    }

    private void more(List<String> left, UnlockPool pool, float at, float y) {
        pen.fill(at, y, at + TILE, y + TILE, Tone.EMPTY);
        pen.centred("+" + left.size(), at + TILE / 2f, y + 9, Tone.SUB);
        Pen.Making node = pen.node("odds:more", Node.Group.RIGHT, Node.Role.LINE, at, y, TILE, TILE)
                .says(pen.say(Texts.MORE_LOOKS, left.size()));
        for (int g = Finish.GRADES; g >= 1; g--) {
            int grade = g;
            List<String> names = left.stream().filter(l -> pool.gradeOf(l) == grade).map(pen::look).toList();
            if (!names.isEmpty()) {
                String line = String.join(pen.say(Texts.AND), names);
                node.says(pen.gradeName(g), line).tip(line, Tone.gradeText(g));
            }
        }
        node.add(Act.READ);
    }

    private float table(OddsView view, UnlockPool pool, boolean refunds, float y, int high) {
        List<Column> use = new ArrayList<>(List.of(Column.values()));
        if (!refunds) {
            use.remove(Column.REFUND);
        }
        if (!view.pity()) {
            // the same as the chance of one draw
            use.remove(Column.LONG);
        }
        List<Column> all = List.copyOf(use);
        List<Map<Column, String>> cells = new ArrayList<>();
        int first = 0;
        for (int g = 1; g <= Finish.GRADES; g++) {
            List<String> of = pool.looks().getOrDefault(g, List.of());
            Map<Column, String> c = new EnumMap<>(Column.class);
            c.put(Column.HAD, of.stream().filter(pen.facts::has).count() + " / " + of.size());
            c.put(Column.REFUND, "+" + pen.amount(pen.facts.rules().rules().pigment().get(g - 1)));
            c.put(Column.BASE, Amounts.percent(view.base()[g - 1], 2));
            c.put(Column.LONG, Amounts.percent(view.longRun()[g - 1], 2));
            cells.add(c);
            first = Math.max(first, pen.width(pen.gradeName(g)));
        }
        first += 12;
        Map<Column, List<String>> heads = new EnumMap<>(Column.class);
        for (Column c : use) {
            heads.put(c, List.of(pen.say(c.text, pen.facts.pigmentName())));
        }
        // what a duplicate gives goes first, then what is had; the chances stay, their headings broken by words
        for (Column drop : new Column[]{Column.REFUND, Column.HAD}) {
            if (wide(first, use, heads, cells) > width) {
                use.remove(drop);
            }
        }
        if (wide(first, use, heads, cells) > width) {
            heads.replaceAll((c, l) -> List.of(l.get(0).split(" ")));
        }
        if (use.size() > 1 && wide(first, use, heads, cells) - 9 > width) {
            // its line still says it when pointed at
            use.remove(Column.LONG);
        }
        int need = use.stream().mapToInt(c -> need(c, heads, cells)).sum();
        double spare = width - first - need;
        double at = x + first;
        Map<Column, Float> ends = new HashMap<>();
        int deep = 1;
        for (Column c : use) {
            at += spare / use.size() + need(c, heads, cells);
            ends.put(c, (float) Math.rint(at));
            deep = Math.max(deep, heads.get(c).size());
        }
        Column last = use.get(use.size() - 1);
        ends.put(last, right - 3);
        for (Column c : use) {
            List<String> head = heads.get(c);
            for (int i = 0; i < head.size(); i++) {
                pen.right(head.get(i), ends.get(c), y + 9 * (i + deep - head.size()), Tone.HINT);
            }
        }
        y += 11 + 9 * (deep - 1);
        for (int g = Finish.GRADES; g >= 1; g--) {
            if (g % 2 == 1) {
                pen.fill(x, y, right, y + high, Tone.STRIPE);
            }
            pen.fill(x, y, x + 4, y + high, Tone.solid(Tone.grade(g)));
            float text = y + (high - 8) / 2;
            pen.text(pen.gradeName(g), x + 9, text, Tone.gradeText(g));
            Pen.Making node = pen.node("odds:" + g, Node.Group.RIGHT, Node.Role.LINE, x, y, width, high)
                    .says(pen.gradeName(g));
            for (Column c : all) {
                String cell = cells.get(g - 1).get(c);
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
