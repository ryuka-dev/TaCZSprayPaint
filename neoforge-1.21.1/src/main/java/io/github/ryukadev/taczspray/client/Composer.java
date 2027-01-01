package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Layouts;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.Shape;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.Tiling;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Composes a painted gun's texture, from what a {@link Job} holds to the pixels and what goes with them
 * ({@link Composed}); making textures of the game's of them is not its part ({@link FinishTextures}). A job
 * is made whole when it is asked for: the finish's {@link Description} (no region in it), the region's {@link
 * RegionSource.Models}, where the gun's own texture is, the numbers the gun was painted with. What composing reads of
 * the game's resources (the gun's own texture, a finish's files, the textures its tiles take) it keeps in the {@link
 * ComposeCaches} it is given, each under everything it depends on; it touches nothing else that another part of the
 * mod or the game owns, and what it has to say is handed back ({@link Warnings}) for its caller to log. The result
 * depends on the job alone: not on when, nor on what was composed before.
 *
 * <p>A finish is read in two steps, as it always was: its {@link Head} (which region it paints) first, so that while
 * the region is being worked out no more than that is read; the rest when the region is ready.
 *
 * <p>One thread at a time for one {@link ComposeCaches}, and the same one throughout ({@link ComposeWorker}).
 */
final class Composer {
    private static final String DATA = "finishes/";

    private Composer() {
    }

    /**
     * What a composed texture is of: a finish on one model of one gun texture, worn as the gun is.
     *
     * @param solid whether glass is drawn as solid paint ({@link Layers#asPaint}): drawing glass has failed, or a
     *              shader pack is on and the player has see-through glass turned off there. Never set for the
     *              low-detail model, which is solid anyway
     * @param maps  whether its specular map is made with it ({@link FinishTexture#specular}): a shader pack is on that
     *              may ask for it, and asks only once, as the texture is first drawn
     * @param peeled whether all the paint that wear may take off is off: the painting open in the studio, for its
     *               painter to see what is under it. Of a picture only
     */
    record Key(String finish, String look, ResourceLocation original, boolean lod, long wear, int pattern,
               int wearNo, boolean solid, boolean maps, boolean peeled) {
    }

    /** Where a finish is read from. */
    enum Kind {
        /** One of the mod's patterns: its files, {@code taczspray:finishes/<finish>/}. */
        PATTERN,
        /** A server owner's (or a painting open in the studio standing in for it): the look the server sent. */
        CUSTOM,
        /** One painted by hand that comes with the mod. */
        SHIPPED
    }

    /**
     * Which finish to read, from what, as of when.
     *
     * @param content        the look as the studio or the server sent it; null for one of the patterns, and for one
     *                       painted by hand that comes with the mod, which is read with the rest of the finish
     * @param generation     how many times everything was forgotten (new resources, new finishes from the server)
     * @param lookGeneration how many times this look was forgotten (saved in the studio, sent again by the server)
     */
    record Source(String finish, String look, Kind kind, @Nullable CustomLook content, long generation,
                  long lookGeneration, @Nullable OnPack pack) {
        /** Of a finish on one of the guns the mod has finishes for. */
        Source(String finish, String look, Kind kind, @Nullable CustomLook content, long generation,
               long lookGeneration) {
            this(finish, look, kind, content, generation, lookGeneration, null);
        }

        /** What a pattern is laid out by: the same for the same finish on every client. */
        int seed() {
            return SkinAlgo.strHash(pack == null ? finish : pack.seed());
        }
    }

    /**
     * A finish on a gun the mod has none of its own for ({@link PackGuns}): what its name and its files say of any
     * other finish is said here.
     *
     * @param region the region it paints
     * @param files  the finish whose files hold the pattern, for one of the mod's patterns; null for a server's look
     * @param seed   what the pattern is laid out by, the finish's name being this client's own
     */
    record OnPack(String region, @Nullable String files, String seed) {
    }

    /**
     * What a finish's files say before its region is needed: the region it paints, as one of the patterns' {@code
     * finish.json} names it, or the mod's {@code finishes/regions.json} for a look's gun and cover.
     *
     * @param json a pattern's {@code finish.json}, read and never changed; null for a look
     * @param gun  the gun a look is on; null for a pattern
     */
    record Head(Source source, String region, @Nullable JsonObject json, @Nullable String gun) {
    }

    /**
     * One finish as its files or its look say, with nothing of its region in it: whether its picture lands on this
     * gun, and its far picture, depend on the region and are worked out for each job from the job's models.
     *
     * @param picture   a finish painted by hand: its picture; null for a pattern
     * @param far       the picture painted for the low-detail model, as the look has it; null for none
     * @param glass     how see-through a pattern's paint is, 0 for solid
     * @param inside    the items drawn inside the gun, none for a gun without
     * @param reactions what the finish does of its own when its gun is inspected, and how far its paint is lit
     *                  meanwhile
     * @param tilings   a painted finish's tiles; none for a finish without
     * @param own       for each of them that is a picture of the finish's own, its frames as they came with it; null
     *                  for a texture of the game's, and for frames that did not read
     * @param shapes    a painted finish's shapes; none for a finish without
     */
    record Description(Head head, int[] tile, int tileSize, double pixel, double lodPixel, List<SkinAlgo.Effect> anim,
                       boolean side, FinishTexture.Material material, @Nullable Picture picture,
                       @Nullable Picture far, int glass, List<Inside> inside, Reactions reactions,
                       List<Tiling> tilings, @Nullable TilingFrames[] own, List<Shape> shapes) {
    }

