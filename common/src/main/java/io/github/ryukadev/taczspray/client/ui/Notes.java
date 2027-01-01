package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookPick.Layer;

import javax.annotation.Nullable;
import java.util.List;

/**
 * What stands between the gun and its layers: what came of what was just done, when the gun does not show it. Worked
 * out from the choices as they are now, so that it goes once they change.
 */
final class Notes {
    static final String NOTE = "note";
    /** The button that clears the gun's own choice. */
    static final String CLEAR = "note:clear";

    record Said(String text, @Nullable String button) {
        List<String> lines(Pen pen, float width) {
            return pen.wrap.wrap(text, (int) width - 14);
        }

        int height(List<String> lines) {
            return 5 + 10 * lines.size() + (button == null ? 0 : 15);
        }
    }

    private Notes() {
    }

    @Nullable
    static Said of(Pen pen, Ui ui, Explained explained, Explained.Shown shown, String gun) {
        String told = told(pen, ui);
        if (told != null) {
            return new Said(told, null);
        }
        if (ui.note() instanceof Ui.Note.Applied a) {
            Said said = applied(pen, explained, shown, gun, a);
            if (said != null) {
                return said;
            }
        }
        if (ui.note() instanceof Ui.Note.Unlocked u && pen.facts.has(u.look())) {
            return new Said(pen.say(Texts.NOTE_BOUGHT, pen.look(u.look())), null);
        }
        if (pen.facts.painted().containsKey(gun)) {
            return new Said(pen.say(Texts.NOTE_PAINTED), null);
        }
        if (pen.facts.carried().isEmpty()) {
            return new Said(pen.say(Texts.NOTE_NO_GUN), null);
        }
        return null;
    }

    /** @param on whether its button can be pressed @return below it */
    static float draw(Pen pen, Said note, float x, float y, float right, Node.Group group, boolean on) {
        List<String> lines = note.lines(pen, right - x);
        float end = y + note.height(lines);
        pen.fill(x, y, right, end, Tone.NOTE);
        pen.fill(x, y, x + 3, end, Tone.solid(Tone.GOLD));
        float below = pen.lines(lines, x + 9, y + 4, Tone.WHITE, 10);
        pen.node(NOTE, group, Node.Role.LINE, x, y, right - x, note.button == null ? end - y : below - y)
                .says(note.text).add(Act.READ);
        if (note.button != null) {
            float at = pen.mini(note.button, right - 5, below, on, CLEAR);
            pen.node(CLEAR, group, Node.Role.BUTTON, at, below, right - 5 - at, 12)
                    .says(note.button).add(new Act(Act.Kind.CLEAR, Layer.GUN.name(), 0));
        }
        return end;
    }

    /** What came of a request, whatever gun is shown; null for nothing to say. */
    @Nullable
    static String told(Pen pen, Ui ui) {
        if (ui.slow()) {
            return pen.say(Texts.NOTE_LATE);
        }
        return ui.note() instanceof Ui.Note.Told t ? pen.words.told(t.key(), t.args()) : null;
    }

    /** Why the gun does not show what was just put on every gun; null when it does. */
    @Nullable
    static String kept(Pen pen, String gun, Chosen choice) {
        Explained explained = new Explained(pen.facts);
        Said said = applied(pen, explained, explained.of(gun), gun, new Ui.Note.Applied(Layer.DEFAULT, choice));
        return said == null ? null : said.text();
    }

    @Nullable
    private static Said applied(Pen pen, Explained explained, Explained.Shown shown, String gun, Ui.Note.Applied a) {
        if (!a.choice().equals(explained.choice(a.layer(), gun))) {
            return null;
        }
        String where = pen.where(a.layer(), gun);
        Explained.Step step = shown.step(a.layer());
        if (step == null) {
            // a layer asked before it has the gun
            Layer by = shown.decided();
            if (by == null) {
                return null;
            }
            String other = pen.choice(explained.choice(by, gun)).text();
            String applied = pen.choice(a.choice()).text();
            return by == Layer.GUN ? new Said(pen.say(Texts.NOTE_OWN, where, other, applied), pen.say(Texts.NOTE_CLEAR_OWN))
                    : new Said(pen.say(Texts.NOTE_TYPE, pen.where(by, gun), other, applied), null);
        }
        if (step.skipped() == null || step.skipped() == LookPick.Skip.NOT_SET) {
            return null;
        }
        return new Said(switch (a.choice().kind()) {
            case FAVORITES -> pen.say(Texts.NOTE_MISS_FAVORITES, where);
            case UNLOCKED -> pen.say(Texts.NOTE_MISS_UNLOCKED, where);
            case LOOK, PLAIN -> pen.say(Texts.NOTE_MISS, where, pen.look(a.choice().look()));
        }, null);
    }
}
