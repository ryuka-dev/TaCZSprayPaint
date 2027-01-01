package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * What draws and cans gave: under the reel once it has stopped, or ten at once. Whatever else such a screen draws (the
 * reel, the gun turning on its stage) is the loader's.
 */
public final class ResultScenes {
    public static final String PUT_ON = "result:put_on";
    /** Its button takes back what it did once it is pressed. */
    public static final String PUT_ON_ALL = "result:put_on_all";
    public static final String GO_ON = "result:go_on";
    static final String PULL = "pull:";
    static final String TEXT = "result:text";
    /** The reveal's reel, above what is laid out here. */
    public static final int REEL = 72;
    private static final int BASE = 400;
    /** What lies between two buttons. */
    private static final int BETWEEN = 6;
    /** The least a name is cut to. */
    private static final int NAME = 36;
    /** How wide the place of the gun under ten pulls is, and how narrow a long name may make it. */
    private static final int GUN = 180;
    private static final int LEAST_GUN = 110;

    private ResultScenes() {
    }

    /** Where the reel begins. */
    public static int reelTop(int height) {
        return Math.max(8, Math.floorDiv(height - 176, 2));
    }

    /**
     * What stands under the reel once it has stopped.
     *
     * @param gun       the gun it is shown on ({@link Facts#firstGun(String, String)}); null when there is none it goes on
     * @param takesBack whether the look was put on every gun here, and that can be taken back
     */
    public static Scene reveal(Facts facts, Wrap wrap, Got got, @Nullable String gun, boolean takesBack) {
        Pen pen = new Pen(facts, wrap);
        int middle = Math.floorDiv(pen.width, 2);
        int top = reelTop(pen.height) + 90;
        // its line stays free while there is nothing to say, or the buttons would move as one is pressed
        String its = facts.boundTo(got.look());
        float wide = Math.min(pen.width - 8, BASE);
        OnEvery every = onEvery(pen, got, gun, (int) wide - 8);
        String where = its != null ? pen.say(Texts.BOUND, pen.words.gun(its)) : every != null ? every.line() : null;
        pen.fill(middle - wide / 2, top, middle + wide / 2, top + 90, 0xB0000000);
        String name = pen.look(got.look());
        if (pen.width(name) * 2 <= wide - 8) {
            pen.centred(List.of(Pen.run(name, Tone.WHITE)), middle, top + 7, 2);
        } else {
            pen.centred(pen.wrap.fit(name, (int) wide - 8), middle, top + 11, Tone.WHITE);
        }
        int y = top + 29;
        Op.Run grade = Pen.run(pen.gradeName(got.grade()), Tone.gradeText(got.grade()));
        String said;
        if (got.fresh()) {
            said = pen.say(Texts.NEW);
            int all = pen.width(grade.text()) + 7 + pen.plate(said);
            float x = pen.text(List.of(grade), middle - Math.floorDiv(all, 2), y);
            pen.plate(said, x + 7, y - 2, Tone.GOLD);
        } else {
            List<Op.Run> again = again(pen, got);
            said = text(again);
            List<Op.Run> line = new ArrayList<>(List.of(grade, Pen.run("   ", Tone.SUB)));
            line.addAll(again);
            pen.centred(join(line), middle, y, 1);
        }
        if (where != null) {
            pen.centred(pen.wrap.fit(where, (int) wide - 8), middle, y + 12, Tone.SUB);
        }
        pen.node(TEXT, Node.Group.BOX, Node.Role.LINE, middle - wide / 2, top, wide, 55)
                .says(name, grade.text(), said, where == null ? "" : where).add(Act.READ);
        buttons(pen, got, gun, every, takesBack, middle, top + 59, wide - 8, pen.say(Texts.GO_ON));
        return pen.scene();
    }

    /**
     * Ten at once.
     *
     * @param picked which one is on the gun below
     * @param gun    the gun that one is shown on; null when there is none it goes on
     * @param takesBack whether that one was put on every gun here, and that can be taken back
     */
    public static Scene ten(Facts facts, Wrap wrap, List<Got> got, int picked, @Nullable String gun,
                            boolean takesBack) {
        return ten(facts, wrap, got, got.size(), picked, gun, takesBack);
    }

