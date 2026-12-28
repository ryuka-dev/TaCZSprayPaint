package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.lwjgl.glfw.GLFWScrollCallback;

/**
 * A mouse moved and pressed without one, for development checks: through what the game gave its window to call, so that
 * the game itself has it where it was moved to. The real one does nothing in the game from {@link #take} on: a window
 * that comes to the front, or one opened over a pointer that lies there, has it told of moves too, which no hand made,
 * and a hand would make other pictures. All in the screen's own pixels. Not part of the mod's behaviour.
 */
final class DevMouse {
    private GLFWCursorPosCallback moved;
    private GLFWMouseButtonCallback pressed;
    private GLFWScrollCallback turned;
    private int keptOut;

    /** From now on the game is only told of this mouse. Game thread. */
    void take() {
        long w = window().getWindow();
        // where the real one is moved to is nothing to count: the game puts it in the middle itself
        moved = theirs(GLFW.glfwSetCursorPosCallback(w, null));
        pressed = theirs(GLFW.glfwSetMouseButtonCallback(w, (at, button, action, with) -> keptOut++));
        turned = theirs(GLFW.glfwSetScrollCallback(w, (at, across, up) -> keptOut++));
    }

    private static <T> T theirs(T callback) {
        if (callback == null) {
            throw new IllegalStateException("the game does not listen for the mouse");
        }
        return callback;
    }

    /** How often the real one was pressed, let go of or turned over the window meanwhile. */
    int keptOut() {
        return keptOut;
    }

    void move(double toX, double toY) {
        Window window = window();
        moved.invoke(window.getWindow(), toX * window.getScreenWidth() / window.getGuiScaledWidth(),
                toY * window.getScreenHeight() / window.getGuiScaledHeight());
    }

    void click(double atX, double atY) {
        move(atX, atY);
        press(GLFW.GLFW_MOUSE_BUTTON_LEFT);
    }

    /** A button pressed and let go where the mouse is. */
    void press(int button) {
        button(button, GLFW.GLFW_PRESS);
        button(button, GLFW.GLFW_RELEASE);
    }

    void wheel(double atX, double atY, double notches) {
        move(atX, atY);
        turned.invoke(window().getWindow(), 0, notches);
    }

    /** Pressed and held where the mouse is, until {@link #up}. */
    void down(int button) {
        button(button, GLFW.GLFW_PRESS);
    }

    void up(int button) {
        button(button, GLFW.GLFW_RELEASE);
    }

    private void button(int button, int action) {
        pressed.invoke(window().getWindow(), button, action, 0);
    }

    private static Window window() {
        return Minecraft.getInstance().getWindow();
    }
}
