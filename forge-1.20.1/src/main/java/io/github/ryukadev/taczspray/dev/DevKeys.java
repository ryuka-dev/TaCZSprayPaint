package io.github.ryukadev.taczspray.dev;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCharModsCallback;

import java.util.Set;
import java.util.TreeSet;

/**
 * Keys pressed without a keyboard, for development checks: each goes in where the game takes what its window tells it,
 * so that whatever stands between the keyboard and a screen (the keys the game itself answers to, the mod's own, the
 * loader's events, a key held down) has its part as with a player's. GLFW does not know of them: what is down is here
 * for whoever has to ask ({@link #isDown}). Not part of the mod's behaviour.
 */
final class DevKeys {
    private final Set<Integer> down = new TreeSet<>();

    boolean isDown(int key) {
        return down.contains(key);
    }

    void down(int key) {
        down.add(key);
        send(key, GLFW.GLFW_PRESS);
    }

    void up(int key) {
        down.remove(key);
        send(key, GLFW.GLFW_RELEASE);
    }

    /** As the window goes on telling of a key held down. */
    void repeat(int key) {
        if (!isDown(key)) {
            throw new IllegalStateException("key " + key + " is not down");
        }
        send(key, GLFW.GLFW_REPEAT);
    }

    /** Down and up again, with these held meanwhile. */
    void press(int key, int... with) {
        for (int w : with) {
            down(w);
        }
        down(key);
        up(key);
        for (int w : with) {
            up(w);
        }
    }

    /** Letters, digits and spaces typed: each key's press and the letter it writes, as a keyboard has both. */
    void type(String text) {
        long window = window();
        for (char c : text.toCharArray()) {
            int key = Character.toUpperCase(c);
            if (!(key >= 'A' && key <= 'Z' || key >= '0' && key <= '9' || key == ' ')) {
                throw new IllegalArgumentException("no key known for " + c);
            }
            down(key);
            // the game keeps no way in for a letter but the one it gave the window
            GLFWCharModsCallback typed = GLFW.glfwSetCharModsCallback(window, null);
            if (typed == null) {
                throw new IllegalStateException("the game does not listen for letters");
            }
            GLFW.glfwSetCharModsCallback(window, typed);
            typed.invoke(window, c, modifiers());
            up(key);
        }
    }

    void releaseAll() {
        for (int key : Set.copyOf(down)) {
            up(key);
        }
    }

    private void send(int key, int action) {
        Minecraft.getInstance().keyboardHandler.keyPress(window(), key, GLFW.glfwGetKeyScancode(key), action, modifiers());
    }

    private int modifiers() {
        return (isDown(GLFW.GLFW_KEY_LEFT_SHIFT) ? GLFW.GLFW_MOD_SHIFT : 0)
                | (isDown(GLFW.GLFW_KEY_LEFT_CONTROL) ? GLFW.GLFW_MOD_CONTROL : 0)
                | (isDown(GLFW.GLFW_KEY_LEFT_ALT) ? GLFW.GLFW_MOD_ALT : 0);
    }

    private static long window() {
        return Minecraft.getInstance().getWindow().getWindow();
    }
}
