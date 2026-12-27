package io.github.ryukadev.taczspray;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import net.minecraftforge.common.ForgeConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the settings page writes, through the loader's own config on real files, opened as the loader opens them. */
class SettingsWriteTest {
    @TempDir
    Path dir;

    private Path open(ForgeConfigSpec spec, String name) {
        Path file = dir.resolve(name);
        CommentedFileConfig config = CommentedFileConfig.builder(file).sync().preserveInsertionOrder().autosave()
                .writingMode(WritingMode.REPLACE).build();
        config.load();
        spec.setConfig(config);
        SettingsFile.keep(spec);
        files.put(spec == Settings.SPEC ? Settings.FILE : PlayerSettings.FILE, config);
        return file;
    }

    private final Map<String, CommentedFileConfig> files = new HashMap<>();
    private final Function<String, CommentedFileConfig> games = SettingsFile.loaded;

    @BeforeEach
    void ownFiles() {
        SettingsFile.loaded = files::get;
    }

    @AfterEach
    void letGo() {
        SettingsFile.loaded = games;
        Settings.SPEC.setConfig(null);
        PlayerSettings.SPEC.setConfig(null);
    }

    private static SettingsForm form() {
        return new SettingsForm(Settings.pageDefaultMode(), Settings.pageCraftCans(), Settings.pageWear(),
                PlayerSettings.pageGlass(), PlayerSettings.pageDisplayGuns(), PlayerSettings.pageHeldGuns(),
                PlayerSettings.pageCloseWhenHurt());
    }

    /** The lines that are not the same, each file's by itself. */
    private static List<String> changed(List<String> before, List<String> after) {
        assertEquals(before.size(), after.size());
        List<String> out = new ArrayList<>();
        for (int i = 0; i < before.size(); i++) {
            if (!before.get(i).equals(after.get(i))) {
                out.add(after.get(i).strip());
            }
        }
        return out;
    }

    @Test
    void onlyWhatWasPickedChangesInTheFiles() throws IOException {
        Path settings = open(Settings.SPEC, "settings.toml");
        Path client = open(PlayerSettings.SPEC, "client.toml");
        // an owner's edits, two of them wrong: the page may not put either right
        List<String> edited = Files.readAllLines(settings).stream()
                .map(l -> l.strip().startsWith("default_mode =") ? "\tdefault_mode = \"sprays\""
                        : l.strip().startsWith("price =") ? "\tprice = \"many\"" : l).toList();
        Files.write(settings, edited);
        open(Settings.SPEC, "settings.toml");
        List<String> before = Files.readAllLines(settings);
        assertEquals(edited, before, "a wrong value is not put right by the loader");
        List<String> clientBefore = Files.readAllLines(client);

        SettingsForm form = form();
        assertEquals(SettingsForm.Problem.BAD_IN_FILE, form.defaultMode().problem());
        assertTrue(Settings.write(form) && PlayerSettings.write(form));
        assertEquals(before, Files.readAllLines(settings));

        form.craftCans().set(true);
        form.heldGuns().set(50);
        assertTrue(Settings.write(form) && PlayerSettings.write(form));
        assertEquals(List.of("craft_cans = true"), changed(before, Files.readAllLines(settings)));
        assertEquals(List.of("painted_held_guns = 50"), changed(clientBefore, Files.readAllLines(client)));
        assertEquals(50, PlayerSettings.paintedHeldGuns());

        SettingsForm again = form();
        again.defaultMode().set(Mode.UNLOCK);
        again.wear().set(false);
        assertTrue(Settings.write(again));
        assertEquals(List.of("show = false", "default_mode = \"unlock\"", "craft_cans = true"),
                changed(before, Files.readAllLines(settings)));
        assertEquals(Mode.UNLOCK, Settings.defaultMode());
    }

    private static void edit(Path file, String key, String value) throws IOException {
        List<String> lines = Files.readAllLines(file);
        assertEquals(1, lines.stream().filter(l -> l.strip().startsWith(key + " =")).count(), key);
        Files.write(file, lines.stream().map(l -> l.strip().startsWith(key + " =")
                ? l.substring(0, l.indexOf('=')) + "= " + value : l).toList());
    }

