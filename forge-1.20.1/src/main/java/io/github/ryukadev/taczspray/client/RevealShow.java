package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.ResultLine;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

import javax.annotation.Nullable;
import java.util.List;

/**
 * A reel of finishes that scrolls and slows down until the marker stands on the one that was got, and the stage that
 * cell then grows into, a gun turning on it: what a screen that reveals a finish shows, with its sounds. What is
 * written under it, and what a key does, is the screen's.
 */
public final class RevealShow {
    private static final long DIM_MS = 300;
    private static final long SHORTEST_MS = 6000;
    private static final long LONGEST_MS = 7500;
    private static final float CRISP = 2.6f;
    private static final float CREEP = 4.8f;
    private static final long GROW_MS = 400;
    private static final long RINGS_MS = 700;
    private static final long TWINKLE_MS = 250;

    private static final int TILE = 60;
    private static final int STEP = TILE + 4;
    private static final int REEL_H = 72;
    private static final int REEL_W = 600;
    private static final int FADE = 18;
    private static final int BACKGROUND = 0x151515;
    private static final int DIM = 0x08060C;
    private static final int GOLD = 0xF2C14E;
    private static final int STAGE_W = 300;
    private static final int STAGE_H = 96;
    private static final int UNDER = 0x9A9A9A;
    private static final int SAID = 0xB4B4B4;

    /** Draws what stands for a finish as a square. */
    interface Picture {
        void draw(GuiGraphics g, int x, int y, int size);
    }

    record Cell(String name, int grade, Picture picture) {
    }

    /**
     * Draws the gun on the stage: its middle, the room it has, and which way it is turned. What it gives back is said
     * under the gun; null for nothing.
     */
    interface OnStage {
        @Nullable
        String draw(GuiGraphics g, float x, float y, float w, float h, float yaw);
    }

    private final List<Cell> reel;
    private final int winAt;
    private final double land;
    private final int grade;
    private final float power;
    private final long reelMs;
    private final long landedAt;
    private final long revealAt;
    private final long textAt;
    private long start = Util.getMillis();
    private int ticks = -1;
    private boolean landed;
    private boolean twinkled;

    /**
     * @param reel  the cells it scrolls past; one alone is shown at once
     * @param winAt the cell it stops on
     * @param land  how far from that cell's middle the marker stops, as a share of a cell
     * @param grade of the finish that was got: the stage's colour, and the landing's sound
     * @param u     0 to 1: how long it takes and how it ends, from a crisp stop to a long creep
     */
    RevealShow(List<Cell> reel, int winAt, double land, int grade, float u) {
        this.reel = List.copyOf(reel);
        this.winAt = winAt;
        this.land = land;
        this.grade = grade;
        power = CRISP + (CREEP - CRISP) * u;
        // a can for one finish has nothing to scroll past: the reel is that one cell, shown at once
        reelMs = reel.size() > 1 ? SHORTEST_MS + Math.round((LONGEST_MS - SHORTEST_MS) * u) : 1;
        landedAt = DIM_MS + reelMs;
        revealAt = landedAt + 150;
        textAt = revealAt + 300;
    }

    /** What the cell it stops on is called. */
    String winner() {
        return reel.get(winAt).name();
    }

    /** Milliseconds since it began. A screen asks once a frame and draws all of it as of then. */
    long elapsed() {
        return Util.getMillis() - start;
    }

    /** Goes on from where the reel has stopped, and the finish grows onto its stage; nothing once it has. */
    void skip() {
        start = Math.min(start, Util.getMillis() - revealAt);
    }

    /** Whether the reel stands still on what was got. */
    public boolean stopped() {
        return elapsed() >= landedAt;
    }

    /** Whether the finish has begun to grow onto its stage by then. */
    boolean onStage(long t) {
        return t >= revealAt;
    }

    /** Whether the finish has been shown by then, and what is said of it is written. */
    boolean told(long t) {
        return t >= textAt;
    }

