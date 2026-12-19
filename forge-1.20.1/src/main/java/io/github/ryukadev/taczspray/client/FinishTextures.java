package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.Layouts;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.Shape;
import io.github.ryukadev.taczspray.Tiling;
import io.github.ryukadev.taczspray.Timeline;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.region.RegionService;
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
 * <p>The finish's data comes from this mod's resources, {@code taczspray:finishes/<finish>/}: {@code pattern.png} and
 * {@code finish.json}, whose {@code texels} names the region every finish on that gun and cover paints (one per TaCZ
 * release where the releases' models differ). The region's texels are worked out from the gun's model in the
 * player's game ({@link ClientRegions}). TaCZ's own textures are never shipped; they are read from the player's game.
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
 * {@value #FRAME_MS} ms and only on the full-detail model, uploading the box they lie in. When nothing moves but its
 * tiles ({@link Tiling}), only the texels of those whose frame changed are painted, and each one's box uploaded. The
 * low-detail model shows each tile at its first frame. New textures are composed one
 * at a time, {@value #COMPOSE_GAP_MS} ms apart at least from the end of the last, so that many guns coming into view
 * together do not all cost the same frame.
 *
 * <p>Each texture is a {@link FinishTexture}, which also knows where the paint shows and the finish's
 * {@code material}, so that under an Oculus shader pack painted guns keep the gun pack's LabPBR maps ({@code
 * client/compat/OculusPbr}).
 *
 * <p>A finish may make parts of a gun glass, or leave them out. Its texture is then two: one with those texels
 * see-through, which TaCZ draws as ever, and one with only the glass, which is drawn over the gun afterwards
 * ({@link GunExtras}). The low-detail model is always solid. Under a shader pack glass is drawn as without one,
 * unless the player has turned that off ({@code PlayerSettings}): glass is then the paint it is of, as it is once
 * drawing glass has failed ({@link Layers#asPaint}).
 *
 * <p>Which textures are kept is {@link TextureBudget}'s: every one drawn in the last {@value #BUSY_MS} ms, and of the
 * others the {@value #KEPT} drawn last, within {@value #BUDGET_MB} MB together. A full-detail one is as large as the
 * gun's texture drawn up (4 MB for a 1024 square, as much again kept in memory). When the bytes are spent on guns
 * all being drawn, a gun coming into view is drawn with its own texture until one of theirs goes. Textures let go of
 * are given back to the game between frames ({@link LaterReleases}). Anything missing or wrong (no data, a texture of
 * another size, a newer format) draws the gun's own texture and is logged once. Render thread only.
 */
public final class FinishTextures implements GunTextures.Source, ResourceManagerReloadListener {
    /** How many textures not drawn of late are kept anyway, so that a gun put away and taken out again is not composed again. */
    static final int KEPT = 24;
    /** How long after it was last drawn a texture counts as being drawn, and is not let go of. */
    static final long BUSY_MS = 1000;
    /** How much the kept textures may take together, in memory and on the graphics card, before new ones wait. */
    static final long BUDGET_MB = 512;
    /**
     * How much of it the guns on display blocks may have composed for them, so that a wall of them leaves room for the
     * gun in the hand and the reveal.
     */
    static final long DISPLAYS_MB = 384;
    /**
     * How much of it guns on others (other players, mobs, armour stands) may have composed for them, so that a crowd
     * leaves room for the gun in the hand and the reveal.
     */
    static final long OTHERS_MB = 384;
    static final long FRAME_MS = Repainting.FRAME_MS;
    /** At most one new texture composed in this many milliseconds (about a frame at 60 fps). */
    static final long COMPOSE_GAP_MS = 15;
    /** How many painted pictures are kept unpacked: one is up to 4 MB, and a server may have 64 of them. */
    static final int UNPACKED = 2;
    private static final String DATA = "finishes/";

    /**
     * @param solid whether glass is drawn as solid paint ({@link Layers#asPaint}): drawing glass has failed, or a
     *              shader pack is on and the player has see-through glass turned off there. Never set for the
     *              low-detail model, which is solid anyway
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
     * @param tilings   a painted finish's tiles; none for a finish without
     * @param own       for each of them that is a picture of the finish's own, its frames as they came with it; null
     *                  for a texture of the game's, read from the game's resources, and for frames that did not read
     * @param shapes    a painted finish's shapes; none for a finish without
     */
    private record FinishData(@Nullable SkinTexels main, @Nullable SkinTexels lod, int[] tile, int tileSize,
                              double pixel, double lodPixel, List<SkinAlgo.Effect> anim, boolean side,
                              FinishTexture.Material material, @Nullable Painted painted, int glass,
                              List<Inside> inside, Reactions reactions, List<Tiling> tilings,
                              @Nullable TilingFrames[] own, List<Shape> shapes) {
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
    private record Made(ResourceLocation id, @Nullable Moving moving, @Nullable GunTextures.Drawn drawn, long bytes) {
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
        /** Its tiles on the picture, whether they move or not: painted with the rest; null when it has none. */
        @Nullable
        final TilingFrames.Placed[] tilings;
        /** Which texels each tile paints, to paint them alone; null when none of them moves. */
        @Nullable
        final TilingMotion motion;
        /** When to paint it again, and how much of it. */
        final Repainting repainting;

        Moving(SkinAlgo.Prepared prepared, int[] tile, int tileSize, List<SkinAlgo.Effect> anim, DynamicTexture texture,
               @Nullable DynamicTexture glass, @Nullable byte[] see, int[] argb, int width, Reactions reactions,
               @Nullable TilingFrames.Placed[] tilings, boolean tilesMove) {
            this.reactions = reactions;
            this.tilings = tilings;
            this.motion = tilesMove ? new TilingMotion(prepared, width) : null;
            if (motion != null) {
                // the texture was composed with each tile at its first frame
                motion.shown(TilingFrames.first(tilings));
            }
            this.repainting = new Repainting(!anim.isEmpty(), tilesMove);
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
         * Development: paints all of it as it stands {@code at} ms on its clock with nothing of its gun's playing,
         * whatever was painted last ({@link #snapshot}).
         */
        void paintAt(long at) {
            if (x1 < 0) {
                return;
            }
            Reactions.Playing none = Reactions.Playing.NOTHING;
            SkinAlgo.Frame frame = new SkinAlgo.Frame(anim, at / 1000.0, prepared.zmin, prepared.zmax,
                    reactions.at(Timeline.Channel.GLOW, none), reactions.at(Timeline.Channel.SWEEP, none));
            TilingFrames.Frame[] tiles = tilings == null ? null : TilingFrames.at(tilings, at);
            SkinAlgo.paint(prepared, tile, tileSize, frame, reactions.at(Timeline.Channel.LIT, none), tiles, argb);
            if (motion != null) {
                motion.shown(tiles);
            }
            NativeImage image = texture.getPixels();
            if (image != null) {
                upload(image, glass == null ? null : glass.getPixels(), null, x0, y0, x1 - x0 + 1, y1 - y0 + 1);
            }
        }

        /**
         * @param playing which of the finish's time lines play for this gun, and how far each is
         */
        void repaint(long now, Reactions.Playing playing) {
            double glow = reactions.at(Timeline.Channel.GLOW, playing);
            double band = reactions.at(Timeline.Channel.SWEEP, playing);
            double lit = reactions.at(Timeline.Channel.LIT, playing);
            boolean moves = glow > 0 || !Double.isNaN(band) || lit != reactions.lit();
            if (x1 < 0) {
                return;
            }
            // a finish that only moves at a moment of its gun's is still between them
            Repainting.Kind kind = repainting.at(now, moves);
            if (kind == Repainting.Kind.NONE) {
                return;
            }
            long started = System.nanoTime();
            SkinAlgo.Frame frame = new SkinAlgo.Frame(anim, now / 1000.0, prepared.zmin, prepared.zmax, glow, band);
            TilingFrames.Frame[] tiles = tilings == null ? null : TilingFrames.at(tilings, now);
            NativeImage image = texture.getPixels();
            // each texel on the layer it is drawn in: the paint moves, where the glass is does not
            NativeImage over = glass == null ? null : glass.getPixels();
            if (kind == Repainting.Kind.TILES) {
                if (image == null || motion == null) {
                    return;
                }
                // nothing moves but the tiles: those whose frame changed are painted again, each in its own box
                long painting = 0;
                long uploading = 0;
                long t = started;
                for (int at : motion.due(tiles)) {
                    int[] only = motion.texels(at);
                    SkinAlgo.paint(prepared, tile, tileSize, frame, lit, tiles, only, argb);
                    long painted = System.nanoTime();
                    painting += painted - t;
                    int[] box = motion.box(at);
                    upload(image, over, only, box[0], box[1], box[2], box[3]);
                    t = System.nanoTime();
                    uploading += t - painted;
                }
                if (painting + uploading > 0) {
                    Meter.RENDER.add(Meter.Seg.REPAINT, painting);
                    Meter.RENDER.add(Meter.Seg.REPAINT_UPLOAD, uploading);
                }
                return;
            }
            SkinAlgo.paint(prepared, tile, tileSize, frame, lit, tiles, argb);
            if (motion != null) {
                motion.shown(tiles);
            }
            long painted = Meter.RENDER.lap(Meter.Seg.REPAINT, started);
            if (image == null) {
                return;
            }
            upload(image, over, null, x0, y0, x1 - x0 + 1, y1 - y0 + 1);
            Meter.RENDER.lap(Meter.Seg.REPAINT_UPLOAD, painted);
        }

        /**
         * Puts the painted texels into the images and uploads a box of them.
         *
         * @param only the prepared samples painted; null for all of them
         */
        private void upload(NativeImage image, @Nullable NativeImage over, @Nullable int[] only, int x, int y, int w,
                            int h) {
            int count = only == null ? prepared.n : only.length;
            for (int i = 0; i < count; i++) {
                int at = prepared.at[only == null ? i : only[i]];
                int s = see == null ? Layers.SOLID : see[at] & 0xFF;
                image.setPixelRGBA(at % width, at / width, abgr(Layers.solidAt(argb[at], s)));
                if (over != null) {
                    over.setPixelRGBA(at % width, at / width, abgr(Layers.glassAt(argb[at], s)));
                }
            }
            texture.bind();
            image.upload(0, x, y, x, y, w, h, false, false, false, false);
            if (over != null) {
                glass.bind();
                over.upload(0, x, y, x, y, w, h, false, false, false, false);
            }
        }
    }

    private static final FinishTextures INSTANCE = new FinishTextures();
    private static final ResourceLocation NONE = TaczSpray.id("finish/none");
    private static final Made NOTHING = new Made(NONE, null, null, 0);
    /** Not made yet: the finish's region is being worked out. Never kept. */
    private static final Made PENDING = new Made(NONE, null, null, 0);

    private final Map<Key, Made> made = new HashMap<>();
    private final TextureBudget<Key> budget = new TextureBudget<>(BUDGET_MB << 20, KEPT, BUSY_MS);
    /** Below how many bytes the textures being drawn are kept, for the texture asked for now. */
    private long ceiling = BUDGET_MB << 20;
    private final Map<String, Optional<FinishData>> data = new HashMap<>();
    /** The mod's layouts, read once: they come with the mod and do not change while the game runs. */
    private Layouts layouts;
    /**
     * The region each finish read so far paints, by finish: so that a finish whose region is not ready yet is not read
     * again each frame, and a gun ahead of being drawn is asked for by its region.
     */
    private final Map<String, String> regionOf = new HashMap<>();
    /** How much the region asked for now is wanted ({@link #want}); drawn, otherwise. */
    private RegionService.Priority asking = RegionService.Priority.DRAWN;
    /** How many more finishes {@link #want} may read for guns not in a hand, until {@link #allowReads}. */
    private int readsLeft = Integer.MAX_VALUE;
    private final Map<ResourceLocation, Optional<int[][]>> bases = new LinkedHashMap<>(16, 0.75f, true);
    /** The pictures composed with last, unpacked, by finish: only needed while a texture is made. */
    private final Map<String, Unpacked> unpacked = new LinkedHashMap<>(4, 0.75f, true);
    /** {@code finishes/regions.json}: each gun's shell and full regions, read when a custom finish first needs it. */
    @Nullable
    private JsonObject regions;
    private final Set<String> reported = new HashSet<>();
    /** The textures of the game's that painted finishes' tiles take. */
    private final TilingTextures tilingTextures = new TilingTextures();
    /**
     * For each painted finish with tiles, how many pixels each tile marks on parts this mod does not know (where it
     * shows its first frame only), as its full-detail texture was last composed.
     */
    private final Map<String, int[]> looseTiles = new HashMap<>();
    /** The finishes found to have glass, an item inside or a shape when their texture was composed. */
    private final Set<String> layered = new HashSet<>();
    /**
     * Each finish's shapes made ready to draw, by finish, the first time its full-detail texture was composed; empty
     * for one whose shapes cannot be drawn. Their textures are released with the finish, and only with it: a finish
     * whose name ends as another's does ({@code x_custom_a}, {@code custom_a}) is another finish.
     */
    private final Map<String, Ready> shapes = new HashMap<>();

    /** A finish's shapes made ready to draw, and the look they are of. */
    private record Ready(String look, Optional<GunShapes> shapes) {
    }
    private int next;
    private long composedAt;
    /** Where the timing of the texture being composed has got to ({@link Meter#part}). */
    private long lapAt;
    /** For {@link #kept}: the compositions since it was last called. */
    private final long[] window = new long[3];
    /** The server's finishes changed: forget everything before the next texture (once for a batch of messages). */
    private boolean stale;

    private FinishTextures() {
    }

    public static FinishTextures instance() {
        return INSTANCE;
    }

    /**
     * How many composed textures are kept and how many bytes they take, and how many were composed since the last
     * call and how long that took. For a diagnostic.
     */
    public String kept() {
        Meter.RENDER.takeWindow(window);
        long composed = window[0];
        return textures() + "; composed " + composed
                + (composed == 0 ? "" : String.format(", mean %.1f ms, max %.1f ms", window[1] / 1e6 / composed,
                window[2] / 1e6));
    }

    /** How many composed textures are kept and how many bytes they take. For a diagnostic. */
    public String textures() {
        return budget.size() + " textures, " + (budget.bytes() >> 20) + " MB";
    }

    @Nullable
    @Override
    public Finish finish(ItemStack gun, Holder holder) {
        return finishOf(gun, holder);
    }

    @Override
    public boolean layered(Finish finish) {
        return !layered.isEmpty() && !stale && layered.contains(finish.id());
    }

    /** What a finish does of its own; nothing for one not drawn yet, which is then not in a hand. */
    Reactions reactions(Finish finish) {
        Optional<FinishData> known = data.get(finish.id());
        return known == null || known.isEmpty() ? Reactions.NONE : known.get().reactions();
    }

    /**
     * The finish a gun is drawn with for this holder ({@link LookResolver}): a painting open in the studio stands in
     * for whatever its kind of gun carries, then the finish on the gun, then (in unlock mode) the holder's choice.
     */
    @Nullable
    public static Finish finishOf(ItemStack gun, Holder holder) {
        return LookResolver.of(gun, holder);
    }

    /** The texture alone, as {@link #drawn} gives it for the gun's finish for this holder. */
    @Nullable
    public ResourceLocation texture(ItemStack gun, Holder holder, ResourceLocation original, boolean lod) {
        GunTextures.Drawn drawn = drawn(gun, holder, original, lod);
        return drawn == null ? null : drawn.texture();
    }

    /** As {@link #drawn(Finish, ResourceLocation, boolean)} for the gun's finish for this holder. */
    @Nullable
    private GunTextures.Drawn drawn(ItemStack gun, Holder holder, ResourceLocation original, boolean lod) {
        if (!Minecraft.getInstance().isSameThread()) {
            return null;
        }
        Finish finish = finishOf(gun, holder);
        if (finish == null) {
            Meter.RENDER.waited(Meter.Wait.NONE);
            return null;
        }
        return drawn(finish, holder, original, lod);
    }

    @Nullable
    @Override
    public GunTextures.Drawn drawn(Finish finish, Holder holder, ResourceLocation original, boolean lod) {
        return drawnFor(finish, holder, original, lod, true);
    }

    @Override
    public boolean readyAhead(Finish finish, Holder holder, ResourceLocation original, boolean lod) {
        // the drawing asks again for the texture, and counts it served there
        return drawnFor(finish, holder, original, lod, false) != null;
    }

    @Nullable
    private GunTextures.Drawn drawnFor(Finish finish, Holder holder, ResourceLocation original, boolean lod,
                                       boolean served) {
        if (holder.hands() != Holder.Hands.OTHER) {
            return compose(finish, original, lod, true, served);
        }
        // on someone else: less room, and a moving finish stays as it was last painted (it moves on only where it is
        // drawn for the player, or for nobody; the texture is shared, so it moves there too while it does)
        long before = ceiling;
        ceiling = Math.min(before, OTHERS_MB << 20);
        try {
            return compose(finish, original, lod, false, served);
        } finally {
            ceiling = before;
        }
    }

    /**
     * The texture of a gun of this finish for that model, composed now if it may be; null while it is not.
     *
     * @param moves  whether a moving finish moves on as it is drawn
     * @param served whether a texture given is counted as served ({@link Meter#served}); waits are counted always
     */
    @Nullable
    private GunTextures.Drawn compose(Finish finish, ResourceLocation original, boolean lod, boolean moves,
                                      boolean served) {
        if (!Minecraft.getInstance().isSameThread()) {
            return null;
        }
        if (stale) {
            forget();
        }
        Key key = keyOf(finish, original, lod);
        Made found = made.get(key);
        long now = Util.getMillis();
        if (found == null) {
            // one new texture a frame at most: many guns seen at once are composed over the next frames instead of
            // all in one; until its turn, and while the textures kept are all being drawn and take all the bytes
            // there are, a gun is drawn with its own texture
            if (now - composedAt < COMPOSE_GAP_MS) {
                Meter.RENDER.waited(Meter.Wait.GAP);
                return null;
            }
            if (!budget.roomFor(now, ceiling)) {
                Meter.RENDER.waited(Meter.Wait.BUDGET);
                return null;
            }
            long started = Meter.RENDER.begin();
            lapAt = started;
            found = make(key, finish.wear());
            if (found == PENDING) {
                // drawn as it is until its region is ready; nothing composed, so no turn taken
                Meter.RENDER.waited(Meter.Wait.PENDING);
                return null;
            }
            Meter.RENDER.composed(started);
            // counted from the end: one that took longer than the gap does not let the next one into the same frame
            composedAt = Util.getMillis();
            made.put(key, found);
            budget.add(key, found.bytes(), composedAt);
            evict(composedAt);
        } else {
            budget.used(key, now);
        }
        // a moving finish moves on the full-detail model only: at a distance the low-detail one stays still
        if (found.moving() != null && !lod && moves) {
            Moving moving = found.moving();
            try {
                moving.repaint(now, moving.reactions.lights() ? Moments.playing(finish)
                        : Reactions.Playing.NOTHING);
            } catch (RuntimeException e) {
                // it stays as it was last painted, and stops moving; nothing else is touched
                report(key.finish() + " (moving)", e.toString());
                found = new Made(found.id(), null, found.drawn(), found.bytes());
                made.put(key, found);
            }
        }
        if (found.drawn() == null) {
            Meter.RENDER.waited(Meter.Wait.FAILED);
        } else if (served) {
            Meter.RENDER.served();
        }
        return found.drawn();
    }

    private void lap(Meter.Seg seg) {
        lapAt = Meter.RENDER.part(seg, lapAt);
    }

    private static Key keyOf(Finish finish, ResourceLocation original, boolean lod) {
        return new Key(finish.id(), finish.look(), original, lod, Double.doubleToLongBits(finish.wear()),
                finish.patternNo(), finish.wearNo(),
                Layers.asPaint(lod, Shaders.inUse(), PlayerSettings.seeThroughGlass(), GunExtras.broken()));
    }

    /**
     * Development ({@code dev/TextureDump}): the pixels this gun is drawn with, ARGB by row, the glass layer's too (null
     * when it has none), with a moving finish painted as it stands {@code at} ms on its clock with nothing of its gun's
     * playing, so that two runs give the same pixels. Null until the texture has been composed: call again on a later
     * frame. Render thread only.
     */
    @Nullable
    public int[][] snapshot(ItemStack gun, Holder holder, ResourceLocation original, boolean lod, long at) {
        if (drawn(gun, holder, original, lod) == null) {
            return null;
        }
        Made found = made.get(keyOf(finishOf(gun, holder), original, lod));
        if (found == null || found.drawn() == null) {
            return null;
        }
        if (found.moving() != null && !lod) {
            found.moving().paintAt(at);
        }
        GunTextures.Drawn drawn = found.drawn();
        return new int[][]{pixels(drawn.texture()), drawn.glass() == null ? null : pixels(drawn.glass().texture())};
    }

    @Nullable
    private static int[] pixels(ResourceLocation texture) {
        if (!(Minecraft.getInstance().getTextureManager().getTexture(texture) instanceof DynamicTexture dynamic)
                || dynamic.getPixels() == null) {
            return null;
        }
        NativeImage image = dynamic.getPixels();
        int[] out = new int[image.getWidth() * image.getHeight() + 2];
        out[0] = image.getWidth();
        out[1] = image.getHeight();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                out[2 + y * image.getWidth() + x] = abgr(image.getPixelRGBA(x, y));
            }
        }
        return out;
    }

    private static int abgr(int argb) {
        // NativeImage keeps ABGR
        return (argb & 0xFF00FF00) | ((argb >> 16) & 0xFF) | ((argb & 0xFF) << 16);
    }

    private Made make(Key key, double wear) {
        Optional<FinishData> finish;
        try {
            finish = data(key.finish(), key.look());
        } catch (RegionPending e) {
            return PENDING;
        }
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
        lap(Meter.Seg.READ);
        if (d.painted() != null) {
            try {
                return makePainted(key, wear, d, texels, base.get()[0], width, height);
            } catch (RuntimeException e) {
                // whatever a picture a server sent does to the composing, it costs that one finish and no more
                report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
                return NOTHING;
            }
        }
        try {
            return makePattern(key, wear, d, texels, base.get()[0], width, height);
        } catch (RuntimeException e) {
            // texels a resource pack or the region cache gave that do not fit: that one finish, not every gun
            report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
            return NOTHING;
        }
    }

    private Made makePattern(Key key, double wear, FinishData d, SkinTexels texels, int[] base, int width,
                             int height) {
        // the gun's texture drawn up n times: the paint in samples of about a quarter of a model unit, the rest of
        // the gun as it was; TaCZ takes a texture's coordinates as fractions, so a larger one fits the same model
        int n = texels.scale;
        SkinAlgo.Prepared prepared = SkinAlgo.prepare(base, width, texels.expand(), texels.texelSize / n,
                d.tileSize(), key.lod() ? d.lodPixel() : d.pixel(), SkinAlgo.strHash(key.finish()), wear,
                key.pattern(), key.wearNo(), d.side());
        lap(Meter.Seg.PREPARE);
        int[] argb = SkinAlgo.drawUp(base, width, height, n);
        lap(Meter.Seg.DRAW_UP);
        SkinAlgo.paint(prepared, d.tile(), d.tileSize(), null, argb);
        // the low-detail model is solid, and so is everything when glass is paint (Layers.asPaint)
        byte[] see = d.glass() == Layers.SOLID || key.lod() || key.solid() ? null
                : Layers.see(prepared, d.glass(), width * n, height * n);
        BitSet showing = paintShowing(prepared);
        lap(Meter.Seg.PAINT);
        return register(key, d, prepared, argb, width * n, height * n, n, showing, see, null);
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
        // the near picture's tiles, which alone move; the far model takes them as they rest, at their first frames
        byte[] tiling = null;
        byte[] tilingShade = null;
        TilingFrames.Placed[] placed = null;
        // whether the picture is one painted for this very model, so that what it paints anywhere shows
        boolean own = !key.lod() || farOf != null;
        if (!key.lod()) {
            n = Math.max(texels.scale, Picture.times(of.width(), of.height(), width, height));
            samples = texels.expand(n);
            picture = painted.near.argb();
            readiness = painted.near.readiness();
            pictureWidth = of.width();
            lit = painted.near.lit();
            if (painted.near.tiling() != null) {
                tiling = painted.near.tiling();
                tilingShade = painted.near.shade();
                placed = placed(painted, d, of, width, height);
            }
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
                pictureWidth, readiness, lit, tiling, tilingShade, SkinAlgo.strHash(key.finish()), wear, key.wearNo());
        lap(Meter.Seg.PREPARE);
        int[] argb = SkinAlgo.drawUp(base, width, height, n);
        lap(Meter.Seg.DRAW_UP);
        TilingFrames.Frame[] firsts = placed == null ? null : TilingFrames.first(placed);
        SkinAlgo.paint(prepared, d.tile(), d.tileSize(), null, rest, firsts, argb);
        BitSet showing = paintShowing(prepared);
        if (own) {
            int[] shown = picture;
            if (lit != null || firsts != null) {
                shown = TilingFrames.resting(painted.near, rest, firsts);
            }
            int[][] loose = SkinAlgo.loosePaint(base, samples, shown, pictureWidth);
            for (int i = 0; i < loose[0].length; i++) {
                argb[loose[0][i]] = loose[1][i];
                showing.set(loose[0][i]);
            }
            if (tiling != null) {
                // what the tiles mark on parts this mod does not know shows their first frame only
                looseTiles.put(key.finish(), TilingFrames.loose(loose[0], width * n, tiling, pictureWidth,
                        d.tilings().size()));
            }
        }
        byte[] see = null;
        if (!key.lod() && painted.near.see() != null) {
            see = Layers.see(samples, prepared, painted.near.see(), of.width(), width * n, height * n);
            if (key.solid()) {
                see = Layers.withoutGlass(see);
            }
        }
        lap(Meter.Seg.PAINT);
        return register(key, d, prepared, argb, width * n, height * n, n, showing, see, placed);
    }

    /**
     * The near picture's tiles laid on it: each from the top left corner of the pixels it takes, at the scale it
     * says. One whose texture does not read shows as painted.
     */
    private TilingFrames.Placed[] placed(Unpacked painted, FinishData d, Picture of, int gunWidth, int gunHeight) {
        TilingFrames[] frames = new TilingFrames[d.tilings().size()];
        for (int t = 0; t < frames.length; t++) {
            Tiling tiling = d.tilings().get(t);
            frames[t] = !tiling.game() ? d.own()[t] : tilingTextures.of(tiling.texture(), tiling.colours());
        }
        return TilingFrames.place(painted.near.tiling(), of.width(), d.tilings(), frames,
                Picture.times(of.width(), of.height(), gunWidth, gunHeight));
    }

    /**
     * The near picture as it rests: lit as far as it rests, its tiles, when it has any, at their first frames.
     */
    private int[] resting(Unpacked painted, FinishData d, Picture of, int gunWidth, int gunHeight) {
        if (painted.near.tiling() == null) {
            return painted.near.shown(d.reactions().lit());
        }
        return TilingFrames.resting(painted.near, d.reactions().lit(),
                TilingFrames.first(placed(painted, d, of, gunWidth, gunHeight)));
    }

    /**
     * The near picture carried to the low-detail model's texture drawn up {@code n} times, worked out once for that
     * fineness.
     */
    private SkinAlgo.Carried carried(Unpacked painted, FinishData d, Picture of, SkinTexels.Samples samples,
                                     int n, int height, SkinTexels texels) {
        if (painted.far == null || painted.carriedTimes != n) {
            SkinTexels main = d.main();
            if (main == null) {
                throw new IllegalArgumentException("no full-detail texels to carry the picture over from");
            }
            int fine = Math.max(main.scale, Picture.times(of.width(), of.height(), main.width, main.height));
            painted.far = SkinAlgo.farPicture(main.expand(fine), resting(painted, d, of, main.width, main.height),
                    of.width(),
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
                          int times, BitSet showing, @Nullable byte[] see, @Nullable TilingFrames.Placed[] placed) {
        int[] solid = Layers.solid(argb, see);
        int[] over = Layers.glass(argb, see);
        int number = next++;
        ResourceLocation id = TaczSpray.id("finish/" + number);
        NativeImage solidImage = image(solid, width, height);
        lap(Meter.Seg.IMAGE);
        // the image goes to the graphics card as the texture is made
        DynamicTexture texture = new FinishTexture(solidImage, key.original(), showing, d.material());
        Minecraft.getInstance().getTextureManager().register(id, texture);
        lap(Meter.Seg.UPLOAD);
        GunTextures.Glass glass = null;
        DynamicTexture glassTexture = null;
        if (over != null) {
            ResourceLocation glassId = TaczSpray.id("finish/" + number + "_glass");
            NativeImage glassImage = image(over, width, height);
            lap(Meter.Seg.IMAGE);
            glassTexture = new DynamicTexture(glassImage);
            Minecraft.getInstance().getTextureManager().register(glassId, glassTexture);
            lap(Meter.Seg.UPLOAD);
            glass = new GunTextures.Glass(glassId, new GlassMap(over, width / times, times));
        }
        // the items are inside the gun as it is seen close up; the low-detail model has no inside, nor shapes
        List<Inside> inside = key.lod() ? List.of() : d.inside();
        GunShapes added = key.lod() || d.shapes().isEmpty() ? null
                : shapes(key.finish(), key.look(), d.shapes()).orElse(null);
        if (glass != null || !inside.isEmpty() || added != null) {
            layered.add(key.finish());
        }
        // the low-detail model stays still, whatever its gun does: it is drawn as the finish rests
        Reactions reactions = key.lod() ? new Reactions(d.reactions().lit(), Map.of()) : d.reactions();
        // tiles move on the full-detail model only, and only when one of their textures has more than one frame; a
        // texture painted again for anything else is painted with its tiles, moving or not
        TilingFrames.Placed[] tiles = key.lod() ? null : placed;
        boolean tilesMove = tiles != null && TilingFrames.moves(tiles);
        Moving moving = d.anim().isEmpty() && !reactions.lights() && !tilesMove ? null : new Moving(prepared,
                d.tile(), d.tileSize(), d.anim(), texture, glassTexture, see, argb, width, reactions, tiles,
                tilesMove);
        Made made = new Made(id, moving, new GunTextures.Drawn(id, glass, inside, reactions, added),
                bytes(width, height, glass != null, moving != null));
        lap(Meter.Seg.EXTRAS);
        return made;
    }

    /** A finish's shapes made ready to draw, the first time any of its textures asks for them. */
    private Optional<GunShapes> shapes(String finish, String look, List<Shape> of) {
        Ready ready = shapes.get(finish);
        Optional<GunShapes> found = ready == null ? null : ready.shapes();
        if (found == null) {
            Map<String, TilingFrames> plain = new HashMap<>();
            found = Optional.ofNullable(GunShapes.of(of, tilingTextures::of, shape -> {
                try {
                    TilingFrames frames = plain.computeIfAbsent(shape.texture(),
                            t -> TilingFrames.of(shape.strip(), null));
                    return shape.colours() == null ? frames : frames.recoloured(shape.colours());
                } catch (RuntimeException e) {
                    reportShape(finish, shape.texture(), e.toString());
                    return null;
                }
            }, (what, why) -> reportShape(finish, what, why)));
            shapes.put(finish, new Ready(look, found));
        }
        return found;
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

    /**
     * About how much a composed texture takes: the image kept in memory and its copy on the graphics card, as much
     * again for the glass, under a shader pack the specular and normal maps made for it, and a moving one's colours.
     */
    private static long bytes(int width, int height, boolean glass, boolean moving) {
        long one = 4L * width * height;
        long copies = 2 + (glass ? 2 : 0) + (Shaders.inUse() ? 3 : 0) + (moving ? 1 : 0);
        return one * copies;
    }

    /** Gives a composed texture's textures back to the game, once this frame is drawn. */
    private static void release(Made made) {
        GunTextures.Drawn drawn = made.drawn();
        if (drawn == null) {
            return;
        }
        LaterReleases.release(drawn.texture());
        if (drawn.glass() != null) {
            LaterReleases.release(drawn.glass().texture());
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

    /** Whether the texture for a gun on a display block is ready, composing it if it may be; see {@link #DISPLAYS_MB}. */
    @Override
    public boolean ready(Finish finish, ResourceLocation original, boolean lod) {
        ceiling = DISPLAYS_MB << 20;
        try {
            // a gun on a display block is on nobody
            return compose(finish, original, lod, true, true) != null;
        } finally {
            ceiling = BUDGET_MB << 20;
        }
    }

    /** Between frames: lets go of the textures over what is kept that have gone idle since one was last composed. */
    public void tidy() {
        evict(Util.getMillis());
    }

    private void evict(long now) {
        for (Key key : budget.overflow(now)) {
            Made gone = made.remove(key);
            if (gone != null) {
                release(gone);
            }
        }
    }

    /**
     * A finish's data, read the first time it is asked for and kept.
     *
     * @throws RegionPending while the region it paints is being worked out (nothing is kept, and a finish whose
     *                       region is known is not read again until the region is ready)
     */
    private Optional<FinishData> data(String finish, String look) {
        Optional<FinishData> known = data.get(finish);
        if (known != null) {
            return known;
        }
        String region = regionOf.get(finish);
        if (region != null && ClientRegions.get(region, asking) instanceof RegionSource.Pending) {
            throw RegionPending.NOW;
        }
        Optional<FinishData> read = CustomLook.isCustom(look) ? loadCustom(finish, look)
                : Paintings.shipped().has(look) ? loadShipped(finish, look) : load(finish);
        data.put(finish, read);
        return read;
    }

    /**
     * Asks for the region a gun's finish paints, ahead of drawing it or more than as drawn (in the hand, revealed):
     * the first time, the finish is read (not its region). {@code holder} is the one the gun will be drawn for, so that
     * what is asked for is what will be drawn.
     */
    public void want(ItemStack gun, Holder holder, RegionService.Priority priority) {
        Finish finish = LookResolver.of(gun, holder);
        if (finish == null) {
            return;
        }
        String region = regionOf.get(finish.id());
        if (region != null) {
            ClientRegions.want(region, priority);
            return;
        }
        if (data.containsKey(finish.id())) {
            return;
        }
        // a full inventory of guns is not read in one tick: those not in a hand a few at a time
        if (priority.ordinal() < RegionService.Priority.HELD.ordinal()) {
            if (readsLeft <= 0) {
                return;
            }
            readsLeft--;
        }
        RegionService.Priority before = asking;
        asking = priority;
        try {
            data(finish.id(), finish.look());
        } catch (RegionPending e) {
            // asked for; read when drawn
        } finally {
            asking = before;
        }
    }

    /** How many finishes of guns not in a hand {@link #want} may read from now (a round of asking ahead). */
    public void allowReads(int finishes) {
        readsLeft = finishes;
    }

    /** A finish's region is not ready: thrown through what reads the finish, and caught where it is made. */
    private static final class RegionPending extends RuntimeException {
        static final RegionPending NOW = new RegionPending();

        private RegionPending() {
            super("the region is being worked out", null, false, false);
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
            // the region every finish on that gun and cover paints (first, so that a finish whose region is being worked
            // out reads no more than its finish.json until it is ready)
            if (!json.has("texels")) {
                report(finish, "finish.json names no region (\"texels\"); a finish's own texel files are no longer read");
                return Optional.empty();
            }
            String from = texelsFor(json.get("texels"));
            if (!from.matches("[a-z0-9_]+")) {
                throw new IOException("bad texels directory " + from);
            }
            regionOf.put(finish, from);
            SkinTexels[] models = shared(from);
            int[][] tile = readImage(rm, TaczSpray.id(dir + "pattern.png"))
                    .orElseThrow(() -> new IOException("no pattern.png"));
            return Optional.of(new FinishData(models[0], models[1], tile[0], tile[1][0], json.get("pixel").getAsDouble(),
                    json.get("lod_pixel").getAsDouble(), anim(json),
                    json.has("projection") && "side".equals(json.get("projection").getAsString()), material(json),
                    null, CustomFinish.glass(json), List.of(), Reactions.NONE, List.of(), null, List.of()));
        } catch (RegionPending e) {
            throw e;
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
    private SkinTexels[] shared(String from) throws IOException {
        return region(from).array();
    }

    /** A region's models, when it is ready; {@link RegionPending} through the caller while it is worked out. */
    private RegionSource.Models region(String from) throws IOException {
        RegionSource.Result result = ClientRegions.get(from, asking);
        if (result instanceof RegionSource.Ready ready) {
            return ready.models();
        }
        if (result instanceof RegionSource.Failed failed) {
            throw failed.cause();
        }
        throw RegionPending.NOW;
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
            regionOf.put(finish, from);
            RegionSource.Models region = region(from);
            // whether a painting fits is the paper's to say, not the layout's name: a painting for another TaCZ
            // release's layout fits wherever the gun is laid out the same way
            if (picture != null && !laidOut(finish, gun, picture, region.layout().near(), from, region.main())) {
                return Optional.empty();
            }
            Picture far = picture == null ? null : farLaidOut(finish, gun, picture.layout(), c.far(),
                    region.layout().far(), from, region.lod());
            SkinTexels[] models = region.array();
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
            List<Tiling> tilings = picture == null ? List.of() : c.tilings();
            List<Shape> added = picture == null ? List.of() : c.shapes();
            return Optional.of(new FinishData(models[0], models[1], tile, c.size(), c.pixel(), c.pixel(), anim,
                    c.side(), material, picture == null ? null : new Painted(picture, far, models[2]), c.glass(),
                    picture == null ? List.of() : c.inside(), c.reactions(), tilings, ownFrames(finish, tilings),
                    added));
        } catch (RegionPending e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            report(finish, e.toString());
            return Optional.empty();
        }
    }

    /**
     * The frames of each tile that is a picture of the finish's own, as they came with it, in the tile's colours;
     * null for a texture of the game's, and for frames that do not read (that tile then shows as painted).
     */
    @Nullable
    private TilingFrames[] ownFrames(String finish, List<Tiling> tilings) {
        if (tilings.isEmpty()) {
            return null;
        }
        TilingFrames[] own = new TilingFrames[tilings.size()];
        // a picture two tiles take is unpacked once; each lays it on its own colours
        Map<String, TilingFrames> plain = new HashMap<>();
        for (int t = 0; t < own.length; t++) {
            Tiling tiling = tilings.get(t);
            if (tiling.game()) {
                continue;
            }
            try {
                TilingFrames frames = plain.get(tiling.texture());
                if (frames == null) {
                    frames = TilingFrames.of(tiling.strip(), null);
                    plain.put(tiling.texture(), frames);
                }
                own[t] = tiling.colours() == null ? frames : frames.recoloured(tiling.colours());
            } catch (RuntimeException e) {
                report(finish + " (" + tiling.texture() + ")", e.toString());
            }
        }
        return own;
    }

    /**
     * How many frames a texture of the game's that a tile names has; -1 when it cannot be read.
     */
    public int framesOf(String texture) {
        return tilingTextures.framesOf(texture);
    }

    /**
     * How large a frame of a texture of the game's is as a shape takes it, {width, height}; null when it cannot be
     * read.
     */
    @Nullable
    public int[] frameSizeOf(String texture) {
        return tilingTextures.frameSizeOf(texture);
    }

    /**
     * How many pixels each of a finish's tiles marks on parts this mod does not know, which show its first frame
     * only; null until the finish's full-detail texture has been composed since it last changed.
     */
    @Nullable
    public int[] looseTiles(String finish) {
        int[] counts = looseTiles.get(finish);
        return counts == null ? null : counts.clone();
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

    /**
     * Whether a picture lands where it was painted on the gun here, as {@link Layouts#fit} rules on the gun's near
     * model in the gun packs the game has, and is of a size the gun's texture here takes. Says once why not.
     *
     * @param key   the gun's near {@link io.github.ryukadev.taczspray.region.LayoutKey} as its region was worked out
     * @param here  the gun's layout on this TaCZ release
     * @param model the near model's texels, for the size of its texture; null where it has none
     */
    private boolean laidOut(String finish, String gun, Picture picture, String key, String here,
                            @Nullable SkinTexels model) {
        Layouts.Fit fit;
        try {
            fit = layouts().fitNear(picture.layout(), picture.paper(), key, here);
        } catch (IOException e) {
            report(finish, "the mod's list of layouts does not read: " + e.getMessage());
            return false;
        }
        String why = fit == Layouts.Fit.TAKES ? sizeOff(picture, model)
                : whyNot(fit, "the texture of " + gun, picture.layout(), "the painting would land in the wrong "
                + "places", "paint it again on this release");
        if (why != null) {
            report(finish, why);
            return false;
        }
        return true;
    }

    /**
     * The picture painted for the gun's far model, where it lands where it was painted on the far model here (as
     * {@link Layouts#fit} rules) and is of a size its texture takes; null where it would not, and the painting is then
     * carried over to the far model as for a finish without one. Says once why.
     *
     * @param key   the gun's far {@link io.github.ryukadev.taczspray.region.LayoutKey}; null where it has no far model
     * @param here  the gun's layout on this TaCZ release
     * @param model the far model's texels, for the size of its texture; null where it has none
     */
    @Nullable
    private Picture farLaidOut(String finish, String gun, String layout, @Nullable Picture far, @Nullable String key,
                               String here, @Nullable SkinTexels model) {
        if (far == null || key == null) {
            return far;
        }
        Layouts.Fit fit;
        try {
            fit = layouts().fitFar(layout, far.paper(), key, here);
        } catch (IOException e) {
            reportShape(finish, "far", "the mod's list of layouts does not read: " + e.getMessage());
            return null;
        }
        String why = fit == Layouts.Fit.TAKES ? sizeOff(far, model)
                : whyNot(fit, "the far model's texture of " + gun, layout, "far.png is not drawn",
                "paint far.png again on this release, or take it out");
        if (why == null) {
            return far;
        }
        reportShape(finish, "far", why + "; the painting is carried over to the far model");
        return null;
    }

    /**
     * Why a picture does not land where it was painted, for the log: {@code what} is laid out otherwise here, and
     * what to do about it, which depends on why.
     *
     * @param so    what follows from it
     * @param again what to do where TaCZ itself changed the model
     */
    private String whyNot(Layouts.Fit fit, String what, String layout, String so, String again) {
        String tacz;
        try {
            tacz = layouts().tacz();
        } catch (IOException e) {
            tacz = "here";
        }
        return switch (fit) {
            case OWN_PAPER -> "it was painted on a model a resource pack or gun pack changed (its \"paper\" is not "
                    + "how TaCZ's own gun pack lays out " + what + "), and the gun packs here lay " + what
                    + " out otherwise, so " + so + ". Turn on the pack it was painted with; if that pack has since "
                    + "changed the model, it has to be painted again";
            case THIS_RELEASE -> "TaCZ " + tacz + " lays out " + what + " otherwise than the TaCZ release it was "
                    + "painted for (" + layout + "), so " + so + ": " + again;
            default -> "the gun packs here lay out " + what + " otherwise than the gun it was painted on (a resource "
                    + "pack or gun pack changes this gun's model, or the default gun pack in tacz/ was unpacked by "
                    + "another version of TaCZ), so " + so + ". " + UNPACK_AGAIN;
        };
    }

    /**
     * Why a picture cannot be drawn on a texture of the model's size, where a hand-edited paper says it is painted for
     * a texture of another size; null where it can.
     */
    @Nullable
    private static String sizeOff(Picture picture, @Nullable SkinTexels model) {
        if (model == null) {
            return null;
        }
        try {
            Picture.times(picture.width(), picture.height(), model.width, model.height);
            return null;
        } catch (IllegalArgumentException e) {
            return "the picture is " + picture.width() + "x" + picture.height() + " and the texture here is "
                    + model.width + "x" + model.height + ", which it was not painted for (is \"paper\" in finish.json "
                    + "this picture's own?)";
        }
    }

    /** What to do about a gun pack laid out otherwise, told with it. */
    private static final String UNPACK_AGAIN = "If no pack of yours changes it, TaCZ's own gun pack in tacz/ may be "
            + "left from another version of TaCZ: close the game, delete tacz/tacz_default_gun and start the game "
            + "again (with DefaultPackDebug off in TaCZ's tacz-pre.toml), and TaCZ unpacks it afresh";

    private Layouts layouts() throws IOException {
        if (layouts == null) {
            layouts = Layouts.load(TaczRelease.version());
        }
        return layouts;
    }

    /** Says once why one of a finish's shapes (or its far picture) is not drawn, or not as it should be. */
    private void reportShape(String finish, String what, String why) {
        if (reported.add(finish + " (" + what + ")")) {
            TaczSpray.LOG.warn("Custom finish {}: {}", finish, why);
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

    /**
     * A region changed (its gun's files did, or it has texels where it had none): the finishes painting it are read
     * and composed again, the others stay as they are. Render thread.
     */
    public void forgetRegion(String region) {
        Set<String> finishes = new HashSet<>();
        regionOf.forEach((finish, of) -> {
            if (of.equals(region)) {
                finishes.add(finish);
            }
        });
        if (finishes.isEmpty()) {
            return;
        }
        made.entrySet().removeIf(e -> {
            if (!finishes.contains(e.getKey().finish())) {
                return false;
            }
            release(e.getValue());
            return true;
        });
        budget.removeIf(key -> finishes.contains(key.finish()));
        layered.removeAll(finishes);
        for (String finish : finishes) {
            Ready ready = shapes.remove(finish);
            if (ready != null) {
                ready.shapes().ifPresent(GunShapes::release);
            }
        }
        GunExtras.forget();
        data.keySet().removeAll(finishes);
        regionOf.keySet().removeAll(finishes);
        unpacked.keySet().removeAll(finishes);
        looseTiles.keySet().removeAll(finishes);
        reported.removeIf(r -> finishes.stream().anyMatch(f -> r.equals(f) || r.startsWith(f + " (")));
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
        budget.removeIf(key -> key.look().equals(look));
        layered.removeIf(finish -> finish.endsWith(suffix));
        shapes.values().removeIf(ready -> {
            if (!ready.look().equals(look)) {
                return false;
            }
            ready.shapes().ifPresent(GunShapes::release);
            return true;
        });
        GunExtras.forget();
        data.keySet().removeIf(finish -> finish.endsWith(suffix));
        regionOf.keySet().removeIf(finish -> finish.endsWith(suffix));
        unpacked.keySet().removeIf(finish -> finish.endsWith(suffix));
        looseTiles.keySet().removeIf(finish -> finish.endsWith(suffix));
        // what was said of it, of its low-detail model ("<finish> (lod)") and of its parts ("<finish> (flow.png)")
        reported.removeIf(finish -> finish.endsWith(suffix) || finish.contains(suffix + " ("));
    }

    /** Drops every texture and all the data read, to be read and composed again: new resources, or new finishes. */
    public void forget() {
        stale = false;
        regions = null;
        made.values().forEach(FinishTextures::release);
        made.clear();
        budget.clear();
        layered.clear();
        shapes.values().forEach(ready -> ready.shapes().ifPresent(GunShapes::release));
        shapes.clear();
        GunExtras.forget();
        data.clear();
        regionOf.clear();
        unpacked.clear();
        // the regions are the region service's: kept across reloads, and looked for again by it
        bases.clear();
        reported.clear();
        looseTiles.clear();
        tilingTextures.forget();
    }
}
