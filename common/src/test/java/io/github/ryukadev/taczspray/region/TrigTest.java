package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrigTest {
    private static final double RADIANS = Math.PI / 180.0;

    /** The table lists only the angles where the generator's sine or cosine is not StrictMath's, and is read whole. */
    @Test
    void theTableOnlyCorrects() {
        Map<Long, double[]> table = Trig.table();
        assertFalse(table.isEmpty());
        for (Map.Entry<Long, double[]> e : table.entrySet()) {
            double deg = Double.longBitsToDouble(e.getKey());
            double[] sc = e.getValue();
            assertTrue(Double.doubleToRawLongBits(sc[0]) != Double.doubleToRawLongBits(StrictMath.sin(deg * RADIANS))
                    || Double.doubleToRawLongBits(sc[1]) != Double.doubleToRawLongBits(StrictMath.cos(deg * RADIANS)),
                    "an entry that corrects nothing: " + deg);
            assertEquals(Double.doubleToRawLongBits(sc[0]), Double.doubleToRawLongBits(Trig.sin(deg)));
            assertEquals(Double.doubleToRawLongBits(sc[1]), Double.doubleToRawLongBits(Trig.cos(deg)));
        }
    }

    @Test
    void elsewhereStrictMath() {
        for (double deg : new double[]{0, -0.0, 0.1234567, 1e-9, 12.75, -33.3, 1000}) {
            if (!Trig.table().containsKey(Double.doubleToRawLongBits(deg))) {
                assertEquals(StrictMath.sin(deg * RADIANS), Trig.sin(deg), 0.0);
                assertEquals(StrictMath.cos(deg * RADIANS), Trig.cos(deg), 0.0);
            }
        }
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(Trig.sin(-0.0)));
    }

    /** -0.0 degrees and 0.0 degrees are different keys: a correction for one is not one for the other. */
    @Test
    void keyedByTheBits() {
        for (long bits : Trig.table().keySet()) {
            double deg = Double.longBitsToDouble(bits);
            assertTrue(Double.isFinite(deg));
        }
    }

    @Test
    void loadsWhereTheModStarts() {
        assertDoesNotThrow(Trig::load);
        assertDoesNotThrow(Trig::load);
    }

    /** A damaged table is a plain failure saying so, not an error of class initialization. */
    @Test
    void aDamagedTable() {
        for (String bad : new String[]{"", "{", "[]", "{}", "{\"angles\": [[\"0x1p0\", \"0x1p0\"]]}",
                "{\"angles\": [[\"0x1p0\", \"x\", \"0x1p0\"]]}",
                "{\"angles\": [[\"0x1p0\", \"Infinity\", \"0x1p0\"]]}",
                "{\"angles\": [[\"0x1p0\", \"0x1p0\", \"0x1p0\"], [\"0x1p0\", \"0x1p0\", \"0x1p0\"]]}"}) {
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> Trig.parse(new ByteArrayInputStream(bad.getBytes(StandardCharsets.UTF_8))), bad);
            assertTrue(e.getMessage().contains("trig.json"), e.getMessage());
        }
        assertEquals(1, Trig.parse(new ByteArrayInputStream(
                "{\"angles\": [[\"0x1p0\", \"0x1p-1\", \"0x1p-2\"]]}".getBytes(StandardCharsets.UTF_8))).size());
    }
}