    /** The world dimmed, the reel with its top at {@code ry}, and the sounds. */
    void drawReel(GuiGraphics g, long t, int width, int height, int ry) {
        float dim = clamp01(t / (float) DIM_MS);
        g.fill(0, 0, width, height, argb(0.78f * dim, DIM));
        int rw = Math.min(REEL_W, width - 32);
        int rx = (width - rw) / 2;
        scroll(g, t, rx, ry, rw);
        sounds(t);
    }

    private void scroll(GuiGraphics g, long t, int rx, int ry, int rw) {
        float p = clamp01((t - DIM_MS) / (float) reelMs);
        // the winner's middle reaches the marker less the landing offset, so the marker stops inside its cell
        float off = (1 - (float) Math.pow(1 - p, power)) * (winAt + (float) land) * STEP;
        int centre = rx + rw / 2;
        g.fill(rx, ry, rx + rw, ry + REEL_H, opaque(BACKGROUND));
        g.enableScissor(rx, ry, rx + rw, ry + REEL_H);
        int ty = ry + (REEL_H - TILE) / 2;
        for (int i = 0; i < reel.size(); i++) {
            int tx = Math.round(centre - off + i * STEP - TILE / 2f);
            if (tx + TILE < rx || tx > rx + rw) {
                continue;
            }
            drawCell(g, i, tx, ty, TILE, true);
        }
        boolean stopped = t >= landedAt;
        int marker = stopped ? ResultLine.gradeColour(grade) : GOLD;
        g.fill(centre - 1, ry, centre + 1, ry + REEL_H, opaque(marker));
        g.fill(centre - 3, ry, centre + 3, ry + 2, opaque(GOLD));
        g.fill(centre - 3, ry + REEL_H - 2, centre + 3, ry + REEL_H, opaque(GOLD));
        // the ends fade into the dark
        for (int k = 0; k < FADE; k++) {
            int fade = argb(1 - k / (float) FADE, BACKGROUND);
            g.fill(rx + k, ry, rx + k + 1, ry + REEL_H, fade);
            g.fill(rx + rw - 1 - k, ry, rx + rw - k, ry + REEL_H, fade);
        }
        g.disableScissor();
        // a tick each time a cell's edge crosses the marker
        int n = (int) Math.floor((off + STEP / 2f) / STEP);
        if (n != ticks && t < landedAt + 30 && t >= DIM_MS) {
            ticks = n;
            play(SoundEvents.NOTE_BLOCK_HAT.value(), 1.6f, 0.35f);
        }
    }

    /** A cell: its pattern, the grade's colour along the bottom, the name in the corner. */
    private void drawCell(GuiGraphics g, int i, int x, int y, int size, boolean named) {
        int colour = ResultLine.gradeColour(reel.get(i).grade());
        g.fill(x - 1, y - 1, x + size + 1, y + size + 1, opaque(0x000000));
        reel.get(i).picture().draw(g, x, y, size);
        int bar = size >= 50 ? 5 : 3;
        g.fill(x, y + size - bar, x + size, y + size, opaque(colour));
        if (named) {
            Font font = Minecraft.getInstance().font;
            String name = fit(font, reel.get(i).name(), size - 6);
            g.drawString(font, name, x + 4, y + 3, 0xFFFFFF, true);
        }
    }

    /** As much of {@code s} as fits in {@code width}, ending in "..." when it was cut. */
    static String fit(Font font, String s, int width) {
        if (font.width(s) <= width) {
            return s;
        }
        String more = CommonComponents.ELLIPSIS.getString();
        return font.plainSubstrByWidth(s, Math.max(0, width - font.width(more))) + more;
    }

