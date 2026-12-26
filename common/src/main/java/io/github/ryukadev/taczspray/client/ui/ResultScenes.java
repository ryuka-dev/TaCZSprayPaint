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
    public static final String GO_ON = "result:go_on";
    static final String PULL = "pull:";
    static final String TEXT = "result:text";
    /** The reveal's reel, above what is laid out here. */
    public static final int REEL = 72;
    private static final int BASE = 340;
    private static final int BUTTON = 148;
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
     * @param gun the gun it is shown on ({@link Facts#firstGun(String, String)}); null when there is none it goes on
     */
    public static Scene reveal(Facts facts, Wrap wrap, Got got, @Nullable String gun) {
        Pen pen = new Pen(facts, wrap);
        int middle = Math.floorDiv(pen.width, 2);
        int top = reelTop(pen.height) + 90;
        String placed = placed(pen, got);
        int more = placed == null ? 0 : 10;
        float wide = Math.min(pen.width - 8, BASE);
        pen.fill(middle - wide / 2, top, middle + wide / 2, top + 80 + more, 0xB0000000);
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
        if (placed != null) {
            pen.centred(pen.wrap.fit(placed, (int) wide - 8), middle, y + 12, Tone.SUB);
        }
        pen.node(TEXT, Node.Group.BOX, Node.Role.LINE, middle - wide / 2, top, wide, 45 + more)
                .says(name, grade.text(), said, placed == null ? "" : placed).add(Act.READ);
        buttons(pen, got, gun, middle, top + 49 + more, pen.say(Texts.GO_ON));
        return pen.scene();
    }

    /**
     * Ten at once.
     *
     * @param picked which one is on the gun below
     * @param gun    the gun that one is shown on; null when there is none it goes on
     */
    public static Scene ten(Facts facts, Wrap wrap, List<Got> got, int picked, @Nullable String gun) {
        return ten(facts, wrap, got, got.size(), picked, gun);
    }

    /**
     * The ten as they turn over one after another, where they then stay: only the first {@code turned} are seen, and
     * nothing says what the others are, how many of them are new or what they gave back. Nothing in it can be pressed.
     */
    public static Scene turning(Facts facts, Wrap wrap, List<Got> got, int turned) {
        return ten(facts, wrap, got, Math.min(turned, got.size() - 1), 0, null);
    }

    private static Scene ten(Facts facts, Wrap wrap, List<Got> got, int turned, int picked, @Nullable String gun) {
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
        if (gun != null) {
            pen.right(pen.wrap.fit(pen.words.gun(gun), inside), middle + half - 5, y + 53, Tone.HINT);
        }
        buttons(pen, on, gun, middle, y + 74, pen.say(Texts.DONE));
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
        String placed = placed(pen, got);
        Pen.Making node = pen.node(PULL + i, Node.Group.BOX, Node.Role.CELL, x, y, wide, high)
                .says(name, pen.gradeName(got.grade()), got.fresh() ? pen.say(Texts.NEW) : text(again), placed,
                        pen.say(Texts.TEN_AT, i + 1, of));
        pen.about(got.look()).forEach(node::tip);
        if (!got.fresh()) {
            node.tip(again);
        }
        if (placed != null) {
            node.tip(placed, Tone.SUB);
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

    @Nullable
    private static String placed(Pen pen, Got got) {
        return switch (got.placed()) {
            case NONE -> null;
            case EVERY_GUN -> pen.say(Texts.ON_EVERY_GUN);
            case ITS_GUN -> {
                String gun = pen.facts.boundTo(got.look());
                yield pen.say(Texts.ON_ITS_GUN, gun == null ? "" : pen.words.gun(gun));
            }
        };
    }

    private static void buttons(Pen pen, Got got, @Nullable String gun, int middle, float y, String goOn) {
        if (gun != null) {
            String name = pen.words.gun(gun);
            String whole = pen.say(Texts.PUT_ON, name);
            int room = BUTTON - 8;
            String label = pen.width(whole) <= room ? whole
                    : pen.say(Texts.PUT_ON, pen.wrap.fit(name, room - pen.width(pen.say(Texts.PUT_ON, ""))));
            String why = placed(pen, got);
            if (why == null && Chosen.look(got.look()).equals(Chosen.of(pen.facts.config().guns().get(gun)))) {
                // put on just now, or before: of ten this is all that tells it was done
                why = pen.say(Texts.IN_USE);
                label = pen.wrap.fit(why, room);
            }
            pen.button(label, middle - 152, y, BUTTON, 20, why == null, PUT_ON);
            Pen.Making node = pen.node(PUT_ON, Node.Group.BOX, Node.Role.BUTTON, middle - 152, y, BUTTON, 20).says(whole);
            if (!label.equals(whole)) {
                node.tip(whole, Tone.WHITE);
            }
            node.off(why).add(Act.of(Act.Kind.PUT_ON, got.look()));
        }
        pen.button(goOn, middle + 4, y, BUTTON, 20, true, GO_ON);
        pen.node(GO_ON, Node.Group.BOX, Node.Role.BUTTON, middle + 4, y, BUTTON, 20).says(goOn)
                .add(Act.of(Act.Kind.CLOSE));
        pen.focus(GO_ON);
    }
}
