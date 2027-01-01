package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.ryukadev.taczspray.client.ui.Layers;
import io.github.ryukadev.taczspray.client.ui.Op;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Draws what a scene is made of ({@link Op}), layer by layer ({@link Layers}), each over those before it. The game draws
 * a screen's things into depth as well as colour, letters a little nearer than what is under them, so what comes after
 * letters is moved nearer.
 *
 * <p>The fills of a layer go out together, and so do its letters; pictures are drawn at once, after what waits.
 */
final class ScenePainter {
    /** What the operations leave to the screen they are drawn for. */
    interface Parts {
        /** Whether a button that can be pressed is drawn lit. */
        boolean lit(String node);

        /**
         * Draws the gun in the round, fitted to the rectangle; the clipping and the depth are seen to.
         *
         * @return what is to be written under it, in one line; null for nothing
         */
        @Nullable
        String gun(GuiGraphics g, Op.Gun at);

        /** Draws what was typed into the field. @return whether its hint is left out */
        boolean typed(GuiGraphics g, Op.Edit at);
    }

    /** How much nearer what covers letters is drawn; the game draws letters with a shadow 0.03 nearer than the rest. */
    private static final float NEARER = 0.05f;
    private static final String[] STAR = {
            "....#....",
            "...###...",
            "...###...",
            "#########",
            ".#######.",
            "..#####..",
            ".#######.",
            ".###.###.",
            ".#.....#."};
    private static final String[] STAR_EMPTY = {
            "....#....",
            "...#.#...",
            "...#.#...",
            "####.####",
            ".#.....#.",
            "..#...#..",
            ".#..#..#.",
            ".#.#.#.#.",
            ".##...##."};
    private static final String[] LOCK = {
            "..###..",
            ".#...#.",
            ".#...#.",
            "#######",
            "#######",
            "###.###",
            "###.###",
            "#######"};
    private static final int[][][] MARKS = {runs(STAR), runs(STAR_EMPTY), runs(LOCK)};
    private static final int[][][] OUTLINES = {runs(grown(STAR)), runs(grown(STAR_EMPTY)), runs(grown(LOCK))};

    private final GuiGraphics g;
    private final Font font;
    private final Parts parts;
    /** Letters were drawn since things were last moved nearer. */
    private boolean letters;
    private boolean clipped;

    private ScenePainter(GuiGraphics g, Font font, Parts parts) {
        this.g = g;
        this.font = font;
        this.parts = parts;
    }

