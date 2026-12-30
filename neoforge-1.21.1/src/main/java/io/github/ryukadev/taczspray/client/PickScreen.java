package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.client.ui.AskTwice;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.client.ui.Tone;
import io.github.ryukadev.taczspray.net.ChoiceMessage;
import io.github.ryukadev.taczspray.net.ChooseMessage;
import io.github.ryukadev.taczspray.net.Network;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * A ten-pull to pick from ({@link ChoiceMessage}). Fresh from the can, the ten turn over one by one, a tick each and
 * the best one's landing sound at the end; any key or click turns the rest over at once. Then the one pointed at, or
 * with the focus, is shown on the gun, a click or Enter picks it, and the button keeps it. One has to be kept, unless
 * the server's owner lets the gun stay as it is, which is asked twice: Esc or taking damage closes the screen but
 * leaves the ten on the gun, with a chat link to come back ({@code /taczspray choose}).
 */
public final class PickScreen extends Screen implements DrawsGuns {
    private static final long DIM_MS = 300;
    private static final long FLIP_MS = 180;
    private static final long GRACE_MS = 300;
    private static final int TILE = 40;
    private static final int GAP = 6;
    private static final int COLS = 5;
    private static final int STAGE_W = 300;
    private static final int STAGE_H = 64;
    private static final int HEIGHT = 222;
    private static final int WEAR_W = 160;
    private static final int BUTTON_W = 120;
    /** Of two beside each other. */
    private static final int HALF_W = 148;
    private static final int BACKGROUND = 0x151515;
    private static final int HINT = 0x8A8A8A;
    private static final int SUB = 0xD0D0D0;

    private final ChoiceMessage choice;
    private final List<Preview> previews = new ArrayList<>();
    private final List<ItemStack> guns = new ArrayList<>();
    private final long start = Util.getMillis();
    private boolean turnedAll;
    private int ticked;
    private boolean landed;
    private int picked = -1;
    private boolean kept;
    private int lastHurt = -1;
    private final HeldKeys held = HeldKeys.now();
    private final List<Tile> tiles = new ArrayList<>();
    private final Action apply;
    /** Leaves the gun as it was; null where the server does not offer it. */
    @Nullable
    private final Action original;
    private final AskTwice sure = new AskTwice();
    /** A key moved the focus since the mouse moved: what has it is looked at, not what the mouse is on. */
    private boolean byKey;
    private int mouseX;
    private int mouseY;
    private int top;

    private PickScreen(ChoiceMessage choice) {
        super(Component.translatable("taczspray.pick.title"));
        this.choice = choice;
        turnedAll = !choice.fresh();
        for (Finish f : choice.pull().finishes()) {
            previews.add(ClientCatalog.preview(f.id(), f.look()));
            ItemStack gun = choice.gun().copy();
            FinishTag.write(f, gun);
            tiles.add(new Tile(guns.size()));
            guns.add(gun);
        }
        apply = new Action(Component.translatable("taczspray.pick.confirm"), this::keep);
        apply.off(Component.translatable("taczspray.pick.hint"));
        original = choice.mayKeep() ? new Action(Component.translatable(Texts.KEEP), this::keepOriginal) : null;
    }

    public static void open(ChoiceMessage choice) {
        Minecraft.getInstance().setScreen(new PickScreen(choice));
    }

    @Override
    protected void init() {
        top = Math.max(4, (height - HEIGHT) / 2);
        GunModel.prepare(choice.gun());
        for (Tile tile : tiles) {
            tile.setX(gridX() + (tile.i % COLS) * (TILE + GAP));
            tile.setY(gridY() + (tile.i / COLS) * (TILE + GAP));
            // drawn with the screen, not over it
            addWidget(tile);
        }
        int y = top + HEIGHT - 20;
        if (original == null) {
            addRenderableWidget(apply.at(width / 2 - BUTTON_W / 2, y, BUTTON_W));
        } else {
            addRenderableWidget(apply.at(width / 2 - 4 - HALF_W, y, HALF_W));
            addRenderableWidget(original.at(width / 2 + 4, y, HALF_W));
        }
        want();
    }