    /** Nothing tells the game of the edit here, as when its watcher passes over one. */
    @Test
    void anEditByHandIsTakenUpAndNotWrittenOver() throws IOException {
        Path settings = open(Settings.SPEC, "settings.toml");
        edit(settings, "price", "7");
        assertEquals(100, Settings.unlockRules().price());
        assertTrue(SettingsFile.readAgain(Settings.FILE, Settings.SPEC));
        assertEquals(7, Settings.unlockRules().price());

        SettingsForm form = form();
        edit(settings, "price", "8");
        form.wear().set(false);
        form.craftCans().set(true);
        List<String> before = Files.readAllLines(settings);
        assertTrue(Settings.write(form));
        assertEquals(List.of("show = false", "craft_cans = true"), changed(before, Files.readAllLines(settings)));
        assertEquals(8, Settings.unlockRules().price());
        assertFalse(Settings.wearShown());
    }

    /** ... and what was not asked for before stays too: old draw logs are cleaned up by it a day later. */
    @Test
    void aFileWithAMistakeChangesNothingAndIsLeftAlone() throws IOException {
        Path settings = open(Settings.SPEC, "settings.toml");
        edit(settings, "keep_days", "0");
        edit(settings, "price", "7");
        assertTrue(SettingsFile.readAgain(Settings.FILE, Settings.SPEC));

        for (String text : List.of("[crafting]\nspray_can = false\n[odds\n", "")) {
            Files.writeString(settings, text);
            // the game's watcher reads it first, over what is loaded
            if (text.isEmpty()) {
                files.get(Settings.FILE).load();
            } else {
                assertThrows(RuntimeException.class, () -> files.get(Settings.FILE).load());
            }
            assertFalse(SettingsFile.readAgain(Settings.FILE, Settings.SPEC));
            assertEquals(0, Settings.drawLogLimits().keepDays());
            assertEquals(7, Settings.unlockRules().price());
            SettingsForm form = form();
            form.wear().set(false);
            assertFalse(Settings.write(form));
            assertEquals(text, Files.readString(settings));
        }
    }

    @Test
    void aFileThatIsGoneIsWrittenWhole() throws IOException {
        Path settings = open(Settings.SPEC, "settings.toml");
        List<String> before = Files.readAllLines(settings);
        Files.delete(settings);
        assertTrue(SettingsFile.readAgain(Settings.FILE, Settings.SPEC));
        SettingsForm form = form();
        form.craftCans().set(true);
        assertTrue(Settings.write(form));
        assertEquals(List.of("craft_cans = true"), changed(before, Files.readAllLines(settings)));
    }

    @Test
    void aFileThatCouldNotBeWrittenOnceIsReadAndWrittenAfterwards() throws IOException {
        Path settings = open(Settings.SPEC, "settings.toml");
        List<String> before = Files.readAllLines(settings);
        SettingsForm form = form();
        form.wear().set(false);
        assertTrue(settings.toFile().setWritable(false));
        assertFalse(Settings.write(form));
        assertTrue(Settings.wearShown());
        assertTrue(settings.toFile().setWritable(true));
        assertEquals(before, Files.readAllLines(settings));

        edit(settings, "price", "7");
        assertTrue(SettingsFile.readAgain(Settings.FILE, Settings.SPEC));
        assertEquals(7, Settings.unlockRules().price());
        assertTrue(Settings.write(form));
        assertFalse(Settings.wearShown());
    }

    /** The loader has nothing against them. */
    @Test
    void aYesOrNoInQuotesIsOne() throws IOException {
        Path settings = open(Settings.SPEC, "settings.toml");
        Path client = open(PlayerSettings.SPEC, "client.toml");
        edit(settings, "spray_can", "\"false\"");
        edit(settings, "paint_remover", "\"True\"");
        edit(client, "see_through_glass", "\"false\"");
        assertTrue(SettingsFile.readAgain(Settings.FILE, Settings.SPEC));
        assertTrue(SettingsFile.readAgain(PlayerSettings.FILE, PlayerSettings.SPEC));
        assertFalse(Settings.craftable("spray_can", Mode.SPRAY));
        assertTrue(Settings.craftable("paint_remover", Mode.SPRAY));
        assertFalse(PlayerSettings.seeThroughGlass());
    }
}