    /** Draws a scene. What the screen draws afterwards covers it, whatever its depth. */
    static void paint(GuiGraphics g, Font font, Parts parts, List<Layers.Layer> scene) {
        ScenePainter p = new ScenePainter(g, font, parts);
        g.pose().pushPose();
        try {
            for (Layers.Layer layer : scene) {
                p.draw(layer);
            }
        } finally {
            g.flush();
            if (p.clipped) {
                g.disableScissor();
            }
            g.pose().popPose();
        }
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    private void draw(Layers.Layer layer) {
        if (letters) {
            g.pose().translate(0, 0, NEARER);
            letters = false;
        }
        if (layer.kind() == Layers.Kind.PICTURE || layer.kind() == Layers.Kind.BUTTON) {
            g.flush();
        }
        for (Op op : layer.ops()) {
            draw(op);
        }
    }

    private void draw(Op op) {
        if (op instanceof Op.Text t) {
            text(t);
        } else if (op instanceof Op.Fill f) {
            fill(f.x0(), f.y0(), f.x1(), f.y1(), f.argb());
        } else if (op instanceof Op.Frame f) {
            frame(f.x0(), f.y0(), f.x1(), f.y1(), f.argb());
        } else if (op instanceof Op.Swatch s) {
            picture(g, s.look(), s.x(), s.y(), s.w(), s.h(), s.tint());
        } else if (op instanceof Op.Icon i) {
            mark(i);
        } else if (op instanceof Op.Button b) {
            button(b);
        } else if (op instanceof Op.Silhouette s) {
            silhouette(s);
        } else if (op instanceof Op.Bar b) {
            fill(b.x(), b.y0(), b.x() + 6, b.y1(), 0xFF000000);
            fill(b.x(), b.from(), b.x() + 6, b.to(), 0xFF808080);
            fill(b.x(), b.from(), b.x() + 5, b.to() - 1, 0xFFC0C0C0);
        } else if (op instanceof Op.Edit e) {
            fill(e.x() - 1, e.y() - 1, e.x() + e.w() + 1, e.y() + e.h() + 1, 0xFFA0A0A0);
            fill(e.x(), e.y(), e.x() + e.w(), e.y() + e.h(), 0xFF000000);
            if (!parts.typed(g, e)) {
                line(e.hint(), e.x() + 4, e.y() + (float) Math.floor((e.h() - 8) / 2), 0x707070, true);
            }
            letters = true;
        } else if (op instanceof Op.Gun gun) {
            String under = inside(g, gun, () -> parts.gun(g, gun));
            if (under != null) {
                line(under, (float) Math.rint((gun.x0() + gun.x1() - font.width(under)) / 2), gun.y1() - 8, 0xB4B4B4,
                        true);
            }
        } else if (op instanceof Op.Clip c) {
            g.flush();
            g.enableScissor((int) Math.floor(c.x0()), (int) Math.floor(c.y0()), (int) Math.ceil(c.x1()),
                    (int) Math.ceil(c.y1()));
            clipped = true;
        } else if (op instanceof Op.Unclip) {
            g.flush();
            g.disableScissor();
            clipped = false;
        }
    }

    // --- fills and letters

    private void fill(float x0, float y0, float x1, float y1, int argb) {
        Matrix4f m = g.pose().last().pose();
        VertexConsumer to = g.bufferSource().getBuffer(RenderType.gui());
        int a = argb >>> 24;
        int r = argb >> 16 & 0xFF;
        int gr = argb >> 8 & 0xFF;
        int b = argb & 0xFF;
        to.vertex(m, x0, y0, 0).color(r, gr, b, a).endVertex();
        to.vertex(m, x0, y1, 0).color(r, gr, b, a).endVertex();
        to.vertex(m, x1, y1, 0).color(r, gr, b, a).endVertex();
        to.vertex(m, x1, y0, 0).color(r, gr, b, a).endVertex();
    }

    private void frame(float x0, float y0, float x1, float y1, int argb) {
        fill(x0, y0, x1, y0 + 1, argb);
        fill(x0, y1 - 1, x1, y1, argb);
        fill(x0, y0 + 1, x0 + 1, y1 - 1, argb);
        fill(x1 - 1, y0 + 1, x1, y1 - 1, argb);
    }

    private void text(Op.Text t) {
        PoseStack pose = g.pose();
        boolean large = t.scale() != 1;
        float x = t.x();
        float y = t.y();
        if (large) {
            pose.pushPose();
            pose.translate(x, y, 0);
            pose.scale(t.scale(), t.scale(), 1);
            x = 0;
            y = 0;
        }
        for (Op.Run run : t.runs()) {
            line(run.text(), x, y, run.colour(), t.shadow());
            if (t.runs().size() > 1) {
                x += font.width(run.text());
            }
        }
        if (large) {
            pose.popPose();
        }
    }

    private void line(String text, float x, float y, int rgb, boolean shadow) {
        letters = true;
        font.drawInBatch(text, x, y, 0xFF000000 | rgb, shadow, g.pose().last().pose(), g.bufferSource(),
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    /** Its face: what is written on it is a text by itself. */
    private void button(Op.Button b) {
        int state = b.face() == Op.Face.OFF ? 0 : b.face() == Op.Face.HOVER || parts.lit(b.node()) ? 2 : 1;
        // drawing what waited turned it off
        RenderSystem.enableBlend();
        g.blitNineSliced(AbstractWidget.WIDGETS_LOCATION, (int) Math.rint(b.x()), (int) Math.rint(b.y()),
                (int) Math.rint(b.w()), (int) Math.rint(b.h()), 20, 4, 200, 20, 0, 46 + 20 * state);
    }

    // --- pictures

    /**
     * A look's picture filling a rectangle, as {@link Op.Swatch} says; its dark ground while there is none yet. Drawn at
     * once, over what waits. For screens that draw one by themselves too.
     */
    static void swatch(GuiGraphics g, String look, float x, float y, float w, float h, float tint) {
        g.flush();
        picture(g, look, x, y, w, h, tint);
    }

    private static void picture(GuiGraphics g, String look, float x, float y, float w, float h, float tint) {
        Swatches.Picture p = Swatches.of(look);
        if (p == null || p.icon()) {
            ground(g, x, y, w, h, tint == 1 ? 0xFF1B1B1F : 0xFF101012);
        }
        if (p == null) {
            return;
        }
        RenderSystem.enableBlend();
        g.setColor(tint, tint, tint, 1);
        if (p.icon()) {
            float side = Math.min(w, h);
            stretched(g, p.texture(), x + (w - side) / 2, y + (h - side) / 2, side, side);
        } else {
            int k = p.width() >= 64 ? 1 : 2;
            // so that a part of a texel left at the edge is a part of one: in 64ths
            tiled(g, p.texture(), x, y, w, h, Math.round(w * 64), Math.round(h * 64), p.width() * k * 64,
                    p.height() * k * 64);
        }
        g.setColor(1, 1, 1, 1);
    }

    private static void ground(GuiGraphics g, float x, float y, float w, float h, int argb) {
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(w, h, 1);
        g.fill(0, 0, 1, 1, argb);
        pose.popPose();
    }

    private static void stretched(GuiGraphics g, ResourceLocation id, float x, float y, float w, float h) {
        tiled(g, id, x, y, w, h, 1, 1, 1, 1);
    }

    /** @param u, v how much of the texture is seen, of {@code across} by {@code down} the whole: more of it repeats */
    private static void tiled(GuiGraphics g, ResourceLocation id, float x, float y, float w, float h, int u, int v,
                              int across, int down) {
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(w, h, 1);
        g.blit(id, 0, 0, 1, 1, 0, 0, u, v, across, down);
        pose.popPose();
    }

    private void silhouette(Op.Silhouette s) {
        Silhouettes.Shape shape = Silhouettes.of(s.gun());
        if (shape == null) {
            return;
        }
        RenderSystem.enableBlend();
        float k = Math.min(s.w() / shape.width(), s.h() / shape.height());
        float w = shape.width() * k;
        float h = shape.height() * k;
        stretched(g, shape.texture(), s.x() + (s.w() - w) / 2, s.y() + (s.h() - h) / 2, w, h);
    }

    /**
     * Draws a gun in the round clipped to its place, and lets what comes after it cover it: a gun is as deep as it is
     * long, and is drawn in front of a screen's flat things.
     */
    static <T> T inside(GuiGraphics g, Op.Gun at, Supplier<T> draw) {
        g.flush();
        g.enableScissor((int) Math.floor(at.x0()) - 4, (int) Math.floor(at.y0()) - 2, (int) Math.ceil(at.x1()) + 4,
                (int) Math.ceil(at.y1()) + 2);
        try {
            T drawn = draw.get();
            g.flush();
            // only there, the scissor seeing to that
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            return drawn;
        } finally {
            g.disableScissor();
        }
    }

    // --- the small marks

    private void mark(Op.Icon i) {
        if (i.outlined()) {
            for (int[] r : OUTLINES[i.mark().ordinal()]) {
                fill(i.x() + r[0] - 1, i.y() + r[2] - 1, i.x() + r[1] - 1, i.y() + r[2], 0xFF000000);
            }
        }
        for (int[] r : MARKS[i.mark().ordinal()]) {
            fill(i.x() + r[0], i.y() + r[2], i.x() + r[1], i.y() + r[2] + 1, 0xFF000000 | i.colour());
        }
    }

    /** A mark's rows as runs: where each begins and ends, and in which row. */
    private static int[][] runs(String[] rows) {
        List<int[]> out = new ArrayList<>();
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                int from = x;
                while (x < rows[y].length() && rows[y].charAt(x) == '#') {
                    x++;
                }
                if (x > from) {
                    out.add(new int[]{from, x, y});
                }
            }
        }
        return out.toArray(new int[0][]);
    }

    /** The mark a pixel wider every way, so one row and one column more on each side. */
    private static String[] grown(String[] rows) {
        int w = rows[0].length() + 2;
        String[] out = new String[rows.length + 2];
        for (int y = 0; y < out.length; y++) {
            StringBuilder row = new StringBuilder();
            for (int x = 0; x < w; x++) {
                boolean near = false;
                for (int dy = -2; dy <= 0; dy++) {
                    for (int dx = -2; dx <= 0; dx++) {
                        near |= y + dy >= 0 && y + dy < rows.length && x + dx >= 0 && x + dx < rows[0].length()
                                && rows[y + dy].charAt(x + dx) == '#';
                    }
                }
                row.append(near ? '#' : '.');
            }
            out[y] = row.toString();
        }
        return out;
    }
}
