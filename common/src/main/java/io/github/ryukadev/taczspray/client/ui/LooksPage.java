package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The looks beside the gun: the two random picks, then what the player has and what they do not. */
final class LooksPage {
    /** Before a look in the key of its cell; {@link #PLAIN} for the gun as it is. */
    static final String CELL = "look:";
    static final String PLAIN = "!";
    static final String STAR = "star:";
    private static final String RANDOM = "random:";
    private static final int CELL_GAP = 5;
    private static final int LEAST_CELL = 72;
    /** Looks with a cell; a server may send tens of thousands, and laying out a page of those stops the game. */
    static final int MOST = 1000;

    private final Pen pen;
    private final Ui ui;
    private final Explained explained;
    /** Null when no gun takes a look: then the looks are only shown. */
    @Nullable
    private final String gun;
    private final float x;
    private final float barX;
    private final int width;
    private final List<String> had;
    private final Set<String> has;
    private final List<String> favorites;

    LooksPage(Pen pen, Ui ui, Explained explained, @Nullable String gun, int left) {
        this.pen = pen;
        this.ui = ui;
        this.explained = explained;
        this.gun = gun;
        this.x = Pen.EDGE + left + 8;
        float right = pen.width - 6;
        this.barX = right - 6;
        this.width = (int) (right - 9 - x);
        this.had = pen.facts.had();
        this.has = new HashSet<>(had);
        this.favorites = pen.facts.favorites();
    }

    /** @param note what stands over the looks, since there was no room for it beside them; null for nothing */
    void draw(@Nullable Notes.Said note) {
        float right = x + width;
        pen.fill(x - 4, Pen.HEADER + 1, pen.width, pen.height - (pen.narrow ? 14 : 0), Tone.AREA);
        float top = pen.top;
        if (note != null) {
            top = Notes.draw(pen, note, x, top, right, Node.Group.RIGHT, ui.box() == null) + 5;
        }
        pen.beginMoving();
        float y = top;
        if (pen.facts.table().looks().isEmpty()) {
            y = notice(y, null, pen.say(Texts.NO_TABLE), null);
        } else {
            y = had.isEmpty() ? nothing(y) : random(y);
            y = cells(y);
        }
        pen.scrolls(new Scene.Scroll(new Op.Clip(x - 2, top - 2, right + 2, pen.bottom), top, (int) (y - top), barX));
    }

    // --- random picks

    private float random(float y) {
        float right = x + width;
        String head = pen.say(Texts.RANDOM_HEAD);
        String reroll = pen.say(Texts.REROLL);
        int wide = pen.mini(reroll);
        if (pen.width(head) + 8 + wide <= width) {
            pen.text(head, x, y + 2, Tone.SUB);
        } else {
            y = pen.lines(pen.wrap.wrap(head, width), x, y + 1, Tone.SUB, 9) + 1;
        }
        boolean any = chosenAtRandom();
        pen.mini(reroll, right, y, any, "looks:reroll");
        pen.node("looks:reroll", Node.Group.RIGHT, Node.Role.BUTTON, right - wide, y, wide, 12).says(reroll, head)
                .off(any ? null : pen.say(Texts.NO_RANDOM)).add(Act.of(Act.Kind.REROLL));
        y += 14;
        if (pen.narrow) {
            y = narrowPicks(y);
        } else {
            y = pick(y, Chosen.FAVORITES, favorites);
            y = pick(y, Chosen.UNLOCKED, had);
        }
        return y + 2;
    }

    private boolean chosenAtRandom() {
        UnlockWire.Config c = pen.facts.config();
        return random(Chosen.of(c.fallback())) || c.guns().values().stream().anyMatch(v -> random(Chosen.of(v)))
                || c.types().values().stream().anyMatch(v -> random(Chosen.of(v)));
    }

    private static boolean random(@Nullable Chosen c) {
        return c != null && c.random();
    }

    private int fits(List<String> of) {
        return gun == null ? 0 : (int) of.stream().filter(l -> pen.facts.table().on(l, gun)).count();
    }