    /** The widgets are the same ones after the window changed its size, and so is the one with the focus. */
    @Override
    protected void rebuildWidgets() {
        GuiEventListener focused = getFocused();
        super.rebuildWidgets();
        if (focused != null) {
            setFocused(focused);
        }
    }

    /** The regions of all ten are worked out before any other: each is shown as soon as it is pointed at. */
    private void want() {
        for (ItemStack gun : guns) {
            FinishTextures.instance().want(gun, Holder.NONE, ComposeQueue.Rank.SCREEN);
        }
    }

    /** The screen dims the world itself, as it opens; no blur or menu background over the game. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    /** None: the game would give one of the ten the focus when the last thing pressed was a key. */
    @Override
    protected void setInitialFocus() {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private long elapsed() {
        return Util.getMillis() - start;
    }

    private boolean turned(int i) {
        return turnedAll || elapsed() >= DIM_MS + i * FLIP_MS;
    }

    private boolean allTurned() {
        return turned(choice.pull().finishes().size() - 1);
    }

    private int gridX() {
        return width / 2 - (COLS * TILE + (COLS - 1) * GAP) / 2;
    }

    private int gridY() {
        return top + 12;
    }

    /** Which of the ten is looked at: what the mouse is on, or what has the focus once a key moved it; or -1. */
    private int looked(int x, int y) {
        if (x != mouseX || y != mouseY) {
            mouseX = x;
            mouseY = y;
            byKey = false;
        }
        if (!allTurned()) {
            return -1;
        }
        if (byKey) {
            return getFocused() instanceof Tile tile ? tile.i : -1;
        }
        for (Tile tile : tiles) {
            if (tile.isMouseOver(x, y)) {
                return tile.i;
            }
        }
        return -1;
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        held.released(key);
        return super.keyReleased(key, scanCode, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        boolean first = held.first(key);
        if (!held.fresh(key)) {
            return true;
        }
        if (key != GLFW.GLFW_KEY_ESCAPE && !allTurned()) {
            if (elapsed() >= GRACE_MS) {
                turnedAll = true;
            }
            return true;
        }
        if (CommonInputs.selected(key) && !first) {
            // the key that turned them over, or pressed something, still down
            return true;
        }
        GuiEventListener before = getFocused();
        boolean done = super.keyPressed(key, scanCode, modifiers);
        if (getFocused() != before) {
            byKey = true;
            takeBack();
        }
        return done;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!allTurned()) {
            if (elapsed() >= GRACE_MS) {
                turnedAll = true;
            }
            return true;
        }
        if (original != null && !original.isMouseOver(x, y)) {
            takeBack();
        }
        return super.mouseClicked(x, y, button);
    }

    /** Picks one of the ten (shown on the gun until another is picked); the button then keeps it. */
    public void pick(int i) {
        if (i >= 0 && i < choice.pull().finishes().size() && allTurned()) {
            picked = i;
            apply.off(null);
            takeBack();
            RevealShow.play(SoundEvents.UI_BUTTON_CLICK.value(), 1.2f, 0.4f);
        }
    }

    /** The one picked, counted from 0, or -1. */
    public int picked() {
        return picked;
    }

    /** Taking damage closes it (the ten stay on the gun). */
    @Override
    public void tick() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (lastHurt >= 0 && player.hurtTime > lastHurt) {
            onClose();
            return;
        }
        lastHurt = player.hurtTime;
        want();
    }

    /** What the button does: keeps the picked one, if one is. The server says so in the chat once it has done it. */
    public void keep() {
        if (picked < 0) {
            return;
        }
        Network.sendToServer(new ChooseMessage(choice.pull().nonce(), picked));
        kept = true;
        onClose();
    }

    /**
     * What the other button does: asks for it to be pressed again, then gives the ten up, the gun staying as it was. The
     * server says in the chat whether it did.
     */
    public void keepOriginal() {
        if (original == null) {
            return;
        }
        if (sure.press(Util.getMillis())) {
            Network.sendToServer(new ChooseMessage(choice.pull().nonce(), ChooseMessage.KEEP));
            kept = true;
            onClose();
            return;
        }
        original.setMessage(Component.translatable(Texts.KEEP_SURE));
        Minecraft.getInstance().getNarrator().sayNow(Component.empty().append(Component.translatable(Texts.KEEP_NONE))
                .append(Component.translatable(Texts.AND)).append(Component.translatable(Texts.KEEP_SURE)));
    }

