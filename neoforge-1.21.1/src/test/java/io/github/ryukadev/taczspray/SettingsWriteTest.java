package io.github.ryukadev.taczspray;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ConfigTracker;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the settings page writes, through the loader's own config on real files, opened as the loader opens them. */
class SettingsWriteTest {
    @TempDir
    static Path game;
    private final ConfigTracker tracker = new ConfigTracker();

    /** The loader keeps a file of its own, and would watch the folder for changes, which then could not be deleted. */
    @BeforeAll
    static void loader() {
        FMLPaths.loadAbsolutePaths(game);
        FMLConfig.load();
        FMLConfig.updateConfig(FMLConfig.ConfigValue.DISABLE_CONFIG_WATCHER, true);
    }

    private void open() {
        tracker.loadConfigs(ModConfig.Type.COMMON, game);
        tracker.loadConfigs(ModConfig.Type.CLIENT, game);
    }

    @AfterEach
    void letGo() {
        tracker.unloadConfigs(ModConfig.Type.COMMON);
        tracker.unloadConfigs(ModConfig.Type.CLIENT);
    }

    /** This mod as the loader knows it, with nobody listening. */
    private static ModContainer mod() {
        IModInfo info = (IModInfo) Proxy.newProxyInstance(IModInfo.class.getClassLoader(), new Class<?>[]{IModInfo.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getModId", "getNamespace" -> TaczSpray.MOD_ID;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return new ModContainer(info) {
            @Override
            public IEventBus getEventBus() {
                return null;
            }
        };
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
        ModContainer mod = mod();
        tracker.registerConfig(ModConfig.Type.COMMON, Settings.SPEC, mod, "settings.toml");
        tracker.registerConfig(ModConfig.Type.CLIENT, PlayerSettings.SPEC, mod, "client.toml");
        open();
        Path settings = game.resolve("settings.toml");
        Path client = game.resolve("client.toml");
        // an owner's edits, two of them wrong: the page may not put either right
        List<String> edited = Files.readAllLines(settings).stream()
                .map(l -> l.strip().startsWith("default_mode =") ? "\tdefault_mode = \"sprays\""
                        : l.strip().startsWith("price =") ? "\tprice = \"many\""
                        : l.strip().startsWith("spray_can =") ? "\tspray_can = \"false\"" : l).toList();
        letGo();
        Files.write(settings, edited);
        open();
        List<String> before = Files.readAllLines(settings);
        assertEquals(edited, before, "a wrong value is not put right by the loader");
        assertFalse(Settings.craftable("spray_can", Mode.SPRAY), "a no in quotes, which the loader has nothing against");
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
