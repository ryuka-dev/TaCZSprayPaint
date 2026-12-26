package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.Scene;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.client.ui.Words;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * The one gun a screen shows in the round ({@link Scene.Stage}): the player's own of that kind, or a new one when
 * they carry none, with the look the scene says, whatever it has. Its textures are asked for before any other, and
 * until they are there the gun stays as it was last shown. What it is drawn with is what it is drawn with in the hand,
 * so that a look put on it is there as the screen closes. Render thread.
 */
final class StageGun {
    /** Seen from a little in front of its side; it swings around that. */
    static final float ANGLE = -16;
    static final float SWING = 8;
    private static final double SWING_MS = 1600;
    /** For how long nothing is said of a look that is not ready: most are within a few frames. */
    private static final int PATIENCE_MS = 250;

    @Nullable
    private Scene.Stage stage;
    /** What it is a copy of ({@link ScreenFacts#gun}). */
    private ItemStack from = ItemStack.EMPTY;
    @Nullable
    private PreviewedGun next;
    /** What was last ready, of the same gun. */
    @Nullable
    private PreviewedGun shown;
    /** A frame of the screen was drawn. */
    private boolean begun;
    private long since;

    /** What it is to show. To be called before drawing; the same again costs nothing. */
    void show(@Nullable Scene.Stage now) {
        if (now == stage) {
            return;
        }
        boolean same = now != null && now.equals(stage);
        if (now == null || stage == null || !now.gun().equals(stage.gun())) {
            shown = null;
        }
        stage = now;
        if (!same) {
            make();
        }
    }

    /** Each tick: the player's gun may be another now. */
    void tick() {
        if (stage != null && ScreenFacts.gun(stage.gun()) != from) {
            make();
        }
    }

    private void make() {
        if (stage == null) {
            next = null;
            return;
        }
        from = ScreenFacts.gun(stage.gun());
        next = from.isEmpty() ? null : stage.painted() ? PreviewedGun.painted(from)
                : PreviewedGun.of(from, stage.pick());
        since = Util.getMillis();
    }

    /** @return what is to be said under it; null for nothing */
    @Nullable
    String draw(GuiGraphics g, Op.Gun at) {
        return draw(g, at, ANGLE + SWING * (float) Math.sin(Util.getMillis() / SWING_MS));
    }

    /** @param yaw as {@link GunModel#draw}'s */
    @Nullable
    String draw(GuiGraphics g, Op.Gun at, float yaw) {
        if (stage == null) {
            return null;
        }
        if (next == null) {
            return Component.translatable(Texts.TIP_NONE).getString();
        }
        boolean opening = !begun;
        begun = true;
        LookState state = next.finish() == null ? LookState.NONE : next.state();
        boolean there = state == LookState.NONE || state == LookState.READY || state == LookState.UNSUPPORTED;
        if (there) {
            shown = next;
        }
        // drawing it asks for what it is drawn with; so where the last look is shown meanwhile, that is done here
        PreviewedGun drawn = shown == null || !there && !next.ask() ? next : shown;
        if (!drawn.measured()) {
            return measure(drawn, there, opening);
        }
        ScreenCounts.gun();
        boolean seen = drawn.draw(g, (at.x0() + at.x1()) / 2, (at.y0() + at.y1()) / 2, at.x1() - at.x0(),
                at.y1() - at.y0(), yaw);
        if (!seen) {
            return Component.translatable(Texts.TIP_NONE).getString();
        }
        if (!there) {
            return Util.getMillis() - since < PATIENCE_MS ? null : Component.translatable(Texts.TIP_WAIT).getString();
        }
        return next.named() && state != LookState.UNSUPPORTED ? null : refused(next.finish());
    }

    /**
     * A gun never shown before is measured first, which takes as long as drawing it: that has a frame of its own, and
     * not the one a screen opens in, which has the whole page to make; until it is told how large it is nothing of it is
     * drawn. What it is drawn with is asked for at once.
     */
    @Nullable
    private String measure(PreviewedGun gun, boolean there, boolean opening) {
        if (!there) {
            next.ask();
        }
        if (!opening && gun.prepare()) {
            ScreenCounts.gun();
        }
        return null;
    }

    /** Why the look is not to be seen on it. */
    private String refused(@Nullable Finish finish) {
        if (stage.pick() == null && finish == null || next.refused()) {
            return Component.translatable(Texts.TIP_NONE).getString();
        }
        String look = finish != null ? finish.look() : stage.pick().look();
        return Component.translatable(Texts.MISSING, Words.plain(ClientCatalog.lookName(look).getString(), look))
                .getString();
    }
}
