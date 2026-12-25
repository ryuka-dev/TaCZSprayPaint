package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;

/** Puts a page together: the dimmed world, the tabs, the gun, the page beside it, a box over it. */
final class Pages {
    /** Over the world behind a page. */
    static final int WORLD = 0xC7000000 | Tone.DIM;

    private Pages() {
    }

    static Scene scene(Facts facts, Wrap wrap, Explained explained, GunIndex index, Ui ui) {
        Pen pen = new Pen(facts, wrap);
        pen.fill(0, 0, pen.width, pen.height, WORLD);
        Header.draw(pen, ui.tab());
        String gun = ui.gun();
        int left = ui.tab() == Tab.DRAW ? DrawPage.width(pen) : LeftColumn.width(pen.width);
        Notes.Said note = ui.tab() == Tab.DRAW || gun == null ? null : new LeftColumn(pen, ui, explained, gun).draw();
        switch (ui.tab()) {
            case LOOKS -> new LooksPage(pen, ui, explained, gun, left).draw(note);
            case GUNS -> new GunsPage(pen, ui, explained, index, left).draw(note);
            case DRAW -> new DrawPage(pen, ui).draw();
        }
        Ui.Box box = ui.box();
        if (box != null) {
            new Dialogs(pen, ui, left).draw(box);
        }
        return pen.scene();
    }

    /** Whether the box still asks something that can be done as it says. */
    static boolean stands(@Nullable Ui.Box box, Facts facts) {
        Rules rules = facts.rules();
        if (box instanceof Ui.Box.Unlock u) {
            return rules != null && !facts.has(u.look()) && rules.price(u.look()) > 0;
        }
        return box == null || rules != null && rules.trades();
    }
}