    private float pick(float y, Chosen what, List<String> of) {
        float right = x + width;
        float at = x + 30;
        int room = (int) (right - at - 4);
        String title = pen.say(Texts.random(what.kind()));
        String count = of.isEmpty() ? pen.say(Texts.NO_FAVORITES) : pen.say(Texts.FITS, of.size(), fits(of));
        boolean one = pen.width(title) + 8 + pen.width(count) <= room;
        List<String> below = one ? List.of() : pen.wrap.wrap(count, room);
        int height = Math.max(26, 7 + 10 * (1 + below.size()));
        pen.fill(x, y, right, y + height, Tone.ROW);
        pen.frame(x, y, right, y + height, what.equals(ui.preview()) ? Tone.solid(Tone.WHITE) : Tone.LINE);
        pen.fill(x + 3, y + 2, x + 25, y + 24, Tone.EMPTY);
        List<String> four = what == Chosen.FAVORITES ? of : of.stream().filter(l -> !favorites.contains(l)).toList();
        for (int i = 0; i < Math.min(4, four.size()); i++) {
            pen.swatch(four.get(i), x + 3 + i % 2 * 11, y + 2 + i / 2 * 11, 11, 11, 1);
        }
        float line = one ? y + 9 : y + 4;
        pen.text(title, at, line, of.isEmpty() ? Tone.HINT : Tone.WHITE);
        if (one) {
            pen.right(count, right - 5, line, Tone.HINT);
        } else {
            pen.lines(below, at, line + 10, Tone.HINT, 10);
        }
        node(what, of, x, y, width, height, title, count);
        y += height + 3;
        return what == Chosen.UNLOCKED ? privacy(y) : y;
    }

    /** Both picks beside each other, with short names and only the numbers. */
    private float narrowPicks(float y) {
        Chosen[] picks = {Chosen.FAVORITES, Chosen.UNLOCKED};
        String[] names = new String[2];
        String[] counts = new String[2];
        int[] need = new int[2];
        for (int i = 0; i < 2; i++) {
            List<String> of = i == 0 ? favorites : had;
            names[i] = pen.say(Texts.randomShort(picks[i].kind()));
            counts[i] = of.isEmpty() ? pen.say(Texts.NO_FAVORITES) : fits(of) + " / " + of.size();
            need[i] = Math.max(pen.width(names[i]), pen.width(counts[i])) + 8;
        }
        int spare = Math.floorDiv(width - 3 - need[0] - need[1], 2);
        // too long for that: one under the other
        boolean apart = spare < 0;
        float at = x;
        for (int i = 0; i < 2; i++) {
            List<String> of = i == 0 ? favorites : had;
            float w = apart ? width : i == 0 ? need[0] + spare : x + width - at;
            pen.fill(at, y, at + w, y + 26, Tone.ROW);
            pen.frame(at, y, at + w, y + 26, picks[i].equals(ui.preview()) ? Tone.solid(Tone.WHITE) : Tone.LINE);
            pen.text(names[i], at + 4, y + 4, of.isEmpty() ? Tone.HINT : Tone.WHITE);
            pen.text(counts[i], at + 4, y + 14, Tone.HINT);
            node(picks[i], of, at, y, w, 26, pen.say(Texts.random(picks[i].kind())), counts[i]);
            if (apart) {
                y += i == 0 ? 29 : 0;
            } else {
                at += w + 3;
            }
        }
        return privacy(y + 29);
    }

    private void node(Chosen what, List<String> of, float x, float y, float w, float h, String title, String count) {
        String how = pen.say(Texts.FAVORITES_HOW);
        Pen.Making node = pen.node(RANDOM + what.kind().name().toLowerCase(Locale.ROOT), Node.Group.RIGHT,
                Node.Role.CELL, x, y, w, h).says(title, count, what.equals(ui.preview()) ? pen.say(Texts.PREVIEW) : "");
        if (of.isEmpty()) {
            node.tip(how, Tone.SUB).off(how);
        }
        node.picked(what.equals(ui.preview())).add(Act.of(Act.Kind.PREVIEW, "?" + what.kind().name()));
    }

