package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockOutcome;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WordsTest {
    private static final String KEY = "pack.type.pistol.name";

    /** A language whose file has a name blank, or not at all, does not leave a tab or a heading without one. */
    @Test
    void aNameNobodyGaveIsAnotherOne() {
        assertEquals("Pistole", Words.or("Pistole", KEY, () -> {
            throw new AssertionError("not asked for");
        }, "pistol"));
        assertEquals("Pistol", Words.or("", KEY, () -> "Pistol", "pistol"));
        assertEquals("Pistol", Words.or(" ", KEY, () -> "Pistol", "pistol"));
        assertEquals("Pistol", Words.or(KEY, KEY, () -> "Pistol", "pistol"));
        assertEquals("pistol", Words.or(KEY, KEY, () -> null, "pistol"));
        assertEquals("pistol", Words.or("", KEY, () -> "", "pistol"));
    }

    /**
     * A name its owner coloured: on an item and in the chat it stays as it was written, on one line; in the screens it is
     * plain, wherever it stands.
     */
    @Test
    void aColouredNameIsPlainInTheScreensOnly() {
        String written = "\u00A76Golden\n\u00A7lSun\u202E";
        Fixture f = Fixture.read("01");
        String look = f.facts.view().unlocked().get(0);
        Fixture coloured = f.as(new Coloured(f.facts.words(), written), 480, 270);
        assertEquals("\u00A76Golden \u00A7lSun\u202E", Words.line(written));
        assertEquals("\u00A76Golden \u00A7lSun\u202E",
                Tips.gun(coloured.facts, coloured.wrap, "tacz:ak47", look, true).get(0).get(0).text());
        assertEquals("Golden Sun", Words.plain(written));

        List<Scene> scenes = new ArrayList<>();
        for (Tab tab : Tab.values()) {
            scenes.add(Pages.scene(coloured.facts, coloured.wrap, new Explained(coloured.facts),
                    GunIndex.of(null, coloured.facts), new Ui(tab, "tacz:ak47", Chosen.look(look), null, null, null,
                            "plain", "", false, false)));
        }
        scenes.add(ResultScenes.reveal(coloured.facts, coloured.wrap,
                new Got(look, 5, true, false, Got.Placed.NONE, 0, false), "tacz:ak47"));
        for (Scene s : scenes) {
            StringBuilder all = new StringBuilder();
            for (List<Op> of : List.of(s.under(), s.moving(), s.over())) {
                of.stream().filter(Op.Text.class::isInstance).forEach(o -> all.append(((Op.Text) o).text()).append('|'));
            }
            s.nodes().forEach(n -> {
                all.append(n.speech()).append('|');
                n.tip().forEach(l -> l.forEach(r -> all.append(r.text()).append('|')));
            });
            assertTrue(all.indexOf("Golden") >= 0, all.toString());
            assertTrue(all.chars().noneMatch(c -> c == '\u00A7' || c == '\u202E' || c == '\n'), all.toString());
        }
    }

    /** A name that is nothing but codes would leave its place empty: there its id is shown. */
    @Test
    void aNameOfCodesOnlyIsTheId() {
        assertEquals("gold", Words.plain("\u00A76\u00A7l", "gold"));
        assertEquals("gold", Words.plain(" \u202E", "gold"));
        assertEquals("Sun", Words.plain("\u00A76Sun", "gold"));
        Fixture f = Fixture.read("01");
        Words clean = Words.clean(new Coloured(f.facts.words(), "\u00A76"));
        assertEquals("gold", clean.look("gold"));
        assertEquals("tacz:ak47", clean.gun("tacz:ak47"));
        assertEquals("rifle", clean.type("rifle"));
        assertEquals("series.metal", clean.series("series.metal"));
    }

    private record Coloured(Words of, String name) implements Words {
        @Override
        public String modsButton() {
            return of.modsButton();
        }

        @Override
        public String say(String key, Object... args) {
            return of.say(key, args);
        }

        @Override
        public String look(String look) {
            return name;
        }

        @Override
        public String gun(String gun) {
            return name;
        }

        @Override
        public String type(String type) {
            return name;
        }

        @Override
        public String series(String pool) {
            return name;
        }

        @Override
        public String told(String key, List<UnlockOutcome.Arg> args) {
            return of.told(key, args);
        }
    }
}