    /**
     * One texture to compose, whole: nothing in it changes, and nothing else is read to compose it but the
     * resources, as of {@code generation}.
     *
     * @param wear       how worn the gun is ({@code key.wear} as a number)
     * @param models     the region the finish paints, as it was when the job was made
     * @param generation as {@link Source#generation}: what the caches kept of another is not used
     * @param epoch      the resource epoch the description was read in: composed only in that one
     */
    record Job(Key key, double wear, Description description, RegionSource.Models models, long generation,
               long epoch) {
    }

    /**
     * A texture composed.
     *
     * @param prepared   the painted samples, worn
     * @param argb       the composed pixels, glass and all, {@code width} by {@code height}
     * @param times      how many times the gun's own texture was drawn up
     * @param showing    the texels where the paint shows
     * @param see        how see-through each texel is, or null when all of it is solid
     * @param placed     the near picture's tiles laid on it; null for none (and on the low-detail model)
     * @param looseTiles for a painted finish with tiles, how many pixels each marks on parts this mod does not know;
     *                   null otherwise
     * @param solid      the solid layer, {@code argb} itself when nothing is see-through
     * @param over       the glass layer, or null when no texel of it is glass that shows
     * @param ownMap     the gun's own specular map, {pixels as ARGB row by row, {width, height}}, to make the texture's
     *                   of; null where none is wanted ({@code key.maps}), or the gun pack has none
     */
    record Composed(Job job, SkinAlgo.Prepared prepared, int[] argb, int width, int height, int times,
                    BitSet showing, @Nullable byte[] see, @Nullable TilingFrames.Placed[] placed,
                    @Nullable int[] looseTiles, int[] solid, @Nullable int[] over, @Nullable int[][] ownMap) {
        /** Its specular map, put into {@code to}; only where there is one to make it of. */
        void specular(FinishTexture.Pixels to) {
            FinishTexture.specular(ownMap[0], ownMap[1][0], ownMap[1][1], width, height, showing,
                    job.description().material(), to);
        }

        /** The same without the gun's own map, once its own is made of it: a large one is not held until all is uploaded. */
        Composed withoutOwnMap() {
            return new Composed(job, prepared, argb, width, height, times, showing, see, placed, looseTiles, solid,
                    over, null);
        }
    }

    /**
     * Where a timed piece of composing has got to ({@link Meter#part}): the caller's meter, the caller's clock. Between
     * parts is where composing may be stopped, and within a long one ({@link #wanted}): either may throw {@link Stop},
     * which goes through all the way out.
     */
    interface Laps {
        void lap(Meter.Seg seg);

        /**
         * Within a part that may take long, again and again: throws {@link Stop#NOW} when what is composed is no longer
         * wanted.
         */
        default void wanted() {
        }
    }

    /** Thrown by a lap to stop composing: nothing of it is used, nor said. */
    static final class Stop extends RuntimeException {
        static final Stop NOW = new Stop();
        /** Given up for something wanted more, to be composed again after it. */
        static final Stop GIVE_WAY = new Stop();

        private Stop() {
            super("stopped", null, false, false);
        }
    }

    /** What something composing has to say is about. */
    enum About {
        /** A finish (or a part named in {@code what}) drawn with the gun's own texture. */
        TEXTURE,
        /** One of a finish's shapes or its far picture, not drawn as it should be. */
        SHAPE,
        /** A gun's own specular map, for want of which painted guns have none. */
        MAP
    }

    /** What composing has to say, in order, for the caller to log once each. */
    static final class Warnings {
        record Said(About about, String finish, String what, String why) {
        }

        private final List<Said> said = new ArrayList<>();

        /** {@code what} is drawn with the gun's own texture, for this reason. */
        void report(String what, String why) {
            said.add(new Said(About.TEXTURE, what, what, why));
        }

        /** One of a finish's shapes, or its far picture, is not drawn, or not as it should be. */
        void reportShape(String finish, String what, String why) {
            said.add(new Said(About.SHAPE, finish, what, why));
        }

        /** A gun's own specular map does not read, for this reason. */
        void reportMap(ResourceLocation map, String why) {
            said.add(new Said(About.MAP, map.toString(), map.toString(), why));
        }

        /** What was said since the last call, in order; then nothing. */
        List<Said> take() {
            if (said.isEmpty()) {
                return List.of();
            }
            List<Said> out = List.copyOf(said);
            said.clear();
            return out;
        }
    }

    // ---- reading a finish

    /**
     * What a finish's files say of the region it paints, read the first time and kept for the source; empty when
     * the finish cannot be read (said why).
     */
    static Optional<Head> head(Source source, ComposeCaches caches, Warnings said) {
        if (!caches.at(source.generation())) {
            throw ComposeWorker.Stale.NOW;
        }
        ComposeCaches.Read read = caches.read(source);
        if (read.head == null) {
            read.head = source.kind() == Kind.PATTERN ? patternHead(source, said) : lookHead(source, caches, said);
        }
        return read.head;
    }