    /**
     * The ten as they turn over one after another, where they then stay: only the first {@code turned} are seen, and
     * nothing says what the others are, how many of them are new or what they gave back. Nothing in it can be pressed.
     */
    public static Scene turning(Facts facts, Wrap wrap, List<Got> got, int turned) {
        return ten(facts, wrap, got, Math.min(turned, got.size() - 1), 0, null, false);
    }

    private static Scene ten(Facts facts, Wrap wrap, List<Got> got, int turned, int picked, @Nullable String gun,
                             boolean takesBack) {
        boolean all = turned == got.size();
        Pen pen = new Pen(facts, wrap);
        int middle = Math.floorDiv(pen.width, 2);
        int wide = Math.min(72, (pen.width - 40) / 5);
        int gap = 6;
        int high = 34;
        int row = high + 24;
        int across = 5 * wide + 4 * gap;
        float x0 = middle - Math.floorDiv(across, 2);
        int height = 14 + 2 * row + 4 + 74 + 20;
        int top = Math.max(4, Math.floorDiv(pen.height - height, 2));
        pen.fill(0, 0, pen.width, pen.height, Pages.WORLD);
        pen.fill(Math.max(0, x0 - 10), Math.max(0, top - 8), Math.min(pen.width, x0 + across + 10),
                Math.min(pen.height, top + height + 8), 0xA008080A);
        long fresh = got.stream().filter(Got::fresh).count();
        long back = got.stream().mapToLong(Got::pigment).sum();
        String pigment = facts.pigmentName();
        List<Op.Run> sums = new ArrayList<>(List.of(Pen.run(pen.say(Texts.TEN_NEW), Tone.SUB),
                Pen.run(Long.toString(fresh), Tone.GOLD)));
        if (got.stream().noneMatch(Got::can)) {
            sums.add(Pen.run("  " + pen.say(Texts.TEN_BACK, pigment), Tone.SUB));
            sums.add(Pen.run(pen.amount(back), Tone.GOLD));
        }
        pen.text(pen.wrap.fit(pen.say(Texts.TEN), across - pen.width(sums) - 6), x0, top, Tone.WHITE);
        if (all) {
            pen.right(sums, x0 + across, top);
        }
        int y = top + 14;
        for (int i = 0; i < got.size(); i++) {
            float x = x0 + i % 5 * (wide + gap);
            if (i < turned) {
                pull(pen, got.get(i), i, got.size(), all && i == picked, x, y + i / 5 * row, wide, high);
            } else {
                pen.fill(x - 1, y + i / 5 * row - 1, x + wide + 1, y + i / 5 * row + high + 1, Tone.BLACK);
                pen.fill(x, y + i / 5 * row, x + wide, y + i / 5 * row + high, Tone.PLAIN_CELL);
                pen.centred("?", x + wide / 2f, y + i / 5 * row + (high - 8) / 2, Tone.HINT);
            }
        }
        y += 2 * row + 4;
        int half = Math.min(300, pen.width - 24) / 2;
        if (!all) {
            pen.fill(middle - half - 2, y - 2, middle + half + 2, y + 66, Tone.STAGE_EDGE);
            pen.fill(middle - half, y, middle + half, y + 64, Tone.STAGE);
            pen.centred(pen.wrap.fit(pen.say(Texts.TURN_ALL), 2 * half - 12), middle, y + 28, Tone.HINT);
            return pen.scene();
        }
        Got on = got.get(picked);
        pen.fill(middle - half - 2, y - 2, middle + half + 2, y + 66, Tone.solid(Tone.grade(on.grade())));
        pen.fill(middle - half, y, middle + half, y + 64, Tone.STAGE);
        int inside = 2 * half - 12;
        float from = middle - half + 6;
        String name = pen.wrap.fit(pen.look(on.look()), gun == null ? inside : inside - LEAST_GUN);
        String grade = pen.gradeName(on.grade());
        if (gun != null) {
            // in the middle, or beside what is written when that is long
            float x = Math.max(middle - GUN / 2f, from + Math.max(pen.width(name), pen.width(grade)) + 6);
            pen.gun(x, y + 6, Math.min(x + GUN, middle + half - 6), y + 58);
            pen.stage(stage(facts, on, gun));
        }
        pen.text(name, from, y + 6, Tone.WHITE);
        pen.text(grade, from, y + 16, Tone.gradeText(on.grade()));
        int left = inside;
        OnEvery every = onEvery(pen, on, gun, inside);
        if (every != null) {
            pen.text(every.line(), from, y + 53, Tone.SUB);
            left -= pen.width(every.line()) + 6;
        }
        // the button below has its name too
        if (gun != null && left >= NAME) {
            pen.right(pen.wrap.fit(pen.words.gun(gun), left), middle + half - 5, y + 53, Tone.HINT);
        }
        buttons(pen, on, gun, every, takesBack, middle, y + 74, across, pen.say(Texts.DONE));
        return pen.scene();
    }

