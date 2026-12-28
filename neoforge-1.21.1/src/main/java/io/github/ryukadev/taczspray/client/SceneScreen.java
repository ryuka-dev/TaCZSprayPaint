package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.ui.Layers;
import io.github.ryukadev.taczspray.client.ui.Node;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.Scene;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import io.github.ryukadev.taczspray.client.ui.Sweep;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.navigation.ScreenDirection;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A screen worked out as a {@link Scene}: draws it, and tells whoever plays it what the player does. What has the focus
 * is the player's of the scene to say; the game's own focus only follows it. A screen may have no scene yet, or none any
 * more ({@link #play} null): it then draws and answers keys by itself.
 *
 * <p>Taking damage closes it, and so does death; the world never pauses behind it, or a server in the same game would
 * answer nothing.
 */
public abstract class SceneScreen extends Screen implements ScenePainter.Parts, DrawsGuns {
    /** Who plays a scene. Times are {@link Util#getMillis}. */
    interface Play {
        Scene scene();

        /** What is drawn now, in order; the same list while that is the same. */
        List<Op> drawn();

        @Nullable
        Node focused();

        @Nullable
        Node looked();

        @Nullable
        String takeSaid();

        /** Looks at what has changed in the game. */
        void update(long now);

        void point(double x, double y, long now);

        boolean click(double x, double y, long now);

        boolean go(Sweep.Way way, long now);

        @Nullable
        Node toward(Sweep.Way way);

        void focus(String key, long now);

        boolean press(boolean first, long now);

        default int scroll() {
            return 0;
        }

        default boolean page(int by, long now) {
            return false;
        }

        default boolean wheel(double notches, long now) {
            return false;
        }
    }

    private HeldKeys held = HeldKeys.now();
    /** By the nodes' keys, in the scene's order. */
    private Map<String, AbstractWidget> widgets = Map.of();
    @Nullable
    private Scene shown;
    private final Layers layers = new Layers(Minecraft.getInstance().font::width);
    private boolean following;
    /** Something was read out that the focus is not to talk over, until the player does something. */
    private boolean spoke;
    private int lastHurt = -1;
    @Nullable
    private Node tipOf;
    private List<FormattedCharSequence> tip = List.of();

    SceneScreen(Component title) {
        super(title);
    }

    /** Null while there is no scene. */
    @Nullable
    protected abstract Play play();

    /** Closes the screen, whatever is open in it: damage, death. */
    protected abstract void leave();

    /** Whether damage closes it. Death always does. */
    protected boolean closesWhenHurt() {
        return true;
    }

    /** Whether what it shows is gone from the game; asked every tick. */
    protected boolean over() {
        return false;
    }

    /** The widget to type into for a node that is a field; only for a screen whose scenes have one. */
    @Nullable
    protected EditBox field(Node node) {
        return null;
    }

    /** The scene as it is shown; null while there is none. */
    @Nullable
    public Scene scene() {
        Play p = play();
        return p == null ? null : p.scene();
    }

    static long now() {
        return Util.getMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void added() {
        // back from another screen: the key that closed that one may still be down
        held = HeldKeys.now();
    }

    @Override
    protected void init() {
        shown = null;
        widgets = Map.of();
        Play p = play();
        if (p != null) {
            // another size, or another language
            p.update(now());
        }
        settle();
    }

    /** The scene says what has the focus, never the game: what comes first need not be harmless to press. */
    @Override
    protected void setInitialFocus() {
    }

    @Override
    public void tick() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        boolean hurt = lastHurt >= 0 && player.hurtTime > lastHurt;
        lastHurt = player.hurtTime;
        if (over() || player.isDeadOrDying() || hurt && closesWhenHurt()) {
            leave();
            return;
        }
        Play p = play();
        if (p != null) {
            p.update(now());
        }
        settle();
    }

    // --- drawing

    @Override
    public final void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ScreenCounts.frame();
        draw(g);
    }

    /** The scene has its own ground; no blur or menu background over the game. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    /** Draws a frame. A screen that shows more than its scene draws that before {@link #scene}, or after. */
    protected void draw(GuiGraphics g) {
        scene(g);
    }

    /** Draws the scene, if there is one. */
    protected final void scene(GuiGraphics g) {
        Play p = play();
        if (p == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // not the whole pixels a screen is told of: a click is not, and would count as the mouse having moved
        double x = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double y = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        p.point(x, y, now());
        settle();
        ScenePainter.paint(g, font, this, layers.of(p.drawn()));
        tip(g, p, x, y);
    }

    /** Beside the mouse, or by what has the focus when the keys moved last. */
    private void tip(GuiGraphics g, Play p, double x, double y) {
        Node n = p.looked();
        if (n != tipOf) {
            tipOf = n;
            tip = n == null ? List.of() : n.tip().stream().map(SceneScreen::line).toList();
        }
        if (n == null || tip.isEmpty()) {
            return;
        }
        float top = n.moving() ? n.y() - p.scroll() : n.y();
        boolean mouse = x >= n.x() && x < n.right() && y >= top - 1 && y < top + n.h() + 1;
        // the game draws it 12 to the right of there and 12 above
        g.renderTooltip(font, tip, mouse ? (int) x : Math.round(n.x()) - 8, mouse ? (int) y
                : Math.round(top + n.h()) + 16);
    }

    private static FormattedCharSequence line(List<Op.Run> runs) {
        MutableComponent line = Component.empty();
        for (Op.Run run : runs) {
            line.append(Component.literal(run.text()).withStyle(s -> s.withColor(run.colour())));
        }
        return line.getVisualOrderText();
    }

    @Override
    public boolean lit(String node) {
        Play p = play();
        Node on = p == null ? null : p.looked();
        return on != null && on.enabled() && on.key().equals(node);
    }

    @Nullable
    @Override
    public String gun(GuiGraphics g, Op.Gun at) {
        return null;
    }

    @Override
    public boolean typed(GuiGraphics g, Op.Edit at) {
        return false;
    }

    // --- the game's own widgets follow the scene

    int scrolled() {
        Play p = play();
        return p == null ? 0 : p.scroll();
    }

    boolean seen(Node n) {
        Play p = play();
        return p != null && p.scene().seen(n, p.scroll());
    }

    boolean looksAt(Node n) {
        Play p = play();
        Node on = p == null ? null : p.looked();
        return on != null && on.key().equals(n.key());
    }

    /** Has the widgets and the game's focus be as the scene is, and reads out what was just done. */
    protected final void settle() {
        Play p = play();
        Scene scene = p == null ? null : p.scene();
        if (scene != shown) {
            shown = scene;
            widgets(scene);
        }
        Node focus = p == null ? null : p.focused();
        AbstractWidget on = focus == null ? null : widgets.get(focus.key());
        if (getFocused() != on) {
            following = true;
            try {
                setFocused(on);
            } finally {
                following = false;
            }
        }
        String said = p == null ? null : p.takeSaid();
        if (said != null) {
            Minecraft.getInstance().getNarrator().sayNow(said);
            spoke = true;
        }
    }

    private void widgets(@Nullable Scene scene) {
        Map<String, AbstractWidget> before = widgets;
        List<AbstractWidget> old = new ArrayList<>(before.values());
        Map<String, AbstractWidget> now = new HashMap<>();
        List<AbstractWidget> order = new ArrayList<>();
        for (Node n : scene == null ? List.<Node>of() : scene.nodes()) {
            AbstractWidget w = n.role() == Node.Role.FIELD ? field(n) : null;
            if (w == null) {
                if (before.get(n.key()) instanceof SceneWidget known) {
                    known.show(n);
                    w = known;
                } else {
                    w = new SceneWidget(this, n);
                }
            }
            now.put(n.key(), w);
            order.add(w);
        }
        widgets = now;
        // most changes leave what is there and its order as it was
        if (order.size() != old.size() || !inOrder(order)) {
            replace(old, order);
        }
    }

    /**
     * Puts these in the place of those, after whatever other mods added. All at once: taking them out one by one looks
     * through all the others each time, and a page may have a thousand.
     */
    private void replace(List<AbstractWidget> old, List<AbstractWidget> order) {
        Set<GuiEventListener> ours = Collections.newSetFromMap(new IdentityHashMap<>());
        ours.addAll(old);
        ours.addAll(order);
        List<GuiEventListener> others = new ArrayList<>(children());
        others.removeIf(ours::contains);
        List<Renderable> drawn = List.copyOf(renderables);
        clearWidgets();
        renderables.addAll(drawn);
        others.forEach(this::again);
        order.forEach(this::addWidget);
    }

    @SuppressWarnings("unchecked")
    private <T extends GuiEventListener & NarratableEntry> void again(GuiEventListener other) {
        if (other instanceof NarratableEntry) {
            addWidget((T) other);
        } else {
            ((List<GuiEventListener>) children()).add(other);
        }
    }

    private boolean inOrder(List<AbstractWidget> order) {
        int at = 0;
        for (GuiEventListener c : children()) {
            if (at < order.size() && c == order.get(at)) {
                at++;
            }
        }
        return at == order.size();
    }

    @Override
    public void setFocused(@Nullable GuiEventListener on) {
        super.setFocused(on);
        Play p = play();
        if (following || p == null) {
            return;
        }
        // by something else than this screen: a controller mod
        for (Map.Entry<String, AbstractWidget> e : widgets.entrySet()) {
            if (e.getValue() == on) {
                p.focus(e.getKey(), now());
                return;
            }
        }
    }

    /** For controller mods, which ask where the focus would go and put it there: the keys do not come this way. */
    @Nullable
    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        Play p = play();
        Sweep.Way way = way(event);
        Node to = p == null || way == null ? null : p.toward(way);
        AbstractWidget w = to == null ? null : widgets.get(to.key());
        return w == null ? null : ComponentPath.path(this, ComponentPath.leaf(w));
    }

    @Nullable
    private static Sweep.Way way(FocusNavigationEvent event) {
        if (event instanceof FocusNavigationEvent.TabNavigation t) {
            return t.forward() ? Sweep.Way.NEXT : Sweep.Way.PREVIOUS;
        }
        if (event instanceof FocusNavigationEvent.ArrowNavigation a) {
            return a.direction() == ScreenDirection.UP ? Sweep.Way.UP : a.direction() == ScreenDirection.DOWN
                    ? Sweep.Way.DOWN : a.direction() == ScreenDirection.LEFT ? Sweep.Way.LEFT : Sweep.Way.RIGHT;
        }
        return null;
    }

    // --- being read out

    @Override
    public void afterKeyboardAction() {
        spoke = false;
        super.afterKeyboardAction();
    }

    @Override
    public void afterMouseAction() {
        spoke = false;
        super.afterMouseAction();
    }

    @Override
    public void afterMouseMove() {
        spoke = false;
        super.afterMouseMove();
    }

    @Override
    public void handleDelayedNarration() {
        if (!spoke) {
            super.handleDelayedNarration();
        }
    }

    // --- the keys and the mouse

    /**
     * A key, before the scene has it.
     *
     * @param first     whether the key was not down before
     * @param modifiers as the event has them: the keyboard is not asked, which a check that presses keys itself goes past
     * @return whether that was all
     */
    protected boolean key(int key, int scanCode, int modifiers, boolean first) {
        return false;
    }

    @Override
    public final boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!held.fresh(key)) {
            return true;
        }
        boolean first = held.first(key);
        boolean done = key(key, scanCode, modifiers, first) || Minecraft.getInstance().screen == this
                && played(key, modifiers, first);
        if (Minecraft.getInstance().screen == this) {
            settle();
        }
        return done;
    }

    private boolean played(int key, int modifiers, boolean first) {
        Play p = play();
        if (p == null) {
            return false;
        }
        boolean shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
        switch (key) {
            case GLFW.GLFW_KEY_TAB -> p.go(shift ? Sweep.Way.PREVIOUS : Sweep.Way.NEXT, now());
            case GLFW.GLFW_KEY_UP -> p.go(Sweep.Way.UP, now());
            case GLFW.GLFW_KEY_DOWN -> p.go(Sweep.Way.DOWN, now());
            case GLFW.GLFW_KEY_LEFT -> p.go(Sweep.Way.LEFT, now());
            case GLFW.GLFW_KEY_RIGHT -> p.go(Sweep.Way.RIGHT, now());
            case GLFW.GLFW_KEY_PAGE_UP -> p.page(-1, now());
            case GLFW.GLFW_KEY_PAGE_DOWN -> p.page(1, now());
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> {
                if (p.press(first, now())) {
                    clicked();
                }
            }
            case GLFW.GLFW_KEY_ESCAPE -> {
                if (first) {
                    onClose();
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        held.released(key);
        return super.keyReleased(key, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        Play p = play();
        if (p == null || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (p.click(x, y, now())) {
            clicked();
        }
        if (Minecraft.getInstance().screen == this) {
            settle();
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double across, double notches) {
        Play p = play();
        return p != null && p.wheel(notches, now());
    }

    static void clicked() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
    }
}
