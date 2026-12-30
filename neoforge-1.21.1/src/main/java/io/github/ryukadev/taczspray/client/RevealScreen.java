package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.ResultLine;
import io.github.ryukadev.taczspray.net.RevealMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The reveal after a spray: the screen dims and a reel of finishes scrolls, easing out over six to seven and a half
 * seconds onto the one the gun got, the marker not always mid-cell; each reveal its own ending, from a crisp stop to a
 * long slow creep over the last cell. Then that cell grows in the middle, rings of its grade's colour spread, the name
 * twice the size and under it the grade, wear band and wear. A tick for each cell passing the marker, the landing's
 * sound by grade. Then the winning cell grows into a stage with the pattern and the gun itself, turning (the gun is
 * in the off hand, which TaCZ does not draw in first person), and the wear bar under the text.
 * <p>
 * Any key or click skips it (but not in its first moments, so the click that finished the spray does not, nor a key
 * held since before it opened, as sneak or a movement key, until it is let go); taking
 * damage closes it. Either way, if the finish was not shown yet it is put in the chat. Once shown, any key or click
 * closes it. The reel is the server's; this only plays it.
 */
public final class RevealScreen extends Screen implements DrawsGuns {
    /** Input in the first moments is the spray's own, not a skip. */
    private static final long GRACE_MS = 300;

    private static final int BLOCK_H = 172;
    private static final int SUB = 0xD0D0D0;
    private static final int HINT = 0x8A8A8A;
    private static final int WEAR_W = 160;

    private final RevealMessage reveal;
    private final RevealShow show;
    /** The gun the winning cell is shown by; empty when it is shown by a picture. */
    private ItemStack winnersGun = ItemStack.EMPTY;
    private int lastHurt = -1;
    private final HeldKeys held = HeldKeys.now();

    private RevealScreen(RevealMessage reveal) {
        super(Component.translatable("taczspray.reveal.title"));
        this.reveal = reveal;
        // how long it takes and how it ends is only the show, so drawn here; the reel and where it stops are the server's
        show = new RevealShow(cells(reveal), reveal.winAt(), reveal.land(), reveal.won().grade(), (float) Math.random());
    }

    private List<RevealShow.Cell> cells(RevealMessage reveal) {
        List<RevealShow.Cell> cells = new ArrayList<>();
        for (RevealMessage.Cell c : reveal.reel()) {
            Preview preview = ClientCatalog.preview(c.id(), c.look());
            ItemStack gun = preview.drawsGun() ? Preview.carrying(reveal.gun(), c.id(), c.look(), c.grade())
                    : ItemStack.EMPTY;
            if (cells.size() == reveal.winAt()) {
                winnersGun = gun;
            }
            cells.add(new RevealShow.Cell(ClientCatalog.lookName(c.look()).getString(), c.grade(),
                    (g, x, y, size) -> preview.draw(g, gun, x, y, size)));
        }
        return cells;
    }

    @Override
    protected void init() {
        GunModel.prepare(reveal.gun());
        wantWinner();
    }

    /**
     * The gun as it was painted is worked out before any other (its region, if not ready); for nobody, as the screen
     * draws it.
     */
    private void wantWinner() {
        FinishTextures.instance().want(reveal.gun(), Holder.NONE, ComposeQueue.Rank.SCREEN);
        if (!winnersGun.isEmpty()) {
            FinishTextures.instance().want(winnersGun, Holder.NONE, ComposeQueue.Rank.SCREEN);
        }
    }

    public static void open(RevealMessage reveal) {
        Minecraft.getInstance().setScreen(new RevealScreen(reveal));
    }

    public static int gradeColour(int grade) {
        return ResultLine.gradeColour(grade);
    }

    /** The screen dims the world itself, as it opens; no blur or menu background over the game. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        return !held.fresh(key) || input();
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        held.released(key);
        return super.keyReleased(key, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return input();
    }

    /** A skip while it plays, a close once the finish is shown; nothing in its first moments. */
    private boolean input() {
        long t = show.elapsed();
        if (t >= GRACE_MS) {
            close(!show.told(t));
        }
        return true;
    }