    /** What is shown on a stage: a gun with what was got. */
    public static Scene.Stage stage(Facts facts, Got got, String gun) {
        return new Scene.Stage(gun, new LookPick.Pick(got.look(), facts.table().id(got.look(), gun), got.grade(),
                facts.table().wearMin(got.look(), gun)), false);
    }

    private static void pull(Pen pen, Got got, int i, int of, boolean picked, float x, float y, int wide, int high) {
        pen.tile(got.look(), got.grade(), x, y, wide, high, got.fresh() ? 1 : 0.5f, picked, 4);
        List<Op> plate = got.fresh() ? pen.plated(pen.say(Texts.NEW), x, y, Tone.GOLD) : List.of();
        pen.add(plate);
        String name = pen.look(got.look());
        pen.text(pen.wrap.fit(name, wide), x, y + high + 3, got.fresh() ? Tone.WHITE : Tone.SUB);
        List<Op.Run> again = got.fresh() ? List.of() : again(pen, got);
        if (!got.fresh()) {
            String nothing = pen.say(Texts.TEN_AGAIN_NOTHING);
            pen.text(got.pigment() > 0 && pen.width(again) <= wide ? again
                    : List.of(Pen.run(pen.wrap.fit(got.pigment() > 0 ? "+" + pen.amount(got.pigment()) : nothing, wide),
                    got.pigment() > 0 ? Tone.GOLD : Tone.HINT)), x, y + high + 12);
        }
        Pen.Making node = pen.node(PULL + i, Node.Group.BOX, Node.Role.CELL, x, y, wide, high)
                .says(name, pen.gradeName(got.grade()), got.fresh() ? pen.say(Texts.NEW) : text(again),
                        pen.say(Texts.TEN_AT, i + 1, of));
        pen.about(got.look()).forEach(node::tip);
        if (!got.fresh()) {
            node.tip(again);
        }
        node.picked(picked).over(plate).add(new Act(Act.Kind.PULL, "", i));
    }

    /** What a look the player had gave, or why it gave nothing. */
    private static List<Op.Run> again(Pen pen, Got got) {
        String pigment = pen.facts.pigmentName();
        if (got.pigment() > 0) {
            return List.of(Pen.run(pen.say(Texts.TEN_AGAIN, pigment), Tone.HINT),
                    Pen.run("+" + pen.amount(got.pigment()), Tone.GOLD));
        }
        return List.of(Pen.run(pen.say(got.can() ? Texts.AGAIN_CAN : got.pity() ? Texts.AGAIN_PITY : Texts.AGAIN_POOL,
                pigment), Tone.SUB));
    }

    private static String text(List<Op.Run> runs) {
        StringBuilder all = new StringBuilder();
        runs.forEach(r -> all.append(r.text()));
        return all.toString();
    }

