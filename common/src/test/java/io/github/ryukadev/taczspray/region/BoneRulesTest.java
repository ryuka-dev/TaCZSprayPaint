package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoneRulesTest {
    private static final JsonObject GUN = JsonParser.parseString("{\"bones\": ["
            + "{\"name\": \"root\"},"
            + "{\"name\": \"body\", \"parent\": \"root\"},"
            + "{\"name\": \"LeftHand\", \"parent\": \"root\"},"
            + "{\"name\": \"finger\", \"parent\": \"LeftHand\"},"
            + "{\"name\": \"mag_standard\", \"parent\": \"body\"},"
            + "{\"name\": \"bullet_in_mag\", \"parent\": \"mag_standard\"},"
            + "{\"name\": \"mag_extended_1\", \"parent\": \"body\"},"
            + "{\"name\": \"round\", \"parent\": \"mag_extended_1\"},"
            + "{\"name\": \"sight_illuminated\", \"parent\": \"body\"},"
            + "{\"name\": \"mount\", \"parent\": \"body\"},"
            + "{\"name\": \"loose\", \"parent\": \"\"}"
            + "]}").getAsJsonObject();

    @Test
    void neverTakesTheHandsAndCartridges() {
        assertEquals(Set.of("LeftHand", "finger", "bullet_in_mag"), BoneRules.hidden(GUN, BoneRules.NEVER));
    }

    @Test
    void hiddenAlsoTakesTheLongerMagazines() {
        assertEquals(Set.of("LeftHand", "finger", "bullet_in_mag", "mag_extended_1", "round"),
                BoneRules.hidden(GUN, BoneRules.HIDDEN));
        assertEquals(Set.of("sight_illuminated"), BoneRules.hidden(GUN, BoneRules.UNPAINTED));
        assertEquals(Set.of("mount"), BoneRules.hidden(GUN, BoneRules.WITH_ATTACHMENT));
    }

    @Test
    void subtree() {
        assertEquals(Set.of("mag_standard", "bullet_in_mag"), BoneRules.subtree(GUN, List.of(BoneRules.MAG_STANDARD)));
        assertEquals(Set.of("loose"), BoneRules.subtree(GUN, List.of("loose")));
        assertTrue(BoneRules.subtree(GUN, List.of("root")).containsAll(Set.of("body", "round", "finger")));
        assertFalse(BoneRules.subtree(GUN, List.of("root")).contains("loose"));
        assertThrows(BadModelException.class, () -> BoneRules.subtree(GUN, List.of("stock")));
    }

    /** A search, not a whole-name match; case ignored. */
    @Test
    void namesAsTheGeneratorMatched() {
        assertTrue(BoneRules.matches(BoneRules.NEVER, "Bullet_chamber"));
        assertFalse(BoneRules.matches(BoneRules.NEVER, "chamber_bullet"));
        assertTrue(BoneRules.matches(BoneRules.NEVER, "sight_pos"));
        assertTrue(BoneRules.matches(BoneRules.HIDDEN, "big_extended_mag_2"));
        assertFalse(BoneRules.matches(BoneRules.WITH_ATTACHMENT, "mount_rail"));
        assertTrue(BoneRules.matches(BoneRules.UNPAINTED, "ROCKET_head"));
        assertEquals(3, BoneRules.MAG_LEVELS.size());
        // $ as Python's: at the end, or before a final "\n" only
        assertTrue(BoneRules.matches(BoneRules.NEVER, "sight_pos\n"));
        assertFalse(BoneRules.matches(BoneRules.NEVER, "sight_pos\r"));
        assertFalse(BoneRules.matches(BoneRules.NEVER, "LeftHand\u0085"));
        assertFalse(BoneRules.matches(BoneRules.NEVER, "LeftHand\u2028"));
    }

    @Test
    void noneWhenTheRuleTakesNone() {
        JsonObject plain = JsonParser.parseString("{\"bones\": [{\"name\": \"a\"}]}").getAsJsonObject();
        assertTrue(BoneRules.hidden(plain, BoneRules.HIDDEN).isEmpty());
    }
}
