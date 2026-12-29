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
import io.github.ryukadev.taczspray.client.ComposeQueue.Rank;
import io.github.ryukadev.taczspray.client.perf.Making;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.perf.PerfText;
import io.github.ryukadev.taczspray.client.perf.SwapLog;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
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
 * texture asked for. So are the textures of the guns the player carries, before they are drawn ({@link Carried}). At
 * the start of each frame ({@link #frame}) the finishes asked for are handed to be read, and the textures asked for to
 * be composed, those wanted most first ({@link ComposeQueue}), elsewhere ({@link ComposeService}); what came back is
 * taken, and at most one part of one texture is uploaded (the only part on the render thread), so that many guns
 * coming into view together do not all cost the same frame.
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
 * others those drawn last, so many bytes of the player's own guns, of those on others and of those on nobody, within
 * {@value #BUDGET_MB} MB together. A full-detail one is as large as the gun's texture drawn up (4 MB for a 1024 square,
 * as much again kept in memory). When the bytes are spent on guns all being drawn, a gun coming into view is drawn with its own texture until one of theirs goes. Textures let go of
 * are given back to the game between frames ({@link LaterReleases}). Anything missing or wrong (no data, a texture of
 * another size, a newer format) draws the gun's own texture and is logged once; what could not be read just now
 * (the resources were being reloaded) or composed for want of memory is tried again later ({@link Backoff}).
 * Render thread only, but for the composing itself.
 */
public final class FinishTextures implements GunTextures.Source, ResourceManagerReloadListener {
    /**
     * How much the textures not drawn of late may take and be kept anyway, so that a gun put away and taken out again
     * is not composed again: of the player's own guns, of those on others, of those on nobody.
     */
    static final long[] IDLE_BYTES = {96L << 20, 48L << 20, 48L << 20};
    /**
     * While all of them together take no more than this, none of them goes: turning away from a crowd and back would
     * else compose it anew.
     */
    static final long EASY_BYTES = 256L << 20;
    /** What a finish found not to be drawn counts for among the textures kept, so that those too are let go of. */
    private static final long NOTHING_BYTES = 1 << 14;
    /** About what a texture not known yet will take, held for it while its finish is read and it is composed. */
    private static final long GUESSED_BYTES = 8L << 20;
    /** How long after it was last drawn a texture counts as being drawn, and is not let go of. */
    static final long BUSY_MS = 1000;
    /** For how long at most what a finish was drawn with is taken for granted, where a tick is longer than that. */
    private static final long GIVEN_MS = 250;
    /** How much the kept textures may take together, in memory and on the graphics card, before new ones wait. */
    static final long BUDGET_MB = 512;
    /**
     * How much of it guns not the player's own may have composed for them (on other players, mobs and armour stands;
     * on display blocks, on the ground, in item frames), so that a crowd or a wall of them leaves room for the gun in
     * the hand and the reveal.
     */
    static final long OTHERS_MB = 384;
    static final long FRAME_MS = Repainting.FRAME_MS;
    /**
     * At most this many tasks handed to composing and not back yet: one under way, one waiting its turn. One more for
     * what is in the player's hands or on this mod's screens, so that it never waits for a turn others took.
     */
    static final int HANDED = 2;
    /**
     * At most this many textures composed or being composed and not yet made textures of the game's (and one more, as
     * for {@link #HANDED}), nor more bytes than {@link #AHEAD_BYTES} of them where others than the player's hands ask:
     * so that composing runs ahead of the frames only so far.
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
    /** Development: every texture is composed with its specular map, as under a shader pack, whatever is on. */
    private static final boolean ALWAYS_MAPS = Boolean.getBoolean("taczspray.dev.composeMaps");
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
    private record Read(Composer.Description description, RegionSource.Models models, boolean lands, long epoch,
                        @Nullable ResourceLocation near, @Nullable ResourceLocation far) {
        static Read of(ComposeWorker.Described d, RegionSource.Models models) {
            return new Read(d.description(), models, d.lands(), d.epoch(), named(models, false), named(models, true));
        }

        /** Where the gun pack's files have the texture of that model; null when nowhere that can be. */
        @Nullable
        private static ResourceLocation named(RegionSource.Models models, boolean lod) {
            String named = models.texture(lod);
            return named == null ? null : ResourceLocation.tryParse(named);
        }
    }

    /**
     * A composed texture; a moving one also keeps what it needs to repaint.
     *
     * @param drawn how the gun is drawn with it; null for {@link #NOTHING}
     */
    private record Made(ResourceLocation id, @Nullable Moving moving, @Nullable GunTextures.Drawn drawn, long bytes) {
    }

    /** What a finish was last drawn with ({@link #given}), and what it was asked for. */
    private static final class Given {
        final ResourceLocation original;
        final boolean lod;
        final TextureBudget.Group group;
        final GunTextures.Drawn drawn;
        /** Whether {@link #readyByName} came to it, and what it was asked: nothing of the gun's is looked up again. */
        boolean named;
        boolean beyond;

        Given(ResourceLocation original, boolean lod, TextureBudget.Group group, GunTextures.Drawn drawn) {
            this.original = original;
            this.lod = lod;
            this.group = group;
            this.drawn = drawn;
        }
    }

    /**
     * What a texture that moves is painted again by, worked out of all its texels, and so on composing's side: handed
     * over with it, and from then on the render thread's ({@link Moving}).
     */
    private static final class Moves {
        final Reactions reactions;
        /** Its tiles on the picture, moving or not; null when it has none. */
        @Nullable
        final TilingFrames.Placed[] tiles;
        /** Which texels each tile paints; null when none of them moves. */
        @Nullable
        final TilingMotion motion;
        /** The box its paint lies in; {@code x1} -1 when there is none. */
        final int x0;
        final int y0;
        final int x1;
        final int y1;

        private Moves(Composer.Composed c, Reactions reactions, @Nullable TilingFrames.Placed[] tiles,
                      boolean tilesMove) {
            this.reactions = reactions;
            this.tiles = tiles;
            SkinAlgo.Prepared prepared = c.prepared();
            int width = c.width();
            this.motion = tilesMove ? new TilingMotion(prepared, width) : null;
            if (motion != null) {
                // the texture was composed with each tile at its first frame
                motion.shown(TilingFrames.first(tiles));
            }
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
         * Null for a texture that stays as it was composed: always the low-detail model's, which is never painted
         * again. What a texture is painted again by is kept in memory as long as the texture is, about ten times the
         * bytes of its paint: for a crowd at a distance that was tens of megabytes the garbage collector copied over
         * and over, for nothing.
         */
        @Nullable
        static Moves of(Composer.Composed c) {
            if (c.job().key().lod()) {
                return null;
            }
            // tiles move only when one of their textures has more than one frame; a texture painted again for anything
            // else is painted with its tiles, moving or not
            TilingFrames.Placed[] tiles = c.placed();
            boolean tilesMove = tiles != null && TilingFrames.moves(tiles);
            Reactions reactions = resting(c);
            return c.job().description().anim().isEmpty() && !reactions.lights() && !tilesMove ? null
                    : new Moves(c, reactions, tiles, tilesMove);
        }
    }

    /** What a texture's finish does of its own on its model: the low-detail one stays still, as the finish rests. */
    private static Reactions resting(Composer.Composed c) {
        Reactions reactions = c.job().description().reactions();
        return c.job().key().lod() ? new Reactions(reactions.lit(), Map.of()) : reactions;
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

        Moving(Composer.Composed c, Moves moves, DynamicTexture texture, @Nullable DynamicTexture glass) {
            Composer.Description d = c.job().description();
            this.reactions = moves.reactions;
            this.tilings = moves.tiles;
            this.motion = moves.motion;
            this.repainting = new Repainting(!d.anim().isEmpty(), motion != null);
            this.prepared = c.prepared();
            this.tile = d.tile();
            this.tileSize = d.tileSize();
            this.anim = d.anim();
            this.texture = texture;
            this.glass = glass;
            this.see = c.see();
            this.argb = c.argb();
            this.width = c.width();
            this.x0 = moves.x0;
            this.y0 = moves.y0;
            this.x1 = moves.x1;
            this.y1 = moves.y1;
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
    /**
     * What guns were drawn with this tick, by their finish itself (a gun has the same one all through a tick, {@link
     * LookResolver}): each is asked for more than once every time it is drawn, and is drawn several times a tick.
     * Emptied each tick, so that a texture is told to {@link #budget} as drawn at least once in each, and whenever
     * one goes. Only finishes with nothing to do as they are drawn are in it.
     */
    private final Map<Finish, Given> given = new IdentityHashMap<>();
    /** When {@link #given} was last emptied by the clock. */
    private long givenSince;
    private final TextureBudget<Composer.Key> budget = new TextureBudget<>(BUDGET_MB << 20, IDLE_BYTES, EASY_BYTES,
            BUSY_MS);
    /** Each finish read, by finish: empty for one that cannot be drawn. */
    private final Map<String, Optional<Read>> data = new HashMap<>();
    /**
     * The region each finish read so far paints, by finish: so that a finish whose region is not ready yet is not read
     * again each frame, and a gun ahead of being drawn is asked for by its region.
     */
    private final Map<String, String> regionOf = new HashMap<>();
    /** How much what is asked for now is wanted, and how far it is, squared ({@link #asked}). */
    private Rank asking = Rank.WORLD;
    private double askingDistanceSq;
    /** How many more finishes {@link #want} may read for guns not in a hand, until {@link #allowReads}. */
    private int readsLeft = Integer.MAX_VALUE;
    /** Where composing is done, and what it keeps of what it read: the render thread only hands it tasks. */
    private final ComposeService service = new ComposeService();
    /** What each finish read so far says of the region it paints; empty for one that cannot be read. */
    private final Map<String, Optional<Composer.Head>> heads = new HashMap<>();
    /** Finishes to read, and those being read: handed over at the start of a frame, the most wanted first. */
    private final ComposeQueue<Reading> toRead = new ComposeQueue<>();
    /**
     * Textures to compose, those being composed, and those composed and not all uploaded: handed over at the start of
     * a frame, the most wanted first.
     */
    private final ComposeQueue<Composer.Key> asked = new ComposeQueue<>();
    /** The guns the player carries, asked for before they are drawn; not in line, which measures what drawing asks. */
    private final Carried carried = new Carried();
    private boolean carriedFailed;
    /**
     * Regions whose gun TaCZ was seen to draw from elsewhere than the region's files name: a texture asked for ahead
     * by that name would not be the one drawn. Of its full-detail model, and of either.
     */
    private final Set<String> elsewhere = new HashSet<>();
    private final Set<String> elsewhereEither = new HashSet<>();
    /** The tasks handed to composing and not back yet, at most {@link #HANDED} and one. */
    private final List<Handed> handed = new ArrayList<>();
    /** Textures composed and being made textures of the game's, a part a frame, in the order they came back. */
    private final List<Bands> uploads = new ArrayList<>();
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
    /** Development: how many textures were made so far, and which of them each finish's full-detail one last was. */
    private int madeCount;
    private final Map<String, Integer> madeAs = new HashMap<>();
    /** For {@link SwapLog}: how each full-detail texture kept was made. */
    private final Map<Composer.Key, Making> makings = new HashMap<>();
    /** For {@link #makings}: when each finish was last read, and how long it took. */
    private final Map<String, ReadTimes> readTimes = new HashMap<>();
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
    /**
     * Each finish's shapes made ready to draw, by finish, the first time its full-detail texture was composed; empty
     * for one whose shapes cannot be drawn. Their textures are released with the finish, and only with it: a finish
     * whose name ends as another's does ({@code x_custom_a}, {@code custom_a}) is another finish.
     */
    private final Map<String, Ready> shapes = new HashMap<>();

    /** By {@link Making#HEAD} and {@link Making#DESCRIBE}: when it was begun, -1 for not at all, and what it took. */
    private static final class ReadTimes {
        final long[] began = {-1, -1};
        final long[] took = new long[2];
        /** When the last of them was done that had been put off; -1 when none was. */
        long putOffUntil = -1;
    }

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
        SwapLog.RENDER.makings(this::making);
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

    /** What a finish does of its own; nothing for one not drawn yet, which is then not in a hand. */
    Reactions reactions(Finish finish) {
        Optional<Read> known = data.get(finish.id());
        return known == null || known.isEmpty() || !known.get().lands() ? Reactions.NONE
                : known.get().description().reactions();
    }

    /**
     * What can be said now of a gun's finish for this holder ({@link LookState}): for where the gun is only described.
     * Reads no file and asks for nothing to be read or worked out; a gun of another gun pack may be given its finish's
     * name here ({@link PackGuns#id}). What is made is the render thread's to know: asked from another (the game
     * and other mods write items' tooltips down on threads of their own, to search them) nothing is known of any.
     */
    public LookState state(ItemStack gun, Holder holder) {
        if (!Minecraft.getInstance().isSameThread()) {
            return LookState.IDLE;
        }
        Finish finish = finishOf(gun, holder);
        if (finish == null) {
            return LookState.NONE;
        }
        Optional<Read> known = stale ? null : data.get(finish.id());
        LookState.Read read = known == null ? LookState.Read.NOT_YET
                : known.isPresent() && known.get().lands() ? LookState.Read.LANDS : LookState.Read.NOTHING;
        Optional<Composer.Head> head = heads.get(finish.id());
        if (!stale && head != null && head.isEmpty()) {
            read = LookState.Read.NOTHING;
        }
        String region = regionOf.get(finish.id());
        if (region == null) {
            // nothing of the finish was read; of another pack's gun it is known all the same, and may be refused
            region = PackGuns.region(finish.id());
        }
        LookState.Texture texture = LookState.Texture.NOT_YET;
        boolean wanted = stale || toRead.has(new Reading(finish.id(), finish.look()));
        if (read == LookState.Read.LANDS) {
            ResourceLocation near = elsewhere.contains(region) ? null : known.get().near();
            Composer.Key key = near == null ? null : keyOf(finish, near, false);
            if (key == null) {
                // TaCZ draws its gun's own texture from elsewhere: known by what was made, or is asked for
                key = near(finish, made.keySet());
                key = key == null ? near(finish, asked.all()) : key;
            }
            Made found = key == null ? null : made.get(key);
            if (found != null) {
                texture = found.drawn() == null ? LookState.Texture.NOTHING : LookState.Texture.MADE;
            }
            // put off for want of memory or of a file, it is tried again
            wanted |= key != null && (asked.has(key) || composingPutOff.waiting(key, Util.getMillis()));
        }
        if (texture == LookState.Texture.NOT_YET && service.stopped()) {
            // nothing more is composed: guns stay as they are
            return LookState.UNSUPPORTED;
        }
        return LookState.of(read, region == null || stale ? null : ClientRegions.peek(region), texture, wanted);
    }

    /** Of these, the full-detail texture of this finish, wherever TaCZ draws its gun's own from; null for none. */
    @Nullable
    private static Composer.Key near(Finish finish, Collection<Composer.Key> of) {
        for (Composer.Key k : of) {
            if (!k.lod() && k.equals(keyOf(finish, k.original(), false))) {
                return k;
            }
        }
        return null;
    }

    /** Development: whether a finish's full-detail texture is kept and was not drawn of late. */
    public boolean idle(String finish) {
        long now = Util.getMillis();
        return made.keySet().stream().anyMatch(k -> !k.lod() && k.finish().equals(finish) && budget.idle(k, now));
    }

    /** Development: lets go of a finish's textures as for others' sake: what its files say of it stays known. */
    public void letGo(String finish) {
        for (Composer.Key key : List.copyOf(made.keySet())) {
            if (key.finish().equals(finish)) {
                budget.remove(key);
                makings.remove(key);
                release(made.remove(key));
            }
        }
    }

    /** What waits to be composed and what is under way now: for {@code /taczspray perf}. */
    public PerfText.Queue queue() {
        long bytes = 0;
        for (Bands b : uploads) {
            bytes += b.task.bytes;
        }
        return new PerfText.Queue(toRead.waiting().size(), asked.waiting().size(), handed.size(), uploads.size(), bytes);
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
    @Override
    public Boolean readyByName(Finish finish, Holder holder, boolean beyond, boolean onDisplay, double distanceSq) {
        if (!Minecraft.getInstance().isSameThread()) {
            return false;
        }
        if (stale) {
            forget();
        }
        asking = onDisplay ? Rank.WORLD : rank(holder, beyond);
        askingDistanceSq = onDisplay ? distanceSq : HeldGuns.distanceSq();
        Given before = given.get(finish);
        if (before != null && before.named && before.beyond == beyond && before.group == group(asking)) {
            if (onDisplay) {
                Meter.RENDER.served();
            }
            return true;
        }
        if (ComposeService.INLINE) {
            // its finish may be read only as its texture is composed, in this frame: by TaCZ's own texture, as before
            return null;
        }
        Optional<Read> read;
        try {
            read = data(finish.id(), finish.look());
        } catch (RegionPending e) {
            Meter.RENDER.waited(Meter.Wait.PENDING);
            return false;
        }
        if (read.isEmpty() || !read.get().lands()) {
            Meter.RENDER.waited(Meter.Wait.FAILED);
            return false;
        }
        if (elsewhereEither.contains(regionOf.get(finish.id()))) {
            return null;
        }
        RegionSource.Models models = read.get().models();
        boolean far = beyond && models.texture(true) != null;
        ResourceLocation original = far ? read.get().far() : read.get().near();
        if (original == null) {
            return null;
        }
        boolean ready = onDisplay ? ready(finish, original, far, distanceSq) : readyAhead(finish, holder, original, far);
        Given now = ready ? given.get(finish) : null;
        if (now != null && now.lod == far) {
            now.named = true;
            now.beyond = beyond;
        }
        return ready;
    }

    @Nullable
    private GunTextures.Drawn drawnFor(Finish finish, Holder holder, ResourceLocation original, boolean lod,
                                       boolean served) {
        // a moving finish on someone else stays as it was last painted (it moves on only where it is drawn for the
        // player, or for nobody; the texture is shared, so it moves there too while it does)
        return compose(finish, original, lod, holder.hands() != Holder.Hands.OTHER, served, rank(holder, lod),
                HeldGuns.distanceSq());
    }

    /** How much the texture of the gun being drawn now, for this holder, is wanted. */
    private static Rank rank(Holder holder, boolean lod) {
        if (GunModel.inScreen()) {
            return Rank.SCREEN;
        }
        return switch (holder.hands()) {
            case OWN -> GunTextures.firstPerson() || !lod && HeldGuns.seatInHand() ? Rank.HAND : Rank.HOTBAR;
            case OTHER -> HeldGuns.seatInHand() ? Rank.OTHERS_HELD : Rank.ON_OTHERS;
            case NONE -> Rank.WORLD;
        };
    }

    /** Below how many bytes the textures being drawn are to be for one wanted so to be composed. */
    private static long ceiling(Rank rank) {
        return (group(rank) == TextureBudget.Group.OWN ? BUDGET_MB : OTHERS_MB) << 20;
    }

    private static TextureBudget.Group group(Rank rank) {
        return switch (rank) {
            case SCREEN, HAND, HOTBAR, PACK -> TextureBudget.Group.OWN;
            case OTHERS_HELD, ON_OTHERS, AHEAD -> TextureBudget.Group.OTHERS;
            case WORLD -> TextureBudget.Group.WORLD;
        };
    }

    /** How much the region of what is wanted so is wanted. */
    private static RegionService.Priority priority(Rank rank) {
        return switch (rank) {
            case SCREEN -> RegionService.Priority.REVEAL;
            case HAND -> RegionService.Priority.HELD;
            case PACK, AHEAD -> RegionService.Priority.PREDICT;
            case HOTBAR, OTHERS_HELD, ON_OTHERS, WORLD -> RegionService.Priority.DRAWN;
        };
    }

    /**
     * The texture of a gun of this finish for that model, composed now if it may be; null while it is not.
     *
     * @param moves  whether a moving finish moves on as it is drawn
     * @param served whether a texture given is counted as served ({@link Meter#served}); waits are counted always
     * @param rank   how much it is wanted
     */
    @Nullable
    private GunTextures.Drawn compose(Finish finish, ResourceLocation original, boolean lod, boolean moves,
                                      boolean served, Rank rank, double distanceSq) {
        if (!Minecraft.getInstance().isSameThread()) {
            return null;
        }
        if (stale) {
            forget();
        }
        Given before = given.get(finish);
        if (before != null && before.lod == lod && before.group == group(rank) && before.original.equals(original)) {
            if (served) {
                Meter.RENDER.served();
            }
            return before.drawn;
        }
        Composer.Key key = keyOf(finish, original, lod);
        Made found = made.get(key);
        long now = Util.getMillis();
        asking = rank;
        askingDistanceSq = distanceSq;
        if (COMPOSE_STUB) {
            GunTextures.Drawn stub = stubbed(key, found, now, served);
            if (stub != null) {
                given.put(finish, new Given(original, lod, group(rank), stub));
            }
            return stub;
        }
        if (found == null && ComposeService.INLINE) {
            found = composeHere(key, now);
            if (found == null) {
                return null;
            }
        } else if (found == null) {
            if (composing(key)) {
                // being read and composed, composed, or made the game's: only how much it is wanted is told again
                ask(key, now);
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
                if (!budget.roomFor(now, ceiling(rank))) {
                    Meter.RENDER.waited(Meter.Wait.BUDGET);
                    return null;
                }
                ask(key, now);
                handNow(now);
                Meter.RENDER.waited(Meter.Wait.COMPOSING);
                return null;
            }
            found = NOTHING;
            asked.remove(key);
            keep(key, found, rank, now);
        } else {
            budget.used(key, group(rank), now);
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
        } else {
            if (served) {
                Meter.RENDER.served();
            }
            if (found.moving() == null) {
                given.put(finish, new Given(original, lod, group(rank), found.drawn()));
            }
        }
        return found.drawn();
    }

    /** A texture made, or found not to be drawn, is kept from now; those over what is kept go. */
    private void keep(Composer.Key key, Made found, Rank rank, long now) {
        made.put(key, found);
        budget.add(key, Math.max(found.bytes(), NOTHING_BYTES), group(rank), now);
        evict(now);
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
            if (!budget.roomFor(now, ceiling(asking))) {
                Meter.RENDER.waited(Meter.Wait.BUDGET);
                return null;
            }
            found = stub(key);
            if (found == PENDING) {
                Meter.RENDER.waited(Meter.Wait.PENDING);
                return null;
            }
            keep(key, found, asking, now);
        } else {
            budget.used(key, group(asking), now);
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
            bytes = service.inLine().estimate(key, finish.get().description(), finish.get().models(), generation);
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
                finish.patternNo(), finish.wearNo(), asPaint(lod), maps(), Studio.peeled(finish.id()));
    }

    private static boolean asPaint(boolean lod) {
        return Layers.asPaint(lod, Shaders.inUse(), PlayerSettings.seeThroughGlass(), GunExtras.broken());
    }

    private static boolean maps() {
        return ALWAYS_MAPS || Shaders.wantMaps();
    }

    /**
     * What guns' full-detail textures are made for now, beside the guns themselves ({@link Composer.Key#solid}, {@link
     * Composer.Key#maps}): once it is another, all of them are others.
     */
    static int drawnAs() {
        return (asPaint(false) ? 1 : 0) | (maps() ? 2 : 0);
    }

    /**
     * Development ({@code dev/TextureDump}): the pixels this gun is drawn with, ARGB by row, the glass layer's too (null
     * when it has none), with a moving finish painted as it stands {@code at} ms on its clock with nothing of its gun's
     * playing, so that two runs give the same pixels; then how many items are inside it and whether shapes are added
     * to it; then its specular map's pixels, null when it has none. Null until the texture has been composed: call
     * again on a later frame. Render thread only.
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
        GunTextures.Drawn drawn = found.drawn();
        DynamicTexture texture = dynamic(drawn.texture());
        DynamicTexture glass = drawn.glass() == null ? null : dynamic(drawn.glass().texture());
        DynamicTexture specular = texture instanceof FinishTexture painted ? painted.specular() : null;
        if (READ_BACK && (!asUploaded(texture) || drawn.glass() != null && !asUploaded(glass)
                || specular != null && !asUploaded(specular))) {
            // before a moving one is painted again below, which uploads its box anew
            notAsUploaded++;
        }
        if (found.moving() != null && !lod) {
            found.moving().paintAt(at);
        }
        return new int[][]{pixels(texture), pixels(glass),
                {drawn.inside().size(), drawn.shapes() == null ? 0 : 1}, pixels(specular)};
    }

    /** Development: a texture of this mod's by its place; null when it is not there. */
    @Nullable
    private static DynamicTexture dynamic(ResourceLocation texture) {
        return Minecraft.getInstance().getTextureManager().getTexture(texture) instanceof DynamicTexture dynamic
                ? dynamic : null;
    }

    /** Development, with {@link #READ_BACK}: whether the graphics card holds what is kept of a texture in memory. */
    private static boolean asUploaded(@Nullable DynamicTexture texture) {
        return texture != null && texture.getPixels() != null
                && Arrays.equals(pixels(texture.getPixels()), pixels(texture));
    }

    /**
     * Development, with {@link #READ_BACK}: how many times {@link #snapshot} found a texture that the graphics card
     * does not hold as it is kept in memory.
     */
    public int notAsUploaded() {
        return notAsUploaded;
    }

    @Nullable
    private static int[] pixels(@Nullable DynamicTexture dynamic) {
        if (dynamic == null || dynamic.getPixels() == null) {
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
     * At the start of a frame, before anything is drawn: what composing handed back is taken, the guns the player
     * carries are looked at, the finishes and textures asked for are handed over, the most wanted first, as far as
     * there is room, and at most one part of one texture composed is uploaded. Render thread.
     */
    public void frame() {
        if (!Minecraft.getInstance().isSameThread()) {
            return;
        }
        if (stale) {
            forget();
        }
        long now = Util.getMillis();
        if (now - givenSince > GIVEN_MS) {
            forgetGiven(now);
        }
        long started = Meter.RENDER.begin();
        frames++;
        receive();
        if (!ComposeService.INLINE && !carriedFailed) {
            try {
                carried.frame(this, now);
            } catch (RuntimeException e) {
                carriedFailed = true;
                TaczSpray.LOG.error("Looking at the guns carried failed; until restart they are composed only once "
                        + "they are drawn", e);
            }
        }
        for (Handed h : handed) {
            h.rank = rankOf(h, now);
        }
        dispatch(now);
        if (!ComposeService.INLINE) {
            // in line what is done in it is metered as what it is
            Meter.RENDER.add(Meter.Seg.TURN, System.nanoTime() - started);
        }
        uploadOne(now);
    }

    /** How much what this task is of is wanted now. */
    private Rank rankOf(Handed h, long now) {
        if (h instanceof ComposeTask c) {
            return asked.rank(c.job.key(), now);
        }
        Rank reading = toRead.rank(new Reading(h.finish, h.look), now);
        if (h instanceof DescribeTask d && d.then != null) {
            Rank then = asked.rank(d.then, now);
            return then.compareTo(reading) < 0 ? then : reading;
        }
        return reading;
    }

    /** What is known of a gun asked for ahead of being drawn: nothing yet, or what was asked for it, if anything. */
    record Ahead(boolean known, @Nullable Composer.Key key) {
        static final Ahead NOT_YET = new Ahead(false, null);
        static final Ahead NOTHING = new Ahead(true, null);
    }

    /**
     * The full-detail texture of a gun of this finish that the player carries is composed ahead of being drawn, as far
     * as its turn comes: asked again until it is known what to ask for ({@link Ahead#known}), and then not any more.
     */
    Ahead ahead(Finish finish, Rank rank) {
        asking = rank;
        askingDistanceSq = 0;
        Optional<Read> read;
        try {
            read = data(finish.id(), finish.look());
        } catch (RegionPending e) {
            return Ahead.NOT_YET;
        }
        if (read.isEmpty() || !read.get().lands() || elsewhere.contains(regionOf.get(finish.id()))) {
            return Ahead.NOTHING;
        }
        ResourceLocation original = read.get().near();
        if (original == null) {
            return Ahead.NOTHING;
        }
        Composer.Key key = keyOf(finish, original, false);
        if (!made.containsKey(key)) {
            asked.carry(key, rank);
        }
        return new Ahead(true, key);
    }

    /**
     * The full-detail texture of a gun of this finish is composed for a screen that is to show it once it is ready: as
     * wanted as if it were drawn there, for as long as this is asked again.
     *
     * @return false when only drawing the gun tells which texture it is drawn with
     */
    public boolean aheadOnStage(Finish finish) {
        asking = Rank.SCREEN;
        askingDistanceSq = 0;
        Optional<Read> read;
        try {
            read = data(finish.id(), finish.look());
        } catch (RegionPending e) {
            handNow(Util.getMillis());
            return true;
        }
        if (read.isEmpty() || !read.get().lands()) {
            return true;
        }
        ResourceLocation original = elsewhere.contains(regionOf.get(finish.id())) ? null : read.get().near();
        if (original == null) {
            return false;
        }
        compose(finish, original, false, false, false, Rank.SCREEN, 0);
        return true;
    }

    /** Development checks: whether this is the stack last seen in the player's hand as a frame started. */
    public boolean sawInHand(ItemStack stack) {
        return carried.inHand(stack);
    }

    /** Development checks: whether this gun's full-detail or low-detail texture is made, as this client draws it. */
    public boolean painted(ItemStack gun) {
        Finish finish = finishOf(gun, Holder.NONE);
        return finish != null && made.entrySet().stream().anyMatch(e -> e.getValue() != NOTHING
                && e.getKey().finish().equals(finish.id()));
    }

    /** Development checks: how many textures were made so far. */
    public int madeCount() {
        return madeCount;
    }

    /** Development checks: {@link #madeCount} as this finish's full-detail texture was last made; 0 for never. */
    public int madeAs(String finish) {
        return madeAs.getOrDefault(finish, 0);
    }

    /** What the player carries, or where, changed: what waits is wanted as where it is carried now. */
    void carrying(Carried guns) {
        asked.putDown();
        toRead.putDown();
        guns.tell(asked);
    }

    /** A finish to read. */
    private record Reading(String finish, String look) {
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
                RegionSource.Result result = ClientRegions.get(head.get().region(), priority(asking));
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
            keep(key, NOTHING, asking, now);
            return NOTHING;
        }
        if (composingPutOff.waiting(key, now)) {
            Meter.RENDER.waited(Meter.Wait.PENDING);
            return null;
        }
        if (!budget.roomFor(now, ceiling(asking))) {
            Meter.RENDER.waited(Meter.Wait.BUDGET);
            return null;
        }
        if (read.get().epoch() != ComposeFiles.epoch().now()) {
            data.remove(finish);
            Meter.RENDER.waited(Meter.Wait.PENDING);
            return null;
        }
        RegionSource.Models models = read.get().models();
        turnTaken = frames;
        hand(new ComposeTask(new Composer.Job(key, Double.longBitsToDouble(key.wear()), read.get().description(),
                models, generation, read.get().epoch()), regionOf.get(finish),
                Composer.pixels(key, read.get().description(), models), 0, this));
        uploadOne(now);
        Made found = made.get(key);
        if (found == null) {
            // not composed: tried again later
            Meter.RENDER.waited(Meter.Wait.COMPOSING);
        }
        return found;
    }

    /** Hands over at once what was newly asked for while drawing, where there is room; never in line. */
    private void handNow(long now) {
        if (newlyAsked && !ComposeService.INLINE && mayHand(asking)) {
            newlyAsked = false;
            dispatch(now);
        }
    }

    /** Asks for a texture to be composed; asked again, how much it is wanted is told again. */
    private void ask(Composer.Key key, long now) {
        if (asked.ask(key, asking, askingDistanceSq, now)) {
            newlyAsked = true;
        }
    }

    /**
     * Whether one more task may be handed over for something wanted so ({@link #HANDED}). For what is in the player's
     * hands only what is in them too counts: guns swapped past, and others', leave it its turn.
     */
    private boolean mayHand(Rank rank) {
        if (!first(rank)) {
            return handed.size() < HANDED;
        }
        int n = 0;
        for (Handed h : handed) {
            n += first(h.rank) ? 1 : 0;
        }
        return n <= HANDED;
    }

    /** Whether one more texture may be composed for something wanted so ({@link #AHEAD}); counted as there. */
    private boolean mayCompose(Rank rank, long now) {
        if (!first(rank)) {
            return ahead() < AHEAD && aheadBytes() < AHEAD_BYTES;
        }
        int n = 0;
        for (Bands b : uploads) {
            n += first(asked.rank(b.task.job.key(), now)) ? 1 : 0;
        }
        for (Handed h : handed) {
            n += composes(h) && first(h.rank) ? 1 : 0;
        }
        return n <= AHEAD;
    }

    /**
     * Something in the player's hands is about to be handed over: what is wanted less and not begun waits here again
     * meanwhile, and takes neither its room on the heap nor its place.
     */
    private void makeWay(Rank rank) {
        if (!first(rank) || ComposeService.INLINE) {
            return;
        }
        for (Handed h : List.copyOf(handed)) {
            if (!first(h.rank) && service.takeBack(h)) {
                handed.remove(h);
                waits(h, false);
                if (h instanceof DescribeTask d && d.then != null) {
                    back(d.then, d, false);
                }
            }
        }
    }

    private static boolean composes(Handed h) {
        return h instanceof ComposeTask || h instanceof DescribeTask d && d.then != null;
    }

    /** In the player's hands, or on a screen of this mod's. */
    private static boolean first(Rank rank) {
        return rank.compareTo(Rank.HAND) <= 0;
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
        /** About the heap it will take: how finely it is drawn up is not known yet ({@link #heap()}). */
        private final long guessed;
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
            SkinTexels texels = then == null ? null : then.lod() ? models.lod()
                    : models.main() != null ? models.main() : models.painted();
            this.guessed = texels == null ? 0 : (long) texels.width * texels.height * texels.scale * texels.scale
                    * HEAP_PER_PIXEL;
        }

        /** The heap held for the texture: once its finish is read, what it takes. */
        long heap() {
            Optional<ComposeWorker.Described> d = described;
            return then == null || d == null || d.isEmpty() ? guessed
                    : Composer.pixels(then, d.get().description(), models) * HEAP_PER_PIXEL;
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
        /** Composed inside the task that read its finish. */
        final boolean followed;
        /** Put off once or more before it was composed ({@link Making#putOffUntil}). */
        boolean putOff;
        /** The heap held for it while it is composed. */
        final long heap;
        /** About what its images take, while they wait to be made textures of the game's. */
        final long bytes;
        @Nullable
        Composer.Composed composed;
        /** Which faces take any of its glass; null for one with none. */
        @Nullable
        GlassMap glassMap;
        /** What it is painted again by; null for one that stays as it is. */
        @Nullable
        Moves moves;
        @Nullable
        NativeImage solid;
        @Nullable
        NativeImage glass;
        /** Its specular map; null where none is wanted or the gun has none. */
        @Nullable
        NativeImage specular;

        ComposeTask(Composer.Job job, @Nullable String region, long pixels, long bytes, FinishTextures of) {
            super(job.key().finish(), job.key().look(), region, of);
            this.job = job;
            this.followed = false;
            this.heap = pixels * HEAP_PER_PIXEL;
            this.bytes = bytes;
        }

        /** Composed inside the task that read its finish. */
        ComposeTask(Composer.Job job, DescribeTask in, long pixels) {
            super(in);
            this.job = job;
            this.followed = true;
            this.heap = pixels * HEAP_PER_PIXEL;
            this.bytes = Composer.atMost(job.key(), job.description(), pixels);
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
                if (composed.ownMap() != null) {
                    Composer.Composed from = composed;
                    specular = image(from.width(), from.height(), i -> from.specular(i::setPixelRGBA));
                    composed = from.withoutOwnMap();
                    laps.lap(Meter.Seg.SPECULAR);
                }
                if (composed.over() != null) {
                    glassMap = new GlassMap(composed.over(), composed.width() / composed.times(), composed.times());
                }
                moves = Moves.of(composed);
                laps.lap(Meter.Seg.EXTRAS);
            }
        }

        @Override
        void close() {
            closeImage(solid);
            closeImage(glass);
            closeImage(specular);
            solid = null;
            glass = null;
            specular = null;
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
            if (h instanceof DescribeTask d && d.then != null) {
                if (used && d.follow != null) {
                    // composed after it was read: taken as a texture composed on its own would be
                    if (asked.task(d.then) == d) {
                        asked.handed(d.then, d.follow);
                    }
                    took(d.follow, false);
                } else {
                    if (d.follow != null) {
                        d.follow.close();
                    }
                    back(d.then, d, false);
                }
            }
        }
    }

    /**
     * A texture handed over to be composed was not, or not made a texture of the game's: it waits again, as long as it
     * is wanted, and takes no room meanwhile.
     */
    private void back(Composer.Key key, Object task, boolean gaveWay) {
        if (asked.back(key, task, gaveWay)) {
            budget.remove(key);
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
        boolean used = current(h) && o != ComposeService.Outcome.STOPPED && o != ComposeService.Outcome.SWAPPED
                && o != ComposeService.Outcome.GAVE_WAY;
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
            // of what was forgotten or swapped since, or given up for another: nothing of it is kept, and what is
            // still wanted waits again
            h.close();
            waits(h, o == ComposeService.Outcome.GAVE_WAY);
            return false;
        }
        long now = Util.getMillis();
        switch (o) {
            case UNAVAILABLE, MEMORY -> {
                // says nothing of the finish: tried again later, nothing kept
                h.close();
                waits(h, false);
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
                            + "compose it ({}); it is tried again later", shown(h.finish), String.valueOf(h.cause));
                }
            }
            case FAILED -> failed(h, now);
            default -> done(h, now);
        }
        return o == ComposeService.Outcome.DONE;
    }

    /** What a task was of waits again, as long as it is wanted. */
    private void waits(Handed h, boolean gaveWay) {
        if (h instanceof ComposeTask c) {
            back(c.job.key(), c, gaveWay);
        } else {
            toRead.back(new Reading(h.finish, h.look), h, gaveWay);
        }
    }

    /** A task failed on what it was given: what it was of is not drawn until it is forgotten. */
    private void failed(Handed h, long now) {
        h.close();
        sayWhatWasSaid(h.said);
        if (h instanceof ComposeTask c) {
            Composer.Key key = c.job.key();
            report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(h.cause));
            composingPutOff.done(key);
            made(key, NOTHING, now);
        } else {
            toRead.remove(new Reading(h.finish, h.look));
            report(h.finish, String.valueOf(h.cause));
            readsPutOff.done(h.finish);
            data.put(h.finish, Optional.empty());
        }
    }

    /** What a texture asked for came to: it is asked for no longer. */
    private void made(Composer.Key key, Made found, long now) {
        // in line nothing waits to be composed: it is made as it is drawn
        Rank rank = ComposeService.INLINE ? asking : asked.rank(key, now);
        asked.remove(key);
        keep(key, found, rank, now);
    }

    /** For {@link #makings}: a finish was read, as far as that step. */
    private void timed(Handed h, int step, long nanos) {
        ReadTimes t = readTimes.computeIfAbsent(h.finish, f -> new ReadTimes());
        if (readsPutOff.tried(h.finish) || readsShort.tried(h.finish)) {
            t.putOffUntil = h.began + nanos;
        }
        t.began[step] = h.began;
        t.took[step] = nanos;
    }

    /** For {@link SwapLog}: a full-detail texture was made the game's just now. */
    private void remember(ComposeTask t, int units) {
        Composer.Key key = t.job.key();
        if (key.lod()) {
            return;
        }
        ReadTimes read = readTimes.getOrDefault(key.finish(), new ReadTimes());
        String region = regionOf.get(key.finish());
        makings.put(key, new Making(region == null ? -1 : ClientRegions.foundAt(region), System.nanoTime(), units,
                new long[]{read.began[Making.HEAD], read.began[Making.DESCRIBE], t.began},
                new long[]{read.took[Making.HEAD], read.took[Making.DESCRIBE], t.nanos}, t.followed,
                t.putOff ? t.began + t.nanos : read.putOffUntil));
    }

    /** How the full-detail texture a finish is drawn with now was made; null for one that is not. */
    @Nullable
    private Making making(long finish) {
        Making last = null;
        for (Map.Entry<Composer.Key, Making> e : makings.entrySet()) {
            Composer.Key key = e.getKey();
            // two of one finish where its gun's own texture was first looked for in another place
            if (of(key) == finish && key.solid() == asPaint(false) && key.maps() == maps()
                    && (last == null || e.getValue().madeAt() > last.madeAt())) {
                last = e.getValue();
            }
        }
        return last;
    }

    /** As {@link SwapLog} has it. */
    private static long of(Composer.Key key) {
        return SwapLog.finishKey(key.finish(), key.look(), Double.longBitsToDouble(key.wear()), key.pattern(),
                key.wearNo());
    }

    private void done(Handed h, long now) {
        sayWhatWasSaid(h.said);
        if (h instanceof HeadTask r) {
            timed(r, Making.HEAD, r.nanos);
            readsPutOff.done(r.finish);
            readsShort.done(r.finish);
            heads.put(r.finish, r.head);
            r.head.ifPresent(head -> regionOf.put(r.finish, head.region()));
            // the rest of it is read once its region is ready
            toRead.back(new Reading(r.finish, r.look), r, false);
        } else if (h instanceof DescribeTask r) {
            timed(r, Making.DESCRIBE, r.follow == null ? r.nanos : r.nanos - r.follow.nanos);
            readsPutOff.done(r.finish);
            readsShort.done(r.finish);
            toRead.remove(new Reading(r.finish, r.look));
            data.put(r.finish, r.described.map(d -> Read.of(d, r.models)));
        } else if (h instanceof ComposeTask c) {
            Composer.Key key = c.job.key();
            c.putOff = composingPutOff.tried(key);
            composingPutOff.done(key);
            checkPlace(key, c.job.models());
            if (made.containsKey(key)) {
                // made meanwhile from another: the first one stays
                dropped(c);
                c.close();
                asked.remove(key);
            } else if (c.composed == null) {
                made(key, NOTHING, now);
            } else {
                uploads.add(new Bands(c));
                if (!ComposeService.INLINE) {
                    // about what it takes is known now; held for it until it is made
                    budget.reserve(key, c.bytes, group(asked.rank(key, now)), now);
                }
            }
        }
    }

    /** Hands over the finishes and textures asked for, the most wanted first, as far as there is room. */
    private void dispatch(long now) {
        if (service.stopped()) {
            asked.clear();
            toRead.clear();
            if (!saidStopped) {
                saidStopped = true;
                TaczSpray.LOG.warn("Painted guns are drawn with their own textures from now on: composing stopped");
            }
            return;
        }
        if (!mayHand(Rank.SCREEN)) {
            return;
        }
        long opened = ComposeFiles.opened();
        // both in one order: what is wanted more is composed before what is wanted less is read
        Iterator<Reading> reads = toRead.order(now).iterator();
        Iterator<Composer.Key> textures = asked.order(now).iterator();
        Reading r = reads.hasNext() ? reads.next() : null;
        Composer.Key key = textures.hasNext() ? textures.next() : null;
        boolean composes = true;
        while (r != null || key != null) {
            Rank reading = r == null ? null : toRead.rank(r, now);
            Rank rank = key == null ? null : asked.rank(key, now);
            boolean read = key == null || r != null && reading.compareTo(rank) <= 0;
            // in line, no more is read in one frame than one finish
            if (!mayHand(read ? reading : rank) || ComposeService.INLINE && ComposeFiles.opened() != opened) {
                break;
            }
            if (read) {
                read(r, reading, now, composes);
                r = reads.hasNext() ? reads.next() : null;
            } else {
                boolean more = compose(key, rank, now);
                // what is in the hands waits for room: what is only read from here on takes none of it
                composes &= more || !first(rank);
                key = more && textures.hasNext() ? textures.next() : null;
            }
        }
    }

    /**
     * A texture asked for is handed over to be composed, where it may be now.
     *
     * @return false when none wanted as much or less may be either
     */
    private boolean compose(Composer.Key key, Rank rank, long now) {
        if (!mayCompose(rank, now)) {
            return false;
        }
        if (made.containsKey(key)) {
            asked.remove(key);
            return true;
        }
        if (composing(key)) {
            return true;   // with the reading of its finish, a moment ago
        }
        Optional<Read> read = data.get(key.finish());
        if (read == null) {
            // its finish is being read: composed once it is, while it is still wanted. Forgotten since, it is
            // read again
            Reading r = new Reading(key.finish(), key.look());
            if (!toRead.has(r)) {
                toRead.ask(r, rank, 0, now);
            }
            return true;
        }
        if (read.isEmpty() || !read.get().lands()) {
            asked.remove(key);
            return true;
        }
        if (composingPutOff.waiting(key, now) || !budget.roomFor(now, ceiling(rank))) {
            return true;
        }
        if (read.get().epoch() != ComposeFiles.epoch().now()) {
            // read from packs since swapped: read again before anything is composed of it
            data.remove(key.finish());
            return true;
        }
        RegionSource.Models models = read.get().models();
        long pixels = Composer.pixels(key, read.get().description(), models);
        long bytes = Composer.atMost(key, read.get().description(), pixels);
        if (rank == Rank.PACK && !budget.spare(TextureBudget.Group.OWN, bytes)
                || rank == Rank.HOTBAR && asked.onlyCarried(key, now)
                && !budget.kept(TextureBudget.Group.OWN, bytes)) {
            // ahead of being drawn only within what is kept idle anyway: a pack full of guns takes nothing from
            // those in use, nor those at hand from each other, and what does not fit is composed once it is drawn
            // or taken in hand
            asked.remove(key);
            return true;
        }
        makeWay(rank);
        long held = heapHeld();
        if (held > 0 && held + pixels * HEAP_PER_PIXEL > heapRoom(now)) {
            // the heap has no room for it beside what is being composed: it waits; alone, it is always composed
            return false;
        }
        ComposeTask task = new ComposeTask(new Composer.Job(key, Double.longBitsToDouble(key.wear()),
                read.get().description(), models, generation, read.get().epoch()), regionOf.get(key.finish()),
                pixels, bytes, this);
        task.rank = rank;
        task.givesWay = !asked.gaveWay(key);
        asked.handed(key, task);
        budget.reserve(key, task.bytes, group(rank), now);
        hand(task);
        return true;
    }

    /**
     * A finish to be read is handed over: what its files say of the region it paints, and then, once that is ready, the
     * rest, a texture of it asked for composed straight after.
     *
     * @param composes whether one may be
     */
    private void read(Reading r, Rank rank, long now, boolean composes) {
        String finish = r.finish();
        if (data.containsKey(finish)) {
            toRead.remove(r);
            return;
        }
        if (readsPutOff.waiting(finish, now) || readsShort.waiting(finish, now)) {
            return;
        }
        Optional<Composer.Head> head = heads.get(finish);
        if (head == null) {
            Composer.Source source = source(finish, r.look());
            if (source == null) {
                toRead.remove(r);
                data.put(finish, Optional.empty());
                return;
            }
            // it stays asked for: the rest is handed over as soon as the head is back, not when next drawn; in line
            // it is back already, and its description is read straight after
            HeadTask task = new HeadTask(source, this);
            task.rank = rank;
            task.givesWay = !toRead.gaveWay(r);
            toRead.handed(r, task);
            hand(task, false);
            head = ComposeService.INLINE ? heads.get(finish) : null;
            if (head == null) {
                return;
            }
        }
        if (head.isEmpty()) {
            toRead.remove(r);
            data.put(finish, Optional.empty());
            return;
        }
        RegionSource.Result result = ClientRegions.get(head.get().region(), priority(rank));
        if (result instanceof RegionSource.Failed failed) {
            toRead.remove(r);
            report(finish, failed.cause().toString());
            data.put(finish, Optional.empty());
        } else if (result instanceof RegionSource.Ready ready) {
            // a texture of it asked for is composed straight after, where there is room for it
            // (composed ahead of being drawn, only once how large it is is known)
            makeWay(rank);
            Composer.Key then = !composes || ComposeService.INLINE || rank == Rank.PACK ? null
                    : composable(finish, now);
            long allowance = 0;
            if (then != null) {
                long held = heapHeld();
                allowance = held == 0 ? Long.MAX_VALUE / HEAP_PER_PIXEL : Math.max(0, heapRoom(now) - held);
            }
            DescribeTask task = new DescribeTask(head.get(), ready.models(), this, then, allowance);
            task.rank = rank;
            task.givesWay = !toRead.gaveWay(r) && (then == null || !asked.gaveWay(then));
            toRead.handed(r, task);
            if (then != null) {
                asked.handed(then, task);
                budget.reserve(then, GUESSED_BYTES, group(asked.rank(then, now)), now);
            }
            hand(task, false);
        }
    }

    /**
     * The texture wanted most of a finish about to be read, that may be composed straight after it: not made nor being
     * made, not put off, with room for it among the textures kept and those composed ahead. Null for none.
     */
    @Nullable
    private Composer.Key composable(String finish, long now) {
        for (Composer.Key key : asked.order(now)) {
            if (!key.finish().equals(finish)) {
                continue;
            }
            Rank rank = asked.rank(key, now);
            if (!mayCompose(rank, now)) {
                return null;
            }
            if (rank != Rank.PACK && !(rank == Rank.HOTBAR && asked.onlyCarried(key, now))
                    && !made.containsKey(key) && !composingPutOff.waiting(key, now)
                    && budget.roomFor(now, ceiling(rank))) {
                return key;
            }
        }
        return null;
    }

    /** Whether a texture is being composed, or composed and not yet a texture of the game's. */
    private boolean composing(Composer.Key key) {
        return asked.task(key) != null;
    }

    /** How many textures are being composed or wait to be made textures of the game's. */
    private int ahead() {
        int n = uploads.size();
        for (Handed h : handed) {
            n += composes(h) ? 1 : 0;
        }
        return n;
    }

    private long aheadBytes() {
        long n = 0;
        for (Bands b : uploads) {
            n += b.task.bytes;
        }
        for (Handed h : handed) {
            if (h instanceof ComposeTask c) {
                n += c.bytes;
            }
        }
        return n;
    }

    /**
     * The heap held for the textures being composed.
     */
    private long heapHeld() {
        long n = 0;
        for (Handed h : handed) {
            if (h instanceof ComposeTask c) {
                n += c.heap;
            } else if (h instanceof DescribeTask d && d.then != null) {
                n += d.heap();
            }
        }
        // composed and not yet made the game's: their arrays are still on the heap
        for (Bands b : uploads) {
            n += b.task.heap;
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
     * Uploads one part of the texture wanted most of those composed ({@link Bands}): of those wanted the same, one
     * begun is done with first. In line all of it at once, as it is first drawn. One whose finish was forgotten or
     * whose packs were swapped is given back instead, and costs the frame nothing.
     */
    private void uploadOne(long now) {
        while (true) {
            Bands best = null;
            Rank bestRank = null;
            for (Bands b : uploads) {
                Rank rank = asked.rank(b.task.job.key(), now);
                int by = best == null ? -1 : rank.compareTo(bestRank);
                if (by < 0 || by == 0 && b.units > 0 && best.units == 0) {
                    best = b;
                    bestRank = rank;
                }
            }
            if (best == null) {
                return;
            }
            ComposeTask t = best.task;
            boolean sound = ComposeFiles.epoch().sound(t.epoch);
            if (current(t) && sound && !made.containsKey(t.job.key())) {
                uploadUnit(best, now);
                return;
            }
            if (current(t) && !sound) {
                // of packs swapped since it was received: read and composed again (unless read again already)
                data.remove(t.finish);
            }
            uploads.remove(best);
            dropped(t);
            best.close();
            back(t.job.key(), t, false);
        }
    }

    /**
     * A texture composed and not made the game's after all: its composing is counted as worked for nothing too,
     * where it was counted.
     */
    private static void dropped(ComposeTask t) {
        (ComposeService.INLINE ? Meter.RENDER : Meter.ELSEWHERE).add(Meter.Seg.DROPPED, t.nanos);
    }

    /**
     * A composed texture being made the game's a unit a frame ({@link #uploadOne}; in line all at once): its solid
     * texture, its glass, its specular map, each uploaded whole or, from {@link #BAND_FROM} pixels, a band of rows a
     * frame; then the finish's shapes, the first time any of its textures is made. It is registered, drawn and kept
     * only once every unit is done, in the frame of the last; until then the gun is drawn with its own texture, as
     * while it is composed.
     */
    private static final class Bands {
        /** The stages: a texture each, then the shapes; then all is done. */
        static final int SOLID = 0;
        static final int GLASS = 1;
        static final int SPECULAR = 2;
        static final int SHAPES = 3;
        static final int DONE = 4;

        final ComposeTask task;
        final boolean large;
        /** Each stage's image until its texture is made of it; null for one it has not. */
        final NativeImage[] images = new NativeImage[SHAPES];
        final DynamicTexture[] textures = new DynamicTexture[SHAPES];
        int stage;
        /** The next row to upload of a large one. */
        int row;
        /** How many units it took so far, a frame each. */
        int units;

        Bands(ComposeTask task) {
            this.task = task;
            Composer.Composed c = task.composed;
            this.large = !ComposeService.INLINE && (long) c.width() * c.height() >= BAND_FROM;
            // the images are this one's from here
            this.images[SOLID] = task.solid;
            this.images[GLASS] = task.glass;
            this.images[SPECULAR] = task.specular;
            task.solid = null;
            task.glass = null;
            task.specular = null;
        }

        /** The texture of the stage it is at, made of its image: whole, or with room for its bands. */
        void make(ResourceLocation original) {
            NativeImage image = images[stage];
            images[stage] = null;
            textures[stage] = texture(image, stage == SOLID
                    ? () -> large ? FinishTexture.inBands(image, original) : new FinishTexture(image, original)
                    : () -> large ? FinishTexture.Part.inBands(image) : new FinishTexture.Part(image));
        }

        /** Whether there is nothing to do at the stage it is at, one of a texture. */
        boolean without() {
            return textures[stage] == null && images[stage] == null;
        }

        /** Gives back what was made of it, never registered: textures, images and numbers. */
        void close() {
            for (int i = 0; i < SHAPES; i++) {
                if (textures[i] != null) {
                    textures[i].close();
                }
                closeImage(images[i]);
                images[i] = null;
            }
        }

        /** How many images are open for it. */
        int open() {
            int n = 0;
            for (int i = 0; i < SHAPES; i++) {
                n += textures[i] != null || images[i] != null ? 1 : 0;
            }
            return n;
        }
    }

    /**
     * One unit of a texture being made the game's ({@link Bands}), in line all of them; once the last is done, the
     * texture is the game's and kept.
     */
    private void uploadUnit(Bands b, long now) {
        ComposeTask t = b.task;
        Composer.Key key = t.job.key();
        b.units++;
        Composer.Composed c = t.composed;
        long started = Meter.RENDER.begin();
        lapAt = started;
        try {
            Composer.Description d = c.job().description();
            boolean did = false;
            while ((!did || ComposeService.INLINE) && b.stage < Bands.DONE) {
                if (b.stage == Bands.SHAPES) {
                    b.stage = Bands.DONE;
                    if (shapesLeft(key, d)) {
                        did = true;
                        shapeFrames = t.shapes;
                        try {
                            shapes(key.finish(), key.look(), d.shapes());
                        } finally {
                            shapeFrames = Map.of();
                        }
                    }
                } else if (b.without()) {
                    b.stage++;
                } else {
                    did = true;
                    if (b.textures[b.stage] == null) {
                        b.make(key.original());
                        if (!b.large) {
                            b.stage++;
                        }
                    } else if (uploadBand(b, b.textures[b.stage])) {
                        b.stage++;
                    }
                }
            }
            // what is left with nothing to do is skipped: registered in the frame of the last unit
            while (b.stage < Bands.SHAPES && b.without()) {
                b.stage++;
            }
            if (b.stage == Bands.SHAPES && !shapesLeft(key, d)) {
                b.stage = Bands.DONE;
            }
            lap(Meter.Seg.UPLOAD);
        } catch (RuntimeException e) {
            // making or uploading it failed: it costs that one finish and no more
            uploads.remove(b);
            b.close();
            report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
            made(key, NOTHING, now);
            metered(t, started);
            return;
        }
        if (b.stage < Bands.DONE) {
            Meter.RENDER.add(Meter.Seg.UNIT, System.nanoTime() - started);
            return;
        }
        uploads.remove(b);
        if (c.looseTiles() != null) {
            looseTiles.put(key.finish(), c.looseTiles());
        }
        Made found;
        shapeFrames = t.shapes;
        try {
            FinishTexture solid = (FinishTexture) b.textures[Bands.SOLID];
            if (b.textures[Bands.SPECULAR] != null) {
                // closed with it from here
                solid.withSpecular(b.textures[Bands.SPECULAR]);
            }
            found = registerMade(t, solid, b.textures[Bands.GLASS]);
            if (found.moving() != null && !ComposeService.INLINE) {
                // just painted as composed: painted again on the next turn of its clock, not in this frame
                found.moving().repainting.paintedAt(now);
            }
        } catch (RuntimeException e) {
            report(key.finish() + (key.lod() ? " (lod)" : ""), String.valueOf(e));
            found = NOTHING;
        } finally {
            shapeFrames = Map.of();
        }
        madeCount++;
        if (!key.lod()) {
            units.put(key.finish(), b.units);
            madeAs.put(key.finish(), madeCount);
        }
        made(key, found, now);
        if (found.drawn() != null && made.containsKey(key)) {
            remember(t, b.units);
        }
        metered(t, started);
    }

    /** A texture was made the game's (or failed to be): in line its composing is counted with it, once. */
    private static void metered(ComposeTask t, long started) {
        if (ComposeService.INLINE) {
            Meter.RENDER.composed(started, t.parts, t.timed, t.nanos);
        } else {
            Meter.RENDER.composed(started);
        }
    }

    /** Whether a texture being made the game's has its finish's shapes still to make. */
    private boolean shapesLeft(Composer.Key key, Composer.Description d) {
        return !key.lod() && !d.shapes().isEmpty() && !shapes.containsKey(key.finish());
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

    /**
     * Registers the textures of a texture uploaded: the gun's, and one of its glass alone when part of it is glass; on
     * failure they are given back.
     */
    private Made registerMade(ComposeTask t, DynamicTexture texture, @Nullable DynamicTexture glassTexture) {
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
                glass = new GunTextures.Glass(glassId, t.glassMap);
            }
            return registered(t, id, texture, glass, glassTexture);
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
        uploads.forEach(Bands::close);
        uploads.clear();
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
     * Whether TaCZ draws the gun from where the region's files name its texture, by which one is composed before the
     * gun is drawn ({@link #ahead}): where it does not, no more are. Counted always; said once for each place with
     * {@link #SAY_PLACES}.
     */
    private void checkPlace(Composer.Key key, RegionSource.Models models) {
        placesChecked++;
        String named = models.texture(key.lod());
        String drawn = key.original().toString();
        if (!drawn.equals(named)) {
            placesMissed++;
            String region = regionOf.get(key.finish());
            if (region != null) {
                elsewhereEither.add(region);
                if (!key.lod()) {
                    elsewhere.add(region);
                }
            }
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
     * textures registered and those it keeps; null when nothing. Every image open is one of a texture kept (its solid,
     * its glass or its specular map) or one let go of and not yet given back; every texture of {@code finish/<n>}
     * registered is one kept or let go of. Render thread.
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
        Predicate<ResourceLocation> finishes = id -> id.getNamespace().equals(TaczSpray.MOD_ID)
                && id.getPath().startsWith("finish/");
        long going = LaterReleases.waiting(finishes);
        // open with the textures they were made with, whoever has them
        long maps = kept.stream().filter(FinishTextures::hasMap).count()
                + LaterReleases.waiting(id -> finishes.test(id) && !kept.contains(id) && hasMap(id));
        long open = NativeImages.live();
        // composed and not yet textures; and those being composed, which may hold up to three each by now
        long held = 0;
        for (Bands b : uploads) {
            held += b.open();
        }
        long composing = 3L * (ahead() - uploads.size());
        StringBuilder out = new StringBuilder();
        long accounted = kept.size() + going + maps + held;
        if (open < accounted || open > accounted + composing) {
            out.append(open).append(" images open, ").append(kept.size()).append(" kept, ").append(going)
                    .append(" let go of, ").append(maps).append(" specular maps of theirs, ").append(held)
                    .append(" composed, up to ").append(composing).append(" being composed; ");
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

    private static boolean hasMap(ResourceLocation texture) {
        return dynamic(texture) instanceof FinishTexture painted && painted.specular() != null;
    }

    /**
     * Development: what is on its way to being a texture, each as "stage finish": {@code ask} asked for and not handed
     * over, {@code read} its finish being read, {@code queued} handed over to be composed and not begun, {@code
     * compose} being composed, {@code composed} done and not taken back, {@code wait} composed, {@code upload-due} a
     * texture of the game's with no row uploaded yet, {@code upload} with some, {@code glass-due} and {@code glass}
     * the same of its glass once the rest is whole, {@code specular-due} and {@code specular} of its specular map
     * after that, {@code shapes-due} with only its shapes left to make.
     */
    public List<String> underWay() {
        List<String> out = new ArrayList<>();
        for (Bands b : uploads) {
            boolean begun = b.row > 0;
            String at = switch (b.stage) {
                case Bands.SOLID -> begun ? "upload " : b.textures[Bands.SOLID] == null ? "wait " : "upload-due ";
                case Bands.GLASS -> begun ? "glass " : "glass-due ";
                case Bands.SPECULAR -> begun ? "specular " : "specular-due ";
                default -> "shapes-due ";
            };
            out.add(at + named(b.task.job.key()));
        }
        for (Handed h : handed) {
            Composer.Key key = h instanceof ComposeTask c ? c.job.key() : h instanceof DescribeTask d ? d.then : null;
            int at = h.progress;
            boolean reading = key == null || h instanceof DescribeTask d && at == 1 && d.described == null;
            String said = h.cancel ? "given-up " : reading ? at == 0 ? "read-due " : at == 1 ? "read " : "read-done "
                    : at == 0 ? "queued " : at == 1 ? "compose " : "composed ";
            out.add(said + (key == null ? h.finish : named(key)));
        }
        for (Reading r : toRead.waiting()) {
            out.add("ask " + r.finish());
        }
        for (Composer.Key key : asked.waiting()) {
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

    /** The same for composing: from now on each part of it is held that long, or until it is given up. */
    public void holdComposing(int ms) {
        ComposeService.heldMs = ms;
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
            switch (s.about()) {
                case TEXTURE -> report(s.what(), s.why());
                case SHAPE -> reportShape(s.finish(), s.what(), s.why());
                case MAP -> {
                    if (reported.add(s.what())) {
                        TaczSpray.LOG.warn("Painted guns whose specular map is {} have none under a shader pack: {}",
                                s.what(), s.why());
                    }
                }
            }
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

    /** {@link #registerMade}: the rest, once its textures are the game's. */
    private Made registered(ComposeTask t, ResourceLocation id, DynamicTexture texture,
                            @Nullable GunTextures.Glass glass, @Nullable DynamicTexture glassTexture) {
        Composer.Composed c = t.composed;
        Composer.Key key = c.job().key();
        Composer.Description d = c.job().description();
        // the items are inside the gun as it is seen close up; the low-detail model has no inside, nor shapes
        List<Inside> inside = key.lod() ? List.of() : d.inside();
        GunShapes added = key.lod() || d.shapes().isEmpty() ? null
                : shapes(key.finish(), key.look(), d.shapes()).orElse(null);
        Moving moving = t.moves == null ? null : new Moving(c, t.moves, texture, glassTexture);
        // what it takes: a gun pack may give its guns neither map
        FinishTexture maps = key.maps() && texture instanceof FinishTexture f ? f : null;
        boolean specular = maps != null && maps.specular() != null;
        boolean normal = maps != null && normal(maps);
        Made made = new Made(id, moving, new GunTextures.Drawn(id, glass, inside, resting(c), added),
                Composer.bytes(c.width(), c.height(), glass != null, moving != null, specular, normal));
        lap(Meter.Seg.EXTRAS);
        return made;
    }

    private static boolean normal(FinishTexture texture) {
        try {
            return texture.normal(Minecraft.getInstance().getResourceManager()) != null;
        } catch (RuntimeException e) {
            return true;   // the packs are being reloaded, and all of it is composed anew after
        }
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
        return image(width, height, image -> {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    image.setPixelRGBA(x, y, abgr(argb[y * width + x]));
                }
            }
        });
    }

    /** An image of the game's made for a texture ({@link NativeImages}), its pixels put there by {@code fill}. */
    private static NativeImage image(int width, int height, Consumer<NativeImage> fill) {
        NativeImage image;
        try {
            image = new NativeImage(width, height, false);
        } catch (IllegalStateException e) {
            throw new ComposeService.NoRoom(e);
        }
        NativeImages.opened();
        try {
            fill.accept(image);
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

    /** Gives a composed texture's textures back to the game, once this frame is drawn. */
    private void release(Made made) {
        given.clear();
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

    /** Whether the texture for a gun on a display block is ready, composing it if it may be; see {@link #OTHERS_MB}. */
    @Override
    public boolean ready(Finish finish, ResourceLocation original, boolean lod, double distanceSq) {
        // a gun on a display block is on nobody
        return compose(finish, original, lod, true, true, Rank.WORLD, distanceSq) != null;
    }

    /** Between frames: lets go of the textures over what is kept that have gone idle since one was last composed. */
    public void tidy() {
        long now = Util.getMillis();
        forgetGiven(now);
        evict(now);
        readsPutOff.tidy(now);
        readsShort.tidy(now);
        composingPutOff.tidy(now);
    }

    private void forgetGiven(long now) {
        given.clear();
        givenSince = now;
    }

    private void evict(long now) {
        for (Composer.Key key : budget.overflow(now)) {
            Made gone = made.remove(key);
            if (gone != null) {
                makings.remove(key);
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
        if (region != null && ClientRegions.get(region, priority(asking)) instanceof RegionSource.Pending) {
            throw RegionPending.NOW;
        }
        Optional<Composer.Head> head = heads.get(finish);
        if (head != null && head.isEmpty()) {
            data.put(finish, Optional.empty());
            return Optional.empty();
        }
        if (head != null && ClientRegions.get(head.get().region(), priority(asking)) instanceof RegionSource.Failed failed) {
            report(finish, failed.cause().toString());
            data.put(finish, Optional.empty());
            return Optional.empty();
        }
        long now = Util.getMillis();
        if (toRead.ask(new Reading(finish, look), asking, askingDistanceSq, now)) {
            newlyAsked = true;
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
        GunKeyTable.Named other = PackGuns.named(finish);
        if (other != null) {
            return PackGuns.source(finish, other, generation, lookGeneration, this::report);
        }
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
            return new Composer.Source(finish, look, Composer.Kind.SHIPPED, null, generation, lookGeneration);
        }
        return new Composer.Source(finish, look, Composer.Kind.PATTERN, null, generation, lookGeneration);
    }

    /**
     * Asks for the region a gun's finish paints, ahead of drawing it or more than as drawn (in the hand, revealed):
     * the first time, the finish is read (not its region). {@code holder} is the one the gun will be drawn for, so that
     * what is asked for is what will be drawn.
     */
    public void want(ItemStack gun, Holder holder, Rank rank) {
        Finish finish = LookResolver.of(gun, holder);
        if (finish == null) {
            return;
        }
        String region = regionOf.get(finish.id());
        if (region != null) {
            ClientRegions.want(region, priority(rank));
            return;
        }
        if (data.containsKey(finish.id())) {
            return;
        }
        // a full inventory of guns is not read in one tick: those not in a hand a few at a time
        if (!first(rank)) {
            if (readsLeft <= 0) {
                return;
            }
            readsLeft--;
        }
        asking = rank;
        askingDistanceSq = 0;
        try {
            data(finish.id(), finish.look());
        } catch (RegionPending e) {
            // asked for; the texture is once it is drawn
        }
    }

    /** The regions of the textures drawn of late or being composed ({@link RegionService#makeRoom}). */
    Set<String> regionsDrawn() {
        Set<String> out = new HashSet<>();
        for (Composer.Key key : budget.drawn(Util.getMillis())) {
            String region = regionOf.get(key.finish());
            if (region != null) {
                out.add(region);
            }
        }
        return out;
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
            TaczSpray.LOG.warn("Custom finish {}: {}", shown(finish), why);
        }
    }

    private void report(String what, String why) {
        // one of another gun pack's guns is said once for each reason, whichever looks it was to have
        GunKeyTable.Named other = PackGuns.named(finishIn(what));
        if (reported.add(other == null ? what : other.gun() + ": " + why)) {
            TaczSpray.LOG.warn("{} is drawn with the gun's own texture: {}", shown(what), why);
        }
    }

    /** What the log calls a finish, or something of one ({@code <finish> (...)}): not by a name only this client has. */
    private static String shown(String what) {
        String finish = finishIn(what);
        GunKeyTable.Named other = PackGuns.named(finish);
        return other == null ? what : other.gun().gun() + " " + other.look() + what.substring(finish.length());
    }

    private static String finishIn(String what) {
        int end = what.indexOf(' ');
        return end < 0 ? what : what.substring(0, end);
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
        elsewhere.remove(region);
        elsewhereEither.remove(region);
        if (finishes.isEmpty()) {
            return;
        }
        drop((finish, look) -> finishes.contains(finish));
        made.entrySet().removeIf(e -> {
            if (!finishes.contains(e.getKey().finish())) {
                return false;
            }
            makings.remove(e.getKey());
            release(e.getValue());
            return true;
        });
        budget.removeIf(key -> finishes.contains(key.finish()));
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
            makings.remove(e.getKey());
            release(e.getValue());
            return true;
        });
        budget.removeIf(key -> key.look().equals(look));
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
        uploads.removeIf(b -> {
            if (!which.test(b.task.finish, b.task.look)) {
                return false;
            }
            dropped(b.task);
            b.close();
            return true;
        });
        toRead.removeIf(r -> which.test(r.finish(), r.look()));
        asked.removeIf(k -> which.test(k.finish(), k.look()));
        carried.again(f -> which.test(f.id(), f.look()));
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
        made.values().forEach(this::release);
        made.clear();
        makings.clear();
        readTimes.clear();
        budget.clear();
        shapes.values().forEach(ready -> ready.shapes().ifPresent(GunShapes::release));
        shapes.clear();
        GunExtras.forget();
        data.clear();
        heads.clear();
        // the regions are the region service's: kept across reloads, and looked for again by it
        regionOf.clear();
        elsewhere.clear();
        elsewhereEither.clear();
        units.clear();
        reported.clear();
        placesSaid.clear();
        looseTiles.clear();
        tileSizes.clear();
    }
}
