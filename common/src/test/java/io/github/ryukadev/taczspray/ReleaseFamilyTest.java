package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseFamilyTest {
    private static final List<String> ALL = List.of("1.1.6", "1.1.7", "1.1.8", "1.2");

    @Test
    void eachReleaseGetsItsOwnFamily() {
        assertEquals("1.1.6", ReleaseFamily.choose(ALL, "1.1.6"));
        assertEquals("1.1.7", ReleaseFamily.choose(ALL, "1.1.7"));
        assertEquals("1.1.8", ReleaseFamily.choose(ALL, "1.1.8"));
        assertEquals("1.2", ReleaseFamily.choose(ALL, "1.2.0"));
    }

    @Test
    void aNewerReleaseTakesTheNewestFamilyBeforeIt() {
        assertEquals("1.2", ReleaseFamily.choose(ALL, "1.2.1"));
        assertEquals("1.2", ReleaseFamily.choose(ALL, "1.3.0"));
        // a family runs until the next key: releases between keys share the older one
        assertEquals("1.1.6", ReleaseFamily.choose(List.of("1.1.6", "1.2"), "1.1.8"));
    }

    @Test
    void aGunTheInstalledReleaseLacksHasNoFamily() {
        // the Taurus 500 came with 1.1.8: its texels start there
        assertNull(ReleaseFamily.choose(List.of("1.1.8", "1.2"), "1.1.7"));
        assertNull(ReleaseFamily.choose(ALL, "1.1.5"));
    }

    @Test
    void versionStringsGiveTheirNumbers() {
        assertEquals("1.1.8", ReleaseFamily.numbers("1.1.8-hotfix2"));
        assertEquals("1.2.0", ReleaseFamily.numbers("1.2.0-hotfix"));
        assertEquals("1.2.0.1", ReleaseFamily.numbers("1.2.0.1"));
        assertEquals("0", ReleaseFamily.numbers("hotfix"));
        assertEquals("1.2", ReleaseFamily.choose(ALL, ReleaseFamily.numbers("1.2.0.1")));
    }

    @Test
    void versionsCompareByNumber() {
        assertEquals(0, ReleaseFamily.compare("1.2", "1.2.0"));
        assertTrue(ReleaseFamily.compare("1.1.10", "1.1.9") > 0);
        assertTrue(ReleaseFamily.compare("1.1.8", "1.2") < 0);
    }
}
