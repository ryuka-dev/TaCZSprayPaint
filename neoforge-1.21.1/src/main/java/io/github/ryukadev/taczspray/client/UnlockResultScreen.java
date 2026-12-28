package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.client.ui.Asking;
import io.github.ryukadev.taczspray.client.ui.Endings;
import io.github.ryukadev.taczspray.client.ui.Facts;
import io.github.ryukadev.taczspray.client.ui.Got;
import io.github.ryukadev.taczspray.client.ui.Layers;
import io.github.ryukadev.taczspray.client.ui.Node;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.ResultScenes;
import io.github.ryukadev.taczspray.client.ui.ResultState;
import io.github.ryukadev.taczspray.client.ui.Scene;
import io.github.ryukadev.taczspray.client.ui.Sweep;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.client.ui.UnlockReel;
import io.github.ryukadev.taczspray.client.ui.Wishes;
import io.github.ryukadev.taczspray.client.ui.Words;
import io.github.ryukadev.taczspray.client.ui.Wrap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What a can, a case or a draw gave in unlock mode: one look by a reel that stops on it, ten by turning over one after
 * another; then what it was, and its buttons ({@link ResultState}). A key or a click passes the reel or the turning
 * over. Closed before it told what it was to tell, by whatever closed it, it leaves that in the chat.
 */
public final class UnlockResultScreen extends SceneScreen implements Endings.Screen {
    /** Nothing passes the reel in its first moments: the click that drew it may be a double one. */
    private static final long GRACE_MS = 300;
    private static final long DIM_MS = 300;
    private static final long TURN_MS = 180;
    private static final int HINT = 0x8A8A8A;

    private final List<UnlockWire.Pull> pulls;
    /** The same, as the scenes have it. */
    private final List<Got> got;
    /** Where it was asked from, to go back to; null for the game. */
    @Nullable
    private final Screen back;
    /** The gun looked at last there. */
    @Nullable
    private final String lastGun;
    private final Play play = new Playing();
    /** Null for ten. */
    @Nullable
    private final RevealShow show;
    /** Of the reel, all it scrolls past: their pictures are made before they come. */
    private final List<String> coming = new ArrayList<>();
    private final Wrap wrap = new Wrap(Minecraft.getInstance().font::width);
    /** The gun on the stage: the one this screen draws. */
    private final StageGun gun = new StageGun();
    /** Every look on a gun it goes on: which of ten is on the stage changes, and it is then there at once. */
    private final List<PreviewedGun> each = new ArrayList<>();
    /** How many of those have been measured: one a tick, as ten guns never drawn before would hold up a frame. */
    private int measured;
    /** Of one look, that and its gun; of ten, what their scene says. */
    @Nullable
    private Scene.Stage stage;
    /** What the gun on the stage is called. */
    private String called = "";
    private long start = Util.getMillis();
    private int turned;
    @Nullable
    private Scene turning;
    private List<Layers.Layer> turningOver = List.of();
    /** Null until it tells what it was. */
    @Nullable
    private ResultState state;

    private UnlockResultScreen(String pool, List<UnlockWire.Pull> pulls, boolean can, @Nullable Screen back) {
        super(Component.translatable(pulls.size() == 1 ? "taczspray.reveal.title" : Texts.TEN));
        this.pulls = List.copyOf(pulls);
        this.back = back;
        lastGun = back instanceof FinishesScreen from ? from.state().last().gun() : FinishesScreen.lastGun();
        got = pulls.stream().map(p -> new Got(p.look(), p.grade(), p.fresh(), p.pity(), switch (p.applied()) {
            case NONE -> Got.Placed.NONE;
            case EVERY_GUN -> Got.Placed.EVERY_GUN;
            case ITS_GUN -> Got.Placed.ITS_GUN;
        }, p.pigment(), can)).toList();
        show = got.size() == 1 ? reel(pool, got.get(0)) : null;
        Facts facts = ScreenFacts.host().facts();
        for (Got g : got) {
            Scene.Stage on = stage(facts, g, facts.firstGun(g.look(), lastGun));
            ItemStack stack = on == null ? ItemStack.EMPTY : ScreenFacts.gun(on.gun());
            if (!stack.isEmpty()) {
                each.add(PreviewedGun.of(stack, on.pick()));
            }
        }
        stand(stage(facts, got.get(0), facts.firstGun(got.get(0).look(), lastGun)));
    }