    /**
     * The rest of a finish, read the first time its region is ready and kept for the source; empty when it cannot be
     * read (said why).
     */
    static Optional<Description> describe(Head head, ComposeCaches caches, Warnings said) {
        Source source = head.source();
        if (!caches.at(source.generation())) {
            throw ComposeWorker.Stale.NOW;
        }
        ComposeCaches.Read read = caches.read(source);
        if (read.description == null) {
            read.description = source.kind() == Kind.PATTERN ? patternDescription(head, said)
                    : lookDescription(head, said);
        }
        return read.description;
    }

    private static Optional<Head> patternHead(Source source, Warnings said) {
        String finish = source.finish();
        String dir = patternDir(source);
        try {
            byte[] meta = ComposeFiles.read(TaczSpray.id(dir + "finish.json"), ComposeFiles.JSON_BYTES);
            if (meta == null) {
                said.report(finish, "no " + TaczSpray.MOD_ID + ":" + dir + "finish.json");
                return Optional.empty();
            }
            JsonObject json = json(meta);
            if (json.get("v").getAsInt() != 1) {
                said.report(finish, "finish.json version " + json.get("v") + " is newer than this mod reads");
                return Optional.empty();
            }
            if (source.pack() != null) {
                return Optional.of(new Head(source, source.pack().region(), json, null));
            }
            // the region every finish on that gun and cover paints (first, so that a finish whose region is being worked
            // out reads no more than its finish.json until it is ready)
            if (!json.has("texels")) {
                said.report(finish, "finish.json names no region (\"texels\"); a finish's own texel files are no longer "
                        + "read");
                return Optional.empty();
            }
            String from = texelsFor(json.get("texels"));
            if (!from.matches("[a-z0-9_]+")) {
                throw new IOException("bad texels directory " + from);
            }
            return Optional.of(new Head(source, from, json, null));
        } catch (ResourceUnavailable | ComposeFiles.Swapping e) {
            // not read just now: read again later, nothing said or kept
            throw e;
        } catch (IOException | RuntimeException e) {
            said.report(finish, e.toString());
            return Optional.empty();
        }
    }

    /** Where a pattern's files are: under the finish's own name, unless it is on a gun the mod has none for. */
    private static String patternDir(Source source) {
        return DATA + (source.pack() == null ? source.finish() : source.pack().files()) + "/";
    }

    private static Optional<Description> patternDescription(Head head, Warnings said) {
        String finish = head.source().finish();
        String dir = patternDir(head.source());
        JsonObject json = head.json();
        try {
            int[][] tile = readImage(TaczSpray.id(dir + "pattern.png"), ComposeFiles.PATTERN_BYTES)
                    .orElseThrow(() -> new IOException("no pattern.png"));
            return Optional.of(new Description(head, tile[0], tile[1][0], json.get("pixel").getAsDouble(),
                    json.get("lod_pixel").getAsDouble(), anim(json),
                    json.has("projection") && "side".equals(json.get("projection").getAsString()), material(json),
                    null, null, CustomFinish.glass(json), List.of(), Reactions.NONE, List.of(), null, List.of()));
        } catch (ResourceUnavailable | ComposeFiles.Swapping e) {
            // not read just now: read again later, nothing said or kept
            throw e;
        } catch (IOException | RuntimeException e) {
            said.report(finish, e.toString());
            return Optional.empty();
        }
    }

    /** The look a source is of; null for one of the mod's own that does not read. Read here, the first time. */
    @Nullable
    private static CustomLook content(Source source) {
        return source.kind() == Kind.SHIPPED ? Paintings.shipped().content(source.look()).orElse(null)
                : source.content();
    }

    /**
     * {@code look} on the gun the finish's name begins with: the region the mod's {@code finishes/regions.json} gives
     * for that gun and the look's cover.
     */
    private static Optional<Head> lookHead(Source source, ComposeCaches caches, Warnings said) {
        String finish = source.finish();
        String look = source.look();
        CustomLook c = content(source);
        if (c == null) {
            said.report(finish, "the mod's painted finish " + look + " did not read");
            return Optional.empty();
        }
        if (source.pack() != null) {
            if (c.picture() != null) {
                said.report(finish, look + " is painted for one gun, and this is another");
                return Optional.empty();
            }
            return Optional.of(new Head(source, source.pack().region(), null, null));
        }
        String suffix = "_" + look;
        if (!finish.endsWith(suffix)) {
            said.report(finish, "not a finish of " + look);
            return Optional.empty();
        }
        String gun = finish.substring(0, finish.length() - suffix.length());
        try {
            if (caches.regions == null) {
                byte[] r = ComposeFiles.read(TaczSpray.id(DATA + "regions.json"), ComposeFiles.JSON_BYTES);
                if (r == null) {
                    throw new IOException("no " + DATA + "regions.json");
                }
                caches.regions = json(r);
            }
            JsonObject of = caches.regions.getAsJsonObject(gun);
            if (of == null) {
                said.report(finish, "no finishes of ours on " + gun + ", so nowhere to paint it");
                return Optional.empty();
            }
            String from = texelsFor(of.get(c.full() ? "full" : "shell"));
            if (!from.matches("[a-z0-9_]+")) {
                throw new IOException("bad texels directory " + from);
            }
            return Optional.of(new Head(source, from, null, gun));
        } catch (ResourceUnavailable | ComposeFiles.Swapping e) {
            // not read just now: read again later, nothing said or kept
            throw e;
        } catch (IOException | RuntimeException e) {
            said.report(finish, e.toString());
            return Optional.empty();
        }
    }

