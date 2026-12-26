package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick.Layer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Every gun with what it shows and why, those carried first. */
final class GunsPage {
    static final String CARRIED = "carried:";
    static final String GUN = "gun:";
    static final String SEARCH = "guns:search";
    private static final int ROW = 22;
    private static final int PICTURE = 40;

    private final Pen pen;
    private final Ui ui;
    private final Explained explained;
    private final GunIndex index;
    private final float x;
    private final float right;
    private final float barX;

    GunsPage(Pen pen, Ui ui, Explained explained, GunIndex index, int left) {
        this.pen = pen;
        this.ui = ui;
        this.explained = explained;
        this.index = index;
        this.x = Pen.EDGE + left + 8;
        this.right = pen.width - 6 - 9;
        this.barX = pen.width - 6 - 6;
    }

    /** @param note what stands over the guns, since there was no room for it beside them; null for nothing */
    void draw(@Nullable Notes.Said note) {
        pen.fill(x - 4, Pen.HEADER + 1, pen.width, pen.height - (pen.narrow ? 14 : 0), Tone.AREA);
        float top = pen.top;
        if (note != null) {
            top = Notes.draw(pen, note, x, top, pen.width - 6, Node.Group.RIGHT, ui.box() == null) + 4;
        }
        float field = pen.width - 6 - x - 2;
        String hint = pen.say(Texts.SEARCH);
        pen.edit(x + 1, top + 1, field, 13, hint);
        pen.node(SEARCH, Node.Group.RIGHT, Node.Role.FIELD, x + 1, top + 1, field, 13).says(hint)
                .add(Act.of(Act.Kind.SEARCH));
        top += 19;
        pen.beginMoving();
        float y = top;
        List<String> carried = found(pen.facts.carried());
        if (!carried.isEmpty() || ui.search().isBlank()) {
            y = section(y, null, carried);
        }
        for (Map.Entry<String, List<String>> e : index.byType().entrySet()) {
            List<String> of = found(e.getValue());
            if (!of.isEmpty()) {
                y = section(y, e.getKey(), of);
            }
        }
        if (y == top) {
            y = pen.lines(pen.wrap.wrap(pen.say(Texts.NOT_FOUND, ui.search().strip()), (int) (right - x)), x, y + 3,
                    Tone.HINT, 10);
        }
        pen.scrolls(new Scene.Scroll(new Op.Clip(x, top, right, pen.bottom), top, (int) (y - top), barX));
    }

    private List<String> found(List<String> of) {
        return of.stream().filter(g -> index.found(g, ui.search())).toList();
    }

    /** @param type null for the guns carried, "" for those without a type */
    private float section(float y, @Nullable String type, List<String> of) {
        pen.fill(x, y, right, y + 13, Tone.ROW_ON);
        if (type == null) {
            pen.text(List.of(Pen.run(pen.say(Texts.CARRIED) + "  ", Tone.WHITE),
                    Pen.run(Integer.toString(of.size()), Tone.HINT)), x + 4, y + 3);
        } else if (type.isEmpty()) {
            pen.text(List.of(Pen.run(pen.say(Texts.OTHER_GUNS) + "  ", Tone.WHITE),
                    Pen.run(Integer.toString(of.size()), Tone.HINT)), x + 4, y + 3);
        } else {
            Op.Run set = pen.choice(explained.choice(Layer.TYPE, of.get(0)));
            String head = pen.layer(Layer.TYPE, of.get(0));
            String count = "  " + of.size();
            // the count goes first when both do not fit, then what is set gets a line of its own
            int room = (int) (right - x) - 16 - pen.width(set.text()) - pen.width(head);
            if (room < 0) {
                pen.fill(x, y + 13, right, y + 23, Tone.ROW_ON);
            }
            String cut = pen.wrap.fit(head, (int) (right - x) - 8 - pen.width(count));
            pen.text(List.of(Pen.run(room < 0 ? cut : head, Tone.WHITE),
                    Pen.run(room >= pen.width(count) || room < 0 ? count : "", Tone.HINT)), x + 4, y + 3);
            if (room < 0) {
                y += 10;
            }
            pen.right(List.of(set), right - 4, y + 3);
        }
        y += 15;
        for (String gun : of) {
            row(gun, y, type == null);
            y += ROW + 1;
        }
        return y + 3;
    }

