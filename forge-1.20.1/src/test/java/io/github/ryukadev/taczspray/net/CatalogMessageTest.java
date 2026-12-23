package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.LookTable;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void aTableThatDoesNotFitIsLeftOutAndTheCatalogStillGoes() {
        List<String> problems = new ArrayList<>();
        CatalogMessage alone = CatalogMessage.fitted(series(1, 1), custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                new byte[CatalogMessage.MAX_TABLE + 1], () -> null, problems::add);
        assertArrayEquals(new byte[0], alone.table());
        assertEquals(1, problems.size());
        CatalogMessage withTheRest = CatalogMessage.fitted(series(CatalogMessage.MAX_SERIES,
                CatalogMessage.MAX_LANGUAGES), custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                new byte[200 * 1024], () -> new byte[190 * 1024], problems::add);
        assertArrayEquals(new byte[0], withTheRest.table());
        assertEquals(2, problems.size());
        assertTrue(withTheRest.size() < CatalogMessage.MOST);
        byte[] small = {1, 2, 3};
        assertArrayEquals(small, CatalogMessage.fitted(series(1, 1), custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                small, () -> {
                    throw new AssertionError("the whole fits");
                }, problems::add).table());
        assertEquals(2, problems.size());
        problems.forEach(p -> assertTrue(p.contains("random looks"), p));
    }

    /** Hundreds of guns of other packs never cost the mod's own guns their looks. */
    @Test
    void whatDoesNotFitGoesWithoutTheGunsOfOtherPacksFirst() {
        List<String> problems = new ArrayList<>();
        byte[] less = new byte[60 * 1024];
        for (int size : new int[]{CatalogMessage.MAX_TABLE + 1, 200 * 1024}) {
            problems.clear();
            CatalogMessage m = CatalogMessage.fitted(series(size > CatalogMessage.MAX_TABLE ? 1
                    : CatalogMessage.MAX_SERIES, CatalogMessage.MAX_LANGUAGES), custom(), Finish.defaultBandUppers(),
                    Mode.UNLOCK, new byte[size], () -> less, problems::add);
            assertArrayEquals(less, m.table(), size + " bytes");
            assertTrue(m.size() <= CatalogMessage.MOST);
            assertEquals(1, problems.size());
            assertTrue(problems.get(0).contains("other gun packs") && !problems.get(0).contains("random looks"),
                    problems.get(0));
        }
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
        Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
        Map<String, String> types = new LinkedHashMap<>();
        for (int l = 0; l < 300; l++) {
            Set<String> on = new TreeSet<>();
            for (int g = 0; g < guns.size(); g++) {
                if (l < 5 || (g * 31 + l * 17) % 3 == 0) {
                    on.add(guns.get(g));
                    types.put(guns.get(g), "type_" + g % 20);
                }
            }
            // as long as a look's name can be on these guns: a finish id is at most 64 characters
            looks.put("a_look_of_some_length_" + l, new LookTable.Entry(on, false, 1 + l % 5, 0, Map.of()));
        }
        byte[] table = UnlockWire.encodeTable(new LookTable(types, looks));
        CatalogMessage m = new CatalogMessage(series(64, CatalogMessage.MAX_LANGUAGES), custom(),
                Finish.defaultBandUppers(), Mode.UNLOCK, table);
        assertTrue(m.size() < 450 * 1024, m.size() + " bytes");
        assertTrue(m.size() < GAME_BOUND);
        assertArrayEquals(table, NetworkTestAccess.roundTripTable(m));
    }
}
