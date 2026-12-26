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
        List<Op.Run> money = money(pen);
        int wide = pen.width(money);
        int pad = Math.max(1, Math.min(10, Math.floorDiv(beside(pen) - (pen.narrow ? 0 : wide), 2 * Tab.values().length)));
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

    /** What the tabs' names leave of their line, for what is on either side of each and for the balances there. */
    private static int beside(Pen pen) {
        int room = pen.width - 6 - (pen.narrow ? 0 : 14);
        for (Tab tab : Tab.values()) {
            room -= pen.width(pen.say(tab.text));
        }
        return room;
    }

    /** The two balances: where they do not fit the amounts are written shorter, and then the names, which are the owner's. */
    private static List<Op.Run> money(Pen pen) {
        String credits = pen.facts.creditsName();
        String pigment = pen.facts.pigmentName();
        List<Op.Run> full = money(credits, pen.amount(pen.facts.credits()), pigment, pen.amount(pen.facts.pigment()));
        int room = pen.narrow ? pen.width - 2 * Pen.EDGE : beside(pen) - 2 * Tab.values().length * LEAST_PAD;
        if (pen.width(full) <= room) {
            return full;
        }
        String had = Amounts.held(pen.facts.credits());
        String left = Amounts.held(pen.facts.pigment());
        int names = Math.max(0, Math.min(pen.width(credits) + pen.width(pigment),
                room - pen.width(money("", had, "", left))));
        // half of it for each, and what one does not need for the other
        int first = Math.min(pen.width(credits), Math.max(names / 2, names - pen.width(pigment)));
        return money(pen.wrap.fit(credits, first), had, pen.wrap.fit(pigment, names - first), left);
    }

    private static List<Op.Run> money(String credits, String had, String pigment, String left) {
        return List.of(Pen.run(credits + " ", Tone.SUB), Pen.run(had, Tone.GOLD),
                Pen.run("   " + pigment + " ", Tone.SUB), Pen.run(left, Tone.GOLD));
    }
}