    /** What others are sent once a random pick from everything is applied: said before it is, and not where nobody is. */
    private float privacy(float y) {
        if (!Chosen.UNLOCKED.equals(ui.preview()) || pen.facts.alone()) {
            return y;
        }
        List<String> lines = pen.wrap.wrap(pen.say(Texts.PRIVACY), width - 14);
        int height = 7 + 10 * lines.size();
        y -= 3;
        bar(y, height);
        pen.lines(lines, x + 9, y + 4, Tone.WHITE, 10);
        pen.node("looks:privacy", Node.Group.RIGHT, Node.Role.LINE, x, y, width, height).says(pen.say(Texts.PRIVACY))
                .add(Act.READ);
        return y + height + 3;
    }

    private void bar(float y, int height) {
        pen.fill(x, y, x + width, y + height, Tone.NOTE);
        pen.fill(x, y, x + 3, y + height, Tone.solid(Tone.GOLD));
    }

    // --- nothing had

    private float nothing(float y) {
        String how = pen.facts.craft() ? Texts.NOTHING_HOW_CRAFT : pen.facts.alone() ? Texts.NOTHING_HOW_ALONE
                : Texts.NOTHING_HOW;
        return notice(y, pen.say(Texts.NOTHING), pen.say(how, pen.facts.creditsName(), pen.facts.pigmentName(),
                        pen.facts.words().modsButton()),
                pen.say(Texts.OPEN_DRAW));
    }

    private float notice(float y, @Nullable String title, String text, @Nullable String button) {
        List<String> lines = pen.wrap.wrap(text, width - 12);
        int height = 18 + 10 * lines.size() + (button == null ? 0 : 18);
        bar(y, height);
        if (title != null) {
            pen.text(title, x + 9, y + 6, Tone.WHITE);
        }
        float below = pen.lines(lines, x + 9, y + (title == null ? 6 : 18), Tone.SUB, 10);
        int beside = button == null ? 0 : pen.mini(button);
        pen.node("looks:nothing", Node.Group.RIGHT, Node.Role.LINE, x, y, width, below - y)
                .says(title, text).add(Act.READ);
        if (button != null) {
            float right = x + width - 5;
            pen.mini(button, right, below + 1, true, "looks:draw");
            pen.node("looks:draw", Node.Group.RIGHT, Node.Role.BUTTON, right - beside, below + 1, beside, 12)
                    .says(button).add(Act.of(Act.Kind.TAB, Tab.DRAW.name()));
        }
        return y + height + 5;
    }

    // --- the cells

    private float cells(float y) {
        int across = Math.max(1, (width + CELL_GAP) / (LEAST_CELL + CELL_GAP));
        int wide = (width - (across - 1) * CELL_GAP) / across;
        int high = pen.height <= 240 ? 28 : pen.height <= 300 ? 32 : 40;
        List<String> have = new ArrayList<>();
        List<String> lack = new ArrayList<>();
        rarestFirst(pen).forEach(l -> (has.contains(l) ? have : lack).add(l));
        // those that can be chosen before those that can only be drawn
        Map<String, Boolean> chosen = new HashMap<>();
        lack.forEach(l -> chosen.put(l, way(l) == Rules.Way.PIGMENT));
        lack.sort(Comparator.comparing(l -> !chosen.get(l)));
        String shown = gun == null || pen.facts.painted().containsKey(gun) ? null : explained.of(gun).look();
        int all = have.size() + lack.size();
        List<String> seen = have.subList(0, Math.min(have.size(), MOST));
        List<String> seenLack = lack.subList(0, Math.min(lack.size(), MOST - seen.size()));
        if (!have.isEmpty()) {
            List<String> of = new ArrayList<>();
            if (gun != null && pen.facts.takes(gun)) {
                of.add(PLAIN);
            }
            of.addAll(seen);
            y = section(y, pen.say(Texts.HAD), have.size() + " / " + all, of, false, across, wide, high, shown);
        }
        if (!lack.isEmpty()) {
            y = section(y, pen.say(Texts.LACKED), Integer.toString(lack.size()), seenLack, true, across, wide, high,
                    shown);
        }
        int more = all - seen.size() - seenLack.size();
        if (more > 0) {
            String text = pen.say(Texts.MORE_LOOKS, more);
            pen.text(pen.wrap.fit(text, width), x, y, Tone.HINT);
            pen.node("looks:more", Node.Group.RIGHT, Node.Role.LINE, x, y, width, 10).says(text).add(Act.READ);
            y += 13;
        }
        return y;
    }

