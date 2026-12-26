package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WordsTest {
    private static final String KEY = "pack.type.pistol.name";

    /** A language whose file has a name blank, or not at all, does not leave a tab or a heading without one. */
    @Test
    void aNameNobodyGaveIsAnotherOne() {
        assertEquals("Pistole", Words.or("Pistole", KEY, () -> {
            throw new AssertionError("not asked for");
        }, "pistol"));
        assertEquals("Pistol", Words.or("", KEY, () -> "Pistol", "pistol"));
        assertEquals("Pistol", Words.or(" ", KEY, () -> "Pistol", "pistol"));
        assertEquals("Pistol", Words.or(KEY, KEY, () -> "Pistol", "pistol"));
        assertEquals("pistol", Words.or(KEY, KEY, () -> null, "pistol"));
        assertEquals("pistol", Words.or("", KEY, () -> "", "pistol"));
    }
}
