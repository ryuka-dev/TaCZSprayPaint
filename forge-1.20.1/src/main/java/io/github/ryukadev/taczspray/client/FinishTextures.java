package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.Timeline;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Draws each painted gun with its own texture: the gun's texture from the player's game, with the finish's pattern,
 * wear and scratches composited on top, by the numbers the server rolled for that gun ({@link Finish}).
 *
 * <p>The finish's data comes from this mod's resources, {@code taczspray:finishes/<finish>/}: {@code pattern.png},
 * {@code finish.json}, and the painted texels {@code main.bin}, {@code lod.bin} there or, when {@code finish.json}
 * names a directory under {@code texels}, in the shared {@code finishes/<texels>/} that every finish on that gun and
 * region uses (one per TaCZ release where the releases' models differ). TaCZ's own textures are never shipped; they are read from the player's game.
 *
 * <p>A server owner's own finish ({@code custom_<folder>}) comes from the server instead ({@link ClientCatalog}), and
 * is painted where ours of the same cover are on that gun: {@code finishes/regions.json} names the directory.
 *
 * <p>One painted by hand ({@link Picture}) is laid on the gun's texture as it was painted, at the picture's own size
 * when that is finer than the gun's samples; on the low-detail model, whose texture is another, each texel takes the
 * colour of the nearest place on the full-detail one (worked out the first time that model is drawn). It is drawn
 * only where the installed TaCZ lays the gun's texture out as the picture was painted for.
 *
 * <p>A moving finish ({@code anim}) keeps what the wear made of it and repaints only its painted texels, at most every
 * {@value #FRAME_MS} ms and only on the full-detail model, uploading the box they lie in. New textures are composed one
 * at a time, at most one every {@value #COMPOSE_GAP_MS} ms, so that many guns coming into view together do not all
 * cost the same frame.
 *
 * <p>Each texture is a {@link FinishTexture}, which also knows where the paint shows and the finish's
 * {@code material}, so that under an Oculus shader pack painted guns keep the gun pack's LabPBR maps ({@code
 * client/compat/OculusPbr}).
 *
 * <p>A finish may make parts of a gun glass, or leave them out. Its texture is then two: one with those texels
 * see-through, which TaCZ draws as ever, and one with only the glass, which is drawn over the gun afterwards
 * ({@link GunExtras}). The low-detail model is always solid, and so is everything while a shader pack is on, which
 * draws a held gun in a pass where blending is that pack's affair: glass is then the paint it is of.
 *
 * <p>Textures are kept for the {@value #KEPT} guns drawn last and released after; a full-detail one is as large as the
 * gun's texture drawn up (4 MB for a 1024 square). Anything missing or wrong (no data, a texture of another size, a
 * newer format) draws the gun's own texture and is logged once. Render thread only.
 */
public final class FinishTextures implements GunTextures.Source, ResourceManagerReloadListener {
    static final int KEPT = 24;
    static final long FRAME_MS = 50;
    /** At most one new texture composed in this many milliseconds (about a frame at 60 fps). */
    static final long COMPOSE_GAP_MS = 15;
    /** How many painted pictures are kept unpacked: one is up to 4 MB, and a server may have 64 of them. */
    static final int UNPACKED = 2;
    private static final String DATA = "finishes/";

    /**
     * @param solid whether glass is drawn as solid paint: a shader pack is on, or drawing glass has failed. Never
     *              set for the low-detail model, which is solid anyway
     */
    private record Key(String finish, String look, ResourceLocation original, boolean lod, long wear, int pattern,
                       int wearNo, boolean solid) {
    }

    /**
     * One finish's data; either model may be missing (a gun without a LOD model).
     *
     * @param glass  how see-through a pattern's paint is, 0 for solid
     * @param inside the items drawn inside the gun, none for a gun without
     * @param reactions what the finish does of its own when its gun is inspected, and how far its
     *                  paint is lit meanwhile
     */
    private record FinishData(@Nullable SkinTexels main, @Nullable SkinTexels lod, int[] tile, int tileSize,
                              double pixel, double lodPixel, List<SkinAlgo.Effect> anim, boolean side,
                              FinishTexture.Material material, @Nullable Painted painted, int glass,
                              List<Inside> inside, Reactions reactions) {
    }

    /**
     * A finish painted by hand: its picture as it came, packed, and one for the low-detail model when it has one.
     *
     * @param near the full-detail model's texels for it: the region's and, joined on, those of the gun's longer
     *             magazines, which a painted finish paints and a pattern leaves alone
     */
    private record Painted(Picture picture, @Nullable Picture far, @Nullable SkinTexels near) {
    }

    /** A picture unpacked to compose with, and once the low-detail model was drawn, what that model takes. */
    private static final class Unpacked {
        final Picture.Pixels near;
        /** The picture painted for the low-detail model, unpacked; null until first needed, and when there is none. */
        @Nullable
        Picture.Pixels farOwn;
        /**
         * The near picture carried to the low-detail model's texture, drawn up {@link #carriedTimes} times; null
         * until first needed.
         */
        @Nullable
        SkinAlgo.Carried far;
        int carriedTimes;

        Unpacked(Picture picture) {
            this.near = picture.pixels();
        }
    }

    /**
     * A composed texture; a moving one also keeps what it needs to repaint.
     *
     * @param drawn how the gun is drawn with it; null for {@link #NOTHING}
     */
    private record Made(ResourceLocation id, @Nullable Moving moving, @Nullable GunTextures.Drawn drawn) {
    }

    /** A moving finish's texture: the prepared texels, the image to paint into, and the box they lie in. */
    private static final class Moving {
        final SkinAlgo.Prepared prepared;
        final int[] tile;
        final int tileSize;
        final List<SkinAlgo.Effect> anim;
        final DynamicTexture texture;
        /** The texture of the glass alone, when part of the finish is glass. */
        @Nullable
        final DynamicTexture glass;
        /** How see-through each texel is; null when all of it is solid. */
        @Nullable
        final byte[] see;
        final int[] argb;
        final int width;
        final int x0;
        final int y0;
        final int x1;
        final int y1;
        /** What the finish does to its paint of its own. */
        final Reactions reactions;
        long paintedAt;
        /** Whether the paint as last painted was not as it rests: then it is owed one more painting, at rest. */
        boolean moved;

        Moving(SkinAlgo.Prepared prepared, int[] tile, int tileSize, List<SkinAlgo.Effect> anim, DynamicTexture texture,
               @Nullable DynamicTexture glass, @Nullable byte[] see, int[] argb, int width, Reactions reactions) {
            this.reactions = reactions;
            this.prepared = prepared;
            this.tile = tile;
            this.tileSize = tileSize;
            this.anim = anim;
            this.texture = texture;
            this.glass = glass;
            this.see = see;
            this.argb = argb;
            this.width = width;
            int ax = Integer.MAX_VALUE;
            int ay = Integer.MAX_VALUE;
            int bx = -1;
            int by = -1;
            for (int k = 0; k < prepared.n; k++) {
                int x = prepared.at[k] % width;
                int y = prepared.at[k] / width;
                ax = Math.min(ax, x);
                ay = Math.min(ay, y);
                bx = Math.max(bx, x);
                by = Math.max(by, y);
            }
            this.x0 = ax;
            this.y0 = ay;
            this.x1 = bx;
            this.y1 = by;
        }

        /**
         * @param playing which of the finish's time lines play for this gun, and how far each is
         */
        void repaint(long now, Reactions.Playing playing) {
            double glow = reactions.at(Timeline.Channel.GLOW, playing);
            double band = reactions.at(Timeline.Channel.SWEEP, playing);
            double lit = reactions.at(Timeline.Channel.LIT, playing);
            boolean moves = glow > 0 || !Double.isNaN(band) || lit != reactions.lit();
            // a finish that only moves at a moment of its gun's is still between them
            if (now - paintedAt < FRAME_MS || x1 < 0 || (anim.isEmpty() && !moves && !moved)) {
                return;
            }
            paintedAt = now;
            moved = moves;
            SkinAlgo.paint(prepared, tile, tileSize,
                    new SkinAlgo.Frame(anim, now / 1000.0, prepared.zmin, prepared.zmax, glow, band), lit, argb);
            NativeImage image = texture.getPixels();
            if (image == null) {
                return;
            }
            // each texel on the layer it is drawn in: the paint moves, where the glass is does not
            NativeImage over = glass == null ? null : glass.getPixels();
            for (int k = 0; k < prepared.n; k++) {
                int at = prepared.at[k];
                int s = see == null ? Layers.SOLID : see[at] & 0xFF;
                image.setPixelRGBA(at % width, at / width, abgr(Layers.solidAt(argb[at], s)));
                if (over != null) {
                    over.setPixelRGBA(at % width, at / width, abgr(Layers.glassAt(argb[at], s)));
                }
            }
            texture.bind();
            image.upload(0, x0, y0, x0, y0, x1 - x0 + 1, y1 - y0 + 1, false, false, false, false);
            if (over != null) {
                glass.bind();
                over.upload(0, x0, y0, x0, y0, x1 - x0 + 1, y1 - y0 + 1, false, false, false, false);
            }
        }
    }

    private static final FinishTextures INSTANCE = new FinishTextures();
    private static final ResourceLocation NONE = TaczSpray.id("finish/none");
    private static final Made NOTHING = new Made(NONE, null, null);

    private final Map<Key, Made> made = new LinkedHashMap<>(32, 0.75f, true);
    private final Map<String, Optional<FinishData>> data = new HashMap<>();
    /** The texels that many finishes share (one gun's region, every pattern on it), by directory. */
    private final Map<String, SkinTexels[]> shared = new HashMap<>();
    private final Map<ResourceLocation, Optional<int[][]>> bases = new LinkedHashMap<>(16, 0.75f, true);
    /** The pictures composed with last, unpacked, by finish: only needed while a texture is made. */
    private final Map<String, Unpacked> unpacked = new LinkedHashMap<>(4, 0.75f, true);
    /** {@code finishes/regions.json}: each gun's shell and full regions, read when a custom finish first needs it. */
    @Nullable
    private JsonObject regions;
    private final Set<String> reported = new HashSet<>();
    /** The finishes found to have glass or an item inside when their texture was composed. */
    private final Set<String> layered = new HashSet<>();
    private int next;
    private long composedAt;
    /** The server's finishes changed: forget everything before the next texture (once for a batch of messages). */
    private boolean stale;

    private FinishTextures() {
    }

    public static FinishTextures instance() {
        return INSTANCE;
    }

    @Override
    public boolean paints(ItemStack gun) {
        return FinishTag.of(gun) != null || Studio.preview(gun) != null;
    }

    @Override
    public boolean layered(ItemStack gun) {
        if (layered.isEmpty() || stale) {
            return false;
        }
        Finish finish = finishOf(gun);
        return finish != null && layered.contains(finish.id());
    }

    /** What a finish does of its own; nothing for one not drawn yet, which is then not in a hand. */
    Reactions reactions(Finish finish) {
        Optional<FinishData> known = data.get(finish.id());
        return known == null || known.isEmpty() ? Reactions.NONE : known.get().reactions();
    }

    /** The finish a gun is drawn with: a painting open in the studio stands in for whatever its kind of gun carries. */
    @Nullable
    static Finish finishOf(ItemStack gun) {
        Finish finish = Studio.preview(gun);
        return finish != null ? finish : FinishTag.of(gun);
    }

    /** The texture alone, as {@link #drawn} gives it. */
    @Nullable
    public ResourceLocation texture(ItemStack gun, ResourceLocation original, boolean lod) {
        GunTextures.Drawn drawn = drawn(gun, original, lod);
        return drawn == null ? null : drawn.texture();
    }

    @Nullable
    @Override
    public GunTextures.Drawn drawn(ItemStack gun, ResourceLocation original, boolean lod) {
        if (!Minecraft.getInstance().isSameThread()) {
            return null;
        }
        Finish finish = finishOf(gun);
        if (finish == null) {
            return null;
        }
        if (stale) {
            forget();
        }
        Key key = new Key(finish.id(), finish.look(), original, lod, Double.doubleToLongBits(finish.wear()),
                finish.patternNo(), finish.wearNo(), !lod && (Shaders.inUse() || GunExtras.broken()));
        Made found = made.get(key);
        long now = Util.getMillis();
        if (found == null) {
            // one new texture a frame at most: many guns seen at once are composed over the next frames instead of
            // all in one; until its turn a gun is drawn with its own texture
            if (now - composedAt < COMPOSE_GAP_MS) {
                return null;
            }
            composedAt = now;
            found = make(key, finish.wear());
            made.put(key, found);
            evict();
        }
        // a moving finish moves on the full-detail model only: at a distance the low-detail one stays still
        if (found.moving() != null && !lod) {
            Moving moving = found.moving();
            moving.repaint(now, moving.reactions.lights() ? Moments.playing(gun) : Reactions.Playing.NOTHING);
        }
        return found.drawn();
    }

    private static int abgr(int argb) {
        // NativeImage keeps ABGR
        return (argb & 0xFF00FF00) | ((argb >> 16) & 0xFF) | ((argb & 0xFF) << 16);
    }

    private Made make(Key key, double wear) {
        Optional<FinishData> finish = data.computeIfAbsent(key.finish(), f -> CustomLook.isCustom(key.look())
                ? loadCustom(f, key.look()) : Paintings.shipped().has(key.look()) ? loadShipped(f, key.look())
                : load(f));
        if (finish.isEmpty()) {
            return NOTHING;
        }
        Painted hand = finish.get().painted();
        SkinTexels texels = key.lod() ? finish.get().lod() : hand != null ? hand.near() : finish.get().main();
        if (texels == null) {
            report(key.finish() + (key.lod() ? " (lod)" : ""), "the finish has no texels for this model");
            return NOTHING;
        }
        Optional<int[][]> base = bases.computeIfAbsent(key.original(), this::readTexture);
        while (bases.size() > 8) {
            bases.remove(bases.keySet().iterator().next());
        }
        if (base.isEmpty()) {
            return NOTHING;
        }
        int width = base.get()[1][0];
        int height = base.get()[1][1];
        if (width != texels.width || height != texels.height) {
            report(key.finish(), "texture " + key.original() + " is " + width + "x" + height
                    + ", the finish was made for " + texels.width + "x" + texels.height);
            return NOTHING;
        }
        FinishData d = finish.get();
        if (d.painted() != null) {
            try {
                return makePainted(key, wear, d, texels, base.get()[0], width, height);
            } catch (RuntimeException e) {
                // whatever a picture a server sent does to the composing, it costs that one finish and no more
                report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
                return NOTHING;
            }
        }
        // the gun's texture drawn up n times: the paint in samples of about a quarter of a model unit, the rest of
        // the gun as it was; TaCZ takes a texture's coordinates as fractions, so a larger one fits the same model
        int n = texels.scale;
        SkinAlgo.Prepared prepared = SkinAlgo.prepare(base.get()[0], width, texels.expand(), texels.texelSize / n,
                d.tileSize(), key.lod() ? d.lodPixel() : d.pixel(), SkinAlgo.strHash(key.finish()), wear,
                key.pattern(), key.wearNo(), d.side());
        int[] argb = SkinAlgo.drawUp(base.get()[0], width, height, n);
        SkinAlgo.paint(prepared, d.tile(), d.tileSize(), null, argb);
        // the low-detail model is solid, and so is everything under a shader pack
        byte[] see = d.glass() == Layers.SOLID || key.lod() || key.solid() ? null
                : Layers.see(prepared, d.glass(), width * n, height * n);
        return register(key, d, prepared, argb, width * n, height * n, n, paintShowing(prepared), see);
    }

    /**
     * A painted finish's texture for one model of the gun. The full-detail model is drawn up as finely as the
     * picture or the gun's own samples, whichever is finer, and also shows what the picture paints outside the texels
     * this mod knows; the low-detail one takes its colours from the full-detail one by place.
     *
     * @throws IllegalArgumentException when the picture does not fit the gun's texture
     */
    private Made makePainted(Key key, double wear, FinishData d, SkinTexels texels, int[] base, int width, int height) {
        Picture of = d.painted().picture();
        Unpacked painted = unpacked.get(key.finish());
        if (painted == null) {
            painted = new Unpacked(of);
            unpacked.put(key.finish(), painted);
            while (unpacked.size() > UNPACKED) {
                unpacked.remove(unpacked.keySet().iterator().next());
            }
        }
        Picture farOf = d.painted().far();
        int n;
        SkinTexels.Samples samples;
        int[] picture;
        byte[] readiness;
        int pictureWidth;
        // how far the paint is lit when nothing plays: so it is drawn wherever the gun is, and by whomever held
        double rest = d.reactions().lit();
        // how each of the picture's pixels looks lit: the near picture's, which alone moves between the two
        int[] lit = null;
        // whether the picture is one painted for this very model, so that what it paints anywhere shows
        boolean own = !key.lod() || farOf != null;
        if (!key.lod()) {
            n = Math.max(texels.scale, Picture.times(of.width(), of.height(), width, height));
            samples = texels.expand(n);
            picture = painted.near.argb();
            readiness = painted.near.readiness();
            pictureWidth = of.width();
            lit = painted.near.lit();
        } else if (farOf != null) {
            // painted for the low-detail model: nothing is carried over but, when it has no marks of its own, where
            // the paint comes off, so that a gun worn in the hand is worn at a distance too
            int times = Picture.times(farOf.width(), farOf.height(), width, height);
            n = Math.max(texels.scale, times);
            samples = texels.expand(n);
            if (painted.farOwn == null) {
                painted.farOwn = farOf.pixels();
            }
            picture = painted.farOwn.argb();
            pictureWidth = farOf.width();
            readiness = painted.farOwn.readiness();
            if (readiness == null && painted.near.readiness() != null) {
                readiness = SkinAlgo.coarser(carried(painted, d, of, samples, n, height, texels).readiness(),
                        width * n, n / times);
            }
        } else {
            n = texels.scale;
            samples = texels.expand(n);
            // carried over as the paint rests: a lamp that is on is on at a distance
            SkinAlgo.Carried carried = carried(painted, d, of, samples, n, height, texels);
            picture = carried.argb();
            readiness = carried.readiness();
            pictureWidth = width * n;
        }
        // worn as a pattern on this gun is, however finely the picture is drawn
        SkinAlgo.Prepared prepared = SkinAlgo.preparePicture(base, samples, texels.texelSize / texels.scale, picture,
                pictureWidth, readiness, lit, SkinAlgo.strHash(key.finish()), wear, key.wearNo());
        int[] argb = SkinAlgo.drawUp(base, width, height, n);
        SkinAlgo.paint(prepared, d.tile(), d.tileSize(), null, rest, argb);
        BitSet showing = paintShowing(prepared);
        if (own) {
            int[][] loose = SkinAlgo.loosePaint(base, samples, lit == null ? picture : painted.near.shown(rest),
                    pictureWidth);
            for (int i = 0; i < loose[0].length; i++) {
                argb[loose[0][i]] = loose[1][i];
                showing.set(loose[0][i]);
            }
        }
        byte[] see = null;
        if (!key.lod() && painted.near.see() != null) {
            see = Layers.see(samples, prepared, painted.near.see(), of.width(), width * n, height * n);
            if (key.solid()) {
                see = Layers.withoutGlass(see);
            }
        }
        return register(key, d, prepared, argb, width * n, height * n, n, showing, see);
    }

    /**
     * The near picture carried to the low-detail model's texture drawn up {@code n} times, worked out once for that
     * fineness.
     */
    private static SkinAlgo.Carried carried(Unpacked painted, FinishData d, Picture of, SkinTexels.Samples samples,
                                            int n, int height, SkinTexels texels) {
        if (painted.far == null || painted.carriedTimes != n) {
            SkinTexels main = d.main();
            if (main == null) {
                throw new IllegalArgumentException("no full-detail texels to carry the picture over from");
            }
            int fine = Math.max(main.scale, Picture.times(of.width(), of.height(), main.width, main.height));
            painted.far = SkinAlgo.farPicture(main.expand(fine), painted.near.shown(d.reactions().lit()), of.width(),
                    painted.near.readiness(), samples, height * n, texels.texelSize / n);
            painted.carriedTimes = n;
        }
        return painted.far;
    }

    /**
     * Makes the composed pixels textures of the game's: the gun's, and one of its glass alone when part of it is
     * glass. A moving finish keeps what it needs to repaint them.
     *
     * @param times how many times the gun's own texture was drawn up
     * @param see   how see-through each texel is, or null when all of it is solid
     */
    private Made register(Key key, FinishData d, SkinAlgo.Prepared prepared, int[] argb, int width, int height,
                          int times, BitSet showing, @Nullable byte[] see) {
        int[] solid = Layers.solid(argb, see);
        int[] over = Layers.glass(argb, see);
        int number = next++;
        ResourceLocation id = TaczSpray.id("finish/" + number);
        DynamicTexture texture = new FinishTexture(image(solid, width, height), key.original(), showing,
                d.material());
        Minecraft.getInstance().getTextureManager().register(id, texture);
        GunTextures.Glass glass = null;
        DynamicTexture glassTexture = null;
        if (over != null) {
            ResourceLocation glassId = TaczSpray.id("finish/" + number + "_glass");
            glassTexture = new DynamicTexture(image(over, width, height));
            Minecraft.getInstance().getTextureManager().register(glassId, glassTexture);
            glass = new GunTextures.Glass(glassId, new GlassMap(over, width / times, times));
        }
        // the items are inside the gun as it is seen close up; the low-detail model has no inside
        List<Inside> inside = key.lod() ? List.of() : d.inside();
        if (glass != null || !inside.isEmpty()) {
            layered.add(key.finish());
        }
        // the low-detail model stays still, whatever its gun does: it is drawn as the finish rests
        Reactions reactions = key.lod() ? new Reactions(d.reactions().lit(), Map.of()) : d.reactions();
        Moving moving = d.anim().isEmpty() && !reactions.lights() ? null : new Moving(prepared, d.tile(),
                d.tileSize(), d.anim(), texture, glassTexture, see, argb, width, reactions);
        return new Made(id, moving, new GunTextures.Drawn(id, glass, inside, reactions));
    }

    private static NativeImage image(int[] argb, int width, int height) {
        NativeImage image = new NativeImage(width, height, false);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setPixelRGBA(x, y, abgr(argb[y * width + x]));
            }
        }
        return image;
    }

    /** Gives a composed texture's textures back to the game. */
    private static void release(Made made) {
        GunTextures.Drawn drawn = made.drawn();
        if (drawn == null) {
            return;
        }
        Minecraft.getInstance().getTextureManager().release(drawn.texture());
        if (drawn.glass() != null) {
            Minecraft.getInstance().getTextureManager().release(drawn.glass().texture());
        }
    }

    /** The texels where the paint shows: painted, not worn through, not hidden under another part. */
    private static BitSet paintShowing(SkinAlgo.Prepared p) {
        BitSet out = new BitSet();
        for (int k = 0; k < p.n; k++) {
            if (!p.hidden[k] && !p.chipped[k]) {
                out.set(p.at[k]);
            }
        }
        return out;
    }

    private void evict() {
        while (made.size() > KEPT) {
            Map.Entry<Key, Made> eldest = made.entrySet().iterator().next();
            made.remove(eldest.getKey());
            release(eldest.getValue());
        }
    }

    private Optional<FinishData> load(String finish) {
        ResourceManager rm = Minecraft.getInstance().getResourceManager();
        String dir = DATA + finish + "/";
        try {
            Optional<Resource> meta = rm.getResource(TaczSpray.id(dir + "finish.json"));
            if (meta.isEmpty()) {
                report(finish, "no " + TaczSpray.MOD_ID + ":" + dir + "finish.json");
                return Optional.empty();
            }
            JsonObject json;
            try (InputStream in = meta.get().open()) {
                json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            }
            if (json.get("v").getAsInt() != 1) {
                report(finish, "finish.json version " + json.get("v") + " is newer than this mod reads");
                return Optional.empty();
            }
            int[][] tile = readImage(rm, TaczSpray.id(dir + "pattern.png"))
                    .orElseThrow(() -> new IOException("no pattern.png"));
            // the texels: the finish's own, or a directory every finish on that gun and region shares
            SkinTexels[] models;
            if (json.has("texels")) {
                String from = texelsFor(json.get("texels"));
                if (!from.matches("[a-z0-9_]+")) {
                    throw new IOException("bad texels directory " + from);
                }
                models = shared(rm, from);
            } else {
                models = new SkinTexels[]{texels(rm, dir + "main.bin"), texels(rm, dir + "lod.bin")};
            }
            return Optional.of(new FinishData(models[0], models[1], tile[0], tile[1][0], json.get("pixel").getAsDouble(),
                    json.get("lod_pixel").getAsDouble(), anim(json),
                    json.has("projection") && "side".equals(json.get("projection").getAsString()), material(json),
                    null, CustomFinish.glass(json), List.of(), Reactions.NONE));
        } catch (IOException | RuntimeException e) {
            report(finish, e.toString());
            return Optional.empty();
        }
    }

    /**
     * The texels in a directory many finishes share, read once: the full-detail model's, the low-detail model's, and
     * the full-detail model's with the longer magazines' ({@code mags.bin}, where the gun has any) joined on, which
     * is what a finish painted by hand paints.
     */
    private SkinTexels[] shared(ResourceManager rm, String from) throws IOException {
        SkinTexels[] models = shared.get(from);
        if (models == null) {
            String dir = DATA + from + "/";
            SkinTexels main = texels(rm, dir + "main.bin");
            SkinTexels mags = main == null ? null : texels(rm, dir + "mags.bin");
            try {
                models = new SkinTexels[]{main, texels(rm, dir + "lod.bin"), mags == null ? main : main.with(mags)};
            } catch (IllegalArgumentException e) {
                throw new IOException(dir + "mags.bin: " + e.getMessage());
            }
            shared.put(from, models);
        }
        return models;
    }

    /**
     * A server owner's finish on one gun ({@code <gun>_custom_<folder>}): the look the server sent, on the region
     * {@code finishes/regions.json} gives for that gun and cover.
     */
    private Optional<FinishData> loadCustom(String finish, String look) {
        // a painting open in the studio stands in for the server's finish of that name, on its own gun only
        CustomLook c = Studio.look(finish);
        if (c == null) {
            c = ClientCatalog.custom(look);
        }
        if (c == null) {
            report(finish, "the server has not sent " + look);
            return Optional.empty();
        }
        return ofLook(finish, look, c);
    }

    /** One of the finishes painted by hand that come with the mod ({@code <gun>_<look>}), read from its files. */
    private Optional<FinishData> loadShipped(String finish, String look) {
        Optional<CustomLook> c = Paintings.shipped().content(look);
        if (c.isEmpty()) {
            report(finish, "the mod's painted finish " + look + " did not read");
            return Optional.empty();
        }
        return ofLook(finish, look, c.get());
    }

    /**
     * {@code look} on the gun the finish's name begins with, looking as {@code c} holds it, whatever {@code c}
     * itself is named.
     */
    private Optional<FinishData> ofLook(String finish, String look, CustomLook c) {
        String suffix = "_" + look;
        if (!finish.endsWith(suffix)) {
            report(finish, "not a finish of " + look);
            return Optional.empty();
        }
        String gun = finish.substring(0, finish.length() - suffix.length());
        ResourceManager rm = Minecraft.getInstance().getResourceManager();
        try {
            if (regions == null) {
                Resource r = rm.getResource(TaczSpray.id(DATA + "regions.json"))
                        .orElseThrow(() -> new IOException("no " + DATA + "regions.json"));
                try (InputStream in = r.open()) {
                    regions = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                            .getAsJsonObject();
                }
            }
            JsonObject of = regions.getAsJsonObject(gun);
            if (of == null) {
                report(finish, "no finishes of ours on " + gun + ", so nowhere to paint it");
                return Optional.empty();
            }
            String from = texelsFor(of.get(c.full() ? "full" : "shell"));
            if (!from.matches("[a-z0-9_]+")) {
                throw new IOException("bad texels directory " + from);
            }
            Picture picture = c.picture();
            if (picture != null && !picture.layout().equals(from)) {
                report(finish, "it was painted for another TaCZ release's " + gun + " (" + picture.layout()
                        + "); TaCZ " + TaczRelease.version() + " lays its texture out differently (" + from + ")");
                return Optional.empty();
            }
            SkinTexels[] models = shared(rm, from);
            int[] tile = new int[c.size() * c.size()];
            for (int y = 0; y < c.size(); y++) {
                for (int x = 0; x < c.size(); x++) {
                    tile[y * c.size() + x] = 0xFF000000 | c.at(x, y);
                }
            }
            List<SkinAlgo.Effect> anim = c.anim().stream().map(a -> new SkinAlgo.Effect(a.type(), a.speed(), a.period(),
                    a.amount(), a.degrees(), a.width(), a.strength())).toList();
            FinishTexture.Material material = c.material() == null ? FinishTexture.Material.PAINT
                    : new FinishTexture.Material(c.material().smoothness(), c.material().metal());
            return Optional.of(new FinishData(models[0], models[1], tile, c.size(), c.pixel(), c.pixel(), anim,
                    c.side(), material, picture == null ? null : new Painted(picture, c.far(), models[2]), c.glass(),
                    picture == null ? List.of() : c.inside(), c.reactions()));
        } catch (IOException | RuntimeException e) {
            report(finish, e.toString());
            return Optional.empty();
        }
    }

    /**
     * The texels directory for the installed TaCZ release: one name when every release shares it, else
     * {release family: name}, where the family the installed TaCZ belongs to is taken.
     */
    private static String texelsFor(JsonElement texels) throws IOException {
        if (texels.isJsonPrimitive()) {
            return texels.getAsString();
        }
        JsonObject byFamily = texels.getAsJsonObject();
        String chosen = TaczRelease.choose(byFamily.keySet());
        if (chosen == null) {
            throw new IOException("no texels for TaCZ " + TaczRelease.version());
        }
        return byFamily.get(chosen).getAsString();
    }

    /** A moving finish's effects; none for a still one. A bad list is refused with the rest of the finish. */
    private static List<SkinAlgo.Effect> anim(JsonObject json) {
        if (!json.has("anim")) {
            return List.of();
        }
        List<SkinAlgo.Effect> out = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("anim")) {
            JsonObject o = e.getAsJsonObject();
            out.add(new SkinAlgo.Effect(o.get("type").getAsString(), num(o, "speed"), num(o, "period"), num(o, "amount"),
                    num(o, "degrees"), num(o, "width"), num(o, "strength")));
        }
        return List.copyOf(out);
    }

    /** How the paint looks under a LabPBR shader pack; plain paint when the finish does not say. */
    private static FinishTexture.Material material(JsonObject json) {
        if (!json.has("material")) {
            return FinishTexture.Material.PAINT;
        }
        JsonObject m = json.getAsJsonObject("material");
        return new FinishTexture.Material(
                m.has("smoothness") ? m.get("smoothness").getAsDouble() : FinishTexture.Material.PAINT.smoothness(),
                m.has("metal") && m.get("metal").getAsBoolean());
    }

    private static double num(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsDouble() : 0;
    }

    @Nullable
    private static SkinTexels texels(ResourceManager rm, String path) throws IOException {
        Optional<Resource> r = rm.getResource(TaczSpray.id(path));
        if (r.isEmpty()) {
            return null;
        }
        try (InputStream in = r.get().open()) {
            return SkinTexels.read(in);
        }
    }

    /**
     * A gun's own texture, from the player's game. TaCZ binds the file's own location ("tacz:textures/gun/uv/x.png":
     * its display loader turns "tacz:gun/uv/x" into that), so it is read as it is.
     */
    private Optional<int[][]> readTexture(ResourceLocation texture) {
        try {
            Optional<int[][]> image = readImage(Minecraft.getInstance().getResourceManager(), texture);
            if (image.isEmpty()) {
                report(texture.toString(), "no such texture among the resources");
            }
            return image;
        } catch (IOException e) {
            report(texture.toString(), e.toString());
            return Optional.empty();
        }
    }

    /** {pixels as ARGB row by row, {width, height}}, or empty when there is no such resource. */
    static Optional<int[][]> readImage(ResourceManager rm, ResourceLocation location) throws IOException {
        Optional<Resource> r = rm.getResource(location);
        if (r.isEmpty()) {
            return Optional.empty();
        }
        try (InputStream in = r.get().open(); NativeImage img = NativeImage.read(NativeImage.Format.RGBA, in)) {
            int w = img.getWidth();
            int h = img.getHeight();
            int[] argb = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = img.getPixelRGBA(x, y);
                    argb[y * w + x] = (c & 0xFF00FF00) | ((c >> 16) & 0xFF) | ((c & 0xFF) << 16);
                }
            }
            return Optional.of(new int[][]{argb, {w, h}});
        }
    }

    private void report(String what, String why) {
        if (reported.add(what)) {
            TaczSpray.LOG.warn("{} is drawn with the gun's own texture: {}", what, why);
        }
    }

    /** New resources (a resource pack, F3+T): everything is read and composed again. */
    @Override
    public void onResourceManagerReload(ResourceManager manager) {
        forget();
    }

    /** The server's own finishes changed: everything is composed again, once, before the next gun is drawn. */
    public void forgetSoon() {
        stale = true;
    }

    /**
     * One finish changed (a painting open in the studio was saved, the server sent one of its own): its textures are
     * composed again, the others stay as they are.
     */
    public void forget(String look) {
        String suffix = "_" + look;
        made.entrySet().removeIf(e -> {
            if (!e.getKey().look().equals(look)) {
                return false;
            }
            release(e.getValue());
            return true;
        });
        layered.removeIf(finish -> finish.endsWith(suffix));
        GunExtras.forget();
        data.keySet().removeIf(finish -> finish.endsWith(suffix));
        unpacked.keySet().removeIf(finish -> finish.endsWith(suffix));
        reported.removeIf(finish -> finish.endsWith(suffix) || finish.endsWith(suffix + " (lod)"));
    }

    /** Drops every texture and all the data read, to be read and composed again: new resources, or new finishes. */
    public void forget() {
        stale = false;
        regions = null;
        made.values().forEach(FinishTextures::release);
        made.clear();
        layered.clear();
        GunExtras.forget();
        data.clear();
        unpacked.clear();
        shared.clear();
        bases.clear();
        reported.clear();
    }
}
