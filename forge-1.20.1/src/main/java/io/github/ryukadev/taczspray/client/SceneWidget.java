package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.ui.Node;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * One {@link Node} as the game knows such things: what a narrator reads and a controller mod steers by. It draws nothing
 * and is pressed by nobody: {@link SceneScreen} does both for the whole scene. It is always active, whether or not
 * pressing it does anything, or nobody would be told why it does not.
 */
final class SceneWidget extends AbstractWidget {
    private final SceneScreen screen;
    private Node node;

    SceneWidget(SceneScreen screen, Node node) {
        super(0, 0, 0, 0, Component.empty());
        this.screen = screen;
        show(node);
    }

    /** The same thing as it is in the scene now. */
    void show(Node now) {
        node = now;
        width = Math.round(now.w());
        height = Math.round(now.h());
        setMessage(Component.literal(now.speech()));
    }

    @Override
    public int getX() {
        return Math.round(node.x());
    }

    @Override
    public int getY() {
        return Math.round(node.moving() ? node.y() - screen.scrolled() : node.y());
    }

    @Override
    public boolean isActive() {
        return screen.seen(node);
    }

    @Override
    public NarrationPriority narrationPriority() {
        return isFocused() ? NarrationPriority.FOCUSED
                : screen.looksAt(node) ? NarrationPriority.HOVERED : NarrationPriority.NONE;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, getMessage());
        if (!node.why().isEmpty()) {
            out.add(NarratedElementType.HINT, Component.literal(node.why()));
        } else if (node.role() != Node.Role.LINE) {
            out.add(NarratedElementType.USAGE, Component.translatable(isFocused()
                    ? "narration.button.usage.focused" : "narration.button.usage.hovered"));
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return false;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }
}
