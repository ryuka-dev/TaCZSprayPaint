package io.github.ryukadev.taczspray.client;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * The keys already down when a screen opened (sneak, a movement key): a key held down keeps sending presses, so those
 * would count as pressed in the screen at once. They count only after being let go. And of the keys pressed since, which
 * presses are the first: the game tells a screen of a held key's repeats as of any press.
 */
public final class HeldKeys {
    /** GLFW's key codes, as ranges: asking GLFW about a code it does not define reports an error. */
    private static final int[][] KEYS = {{32, 32}, {39, 39}, {44, 57}, {59, 59}, {61, 61}, {65, 93}, {96, 96},
            {161, 162}, {256, 269}, {280, 284}, {290, 314}, {320, 336}, {340, 348}};
    /** Null: the keyboard. */
    @Nullable
    private static IntPredicate source;
    private final Set<Integer> held = new HashSet<>();
    private final Set<Integer> pressed = new HashSet<>();

    /** Development checks press keys the keyboard knows nothing of: they say which are down. Null for the keyboard. */
    public static void source(@Nullable IntPredicate down) {
        source = down;
    }

    static HeldKeys now() {
        HeldKeys keys = new HeldKeys();
        long window = Minecraft.getInstance().getWindow().getWindow();
        IntPredicate down = source != null ? source : k -> GLFW.glfwGetKey(window, k) == GLFW.GLFW_PRESS;
        for (int[] range : KEYS) {
            for (int k = range[0]; k <= range[1]; k++) {
                if (down.test(k)) {
                    keys.held.add(k);
                }
            }
        }
        return keys;
    }

    /** A press in the screen that counts: not a key still held from before it opened. */
    boolean fresh(int key) {
        return !held.contains(key);
    }

    /**
     * Whether this press is the key going down in this screen: neither held from before it opened nor repeated. To be
     * asked once a press, which it takes note of.
     */
    boolean first(int key) {
        return fresh(key) && pressed.add(key);
    }

    void released(int key) {
        held.remove(key);
        pressed.remove(key);
    }
}
