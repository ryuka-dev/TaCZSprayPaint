package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.LookPicks;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.PackPatterns;
import io.github.ryukadev.taczspray.client.region.RegionNames;
import io.github.ryukadev.taczspray.region.GunSpec;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** What this client calls the finishes of other gun packs' guns. */
class GunKeyTableTest {
    @Test
    void aNameStandsForOneGunOneDisplayAndOneLook() {
        GunKeyTable t = new GunKeyTable();
        // pairs of names that would come to one text, put together with an underscore
        String[][] all = {{"a:b_c", "a:b_c_display", "gold"}, {"a:b", "a:b_display", "c_gold"},
                {"a_b:c", "a_b:c_display", "gold"}, {"a:b_c", "other:skin", "gold"}, {"a:b/c", "a:b/c_display", "gold"},
                {"tacz:new_gun", "tacz:new_gun_display", "gold"}, {"tacz:new", "tacz:new_display", "gun_gold"}};
        Set<String> ids = new HashSet<>();
        for (String[] a : all) {
            String id = t.id(a[0], a[1], a[2]);
            assertEquals(id, t.id(a[0], a[1], a[2]), "the same each time");
            GunKeyTable.Named n = t.named(id);
            assertEquals(new GunKeyTable.Named(new GunKeyTable.Gun(a[0], a[1]), a[2]), n);
            ids.add(id);
            assertTrue(LookPicks.isOwn(id), id);
            // a finish can be called that
            assertEquals(id, new Finish(id, a[2], 1, 1, 0, 0, 0).id());
        }
        assertEquals(all.length, ids.size());
        assertNull(t.named("ak47_gold"));
        assertNull(t.named("_pack1_carbon"), "a name not given stands for nothing");
    }

    /** Two players' clients call a gun by different numbers, and lay its pattern out alike. */
    @Test
    void whatThePatternIsLaidOutByIsNotTheNumber() {
        GunKeyTable mine = new GunKeyTable();
        GunKeyTable yours = new GunKeyTable();
        yours.id("other:gun", "other:gun_display", "gold");
        String a = mine.id("pack:m4", "pack:m4_display", "gold");
        String b = yours.id("pack:m4", "pack:m4_display", "gold");
        assertNotEquals(a, b);
        assertEquals(mine.named(a).seed(), yours.named(b).seed());
        assertNotEquals(mine.named(a).seed(), mine.named(mine.id("pack:m4", "pack:m4_display", "rust")).seed());
    }

    @Test
    void leavingAServerForgetsItsGunsAndGivesNoNumberTwice() {
        GunKeyTable t = new GunKeyTable();
        String before = t.id("pack:m4", "pack:m4_display", "gold");
        t.clear();
        assertNull(t.named(before), "no gun of the server left is known by its number");
        assertEquals(0, t.size());
        // the next server means another gun by the same id
        String after = t.id("pack:m4", "pack:m4_display", "gold");
        assertNotEquals(before, after);
        assertNotNull(t.named(after));
        assertNull(t.named(before));
    }

    @Test
    void whatIsNoNameOfAGunOrALookIsNotNamed() {
        GunKeyTable t = new GunKeyTable();
        for (String bad : new String[]{"", "m4", "Pack:m4", "pack:M4", "pack:m 4", "pack:m4:x", ":m4", "pack:",
                "pack:" + "x".repeat(200), "p".repeat(65) + ":m4", "pack:m4\n"}) {
            assertNull(t.id(bad, "pack:m4_display", "gold"), bad);
            assertNull(t.id("pack:m4", bad, "gold"), bad);
        }
        for (String bad : new String[]{"", "Gold", "a b", "a-b", "x".repeat(LookTable.PACK_LOOK + 1)}) {
            assertNull(t.id("pack:m4", "pack:m4_display", bad), bad);
        }
        assertNotNull(t.id("pack:m4", "pack:m4_display", "x".repeat(LookTable.PACK_LOOK)));
    }

    @Test
    void theRegionALookPaintsIsKnownWithoutReadingIt() {
        GunKeyTable t = new GunKeyTable();
        String full = null;
        String shell = null;
        for (var p : PackPatterns.shipped().entrySet()) {
            if (p.getValue().full()) {
                full = p.getKey();
            } else {
                shell = p.getKey();
            }
        }
        assertEquals(RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.FULL),
                t.named(t.id("pack:m4", "pack:m4_display", full)).region(own -> fail("a pattern of the mod's")));
        assertEquals(RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.SHELL),
                t.named(t.id("pack:m4", "pack:m4_display", shell)).region(own -> fail("a pattern of the mod's")));
        assertNull(t.named(t.id("pack:m4", "pack:m4_display", "no_such_pattern")).region(own -> null));
        GunKeyTable.Named own = t.named(t.id("pack:m4", "pack:m4_display", "custom_dots"));
        assertNull(own.region(look -> null), "not sent by the server");
        CustomLook dots = new CustomLook("custom_dots", Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, 8, new int[8 * 8]);
        assertEquals(own.region(true), own.region(look -> look.equals("custom_dots") ? dots : null));
    }

    @Test
    void thereIsAnEndToGunsFinishesAndNumbers() {
        GunKeyTable t = new GunKeyTable();
        for (int i = 0; i < GunKeyTable.MOST_GUNS; i++) {
            assertNotNull(t.id("pack:g" + i, "pack:d", "gold"));
        }
        assertNull(t.id("pack:one_more", "pack:d", "gold"));
        assertNull(t.id("pack:g0", "pack:another_display", "gold"));
        assertNotNull(t.id("pack:g0", "pack:d", "rust"), "a gun known already");
        t.clear();
        for (int i = 0; i < GunKeyTable.MOST_FINISHES; i++) {
            assertNotNull(t.id("pack:g" + i % 64, "pack:d", "look" + i / 64));
        }
        assertNull(t.id("pack:g0", "pack:d", "one_more"));

        GunKeyTable late = new GunKeyTable(999_998);
        String last = late.id("pack:a", "pack:d", "x".repeat(LookTable.PACK_LOOK));
        assertEquals(last, new Finish(last, "x", 1, 1, 0, 0, 0).id(), "the longest name fits a finish's");
        assertTrue(LookPicks.isOwn(last), last);
        assertNull(late.id("pack:b", "pack:d", "gold"), "no number is given twice, so there is a last one");
    }
}
