package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WrapTest {
    private final Wrap wrap = new Wrap(Widths.FONT);

    /** Lines and cuts as the approved pictures of the screens were drawn with. */
    @Test
    void theSameLinesAsThePictures() {
        int checked = 0;
        for (JsonElement e : Widths.read("wrap.json").getAsJsonArray("samples")) {
            JsonObject o = e.getAsJsonObject();
            String s = o.get("s").getAsString();
            int w = o.get("w").getAsInt();
            List<String> lines = new ArrayList<>();
            o.getAsJsonArray("lines").forEach(l -> lines.add(l.getAsString()));
            assertEquals(lines, wrap.wrap(s, w), s + " at " + w);
            assertEquals(o.get("cut").getAsString(), wrap.fit(s, w), s + " at " + w);
            checked++;
        }
        assertTrue(checked > 150, checked + " samples");
    }

    @Test
    void koreanBreaksBetweenWords() {
        String s = "외관은 사망 후 부활할 때 다시 선택됩니다";
        for (int w = 60; w < 260; w += 7) {
            List<String> lines = wrap.wrap(s, w);
            assertEquals(s, String.join(" ", lines), "broken inside a word at " + w);
            lines.forEach(l -> assertTrue(Widths.FONT.width(l) <= 260));
        }
        // the particle after a name in brackets stays with it, and so does the bracket
        for (String l : wrap.wrap("「파도」을(를) 이 총에 적용", 70)) {
            assertFalse(l.startsWith("을") || l.startsWith("(") || l.startsWith("」") || l.endsWith("「"), l);
        }
    }

    @Test
    void aKoreanWordWiderThanTheLineIsBrokenWithoutAHyphen() {
        List<String> lines = wrap.wrap("가나다라마바사아자차", 30);
        assertEquals("가나다라마바사아자차", String.join("", lines));
        assertTrue(lines.size() > 1 && lines.stream().allMatch(l -> Widths.FONT.width(l) <= 30), lines.toString());
    }

    /** Thai has no spaces: no hyphen, no line that begins with a vowel or tone mark or ends with a vowel to come first. */
    @Test
    void thaiIsBrokenBetweenLettersThatStandAlone() {
        String s = "ปลดล็อกแล้วเมื่อเกิดใหม่จะเปลี่ยนลายแบบสุ่มโดยอัตโนมัติทำให้ปืนไม่ซ้ำกัน";
        for (int w = 20; w < 200; w += 3) {
            List<String> lines = wrap.wrap(s, w);
            assertEquals(s, String.join("", lines), "at " + w);
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                assertTrue(Widths.FONT.width(l) <= w, l + " at " + w);
                int first = l.codePointAt(0);
                int type = Character.getType(first);
                assertFalse(type == Character.NON_SPACING_MARK || "ะาำๅๆ".indexOf(first) >= 0, l + " at " + w);
                if (i < lines.size() - 1) {
                    assertTrue("เแโใไ".indexOf(l.codePointBefore(l.length())) < 0, l + " at " + w);
                }
            }
        }
    }

    /** A quote or a colon is not left alone at the end of a line or the start of the next, with its space or not. */
    @Test
    void frenchMarksStayWithTheirWords() {
        String s = "Dans l'onglet « Tirage » : la finition « Vagues » est débloquée ! Continuer ?";
        int widest = Math.max(Widths.FONT.width("« Tirage » :"), Widths.FONT.width("débloquée !"));
        for (int w = widest; w < 300; w++) {
            List<String> lines = wrap.wrap(s, w);
            assertEquals(s, String.join(" ", lines), "at " + w);
            for (String l : lines) {
                assertFalse(l.endsWith("«") || ":;!?»".indexOf(l.charAt(0)) >= 0, l + " at " + w);
                assertTrue(Widths.FONT.width(l) <= w, l + " at " + w);
            }
        }
        // the space after a closing quote is one between words
        assertEquals(List.of("« Vagues »", "est"), wrap.wrap("« Vagues » est", Widths.FONT.width("« Vagues » e")));
    }

    /** No line begins with a middle dot, and a count is not taken apart; a slash between names is between words. */
    @Test
    void aDotStaysWithWhatItFollowsAndACountIsWhole() {
        String s = "Unlocked \u00B7 1000 Paint \u00B7 12 / 403 fit this gun";
        int widest = Widths.FONT.width("Unlocked \u00B7");
        for (int w = widest; w < 300; w++) {
            List<String> lines = wrap.wrap(s, w);
            assertEquals(s, String.join(" ", lines), "at " + w);
            for (String l : lines) {
                assertFalse(l.startsWith("\u00B7") || l.startsWith("/") || l.endsWith("/"), l + " at " + w);
                assertTrue(Widths.FONT.width(l) <= w, l + " at " + w);
            }
        }
        assertEquals(List.of("12 /", "Waves"), wrap.wrap("12 / Waves", Widths.FONT.width("12 / W")));
    }

    @Test
    void aLongLatinWordIsHyphenated() {
        List<String> lines = wrap.wrap("Golddurchzogener Marmor", 74);
        assertTrue(lines.get(0).endsWith("-"), lines.toString());
        assertEquals("GolddurchzogenerMarmor", String.join("", lines).replace("-", "").replace(" ", ""));
    }

    @Test
    void nothingIsLostOrWiderThanTheLine() {
        for (JsonElement e : Widths.read("wrap.json").getAsJsonArray("samples")) {
            String s = e.getAsJsonObject().get("s").getAsString();
            for (int w = 40; w < 240; w += 11) {
                List<String> lines = wrap.wrap(s, w);
                assertEquals(s.replaceAll("[ -]", ""), String.join("", lines).replaceAll("[ -]", ""));
                int most = w;
                lines.forEach(l -> assertTrue(Widths.FONT.width(l) <= most, l + " at " + most));
                assertTrue(Widths.FONT.width(wrap.fit(s, w)) <= w);
            }
        }
    }

    @Test
    void answersAreKeptUntilForgotten() {
        int[] asked = {0};
        Wrap w = new Wrap(t -> {
            asked[0]++;
            return Widths.FONT.width(t);
        });
        List<String> first = w.wrap("海浪 Waves", 40);
        int once = asked[0];
        assertSame(first, w.wrap("海浪 Waves", 40));
        assertEquals(once, asked[0]);
        w.forget();
        w.wrap("海浪 Waves", 40);
        assertTrue(asked[0] > once);
    }
}
