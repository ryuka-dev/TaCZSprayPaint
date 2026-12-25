package io.github.ryukadev.taczspray.client.ui;

import java.util.List;

/** The tabs and the two balances: at the bottom in a window too narrow for both beside each other. */
final class Header {
    private static final int LEAST_PAD = 3;

    private Header() {
    }

    static void draw(Pen pen, Tab picked) {
        int high = Pen.HEADER;
        pen.fill(0, 0, pen.width, high, Tone.BAR);
        pen.fill(0, high, pen.width, high + 1, Tone.LINE);
        List<Op.Run> money = money(pen, false);
        if (!pen.narrow && tabs(pen, pen.width(money)) < LEAST_PAD) {
            money = money(pen, true);
        }
        int wide = pen.width(money);
        int pad = Math.max(1, Math.min(10, tabs(pen, wide)));
        float x = 6;
        for (Tab tab : Tab.values()) {
            String label = pen.say(tab.text);
            float w = pen.width(label) + 2 * pad;
            boolean on = tab == picked;
            if (on) {
                pen.fill(x, 0, x + w, high, Tone.TAB_ON);
                pen.fill(x, high - 2, x + w, high, Tone.solid(Tone.WHITE));
            }
            pen.text(label, x + pad, 8, on ? Tone.WHITE : Tone.TAB_OFF);
            pen.node(tab.node(), Node.Group.TABS, Node.Role.TAB, x, 0, w, high)
                    .says(label).picked(on).add(Act.of(Act.Kind.TAB, tab.name()));
            x += w;
        }
        float at = Pen.EDGE;
        float y = 8;
        if (pen.narrow) {
            pen.fill(0, pen.height - 13, pen.width, pen.height, Tone.BAR);
            pen.fill(0, pen.height - 14, pen.width, pen.height - 13, Tone.LINE);
            y = pen.height - 10;
        } else {
            at = pen.width - Pen.EDGE - wide;
        }
        pen.text(money, at, y);
        String credits = pen.facts.creditsName() + " " + pen.amount(pen.facts.credits());
        String pigment = pen.facts.pigmentName() + " " + pen.amount(pen.facts.pigment());
        pen.node("balances", Node.Group.TABS, Node.Role.LINE, at, y - 2, Math.min(wide, pen.width - at), 12)
                .says(credits, pigment).tip(credits, Tone.WHITE).tip(pigment, Tone.WHITE).add(Act.READ);
    }

    /** What is left beside each tab's name when the balances take so much. */
    private static int tabs(Pen pen, int money) {
        int room = pen.width - 6 - (pen.narrow ? 0 : money + 14);
        for (Tab tab : Tab.values()) {
            room -= pen.width(pen.say(tab.text));
        }
        return Math.floorDiv(room, 6);
    }

    private static List<Op.Run> money(Pen pen, boolean brief) {
        long credits = pen.facts.credits();
        long pigment = pen.facts.pigment();
        return List.of(Pen.run(pen.facts.creditsName() + " ", Tone.SUB),
                Pen.run(brief ? Amounts.held(credits) : pen.amount(credits), Tone.GOLD),
                Pen.run("   " + pen.facts.pigmentName() + " ", Tone.SUB),
                Pen.run(brief ? Amounts.held(pigment) : pen.amount(pigment), Tone.GOLD));
    }
}