    private void row(String gun, float y, boolean carried) {
        Explained.Shown shown = explained.of(gun);
        String look = shown.look();
        boolean takes = pen.facts.takes(gun);
        pen.fill(x, y, right, y + ROW, Tone.ROW);
        float at = x + 2;
        pen.fill(at, y + 2, at + PICTURE, y + 20, Tone.BLACK);
        if (look != null) {
            pen.swatch(look, at + 1, y + 3, PICTURE - 2, 16, 0.62f);
            pen.fill(at + 1, y + 17, at + PICTURE - 1, y + 19, Tone.solid(Tone.grade(pen.grade(look))));
        } else {
            pen.fill(at + 1, y + 3, at + PICTURE - 1, y + 19, Tone.PLAIN_CELL);
        }
        pen.silhouette(gun, at + 3, y + 10 - 13 / 2f, PICTURE - 6, 13);
        if (gun.equals(ui.gun()) && (carried || !pen.facts.carried().contains(gun))) {
            pen.frame(x, y, right, y + ROW, Tone.solid(Tone.WHITE));
        }
        List<String> reasons = new ArrayList<>();
        Explained.Step idle = null;
        for (Explained.Step s : shown.steps()) {
            if (s.idle() && takes) {
                idle = idle == null ? s : idle;
                reasons.add(pen.layer(s.layer(), gun) + ": " + pen.why(s.skipped(), s.choice()));
            }
        }
        float end = right - 5;
        if (idle != null) {
            pen.plate("!", right - 11, y + 5, Tone.WARN);
            end = right - 15;
        }
        float from = at + PICTURE + 5;
        int room = (int) (end - from);
        String name = pen.words.gun(gun);
        String cut = pen.wrap.fit(name, room);
        pen.text(cut, from, y + 3, Tone.WHITE);
        Op.Run what = look != null ? Pen.run(pen.look(look), Tone.gradeText(pen.grade(look)))
                : Pen.run(pen.say(takes ? Texts.PLAIN : Texts.NO_LOOKS), Tone.HINT);
        Layer by = shown.decided();
        String follow = look == null || by == null ? "" : pen.say(Texts.FOLLOW, pen.layer(by, gun));
        List<Op.Run> who = follow.isEmpty() ? List.of() : List.of(Pen.run(" · " + follow, Tone.HINT));
        List<Op.Run> why = idle == null ? List.of() : List.of(Pen.run(" · ", Tone.HINT),
                Pen.run(pen.say(Texts.skipShort(idle.skipped()), pen.look(idle.choice().look())), Tone.WARN));
        List<Op.Run> line = line(room, what, who, why);
        List<Op> below = List.of(new Op.Text(line, from, y + 12, 1, true));
        pen.add(below);

        String key = (carried ? CARRIED : GUN) + gun;
        Pen.Making node = pen.node(key, Node.Group.RIGHT, Node.Role.CELL, x, y, right - x, ROW)
                .says(name, what.text(), follow, String.join(" ", reasons)).over(below);
        // only where the row does not say it all: it would lie on the next one
        if (!cut.equals(name) || !reasons.isEmpty() || !line.contains(what) || !line.containsAll(who)) {
            node.tip(name, Tone.WHITE).tip(List.of(what));
            if (!follow.isEmpty()) {
                node.tip(follow, Tone.HINT);
            }
            reasons.forEach(r -> node.tip(r, Tone.WARN));
        }
        node.picked(gun.equals(ui.gun())).add(Act.of(Act.Kind.GUN, gun));
    }

    /** What the gun shows, by which layer and why not by another: as much of it as fits, the look at least. */
    private List<Op.Run> line(int room, Op.Run what, List<Op.Run> who, List<Op.Run> why) {
        List<List<List<Op.Run>>> tries = why.isEmpty() ? List.of(List.of(who), List.of())
                : List.of(List.of(who, why), List.of(why), List.of(who), List.of());
        for (List<List<Op.Run>> more : tries) {
            List<Op.Run> line = new ArrayList<>(List.of(what));
            more.forEach(line::addAll);
            if (pen.width(line) <= room) {
                return line;
            }
        }
        return List.of(Pen.run(pen.wrap.fit(what.text(), room), what.colour()));
    }
}
