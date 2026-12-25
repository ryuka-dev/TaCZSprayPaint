package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.lwjgl.glfw.GLFWScrollCallback;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A mouse moved and pressed without one, for development checks: through what the game gave its window to call, so that
 * the game itself has it where it was moved to. The real pointer stays where it is; one that is moved over the window
 * meanwhile counts too, and {@link #moved} tells. All in the screen's own pixels. Not part of the mod's behaviour.
 */
final class DevMouse {
    private double x = Double.NaN;
    private double y = Double.NaN;

    void move(double toX, double toY) {
        Window window = window();
        x = toX * window.getScreenWidth() / window.getGuiScaledWidth();
        y = toY * window.getScreenHeight() / window.getGuiScaledHeight();
        with(w -> GLFW.glfwSetCursorPosCallback(w, null), GLFW::glfwSetCursorPosCallback,
                (GLFWCursorPosCallback moved) -> moved.invoke(window.getWindow(), x, y));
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
        with(w -> GLFW.glfwSetScrollCallback(w, null), GLFW::glfwSetScrollCallback,
                (GLFWScrollCallback turned) -> turned.invoke(window().getWindow(), 0, notches));
    }

    /** Whether the game has the mouse elsewhere than it was last put: someone moved the real one. */
    boolean moved() {
        var mouse = Minecraft.getInstance().mouseHandler;
        return !Double.isNaN(x) && (mouse.xpos() != x || mouse.ypos() != y);
    }

    private void button(int button, int action) {
        with(w -> GLFW.glfwSetMouseButtonCallback(w, null), GLFW::glfwSetMouseButtonCallback,
                (GLFWMouseButtonCallback pressed) -> pressed.invoke(window().getWindow(), button, action, 0));
    }

    private interface Put<T> {
        T put(long window, T callback);
    }

    /** What the window calls, taken out, put back, and called. */
    private static <T> void with(Function<Long, T> take, Put<T> put, Consumer<T> call) {
        long window = window().getWindow();
        T callback = take.apply(window);
        if (callback == null) {
            throw new IllegalStateException("the game does not listen for the mouse");
        }
        put.put(window, callback);
        call.accept(callback);
    }

    private static Window window() {
        return Minecraft.getInstance().getWindow();
    }
}