    /** Runs beside each other of one colour as one. */
    private static List<Op.Run> join(List<Op.Run> runs) {
        List<Op.Run> out = new ArrayList<>();
        for (Op.Run r : runs) {
            Op.Run last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.colour() == r.colour()) {
                out.set(out.size() - 1, Pen.run(last.text() + r.text(), r.colour()));
            } else {
                out.add(r);
            }
        }
        return out;
    }

    /** Whether every gun has the look for its choice. */
    private static boolean onAll(Facts facts, Got got) {
        return Chosen.look(got.look()).equals(Chosen.of(facts.config().fallback()));
    }

    /**
     * What is said of a look that every gun has for its choice.
     *
     * @param line that, or what the gun shown has all the same
     * @param why  why it has that, which is too long for the page; null when it has the look
     */
    private record OnEvery(String line, @Nullable String why) {
    }

    /** @param room for the line. @return null when the look is not on every gun */
    @Nullable
    private static OnEvery onEvery(Pen pen, Got got, @Nullable String gun, int room) {
        if (!onAll(pen.facts, got)) {
            return null;
        }
        Explained explained = new Explained(pen.facts);
        String sprayed = gun == null ? null : pen.facts.painted().get(gun);
        String shows = gun == null ? got.look() : sprayed != null ? sprayed : explained.of(gun).look();
        if (got.look().equals(shows)) {
            return new OnEvery(pen.say(Texts.ON_EVERY_GUN), null);
        }
        String name = shows == null ? pen.say(Texts.PLAIN) : pen.look(shows);
        return new OnEvery(pen.say(Texts.STILL, pen.wrap.fit(name, room - pen.width(pen.say(Texts.STILL, "")))),
                sprayed != null ? pen.say(Texts.NOTE_PAINTED)
                        : Notes.kept(pen, explained, gun, Chosen.look(got.look())));
    }

    /** Put on one gun, put on all of them, and on. Where a button has nothing to do it stays, so that none moves. */
    private static void buttons(Pen pen, Got got, @Nullable String gun, @Nullable OnEvery every, boolean takesBack,
                                int middle, float y, float room, String goOn) {
        int wide = (int) (room - 2 * BETWEEN) / 3;
        float x = middle - (3 * wide + 2 * BETWEEN) / 2f;
        int inside = wide - 8;
        if (gun != null) {
            String name = pen.words.gun(gun);
            String whole = pen.say(Texts.PUT_ON, name);
            int left = inside - pen.width(pen.say(Texts.PUT_ON, ""));
            String label = pen.width(whole) <= inside ? whole
                    : left >= NAME ? pen.say(Texts.PUT_ON, pen.wrap.fit(name, left)) : pen.wrap.fit(name, inside);
            String why = null;
            if (Chosen.look(got.look()).equals(Chosen.of(pen.facts.config().guns().get(gun)))) {
                // put on just now, or before: of ten this is all that tells it was done
                why = pen.say(Texts.IN_USE);
                label = pen.wrap.fit(why, inside);
            }
            button(pen, PUT_ON, label, whole, why, x, y, wide).add(Act.of(Act.Kind.PUT_ON, got.look()));
        }
        String all = pen.say(Texts.PUT_ON_ALL);
        // "all guns" says enough beside the other, and is short in every language
        String label = pen.width(all) <= inside ? all : pen.wrap.fit(pen.say(Texts.layer(LookPick.Layer.DEFAULT)), inside);
        String its = pen.facts.boundTo(got.look());
        String why = its != null ? pen.say(Texts.BOUND, pen.words.gun(its)) : null;
        Act act = Act.of(Act.Kind.PUT_ON_ALL, got.look());
        if (takesBack) {
            all = pen.say(Texts.TAKE_BACK);
            label = pen.wrap.fit(all, inside);
            act = Act.of(Act.Kind.TAKE_BACK, got.look());
        } else if (every != null) {
            why = pen.say(Texts.IN_USE);
            label = pen.wrap.fit(why, inside);
        }
        Pen.Making node = button(pen, PUT_ON_ALL, label, all, why, x + wide + BETWEEN, y, wide);
        if (every != null && every.why() != null) {
            node.says(every.why()).tip(every.why(), Tone.WHITE);
        }
        node.add(act);
        x += 2 * (wide + BETWEEN);
        pen.button(goOn, x, y, wide, 20, true, GO_ON);
        pen.node(GO_ON, Node.Group.BOX, Node.Role.BUTTON, x, y, wide, 20).says(goOn).add(Act.of(Act.Kind.CLOSE));
        pen.focus(GO_ON);
    }

    /** @param whole what it says when there is room @param why it cannot be pressed; null when it can */
    private static Pen.Making button(Pen pen, String key, String label, String whole, @Nullable String why, float x,
                                     float y, int wide) {
        pen.button(label, x, y, wide, 20, why == null, key);
        Pen.Making node = pen.node(key, Node.Group.BOX, Node.Role.BUTTON, x, y, wide, 20).says(whole);
        if (!label.equals(whole)) {
            node.tip(whole, Tone.WHITE);
        }
        return node.off(why);
    }
}