    /**
     * Once {@link #onStage}: rings of the grade's colour, and the winning cell growing into the stage.
     *
     * @param under written in the stage's corner under the gun, which makes room for it; null for nothing
     */
    void drawStage(GuiGraphics g, long t, int width, int ry, @Nullable OnStage gun, @Nullable String under) {
        int colour = ResultLine.gradeColour(grade);
        int cx = width / 2;
        int cy = ry + REEL_H / 2;
        // rings of the grade's colour spreading out
        float rp = clamp01((t - revealAt) / (float) RINGS_MS);
        for (int k = 0; k < 3; k++) {
            float r = (rp * 1.5f - k * 0.25f) * 140;
            if (r > 0 && r < 140) {
                ring(g, cx, cy, r, argb(1 - r / 140, colour));
            }
        }
        // the winning cell grows into a stage: the pattern on the left, the gun turning to the right of it
        float p = outQuart(clamp01((t - revealAt) / (float) GROW_MS));
        int sw = Math.round(TILE + (Math.min(STAGE_W, width - 24) - TILE) * p);
        int sh = Math.round(TILE + (STAGE_H - TILE) * p);
        int x = cx - sw / 2;
        int y = cy - sh / 2;
        g.fill(x - 2, y - 2, x + sw + 2, y + sh + 2, opaque(colour));
        g.fill(x, y, x + sw, y + sh, opaque(BACKGROUND));
        int swatch = sh - 12;
        drawCell(g, winAt, x + 6, y + 6, swatch, false);
        if (p > 0.6f && gun != null) {
            int gx = x + 6 + swatch + (sw - swatch - 6) / 2;
            float yaw = (float) Math.sin((t - revealAt) / 1100.0) * 28;
            g.enableScissor(x, y, x + sw, y + sh);
            if (under == null) {
                gun.draw(g, gx, cy, sw - swatch - 30, sh - 20, yaw);
            } else {
                String said = gun.draw(g, gx, cy - 4, sw - swatch - 30, sh - 24, yaw);
                Font font = Minecraft.getInstance().font;
                if (said != null) {
                    said = fit(font, said, sw - swatch - 17);
                    g.drawString(font, said, gx - font.width(said) / 2, y + sh - 24, SAID, true);
                }
                String name = fit(font, under, sw - swatch - 17);
                g.drawString(font, name, x + sw - 5 - font.width(name), y + sh - 12, UNDER, true);
            }
            g.disableScissor();
        }
    }

    /** The landing: the first three grades one sound, the fourth with a twinkle after it, the fifth its own. */
    private void sounds(long t) {
        if (t >= landedAt && !landed) {
            landed = true;
            if (grade >= 5) {
                play(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.6f);
            } else {
                play(SoundEvents.PLAYER_LEVELUP, 1f, 0.6f);
            }
        }
        if (grade == 4 && t >= landedAt + TWINKLE_MS && !twinkled) {
            twinkled = true;
            play(SoundEvents.FIREWORK_ROCKET_TWINKLE, 1f, 0.7f);
        }
    }

    /** A ring three pixels thick, as squares round the circle. */
    private static void ring(GuiGraphics g, int cx, int cy, float r, int argb) {
        int n = Math.max(24, (int) (Math.PI * r));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            int x = cx + (int) Math.round(Math.cos(a) * r);
            int y = cy + (int) Math.round(Math.sin(a) * r);
            g.fill(x - 1, y - 1, x + 2, y + 2, argb);
        }
    }

    private static float outQuart(float p) {
        float q = 1 - p;
        return 1 - q * q * q * q;
    }

    private static float clamp01(float x) {
        return Math.max(0f, Math.min(1f, x));
    }

    /** Text with an alpha under 4 is drawn opaque by the font; keeps it at least 4. */
    private static int argb(float alpha, int rgb) {
        int a = Math.max(4, Math.min(255, Math.round(alpha * 255)));
        return a << 24 | rgb;
    }

    private static int opaque(int rgb) {
        return 0xFF000000 | rgb;
    }

    static void play(SoundEvent event, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }
}