    /** Taking damage closes it: there may be someone to deal with. */
    @Override
    public void tick() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (lastHurt >= 0 && player.hurtTime > lastHurt) {
            close(!show.told(show.elapsed()));
            return;
        }
        lastHurt = player.hurtTime;
        wantWinner();
    }

    private void close(boolean unseen) {
        if (unseen) {
            Minecraft.getInstance().gui.getChat().addMessage(resultLine(reveal.won()));
        }
        onClose();
    }

    /** The finish as one chat line: its name and grade in the grade's colour, the band and wear where wear shows. */
    public static Component resultLine(Finish finish) {
        return ResultLine.of(finish, ClientCatalog.lookName(finish.look()), ClientCatalog.wear().shown());
    }

    /** The wear band and the wear as the screens say them, or nothing where this server does not show wear. */
    public static String worn(Finish finish) {
        return ClientCatalog.wear().shown() ? FinishText.band(finish.band()).getString() + " "
                + FinishText.wear(finish.wear()) : "";
    }

    /** The same without the chat line's lead-in, for a screen: name · grade · band wear, or without the last two. */
    public static Component summary(Finish finish) {
        return summary(finish, ClientCatalog.lookName(finish.look()).getString());
    }

    /** {@link #summary(Finish)} in at most {@code width}: a name too long for it is cut, the grade and wear are not. */
    static Component summary(Finish finish, Font font, int width) {
        Component whole = summary(finish);
        if (font.width(whole) <= width) {
            return whole;
        }
        String name = ClientCatalog.lookName(finish.look()).getString();
        return summary(finish, RevealShow.fit(font, name, width - font.width(whole) + font.width(name)));
    }

    private static Component summary(Finish finish, String name) {
        Style colour = Style.EMPTY.withColor(TextColor.fromRgb(gradeColour(finish.grade())));
        Component dot = Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY);
        MutableComponent line = Component.empty()
                .append(Component.literal(name).withStyle(colour)).append(dot)
                .append(FinishText.grade(finish.grade()).copy().withStyle(colour));
        String worn = worn(finish);
        return worn.isEmpty() ? line : line.append(dot).append(worn);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long t = show.elapsed();
        int ry = Math.max(8, (height - BLOCK_H) / 2);
        show.drawReel(g, t, width, height, ry);
        if (!show.told(t)) {
            Font font = Minecraft.getInstance().font;
            String skip = Component.translatable("taczspray.reveal.skip").getString();
            g.drawString(font, skip, (width - font.width(skip)) / 2, hintY(ry), HINT, true);
        }
        if (show.onStage(t)) {
            // above the reel's names: text sits a little in front of the fills drawn at the same depth
            g.pose().pushPose();
            g.pose().translate(0, 0, 100);
            show.drawStage(g, t, width, ry, (on, x, y, w, h, yaw) -> {
                GunModel.draw(on, reveal.gun(), x, y, w, h, yaw);
                return null;
            }, null);
            if (show.told(t)) {
                drawText(g, ry);
            }
            g.pose().popPose();
        }
    }

    private void drawText(GuiGraphics g, int ry) {
        Finish won = reveal.won();
        int colour = gradeColour(won.grade());
        int cx = width / 2;
        Font font = Minecraft.getInstance().font;
        // a darker backing, so the chat behind the screen does not show through the text
        int back = Math.min(width - 8, 340);
        g.fill(cx - back / 2, ry + 94, cx + back / 2, hintY(ry) + 12, 0xB0000000);
        // twice the size, unless that is too wide (a long name in some languages); then cut if still too wide
        int room = width - 16;
        String title = show.winner();
        int scale = font.width(title) * 2 <= room ? 2 : 1;
        title = RevealShow.fit(font, title, room / scale);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        g.drawString(font, title, Math.round((cx - font.width(title) * scale / 2f) / scale),
                Math.round((ry + 100 + (2 - scale) * 4.5f) / scale), 0xFFFFFF, true);
        g.pose().popPose();
        String grade = FinishText.grade(won.grade()).getString();
        String worn = worn(won);
        String rest = worn.isEmpty() ? "" : "  " + worn;
        int sx = cx - (font.width(grade) + font.width(rest)) / 2;
        g.drawString(font, grade, sx, ry + 128, colour, true);
        g.drawString(font, rest, sx + font.width(grade), ry + 128, SUB, true);
        if (ClientCatalog.wear().shown()) {
            WearBar.draw(g, cx - WEAR_W / 2, ry + 144, WEAR_W, 4, won.band(), won.wear(), ClientCatalog.bands());
        }
        String hint = Component.translatable("taczspray.reveal.continue").getString();
        g.drawString(font, hint, cx - font.width(hint) / 2, hintY(ry), HINT, true);
    }

    /** Where the line about keys goes: under the wear bar, or in its place where this server does not show wear. */
    private static int hintY(int ry) {
        return ry + (ClientCatalog.wear().shown() ? 164 : 146);
    }
}
