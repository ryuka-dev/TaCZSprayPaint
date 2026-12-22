package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.Shape;
import io.github.ryukadev.taczspray.Timeline;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.region.HeapWatch;
import io.github.ryukadev.taczspray.client.region.RegionService;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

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
 * low-detail model shows each tile at its first frame.
 *
 * <p>Nothing is read or composed while a gun is drawn: a gun whose texture is not ready is drawn as it is, and its
 * texture asked for. At the start of each frame ({@link #frame}) the finishes asked for are handed to be read, and the
 * textures asked for to be composed, in the order first asked, elsewhere ({@link ComposeService}); what came back is
 * taken, and at most one texture is made a texture of the game's (the only part on the render thread), so that many
 * guns coming into view together do not all cost the same frame.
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
 * <p>What a texture is composed of is worked out here (the finish read, its region, the gun's texture), and the
 * pixels are composed by {@link Composer} from that alone; here they are made textures of the game's.
 *
 * <p>Which textures are kept is {@link TextureBudget}'s: every one drawn in the last {@value #BUSY_MS} ms, and of the
 * others the {@value #KEPT} drawn last, within {@value #BUDGET_MB} MB together. A full-detail one is as large as the
 * gun's texture drawn up (4 MB for a 1024 square, as much again kept in memory). When the bytes are spent on guns
 * all being drawn, a gun coming into view is drawn with its own texture until one of theirs goes. Textures let go of
 * are given back to the game between frames ({@link LaterReleases}). Anything missing or wrong (no data, a texture of
 * another size, a newer format) draws the gun's own texture and is logged once; what could not be read just now
 * (the resources were being reloaded) or composed for want of memory is tried again later ({@link Backoff}).
 * Render thread only, but for the composing itself.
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
    /** A texture or finish not asked for again in this long is no longer wanted: it is not drawn. */
    static final long ASKED_MS = 2000;
    /** At most this many tasks handed to composing and not back yet: one under way, one waiting its turn. */
    static final int HANDED = 2;
    /**
     * At most this many textures composed or being composed and not yet made textures of the game's, nor more bytes
     * than {@link #AHEAD_BYTES} of them: so that composing runs ahead of the frames only so far.
     */
    static final int AHEAD = 2;
    static final long AHEAD_BYTES = 64L << 20;
    /**
     * Textures of at least this many pixels (more than a band) are uploaded a band of rows a frame, of at most
     * {@link #BAND_PIXELS} pixels each; smaller ones whole. Lower only for development ({@code taczspray.dev.bandFrom}), to try bands on
     * guns whose textures are all smaller.
     */
    static final int BAND_PIXELS = Math.max(1, Integer.getInteger("taczspray.dev.bandPixels", 1 << 20));
    static final long BAND_FROM = Long.getLong("taczspray.dev.bandFrom", BAND_PIXELS + 1L);
    /**
     * Development: {@link #snapshot} reads the textures back from the graphics card rather than from their pixels kept
     * in memory, so that what was uploaded is what is compared.
     */
    static final boolean READ_BACK = Boolean.getBoolean("taczspray.dev.readBack");
    /**
     * About how much of the heap composing takes for each pixel of the texture it composes: the painted samples worn,
     * the pixels and their two layers. Held for it while it is composed ({@link HeapWatch}).
     */
    static final long HEAP_PER_PIXEL = 80;
    /**
     * Development ({@code -Dtaczspray.dev.composeStub=true}): a painted gun is drawn as painted guns are, with its own
     * texture given as the painted one; nothing is composed or uploaded. What is left is what drawing a painted gun
     * costs by itself, to measure composing against. Read once, at start.
     */
    static final boolean COMPOSE_STUB = Boolean.getBoolean("taczspray.dev.composeStub");
    /**
     * Development ({@code -Dtaczspray.dev.texturePlaces=true}): say in the log, once each, where TaCZ draws a painted
     * gun from elsewhere than its region's files name. They are counted either way ({@link #places}).
     */
    private static final boolean SAY_PLACES = Boolean.getBoolean("taczspray.dev.texturePlaces");
    /**
     * Development ({@code -Dtaczspray.dev.failGlassRegister=true}): registering a glass texture fails, to check that
     * what was made of that texture is given back ({@link #leaks}). It decides only whether that step throws. Read
     * once, at start.
     */
    static final boolean FAIL_GLASS = Boolean.getBoolean("taczspray.dev.failGlassRegister");

    /**
     * A finish read, and the region it paints as it was when its region was ready: what each of its textures is
     * composed from ({@link Composer.Job}); and whether it lands on the gun here ({@link Composer#lands}): one that
     * does not is drawn as the gun is, and does nothing of its own.
     */
    private record Read(Composer.Description description, RegionSource.Models models, boolean lands, long epoch) {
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

    private final Map<Composer.Key, Made> made = new HashMap<>();
    private final TextureBudget<Composer.Key> budget = new TextureBudget<>(BUDGET_MB << 20, KEPT, BUSY_MS);
    /** Below how many bytes the textures being drawn are kept, for the texture asked for now. */
    private long ceiling = BUDGET_MB << 20;
    /** Each finish read, by finish: empty for one that cannot be drawn. */
    private final Map<String, Optional<Read>> data = new HashMap<>();
    /**
     * The region each finish read so far paints, by finish: so that a finish whose region is not ready yet is not read
     * again each frame, and a gun ahead of being drawn is asked for by its region.
     */
    private final Map<String, String> regionOf = new HashMap<>();
    /** How much the region asked for now is wanted ({@link #want}); drawn, otherwise. */
    private RegionService.Priority asking = RegionService.Priority.DRAWN;
    /** How many more finishes {@link #want} may read for guns not in a hand, until {@link #allowReads}. */
    private int readsLeft = Integer.MAX_VALUE;
    /** Where composing is done, and what it keeps of what it read: the render thread only hands it tasks. */
    private final ComposeService service = new ComposeService();
    /** What each finish read so far says of the region it paints; empty for one that cannot be read. */
    private final Map<String, Optional<Composer.Head>> heads = new HashMap<>();
    /** Finishes to read, by finish, in the order first asked: handed to be read at the start of a frame. */
    private final Map<String, ReadAsk> toRead = new LinkedHashMap<>();
    /** Textures to compose, in the order first asked: handed to be composed at the start of a frame. */
    private final Map<Composer.Key, Asked> asked = new LinkedHashMap<>();
    /** The tasks handed to composing and not back yet, at most {@link #HANDED}. */
    private final List<Handed> handed = new ArrayList<>();
    /** Textures composed, in the order they came back, to be made textures of the game's one a frame. */
    private final ArrayDeque<ComposeTask> toUpload = new ArrayDeque<>();
    /** A texture too large to upload in one frame, being uploaded a band of rows a frame; null for none. */
    @Nullable
    private Bands bands;
    /** How many times each region was forgotten, by region. */
    private final Map<String, Long> regionGenerations = new HashMap<>();
    private final HeapWatch heap = new HeapWatch();
    private long heapRoom;
    private long heapSeenAt = Long.MIN_VALUE;
    /** While a texture is made one of the game's: what composing read for its shapes ({@link #shapeTexture}). */
    private Map<String, TilingFrames> shapeFrames = Map.of();
    /** Finishes whose files could not be read just now, and when to read them again. */
    private final Backoff<String> readsPutOff = new Backoff<>(true);
    /** Finishes whose reading ran out of memory, and when to read them again: never given up on (memory comes back). */
    private final Backoff<String> readsShort = new Backoff<>(false);
    /** Frames begun ({@link #frame}), and in line the one whose turn was taken by a texture or a file read. */
    private long frames;
    private long turnTaken = -1;
    /** Something new was asked for since the last hand-over: handed over as it is drawn, where there is room. */
    private boolean newlyAsked;
    /** That composing stopped for good was said. */
    private boolean saidStopped;
    /** Textures that could not be composed just now (the resources could not be read), and when to try again. */
    private final Backoff<Composer.Key> composingPutOff = new Backoff<>(false);
    /** How many times everything was forgotten: what was read or composed before is not used after. */
    private long generation;
    /** How many times each look was forgotten (saved in the studio, sent again), by look. */
    private final Map<String, Long> lookGenerations = new HashMap<>();
    private final Set<String> reported = new HashSet<>();
    /**
     * How many frames each texture of the game's the studio asked about has, and how large they are made, {count,
     * width, height}; empty for one that does not read. From each file's first bytes and {@code .mcmeta} alone.
     */
    private final Map<String, Optional<int[]>> tileSizes = new HashMap<>();
    /** Development: the textures composed, and of them those TaCZ draws from elsewhere than the region's files say. */
    private long placesChecked;
    private long placesMissed;
    private final Set<String> placesSaid = new HashSet<>();
    /** Development: how many units, a frame each, a finish's full-detail texture was last made in, by finish. */
    private final Map<String, Integer> units = new HashMap<>();
    /** {@link #FAIL_GLASS}: how many times registering a glass texture was made to fail. */
    private int glassFailed;
    private int notAsUploaded;
    /** {@link #COMPOSE_STUB}: what each gun texture is drawn with, by itself. */
    private final Map<ResourceLocation, GunTextures.Drawn> stubs = new HashMap<>();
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
    /** Where the timing of the texture being composed has got to ({@link Meter#part}). */
    private long lapAt;
    /** For {@link #kept}: the compositions since it was last called. */
    private final long[] window = new long[3];
    /** The server's finishes changed: forget everything before the next texture (once for a batch of messages). */
    private boolean stale;

    private FinishTextures() {
        if (COMPOSE_STUB) {
            TaczSpray.LOG.warn("Development: painted guns are drawn with their own texture as the painted one, nothing "
                    + "composed (taczspray.dev.composeStub)");
        }
    }

    public static FinishTextures instance() {
        return INSTANCE;
    }

    /**
     * How many composed textures are kept and how many bytes they take, and how many were composed since the last
     * call and how long that took. For a diagnostic.
     */
    public String kept() {
        // composed on its own thread, or in line on the render thread; made textures of the game's on the render
        // thread
        Meter.ELSEWHERE.takeWindow(window);
        long composed = window[0];
        String out = textures() + "; composed " + composed + (composed == 0 ? "" : String.format(
                ", mean %.1f ms, max %.1f ms", window[1] / 1e6 / composed, window[2] / 1e6));
        Meter.RENDER.takeWindow(window);
        long made = window[0];
        return out + "; on the render thread " + made + (made == 0 ? "" : String.format(", mean %.1f ms, max %.1f ms",
                window[1] / 1e6 / made, window[2] / 1e6)) + (ComposeService.INLINE ? " (composed there, in line)" : "");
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
        Optional<Read> known = data.get(finish.id());
        return known == null || known.isEmpty() || !known.get().lands() ? Reactions.NONE
                : known.get().description().reactions();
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
        Composer.Key key = keyOf(finish, original, lod);
        Made found = made.get(key);
        long now = Util.getMillis();
        if (COMPOSE_STUB) {
            return stubbed(key, found, now, served);
        }
        if (found == null && ComposeService.INLINE) {
            found = composeHere(key, now);
            if (found == null) {
                return null;
            }
        } else if (found == null) {
            if (composing(key)) {
                // being read and composed, composed, or made the game's: not asked again, nor handed over again
                Meter.RENDER.waited(Meter.Wait.COMPOSING);
                return null;
            }
            Optional<Read> read;
            try {
                read = data(key.finish(), key.look());
            } catch (RegionPending e) {
                // drawn as it is until its region is ready and its finish read; asked for all the same, so that it
                // is composed as soon as its finish is read, with the reading where there is room
                ask(key, now);
                handNow(now);
                Meter.RENDER.waited(Meter.Wait.PENDING);
                return null;
            }
            if (read.isPresent() && read.get().lands()) {
                // composed elsewhere, in turn; until it is ready, and while the textures kept are all being drawn
                // and take all the bytes there are, a gun is drawn with its own texture
                if (composingPutOff.waiting(key, now)) {
                    Meter.RENDER.waited(Meter.Wait.PENDING);
                    return null;
                }
                if (!budget.roomFor(now, ceiling)) {
                    Meter.RENDER.waited(Meter.Wait.BUDGET);
                    return null;
                }
                ask(key, now);
                handNow(now);
                Meter.RENDER.waited(Meter.Wait.COMPOSING);
                return null;
            }
            found = NOTHING;
            made.put(key, found);
            budget.add(key, found.bytes(), now);
            evict(now);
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

    /**
     * {@link #COMPOSE_STUB}: the gun's own texture as the painted one, through the same gates as a composed texture
     * but the turn (its region ready, its finish read and landing on the gun, room among the textures kept, where it
     * takes what the composed texture would about), with nothing composed or uploaded.
     */
    @Nullable
    private GunTextures.Drawn stubbed(Composer.Key key, @Nullable Made found, long now, boolean served) {
        if (found == null) {
            if (!budget.roomFor(now, ceiling)) {
                Meter.RENDER.waited(Meter.Wait.BUDGET);
                return null;
            }
            found = stub(key);
            if (found == PENDING) {
                Meter.RENDER.waited(Meter.Wait.PENDING);
                return null;
            }
            made.put(key, found);
            budget.add(key, found.bytes(), now);
            evict(now);
        } else {
            budget.used(key, now);
        }
        if (found.drawn() == null) {
            Meter.RENDER.waited(Meter.Wait.FAILED);
        } else if (served) {
            Meter.RENDER.served();
        }
        return found.drawn();
    }

    /** {@link #stubbed}: what stands for the composed texture; nothing is registered for it. */
    private Made stub(Composer.Key key) {
        Optional<Read> finish;
        try {
            finish = data(key.finish(), key.look());
        } catch (RegionPending e) {
            return PENDING;
        }
        if (finish.isEmpty() || !finish.get().lands()) {
            return NOTHING;
        }
        // about what the composed one would take, as composing would draw it up
        long now = Util.getMillis();
        if (composingPutOff.waiting(key, now)) {
            return PENDING;
        }
        long bytes;
        try {
            bytes = service.inLine().estimate(key, finish.get().description(), finish.get().models(), generation,
                    Shaders.inUse());
        } catch (ResourceUnavailable e) {
            composingPutOff.failed(key, now);
            return PENDING;
        } catch (ComposeFiles.Swapping | ComposeWorker.Stale e) {
            return PENDING;
        }
        composingPutOff.done(key);
        if (bytes == 0) {
            return NOTHING;
        }
        GunTextures.Drawn drawn = stubs.computeIfAbsent(key.original(), o -> new GunTextures.Drawn(o, null, List.of(),
                Reactions.NONE, null));
        return new Made(key.original(), null, drawn, bytes);
    }

    private static Composer.Key keyOf(Finish finish, ResourceLocation original, boolean lod) {
        return new Composer.Key(finish.id(), finish.look(), original, lod, Double.doubleToLongBits(finish.wear()),
                finish.patternNo(), finish.wearNo(),
                Layers.asPaint(lod, Shaders.inUse(), PlayerSettings.seeThroughGlass(), GunExtras.broken()));
    }

    /**
     * Development ({@code dev/TextureDump}): the pixels this gun is drawn with, ARGB by row, the glass layer's too (null
     * when it has none), with a moving finish painted as it stands {@code at} ms on its clock with nothing of its gun's
     * playing, so that two runs give the same pixels; then how many items are inside it and whether shapes are added
     * to it. Null until the texture has been composed: call again on a later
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
        if (READ_BACK && (!asUploaded(found.drawn().texture()) || found.drawn().glass() != null
                && !asUploaded(found.drawn().glass().texture()))) {
            // before a moving one is painted again below, which uploads its box anew
            notAsUploaded++;
        }
        if (found.moving() != null && !lod) {
            found.moving().paintAt(at);
        }
        GunTextures.Drawn drawn = found.drawn();
        return new int[][]{pixels(drawn.texture()), drawn.glass() == null ? null : pixels(drawn.glass().texture()),
                {drawn.inside().size(), drawn.shapes() == null ? 0 : 1}};
    }

    /** Development, with {@link #READ_BACK}: whether the graphics card holds what is kept of a texture in memory. */
    private static boolean asUploaded(ResourceLocation texture) {
        if (!(Minecraft.getInstance().getTextureManager().getTexture(texture) instanceof DynamicTexture dynamic)
                || dynamic.getPixels() == null) {
            return false;
        }
        return Arrays.equals(pixels(dynamic.getPixels()), pixels(texture));
    }

    /**
     * Development, with {@link #READ_BACK}: how many times {@link #snapshot} found a texture that the graphics card
     * does not hold as it is kept in memory.
     */
    public int notAsUploaded() {
        return notAsUploaded;
    }

    @Nullable
    private static int[] pixels(ResourceLocation texture) {
        if (!(Minecraft.getInstance().getTextureManager().getTexture(texture) instanceof DynamicTexture dynamic)
                || dynamic.getPixels() == null) {
            return null;
        }
        NativeImage kept = dynamic.getPixels();
        NativeImage image = kept;
        if (READ_BACK) {
            // what the graphics card holds, read back as the game would dump it
            image = new NativeImage(kept.getWidth(), kept.getHeight(), false);
            dynamic.bind();
            image.downloadTexture(0, false);
        }
        try {
            return pixels(image);
        } finally {
            if (image != kept) {
                image.close();
            }
        }
    }

    private static int[] pixels(NativeImage image) {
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

    // ---- composing, in turn

    /**
     * At the start of a frame, before anything is drawn: what composing handed back is taken, the finishes and
     * textures asked for are handed over in turn as far as there is room, and at most one texture composed is made a
     * texture of the game's. Render thread.
     */
    public void frame() {
        if (!Minecraft.getInstance().isSameThread()) {
            return;
        }
        if (stale) {
            forget();
        }
        long now = Util.getMillis();
        frames++;
        receive();
        dispatch(now);
        uploadOne(now);
    }

    /** A finish asked to be read: its look, how much its region is wanted, when it was last asked. */
    private static final class ReadAsk {
        final String look;
        RegionService.Priority priority;
        long at;

        ReadAsk(String look, RegionService.Priority priority, long at) {
            this.look = look;
            this.priority = priority;
            this.at = at;
        }
    }

    /** A texture asked to be composed: below how many bytes the textures kept must be for it, when last asked. */
    private static final class Asked {
        final Composer.Key key;
        long ceiling;
        long at;

        Asked(Composer.Key key, long ceiling, long at) {
            this.key = key;
            this.ceiling = ceiling;
            this.at = at;
        }
    }

    /**
     * In line ({@link ComposeService#INLINE}): the texture composed where it is first drawn, as the same tasks on the
     * render thread, its finish read first where it was not; one texture a frame, and a frame that read a file has
     * had its turn. Null, the gun drawn as it is, while it waits for its turn, its region or its files.
     */
    @Nullable
    private Made composeHere(Composer.Key key, long now) {
        if (turnTaken == frames) {
            Meter.RENDER.waited(Meter.Wait.COMPOSING);
            return null;
        }
        long opened = ComposeFiles.opened();
        try {
            return composeHereNow(key, now);
        } finally {
            if (ComposeFiles.opened() != opened) {
                turnTaken = frames;
            }
        }
    }

    @Nullable
    private Made composeHereNow(Composer.Key key, long now) {
        String finish = key.finish();
        if (!data.containsKey(finish)) {
            if (readsPutOff.waiting(finish, now) || readsShort.waiting(finish, now)) {
                Meter.RENDER.waited(Meter.Wait.PENDING);
                return null;
            }
            Optional<Composer.Head> head = heads.get(finish);
            if (head == null) {
                Composer.Source source = source(finish, key.look());
                if (source == null) {
                    data.put(finish, Optional.empty());
                } else {
                    hand(new HeadTask(source, this));
                    head = heads.get(finish);
                }
            }
            if (head != null && head.isEmpty()) {
                data.put(finish, Optional.empty());
            } else if (head != null) {
                RegionSource.Result result = ClientRegions.get(head.get().region(), asking);
                if (result instanceof RegionSource.Failed failed) {
                    report(finish, failed.cause().toString());
                    data.put(finish, Optional.empty());
                } else if (result instanceof RegionSource.Ready ready) {
                    hand(new DescribeTask(head.get(), ready.models(), this, null, 0));
                }
            }
        }
        Optional<Read> read = data.get(finish);
        if (read == null) {
            Meter.RENDER.waited(Meter.Wait.PENDING);
            return null;
        }
        if (read.isEmpty() || !read.get().lands()) {
            Made found = NOTHING;
            made.put(key, found);
            budget.add(key, found.bytes(), now);
            evict(now);
            return found;
        }
        if (composingPutOff.waiting(key, now)) {
            Meter.RENDER.waited(Meter.Wait.PENDING);
            return null;
        }
        if (!budget.roomFor(now, ceiling)) {
            Meter.RENDER.waited(Meter.Wait.BUDGET);
            return null;
        }
        if (read.get().epoch() != ComposeFiles.epoch().now()) {
            data.remove(finish);
            Meter.RENDER.waited(Meter.Wait.PENDING);
            return null;
        }
        RegionSource.Models models = read.get().models();
        checkPlace(key, models);
        turnTaken = frames;
        hand(new ComposeTask(new Composer.Job(key, Double.longBitsToDouble(key.wear()), read.get().description(),
                models, generation, read.get().epoch()), regionOf.get(finish),
                Composer.pixels(key, read.get().description(), models), this));
        uploadOne(now);
        Made found = made.get(key);
        if (found == null) {
            // not composed (tried again later), or a large texture uploaded a band a frame
            Meter.RENDER.waited(Meter.Wait.COMPOSING);
        }
        return found;
    }

    /** Hands over at once what was newly asked for while drawing, where there is room; never in line. */
    private void handNow(long now) {
        if (newlyAsked && !ComposeService.INLINE && handed.size() < HANDED) {
            newlyAsked = false;
            dispatch(now);
        }
    }

    /** Asks for a texture to be composed, in turn; asked again, it is kept wanted, within the most room asked. */
    private void ask(Composer.Key key, long now) {
        Asked a = asked.get(key);
        if (a == null) {
            asked.put(key, new Asked(key, ceiling, now));
            newlyAsked = true;
        } else {
            a.at = now;
            a.ceiling = Math.max(a.ceiling, ceiling);
        }
    }

    /**
     * A task handed to composing, with what it was asked of as of when it was handed: what comes back of it is used
     * only while all of that still holds ({@link #current}).
     */
    private abstract static class Handed extends ComposeService.Task {
        final String finish;
        final String look;
        final long generation;
        final long lookGeneration;
        /** The region it is of; null for a finish whose region is not known yet. */
        @Nullable
        final String region;
        final long regionGeneration;

        Handed(String finish, String look, @Nullable String region, FinishTextures of) {
            this.finish = finish;
            this.look = look;
            this.region = region;
            this.generation = of.generation;
            this.lookGeneration = of.lookGenerations.getOrDefault(look, 0L);
            this.regionGeneration = region == null ? 0 : of.regionGenerations.getOrDefault(region, 0L);
        }

        /** Of what {@code as} was asked of, as of when it was handed: a task done inside it. */
        Handed(Handed as) {
            this.finish = as.finish;
            this.look = as.look;
            this.region = as.region;
            this.generation = as.generation;
            this.lookGeneration = as.lookGeneration;
            this.regionGeneration = as.regionGeneration;
        }
    }

    /** Reads what a finish's files say of the region it paints. */
    private static final class HeadTask extends Handed {
        final Composer.Source source;
        Optional<Composer.Head> head;

        HeadTask(Composer.Source source, FinishTextures of) {
            super(source.finish(), source.look(), null, of);
            this.source = source;
        }

        @Override
        void run(ComposeWorker worker, Composer.Laps laps) {
            head = worker.head(source, said);
        }
    }

    /**
     * Reads the rest of a finish once its region is ready, and whether it lands on the gun; then, where a texture of
     * it was asked for ({@link #then}), composes that too when the finish lands and it fits in the heap it was
     * allowed, so that no frame passes between the two.
     */
    private static final class DescribeTask extends Handed {
        final Composer.Head head;
        final RegionSource.Models models;
        /** A texture of this finish to compose once it is read; null for none. */
        @Nullable
        final Composer.Key then;
        /** The heap it may take for that texture: what there was beside the others when it was handed over. */
        final long allowance;
        volatile Optional<ComposeWorker.Described> described;
        /** The texture composed after it, with its own outcome; null when none was. */
        @Nullable
        ComposeTask follow;

        DescribeTask(Composer.Head head, RegionSource.Models models, FinishTextures of, @Nullable Composer.Key then,
                     long allowance) {
            super(head.source().finish(), head.source().look(), head.region(), of);
            this.head = head;
            this.models = models;
            this.then = then;
            this.allowance = allowance;
        }

        @Override
        void run(ComposeWorker worker, Composer.Laps laps) {
            described = worker.describe(head, models, said);
            epoch = worker.epoch();
            if (then == null || described.isEmpty() || !described.get().lands()) {
                return;
            }
            ComposeWorker.Described d = described.get();
            long pixels = Composer.pixels(then, d.description(), models);
            if (pixels * HEAP_PER_PIXEL > allowance) {
                // asked for again as it is drawn, and handed over as the heap then allows
                return;
            }
            ComposeTask c = new ComposeTask(new Composer.Job(then, Double.longBitsToDouble(then.wear()),
                    d.description(), models, generation, d.epoch()), this, pixels);
            ComposeService.within(c, worker, laps);
            follow = c;
        }

        @Override
        void close() {
            if (follow != null) {
                follow.close();
            }
        }
    }

    /**
     * Composes a texture and puts its pixels into the game's images, ready to be made textures of the game's. The
     * images are the task's until then ({@link #close}).
     */
    private static final class ComposeTask extends Handed {
        final Composer.Job job;
        /** The heap held for it while it is composed. */
        final long heap;
        /** About what its images take, while they wait to be made textures of the game's. */
        final long bytes;
        @Nullable
        Composer.Composed composed;
        @Nullable
        NativeImage solid;
        @Nullable
        NativeImage glass;

        ComposeTask(Composer.Job job, @Nullable String region, long pixels, FinishTextures of) {
            super(job.key().finish(), job.key().look(), region, of);
            this.job = job;
            this.heap = pixels * HEAP_PER_PIXEL;
            this.bytes = pixels * 8;
        }

        /** Composed inside the task that read its finish. */
        ComposeTask(Composer.Job job, DescribeTask in, long pixels) {
            super(in);
            this.job = job;
            this.heap = pixels * HEAP_PER_PIXEL;
            this.bytes = pixels * 8;
        }

        /**
         * The frames of the textures of the game's its shapes take ({@link #shapeKey}), read with it on composing's
         * side; null for one that does not read, or could not be read just now.
         */
        final Map<String, TilingFrames> shapes = new HashMap<>();

        static String shapeKey(String texture, @Nullable int[] colours) {
            return texture + (colours == null ? "" : java.util.Arrays.toString(colours));
        }

        @Override
        void run(ComposeWorker worker, Composer.Laps laps) {
            // of the epoch its finish was read in, whatever its shapes' frames were read in after
            epoch = job.epoch();
            composed = worker.compose(job, said, laps);
            if (composed != null && !job.key().lod()) {
                for (Shape shape : job.description().shapes()) {
                    String k = shapeKey(shape.texture(), shape.colours());
                    if (shape.game() && !shapes.containsKey(k)) {
                        TilingFrames frames;
                        try {
                            frames = worker.tiling(shape.texture(), shape.colours(), job.generation());
                        } catch (ResourceUnavailable | ComposeFiles.Swapping e) {
                            frames = null;
                        }
                        shapes.put(k, frames);
                    }
                }
            }
            if (composed != null) {
                solid = image(composed.solid(), composed.width(), composed.height());
                if (composed.over() != null) {
                    glass = image(composed.over(), composed.width(), composed.height());
                }
                laps.lap(Meter.Seg.IMAGE);
            }
        }

        @Override
        void close() {
            closeImage(solid);
            closeImage(glass);
            solid = null;
            glass = null;
        }

        int images() {
            return (solid == null ? 0 : 1) + (glass == null ? 0 : 1);
        }
    }

    /** Whether what a task was asked of still holds: nothing it is of was forgotten since it was handed. */
    private boolean current(Handed h) {
        return !h.cancel && h.generation == generation
                && h.lookGeneration == lookGenerations.getOrDefault(h.look, 0L)
                && (h.region == null || h.regionGeneration == regionGenerations.getOrDefault(h.region, 0L));
    }

    private void hand(Handed task) {
        hand(task, true);
    }

    /**
     * {@code turn}: in line, a file read for it is this frame's turn; reading ahead of drawing ({@link #want}) is
     * not, as it was not while it was read in the tick.
     */
    private void hand(Handed task, boolean turn) {
        handed.add(task);
        long opened = ComposeFiles.opened();
        service.hand(task);
        if (ComposeService.INLINE) {
            // done already: taken now, as the thread's would be at the next frame
            if (turn && ComposeFiles.opened() != opened) {
                turnTaken = frames;
            }
            receive();
        }
    }

    /** Takes what composing handed back: kept where what it was asked of still holds, dropped otherwise. */
    private void receive() {
        for (ComposeService.Task t; (t = service.take()) != null; ) {
            Handed h = (Handed) t;
            handed.remove(h);
            boolean used = took(h, true);
            if (h instanceof DescribeTask d && d.follow != null) {
                if (used) {
                    // composed after it was read: taken as a texture composed on its own would be
                    checkPlace(d.follow.job.key(), d.models);
                    took(d.follow, false);
                } else {
                    d.follow.close();
                }
            }
        }
    }

    /**
     * Takes one task handed back; whether what it came to was used. {@code timed}: its time is metered (a task done
     * inside another is metered with it).
     */
    private boolean took(Handed h, boolean timed) {
        ComposeService.Outcome o = h.outcome;
        boolean settled = o == ComposeService.Outcome.DONE || o == ComposeService.Outcome.FAILED;
        boolean sound = !settled || ComposeFiles.epoch().sound(h.epoch);
        if (!sound) {
            // worked out of packs swapped since: as if swapped while it was
            o = ComposeService.Outcome.SWAPPED;
        }
        boolean used = current(h) && o != ComposeService.Outcome.STOPPED && o != ComposeService.Outcome.SWAPPED;
        // in line it was all done on the render thread, and is metered there
        Meter meter = ComposeService.INLINE ? Meter.RENDER : Meter.ELSEWHERE;
        boolean composedOne = o == ComposeService.Outcome.DONE && (h instanceof ComposeTask
                || h instanceof DescribeTask d && d.follow != null
                && d.follow.outcome == ComposeService.Outcome.DONE);
        if (timed && used && composedOne) {
            if (!(ComposeService.INLINE && h instanceof ComposeTask c && c.composed != null)) {
                meter.composedElsewhere(h.parts, h.timed, h.nanos);
            }
            // in line, a texture composed is counted once, with its making the game's (uploadOne)
        } else if (timed && (!used || o == ComposeService.Outcome.UNAVAILABLE
                || o == ComposeService.Outcome.MEMORY)) {
            // worked or read for nothing: tried again later
            meter.add(Meter.Seg.DROPPED, h.nanos);
        } else if (timed && used) {
            long read = h.nanos;
            if (h instanceof DescribeTask d && d.follow != null) {
                // read, and then composed for nothing: each is counted as what it was
                read -= d.follow.nanos;
                meter.add(Meter.Seg.DROPPED, d.follow.nanos);
            }
            // in line it was read in this frame, and its time is the frame's
            meter.add(ComposeService.INLINE ? Meter.Seg.READ_IN_LINE : Meter.Seg.READ, read);
        }
        if (o == ComposeService.Outcome.SWAPPED && current(h)) {
            // what it read may be of packs since swapped: read again before anything is composed of it
            data.remove(h.finish);
            if (!(h instanceof ComposeTask)) {
                heads.remove(h.finish);
                regionOf.remove(h.finish);
            }
        }
        if (!used) {
            // of what was forgotten or swapped since: nothing of it is kept, and what is still wanted is asked
            // for again as it is drawn
            h.close();
            return false;
        }
        long now = Util.getMillis();
        switch (o) {
            case UNAVAILABLE, MEMORY -> {
                // says nothing of the finish: tried again later, nothing kept
                h.close();
                if (h instanceof ComposeTask c) {
                    composingPutOff.failed(c.job.key(), now);
                } else if (o == ComposeService.Outcome.MEMORY) {
                    // a want of memory is no try at its files: never given up on
                    readsShort.failed(h.finish, now);
                } else if (readsPutOff.failed(h.finish, now) < 0) {
                    // three tries, and the resources would not give its files: not drawn until they change
                    report(h.finish, "the game's resources would not give its files: " + h.cause);
                    data.put(h.finish, Optional.empty());
                }
                if (h.outcome == ComposeService.Outcome.MEMORY && reported.add(h.finish + " (memory)")) {
                    TaczSpray.LOG.warn("{} is drawn with the gun's own texture for now: not memory enough to "
                            + "compose it ({}); it is tried again later", h.finish, String.valueOf(h.cause));
                }
            }
            case FAILED -> failed(h, now);
            default -> done(h, now);
        }
        return o == ComposeService.Outcome.DONE;
    }

    /** A task failed on what it was given: what it was of is not drawn until it is forgotten. */
    private void failed(Handed h, long now) {
        h.close();
        sayWhatWasSaid(h.said);
        if (h instanceof ComposeTask c) {
            Composer.Key key = c.job.key();
            report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(h.cause));
            composingPutOff.done(key);
            made.put(key, NOTHING);
            budget.add(key, NOTHING.bytes(), now);
            evict(now);
        } else {
            report(h.finish, String.valueOf(h.cause));
            readsPutOff.done(h.finish);
            data.put(h.finish, Optional.empty());
        }
    }

    private void done(Handed h, long now) {
        sayWhatWasSaid(h.said);
        if (h instanceof HeadTask r) {
            readsPutOff.done(r.finish);
            readsShort.done(r.finish);
            heads.put(r.finish, r.head);
            r.head.ifPresent(head -> regionOf.put(r.finish, head.region()));
        } else if (h instanceof DescribeTask r) {
            readsPutOff.done(r.finish);
            readsShort.done(r.finish);
            data.put(r.finish, r.described.map(d -> new Read(d.description(), r.models, d.lands(), d.epoch())));
        } else if (h instanceof ComposeTask c) {
            Composer.Key key = c.job.key();
            composingPutOff.done(key);
            if (c.composed == null) {
                made.put(key, NOTHING);
                budget.add(key, NOTHING.bytes(), now);
                evict(now);
            } else if (made.containsKey(key)) {
                // made meanwhile from another: the first one stays
                dropped(c);
                c.close();
            } else {
                toUpload.add(c);
            }
        }
    }

    /** Hands over the finishes and textures asked for, in the order first asked, as far as there is room. */
    private void dispatch(long now) {
        if (service.stopped()) {
            if (!saidStopped) {
                saidStopped = true;
                TaczSpray.LOG.warn("Painted guns are drawn with their own textures from now on: composing stopped");
            }
            return;
        }
        for (Iterator<Map.Entry<String, ReadAsk>> it = toRead.entrySet().iterator();
             it.hasNext() && handed.size() < HANDED; ) {
            Map.Entry<String, ReadAsk> e = it.next();
            String finish = e.getKey();
            ReadAsk a = e.getValue();
            if (data.containsKey(finish) || now - a.at > ASKED_MS) {
                it.remove();
                continue;
            }
            if (reading(finish) || readsPutOff.waiting(finish, now) || readsShort.waiting(finish, now)) {
                continue;
            }
            Optional<Composer.Head> head = heads.get(finish);
            if (head == null) {
                Composer.Source source = source(finish, a.look);
                if (source == null) {
                    it.remove();
                    data.put(finish, Optional.empty());
                } else {
                    // kept asked for: the rest is handed over as soon as the head is back, not when next drawn; in
                    // line it is back already, and its description is read straight after
                    hand(new HeadTask(source, this), false);
                    head = ComposeService.INLINE ? heads.get(finish) : null;
                }
                if (head == null) {
                    continue;
                }
            }
            if (head.isEmpty()) {
                it.remove();
                data.put(finish, Optional.empty());
                continue;
            }
            RegionSource.Result result = ClientRegions.get(head.get().region(), a.priority);
            if (result instanceof RegionSource.Failed failed) {
                it.remove();
                report(finish, failed.cause().toString());
                data.put(finish, Optional.empty());
            } else if (result instanceof RegionSource.Ready ready) {
                it.remove();
                // a texture of it asked for is composed straight after, where there is room for it
                Composer.Key then = ComposeService.INLINE ? null : composable(finish, now);
                long allowance = 0;
                if (then != null) {
                    long held = heapHeld();
                    allowance = held == 0 ? Long.MAX_VALUE / HEAP_PER_PIXEL : Math.max(0, heapRoom(now) - held);
                    asked.remove(then);
                }
                hand(new DescribeTask(head.get(), ready.models(), this, then, allowance), false);
            }
        }
        // in line, one texture a frame at most, as the thread's are made textures of the game's
        int composedNow = 0;
        for (Iterator<Asked> it = asked.values().iterator(); it.hasNext(); ) {
            if (handed.size() >= HANDED || ahead() >= AHEAD || aheadBytes() >= AHEAD_BYTES
                    || (ComposeService.INLINE && composedNow > 0)) {
                break;
            }
            Asked a = it.next();
            Composer.Key key = a.key;
            if (now - a.at > ASKED_MS || made.containsKey(key) || composing(key)) {
                it.remove();
                continue;
            }
            Optional<Read> read = data.get(key.finish());
            if (read == null) {
                // its finish is being read: composed once it is, while it is still asked for
                continue;
            }
            if (read.isEmpty() || !read.get().lands()) {
                it.remove();
                continue;
            }
            if (composingPutOff.waiting(key, now) || !budget.roomFor(now, a.ceiling)) {
                continue;
            }
            if (read.get().epoch() != ComposeFiles.epoch().now()) {
                // read from packs since swapped: read again before anything is composed of it
                data.remove(key.finish());
                it.remove();
                continue;
            }
            RegionSource.Models models = read.get().models();
            long pixels = Composer.pixels(key, read.get().description(), models);
            long held = heapHeld();
            if (held > 0 && held + pixels * HEAP_PER_PIXEL > heapRoom(now)) {
                // the heap has no room for it beside what is being composed: it waits; alone, it is always composed
                break;
            }
            it.remove();
            checkPlace(key, models);
            hand(new ComposeTask(new Composer.Job(key, Double.longBitsToDouble(key.wear()), read.get().description(),
                    models, generation, read.get().epoch()), regionOf.get(key.finish()), pixels, this));
            composedNow++;
        }
    }

    /**
     * A texture asked for of a finish about to be read, that may be composed straight after it: not made nor being
     * made, not put off, with room for it among the textures kept and those composed ahead. Null for none.
     */
    @Nullable
    private Composer.Key composable(String finish, long now) {
        if (ahead() >= AHEAD || aheadBytes() >= AHEAD_BYTES) {
            return null;
        }
        for (Asked a : asked.values()) {
            Composer.Key key = a.key;
            if (key.finish().equals(finish) && now - a.at <= ASKED_MS && !made.containsKey(key) && !composing(key)
                    && !composingPutOff.waiting(key, now) && budget.roomFor(now, a.ceiling)) {
                return key;
            }
        }
        return null;
    }

    /** Whether a finish is being read. */
    private boolean reading(String finish) {
        for (Handed h : handed) {
            if (!(h instanceof ComposeTask) && h.finish.equals(finish)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a texture is being composed, or composed and waiting to be made a texture of the game's. */
    private boolean composing(Composer.Key key) {
        for (Handed h : handed) {
            if (h instanceof ComposeTask c && c.job.key().equals(key)
                    || h instanceof DescribeTask d && key.equals(d.then)) {
                return true;
            }
        }
        for (ComposeTask c : toUpload) {
            if (c.job.key().equals(key)) {
                return true;
            }
        }
        return bands != null && bands.task.job.key().equals(key);
    }

    /** How many textures are being composed or wait to be made textures of the game's. */
    private int ahead() {
        int n = toUpload.size() + (bands == null ? 0 : 1);
        for (Handed h : handed) {
            if (h instanceof ComposeTask || h instanceof DescribeTask d && d.then != null) {
                n++;
            }
        }
        return n;
    }

    private long aheadBytes() {
        long n = bands == null ? 0 : bands.task.bytes;
        for (ComposeTask c : toUpload) {
            n += c.bytes;
        }
        for (Handed h : handed) {
            if (h instanceof ComposeTask c) {
                n += c.bytes;
            }
        }
        return n;
    }

    /** The heap held for the textures being composed. */
    private long heapHeld() {
        long n = 0;
        for (Handed h : handed) {
            if (h instanceof ComposeTask c) {
                n += c.heap;
            } else if (h instanceof DescribeTask d && d.then != null) {
                n += d.allowance;
            }
        }
        // composed and not yet made the game's: their arrays are still on the heap
        for (ComposeTask c : toUpload) {
            n += c.heap;
        }
        if (bands != null) {
            n += bands.task.heap;
        }
        return n;
    }

    /** The heap's room ({@link HeapWatch#room}), looked at once a second at most. */
    private long heapRoom(long now) {
        if (now - heapSeenAt >= 1000) {
            heapRoom = heap.room();
            heapSeenAt = now;
        }
        return heapRoom;
    }

    /**
     * Makes the first texture composed a texture of the game's, unless what it was asked of was forgotten: whole when
     * it is smaller than {@link #BAND_FROM} pixels, otherwise a band of rows a frame ({@link Bands}).
     */
    private void uploadOne(long now) {
        if (bands != null) {
            uploadUnit(now);
            return;
        }
        ComposeTask t = toUpload.poll();
        if (t == null) {
            return;
        }
        Composer.Key key = t.job.key();
        if (!ComposeFiles.epoch().sound(t.epoch)) {
            // of packs swapped since it was received: read and composed again (unless read again already)
            if (current(t)) {
                data.remove(key.finish());
            }
            dropped(t);
            t.close();
            return;
        }
        if (!current(t) || made.containsKey(key)) {
            dropped(t);
            t.close();
            return;
        }
        Composer.Composed c = t.composed;
        if (!ComposeService.INLINE) {
            // a unit a frame; in line, a texture is made whole where it is first drawn
            bands = new Bands(t);
            // its bytes held among the textures kept while it is made
            budget.add(key, t.bytes, now);
            uploadUnit(now);
            return;
        }
        NativeImage solid = t.solid;
        NativeImage glass = t.glass;
        // the images are the textures' from here, given back with them
        t.solid = null;
        t.glass = null;
        long started = Meter.RENDER.begin();
        lapAt = started;
        if (c.looseTiles() != null) {
            looseTiles.put(key.finish(), c.looseTiles());
        }
        Made found;
        shapeFrames = t.shapes;
        try {
            found = register(c, solid, glass);
        } catch (RuntimeException e) {
            // whatever making it a texture of the game's does: it costs that one finish and no more
            report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
            found = NOTHING;
        } finally {
            shapeFrames = Map.of();
        }
        Meter.RENDER.composed(started, t.parts, t.timed, t.nanos);
        made.put(key, found);
        budget.add(key, found.bytes(), now);
        evict(now);
    }

    /**
     * A texture composed and not made the game's after all: its composing is counted as worked for nothing too,
     * where it was counted.
     */
    private static void dropped(ComposeTask t) {
        (ComposeService.INLINE ? Meter.RENDER : Meter.ELSEWHERE).add(Meter.Seg.DROPPED, t.nanos);
    }

    /**
     * A composed texture being made the game's a unit a frame ({@link #uploadOne}): its solid texture, then its glass,
     * each uploaded whole or, from {@link #BAND_FROM} pixels, a band of rows a frame; then the finish's shapes, the
     * first time any of its textures is made. It is registered, drawn and kept only once every unit is done, in the
     * frame of the last; until then the gun is drawn with its own texture, as while it is composed.
     */
    private static final class Bands {
        final ComposeTask task;
        final boolean large;
        @Nullable
        NativeImage solidImage;
        @Nullable
        NativeImage glassImage;
        @Nullable
        DynamicTexture solid;
        @Nullable
        DynamicTexture glass;
        /** 0 the solid texture, 1 its glass, 2 the shapes, 3 all done. */
        int stage;
        /** The next row to upload of a large one. */
        int row;
        /** How many units it took so far, a frame each. */
        int units;

        Bands(ComposeTask task) {
            this.task = task;
            Composer.Composed c = task.composed;
            this.large = (long) c.width() * c.height() >= BAND_FROM;
            // the images are this one's from here
            this.solidImage = task.solid;
            this.glassImage = c.over() == null ? null : task.glass;
            if (c.over() == null) {
                closeImage(task.glass);
            }
            task.solid = null;
            task.glass = null;
        }

        /** Gives back what was made of it, never registered: textures, images and numbers. */
        void close() {
            if (solid != null) {
                solid.close();
            }
            if (glass != null) {
                glass.close();
            }
            closeImage(solidImage);
            closeImage(glassImage);
            solidImage = null;
            glassImage = null;
        }

        int images() {
            return (solid != null || solidImage != null ? 1 : 0) + (glass != null || glassImage != null ? 1 : 0);
        }
    }

    /**
     * One unit of the texture being made the game's ({@link Bands}); once the last is done, the texture is the game's
     * and kept. When what it was asked of was forgotten meanwhile, what was made of it is given back instead.
     */
    private void uploadUnit(long now) {
        Bands b = bands;
        ComposeTask t = b.task;
        Composer.Key key = t.job.key();
        if (!current(t) || made.containsKey(key) || !ComposeFiles.epoch().sound(t.epoch)) {
            if (current(t) && !ComposeFiles.epoch().sound(t.epoch)) {
                data.remove(key.finish());
            }
            abandon(b);
            return;
        }
        budget.used(key, now);
        b.units++;
        Composer.Composed c = t.composed;
        long started = Meter.RENDER.begin();
        lapAt = started;
        try {
            boolean did = false;
            while (!did && b.stage < 3) {
                switch (b.stage) {
                    case 0 -> {
                        did = true;
                        if (b.solid == null) {
                            NativeImage image = b.solidImage;
                            b.solidImage = null;
                            boolean large = b.large;
                            FinishTexture.Material material = c.job().description().material();
                            b.solid = texture(image, () -> large
                                    ? FinishTexture.inBands(image, key.original(), c.showing(), material)
                                    : new FinishTexture(image, key.original(), c.showing(), material));
                            if (!large) {
                                b.stage = 1;
                            }
                            break;
                        }
                        if (uploadBand(b, b.solid)) {
                            b.stage = 1;
                        }
                    }
                    case 1 -> {
                        if (b.glass == null && b.glassImage == null) {
                            b.stage = 2;
                            break;
                        }
                        did = true;
                        if (b.glass == null) {
                            NativeImage image = b.glassImage;
                            b.glassImage = null;
                            boolean large = b.large;
                            b.glass = texture(image, () -> large ? FinishTexture.Glass.inBands(image)
                                    : new FinishTexture.Glass(image));
                            if (!large) {
                                b.stage = 2;
                            }
                            break;
                        }
                        if (uploadBand(b, b.glass)) {
                            b.stage = 2;
                        }
                    }
                    default -> {
                        Composer.Description d = c.job().description();
                        b.stage = 3;
                        if (shapesLeft(key, d)) {
                            did = true;
                            shapeFrames = t.shapes;
                            try {
                                shapes(key.finish(), key.look(), d.shapes());
                            } finally {
                                shapeFrames = Map.of();
                            }
                        }
                    }
                }
            }
            // what is left with nothing to do is skipped: registered in the frame of the last unit
            if (b.stage == 1 && b.glass == null && b.glassImage == null) {
                b.stage = 2;
            }
            if (b.stage == 2 && !shapesLeft(key, c.job().description())) {
                b.stage = 3;
            }
            lap(Meter.Seg.UPLOAD);
        } catch (RuntimeException e) {
            bands = null;
            b.close();
            bandsFailed(key, e, now);
            Meter.RENDER.composed(started);
            return;
        }
        if (b.stage < 3) {
            Meter.RENDER.add(Meter.Seg.UNIT, System.nanoTime() - started);
            return;
        }
        {
            bands = null;
            if (c.looseTiles() != null) {
                looseTiles.put(key.finish(), c.looseTiles());
            }
            Made found;
            shapeFrames = t.shapes;
            try {
                found = registerMade(c, b.solid, b.glass);
                if (found.moving() != null) {
                    // just painted as composed: painted again on the next turn of its clock, not in this frame
                    found.moving().repainting.paintedAt(now);
                }
            } catch (RuntimeException e) {
                report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
                found = NOTHING;
            } finally {
                shapeFrames = Map.of();
            }
            made.put(key, found);
            if (!key.lod()) {
                units.put(key.finish(), b.units);
            }
            budget.add(key, found.bytes(), now);
            evict(now);
        }
        Meter.RENDER.composed(started);
    }

    /** Whether a texture being made the game's has its finish's shapes still to make. */
    private boolean shapesLeft(Composer.Key key, Composer.Description d) {
        return !key.lod() && !d.shapes().isEmpty() && !shapes.containsKey(key.finish());
    }

    /** Gives back a texture being made the game's, and the bytes held for it, unless it was made meanwhile. */
    private void abandon(Bands b) {
        bands = null;
        dropped(b.task);
        b.close();
        Composer.Key key = b.task.job.key();
        if (!made.containsKey(key)) {
            budget.remove(key);
        }
    }

    /** One band of a large texture being uploaded; whether it was the last. */
    private static boolean uploadBand(Bands b, DynamicTexture on) {
        NativeImage image = on.getPixels();
        int width = image.getWidth();
        int height = image.getHeight();
        int rows = Math.max(1, Math.min(height - b.row, BAND_PIXELS / width));
        FinishTexture.uploadRows(on, b.row, rows);
        b.row += rows;
        if (b.row < height) {
            return false;
        }
        b.row = 0;
        return true;
    }

    /** Making or uploading a large texture failed: it costs that one finish and no more, as a whole one would. */
    private void bandsFailed(Composer.Key key, RuntimeException e, long now) {
        report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
        made.put(key, NOTHING);
        budget.add(key, NOTHING.bytes(), now);
        evict(now);
    }

    /**
     * Registers the textures of a texture uploaded in bands ({@link #register} for one made whole); on failure they
     * are given back.
     */
    private Made registerMade(Composer.Composed c, DynamicTexture texture, @Nullable DynamicTexture glassTexture) {
        int number = next++;
        ResourceLocation id = TaczSpray.id("finish/" + number);
        ResourceLocation glassId = TaczSpray.id("finish/" + number + "_glass");
        try {
            Minecraft.getInstance().getTextureManager().register(id, texture);
            GunTextures.Glass glass = null;
            if (glassTexture != null) {
                if (FAIL_GLASS) {
                    glassFailed++;
                    throw new IllegalStateException("development: registering the glass fails "
                            + "(taczspray.dev.failGlassRegister)");
                }
                Minecraft.getInstance().getTextureManager().register(glassId, glassTexture);
                glass = new GunTextures.Glass(glassId, new GlassMap(c.over(), c.width() / c.times(), c.times()));
            }
            return registered(c, id, texture, glass, glassTexture);
        } catch (RuntimeException e) {
            unregister(id, texture);
            if (glassTexture != null) {
                unregister(glassId, glassTexture);
            }
            throw e;
        }
    }

    /** The game shuts down: nothing more is composed, and what was composed and not made a texture goes. */
    public void shutDown() {
        service.stop();
        if (bands != null) {
            bands.close();
            bands = null;
        }
        for (ComposeTask t; (t = toUpload.poll()) != null; ) {
            t.close();
        }
        for (ComposeService.Task t; (t = service.take()) != null; ) {
            t.close();
        }
    }

    private static void closeImage(@Nullable NativeImage image) {
        if (image != null) {
            image.close();
            NativeImages.closed();
        }
    }

    /**
     * Development: whether TaCZ draws the gun from where the region's files name its texture (so that a texture
     * could be composed before the gun is drawn, from the region alone). Counted always; said once for each place
     * it does not with {@link #SAY_PLACES}.
     */
    private void checkPlace(Composer.Key key, RegionSource.Models models) {
        placesChecked++;
        String named = models.texture(key.lod());
        String drawn = key.original().toString();
        if (!drawn.equals(named)) {
            placesMissed++;
            if (SAY_PLACES && placesSaid.add(drawn + (key.lod() ? " lod" : ""))) {
                TaczSpray.LOG.info("Painted {}{}: TaCZ draws it with {}, its region's files name {}", key.finish(),
                        key.lod() ? " (lod)" : "", drawn, named == null ? "none" : named);
            }
        }
    }

    /**
     * Development: how many textures were composed since the game started, and of them how many TaCZ draws from
     * elsewhere than the region's files name ({long checked, long differ}).
     */
    public long[] places() {
        return new long[]{placesChecked, placesMissed};
    }

    /**
     * Development: what does not add up between the images made for textures and those this keeps, or between the
     * textures registered and those it keeps; null when nothing. Every image open is one of a texture kept (its solid
     * or its glass) or one let go of and not yet given back; every texture of {@code finish/<n>} registered is one
     * kept or let go of. Render thread.
     */
    @Nullable
    public String leaks() {
        Set<ResourceLocation> kept = new HashSet<>();
        for (Made m : made.values()) {
            if (m.drawn() != null && !COMPOSE_STUB) {
                kept.add(m.drawn().texture());
                if (m.drawn().glass() != null) {
                    kept.add(m.drawn().glass().texture());
                }
            }
        }
        long going = LaterReleases.waiting(id -> id.getNamespace().equals(TaczSpray.MOD_ID)
                && id.getPath().startsWith("finish/"));
        long open = NativeImages.live();
        // composed and not yet textures; and those being composed, which may hold up to two each by now
        long held = 0;
        for (ComposeTask t : toUpload) {
            held += t.images();
        }
        if (bands != null) {
            held += bands.images();
        }
        long composing = 2L * (ahead() - toUpload.size() - (bands == null ? 0 : 1));
        StringBuilder out = new StringBuilder();
        long accounted = kept.size() + going + held;
        if (open < accounted || open > accounted + composing) {
            out.append(open).append(" images open, ").append(kept.size()).append(" kept, ").append(going)
                    .append(" let go of, ").append(held).append(" composed, up to ").append(composing)
                    .append(" being composed; ");
        }
        var textures = Minecraft.getInstance().getTextureManager();
        int stray = 0;
        for (int n = 0; n < next; n++) {
            for (ResourceLocation id : new ResourceLocation[]{TaczSpray.id("finish/" + n),
                    TaczSpray.id("finish/" + n + "_glass")}) {
                if (!kept.contains(id) && !LaterReleases.waiting(id) && textures.getTexture(id, null) != null) {
                    stray++;
                }
            }
        }
        if (stray > 0) {
            out.append(stray).append(" textures registered and neither kept nor let go of; ");
        }
        return out.isEmpty() ? null : out.toString();
    }

    /**
     * Development: what is on its way to being a texture, each as "stage finish": {@code ask} asked for and not handed
     * over, {@code read} its finish being read, {@code queued} handed over to be composed and not begun, {@code
     * compose} being composed, {@code composed} done and not taken back, {@code wait} composed, {@code upload-due} a
     * texture of the game's with no row uploaded yet, {@code upload} with some, {@code glass-due} and {@code glass}
     * the same of its glass once the rest is whole, {@code shapes-due} with only its shapes left to make.
     */
    public List<String> underWay() {
        List<String> out = new ArrayList<>();
        if (bands != null) {
            String at = bands.stage == 0 ? bands.row > 0 ? "upload " : "upload-due "
                    : bands.stage == 1 ? bands.row > 0 ? "glass " : "glass-due " : "shapes-due ";
            out.add(at + named(bands.task.job.key()));
        }
        for (ComposeTask t : toUpload) {
            out.add("wait " + named(t.job.key()));
        }
        for (Handed h : handed) {
            Composer.Key key = h instanceof ComposeTask c ? c.job.key() : h instanceof DescribeTask d ? d.then : null;
            int at = h.progress;
            boolean reading = key == null || h instanceof DescribeTask d && at == 1 && d.described == null;
            String said = h.cancel ? "given-up " : reading ? at == 0 ? "read-due " : at == 1 ? "read " : "read-done "
                    : at == 0 ? "queued " : at == 1 ? "compose " : "composed ";
            out.add(said + (key == null ? h.finish : named(key)));
        }
        for (String finish : toRead.keySet()) {
            out.add("ask " + finish);
        }
        for (Composer.Key key : asked.keySet()) {
            out.add("ask " + key.finish());
        }
        return out;
    }

    /**
     * Development: how many units, a frame each, the full-detail texture of this finish was last made in; 1 in line,
     * 0 when it was not made.
     */
    public int units(String finish) {
        return ComposeService.INLINE ? 1 : units.getOrDefault(finish, 0);
    }

    /** Development checks: from now on every file read for composing takes this long at least. */
    public void holdReads(int ms) {
        ComposeFiles.heldMs = ms;
    }

    /** Development: every texture let go of was given back. */
    public boolean settled() {
        return LaterReleases.waiting(id -> id.getNamespace().equals(TaczSpray.MOD_ID)) == 0;
    }

    /** Development: the region a finish read so far paints; null when it is not known. */
    @Nullable
    public String regionOf(String finish) {
        return regionOf.get(finish);
    }

    /** Development: whether composing is done on the render thread ({@link ComposeService#INLINE}). */
    public boolean composesInLine() {
        return ComposeService.INLINE;
    }

    /** Development: whether {@link #snapshot} looks at what the graphics card holds ({@link #READ_BACK}). */
    public boolean readsBack() {
        return READ_BACK;
    }

    private static String named(Composer.Key key) {
        return key.finish() + (key.lod() ? " far" : " near");
    }

    /** Development: how many times {@link #FAIL_GLASS} made registering a glass texture fail. */
    public int glassFailed() {
        return glassFailed;
    }

    /** Logs what composing said, once each. */
    private void sayWhatWasSaid(Composer.Warnings said) {
        for (Composer.Warnings.Said s : said.take()) {
            if (s.shape()) {
                reportShape(s.finish(), s.what(), s.why());
            } else {
                report(s.what(), s.why());
            }
        }
    }

    /**
     * Makes the composed pixels textures of the game's: the gun's, and one of its glass alone when part of it is
     * glass. A moving finish keeps what it needs to repaint them.
     */
    private Made register(Composer.Composed c, NativeImage solidImage, @Nullable NativeImage glassImage) {
        Composer.Key key = c.job().key();
        Composer.Description d = c.job().description();
        int width = c.width();
        int height = c.height();
        int[] over = c.over();
        int number = next++;
        ResourceLocation id = TaczSpray.id("finish/" + number);
        ResourceLocation glassId = TaczSpray.id("finish/" + number + "_glass");
        // the image goes to the graphics card as the texture is made
        DynamicTexture texture;
        try {
            texture = texture(solidImage, () -> new FinishTexture(solidImage, key.original(), c.showing(),
                    d.material()));
        } catch (RuntimeException e) {
            closeImage(glassImage);
            throw e;
        }
        DynamicTexture glassTexture = null;
        boolean glassTaken = false;
        try {
            Minecraft.getInstance().getTextureManager().register(id, texture);
            lap(Meter.Seg.UPLOAD);
            GunTextures.Glass glass = null;
            if (over != null) {
                // the texture closes its image, made or not
                glassTaken = true;
                glassTexture = texture(glassImage, () -> new FinishTexture.Glass(glassImage));
                if (FAIL_GLASS) {
                    glassFailed++;
                    throw new IllegalStateException("development: registering the glass fails "
                            + "(taczspray.dev.failGlassRegister)");
                }
                Minecraft.getInstance().getTextureManager().register(glassId, glassTexture);
                lap(Meter.Seg.UPLOAD);
                glass = new GunTextures.Glass(glassId, new GlassMap(over, width / c.times(), c.times()));
            }
            return registered(c, id, texture, glass, glassTexture);
        } catch (RuntimeException e) {
            // nothing of it was handed out or drawn yet: what was made of it is given back now
            unregister(id, texture);
            if (glassTexture != null) {
                unregister(glassId, glassTexture);
            } else if (!glassTaken) {
                closeImage(glassImage);
            }
            throw e;
        }
    }

    /**
     * A texture made of an image made for it; when the texture cannot be made the image is closed, and the texture
     * number it took (making it uploads the image) is given back.
     */
    private static DynamicTexture texture(NativeImage image, Supplier<DynamicTexture> make) {
        FinishTexture.noteNumbers();
        try {
            return make.get();
        } catch (RuntimeException e) {
            image.close();
            NativeImages.closed();
            int number = FinishTexture.notedNumber();
            if (number != -1) {
                TextureUtil.releaseTextureId(number);
            }
            throw e;
        } finally {
            FinishTexture.stopNoting();
        }
    }

    /** Gives back at once a texture never drawn, registered or not; its image closes with it. */
    private static void unregister(ResourceLocation id, DynamicTexture texture) {
        Minecraft.getInstance().getTextureManager().release(id);
        // closing twice closes once: a texture released above is closed already
        texture.close();
    }

    /** {@link #register}: the rest, once its textures are the game's. */
    private Made registered(Composer.Composed c, ResourceLocation id, DynamicTexture texture,
                            @Nullable GunTextures.Glass glass, @Nullable DynamicTexture glassTexture) {
        Composer.Key key = c.job().key();
        Composer.Description d = c.job().description();
        int width = c.width();
        int height = c.height();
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
        TilingFrames.Placed[] tiles = key.lod() ? null : c.placed();
        boolean tilesMove = tiles != null && TilingFrames.moves(tiles);
        Moving moving = d.anim().isEmpty() && !reactions.lights() && !tilesMove ? null : new Moving(c.prepared(),
                d.tile(), d.tileSize(), d.anim(), texture, glassTexture, c.see(), c.argb(), width, reactions, tiles,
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
            found = Optional.ofNullable(GunShapes.of(of, this::shapeTexture, shape -> {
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

    /**
     * The frames of a texture of the game's a shape takes, as composing read them with the texture being made
     * ({@link ComposeTask#shapes}); null when it does not read, or could not be read just now (the shape is then
     * drawn without it until its finish is composed again).
     */
    @Nullable
    private TilingFrames shapeTexture(String texture, @Nullable int[] colours) {
        return shapeFrames.get(ComposeTask.shapeKey(texture, colours));
    }

    /** The game's image of composed pixels, made for a texture ({@link NativeImages}). */
    private static NativeImage image(int[] argb, int width, int height) {
        NativeImage image;
        try {
            image = new NativeImage(width, height, false);
        } catch (IllegalStateException e) {
            throw new ComposeService.NoRoom(e);
        }
        NativeImages.opened();
        try {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    image.setPixelRGBA(x, y, abgr(argb[y * width + x]));
                }
            }
        } catch (IllegalStateException e) {
            // not made after all (the memory off the heap was not there): closed, not kept
            image.close();
            NativeImages.closed();
            throw new ComposeService.NoRoom(e);
        } catch (RuntimeException e) {
            image.close();
            NativeImages.closed();
            throw e;
        }
        return image;
    }

    /** About how much a composed texture takes ({@link Composer#bytes}). */
    private static long bytes(int width, int height, boolean glass, boolean moving) {
        return Composer.bytes(width, height, glass, moving, Shaders.inUse());
    }

    /** Gives a composed texture's textures back to the game, once this frame is drawn. */
    private static void release(Made made) {
        GunTextures.Drawn drawn = made.drawn();
        // a stub's texture is the gun's own, not this mod's to give back
        if (drawn == null || COMPOSE_STUB) {
            return;
        }
        LaterReleases.release(drawn.texture());
        if (drawn.glass() != null) {
            LaterReleases.release(drawn.glass().texture());
        }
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
        long now = Util.getMillis();
        evict(now);
        readsPutOff.tidy(now);
        readsShort.tidy(now);
        composingPutOff.tidy(now);
    }

    private void evict(long now) {
        for (Composer.Key key : budget.overflow(now)) {
            Made gone = made.remove(key);
            if (gone != null) {
                release(gone);
            }
        }
    }

    /**
     * A finish read, with its region; read elsewhere and kept, the first time it is asked for: which region it paints
     * first (so that a finish whose region is being worked out reads no more than that until it is ready), then, once
     * the region is, the rest ({@link #dispatch}).
     *
     * @throws RegionPending while it is being read, or the region it paints is being worked out (nothing is kept)
     */
    private Optional<Read> data(String finish, String look) {
        Optional<Read> known = data.get(finish);
        if (known != null) {
            return known;
        }
        String region = regionOf.get(finish);
        if (region != null && ClientRegions.get(region, asking) instanceof RegionSource.Pending) {
            throw RegionPending.NOW;
        }
        Optional<Composer.Head> head = heads.get(finish);
        if (head != null && head.isEmpty()) {
            data.put(finish, Optional.empty());
            return Optional.empty();
        }
        if (head != null && ClientRegions.get(head.get().region(), asking) instanceof RegionSource.Failed failed) {
            report(finish, failed.cause().toString());
            data.put(finish, Optional.empty());
            return Optional.empty();
        }
        long now = Util.getMillis();
        ReadAsk a = toRead.get(finish);
        if (a == null) {
            toRead.put(finish, new ReadAsk(look, asking, now));
            newlyAsked = true;
        } else {
            a.at = now;
            if (asking.ordinal() > a.priority.ordinal()) {
                a.priority = asking;
            }
        }
        throw RegionPending.NOW;
    }

    /**
     * Where a finish is read from: a server owner's look (a painting open in the studio stands in for the server's
     * finish of that name, on its own gun only), one painted by hand that comes with the mod, or one of the mod's
     * patterns. Null, said why, when the look is not there.
     */
    @Nullable
    private Composer.Source source(String finish, String look) {
        long lookGeneration = lookGenerations.getOrDefault(look, 0L);
        if (CustomLook.isCustom(look)) {
            CustomLook c = Studio.look(finish);
            if (c == null) {
                c = ClientCatalog.custom(look);
            }
            if (c == null) {
                report(finish, "the server has not sent " + look);
                return null;
            }
            return new Composer.Source(finish, look, Composer.Kind.CUSTOM, c, generation, lookGeneration);
        }
        if (Paintings.shipped().has(look)) {
            Optional<CustomLook> c = Paintings.shipped().content(look);
            if (c.isEmpty()) {
                report(finish, "the mod's painted finish " + look + " did not read");
                return null;
            }
            return new Composer.Source(finish, look, Composer.Kind.SHIPPED, c.get(), generation, lookGeneration);
        }
        return new Composer.Source(finish, look, Composer.Kind.PATTERN, null, generation, lookGeneration);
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

    /**
     * How many frames a texture of the game's that a tile names has; -1 when it cannot be read.
     */
    public int framesOf(String texture) {
        return tileSize(texture).map(s -> s[0]).orElse(-1);
    }

    /**
     * How large a frame of a texture of the game's is as a shape takes it, {width, height}; null when it cannot be
     * read.
     */
    @Nullable
    public int[] frameSizeOf(String texture) {
        return tileSize(texture).map(s -> new int[]{s[1], s[2]}).orElse(null);
    }

    /**
     * {count, width, height} of a texture of the game's as a tile takes it, from its first bytes and {@code .mcmeta};
     * empty when it does not read. Kept until the resources change; one the resources would not give just now is not
     * kept, and is read again when next asked.
     */
    private Optional<int[]> tileSize(String texture) {
        Optional<int[]> found = tileSizes.get(texture);
        if (found != null) {
            return found;
        }
        ResourceLocation id = TilingTextures.resource(texture);
        int[][] size = new int[1][];
        try {
            ComposeFiles.Read read = id == null ? null : ComposeFiles.readAnimated(id, ComposeFiles.TILE_BYTES,
                    (head, animation) -> {
                        try {
                            size[0] = TilingTextures.sizeOf(TilingFrames.pngSize(head), animation);
                        } catch (java.io.IOException | RuntimeException e) {
                            throw new ComposeFiles.BadFile(String.valueOf(e.getMessage()));
                        }
                        return false;
                    });
            found = read == null ? Optional.empty() : Optional.of(size[0]);
        } catch (ResourceUnavailable | ComposeFiles.Swapping e) {
            return Optional.empty();
        } catch (RuntimeException e) {
            found = Optional.empty();
        }
        if (tileSizes.size() >= TilingTextures.KEPT) {
            tileSizes.clear();
        }
        tileSizes.put(texture, found);
        return found;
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
        // what is being read or composed of it is of the region's old models
        regionGenerations.merge(region, 1L, Long::sum);
        if (finishes.isEmpty()) {
            return;
        }
        drop((finish, look) -> finishes.contains(finish));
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
        // read again with the region's new models; what composing kept of the old ones (a picture carried to the far
        // model) is kept under them, and is not used for the new
        data.keySet().removeAll(finishes);
        heads.keySet().removeAll(finishes);
        regionOf.keySet().removeAll(finishes);
        looseTiles.keySet().removeAll(finishes);
        readsPutOff.removeIf(finishes::contains);
        readsShort.removeIf(finishes::contains);
        composingPutOff.removeIf(key -> finishes.contains(key.finish()));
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
        drop((finish, of) -> of.equals(look));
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
        // what composing kept of it is kept under the look's generation, and is not used again
        lookGenerations.merge(look, 1L, Long::sum);
        data.keySet().removeIf(finish -> finish.endsWith(suffix));
        heads.keySet().removeIf(finish -> finish.endsWith(suffix));
        regionOf.keySet().removeIf(finish -> finish.endsWith(suffix));
        looseTiles.keySet().removeIf(finish -> finish.endsWith(suffix));
        readsPutOff.removeIf(finish -> finish.endsWith(suffix));
        readsShort.removeIf(finish -> finish.endsWith(suffix));
        composingPutOff.removeIf(key -> key.look().equals(look));
        // what was said of it, of its low-detail model ("<finish> (lod)") and of its parts ("<finish> (flow.png)")
        reported.removeIf(finish -> finish.endsWith(suffix) || finish.contains(suffix + " ("));
    }

    /**
     * Drops what is being read or composed of these, and what was composed of them and not yet made a texture; they
     * are asked for again as they are drawn. A task under way stops at its next checkpoint, and is dropped when it
     * comes back ({@link #current}).
     */
    private void drop(java.util.function.BiPredicate<String, String> which) {
        for (Handed h : handed) {
            if (which.test(h.finish, h.look)) {
                h.cancel = true;
            }
        }
        toUpload.removeIf(t -> {
            if (!which.test(t.finish, t.look)) {
                return false;
            }
            t.close();
            return true;
        });
        if (bands != null && which.test(bands.task.finish, bands.task.look)) {
            abandon(bands);
        }
        toRead.entrySet().removeIf(e -> which.test(e.getKey(), e.getValue().look));
        asked.keySet().removeIf(k -> which.test(k.finish(), k.look()));
    }

    /** Drops every texture and all the data read, to be read and composed again: new resources, or new finishes. */
    public void forget() {
        stale = false;
        // what composing kept is kept under the generation, and is not used again; dropped now rather than at the
        // next composing, which may be long in coming
        generation++;
        drop((finish, look) -> true);
        service.forgotten(generation);
        readsPutOff.clear();
        readsShort.clear();
        composingPutOff.clear();
        made.values().forEach(FinishTextures::release);
        made.clear();
        budget.clear();
        layered.clear();
        shapes.values().forEach(ready -> ready.shapes().ifPresent(GunShapes::release));
        shapes.clear();
        GunExtras.forget();
        data.clear();
        heads.clear();
        // the regions are the region service's: kept across reloads, and looked for again by it
        regionOf.clear();
        reported.clear();
        placesSaid.clear();
        looseTiles.clear();
        tileSizes.clear();
    }
}
