package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.client.ui.Asking;
import io.github.ryukadev.taczspray.client.ui.Endings;
import io.github.ryukadev.taczspray.client.ui.Node;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.Scene;
import io.github.ryukadev.taczspray.client.ui.ScreenState;
import io.github.ryukadev.taczspray.client.ui.Sweep;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.client.ui.Wishes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The player's finishes in unlock mode: what is shown on which gun, the guns, the draws. What it shows and does is
 * {@link ScreenState}'s; this hands it the keys, the mouse and the answers of the server.
 */
public final class FinishesScreen extends SceneScreen implements Endings.Screen {
    private static final int LONGEST_SEARCH = 64;
    /** Which gun and tab it showed when it was last open on this server. */
    private static ScreenState.Last last = ScreenState.Last.NONE;

    private final ScreenState state = new ScreenState(ScreenFacts.host(), Minecraft.getInstance().font::width, last);
    private final Play play = new Playing();
    private final StageGun stage = new StageGun();
    @Nullable
    private EditBox search;
    /** Another screen was over it. */
    private boolean away;

    private FinishesScreen() {
        super(Component.translatable(Texts.TAB_LOOKS));
    }

    /** Opens it, whatever else is open. In unlock mode only: nothing else is asked. */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && ClientCatalog.mode() == Mode.UNLOCK) {
            mc.setScreen(new FinishesScreen());
        }
    }

    /** The gun it showed last, for a screen that has to show one; null before the first time on this server. */
    @Nullable
    static String lastGun() {
        return last.gun();
    }

    /** The connection ended: the next server has other guns. */
    static void forget() {
        last = ScreenState.Last.NONE;
    }

    public ScreenState state() {
        return state;
    }

    @Override
    protected Play play() {
        return play;
    }

    @Override
    protected boolean over() {
        return ClientCatalog.mode() != Mode.UNLOCK;
    }

    @Override
    protected boolean closesWhenHurt() {
        return PlayerSettings.closeWhenHurt();
    }

    @Override
    protected void leave() {
        Minecraft.getInstance().setScreen(null);
    }

    @Override
    public void added() {
        super.added();
        if (away) {
            state.returned(now());
        }
    }

    @Override
    public void removed() {
        away = true;
        last = state.last();
        ClientUnlocks.endings().closed(this);
    }

    /** Out of the box, out of the preview, then out of the screen. */
    @Override
    public void onClose() {
        if (!state.back(now())) {
            leave();
        } else {
            settle();
        }
    }

    // --- what the server answered

    @Override
    public void ended(Asking.Result spent) {
        state.ended(spent, now());
        UnlockWire.Reply reply = spent.reply();
        if (reply != null && reply.status() == UnlockWire.Status.DONE && !reply.pulls().isEmpty()) {
            UnlockResultScreen.open(spent.asked() instanceof UnlockWire.Draw draw ? draw.pool() : "", reply.pulls(),
                    false, this);
            return;
        }
        settle();
    }

    @Override
    public void ended(Wishes.Outcome outcome) {
        state.ended(outcome, now());
        settle();
    }

    // --- typing

    @Override
    protected EditBox field(Node node) {
        if (search == null) {
            search = new EditBox(font, 0, 0, 0, 0, Component.literal(node.speech()));
            search.setBordered(false);
            search.setMaxLength(LONGEST_SEARCH);
            search.setValue(state.search());
            search.setResponder(text -> state.search(text, now()));
        }
        search.setX(Math.round(node.x()) + 4);
        search.setY((int) (node.y() + Math.floor((node.h() - 8) / 2)));
        search.setWidth(Math.round(node.w()) - 8);
        return search;
    }

    @Override
    protected void init() {
        // the font may be another
        search = null;
        super.init();
        ClientUnlocks.endings().opened(this);
    }

    @Override
    public void tick() {
        if (search != null) {
            search.tick();
        }
        super.tick();
        stage.tick();
    }

    @Override
    public String gun(GuiGraphics g, Op.Gun at) {
        stage.show(state.scene().stage());
        return stage.draw(g, at);
    }

    @Override
    public boolean typed(GuiGraphics g, Op.Edit at) {
        if (search == null) {
            return false;
        }
        search.render(g, -1, -1, 0);
        return !search.getValue().isEmpty() || typing();
    }

    private boolean typing() {
        Node on = state.focused();
        return search != null && on != null && on.role() == Node.Role.FIELD;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!typing()) {
            return false;
        }
        search.charTyped(c, modifiers);
        settle();
        return true;
    }

    @Override
    protected boolean key(int key, int scanCode, int modifiers, boolean first) {
        boolean control = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        if (key == GLFW.GLFW_KEY_TAB && control) {
            if (first) {
                state.turn((modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1, now());
            }
            return true;
        }
        boolean typing = typing();
        if (!typing && FinishesKey.is(key, scanCode, modifiers)) {
            if (first) {
                leave();
            }
            return true;
        }
        int digit = digit(key);
        boolean alt = (modifiers & GLFW.GLFW_MOD_ALT) != 0;
        // with Alt as well it is how some keyboards type a character
        boolean command = !alt && (modifiers & (Minecraft.ON_OSX ? GLFW.GLFW_MOD_SUPER : GLFW.GLFW_MOD_CONTROL)) != 0;
        if (digit >= 0 && command) {
            if (first) {
                state.tab(digit - 1, now());
            }
            return true;
        }
        if (typing) {
            return !steers(key) && search(key, scanCode, modifiers);
        }
        if (digit >= 0) {
            return state.digit(digit, now());
        }
        return switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> state.erase(now());
            case GLFW.GLFW_KEY_HOME, GLFW.GLFW_KEY_END -> state.edge(key == GLFW.GLFW_KEY_END, now());
            case GLFW.GLFW_KEY_F -> {
                if (first && !alt && !command && !control && state.star(now())) {
                    clicked();
                }
                yield true;
            }
            default -> false;
        };
    }

    /** The digit on a key, by where the key is: a keyboard may have its digits behind shift; -1 for none. */
    private static int digit(int key) {
        return key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 ? key - GLFW.GLFW_KEY_0
                : key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9 ? key - GLFW.GLFW_KEY_KP_0 : -1;
    }

    /** Whether a key goes to the scene though the field has the focus. */
    private boolean steers(int key) {
        return switch (key) {
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_PAGE_UP,
                    GLFW.GLFW_KEY_PAGE_DOWN, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> true;
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT -> search != null && search.getValue().isEmpty();
            default -> false;
        };
    }

    /** Every other key is the field's, or the letters of the game's keys would work while they are typed. */
    private boolean search(int key, int scanCode, int modifiers) {
        search.keyPressed(key, scanCode, modifiers);
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (FinishesKey.isMouse(button)) {
            leave();
            return true;
        }
        boolean done = super.mouseClicked(x, y, button);
        if (done && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && typing() && Minecraft.getInstance().screen == this) {
            // where in the text it was
            search.mouseClicked(x, y, button);
        }
        return done;
    }

    private final class Playing implements Play {
        @Override
        public Scene scene() {
            return state.scene();
        }

        @Override
        public int scroll() {
            return state.scroll();
        }

        @Override
        public List<Op> drawn() {
            return state.drawn();
        }

        @Override
        public Node focused() {
            return state.focused();
        }

        @Override
        public Node looked() {
            return state.looked();
        }

        @Override
        public String takeSaid() {
            return state.takeSaid();
        }

        @Override
        public void update(long now) {
            state.update(now);
        }

        @Override
        public void point(double x, double y, long now) {
            state.point(x, y, now);
        }

        @Override
        public boolean click(double x, double y, long now) {
            return state.click(x, y, now);
        }

        @Override
        public boolean go(Sweep.Way way, long now) {
            return state.go(way, now);
        }

        @Override
        public Node toward(Sweep.Way way) {
            return state.toward(way);
        }

        @Override
        public void focus(String key, long now) {
            state.focus(key, now);
        }

        @Override
        public boolean press(boolean first, long now) {
            return state.press(first, now);
        }

        @Override
        public boolean page(int by, long now) {
            return state.page(by, now);
        }

        @Override
        public boolean wheel(double notches, long now) {
            return state.wheel(notches, now);
        }
    }
}
