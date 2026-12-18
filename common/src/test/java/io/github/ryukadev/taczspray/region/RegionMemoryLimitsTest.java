package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The limits that keep what one region takes in memory bounded, before the memory is taken. */
class RegionMemoryLimitsTest {
    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** A JSON array of {@code n} empty objects, written as a lenient reader takes it. */
    private static String objects(int n, String separator) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                b.append(separator);
            }
            b.append("{}");
        }
        return b.append(']').toString();
    }

    /** How many values the tree read from {@code json} holds. */
    private static long nodes(JsonElement e) {
        long n = 1;
        if (e.isJsonArray()) {
            for (JsonElement c : e.getAsJsonArray()) {
                n += nodes(c);
            }
        } else if (e.isJsonObject()) {
            for (Map.Entry<String, JsonElement> c : e.getAsJsonObject().entrySet()) {
                n += nodes(c.getValue());
            }
        }
        return n;
    }

    @Test
    void theCountIsAnUpperBoundOnWhatIsRead() {
        List<String> texts = new ArrayList<>(List.of("1", "[]", "{}", "[1,2,3]", "{\"a\":[1,{\"b\":2}],\"c\":\"x,y\"}",
                objects(50, ","), objects(50, ";"), "{\"a\":1;\"b\":[1;2;3]}", "[1,2,] // a comment, with commas\n",
                // a lenient unquoted word holding a quote: a count that skips strings would see one value here
                "[a\"," + objects(40, ",").substring(1, objects(40, ",").length() - 1) + ",b\"]"));
        for (String t : texts) {
            JsonElement e = GunInputs.json(utf8(t), "test");
            assertTrue(GunInputs.values(utf8(t)) >= nodes(e), t + ": " + GunInputs.values(utf8(t)) + " < " + nodes(e));
        }
        JsonElement hidden = GunInputs.json(utf8(texts.get(texts.size() - 1)), "test");
        assertEquals(43, nodes(hidden));
    }

    @Test
    void aFileWithTooManyValuesIsRefusedBeforeItIsRead() {
        // n empty objects count 2n + 1 (the '[', each '{', the ','s, and one): a bound, not the n + 1 values read
        String ok = objects(RegionLimits.FILE_VALUES / 2 - 1, ",");
        assertEquals(RegionLimits.FILE_VALUES - 1, GunInputs.values(utf8(ok)));
        GunInputs.json(utf8(ok), "ok");
        String over = objects(RegionLimits.FILE_VALUES / 2, ",");
        BadModelException e = assertThrows(BadModelException.class, () -> GunInputs.json(utf8(over), "over"));
        assertTrue(e.getMessage().contains("values"), e.getMessage());
        // counted by the bytes, before any is parsed: the work meter has seen nothing but what it was told to expect
        RegionWork work = RegionWork.unpaused();
        assertThrows(BadModelException.class, () -> GunInputs.json(utf8(over), "over", work));
        assertEquals(0, work.count(RegionWork.Kind.PARSE));
    }

    @Test
    void aGunsFilesTogetherAreBounded() {
        byte[] display = utf8("{}");
        byte[] model = utf8(objects(RegionLimits.FILE_VALUES / 2 - 1, ","));
        GunInputs fits = new GunInputs("g", display, model, new byte[0], model, null, Map.of());
        fits.checkValues();   // 2 + 2 * (FILE_VALUES - 1) = GUN_VALUES
        GunInputs over = new GunInputs("g", display, model, new byte[0], model, null,
                Map.of("animations/a.json", utf8("[1]")));
        assertThrows(BadModelException.class, over::checkValues);
    }

    @Test
    void markingsAreBoundedOneByOneAndTogether() {
        long[] told = {0};
        RegionWork work = new RegionWork(new RegionCheckpoint() {
            @Override
            public void reached() {
            }

            @Override
            public void marking(long pixels) {
                told[0] += pixels;
            }
        });
        assertThrows(RegionWork.TooMuch.class, () -> work.marking(RegionLimits.MARK_PIXELS + 1L));
        assertEquals(0, work.pixels());
        work.marking(RegionLimits.MARK_PIXELS);
        work.marking(RegionLimits.REGION_PIXELS - RegionLimits.MARK_PIXELS);
        assertEquals(RegionLimits.REGION_PIXELS, told[0]);
        assertThrows(RegionWork.TooMuch.class, () -> work.marking(1));
        assertThrows(IllegalArgumentException.class, () -> work.marking(-1));
        assertEquals(RegionLimits.REGION_PIXELS, work.pixels());
    }
}
