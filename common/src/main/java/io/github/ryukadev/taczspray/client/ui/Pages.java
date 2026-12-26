package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.Objects;

/** Puts a page together: the dimmed world, the tabs, the gun, the page beside it, a box over it. */
final class Pages {
    /** Over the world behind a page. */
    static final int WORLD = 0xC7000000 | Tone.DIM;

    private Pages() {
    }

    /**
     * The page beside the gun as it was laid out last, and what from. What is pointed at changes only the gun's side,
     * and it changes with every cell the mouse goes over, while the page may have hundreds.
     */
    static final class Beside {
        private Facts facts;
        private Explained explained;
        private Ui ui;
        private Notes.Said note;
        private Pen.Part part;

        private void draw(Pen pen, Explained explained, Ui ui, @Nullable Notes.Said note, Runnable page) {
            Ui here = ui.hover(null);
            if (part != null && facts.same(pen.facts) && this.explained == explained && here.equals(this.ui)
                    && Objects.equals(note, this.note)) {
                pen.put(part);
                return;
            }
            part = pen.part(page);
            facts = pen.facts;
            this.explained = explained;
            this.ui = here;
            this.note = note;
        }
    }

    static Scene scene(Facts facts, Wrap wrap, Explained explained, GunIndex index, Ui ui) {
        return scene(facts, wrap, explained, index, ui, new Beside());
    }

    static Scene scene(Facts facts, Wrap wrap, Explained explained, GunIndex index, Ui ui, Beside beside) {
        Pen pen = new Pen(facts, wrap);
        pen.fill(0, 0, pen.width, pen.height, WORLD);
        Header.draw(pen, ui.tab());
        String gun = ui.gun();
        int left = ui.tab() == Tab.DRAW ? DrawPage.width(pen) : LeftColumn.width(pen.width);
        Notes.Said note = ui.tab() == Tab.DRAW || gun == null ? null : new LeftColumn(pen, ui, explained, gun).draw();
        switch (ui.tab()) {
            case LOOKS -> beside.draw(pen, explained, ui, note, () ->
                    new LooksPage(pen, ui, explained, gun, left).draw(note));
            case GUNS -> beside.draw(pen, explained, ui, note, () ->
                    new GunsPage(pen, ui, explained, index, left).draw(note));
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
