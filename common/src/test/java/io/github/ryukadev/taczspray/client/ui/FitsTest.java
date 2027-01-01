package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What is told of things beside each other: a space between them at the least. */
class FitsTest {
    private static final Fixture ANY = Fixture.read("01");
    private static final String WORD = "Damascus";
    /** Where the last pixel of the word ends that begins at 20. */
    private static final int END = 20 + Widths.FONT.width(WORD) - 1;

    private static Op.Text text(String s, float x, float y) {
        return new Op.Text(List.of(new Op.Run(s, 0xFFFFFF)), x, y, 1, true);
    }

    private static Op.Button button(float x, float y) {
        return new Op.Button("No", x, y, 40, 12, Op.Face.ON, "no");
    }

    private static int told(List<Op> of) {
        return Fits.problems(new Scene(320, 240, of, null, List.of(), List.of(), List.of(), null, null), ANY.facts,
                ANY.wrap).size();
    }

    private static int told(Op... of) {
        return told(List.of(of));
    }

    @Test
    void textsInOneLine() {
        assertEquals(0, told(text(WORD, 20, 50), text("99%", END + 4, 50)));
        assertEquals(1, told(text(WORD, 20, 50), text("99%", END + 3, 50)));
        // in whatever order they are drawn
        assertEquals(1, told(text("99%", END + 3, 50), text(WORD, 20, 50)));
        // a line of another height beside it
        assertEquals(1, told(text(WORD, 20, 50), text("99%", END + 3, 54)));
        // one on the other is told once, as that
        assertEquals(1, told(text(WORD, 20, 50), text("99%", END - 3, 50)));
    }

    @Test
    void linesUnderEachOtherAreNotBeside() {
        assertEquals(0, told(text(WORD, 20, 50), text(WORD, 20, 59)));
        assertEquals(0, told(text(WORD, 20, 50), text("99%", END + 1, 55)));
    }

    @Test
    void aTextAndAButton() {
        assertEquals(0, told(text(WORD, 20, 52), button(END + 4, 50)));
        assertEquals(1, told(text(WORD, 20, 52), button(END + 3, 50)));
        assertEquals(1, told(button(20, 50), button(63, 50)));
        assertEquals(0, told(button(20, 50), button(64, 50)));
    }

    /** The ground of a plate goes two pixels further than its text. */
    @Test
    void aPlateAndAButton() {
        Pen pen = new Pen(ANY.facts, ANY.wrap);
        for (int gap = -2; gap < 8; gap++) {
            List<Op> ops = new ArrayList<>(pen.plated(WORD, 20, 50, 0x8090FF));
            ops.add(button(20 + pen.plate(WORD) + gap, 50));
            assertEquals(gap < 4 ? 1 : 0, told(ops), "" + gap);
        }
    }

    @Test
    void aMarkBelongsBesideItsText() {
        assertEquals(0, told(new Op.Icon(Op.Mark.LOCK, 11, 50, 0xFFFFFF, false), text(WORD, 20, 50),
                new Op.Icon(Op.Mark.STAR, END + 1, 50, 0xFFFFFF, true)));
    }
}
