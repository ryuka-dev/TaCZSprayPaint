package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether a finish sent again is the one there was ({@link CustomLook#sameAs}). */
class CustomLookTest {
    private static final int SIZE = CustomFinish.SWATCH;
    private static final String PAPER = "ab".repeat(32);

    private static int[] rgb(int at0) {
        int[] rgb = new int[SIZE * SIZE];
        rgb[0] = at0;
        return rgb;
    }

    private static Picture picture(int colour, String paper) {
        int[] argb = new int[32 * 32];
        Arrays.fill(argb, 0xFF000000 | colour);
        Picture p = Picture.of("ak47_full_12", 32, 32, argb);
        return new Picture(p.layout(), 32, 32, p.packed(), paper, p.under());
    }

    private static Icon icon(int colour, int millis) {
        int[] frame = new int[256];
        frame[9] = colour;
        return new Icon(16, List.of(new int[256], frame), new int[]{100, millis});
    }

    private static CustomLook pattern(String folder, Map<String, String> names, boolean full, boolean side,
                                      double pixel, List<Anim> anim, CustomLook.Material material, int first,
                                      int glass, Icon icon) {
        return new CustomLook(CustomLook.PREFIX + folder, names, full, side, pixel, anim, material, SIZE, rgb(first),
                null, null, List.of(), glass, Reactions.NONE, icon);
    }

    private static CustomLook painted(Picture near, Picture far) {
        return new CustomLook("custom_a", Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(), null, SIZE,
                rgb(1), near, far, List.of(), 0, Reactions.NONE, null);
    }

    private static void different(CustomLook a, CustomLook b) {
        assertFalse(a.sameAs(b));
        assertFalse(b.sameAs(a));
    }

    @Test
    void aPatternSentAgainIsTheSameUntilSomethingInItChanges() {
        Map<String, String> names = Map.of("en_us", "A");
        CustomLook.Material metal = new CustomLook.Material(0.5, true);
        CustomLook a = pattern("a", names, false, false, 0.25, List.of(), metal, 1, 0, icon(7, 100));
        assertTrue(a.sameAs(pattern("a", names, false, false, 0.25, List.of(), new CustomLook.Material(0.5, true), 1,
                0, icon(7, 100))));
        assertFalse(a.sameAs(null));
        different(a, pattern("b", names, false, false, 0.25, List.of(), metal, 1, 0, icon(7, 100)));
        different(a, pattern("a", Map.of("en_us", "B"), false, false, 0.25, List.of(), metal, 1, 0, icon(7, 100)));
        different(a, pattern("a", names, true, false, 0.25, List.of(), metal, 1, 0, icon(7, 100)));
        different(a, pattern("a", names, false, true, 0.25, List.of(), metal, 1, 0, icon(7, 100)));
        different(a, pattern("a", names, false, false, 0.5, List.of(), metal, 1, 0, icon(7, 100)));
        different(a, pattern("a", names, false, false, 0.25, List.of(), null, 1, 0, icon(7, 100)));
        different(a, pattern("a", names, false, false, 0.25, List.of(), metal, 2, 0, icon(7, 100)));
        different(a, pattern("a", names, false, false, 0.25, List.of(), metal, 1, 100, icon(7, 100)));
        different(a, pattern("a", names, false, false, 0.25, List.of(), metal, 1, 0, icon(8, 100)));
        different(a, pattern("a", names, false, false, 0.25, List.of(), metal, 1, 0, icon(7, 200)));
        different(a, pattern("a", names, false, false, 0.25, List.of(), metal, 1, 0, null));
    }

    @Test
    void aPaintedOneIsTheSameWhileItsPicturesAre() {
        CustomLook a = painted(picture(0x102030, PAPER), picture(0x203040, null));
        assertTrue(a.sameAs(painted(picture(0x102030, PAPER), picture(0x203040, null))));
        different(a, painted(picture(0x102031, PAPER), picture(0x203040, null)));
        different(a, painted(picture(0x102030, null), picture(0x203040, null)));
        different(a, painted(picture(0x102030, PAPER), picture(0x203041, null)));
        different(a, painted(picture(0x102030, PAPER), null));
    }

    /** A component added to one of these has to be compared as well: then these numbers go up. */
    @Test
    void everyComponentIsCompared() {
        assertEquals(18, CustomLook.class.getRecordComponents().length);
        assertEquals(6, Picture.class.getRecordComponents().length);
        assertEquals(3, Icon.class.getRecordComponents().length);
    }
}
