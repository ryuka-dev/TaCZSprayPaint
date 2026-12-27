package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.SettingsForm;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.dev.settingsCheck=true} ({@code selftest.sh
 * <version> settings}): nothing is registered otherwise. The settings page, opened from the mod list's own button, at
 * 320 by 240.
 *
 * <ul>
 * <li>A mode the file has wrong is said to be, and stays in the file as it was written while other settings are
 * changed; so does everything else in both files, comments too.
 * <li>Leaving the page by Esc or Cancel writes nothing. A number out of range cannot be done with.
 * <li>The page is photographed in every language, from top to bottom ({@code taczspray-settings-<language>-<n>.png}).
 * </ul>
 * Lines start {@code [settings]}, verdicts {@code [check]}; then the game quits. Not part of the mod's behaviour.
 */
public final class SettingsCheck {
    public static final String PROPERTY = "taczspray.dev.settingsCheck";
    /** Ticks a page is up before its picture, and before the next. */
    private static final int LOOK = 4;

    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private Path owner;
    private Path mine;
    private final List<String> languages = new ArrayList<>();
    private String before;
    private String mineBefore;
    private int ticks = -1;
    private int waited;
    private int step;
    private int page;

    private SettingsCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        NeoForge.EVENT_BUS.addListener(new SettingsCheck()::tick);
    }

    private static Screen open(Minecraft mc) {
        ModContainer mod = ModList.get().getModContainerById(TaczSpray.MOD_ID).orElseThrow();
        Screen screen = IConfigScreenFactory.getForMod(mod.getModInfo()).map(f -> f.createScreen(mod, null))
                .orElse(null);
        mc.setScreen(screen);
        return screen;
    }

    private static List<AbstractWidget> controls(Screen screen) {
        List<AbstractWidget> out = new ArrayList<>();
        list(screen).children().forEach(row -> {
            for (GuiEventListener child : ((ContainerObjectSelectionList.Entry<?>) row).children()) {
                out.add((AbstractWidget) child);
            }
        });
        return out;
    }

    private static AbstractSelectionList<?> list(Screen screen) {
        return (AbstractSelectionList<?>) screen.children().stream().filter(c -> c instanceof AbstractSelectionList<?>)
                .findFirst().orElseThrow();
    }

    private static Button done(Screen screen) {
        return (Button) screen.children().stream().filter(c -> c instanceof Button b
                && b.getMessage().equals(CommonComponents.GUI_DONE)).findFirst().orElseThrow();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            return "unreadable: " + e;
        }
    }

    /** The lines one has and the other does not, "- " before and "+ " after. */
    private static Set<String> changed(String before, String after) {
        Set<String> a = new LinkedHashSet<>(List.of(before.split("\n")));
        Set<String> b = new LinkedHashSet<>(List.of(after.split("\n")));
        Set<String> out = new TreeSet<>();
        a.stream().filter(l -> !b.contains(l)).forEach(l -> out.add("- " + l.strip()));
        b.stream().filter(l -> !a.contains(l)).forEach(l -> out.add("+ " + l.strip()));
        return out;
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        if (ticks < 40 || --waited > 0) {
            return;
        }
        waited = LOOK;
        try {
            step(mc);
        } catch (RuntimeException | IOException e) {
            checks.check("step " + step + " did not throw", false, e);
            TaczSpray.LOG.error("[settings] step {}", step, e);
            end(mc);
        }
    }

    private void step(Minecraft mc) throws IOException {
        TaczSpray.LOG.info("[settings] step {}", step);
        switch (step++) {
            case 0 -> {
                Path config = mc.gameDirectory.toPath().resolve("config");
                owner = config.resolve(Settings.FILE);
                mine = config.resolve(PlayerSettings.FILE);
                mc.getWindow().setWindowed(640, 480);
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
                // as an owner who mistyped the mode has it; the loader reads it again by itself
                Files.writeString(owner, read(owner).replaceFirst("default_mode = .*", "default_mode = \"sprays\""),
                        StandardCharsets.UTF_8);
            }
            case 1 -> {
                if (Settings.pageDefaultMode().problem() != SettingsForm.Problem.BAD_IN_FILE && ticks < 600) {
                    step--;
                    return;
                }
                before = read(owner);
                mineBefore = read(mine);
                Screen screen = open(mc);
                checks.check("the mod list has a button for the page", screen != null, screen);
                checks.check("the page fits the smallest window", screen.width == 320 && screen.height == 240,
                        screen.width + "x" + screen.height);
                checks.check("seven settings", controls(screen).size() == 7, controls(screen).size());
                checks.check("a wrong mode shows as the default", ((CycleButton<?>) controls(screen).get(0)).getValue()
                        == io.github.ryukadev.taczspray.Mode.SPRAY, Settings.pageDefaultMode().problem());
            }
            case 2 -> {
                shot(mc, "wrong-mode");
                edit(mc.screen);
                mc.screen.onClose();
                checks.check("leaving the page writes nothing", read(owner).equals(before)
                        && read(mine).equals(mineBefore), changed(before, read(owner)));
                edit(open(mc));
                ((EditBox) controls(mc.screen).get(5)).setValue("5000");
                checks.check("a number out of range cannot be done with", !done(mc.screen).active, "5000");
                list(mc.screen).setScrollAmount(10_000);
            }
            case 3 -> {
                shot(mc, "out-of-range");
                ((EditBox) controls(mc.screen).get(5)).setValue("50");
                checks.check("one in range can", done(mc.screen).active, "50");
                done(mc.screen).onPress();
                checks.check("done closes the page", mc.screen == null, mc.screen);
            }
            case 4 -> {
                checks.check("only the setting changed is written, the wrong mode is left", changed(before, read(owner))
                        .equals(Set.of("- craft_cans = false", "+ craft_cans = true")), changed(before, read(owner)));
                Set<String> said = changed(mineBefore, read(mine));
                checks.check("only the number changed is written", said.size() == 2
                        && said.contains("+ painted_held_guns = 50"), said);
                languages.addAll(mc.getLanguageManager().getLanguages().keySet().stream()
                        .filter(l -> mc.getResourceManager().getResource(TaczSpray.id("lang/" + l + ".json")).isPresent())
                        .toList());
                checks.check("languages", languages.size() == 20, languages);
            }
            case 5 -> {
                if (languages.isEmpty()) {
                    end(mc);
                    return;
                }
                String language = languages.get(0);
                Language.inject(ClientLanguage.loadFrom(mc.getResourceManager(), List.of("en_us", language), false));
                open(mc);
                page = 0;
            }
            case 6 -> {
                shot(mc, languages.get(0) + "-" + page);
                AbstractSelectionList<?> list = list(mc.screen);
                double at = list.getScrollAmount();
                list.setScrollAmount(at + 168);
                page++;
                if (list.getScrollAmount() > at) {
                    step--;
                } else {
                    languages.remove(0);
                    step = 5;
                }
            }
            default -> end(mc);
        }
    }

    /** Turns crafting cans on, the second setting. */
    private static void edit(Screen screen) {
        ((CycleButton<?>) controls(screen).get(1)).onPress();
    }

    private void end(Minecraft mc) {
        checks.summary();
        step = 100;
        waited = 1000;
        mc.stop();
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "taczspray-settings-" + name + ".png", mc.getMainRenderTarget(), c -> { });
    }
}