    static List<String> rarestFirst(Pen pen) {
        List<String> all = new ArrayList<>(pen.facts.table().looks().keySet());
        all.sort(Comparator.comparing((String l) -> -pen.grade(l)).thenComparing(Comparator.naturalOrder()));
        return all;
    }

    private Rules.Way way(String look) {
        return pen.facts.rules() == null ? Rules.Way.NONE : pen.facts.rules().way(look);
    }

    private float section(float y, String title, String count, List<String> of, boolean locked, int across, int wide,
                          int high, @Nullable String shown) {
        float end = pen.text(List.of(Pen.run(title + " ", Tone.WHITE), Pen.run(count, Tone.HINT)), x, y);
        pen.fill(end + 5, y + 4, x + width, y + 5, Tone.LINE);
        y += 13;
        for (int row = 0; row < of.size(); row += across) {
            List<String> line = of.subList(row, Math.min(of.size(), row + across));
            List<List<String>> names = new ArrayList<>();
            int deep = 0;
            for (String l : line) {
                List<String> name = pen.wrap.wrap(l.equals(PLAIN) ? pen.say(Texts.PLAIN) : pen.look(l), wide);
                names.add(name);
                deep = Math.max(deep, Math.min(2, name.size()));
            }
            for (int i = 0; i < line.size(); i++) {
                float at = x + i * (wide + CELL_GAP);
                if (line.get(i).equals(PLAIN)) {
                    plain(at, y, wide, high, names.get(i));
                } else {
                    cell(line.get(i), at, y, wide, high, names.get(i), locked, line.get(i).equals(shown));
                }
            }
            y += high + 5 + 9 * deep + (locked ? 11 : 0);
        }
        return y + 3;
    }

    private void plain(float at, float y, int wide, int high, List<String> name) {
        boolean picked = Chosen.PLAIN.equals(ui.preview());
        pen.plainTile(gun, at, y, wide, high, picked);
        Explained.Shown now = explained.of(gun);
        boolean used = !pen.facts.painted().containsKey(gun)
                && Chosen.PLAIN.equals(explained.choice(LookPick.Layer.GUN, gun))
                && now.look() == null;
        List<Op> plate = used ? pen.plated(pen.say(Texts.IN_USE), at, y, Tone.PLAIN_PLATE) : List.of();
        pen.add(plate);
        names(name, at, y + high + 2, wide, Tone.WHITE);
        pen.node(CELL + PLAIN, Node.Group.RIGHT, Node.Role.CELL, at, y, wide, high)
                .says(pen.say(Texts.PLAIN), used ? pen.say(Texts.IN_USE) : "", picked ? pen.say(Texts.PREVIEW) : "")
                .tip(pen.say(Texts.PLAIN), Tone.WHITE).picked(picked).over(plate)
                .add(Act.of(Act.Kind.PREVIEW, PLAIN));
    }

    private float names(List<String> name, float at, float y, int wide, int colour) {
        for (int i = 0; i < Math.min(2, name.size()); i++) {
            pen.text(pen.wrap.fit(name.get(i), wide), at, y, colour);
            y += 9;
        }
        return y;
    }