    /** {@code look} looking as its content holds it, whatever the content itself is named. */
    private static Optional<Description> lookDescription(Head head, Warnings said) {
        String finish = head.source().finish();
        CustomLook c = content(head.source());
        try {
            Picture picture = c.picture();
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
            return Optional.of(new Description(head, tile, c.size(), c.pixel(), c.pixel(), anim, c.side(), material,
                    picture, picture == null ? null : c.far(), c.glass(), picture == null ? List.of() : c.inside(),
                    c.reactions(), tilings, ownFrames(finish, tilings, said), added));
        } catch (RuntimeException e) {
            said.report(finish, e.toString());
            return Optional.empty();
        }
    }

    /**
     * The frames of each tile that is a picture of the finish's own, as they came with it, in the tile's colours;
     * null for a texture of the game's, and for frames that do not read (that tile then shows as painted).
     */
    @Nullable
    private static TilingFrames[] ownFrames(String finish, List<Tiling> tilings, Warnings said) {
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
                said.report(finish + " (" + tiling.texture() + ")", e.toString());
            }
        }
        return own;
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

    // ---- composing

    /**
     * The texture of a job; null when it cannot be composed (said why): the finish has no texels for that model, the
     * gun's texture does not read or is of another size than the region's, a picture does not land on this gun or
     * fails, the region's texels do not fit.
     */
    @Nullable
    static Composed compose(Job job, ComposeCaches caches, Warnings said, Laps laps) {
        if (!caches.at(job.generation())) {
            throw ComposeWorker.Stale.NOW;
        }
        Key key = job.key();
        Description d = job.description();
        RegionSource.Models region = job.models();
        String finish = key.finish();
        Picture far = null;
        if (d.picture() != null) {
            // whether a painting fits is the paper's to say, not the layout's name: a painting for another TaCZ
            // release's layout fits wherever the gun is laid out the same way
            String gun = d.head().gun();
            String from = d.head().region();
            try {
                if (!laidOut(caches, said, finish, gun, d.picture(), region.layout().near(), from, region.main())) {
                    return null;
                }
                far = farLaidOut(caches, said, finish, gun, d.picture().layout(), d.far(), region.layout().far(),
                        from, region.lod());
            } catch (RuntimeException e) {
                // whatever the list of layouts does: it costs that one finish and no more
                said.report(finish + (key.lod() ? " (lod)" : ""), String.valueOf(e));
                return null;
            }
        }
        SkinTexels texels = key.lod() ? region.lod() : d.picture() != null ? region.painted() : region.main();
        if (texels == null) {
            said.report(finish + (key.lod() ? " (lod)" : ""), "the finish has no texels for this model");
            return null;
        }
        Optional<int[][]> base = base(key.original(), texels, caches, said);
        if (base.isEmpty()) {
            return null;
        }
        int width = base.get()[1][0];
        int height = base.get()[1][1];
        if (width != texels.width || height != texels.height) {
            said.report(finish, "texture " + key.original() + " is " + width + "x" + height
                    + ", the finish was made for " + texels.width + "x" + texels.height);
            return null;
        }
        int[][] ownMap = key.maps() ? specular(key.original(), caches, said).orElse(null) : null;
        laps.lap(Meter.Seg.READ);
        try {
            return d.picture() != null
                    ? painted(job, far, caches, laps, texels, base.get()[0], width, height, ownMap)
                    : pattern(job, caches.work, laps, texels, base.get()[0], width, height, ownMap);
        } catch (ResourceUnavailable | ComposeFiles.Swapping | Stop e) {
            // not read just now: read again later, nothing said or kept
            throw e;
        } catch (RuntimeException e) {
            // whatever a picture a server sent does to the composing, or texels a resource pack or the region cache
            // gave that do not fit: it costs that one finish and no more
            said.report(finish + (key.lod() ? " (lod)" : ""), String.valueOf(e));
            return null;
        } finally {
            caches.work.settle();
        }
    }

    private static Composed pattern(Job job, SkinAlgo.Work work, Laps laps, SkinTexels texels, int[] base, int width,
                                    int height, @Nullable int[][] ownMap) {
        Key key = job.key();
        Description d = job.description();
        // the gun's texture drawn up n times: the paint in samples of about a quarter of a model unit, the rest of
        // the gun as it was; TaCZ takes a texture's coordinates as fractions, so a larger one fits the same model
        int n = texels.scale;
        SkinAlgo.Prepared prepared = SkinAlgo.prepare(base, width, texels.expand(), texels.texelSize / n,
                d.tileSize(), key.lod() ? d.lodPixel() : d.pixel(), d.head().source().seed(), job.wear(),
                key.pattern(), key.wearNo(), d.side(), work);
        laps.lap(Meter.Seg.PREPARE);
        int[] argb = SkinAlgo.drawUp(base, width, height, n);
        laps.lap(Meter.Seg.DRAW_UP);
        SkinAlgo.paint(prepared, d.tile(), d.tileSize(), null, argb);
        // the low-detail model is solid, and so is everything when glass is paint (Layers.asPaint)
        byte[] see = d.glass() == Layers.SOLID || key.lod() || key.solid() ? null
                : Layers.see(prepared, d.glass(), width * n, height * n);
        BitSet showing = paintShowing(prepared);
        laps.lap(Meter.Seg.PAINT);
        return composed(job, prepared, argb, width * n, height * n, n, showing, see, null, null, ownMap);
    }

    /**
     * A painted finish's texture for one model of the gun. The full-detail model is drawn up as finely as the
     * picture or the gun's own samples, whichever is finer, and also shows what the picture paints outside the texels
     * this mod knows; the low-detail one takes its colours from the full-detail one by place.
     *
     * @param farOf the picture painted for the low-detail model, where it lands here; null for none
     * @throws IllegalArgumentException when the picture does not fit the gun's texture
     */
    static Composed painted(Job job, @Nullable Picture farOf, ComposeCaches caches, Laps laps,
                            SkinTexels texels, int[] base, int width, int height, @Nullable int[][] ownMap) {
        Key key = job.key();
        Description d = job.description();
        Picture of = d.picture();
        ComposeCaches.Unpacked painted = caches.unpacked(key.finish(), of);
        int n;
        SkinTexels.Samples samples;
        int[] picture;
        byte[] readiness;
        // what shows where the paint is off: always of the picture that says where it comes off, unless the far
        // picture has one of its own
        int[] under;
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
            under = painted.near.under();
            pictureWidth = of.width();
            lit = painted.near.lit();
            if (painted.near.tiling() != null) {
                tiling = painted.near.tiling();
                tilingShade = painted.near.shade();
                placed = placed(caches, painted, d, of, width, height);
            }
        } else if (farOf != null) {
            // painted for the low-detail model: nothing is carried over but, when it has no marks of its own, where
            // the paint comes off, so that a gun worn in the hand is worn at a distance too, and then what shows there
            int times = Picture.times(farOf.width(), farOf.height(), width, height);
            n = Math.max(texels.scale, times);
            samples = texels.expand(n);
            Picture.Pixels farOwn = painted.farOwn(farOf);
            picture = farOwn.argb();
            pictureWidth = farOf.width();
            readiness = farOwn.readiness();
            under = farOwn.under();
            if (readiness == null && painted.near.readiness() != null) {
                SkinAlgo.Carried carried = carried(caches, painted, job, laps, of, samples, n, height, texels);
                SkinAlgo.Worn worn = SkinAlgo.coarser(carried.readiness(), carried.under(), width * n, n / times);
                readiness = worn.readiness();
                if (under == null) {
                    under = worn.under();
                }
            }
        } else {
            n = texels.scale;
            samples = texels.expand(n);
            // carried over as the paint rests: a lamp that is on is on at a distance
            SkinAlgo.Carried carried = carried(caches, painted, job, laps, of, samples, n, height, texels);
            picture = carried.argb();
            readiness = carried.readiness();
            under = carried.under();
            pictureWidth = width * n;
        }
        // worn as a pattern on this gun is, however finely the picture is drawn
        SkinAlgo.Prepared prepared = SkinAlgo.preparePicture(base, samples, texels.texelSize / texels.scale, picture,
                pictureWidth, readiness, under, lit, tiling, tilingShade, d.head().source().seed(), job.wear(),
                key.wearNo(), key.peeled(), caches.work);
        laps.lap(Meter.Seg.PREPARE);
        int[] argb = SkinAlgo.drawUp(base, width, height, n);
        laps.lap(Meter.Seg.DRAW_UP);
        TilingFrames.Frame[] firsts = placed == null ? null : TilingFrames.first(placed);
        SkinAlgo.paint(prepared, d.tile(), d.tileSize(), null, rest, firsts, argb);
        BitSet showing = paintShowing(prepared);
        int[] looseTiles = null;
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
                looseTiles = TilingFrames.loose(loose[0], width * n, tiling, pictureWidth, d.tilings().size());
            }
        }
        byte[] see = null;
        if (!key.lod() && painted.near.see() != null) {
            see = Layers.see(samples, prepared, painted.near.see(), of.width(), width * n, height * n);
            if (key.solid()) {
                see = Layers.withoutGlass(see);
            }
        }
        laps.lap(Meter.Seg.PAINT);
        return composed(job, prepared, argb, width * n, height * n, n, showing, see, placed, looseTiles, ownMap);
    }

    /** What was composed, with its solid and glass layers apart. */
    private static Composed composed(Job job, SkinAlgo.Prepared prepared, int[] argb, int width, int height,
                                     int times, BitSet showing, @Nullable byte[] see,
                                     @Nullable TilingFrames.Placed[] placed, @Nullable int[] looseTiles,
                                     @Nullable int[][] ownMap) {
        int[] solid = Layers.solid(argb, see);
        int[] over = Layers.glass(argb, see);
        return new Composed(job, prepared, argb, width, height, times, showing, see, placed, looseTiles, solid, over,
                ownMap);
    }

    /**
     * The near picture's tiles laid on it: each from the top left corner of the pixels it takes, at the scale it
     * says. One whose texture does not read shows as painted.
     */
    private static TilingFrames.Placed[] placed(ComposeCaches caches, ComposeCaches.Unpacked painted, Description d,
                                                Picture of, int gunWidth, int gunHeight) {
        TilingFrames[] frames = new TilingFrames[d.tilings().size()];
        for (int t = 0; t < frames.length; t++) {
            Tiling tiling = d.tilings().get(t);
            frames[t] = !tiling.game() ? d.own()[t] : caches.tilingTextures.of(tiling.texture(), tiling.colours());
        }
        return TilingFrames.place(painted.near.tiling(), of.width(), d.tilings(), frames,
                Picture.times(of.width(), of.height(), gunWidth, gunHeight));
    }

    /**
     * The near picture as it rests: lit as far as it rests, its tiles, when it has any, at their first frames.
     */
    private static int[] resting(ComposeCaches caches, ComposeCaches.Unpacked painted, Description d, Picture of,
                                 int gunWidth, int gunHeight) {
        if (painted.near.tiling() == null) {
            return painted.near.shown(d.reactions().lit());
        }
        return TilingFrames.resting(painted.near, d.reactions().lit(),
                TilingFrames.first(placed(caches, painted, d, of, gunWidth, gunHeight)));
    }

    /**
     * The near picture carried to the low-detail model's texture drawn up {@code n} times, worked out once for that
     * fineness, those texels and that description (the tiles' frames are the caches', and go with their generation).
     */
    static SkinAlgo.Carried carried(ComposeCaches caches, ComposeCaches.Unpacked painted, Job job, Laps laps,
                                    Picture of, SkinTexels.Samples samples, int n, int height, SkinTexels texels) {
        Description d = job.description();
        SkinTexels main = job.models().main();
        SkinAlgo.Carried far = painted.carried(main, texels, d, n);
        if (far == null) {
            if (main == null) {
                throw new IllegalArgumentException("no full-detail texels to carry the picture over from");
            }
            int fine = Math.max(main.scale, Picture.times(of.width(), of.height(), main.width, main.height));
            try {
                far = SkinAlgo.farPicture(main.expand(fine), resting(caches, painted, d, of, main.width, main.height),
                        of.width(), painted.near.readiness(), painted.near.under(), samples, height * n,
                        texels.texelSize / n, laps::wanted);
            } catch (SkinAlgo.TooThick e) {
                // it takes long to find out, and is so however worn: not looked for again for the finish's other wears
                painted.carry(main, texels, d, n, null, e);
                throw e;
            }
            painted.carry(main, texels, d, n, far, null);
        }
        return far;
    }

    /**
     * The texels where the paint shows, its second layer with it (it is of the finish's material as well): painted,
     * not worn down to the gun, not hidden under another part.
     */
    private static BitSet paintShowing(SkinAlgo.Prepared p) {
        BitSet out = new BitSet();
        for (int k = 0; k < p.n; k++) {
            if (!p.hidden[k] && (!p.chipped[k] || p.under != null && p.under[k])) {
                out.set(p.at[k]);
            }
        }
        return out;
    }

    // ---- how large

    /**
     * How many pixels the texture a key of this finish composes has, at most, before composing it and without
     * reading or unpacking anything: drawn up as finely as composing may draw it. 0 where nothing would be composed.
     */
    static long pixels(Key key, Description d, RegionSource.Models region) {
        SkinTexels texels = key.lod() ? region.lod() : d.picture() != null ? region.painted() : region.main();
        if (texels == null) {
            return 0;
        }
        long n = texels.scale;
        try {
            Picture of = !key.lod() ? d.picture() : d.far();
            if (of != null) {
                n = Math.max(n, Picture.times(of.width(), of.height(), texels.width, texels.height));
            }
        } catch (IllegalArgumentException e) {
            // composing says why it does not fit
        }
        return (long) texels.width * texels.height * n * n;
    }

    /**
     * About how many bytes a composed texture takes: the image kept in memory and its copy on the graphics card, as
     * much again for the glass and for the specular map, the gun's normal map on the graphics card, and a moving
     * one's colours.
     */
    static long bytes(int width, int height, boolean glass, boolean moving, boolean specular, boolean normal) {
        long one = 4L * width * height;
        long copies = 2 + (glass ? 2 : 0) + (specular ? 2 : 0) + (normal ? 1 : 0) + (moving ? 1 : 0);
        return one * copies;
    }

    /**
     * {@link #bytes} at most, for so many pixels ({@link #pixels}), without reading or unpacking anything: a picture is
     * taken to have glass, and to move where it has any tile; a gun to have both maps ({@link Key#maps}).
     */
    static long atMost(Key key, Description d, long pixels) {
        boolean near = !key.lod();
        boolean glass = near && (d.picture() != null || d.glass() != Layers.SOLID && !key.solid());
        boolean moving = near && (!d.anim().isEmpty() || d.reactions().lights() || !d.tilings().isEmpty());
        return pixels * bytes(1, 1, glass, moving, key.maps(), key.maps());
    }

    /**
     * About what the texture a key of this finish composes will take ({@link #bytes}), before composing it: drawn up
     * as finely as composing would draw it, with glass and moving as it would have them. To hold room for it. Reads
     * the picture and the tiles' textures it needs (kept, as composing would); 0 where nothing would be composed.
     */
    static long estimate(Key key, Description d, RegionSource.Models region, ComposeCaches caches) {
        SkinTexels texels = key.lod() ? region.lod() : d.picture() != null ? region.painted() : region.main();
        if (texels == null) {
            return 0;
        }
        int width = texels.width;
        int height = texels.height;
        int n = texels.scale;
        boolean glass;
        boolean tilesMove = false;
        Picture of = d.picture();
        if (of == null) {
            glass = d.glass() != Layers.SOLID && !key.lod() && !key.solid();
        } else {
            glass = false;
            try {
                if (!key.lod()) {
                    n = Math.max(n, Picture.times(of.width(), of.height(), width, height));
                    Picture.Pixels near = caches.unpacked(key.finish(), of).near;
                    glass = near.see() != null;
                    tilesMove = near.tiling() != null && tilesMove(caches, d);
                } else if (d.far() != null) {
                    n = Math.max(n, Picture.times(d.far().width(), d.far().height(), width, height));
                }
            } catch (ResourceUnavailable | ComposeFiles.Swapping e) {
                throw e;
            } catch (RuntimeException e) {
                // one that does not unpack or fit is not composed either
                return 0;
            }
        }
        boolean moving = !key.lod() && (!d.anim().isEmpty() || d.reactions().lights() || tilesMove);
        return bytes(width * n, height * n, glass, moving, key.maps(), key.maps());
    }

    /** Whether any of a finish's tiles has more than one frame. */
    private static boolean tilesMove(ComposeCaches caches, Description d) {
        for (int t = 0; t < d.tilings().size(); t++) {
            Tiling tiling = d.tilings().get(t);
            TilingFrames frames = !tiling.game() ? d.own()[t]
                    : caches.tilingTextures.of(tiling.texture(), tiling.colours());
            if (frames != null && frames.moves()) {
                return true;
            }
        }
        return false;
    }

    // ---- where a picture lands

    /**
     * Whether a finish lands on the gun here: a pattern does anywhere, a picture where {@link #laidOut} says (said
     * why not). Anything this or {@link #farLaidOut} throws costs that one finish and no more.
     */
    static boolean lands(Description d, RegionSource.Models region, ComposeCaches caches, Warnings said) {
        if (d.picture() == null) {
            return true;
        }
        String finish = d.head().source().finish();
        try {
            if (!laidOut(caches, said, finish, d.head().gun(), d.picture(), region.layout().near(),
                    d.head().region(), region.main())) {
                return false;
            }
            // whether its own far picture lands is the far model's alone, but a failure to say costs the finish
            farLaidOut(caches, said, finish, d.head().gun(), d.picture().layout(), d.far(), region.layout().far(),
                    d.head().region(), region.lod());
            return true;
        } catch (RuntimeException e) {
            said.report(finish, String.valueOf(e));
            return false;
        }
    }

    /**
     * Whether a picture lands where it was painted on the gun here, as {@link Layouts#fit} rules on the gun's near
     * model in the gun packs the game has, and is of a size the gun's texture here takes. Says why not.
     *
     * @param key   the gun's near {@link io.github.ryukadev.taczspray.region.LayoutKey} as its region was worked out
     * @param here  the gun's layout on this TaCZ release
     * @param model the near model's texels, for the size of its texture; null where it has none
     */
    private static boolean laidOut(ComposeCaches caches, Warnings said, String finish, String gun, Picture picture,
                                   String key, String here, @Nullable SkinTexels model) {
        Layouts.Fit fit;
        try {
            fit = caches.layouts().fitNear(picture.layout(), picture.paper(), key, here);
        } catch (IOException e) {
            said.report(finish, "the mod's list of layouts does not read: " + e.getMessage());
            return false;
        }
        String why = fit == Layouts.Fit.TAKES ? sizeOff(picture, model)
                : whyNot(caches, fit, "the texture of " + gun, picture.layout(), "the painting would land in the wrong "
                + "places", "paint it again on this release");
        if (why != null) {
            said.report(finish, why);
            return false;
        }
        return true;
    }

    /**
     * The picture painted for the gun's far model, where it lands where it was painted on the far model here (as
     * {@link Layouts#fit} rules) and is of a size its texture takes; null where it would not, and the painting is then
     * carried over to the far model as for a finish without one. Says why.
     *
     * @param key   the gun's far {@link io.github.ryukadev.taczspray.region.LayoutKey}; null where it has no far model
     * @param here  the gun's layout on this TaCZ release
     * @param model the far model's texels, for the size of its texture; null where it has none
     */
    @Nullable
    private static Picture farLaidOut(ComposeCaches caches, Warnings said, String finish, String gun, String layout,
                                      @Nullable Picture far, @Nullable String key, String here,
                                      @Nullable SkinTexels model) {
        if (far == null || key == null) {
            return far;
        }
        Layouts.Fit fit;
        try {
            fit = caches.layouts().fitFar(layout, far.paper(), key, here);
        } catch (IOException e) {
            said.reportShape(finish, "far", "the mod's list of layouts does not read: " + e.getMessage());
            return null;
        }
        String why = fit == Layouts.Fit.TAKES ? sizeOff(far, model)
                : whyNot(caches, fit, "the far model's texture of " + gun, layout, "far.png is not drawn",
                "paint far.png again on this release, or take it out");
        if (why == null) {
            return far;
        }
        said.reportShape(finish, "far", why + "; the painting is carried over to the far model");
        return null;
    }

    /**
     * Why a picture does not land where it was painted, for the log: {@code what} is laid out otherwise here, and
     * what to do about it, which depends on why.
     *
     * @param so    what follows from it
     * @param again what to do where TaCZ itself changed the model
     */
    private static String whyNot(ComposeCaches caches, Layouts.Fit fit, String what, String layout, String so,
                                 String again) {
        String tacz;
        try {
            tacz = caches.layouts().tacz();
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

    // ---- the game's images

    /**
     * A gun's own texture, read once and kept ({@link ComposeCaches#bases}).
     *
     * @throws ResourceUnavailable while it is not to be read yet, or could not be read just now
     */
    private static Optional<int[][]> base(ResourceLocation texture, SkinTexels texels, ComposeCaches caches,
                                          Warnings said) {
        return own(caches.bases, ComposeCaches.BASES, texture, caches, () -> readTexture(texture, texels, said),
                why -> said.report(texture.toString(), why));
    }

    /**
     * A gun's own specular map, {@code _s} beside its texture, read once and kept ({@link ComposeCaches#speculars});
     * empty when the gun pack has none, or one that does not read (said why).
     *
     * @throws ResourceUnavailable while it is not to be read yet, or could not be read just now
     */
    private static Optional<int[][]> specular(ResourceLocation texture, ComposeCaches caches, Warnings said) {
        ResourceLocation at = FinishTexture.suffixed(texture, "_s");
        Optional<int[][]> map = own(caches.speculars, ComposeCaches.SPECULARS, at, caches, () -> {
            try {
                // of any size: it is stretched to the texture's
                return readImage(at, ComposeFiles.IMAGE_BYTES);
            } catch (IOException | ComposeFiles.BadFile e) {
                said.reportMap(at, e.toString());
                return Optional.empty();
            }
        }, why -> said.reportMap(at, why));
        if (map.isPresent() && map.get()[0].length > ComposeCaches.SPECULAR_PIXELS) {
            caches.speculars.remove(at);
        }
        return map;
    }

    /**
     * An image of the gun's own, read once and kept, the last {@code most} used. One the resources would not give just
     * now is read again after a while, whichever key asks for it ({@link ComposeCaches#ownPutOff}); after three tries
     * it is kept as not there until the resources change, said once.
     */
    private static Optional<int[][]> own(Map<ResourceLocation, Optional<int[][]>> images, int most,
                                         ResourceLocation at, ComposeCaches caches,
                                         Supplier<Optional<int[][]>> read, Consumer<String> notGiven) {
        Optional<int[][]> kept = images.get(at);
        if (kept != null) {
            return kept;
        }
        long now = Util.getMillis();
        if (caches.ownPutOff.waiting(at, now)) {
            throw new ResourceUnavailable(at.toString(),
                    new IllegalStateException("could not be read a while ago"));
        }
        Optional<int[][]> found;
        try {
            found = read.get();
            caches.ownPutOff.done(at);
        } catch (ResourceUnavailable e) {
            if (caches.ownPutOff.failed(at, now) >= 0) {
                throw e;
            }
            notGiven.accept("the game's resources would not give it: " + e.getMessage());
            found = Optional.empty();
        }
        images.put(at, found);
        while (images.size() > most) {
            images.remove(images.keySet().iterator().next());
        }
        return found;
    }

    /**
     * A gun's own texture, from the player's game. TaCZ binds the file's own location ("tacz:textures/gun/uv/x.png":
     * its display loader turns "tacz:gun/uv/x" into that), so it is read as it is.
     */
    private static Optional<int[][]> readTexture(ResourceLocation texture, SkinTexels texels, Warnings said) {
        try {
            Optional<int[][]> image = readImage(texture, ComposeFiles.textureBytes(texels.width, texels.height));
            if (image.isEmpty()) {
                said.report(texture.toString(), "no such texture among the resources");
            }
            return image;
        } catch (IOException | ComposeFiles.BadFile e) {
            // the file's own: kept as such until the resources change (one that could not be read just now is not)
            said.report(texture.toString(), e.toString());
            return Optional.empty();
        }
    }

    /**
     * {pixels as ARGB row by row, {width, height}}, or empty when there is no such resource; read as composing reads
     * ({@link ComposeFiles}).
     */
    private static Optional<int[][]> readImage(ResourceLocation location, int maxBytes) throws IOException {
        byte[] bytes = ComposeFiles.read(location, maxBytes);
        if (bytes == null) {
            return Optional.empty();
        }
        // its size from its header: one of more pixels than any gun's texture is refused before it is decoded
        ComposeFiles.imageSize(location, bytes);
        return Optional.of(decode(new ByteArrayInputStream(bytes)));
    }

    /** {pixels as ARGB row by row, {width, height}}, or empty when there is no such resource. */
    static Optional<int[][]> readImage(ResourceManager rm, ResourceLocation location) throws IOException {
        Optional<Resource> r = rm.getResource(location);
        if (r.isEmpty()) {
            return Optional.empty();
        }
        try (InputStream in = r.get().open()) {
            return Optional.of(decode(in));
        }
    }

    /** An image's pixels as ARGB row by row, and {width, height}. */
    private static int[][] decode(InputStream in) throws IOException {
        try (NativeImage img = NativeImage.read(NativeImage.Format.RGBA, in)) {
            int w = img.getWidth();
            int h = img.getHeight();
            int[] argb = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = img.getPixelRGBA(x, y);
                    argb[y * w + x] = (c & 0xFF00FF00) | ((c >> 16) & 0xFF) | ((c & 0xFF) << 16);
                }
            }
            return new int[][]{argb, {w, h}};
        }
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseReader(new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))
                .getAsJsonObject();
    }
}
