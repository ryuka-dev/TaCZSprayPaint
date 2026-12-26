package io.github.ryukadev.taczspray.dev;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import io.github.ryukadev.taczspray.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The edits the development checks make, on the file as the loader writes it. */
class SettingsEditTest {
    @TempDir
    Path dir;

    /** The text of the file once the loader has read it, and written it when it was not there. */
    private String load() throws IOException {
        Path file = dir.resolve("settings.toml");
        CommentedFileConfig config = CommentedFileConfig.builder(file).sync().preserveInsertionOrder().autosave()
                .writingMode(WritingMode.REPLACE).build();
        config.load();
        Settings.SPEC.setConfig(config);
        return Files.readString(file);
    }

    @AfterEach
    void letGo() {
        Settings.SPEC.setConfig(null);
    }

    /** @return what stood there */
    private String edit(String section, String key, String value) throws IOException {
        SettingsEdit.Edited e = SettingsEdit.edited(load(), section, key, value);
        Files.writeString(dir.resolve("settings.toml"), e.text());
        load();
        return e.was();
    }

    @Test
    void theOneKeyIsReadAsItWasSetAndPutBack() throws IOException {
        String before = load();
        long price = Settings.unlockRules().price();
        long ten = Settings.unlockRules().tenPrice();
        String was = edit("unlock", "price", String.valueOf(price + 23));
        assertEquals(price + 23, Settings.unlockRules().price());
        assertEquals(ten, Settings.unlockRules().tenPrice());
        edit("unlock", "price", was);

        assertFalse(Settings.keepOriginal());
        was = edit("ten_pull", "keep_original", "true");
        assertTrue(Settings.keepOriginal());
        edit("ten_pull", "keep_original", was);

        assertTrue(Settings.wearShown());
        was = edit("wear", "show", "false");
        assertFalse(Settings.wearShown());
        edit("wear", "show", was);
        assertEquals(before, load());
    }

    @Test
    void aKeyOfAnotherSectionIsNotTaken() throws IOException {
        String text = load();
        assertThrows(IOException.class, () -> SettingsEdit.edited(text, "ten_pull", "price", "1"));
        assertThrows(IOException.class, () -> SettingsEdit.edited(text, "unlock", "on_unlock", "[]"));
        assertThrows(IOException.class, () -> SettingsEdit.edited(text, "no_such", "price", "1"));
    }
}
