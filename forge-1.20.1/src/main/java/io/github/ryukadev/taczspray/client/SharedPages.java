package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.client.perf.Meter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.fml.ModList;

import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Copies of the textures of painted guns' low-detail models, many in one page, while a shader pack draws the game.
 *
 * <p>Under a shader pack, what the living things of a frame hold and wear is gathered by texture and handed to the
 * graphics card once all of them are drawn: a crowd with the same gun is handed over at once. A painted gun has a
 * texture of its own and is handed over alone, in every pass, which for a crowd costs more than all else painting
 * does. Drawn from one page, painted guns are handed over together, whatever they are and however they are painted.
 *
 * <p>A page is only a copy. What a gun is given stays its own texture ({@link GunTextures#resolve}), and everything
 * else goes by that one: how it is made, counted and let go of. Only where TaCZ takes the buffer it draws a gun's
 * model into ({@link #buffer}) is the page's taken in its place, along with moving the texture coordinates to where
 * the copy lies, so that the two are never apart. Whatever is not in a page (just made, too large, no room left, a
 * model with coordinates off its texture) is drawn with its own texture, which looks the same.
 *
 * <p>Not used without a shader pack (guns are then handed over one by one whatever they are drawn with), with one that
 * draws with specular maps (a page has none), where TaCZ hands each gun over as it is drawn (releases before 1.2.0,
 * screens, the player's own hand), nor with the Accelerated Rendering mod, which gathers guns its own way.
 *
 * <p>All pages are made as the shader pack comes into use, and stay until it does not. While they were made as they were
 * needed, and let go of once empty, one was made every so often as guns come and go, and the frame after was at times
 * some 30 ms longer, spent handing vertices to the graphics driver. Made while the pack is loaded, when no frame is on
 * time anyway, they have not been seen to do that later.
 *
 * <p>Drawing only notes what is wanted; pages change between frames ({@link #tick}, {@link #forget}), when nothing
 * drawn from them is still to be handed over. Render thread only.
 */
public final class SharedPages {
    /** Development: every gun is drawn with its own texture. */
    private static final boolean OFF = Boolean.getBoolean("taczspray.dev.noPages");
    /** A page's side: 16 MB, room for 64 textures of 256 a side. */
    static final int SIDE = 2048;
    /** The smallest and the largest texture put in a page, by its longer side; a smaller one takes as much room. */
    private static final int LEAST = 128;
    private static final int MOST = 512;
    /** How many pages there are (fewer in a development check): what is over is drawn with its own texture. */
    public static final int PAGES = Math.max(1, Integer.getInteger("taczspray.dev.pages", 4));
    /** How many textures are copied into pages in one tick: each is uploaded as a whole. */
    private static final int PLACED_A_TICK = 2;
    /** After how many ticks not drawn a copy makes room for others, once there is no more. */
    private static final int IDLE_TICKS = 100;
    /** How many textures are to be wanted before the first is copied: one or two guns gain nothing from it. */
    private static final int WORTH = 3;
    /** How many ticks after finding no room it is looked for again. */
    private static final int AGAIN_TICKS = 40;
    /** How far off its texture a coordinate may be, for rounding. */
    private static final float ROUNDING = 1e-5f;

    private static final class Page extends AbstractTexture {
        final ResourceLocation id;
        final RenderType type;
        final PageRoom room = new PageRoom(SIDE, LEAST);

        Page(ResourceLocation id) {
            this.id = id;
            this.type = RenderType.entityCutout(id);
        }

        @Override
        public void load(ResourceManager rm) {
        }
    }

    /** What is known of one gun texture, from when it is first drawn until it is let go of. */
    private static final class Spot {
        /** How TaCZ draws the gun with its own texture; drawn any other way it is left as it is. */
        final RenderType own;
        /** The page its copy is in; null for none. */
        @Nullable
        Page page;
        int at;
        int width;
        int height;
        /** Whether it is waiting to be copied. */
        boolean waiting;
        /** Never copied: too large, or its model has coordinates off the texture (which then repeats). */
        boolean unfit;
        /** The tick it was last drawn from its page in. */
        long drawn;
        /** The tick from which room is looked for again. */
        long again;

        Spot(RenderType own) {
            this.own = own;
        }
    }

    private static final Map<ResourceLocation, Spot> spots = new HashMap<>();
    private static final ArrayDeque<ResourceLocation> waiting = new ArrayDeque<>();
    /** All of them while pages are used, none while they are not. */
    private static final Page[] pages = new Page[PAGES];
    private static boolean on;
    /** Development ({@link #ownOnly}). */
    private static boolean ownOnly;
    private static boolean failed;
    /** What was logged last ({@link #say}). */
    private static String said = "";
    /** {@link #drawnFromPages} when pages came into use. */
    private static long drawnBefore;
    private static long ticks;
    private static long drawnFromPages;
    private static long drawnOnOwn;
    private static long movedOut;
    /** How many pages were made so far. */
    private static int made;

    private SharedPages() {
    }

    /** The buffer TaCZ draws a model of this type into: the page's for a painted gun whose texture is in one. */
    public static VertexConsumer buffer(MultiBufferSource buffers, RenderType type) {
        if (!on || ownOnly || buffers instanceof MultiBufferSource.BufferSource) {
            return buffers.getBuffer(type);
        }
        ResourceLocation texture = GunTextures.far();
        if (texture == null) {
            return buffers.getBuffer(type);
        }
        Spot spot = spots.get(texture);
        boolean first = spot == null;
        if (first) {
            spot = new Spot(RenderType.entityCutout(texture));
            spots.put(texture, spot);
        }
        // an attachment's model, drawn inside the gun's, has another type
        if (spot.unfit || spot.own != type) {
            drawnOnOwn += spot.own == type ? 1 : 0;
            return buffers.getBuffer(type);
        }
        if (spot.page == null) {
            drawnOnOwn++;
            if (!spot.waiting && ticks >= spot.again) {
                spot.waiting = true;
                waiting.add(texture);
            }
            // looked at as it is drawn with its own texture first: whether its model keeps to the texture
            return first ? new Moved(buffers.getBuffer(type), spot, 0, 0, 1, 1) : buffers.getBuffer(type);
        }
        spot.drawn = ticks;
        drawnFromPages++;
        Meter.RENDER.shared();
        return moved(buffers.getBuffer(spot.page.type), spot);
    }

    private static Moved moved(VertexConsumer to, Spot spot) {
        float side = SIDE;
        return new Moved(to, spot, PageRoom.x(spot.at) / side, PageRoom.y(spot.at) / side, spot.width / side,
                spot.height / side);
    }

    /** Between frames: whether pages are used now, and a few of the textures waiting are copied into them. */
    static void tick() {
        ticks++;
        String why = whyNot();
        if (why != null) {
            say("their own textures: " + why);
            if (on) {
                on = false;
                clear();
            }
            return;
        }
        if (!on) {
            try {
                make();
            } catch (RuntimeException e) {
                fail(e);
                return;
            }
            on = true;
            drawnBefore = drawnFromPages;
        }
        if (drawnFromPages > drawnBefore) {
            // only once one was: another mod may have the place where TaCZ's models come here
            say("textures they share");
        }
        if (waiting.isEmpty() || waiting.size() < WORTH && spots.values().stream().noneMatch(s -> s.page != null)) {
            return;
        }
        long started = System.nanoTime();
        try {
            int placed = 0;
            while (placed < PLACED_A_TICK && !waiting.isEmpty()) {
                ResourceLocation texture = waiting.poll();
                Spot spot = spots.get(texture);
                if (spot != null && spot.waiting) {
                    spot.waiting = false;
                    if (place(texture, spot)) {
                        placed++;
                    } else if (!spot.unfit) {
                        // no room: nor for the others, until something was not drawn for a while
                        break;
                    }
                }
            }
            if (placed > 0) {
                Meter.RENDER.lap(Meter.Seg.PAGE, started);
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private static void fail(RuntimeException e) {
        failed = true;
        on = false;
        clear();
        TaczSpray.LOG.warn("Could not put painted guns' textures together; each is drawn on its own", e);
    }

    /** Logs what painted guns' low-detail models are drawn with, when it is another than was logged last. */
    private static void say(String drawnWith) {
        if (!drawnWith.equals(said)) {
            said = drawnWith;
            TaczSpray.LOG.info("Painted guns far off are drawn with {}", drawnWith);
        }
    }

    /** Why no pages are used now; null while they are. */
    @Nullable
    private static String whyNot() {
        return OFF ? "switched off" : failed ? "putting them together failed" : !Shaders.inUse() ? "no shader pack"
                : !Models.handed() ? "this TaCZ hands each gun over as it is drawn"
                : Shaders.wantMaps() ? "the shader pack draws with specular maps"
                : Others.gather() ? "Accelerated Rendering is installed" : null;
    }

    private static boolean place(ResourceLocation texture, Spot spot) {
        AbstractTexture own = Minecraft.getInstance().getTextureManager().getTexture(texture, null);
        NativeImage image = own instanceof FinishTexture painted ? painted.getPixels() : null;
        if (spot.unfit || image == null || Math.max(image.getWidth(), image.getHeight()) > MOST) {
            spot.unfit = true;
            return false;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        if (!room(spot, width, height)) {
            spot.again = ticks + AGAIN_TICKS;
            return false;
        }
        spot.width = width;
        spot.height = height;
        spot.drawn = ticks;
        spot.page.bind();
        image.upload(0, PageRoom.x(spot.at), PageRoom.y(spot.at), 0, 0, width, height, false, false, false, false);
        return true;
    }

    /** Finds room for a texture: what there is, or that of others not drawn for a while. */
    private static boolean room(Spot spot, int width, int height) {
        if (roomInPages(spot, width, height)) {
            return true;
        }
        for (Spot other : spots.values()) {
            if (other.page != null && ticks - other.drawn > IDLE_TICKS) {
                leave(other);
                movedOut++;
            }
        }
        return roomInPages(spot, width, height);
    }

    private static boolean roomInPages(Spot spot, int width, int height) {
        for (Page page : pages) {
            int at = page.room.take(width, height);
            if (at != PageRoom.NONE) {
                spot.page = page;
                spot.at = at;
                return true;
            }
        }
        return false;
    }

    /** Makes every page, blank. What goes wrong on the way leaves those made so far to {@link #clear}. */
    private static void make() {
        try (NativeImage blank = new NativeImage(SIDE, SIDE, true)) {
            for (int i = 0; i < PAGES; i++) {
                Page page = new Page(TaczSpray.id("page/" + i));
                pages[i] = page;
                made++;
                Minecraft.getInstance().getTextureManager().register(page.id, page);
                // what went wrong before is not the page's
                for (int k = 0; k < 8 && GlStateManager._getError() != GL11.GL_NO_ERROR; k++) {
                }
                TextureUtil.prepareImage(page.getId(), SIDE, SIDE);
                page.bind();
                blank.upload(0, 0, 0, false);
                int error = GlStateManager._getError();
                if (error != GL11.GL_NO_ERROR) {
                    throw new IllegalStateException("the graphics card did not take a texture of " + SIDE + " a side ("
                            + error + ")");
                }
            }
        }
    }

    private static void leave(Spot spot) {
        if (spot.page != null) {
            spot.page.room.give(spot.at, spot.width, spot.height);
            spot.page = null;
        }
    }

    /** Between frames: a texture is given back to the game, and its copy goes with it. */
    static void forget(ResourceLocation texture) {
        Spot spot = spots.remove(texture);
        if (spot == null) {
            return;
        }
        if (spot.waiting) {
            waiting.remove(texture);
        }
        leave(spot);
    }

    private static void clear() {
        spots.clear();
        waiting.clear();
        for (int i = 0; i < PAGES; i++) {
            if (pages[i] != null) {
                Minecraft.getInstance().getTextureManager().release(pages[i].id);
                pages[i] = null;
            }
        }
    }

    /** Development: how many pages there are now, and how many were made so far. */
    public static int[] held() {
        return new int[]{(int) java.util.Arrays.stream(pages).filter(java.util.Objects::nonNull).count(), made};
    }

    /** Development: from now on, whether every gun is drawn with its own texture, whatever the pages hold. */
    public static void ownOnly(boolean only) {
        ownOnly = only;
    }

    /**
     * Development: how many textures are in a page now, and so far how many guns were drawn from one and, while pages
     * were used, how many with their own, and how many copies made room for others.
     */
    public static long[] counts() {
        return new long[]{spots.values().stream().filter(s -> s.page != null).count(), drawnFromPages, drawnOnOwn,
                movedOut};
    }

    /**
     * Development: what is not as it should be: a copy the graphics card does not hold as the gun's own texture is, or
     * that is drawn from elsewhere than it lies, a copy of a texture that is gone, room taken that no copy has, a page
     * missing or not registered while they are used, or there or registered while they are not. Null when nothing.
     */
    @Nullable
    public static String wrong() {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < PAGES; i++) {
            Page page = pages[i];
            if (on != (page != null)) {
                out.append("page ").append(i).append(on ? " missing; " : " kept though they are not used; ");
            }
            if (page == null) {
                if (textures.getTexture(TaczSpray.id("page/" + i), null) != null) {
                    out.append("page ").append(i).append(" registered and not kept; ");
                }
                continue;
            }
            if (textures.getTexture(page.id, null) != page) {
                out.append("page ").append(i).append(" is not what is registered as it; ");
            }
            if (!page.room.empty() && spots.values().stream().noneMatch(s -> s.page == page)) {
                out.append("page ").append(i).append(" has room taken and no copy; ");
            }
            try (NativeImage held = new NativeImage(SIDE, SIDE, false)) {
                page.bind();
                held.downloadTexture(0, false);
                for (Map.Entry<ResourceLocation, Spot> e : spots.entrySet()) {
                    if (e.getValue().page == page) {
                        AbstractTexture own = textures.getTexture(e.getKey(), null);
                        NativeImage image = own instanceof FinishTexture painted ? painted.getPixels() : null;
                        int differ = image == null ? -1 : differ(held, e.getValue(), image)
                                + astray(held, e.getValue(), image);
                        if (differ != 0) {
                            out.append(e.getKey()).append(image == null ? " is gone" : ": " + differ
                                    + " texels differ").append("; ");
                        }
                    }
                }
            }
        }
        return out.isEmpty() ? null : out.toString();
    }

    private static int differ(NativeImage page, Spot spot, NativeImage own) {
        int differ = 0;
        for (int y = 0; y < own.getHeight(); y++) {
            for (int x = 0; x < own.getWidth(); x++) {
                differ += page.getPixelRGBA(PageRoom.x(spot.at) + x, PageRoom.y(spot.at) + y)
                        == own.getPixelRGBA(x, y) ? 0 : 1;
            }
        }
        return differ;
    }

    /** How many of some points of a texture are of another colour where a model's vertices there are moved to. */
    private static int astray(NativeImage page, Spot spot, NativeImage own) {
        float[] to = new float[2];
        VertexConsumer noted = (VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (self, method, args) -> {
                    // where the coordinates are among what is handed on: two floats in a call of two, after seven or
                    // four others in a whole vertex's
                    if (args.length == 2 && args[0] instanceof Float u) {
                        to[0] = u;
                        to[1] = (Float) args[1];
                    } else if (args.length > 8) {
                        to[0] = (Float) args[WHOLE_UV];
                        to[1] = (Float) args[WHOLE_UV + 1];
                    }
                    return method.getReturnType() == void.class ? null : self;
                });
        Moved at = moved(noted, spot);
        int astray = 0;
        for (int k = 0; k < 400; k++) {
            int x = k * 7919 % own.getWidth();
            int y = k * 104729 % own.getHeight();
            float u = (x + 0.5f) / own.getWidth();
            float v = (y + 0.5f) / own.getHeight();
            for (int way = 0; way < 2; way++) {
                if (way == 0) {
                    at.vertex(0, 0, 0, 1, 1, 1, 1, u, v, 0, 0, 0, 0, 1);
                } else {
                    at.uv(u, v);
                }
                astray += page.getPixelRGBA((int) (to[0] * SIDE), (int) (to[1] * SIDE)) == own.getPixelRGBA(x, y)
                        ? 0 : 1;
            }
        }
        return astray;
    }

    /** Where the texture coordinates are among the arguments of a whole vertex. */
    private static final int WHOLE_UV = 7;

    /** Separate: whether TaCZ draws a gun's model into buffers it is handed (1.2.0 and later). */
    private static final class Models {
        private static final boolean HANDED = java.util.Arrays.stream(BedrockModel.class.getMethods())
                .anyMatch(m -> java.util.Arrays.asList(m.getParameterTypes()).contains(MultiBufferSource.class));

        static boolean handed() {
            return HANDED;
        }
    }

    /** Separate: whether a mod is there that gathers what is drawn in a way of its own. */
    private static final class Others {
        private static final boolean GATHER = ModList.get().isLoaded("acceleratedrendering");

        static boolean gather() {
            return GATHER;
        }
    }

    /** Moves the texture coordinates of what is drawn to where the texture's copy lies in its page. */
    private static final class Moved implements VertexConsumer {
        private final VertexConsumer to;
        private final Spot spot;
        private final float u0;
        private final float v0;
        private final float du;
        private final float dv;

        Moved(VertexConsumer to, Spot spot, float u0, float v0, float du, float dv) {
            this.to = to;
            this.spot = spot;
            this.u0 = u0;
            this.v0 = v0;
            this.du = du;
            this.dv = dv;
        }

        /** A model with a coordinate off its texture is drawn with its own from the next time on. */
        private void look(float u, float v) {
            if (!(u >= -ROUNDING && u <= 1 + ROUNDING && v >= -ROUNDING && v <= 1 + ROUNDING)) {
                spot.unfit = true;
            }
        }

        @Override
        public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            look(u, v);
            to.vertex(x, y, z, r, g, b, a, u0 + u * du, v0 + v * dv, overlay, light, nx, ny, nz);
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            to.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            to.color(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            look(u, v);
            to.uv(u0 + u * du, v0 + v * dv);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            to.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            to.endVertex();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            to.defaultColor(r, g, b, a);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }
    }
}