    /**
     * Shows what was got.
     *
     * @param pool  the pool it was drawn from; empty for a can for one look
     * @param can   from a can or a case, not paid with credits
     * @param back  the screen to go back to when this one is closed; null for none
     */
    public static void open(String pool, List<UnlockWire.Pull> pulls, boolean can, @Nullable Screen back) {
        Minecraft.getInstance().setScreen(new UnlockResultScreen(pool, pulls, can, back));
    }

    /** The reel of the pool's looks that stops on this one. What scrolls past is by this client's own numbers. */
    private RevealShow reel(String pool, Got got) {
        var rules = ClientUnlocks.rules();
        UnlockPools.Entry from = rules == null ? null : rules.pools().all().get(pool);
        UnlockReel reel = UnlockReel.of(from == null ? null : from.pool(), got.look(), got.grade(), Math::random);
        List<RevealShow.Cell> cells = new ArrayList<>();
        for (UnlockReel.Cell c : reel.cells()) {
            coming.add(c.look());
            cells.add(new RevealShow.Cell(Words.plain(ClientCatalog.lookName(c.look()).getString(), c.look()), c.grade(),
                    (g, x, y, size) -> ScenePainter.swatch(g, c.look(), x, y, size, size, 1)));
        }
        return new RevealShow(cells, reel.winAt(), reel.land(), got.grade(), (float) Math.random());
    }

    /** The reel; null when ten are shown. For checks. */
    @Nullable
    public RevealShow show() {
        return show;
    }

    /** What is told and pressed; null while the reel goes, or the ten turn over. */
    @Nullable
    public ResultState state() {
        return state;
    }

    // --- the guns

    @Nullable
    private static Scene.Stage stage(Facts facts, Got got, @Nullable String gun) {
        return gun == null ? null : ResultScenes.stage(facts, got, gun);
    }

    /** Has the gun of the reveal's stage be this one; the ten's is in their scene. */
    private void stand(@Nullable Scene.Stage on) {
        if (on == null || stage == null || !on.gun().equals(stage.gun())) {
            called = on == null ? "" : Words.plain(ScreenFacts.host().facts().words().gun(on.gun()), on.gun());
        }
        stage = on;
        gun.show(on);
    }

    // --- the screen

    @Override
    protected Play play() {
        return state == null ? null : play;
    }

    @Override
    public void tick() {
        super.tick();
        if (Minecraft.getInstance().screen != this) {
            return;
        }
        gun.tick();
        if (measured < each.size()) {
            each.get(measured++).prepare();
        }
        for (PreviewedGun g : each) {
            if (!g.ask()) {
                g.want(ComposeQueue.Rank.SCREEN);
            }
        }
        // the gun in hand may be another now, or the one it was shown on gone
        if (show != null && state != null && !Objects.equals(state.gun(), stage == null ? null : stage.gun())) {
            stand(stage(ScreenFacts.host().facts(), got.get(0), state.gun()));
        }
    }

    @Override
    protected boolean over() {
        return ClientCatalog.mode() != Mode.UNLOCK;
    }

    /** Drawn from the screen that has a setting for it, it does as that one; from a can it always closes. */
    @Override
    protected boolean closesWhenHurt() {
        return !(back instanceof FinishesScreen) || PlayerSettings.closeWhenHurt();
    }

    /** Someone is hitting the player, or they died: out of every screen. */
    @Override
    protected void leave() {
        Minecraft.getInstance().setScreen(null);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(back);
    }

    @Override
    protected void init() {
        super.init();
        ClientUnlocks.endings().opened(this);
    }

    @Override
    public void removed() {
        ClientUnlocks.endings().closed(this);
        if (state == null && Minecraft.getInstance().player != null) {
            CanResults.tell(pulls);
        }
    }

    /** Of something else, asked for before this opened: there is no place for it here. */
    @Override
    public void ended(Asking.Result result) {
        CanResults.show(result);
    }

    @Override
    public void ended(Wishes.Outcome outcome) {
        CanResults.show(outcome);
    }

    @Override
    protected void draw(GuiGraphics g) {
        if (show != null) {
            reveal(g, show);
        } else if (state == null) {
            turnOver(g);
        }
        scene(g);
    }

