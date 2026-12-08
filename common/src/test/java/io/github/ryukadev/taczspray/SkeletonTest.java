package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkeletonTest {
    /** As a gun pack writes them: comments and a trailing comma, a child before its parent. */
    private static final String GEO = """
            {"format_version": "1.12.0", // a gun pack's own
             "minecraft:geometry": [{"description": {"identifier": "geometry.x"},
              "bones": [
               {"name": "shell_part", "parent": "bullet_in_barrel"},
               {"name": "root"},
               {"name": "camera", "parent": "root"},
               {"name": "iron_view", "parent": "root"},
               {"name": "AWP_body", "parent": "root"},
               {"name": "handguard", "parent": "AWP_body"},
               {"name": "bullet_in_barrel", "parent": "AWP_body"},
               {"name": "mag_standard", "parent": "AWP_body"},
              ]}]}
            """;

    @Test
    void itKnowsEveryBoneOfTheGunPacksModelAndWhatEachIsInside() {
        Skeleton s = Skeleton.of(GEO);
        assertFalse(s.isEmpty());
        assertTrue(s.has("shell_part"), "the cartridges too, which the model for an editor leaves out");
        assertTrue(s.has("AWP_body"));
        assertFalse(s.has("awp_body"), "a name is as it is spelt");
        assertEquals(List.of("bullet_in_barrel", "AWP_body", "root"), s.around("shell_part"));
        assertEquals(List.of("bullet_in_barrel", "AWP_body"), s.partsAround("shell_part"), "nobody is to pick root");
        assertEquals(List.of(), s.around("root"));
        assertEquals(List.of(), s.around("nothing"));
    }

    @Test
    void aPartUnderACartridgeIsShownOnlyAtTimes() {
        Skeleton s = Skeleton.of(GEO);
        assertTrue(s.shownAtTimes("bullet_in_barrel"));
        assertTrue(s.shownAtTimes("shell_part"), "by what it is inside");
        assertFalse(s.shownAtTimes("handguard"));
        assertFalse(s.shownAtTimes("mag_standard"));
        // a bolt in a folder named for the cartridge and the bolt is the gun's own
        Skeleton bolt = Skeleton.of("""
                {"minecraft:geometry": [{"bones": [{"name": "root"}, {"name": "bullet_and_bolt", "parent": "root"},
                 {"name": "bolt", "parent": "bullet_and_bolt"}, {"name": "bullet_in_chamber",
                 "parent": "bullet_and_bolt"}]}]}""");
        assertFalse(bolt.shownAtTimes("bolt"));
        assertTrue(bolt.shownAtTimes("bullet_in_chamber"));
    }

    @Test
    void theNameMeantIsACloseOneAndNeverABoneNobodyPicks() {
        Skeleton s = Skeleton.of(GEO);
        assertEquals("bullet_in_barrel", s.meant("bullet_in_barel"));
        assertEquals("handguard", s.meant("handgaurd"), "two letters swapped");
        assertEquals("AWP_body", s.meant("awp_body"), "only the case");
        assertNull(s.meant("stock"), "nothing near");
        assertNull(s.meant("rot"), "root is close, and nobody means it");
        assertNull(s.meant("camra"));
    }

    @Test
    void aModelThatGoesRoundInACircleEnds() {
        Skeleton s = Skeleton.of("""
                {"minecraft:geometry": [{"bones": [{"name": "a", "parent": "b"}, {"name": "b", "parent": "a"}]}]}
                """);
        assertEquals(List.of("b", "a"), s.around("a"));
    }

    @Test
    void whatIsNoModelKnowsNothingAndSaysNothing() {
        assertSame(Skeleton.NONE, Skeleton.of(null));
        assertSame(Skeleton.NONE, Skeleton.of("not json {"));
        assertSame(Skeleton.NONE, Skeleton.of("[]"));
        assertSame(Skeleton.NONE, Skeleton.of("{\"minecraft:geometry\": [{\"bones\": 3}]}"));
        assertSame(Skeleton.NONE, Skeleton.of("{\"minecraft:geometry\": [{\"bones\": []}]}"));
        assertTrue(Skeleton.NONE.isEmpty());
        assertNull(Skeleton.NONE.meant("root"));
    }

    @Test
    void wordsAreCloseByAFewLetters() {
        assertEquals(0, Words.away("size", "size", 2));
        assertEquals(1, Words.away("sise", "size", 2));
        assertEquals(1, Words.away("szie", "size", 2), "a swap is one slip");
        assertEquals(1, Words.away("on_inspct", "on_inspect", 2));
        assertEquals(3, Words.away("grade", "material", 2), "far apart comes back as more than allowed");
        assertEquals("size", Words.meant("sise", List.of("spin", "size", "seated")));
        assertNull(Words.meant("at", List.of("item", "size")), "a short word needs to be very close");
        assertEquals("bob", Words.meant("bab", List.of("bob", "tilt")));
        assertEquals("a1", Words.meant("a3", List.of("a2", "a1")), "of two as close, the same one every time");
    }
}
