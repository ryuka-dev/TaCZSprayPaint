package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookPick.Layer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The gun and its three layers, beside the looks and the guns: the gun as large as the rest leaves room for, what it is
 * and why, what was just done, and a row for each layer. Rows only break into lines, never cut a text; what gives way
 * when the gun gets too little room is said in {@link #draw}.
 */
final class LeftColumn {
    private static final int[][] WIDTHS = {{320, 138}, {427, 164}, {480, 180}, {640, 200}};
    private static final int GAP = 2;
    private static final Layer[] LAYERS = Layer.values();

    /** Something of a row, from its left and top edge. */
    private sealed interface Piece {
    }

    private record Line(List<Op.Run> runs, float x, float y, boolean reason) implements Piece {
    }

    private record Press(String label, float y, boolean on) implements Piece {
    }

    /** The plate that says a layer is the one in use. @param end how far it ends from the right; negative: it begins at x */
    private record Tag(float x, float y, int end) implements Piece {
    }

    /**
     * @param why    why its button cannot be pressed; empty when it can
     * @param speech what the row says
     * @param unsaid what clearing it would leave, or why it is not in use, when there was no room to write it; else
     *               empty
     */
    private record Row(Layer layer, List<Piece> pieces, int height, boolean active, String why, @Nullable Act act,
                       String speech, String unsaid) {
    }

    /** A piece of the text on the stage and how high it is. */
    private sealed interface Block {
        int height();
    }

    private record Sentence(List<String> lines, int colour) implements Block {
        @Override
        public int height() {
            return 10 * lines.size();
        }
    }

    private record Wide(String label, String key, boolean on, String why, Act act) implements Block {
        @Override
        public int height() {
            return 19;
        }
    }

    /**
     * A look's name with its grade, after a plate if any.
     *
     * @param inline whether the name follows the plate on its line
     * @param one    whether the grade follows the name on its line
     */
    private record Name(@Nullable String plate, List<String> name, List<String> grade, int colour, boolean one,
                        boolean inline) implements Block {
        @Override
        public int height() {
            int lines = one ? 1 : (inline ? 1 : 1 + name.size()) + grade.size();
            return 11 * lines + 1;
        }
    }

    private final Pen pen;
    private final Ui ui;
    private final Explained explained;
    private final String gun;
    private final int width;
    private final Explained.Shown shown;
    private final boolean painted;
    private final boolean asked;
    /** What is on the stage: what the gun would show with what is previewed or pointed at, else what it shows. */
    private final Explained.Shown staged;
    /** The look that is, or the one painted on the gun; null for the gun as it is. */
    @Nullable
    private final String look;
    /** The look previewed is not on this gun. */
    private final boolean missing;
    /** A look's cell is pointed at with nothing previewed: the stage shows it, and nothing else changes. */
    private final boolean glanced;

    LeftColumn(Pen pen, Ui ui, Explained explained, String gun) {
        this.pen = pen;
        this.ui = ui;
        this.explained = explained;
        this.gun = gun;
        this.width = width(pen.width);
        this.shown = explained.of(gun);
        this.painted = pen.facts.painted().containsKey(gun);
        this.asked = ui.box() != null;
        Chosen pre = ui.preview();
        Chosen glance = pre == null ? glance(ui.hover()) : null;
        this.glanced = glance != null && (glance == Chosen.PLAIN || pen.facts.table().on(glance.look(), gun));
        Chosen on = pre != null ? pre : glanced ? glance : null;
        this.missing = pre != null && pre.kind() == Chosen.Kind.LOOK && !pen.facts.table().on(pre.look(), gun);
        this.staged = on == null || missing ? shown : explained.with(gun, Layer.GUN, on);
        this.look = pre == null && !glanced && painted ? pen.facts.painted().get(gun) : staged.look();
    }

    /** What cell is pointed at, for the stage to show. */
    @Nullable
    private static Chosen glance(@Nullable String node) {
        if (node == null || !node.startsWith(LooksPage.CELL)) {
            return null;
        }
        String look = node.substring(LooksPage.CELL.length());
        return look.equals(LooksPage.PLAIN) ? Chosen.PLAIN : Chosen.look(look);
    }

    /** Wider in a wider window, by the widths the pictures were drawn at and in between. */
    static int width(int window) {
        int[] below = WIDTHS[0];
        for (int[] at : WIDTHS) {
            if (window <= at[0]) {
                return at == below ? at[1] : below[1]
                        + (int) Math.rint((window - below[0]) * (at[1] - below[1]) / (double) (at[0] - below[0]));
            }
            below = at;
        }
        return below[1];
    }

    static String node(Layer layer) {
        return "layer:" + layer.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** @return what was to be said between the gun and the rows and had no room there; null for nothing */
    @Nullable
    Notes.Said draw() {
        int x = Pen.EDGE;
        int right = x + width;
        int inner = width - 14;
        List<Row> rows = rows(false, true);
        int high = height(rows);
        String swap = ui.tab() == Tab.GUNS && ui.preview() == null ? pen.say(Texts.SWAP) : null;
        int beside = swap == null ? 0 : pen.mini(swap) + 6;
        Notes.Said note = Notes.of(pen, ui, explained, shown, gun);
        Notes.Said elsewhere = null;
        int noteHigh = note == null ? 0 : note.height(note.lines(pen, width));
        // what gives way, one after another, until the gun has enough room: where the look in use is set (the row in
        // use says so too); the line on what is in use; the sentence over the rows; what the rows would change to
        // (it stands on the stage); the note, to the other side; the sentence around what a random pick comes to, and
        // what is lacking (the button says so); why a row does nothing (its button says so)
        List<String> rule = List.of();
        List<Block> blocks = List.of();
        int cap = 0;
        for (int tight = 0; tight < 8; tight++) {
            if (tight == 5 && note != null) {
                elsewhere = note;
                note = null;
            }
            if (tight == 4 || tight == 7) {
                rows = rows(true, tight < 7);
                high = height(rows);
            }
            rule = tight < 3 ? pen.wrap.wrap(pen.say(Texts.RULE), width) : List.of();
            cap = pen.bottom - high - 9 * rule.size() - 2;
            blocks = blocks(inner, beside, tight);
            int free = cap - 3 - (note == null ? 0 : noteHigh + 3) - 5 - high(blocks) - 3 - pen.top - 19;
            if (free >= (tight < 2 ? 36 : tight < 4 ? 26 : 23)) {
                break;
            }
        }
        int end = cap - 3;
        if (note != null) {
            end -= noteHigh;
            Notes.draw(pen, note, x, end, right, Node.Group.LEFT, !asked);
            end -= 3;
        }
        stage(x, right, end, blocks, swap);
        pen.lines(rule, x, cap, painted ? Tone.HINT : Tone.SUB, 9);
        float y = pen.bottom - high;
        for (Row row : rows) {
            row(row, x, right, y);
            y += row.height + GAP;
        }
        if (asked) {
            pen.fill(x, cap - 2, right, pen.bottom, Dialogs.DIMMED);
        }
        return elsewhere;
    }

    // --- the stage

    private void stage(int x, int right, int end, List<Block> blocks, @Nullable String swap) {
        int top = pen.top;
        int inside = x + 7;
        pen.fill(x, top, right, end, look == null ? Tone.STAGE_EDGE : Tone.solid(Tone.grade(pen.grade(look))));
        pen.fill(x + 2, top + 2, right - 2, end - 2, Tone.STAGE);
        float nameEnd = right - 5;
        if (ui.preview() != null && !asked) {
            String leave = pen.say(Texts.LEAVE);
            float at = pen.mini(leave, nameEnd, top + 5, true, "stage:leave");
            pen.node("stage:leave", Node.Group.LEFT, Node.Role.BUTTON, at, top + 5, nameEnd - at, 12).says(leave)
                    .add(Act.of(Act.Kind.LEAVE_PREVIEW));
            nameEnd = at - 4;
        }
        String name = pen.words.gun(gun);
        String fits = pen.wrap.fit(name, (int) nameEnd - inside);
        pen.text(fits, inside, top + 7, Tone.SUB);
        Pen.Making head = pen.node("stage", Node.Group.LEFT, Node.Role.LINE, inside, top + 5, nameEnd - inside, 12)
                .says(name);
        for (Block b : blocks) {
            if (b instanceof Sentence s) {
                head.says(String.join(" ", s.lines));
            } else if (b instanceof Name n) {
                head.says(n.plate == null ? "" : n.plate, String.join(" ", n.name), String.join(" ", n.grade).strip());
            }
        }
        if (!fits.equals(name)) {
            head.tip(name, Tone.WHITE);
        }
        head.add(Act.READ);
        int y = end - 5 - high(blocks);
        if (swap != null) {
            float at = pen.mini(swap, right - 5, end - 17, pen.facts.takes(gun), "stage:swap");
            pen.node("stage:swap", Node.Group.LEFT, Node.Role.BUTTON, at, end - 17, right - 5 - at, 12).says(swap)
                    .off(pen.facts.takes(gun) ? null : pen.say(Texts.NO_LOOKS))
                    .add(Act.of(Act.Kind.TAB, Tab.LOOKS.name()));
        }
        // the gun itself stays away from where there is no room for more than a sliver of it
        if (y - top >= 40) {
            pen.gun(x + 12, top + 19, right - 12, y - 3);
        }
        boolean paint = painted && ui.preview() == null && !glanced;
        pen.stage(new Scene.Stage(gun, paint || look == null ? null : staged.pick(), paint));
        for (Block b : blocks) {
            if (b instanceof Sentence s) {
                pen.lines(s.lines, inside, y, s.colour, 10);
            } else if (b instanceof Wide w) {
                pen.button(w.label, inside, y + 1, width - 14, 16, w.on, w.key);
                pen.node(w.key, Node.Group.LEFT, Node.Role.BUTTON, inside, y + 1, width - 14, 16).says(w.label)
                        .off(w.on ? null : w.why).add(w.act);
            } else if (b instanceof Name n) {
                name(n, inside, y);
            }
            y += b.height();
        }
    }

    private void name(Name n, float x, float y) {
        float at = x;
        if (n.plate != null) {
            at = pen.plate(n.plate, x, y - 1, Tone.GOLD) + 5;
        }
        if (n.inline) {
            at = pen.text(n.name.get(0), at, y + 1, Tone.WHITE);
        } else {
            for (String l : n.name) {
                y += 11;
                at = pen.text(l, x, y + 1, Tone.WHITE);
            }
        }
        if (n.one) {
            if (!n.grade.isEmpty()) {
                pen.text(n.grade.get(0), at + 5, y + 1, n.colour);
            }
        } else {
            pen.lines(n.grade, x, y + 12, n.colour, 11);
        }
    }

    private static int high(List<Block> blocks) {
        return blocks.stream().mapToInt(Block::height).sum();
    }

    /** What stands under the gun. @param beside how much of the last line the button there takes */
    private List<Block> blocks(int room, int beside, int tight) {
        List<Block> out = new ArrayList<>();
        Chosen pre = ui.preview();
        if (pre == null) {
            if (look != null) {
                out.add(name(painted && !glanced ? pen.say(Texts.PAINTED) : null, Chosen.look(look), "", room, beside));
            } else if (!pen.facts.takes(gun)) {
                out.add(new Sentence(pen.wrap.wrap(pen.say(Texts.NO_LOOKS), room), Tone.SUB));
            } else {
                out.add(new Sentence(pen.wrap.wrap(pen.say(Texts.PLAIN), room - beside), Tone.WHITE));
            }
            return out;
        }
        boolean had = pre.kind() != Chosen.Kind.LOOK || pen.facts.has(pre.look());
        if (missing) {
            out.add(new Sentence(pen.wrap.wrap(pen.say(Texts.MISSING, pen.look(pre.look())), room), Tone.WARN));
            out.add(new Wide(pen.say(Texts.OTHER_GUN), "stage:other", true, "", Act.of(Act.Kind.OTHER_GUN, pre.look())));
        } else {
            out.add(name(pen.say(Texts.PREVIEW), pre, had ? "" : pen.say(Texts.NOT_HAD), room, beside));
            if (pre.random()) {
                Explained.Step own = staged.step(Layer.GUN);
                if (own != null && own.skipped() != null) {
                    out.add(new Sentence(pen.wrap.wrap(pen.why(own.skipped(), pre), room), Tone.WARN));
                } else if (look != null) {
                    out.add(new Sentence(pen.wrap.wrap(tight < 6 ? pen.say(Texts.WILL, pen.look(look) + " · "
                            + pen.gradeName(pen.grade(look))) : "→ " + pen.look(look), room), Tone.SUB));
                }
            }
        }
        if (tight < 2) {
            out.add(new Sentence(pen.wrap.wrap(inUse(tight), room), Tone.HINT));
        }
        if (!had && !missing && !asked) {
            wayTo(pre.look(), room, tight < 6, out);
        }
        return out;
    }

    private String inUse(int tight) {
        String now = shown.look();
        Layer by = shown.decided();
        if (now == null || by == null) {
            return pen.say(Texts.IN_USE_PLAIN);
        }
        return tight == 1 ? pen.say(Texts.IN_USE_LOOK, pen.look(now))
                : pen.say(Texts.IN_USE_WHERE, pen.look(now), pen.where(by, gun));
    }

    /** How to have a look that is previewed and not had. */
    private void wayTo(String wanted, int room, boolean said, List<Block> out) {
        Rules rules = pen.facts.rules();
        if (rules == null) {
            return;
        }
        switch (rules.way(wanted)) {
            case PIGMENT -> {
                long price = rules.price(wanted);
                long lacks = price - pen.facts.pigment();
                String name = pen.facts.pigmentName();
                String why = "";
                if (lacks > 0) {
                    why = pen.say(Texts.SHORT_PIGMENT, pen.amount(lacks), name);
                    if (said) {
                        out.add(new Sentence(pen.wrap.wrap(why, room), Tone.SHORT));
                    }
                } else if (ui.asking()) {
                    why = pen.say(Texts.WAITING);
                }
                out.add(new Wide(Amounts.button(pen, room, (n, of) -> pen.say(Texts.PRICE, n, of), price, name),
                        "stage:unlock", why.isEmpty(), why, Act.of(Act.Kind.ASK_LOOK, wanted)));
            }
            case DRAW -> {
                out.add(new Sentence(pen.wrap.wrap(pen.say(Texts.DRAW_ONLY), room), Tone.SUB));
                out.add(new Wide(pen.say(Texts.OPEN_DRAW), "stage:draw", true, "",
                        Act.of(Act.Kind.TAB, Tab.DRAW.name())));
            }
            case CAN -> out.add(new Sentence(pen.wrap.wrap(pen.say(Texts.CAN_ONLY), room), Tone.SUB));
            case NONE -> {
            }
        }
    }

    private Name name(@Nullable String plate, Chosen what, String after, int room, int beside) {
        boolean graded = what.kind() == Chosen.Kind.LOOK;
        String name = pen.choice(what).text();
        String grade = graded ? pen.gradeName(pen.grade(what.look())) : "";
        if (!after.isEmpty()) {
            grade += " · " + after;
        }
        int before = plate == null ? 0 : pen.plate(plate) + 5;
        boolean inline = before + pen.width(name) <= room;
        boolean one = before + pen.width(name) + (grade.isEmpty() ? 0 : 6 + pen.width(grade)) + beside <= room;
        List<String> grades = new ArrayList<>(one ? grade.isEmpty() ? List.of() : List.of(grade)
                : pen.wrap.wrap(grade, room));
        if (!one && !grades.isEmpty() && pen.width(grades.get(grades.size() - 1)) + beside > room) {
            // the button beside the last line gets one to itself
            grades.add("");
        }
        return new Name(plate, inline ? List.of(name) : pen.wrap.wrap(name, room), grades,
                graded ? Tone.gradeText(pen.grade(what.look())) : Tone.SUB, one, inline);
    }

    // --- the rows

    private static int height(List<Row> rows) {
        return rows.stream().mapToInt(Row::height).sum() + (rows.size() - 1) * GAP;
    }

    private List<Row> rows(boolean brief, boolean reasons) {
        List<Row> out = new ArrayList<>();
        for (Layer layer : LAYERS) {
            out.add(row(layer, brief, reasons));
        }
        return out;
    }

    /**
     * How a row is set: its button goes on the first line, else on the second, else on a line of its own, and so does
     * the plate that says it is in use.
     *
     * @param brief   without what the row would change to
     * @param reasons whether why it does nothing is written; else only its button says so
     */
    private Row row(Layer layer, boolean brief, boolean reasons) {
        int inner = width - 14;
        Chosen now = explained.choice(layer, gun);
        Explained.Step step = shown.step(layer);
        boolean active = step != null && step.skipped() == null && !painted;
        Op.Run value = pen.choice(now);
        String heading = pen.layer(layer, gun);
        Chosen pre = ui.preview();
        boolean noType = layer == Layer.TYPE && pen.facts.table().typeOf(gun) == null;
        String button = null;
        Act act = null;
        String why = "";
        String below = null;
        boolean on = true;
        boolean preHad = pre != null && (pre.kind() != Chosen.Kind.LOOK || pen.facts.has(pre.look()));
        if (preHad) {
            button = pen.say(Texts.USE);
            act = new Act(Act.Kind.APPLY, layer.name(), 0);
            String bound = pen.facts.boundTo(pre.look());
            if (noType) {
                on = false;
                why = pen.say(Texts.NO_TYPE);
            } else if (pre == Chosen.PLAIN && layer != Layer.GUN) {
                on = false;
                why = below = pen.say(Texts.PLAIN_ONLY);
            } else if (bound != null && layer != Layer.GUN) {
                on = false;
                why = below = pen.say(Texts.BOUND, pen.words.gun(bound));
            } else if (missing && layer == Layer.GUN) {
                on = false;
                why = pen.say(Texts.MISSING, pen.look(pre.look()));
            }
        } else if (pre == null && now != null) {
            button = pen.say(Texts.CLEAR);
            act = new Act(Act.Kind.CLEAR, layer.name(), 0);
        }
        String clears = null;
        Op.Run after = null;
        if (act != null && act.kind() == Act.Kind.CLEAR) {
            String then = active ? explained.with(gun, layer, null).look() : null;
            after = then != null ? pen.choice(Chosen.look(then))
                    : Pen.run(pen.say(active ? Texts.PLAIN : Texts.UNSET), Tone.SUB);
            clears = pen.say(Texts.AFTER_CLEAR, after.text());
        }
        if (asked) {
            on = false;
        }
        int buttonWide = button == null ? 0 : pen.mini(button);
        String tag = active ? pen.say(Texts.IN_USE) : null;
        int tagWide = tag == null ? 0 : pen.plate(tag);
        Op.Run to = preHad && on && !pre.equals(now) && !brief ? pen.choice(pre) : null;
        boolean hovered = clears != null && node(layer).equals(ui.hover());

        List<Piece> out = new ArrayList<>();
        List<String> names = pen.wrap.wrap(heading, inner);
        boolean first = button != null && names.size() == 1 && pen.width(heading) + 5 + buttonWide <= inner;
        float y = 3;
        for (String l : names) {
            out.add(new Line(List.of(Pen.run(l, active || pre != null ? Tone.WHITE : Tone.SUB)), 0, y + (first ? 2 : 0),
                    false));
            if (first) {
                out.add(new Press(button, y, on));
            }
            y += first ? 13 : 10;
        }
        String unsaid = "";
        if (to != null) {
            y = change(out, y, value, to, tag, tagWide, inner);
            if (!first) {
                out.add(new Press(button, y, on));
                y += 13;
            }
        } else {
            List<String> values = pen.wrap.wrap(value.text(), inner);
            boolean beside = button != null && !first && values.size() == 1
                    && pen.width(value.text()) + 5 + buttonWide + (tagWide > 0 ? tagWide + 5 : 0) <= inner;
            boolean own = button != null && !first && !beside;
            // where the plate and the button would touch on a line of their own, the plate goes to the value, else to
            // the heading, else on another line
            boolean apart = own && tag != null && tagWide + 5 + buttonWide > inner;
            int taken = beside ? buttonWide + 5 : 0;
            boolean tagBeside = tag != null && (!own || apart)
                    && pen.width(values.get(values.size() - 1)) + 5 + taken + tagWide <= inner;
            for (int i = 0; i < values.size(); i++) {
                String l = values.get(i);
                boolean last = i == values.size() - 1;
                float dy = last && beside ? 2 : 0;
                if (last && hovered) {
                    unsaid = cleared(out, l, after, y + dy, inner - taken, tagBeside, tagWide) ? "" : clears;
                } else {
                    out.add(new Line(List.of(Pen.run(l, active ? Tone.WHITE : value.colour())), 0, y + dy, false));
                    if (last && tagBeside) {
                        out.add(new Tag(0, y - 1 + dy, taken));
                    }
                }
                if (last && beside) {
                    out.add(new Press(button, y, on));
                }
                y += last && beside ? 13 : 10;
            }
            boolean tagAbove = apart && !tagBeside && names.size() == 1 && pen.width(heading) + 5 + tagWide <= inner;
            if (tagAbove) {
                out.add(new Tag(0, 2, 0));
            }
            if (own || tag != null && !tagBeside) {
                if (tag != null && !tagBeside && !tagAbove) {
                    out.add(new Tag(0, y, -1));
                    y += apart ? 13 : 0;
                }
                if (own) {
                    out.add(new Press(button, y, on));
                }
                y += 13;
            }
        }
        String idle = step != null && step.idle() && !painted && pre == null && step.skipped() != LookPick.Skip.NO_LOOKS_ON_GUN
                ? pen.why(step.skipped(), now) : null;
        for (String reason : new String[]{idle, below}) {
            if (reason == null || !reasons) {
                continue;
            }
            for (String l : pen.wrap.wrap(reason, inner)) {
                out.add(new Line(List.of(Pen.run(l, Tone.WARN)), 0, y, true));
                y += 9;
            }
            y += 1;
        }
        if (idle != null && !reasons) {
            unsaid = unsaid.isEmpty() ? idle : unsaid + " " + idle;
        }
        return new Row(layer, out, (int) y + 1, active, on || asked ? "" : why, act,
                pen.list(preHad ? pen.choice(pre).text() : null, heading, value.text(), tag, idle,
                        clears), unsaid);
    }

    /** What the row says now and what it would say: on one line, or broken before the arrow. */
    private float change(List<Piece> out, float y, Op.Run now, Op.Run to, @Nullable String tag, int tagWide, int inner) {
        int before = pen.width(now.text()) + (tag == null ? 0 : 4 + tagWide);
        List<Op.Run> arrow = List.of(Pen.run("→ ", Tone.SUB), to);
        out.add(new Line(List.of(Pen.run(now.text(), Tone.SUB)), 0, y, false));
        if (tag != null) {
            out.add(new Tag(pen.width(now.text()) + 4, y - 1, -1));
        }
        if (before + 4 + pen.width(arrow) <= inner) {
            out.add(new Line(arrow, before + 4, y, false));
        } else {
            List<String> lines = pen.wrap.wrap("→ " + to.text(), inner);
            for (int i = 0; i < lines.size(); i++) {
                y += i == 0 && tag != null ? 11 : 10;
                String l = lines.get(i);
                out.add(new Line(i == 0 && l.startsWith("→ ")
                        ? List.of(Pen.run("→ ", Tone.SUB), Pen.run(l.substring(2), to.colour()))
                        : List.of(Pen.run(l, to.colour())), 0, y, false));
            }
        }
        return y + 10;
    }

    /**
     * What clearing the row would leave, in place of what it says: neither the row's height nor its button may change
     * under the mouse. @return whether there was room for it
     */
    private boolean cleared(List<Piece> out, String line, Op.Run after, float y, int room, boolean tagBeside,
                            int tagWide) {
        List<Op.Run> arrow = List.of(Pen.run("→ ", Tone.SUB), after);
        int wide = pen.width(arrow);
        int withTag = tagBeside ? pen.width(line) + 4 + tagWide + 4 : room;
        if (withTag + wide <= room) {
            out.add(new Line(List.of(Pen.run(line, Tone.SUB)), 0, y, false));
            out.add(new Tag(pen.width(line) + 4, y - 1, -1));
            out.add(new Line(arrow, withTag, y, false));
        } else if (pen.width(line) + 4 + wide <= room) {
            out.add(new Line(List.of(Pen.run(line, Tone.SUB)), 0, y, false));
            out.add(new Line(arrow, pen.width(line) + 4, y, false));
        } else if (wide <= room) {
            out.add(new Line(arrow, 0, y, false));
        } else {
            out.add(new Line(List.of(Pen.run(line, Tone.SUB)), 0, y, false));
            return false;
        }
        return true;
    }

    private void row(Row row, float x, float right, float y) {
        pen.fill(x, y, right, y + row.height, row.active ? Tone.ROW_ON : Tone.ROW);
        int plate = shown.look() == null ? Tone.PLAIN_PLATE : Tone.gradeText(pen.grade(shown.look()));
        if (row.active) {
            int c = shown.look() == null ? Tone.PLAIN_BAR : Tone.grade(pen.grade(shown.look()));
            pen.fill(x, y, right, y + row.height, 0x38000000 | c);
            pen.fill(x, y, x + 4, y + row.height, Tone.solid(c));
        }
        Pen.Making node = null;
        for (Piece p : row.pieces) {
            if (p instanceof Line w) {
                List<Op.Run> runs = w.runs;
                if (painted && !w.reason) {
                    runs = runs.stream().map(r -> Pen.run(r.text(), Tone.HINT)).toList();
                }
                pen.text(runs, x + 9 + w.x, y + w.y);
            } else if (p instanceof Press b) {
                float at = pen.mini(b.label, right - 5, y + b.y, b.on, node(row.layer));
                node = pen.node(node(row.layer), Node.Group.LEFT, Node.Role.BUTTON, at, y + b.y, right - 5 - at, 12)
                        .says(b.label, row.speech);
            } else if (p instanceof Tag t) {
                String tag = pen.say(Texts.IN_USE);
                pen.plate(tag, t.end < 0 ? x + 9 + t.x : right - 5 - pen.plate(tag) - t.end, y + t.y, plate);
            }
        }
        if (node == null) {
            pen.node(node(row.layer), Node.Group.LEFT, Node.Role.LINE, x, y, right - x, row.height).says(row.speech)
                    .add(Act.READ);
            return;
        }
        if (!row.unsaid.isEmpty()) {
            node.tip(row.unsaid, Tone.SUB);
        }
        node.off(row.why.isEmpty() ? null : row.why).add(row.act);
    }
}