    private void cell(String look, float at, float y, int wide, int high, List<String> name, boolean locked,
                      boolean used) {
        boolean fits = gun == null || pen.facts.table().on(look, gun);
        boolean picked = Chosen.look(look).equals(ui.preview());
        int grade = pen.grade(look);
        pen.tile(look, grade, at, y, wide, high, locked || !fits ? Tone.FAINT : 1, picked, 4);
        if (locked && fits) {
            pen.icon(Op.Mark.LOCK, at + wide / 2 - 3, y + (high - 4) / 2 - 4, Tone.MARK, true);
        } else if (locked) {
            pen.icon(Op.Mark.LOCK, at + 3, y + 3, Tone.MARK, true);
        }
        if (!fits) {
            pen.fill(at, y + 13, at + wide, y + 24, 0xB0000000);
            pen.centred(pen.wrap.fit(pen.say(Texts.NOT_HERE), wide - 4), at + wide / 2f, y + 15, Tone.SUB);
        }
        boolean favorite = favorites.contains(look);
        // what the line around a cell with the focus would cut
        List<Op> corners = new ArrayList<>();
        Op.Icon star = new Op.Icon(favorite ? Op.Mark.STAR : Op.Mark.STAR_EMPTY, at + wide - 11, y + 1,
                favorite ? Tone.GOLD : Tone.STAR_OFF, false);
        if (!locked) {
            corners.add(new Op.Fill(at + wide - 13, y, at + wide, y + 12, 0xA8000000));
            corners.add(star);
        }
        if (used) {
            corners.addAll(pen.plated(pen.say(Texts.IN_USE), at, y, Tone.gradeText(grade)));
        }
        pen.add(corners);
        float below = names(name, at, y + high + 2, wide, !locked && fits ? Tone.WHITE : Tone.SUB);
        String bound = pen.facts.boundTo(look);
        String only = bound == null ? "" : pen.say(Texts.BOUND, pen.words.gun(bound));
        String price = locked ? price(look, at, below + 1, wide) : "";
        Pen.Making node = pen.node(CELL + look, Node.Group.RIGHT, Node.Role.CELL, at, y, wide, high)
                .says(pen.look(look), pen.gradeName(grade), pen.say(locked ? Texts.LACKED : Texts.HAD), price,
                        used ? pen.say(Texts.IN_USE) : "", picked ? pen.say(Texts.PREVIEW) : "",
                        fits ? "" : pen.say(Texts.NOT_HERE), only);
        pen.about(look).forEach(node::tip);
        if (!only.isEmpty()) {
            node.tip(only, Tone.SUB);
        }
        if (!price.isEmpty()) {
            node.tip(price, Tone.SUB);
        }
        node.picked(picked).over(corners).add(Act.of(Act.Kind.PREVIEW, look));
        if (!locked) {
            boolean full = !favorite && pen.facts.config().favorites().size() >= UnlockRecord.MAX_FAVORITES;
            String does = pen.say(favorite ? Texts.UNSTAR : Texts.STAR);
            pen.node(STAR + look, Node.Group.RIGHT, Node.Role.STAR, at + wide - 13, y, 13, 12)
                    .says(does, pen.look(look)).tip(does, Tone.WHITE).over(List.of(star))
                    .off(full ? pen.say(Texts.NOTE_FAVORITES_FULL, UnlockRecord.MAX_FAVORITES) : null)
                    .add(Act.of(Act.Kind.STAR, look));
        }
    }

    /** Writes how a look can be had under its cell. @return the same in full */
    private String price(String look, float at, float y, int wide) {
        switch (way(look)) {
            case PIGMENT -> {
                long price = pen.facts.rules().price(look);
                String full = pen.say(Texts.PRICE_SHORT, pen.amount(price), pen.facts.pigmentName());
                pen.text(Amounts.first(pen, wide, full, pen.amount(price), Amounts.brief(price)), at, y,
                        price <= pen.facts.pigment() ? Tone.GOLD : Tone.HINT);
                return full;
            }
            case DRAW, CAN -> {
                String only = pen.say(way(look) == Rules.Way.DRAW ? Texts.DRAW_ONLY : Texts.CAN_ONLY);
                pen.text(pen.wrap.fit(only, wide), at, y, Tone.HINT);
                return only;
            }
            case NONE -> {
            }
        }
        return "";
    }
}
