package io.github.ryukadev.taczspray;

import io.github.ryukadev.taczspray.client.perf.SwapLog;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WearDisplayTest {
    private static final double[] BANDS = Finish.defaultBandUppers();

    private static FinishTable.Entry row(String id, String look, double wearMin) {
        return new FinishTable.Entry(id, "tacz:" + id, look, 2, wearMin, 1);
    }

    private static FinishTable table(FinishTable.Entry... rows) {
        return new FinishTable(new double[]{1, 1, 1, 1, 1}, List.of(), List.of(rows));
    }

    private static final FinishTable TABLE = table(
            row("ak47_walnut", "walnut", 0), row("m4a1_walnut", "walnut", 0), row("aug_walnut", "walnut", 0.1),
            row("ak47_custom_rust", "custom_rust", 0.4), row("m4a1_custom_rust", "custom_rust", 0.4),
            row("aug_custom_rust", "custom_rust", 0), row("ak47_tiger", "tiger", 0), row("m4a1_tiger", "tiger", -0.0),
            // the same finish named twice: the first row is the one
            row("twice", "tiger", 0.2), row("twice", "tiger", 0.7));

    private static WearDisplay hidden(FinishTable table) {
        List<String> problems = new ArrayList<>();
        WearDisplay w = WearDisplay.hidden(table, problems::add);
        assertEquals(List.of(), problems);
        return w;
    }

    private static Finish finish(String id, String look, double wear) {
        return new Finish(id, look, 2, Finish.band(wear, BANDS), wear, 123, 456);
    }

    // --- the setting

    @Test
    void onlyTrueAndFalseAreTheSettingAndAnythingElseIsToldAndShowsWear() {
        List<String> problems = new ArrayList<>();
        assertTrue(WearDisplay.shown(true, problems::add));
        assertFalse(WearDisplay.shown(false, problems::add));
        assertEquals(List.of(), problems);
        for (Object wrong : new Object[]{"false", "off", 0, 0.0, List.of(false), null}) {
            problems.clear();
            assertTrue(WearDisplay.shown(wrong, problems::add), String.valueOf(wrong));
            assertEquals(List.of("[wear] show = " + wrong + ": should be true or false; using true"), problems);
        }
    }

    // --- what is drawn

    @Test
    void hiddenEveryFinishIsDrawnAtTheLeastWearItCanComeOutWith() {
        WearDisplay w = hidden(TABLE);
        assertFalse(w.shown());
        for (FinishTable.Entry e : TABLE.entries()) {
            double least = e.id().equals("twice") ? 0.2 : e.wearMin();
            for (double stored : new double[]{0, 0.05, 0.3, 0.9, 1}) {
                Finish on = finish(e.id(), e.look(), stored);
                Finish drawn = w.drawn(on, BANDS);
                assertEquals(least + 0.0, drawn.wear(), e.id() + " at " + stored);
                assertEquals(finish(e.id(), e.look(), least + 0.0), drawn, "its band goes with it, the rest is as it was");
                assertEquals(drawn.wear(), w.wear(e.id(), e.look(), stored));
                assertEquals(finish(e.id(), e.look(), stored), on);
            }
        }
        assertEquals(0.0, w.wear("ak47_gone", "gone", 0.8), "a finish the table has no more");
        assertEquals(0.4, w.wear("a_new_gun_custom_rust", "custom_rust", 0.8), "a gun the look is not on: the look's own");
    }

    @Test
    void theBandIsTheOneThisServersBandsPutTheLeastWearIn() {
        double[] uppers = {0.01, 0.02, 0.03, 0.04, 1};
        assertEquals(5, hidden(TABLE).drawn(finish("aug_walnut", "walnut", 0), uppers).band());
        assertEquals(1, hidden(TABLE).drawn(finish("ak47_walnut", "walnut", 0.9), uppers).band());
    }

    @Test
    void shownOrAlreadyAtItsLeastTheFinishIsTheSameValue() {
        Finish worn = finish("aug_walnut", "walnut", 0.6);
        assertSame(worn, WearDisplay.SHOWN.drawn(worn, BANDS));
        assertEquals(0.6, WearDisplay.SHOWN.wear("aug_walnut", "walnut", 0.6));
        Finish least = finish("aug_walnut", "walnut", 0.1);
        assertSame(least, hidden(TABLE).drawn(least, BANDS));
    }

    /**
     * The gun change log holds the key read straight off a gun against that of the finish drawn: with wear hidden both
     * are of the wear shown, and two guns that differ only in their stored wear are the same to look at.
     */
    @Test
    void theKeyOffTheGunIsTheKeyOfWhatIsDrawn() {
        for (WearDisplay w : List.of(WearDisplay.SHOWN, hidden(TABLE))) {
            for (FinishTable.Entry e : TABLE.entries()) {
                long[] keys = new long[2];
                double[] wears = {0.33, 0.77};
                for (int i = 0; i < 2; i++) {
                    Finish on = finish(e.id(), e.look(), wears[i]);
                    Finish drawn = w.drawn(on, BANDS);
                    keys[i] = SwapLog.finishKey(on.id(), on.look(), w.wear(on.id(), on.look(), on.wear()),
                            on.patternNo(), on.wearNo());
                    assertEquals(SwapLog.finishKey(drawn.id(), drawn.look(), drawn.wear(), drawn.patternNo(),
                            drawn.wearNo()), keys[i]);
                }
                assertEquals(!w.shown(), keys[0] == keys[1], e.id());
            }
        }
    }

    // --- the wire

    @Test
    void itComesBackAsItWent() {
        for (WearDisplay w : List.of(WearDisplay.SHOWN, hidden(FinishTable.EMPTY), hidden(TABLE))) {
            assertEquals(w, WearDisplay.decode(w.encode()));
            assertArrayEquals(w.encode(), WearDisplay.decode(w.encode()).encode());
        }
        assertSame(WearDisplay.SHOWN, WearDisplay.decode(WearDisplay.SHOWN.encode()));
        assertNotEquals(WearDisplay.SHOWN, hidden(FinishTable.EMPTY));
        // every look here has a finish that starts above 0; one with none is not sent
        assertEquals("WearDisplay[hidden, 3 looks start above 0]", hidden(TABLE).toString());
        assertEquals(3, hidden(table(row("ak47_a", "a", 0), row("ak47_b", "b", 0))).encode().length);
    }

    @Test
    void cutShortLongerOrOfAnotherVersionItIsRefused() {
        for (WearDisplay w : List.of(WearDisplay.SHOWN, hidden(TABLE))) {
            byte[] whole = w.encode();
            for (int n = 0; n < whole.length; n++) {
                byte[] cut = Arrays.copyOf(whole, n);
                assertThrows(UnlockWire.Bad.class, () -> WearDisplay.decode(cut), n + " of " + whole.length);
            }
            assertThrows(UnlockWire.Bad.class, () -> WearDisplay.decode(Arrays.copyOf(whole, whole.length + 1)));
            for (int version : new int[]{0, 2, 255}) {
                byte[] other = whole.clone();
                other[0] = (byte) version;
                assertThrows(UnlockWire.Bad.class, () -> WearDisplay.decode(other));
            }
            byte[] neither = whole.clone();
            neither[1] = 2;
            assertThrows(UnlockWire.Bad.class, () -> WearDisplay.decode(neither));
        }
        assertThrows(UnlockWire.Bad.class, () -> WearDisplay.decode(new byte[WearDisplay.MOST_BYTES + 1]));
    }

    private static UnlockWire.Out head(int looks) {
        UnlockWire.Out out = new UnlockWire.Out();
        out.raw(1);
        out.raw(0);
        out.varInt(looks);
        return out;
    }

    private static void look(UnlockWire.Out out, String look, double usual, Object... odd) {
        out.text(look);
        out.dbl(usual);
        out.varInt(odd.length / 2);
        for (int i = 0; i < odd.length; i += 2) {
            out.text((String) odd[i]);
            out.dbl((Double) odd[i + 1]);
        }
    }

    @Test
    void whatNoServerWouldSendIsRefused() {
        UnlockWire.Out fine = head(1);
        look(fine, "walnut", 0.2, "ak47_walnut", 0.5, "own", -0.0);
        WearDisplay read = WearDisplay.decode(fine.bytes());
        assertEquals(0.5, read.wear("ak47_walnut", "walnut", 1));
        assertEquals(0.0, read.wear("own", "walnut", 1), "-0.0 reads as 0.0: a texture is kept by the wear's bits");

        List<UnlockWire.Out> wrong = new ArrayList<>();
        for (double wear : new double[]{-0.1, 1.0000001, Double.NaN, Double.POSITIVE_INFINITY}) {
            wrong.add(head(1));
            look(wrong.get(wrong.size() - 1), "walnut", wear);
            wrong.add(head(1));
            look(wrong.get(wrong.size() - 1), "walnut", 0, "ak47_walnut", wear);
        }
        for (String name : List.of("", "Walnut", "a b", "l".repeat(65), "tacz:x")) {
            wrong.add(head(1));
            look(wrong.get(wrong.size() - 1), name, 0.1);
            wrong.add(head(1));
            look(wrong.get(wrong.size() - 1), "walnut", 0.1, name, 0.2);
        }
        UnlockWire.Out lookTwice = head(2);
        look(lookTwice, "walnut", 0.1);
        look(lookTwice, "walnut", 0.1);
        wrong.add(lookTwice);
        UnlockWire.Out finishTwice = head(1);
        look(finishTwice, "walnut", 0.1, "own", 0.2, "own", 0.2);
        wrong.add(finishTwice);
        // counts of more than follows, up to the largest a number holds
        for (int count : new int[]{2, 5000, Integer.MAX_VALUE, -1}) {
            wrong.add(head(count));
            look(wrong.get(wrong.size() - 1), "walnut", 0.1);
        }
        for (int i = 0; i < wrong.size(); i++) {
            byte[] bytes = wrong.get(i).bytes();
            assertThrows(UnlockWire.Bad.class, () -> WearDisplay.decode(bytes), "no " + i);
        }
    }

    @Test
    void anyBytesGiveWearsAGunCanBeDrawnAtOrAreRefused() {
        byte[] valid = hidden(TABLE).encode();
        Random random = new Random(3);
        int read = 0;
        for (int i = 0; i < 20_000; i++) {
            byte[] b;
            if (i % 2 == 0) {
                b = new byte[2 + random.nextInt(60)];
                random.nextBytes(b);
                b[0] = 1;
                b[1] = 0;
            } else {
                b = valid.clone();
                for (int k = 0; k < 1 + random.nextInt(3); k++) {
                    b[random.nextInt(b.length)] = (byte) random.nextInt(256);
                }
            }
            WearDisplay w;
            try {
                w = WearDisplay.decode(b);
            } catch (UnlockWire.Bad expected) {
                continue;
            }
            read++;
            for (FinishTable.Entry e : TABLE.entries()) {
                w.drawn(finish(e.id(), e.look(), 0.6), BANDS);
            }
            assertEquals(w, WearDisplay.decode(w.encode()));
        }
        assertTrue(read > 0, "some changed bytes still read");
    }

    @Test
    void whatAnOwnerCanAddFitsAndMoreThanAMessageHoldsIsToldAndDrawnAtNone() {
        List<FinishTable.Entry> owners = new ArrayList<>();
        for (int i = 0; i < CustomFinish.MAX; i++) {
            String look = (CustomLook.PREFIX + i + "_" + "x".repeat(64)).substring(0, 60);
            owners.add(row("a" + i, look, 0.25));
            owners.add(row("b" + i, look, 0.25));
        }
        assertTrue(hidden(table(owners.toArray(FinishTable.Entry[]::new))).encode().length < 5 * 1024);

        List<FinishTable.Entry> many = new ArrayList<>();
        for (int i = 0; i < 4000; i++) {
            many.add(row("gun_" + i + "_look", "look_" + i, 0.5));
        }
        List<String> problems = new ArrayList<>();
        WearDisplay w = WearDisplay.hidden(table(many.toArray(FinishTable.Entry[]::new)), problems::add);
        assertEquals(1, problems.size());
        assertFalse(w.shown());
        assertEquals(0.0, w.wear("gun_1_look", "look_1", 0.7));
        assertEquals(w, WearDisplay.decode(w.encode()));
    }
}
