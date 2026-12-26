package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OutlineTest {
    private static final int BLACK = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;

    @Test
    void theEmptyEdgesAreCutOffAndTheColoursGone() {
        int red = 0xFF0000FF;
        Outline o = Outline.of(new int[]{
                0, 0, 0, 0,
                0, BLACK, WHITE, 0,
                0, red, 0, 0,
                0, 0, 0, 0}, 4, 4, 128);
        assertEquals(2, o.width());
        assertEquals(2, o.height());
        // black 190, the brightest there is 240, red by how bright it looks
        assertArrayEquals(new int[]{0xFFBEBEBE, 0xFFF0F0F0, 0xFFCDCDCD, 0}, new int[]{o.pixels()[0], o.pixels()[1],
                o.pixels()[2], o.pixels()[3] >>> 24});
    }

    @Test
    void whatIsHalfThereStaysSo() {
        Outline o = Outline.of(new int[]{0x80FFFFFF, WHITE}, 2, 1, 128);
        assertEquals(0x80, o.pixels()[0] >>> 24);
    }

    @Test
    void aLargePictureIsMadeSmaller() {
        int[] all = new int[300 * 40];
        Arrays.fill(all, WHITE);
        Outline o = Outline.of(all, 300, 40, 128);
        assertEquals(75, o.width());
        assertEquals(10, o.height());
        assertEquals(0xFFF0F0F0, o.pixels()[0]);
        // an odd edge: a pixel of it covers half
        Outline odd = Outline.of(new int[]{WHITE, WHITE, WHITE}, 3, 1, 2);
        assertEquals(2, odd.width());
        assertEquals(0x7F, odd.pixels()[0] >>> 24);
        assertEquals(0x3F, odd.pixels()[1] >>> 24);
    }

    @Test
    void anEmptyPictureHasNoShape() {
        assertThrows(IllegalArgumentException.class, () -> Outline.of(new int[]{0, 0x00FFFFFF}, 2, 1, 128));
    }
}
