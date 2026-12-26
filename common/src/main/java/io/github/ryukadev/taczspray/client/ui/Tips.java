package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** The lines the game shows beside the mouse on items in unlock mode, under the item's own name. */
public final class Tips {
    /** As the game writes what an item is: its "gray". */
    private static final int GREY = 0xAAAAAA;

    private Tips() {
    }

    /**
     * On a gun: what it is drawn with, and by which setting.
     *
     * @param painted the look on this very gun; null for none
     * @param ready whether the finish can be drawn yet
     */
    public static List<List<Op.Run>> gun(Facts facts, Wrap wrap, String gun, @Nullable String painted, boolean ready) {
        Pen pen = new Pen(facts, wrap);
        List<List<Op.Run>> out = new ArrayList<>();
        if (painted != null) {
            out.add(look(pen, painted, ready));
            if (ready) {
                body(pen, out, pen.say(Texts.TIP_PAINTED));
            }
            return out;
        }
        if (!facts.takes(gun)) {
            body(pen, out, pen.say(Texts.TIP_NONE));
            return out;
        }
        Explained.Shown shown = new Explained(facts).of(gun);
        if (shown.look() == null || shown.decided() == null) {
            return out;
        }
        out.add(look(pen, shown.look(), ready));
        if (ready) {
            body(pen, out, pen.say(Texts.FOLLOW, pen.layer(shown.decided(), gun)));
        }
        return out;
    }

    private static List<Op.Run> look(Pen pen, String look, boolean ready) {
        int grade = Tone.gradeText(pen.grade(look));
        // as its owner coloured it, which on an item it always was
        return List.of(Pen.run(Words.line(pen.facts.words().look(look)), grade),
                ready ? Pen.run("  " + pen.gradeName(pen.grade(look)), grade)
                        : Pen.run("  " + pen.say(Texts.TIP_WAIT), GREY));
    }

    /** On a can, or on a case of ten. */
    public static List<List<Op.Run>> can(Facts facts, Wrap wrap, boolean ten) {
        Pen pen = new Pen(facts, wrap);
        List<List<Op.Run>> out = new ArrayList<>();
        body(pen, out, pen.say(ten ? Texts.TIP_CASE : Texts.TIP_CAN));
        body(pen, out, pen.say(Texts.TIP_NEW));
        body(pen, out, pen.say(Texts.TIP_AGAIN));
        return out;
    }

    private static void body(Pen pen, List<List<Op.Run>> out, String text) {
        pen.wrap.wrap(text, Pen.TIP).forEach(l -> out.add(List.of(Pen.run(l, GREY))));
    }
}
