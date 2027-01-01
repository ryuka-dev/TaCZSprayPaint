package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.ryukadev.taczspray.JoinHints;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.ModeFile;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ui.Texts;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * The key that opens {@link FinishesScreen}, and closes it. In spray mode, where there is no such screen, it says so,
 * and to those who may change the mode where that is done.
 *
 * <p>Told by the press itself, not by the game's count of a key's clicks: held down, a key goes on clicking, and would
 * open again the screen it just closed.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class FinishesKey {
    static final KeyMapping KEY = new KeyMapping(JoinHints.FINISHES_KEY, KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, "key.category.taczspray");
    /** Permission level of whoever may change the mode: the game's for its own commands. */
    private static final int MAY_CHANGE = 2;
    /** Whether a screen was open as a mouse button went down. */
    private static boolean onScreen;

    private FinishesKey() {
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (event.getAction() == GLFW.GLFW_PRESS) {
            pressed(InputConstants.getKey(event.getKey(), event.getScanCode()));
        }
    }

    @SubscribeEvent
    public static void mouseDown(InputEvent.MouseButton.Pre event) {
        onScreen = Minecraft.getInstance().screen != null;
    }

    /** Told after the screen was, whatever it did: a press that closed it is not to open it again. */
    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        if (event.getAction() == GLFW.GLFW_PRESS && !onScreen) {
            pressed(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
        }
    }

    private static void pressed(InputConstants.Key key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.getOverlay() != null || !KEY.isActiveAndMatches(key) || mc.player == null
                || !mc.player.isAlive() || !ClientCatalog.known()) {
            return;
        }
        if (ClientCatalog.mode() == Mode.UNLOCK) {
            FinishesScreen.open();
        } else if (!shared(mc)) {
            sprayMode(mc);
        }
    }

    /**
     * Whether something else is on the key as well, as a minimap's list of waypoints may be: in spray mode, where the
     * key has nothing to open, the press was most likely for that, and nothing is said.
     */
    private static boolean shared(Minecraft mc) {
        for (KeyMapping other : mc.options.keyMappings) {
            if (other != KEY && KEY.same(other)) {
                return true;
            }
        }
        return false;
    }

    private static void sprayMode(Minecraft mc) {
        mc.player.displayClientMessage(Component.translatable(Texts.SPRAY_WORLD), true);
        if (mc.player.hasPermissions(MAY_CHANGE)) {
            String folder = mc.hasSingleplayerServer()
                    ? mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize().toString() : "<world>";
            mc.player.displayClientMessage(Component.translatable(Texts.SPRAY_ADMIN,
                    folder + "/" + TaczSpray.MOD_ID + "/" + ModeFile.NAME), false);
        }
    }

    /** Whether this is the key, in a screen; the modifiers are the event's. */
    static boolean is(int key, int scanCode, int modifiers) {
        return KEY.matches(key, scanCode) && held(KEY.getKeyModifier(), modifiers);
    }

    /** The same, for one that is on the mouse; never the button everything is pressed with. */
    static boolean isMouse(int button) {
        return button != GLFW.GLFW_MOUSE_BUTTON_LEFT && KEY.matchesMouse(button);
    }

    private static boolean held(KeyModifier modifier, int modifiers) {
        int control = Minecraft.ON_OSX ? GLFW.GLFW_MOD_SUPER : GLFW.GLFW_MOD_CONTROL;
        return switch (modifier) {
            case CONTROL -> (modifiers & control) != 0;
            case SHIFT -> (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
            case ALT -> (modifiers & GLFW.GLFW_MOD_ALT) != 0;
            case NONE -> true;
        };
    }
}