    private void reveal(GuiGraphics g, RevealShow show) {
        long t = show.elapsed();
        int ry = ResultScenes.reelTop(height);
        show.drawReel(g, t, width, height, ry);
        // with what the cells in sight left of the frame's
        coming.removeIf(look -> Swatches.of(look) != null);
        if (!show.onStage(t)) {
            Component hint = Component.translatable("taczspray.reveal.skip");
            g.drawString(font, hint, width / 2 - font.width(hint) / 2, ry + ResultScenes.REEL + 18, HINT, true);
            return;
        }
        if (state == null && show.told(t)) {
            state = ResultState.reveal(ScreenFacts.host(), font::width, got.get(0), lastGun, now());
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 100);
        show.drawStage(g, t, width, ry, stage == null ? null : (on, x, y, w, h, yaw) -> {
            String said = gun.draw(on, new Op.Gun(x - w / 2, y - h / 2, x + w / 2, y + h / 2), yaw);
            // a gun is as deep as it is long: what is written after it is not to be behind it
            on.flush();
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            return said;
        }, stage == null ? null : called);
        g.flush();
        g.pose().popPose();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    // --- ten turning over

    private void turnOver(GuiGraphics g) {
        long t = now() - start;
        int seen = t < DIM_MS ? 0 : (int) Math.min(got.size(), (t - DIM_MS) / TURN_MS + 1);
        if (seen > turned && seen < got.size()) {
            RevealShow.play(SoundEvents.NOTE_BLOCK_HAT.value(), 1.6f, 0.35f);
        }
        if (seen == got.size()) {
            state = ResultState.ten(ScreenFacts.host(), font::width, got, lastGun, now());
            int best = got.stream().mapToInt(Got::grade).max().orElse(1);
            RevealShow.play(best >= 5 ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP, 1f, 0.6f);
            return;
        }
        if (turning == null || seen != turned || turning.width() != width || turning.height() != height) {
            turning = ResultScenes.turning(ScreenFacts.host().facts(), wrap, got, seen);
            turningOver = new Layers(font::width).of(turning.drawn(0));
        }
        turned = seen;
        ScenePainter.paint(g, font, this, turningOver);
        // the pictures of those not turned over yet, so that each is there as it turns
        got.forEach(each -> Swatches.of(each.look()));
    }

    /** Of the ten; the reveal's is on its own stage. */
    @Nullable
    @Override
    public String gun(GuiGraphics g, Op.Gun at) {
        Scene scene = scene();
        gun.show(scene == null ? null : scene.stage());
        return gun.draw(g, at);
    }

    // --- the keys and the mouse

    /** Goes on to what it tells; nothing in the first moments. */
    private void pass() {
        if (show != null) {
            if (show.elapsed() >= GRACE_MS) {
                show.skip();
            }
        } else if (now() - start >= GRACE_MS) {
            start = Math.min(start, now() - DIM_MS - got.size() * TURN_MS);
        }
    }

    @Override
    protected boolean key(int key, int scanCode, int modifiers, boolean first) {
        if (state != null) {
            if (!FinishesKey.is(key, scanCode, modifiers)) {
                return false;
            }
            if (first) {
                leave();
            }
            return true;
        }
        if (first) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                onClose();
            } else {
                pass();
            }
        }
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (state == null) {
            pass();
            return true;
        }
        if (FinishesKey.isMouse(button)) {
            leave();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    private final class Playing implements Play {
        @Override
        public Scene scene() {
            return state.scene();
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
            state.update();
        }

        @Override
        public void point(double x, double y, long now) {
            state.point(x, y);
        }

        @Override
        public boolean click(double x, double y, long now) {
            return pressed(state.click(x, y, now));
        }

        @Override
        public boolean go(Sweep.Way way, long now) {
            return state.go(way);
        }

        @Override
        public Node toward(Sweep.Way way) {
            return state.toward(way);
        }

        @Override
        public void focus(String key, long now) {
            state.focus(key);
        }

        @Override
        public boolean press(boolean first, long now) {
            return pressed(state.press(first, now));
        }

        private boolean pressed(boolean done) {
            if (state.closed()) {
                onClose();
            }
            return done;
        }
    }
}
