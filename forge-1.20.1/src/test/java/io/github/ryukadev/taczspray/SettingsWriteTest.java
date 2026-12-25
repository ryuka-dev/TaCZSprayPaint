package io.github.ryukadev.taczspray;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import net.minecraftforge.common.ForgeConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        return file;
    }

    @AfterEach
    void letGo() {
        Settings.SPEC.setConfig(null);
        PlayerSettings.SPEC.setConfig(null);
    }

    private static SettingsForm form() {
        return new SettingsForm(Settings.pageDefaultMode(), Settings.pageCraftCans(), Settings.pageWear(),
                PlayerSettings.pageGlass(), PlayerSettings.pageDisplayGuns(), PlayerSettings.pageHeldGuns());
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
}
