package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;

/**
 * What a player changes in the options, changed at once and between two frames, for development checks: how large
 * everything is drawn, whatever size the window itself has (it then shows a part of it), and the language. Not part of
 * the mod's behaviour.
 */
final class DevWindow {
    private DevWindow() {
    }

    /** @throws IllegalStateException when the game does not take that scale for that size */
    static void size(int width, int height, int guiScale) {
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        // the size first: the option refuses a scale too large for the size the window has at the time, and says nothing
        window.setWidth(width);
        window.setHeight(height);
        mc.options.guiScale().set(guiScale);
        mc.resizeDisplay();
        if (!is(width, height, guiScale)) {
            throw new IllegalStateException("not " + width + "x" + height + " at scale " + guiScale + ": "
                    + window.getWidth() + "x" + window.getHeight() + " at " + window.getGuiScale());
        }
    }

    /** Whether it still is: the window's own size counts again as soon as that is changed. */
    static boolean is(int width, int height, int guiScale) {
        Window window = Minecraft.getInstance().getWindow();
        return window.getWidth() == width && window.getHeight() == height && window.getGuiScale() == guiScale;
    }

    /** The texts alone are read again, none of the rest of the resources. */
    static void language(String code) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getLanguageManager().getLanguage(code) == null) {
            throw new IllegalArgumentException("the game has no language " + code);
        }
        mc.options.languageCode = code;
        mc.getLanguageManager().setSelected(code);
        mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
    }

    static String language() {
        return Minecraft.getInstance().getLanguageManager().getSelected();
    }

    /** The font with every letter of Unicode for everything, and so other widths. The game measures the window again. */
    static void unicodeFont(boolean on) {
        Minecraft.getInstance().options.forceUnicodeFont().set(on);
    }
}
