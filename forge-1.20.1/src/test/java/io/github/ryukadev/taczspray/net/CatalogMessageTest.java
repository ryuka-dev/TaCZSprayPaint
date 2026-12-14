package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.UnlockWire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The catalog's size, at the largest it can be and at the largest a server is likely to have. */
class CatalogMessageTest {
    private static final int GAME_BOUND = 1 << 20;

    /** Series ids and names, every name as long as allowed in characters of three bytes. */
    private static Map<String, Map<String, String>> series(int count, int languages) {
        Map<String, Map<String, String>> series = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            Map<String, String> names = new LinkedHashMap<>();
            for (int l = 0; l < languages; l++) {
                names.put("xx_" + (char) ('a' + l) + "x", "漆".repeat(64));
            }
            series.put(("series_" + i + "_").repeat(8).substring(0, 64), names);
        }
        return series;
    }

    private static Set<String> custom() {
        Set<String> custom = new HashSet<>();
        for (int i = 0; i < CustomFinish.MAX; i++) {
            custom.add(CustomLook.PREFIX + ("f" + i + "_").repeat(20).substring(0, 40));
        }
        return custom;
    }

    @Test
    void withoutTheTableItCannotComeNearTheBound() {
        CatalogMessage most = new CatalogMessage(series(CatalogMessage.MAX_SERIES, CatalogMessage.MAX_LANGUAGES),
                custom(), Finish.defaultBandUppers(), Mode.UNLOCK, new byte[0]);
        assertTrue(most.size() < CatalogMessage.MOST, most.size() + " bytes");
    }

    @Test
    void atRealisticUpperSizesTheWholeIsUnderHalfTheBound() {
        List<String> guns = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            guns.add("a_gun_pack_of_some_length_" + i % 40 + ":a_gun_model_with_a_long_name_" + i);
        }
        Map<String, Set<String>> looks = new LinkedHashMap<>();
        for (int l = 0; l < 300; l++) {
            Set<String> on = new TreeSet<>();
            for (int g = 0; g < guns.size(); g++) {
                if (l < 5 || (g * 31 + l * 17) % 3 == 0) {
                    on.add(guns.get(g));
                }
            }
            looks.put("a_look_whose_name_is_rather_long_" + l, on);
        }
        byte[] table = UnlockWire.encodeTable(looks);
        CatalogMessage m = new CatalogMessage(series(64, CatalogMessage.MAX_LANGUAGES), custom(),
                Finish.defaultBandUppers(), Mode.UNLOCK, table);
        assertTrue(m.size() < 450 * 1024, m.size() + " bytes");
        assertTrue(m.size() < GAME_BOUND);
        assertArrayEquals(table, NetworkTestAccess.roundTripTable(m));
    }
}