    /** Whether the gun may stay as it was, and whether that was pressed once: the next press does it. */
    public boolean offersOriginal() {
        return original != null;
    }

    public boolean asksAgain() {
        return sure.asking();
    }

    private void takeBack() {
        if (sure.asking()) {
            sure.forget();
            original.setMessage(Component.translatable(Texts.KEEP));
        }
    }

    @Override
    public void onClose() {
        if (!kept) {
            Component link = Component.translatable("taczspray.pick.link").withStyle(Style.EMPTY
                    .withColor(ChatFormatting.GREEN).withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/taczspray choose"))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.translatable("taczspray.pick.link.hover"))));
            Minecraft.getInstance().gui.getChat().addMessage(Component.translatable("taczspray.pick.later", link));
        }
        super.onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long t = elapsed();
        g.fill(0, 0, width, height, argb(0.78f * Math.min(1f, t / (float) DIM_MS), 0x08060C));
        Font font = Minecraft.getInstance().font;
        int cx = width / 2;
        g.drawString(font, title, cx - font.width(title) / 2, top, 0xFFFFFF, true);
        List<Finish> finishes = choice.pull().finishes();
        int looked = looked(mouseX, mouseY);
        for (Tile tile : tiles) {
            tile.lit = tile.i == looked;
            tile.render(g, mouseX, mouseY, partialTick);
        }
        sounds();
        int shown = looked >= 0 ? looked : picked;
        int stageY = gridY() + 2 * TILE + GAP + 8;
        int sw = Math.min(STAGE_W, width - 24);
        int border = shown >= 0 ? RevealScreen.gradeColour(finishes.get(shown).grade()) : 0x404040;
        g.fill(cx - sw / 2 - 2, stageY - 2, cx + sw / 2 + 2, stageY + STAGE_H + 2, 0xFF000000 | border);
        g.fill(cx - sw / 2, stageY, cx + sw / 2, stageY + STAGE_H, 0xFF000000 | BACKGROUND);
        int textY = stageY + STAGE_H + 6;
        Component line = sure.asking() ? Component.translatable(Texts.KEEP_NONE).withStyle(Style.EMPTY.withColor(Tone.WARN))
                : shown >= 0 ? RevealScreen.summary(finishes.get(shown), font, width - 12) : Component.empty();
        // a darker backing, so the chat behind the screen does not show through the text
        int back = Math.min(width - 4, Math.max(sw + 4, font.width(line) + 12));
        boolean wear = ClientCatalog.wear().shown();
        g.fill(cx - back / 2, textY - 3, cx + back / 2, textY + (wear ? 22 : 12), 0xB0000000);
        if (shown >= 0) {
            g.enableScissor(cx - sw / 2, stageY, cx + sw / 2, stageY + STAGE_H);
            float yaw = (float) Math.sin(t / 1100.0) * 28;
            GunModel.draw(g, guns.get(shown), cx, stageY + STAGE_H / 2f, sw - 24, STAGE_H - 12, yaw);
            g.disableScissor();
            Finish f = finishes.get(shown);
            if (wear && !sure.asking()) {
                WearBar.draw(g, cx - WEAR_W / 2, textY + 14, WEAR_W, 4, f.band(), f.wear(), ClientCatalog.bands());
            }
        } else {
            Component hint = Component.translatable(allTurned() ? "taczspray.pick.hint" : "taczspray.pick.skip");
            g.drawString(font, hint, cx - font.width(hint) / 2, stageY + STAGE_H / 2 - 4, HINT, true);
        }
        g.drawString(font, line, cx - font.width(line) / 2, textY, SUB, true);
        super.render(g, mouseX, mouseY, partialTick);
    }

    /** One of the ten: face down until turned, then its pattern with its grade's colour along the bottom. */
    private void drawTile(GuiGraphics g, Font font, int i, int x, int y, boolean picked, boolean hovered) {
        if (!turned(i)) {
            g.fill(x - 1, y - 1, x + TILE + 1, y + TILE + 1, 0xFF000000);
            g.fill(x, y, x + TILE, y + TILE, 0xFF2A2A2A);
            g.drawString(font, "?", x + TILE / 2 - font.width("?") / 2, y + TILE / 2 - 4, HINT, true);
            return;
        }
        int colour = RevealScreen.gradeColour(choice.pull().finishes().get(i).grade());
        int frame = picked ? 0xFFFFFF : hovered ? colour : 0x000000;
        int edge = picked || hovered ? 2 : 1;
        g.fill(x - edge, y - edge, x + TILE + edge, y + TILE + edge, 0xFF000000 | frame);
        previews.get(i).draw(g, guns.get(i), x, y, TILE);
        g.fill(x, y + TILE - 4, x + TILE, y + TILE, 0xFF000000 | colour);
    }

    /** A tick as each turns over; when the last has, the best one's landing sound. */
    private void sounds() {
        List<Finish> finishes = choice.pull().finishes();
        int now = 0;
        while (now < finishes.size() && turned(now)) {
            now++;
        }
        if (choice.fresh() && now > ticked && !turnedAll) {
            RevealShow.play(SoundEvents.NOTE_BLOCK_HAT.value(), 1.6f, 0.35f);
        }
        ticked = now;
        if (now == finishes.size() && !landed) {
            landed = true;
            int best = finishes.stream().mapToInt(Finish::grade).max().orElse(1);
            RevealShow.play(best >= 5 ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP,
                    1f, 0.6f);
        }
    }

    /** One of the ten: a click or Enter picks it. */
    private final class Tile extends AbstractButton {
        private final int i;
        private boolean lit;

        private Tile(int i) {
            super(0, 0, TILE, TILE, Component.empty());
            this.i = i;
        }

        @Override
        public void onPress() {
            pick(i);
        }

        /** Any button of the mouse picks. */
        @Override
        protected boolean isValidClickButton(int button) {
            return true;
        }

        /** {@link #pick} has its own. */
        @Override
        public void playDownSound(SoundManager sounds) {
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            drawTile(g, Minecraft.getInstance().font, i, getX(), getY(), i == picked, lit);
            if (isFocused() && byKey) {
                g.renderOutline(getX() + 1, getY() + 1, TILE - 2, TILE - 2, 0xFFFFFFFF);
                g.renderOutline(getX() + 2, getY() + 2, TILE - 4, TILE - 4, 0xFF000000);
            }
        }

        /** What it is is not told before it is turned over. */
        @Override
        public NarrationPriority narrationPriority() {
            return allTurned() ? super.narrationPriority() : NarrationPriority.NONE;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            out.add(NarratedElementType.TITLE, RevealScreen.summary(choice.pull().finishes().get(i)));
            out.add(NarratedElementType.POSITION, Component.translatable(Texts.TEN_AT, i + 1, tiles.size()));
            out.add(NarratedElementType.USAGE, Component.translatable(isFocused() ? "narration.button.usage.focused"
                    : "narration.button.usage.hovered"));
        }
    }

    /** A button that can have the focus and is read out also while it does nothing, grey: then it says why. */
    private static final class Action extends Button {
        @Nullable
        private Component why;

        private Action(Component label, Runnable press) {
            super(0, 0, BUTTON_W, 20, label, b -> press.run(), DEFAULT_NARRATION);
        }

        private Action at(int x, int y, int width) {
            setX(x);
            setY(y);
            setWidth(width);
            return this;
        }

        /** @param why it does nothing; null when it does */
        private void off(@Nullable Component why) {
            this.why = why;
        }

        @Override
        public void onPress() {
            if (why == null) {
                super.onPress();
            } else {
                Minecraft.getInstance().getNarrator().sayNow(why);
            }
        }

        @Override
        public void playDownSound(SoundManager sounds) {
            if (why == null) {
                super.playDownSound(sounds);
            }
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            // inactive, the game would give it neither the focus nor a voice; it is so only for how it is drawn
            active = why == null;
            super.renderWidget(g, mouseX, mouseY, partialTick);
            active = true;
        }

        @Override
        public void updateWidgetNarration(NarrationElementOutput out) {
            super.updateWidgetNarration(out);
            if (why != null) {
                out.add(NarratedElementType.HINT, why);
            }
        }
    }

    private static int argb(float alpha, int rgb) {
        int a = Math.max(4, Math.min(255, Math.round(alpha * 255)));
        return a << 24 | rgb;
    }
}
