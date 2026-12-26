package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlikeColoursTest {
    private static final int REACH = 40;

    /** As it is meant: each colour held against every other. */
    private static int[] eachAgainstAll(int[] colours) {
        int[] with = new int[colours.length];
        for (int a = 0; a < colours.length; a++) {
            for (int b : colours) {
                boolean alike = true;
                for (int shift = 0; shift <= 16; shift += 8) {
                    alike &= Math.abs((colours[a] >> shift & 0xFF) - (b >> shift & 0xFF)) <= REACH;
                }
                with[a] += alike ? 1 : 0;
            }
        }
        return with;
    }

    /** The same numbers as holding each against every other, few or many, one after another with the same object. */
    @Test
    void asManyAreAlikeAsWhenEachIsHeldAgainstEveryOther() {
        Random random = new Random(5);
        IntSupplier[] pictures = {
                random::nextInt,
                () -> 0xFF808080 + random.nextInt(60) * 0x010101,
                () -> 0xFF000000 | (random.nextInt(4) * 41) << 16 | (random.nextInt(4) * 40) << 8 | random.nextInt(4) * 85,
                () -> random.nextBoolean() ? 0xFF000000 : 0xFFFFFFFF,
                () -> 0xFF000000 | random.nextInt(3) * 127 << 16 | random.nextInt(256) << 8 | random.nextInt(256)};
        AlikeColours alike = new AlikeColours(REACH);
        int swept = 0;
        for (int size : new int[]{0, 1, 2, 63, 64, 65, 3000, 7, AlikeColours.FEW, AlikeColours.FEW + 1, 1000, 5}) {
            for (IntSupplier picture : pictures) {
                int[] colours = random.ints(size).map(i -> picture.getAsInt()).toArray();
                alike.clear();
                int[] number = new int[size];
                for (int i = 0; i < size; i++) {
                    number[i] = alike.add(colours[i]);
                }
                swept += alike.takes() > (long) AlikeColours.FEW * AlikeColours.FEW ? 1 : 0;
                alike.weigh();
                int[] with = eachAgainstAll(colours);
                for (int i = 0; i < size; i++) {
                    assertEquals(with[i], alike.alike(number[i]), size + " colours, " + i);
                }
            }
        }
        assertTrue(swept > 5, "both ways were taken");
    }

    /** Colours that differ in one channel alone, or in all alike, do not all come to the same few slots. */
    @Test
    void shadesOfOnePaintAreSpreadOverTheSlots() {
        for (int step : new int[]{0x010000, 0x000100, 0x000001, 0x010101, 0x010100, 0x000101}) {
            for (int slots = 128; slots <= 1 << 14; slots *= 2) {
                int colours = Math.min(256, slots / 2);   // as full as the table gets
                java.util.Set<Integer> first = new java.util.HashSet<>();
                for (int i = 0; i < colours; i++) {
                    int at = AlikeColours.first(i * step, slots);
                    assertTrue(at >= 0 && at < slots, at + " of " + slots);
                    first.add(at);
                }
                assertTrue(first.size() * 2 > colours, first.size() + " slots of " + slots + " for " + colours
                        + " colours " + Integer.toHexString(step) + " apart");
            }
        }
    }

    /** What it says it takes is by the colours there are and not by their square, and by the different ones alone. */
    @Test
    void whatItTakesGrowsWithTheDifferentColours() {
        AlikeColours alike = new AlikeColours(REACH);
        for (int i = 0; i < 10_000; i++) {
            alike.add(0xFF000000 | i % 100);
        }
        assertEquals(100 * 100, alike.takes());
        alike.clear();
        for (int i = 0; i < 10_000; i++) {
            alike.add(0xFF000000 | i * 7);
        }
        assertEquals(10_000L * AlikeColours.FEW, alike.takes());
    }
}
