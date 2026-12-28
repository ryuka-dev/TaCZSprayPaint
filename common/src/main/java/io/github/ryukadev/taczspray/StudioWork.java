package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.region.LayoutKey;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

/**
 * One painting in the studio, as files: a work folder a model editor opens, and the finish folder that comes out of
 * it. Nothing here knows of the game; whoever holds a work looks at it now and then ({@link #look}) and shows what it
 * says.
 *
 * <pre>
 * studio/&lt;name&gt;/models/gun.geo.json          the gun's model, for the editor
 * studio/&lt;name&gt;/textures/entity/gun.png     the texture the player paints on
 * studio/&lt;name&gt;/textures/entity/wear.png    marked where the paint comes off a worn gun: a dim copy of the
 *                                          gun to start with, and what differs from that is a mark
 * studio/&lt;name&gt;/textures/entity/glass.png   marked where the gun is glass, and where it is not drawn: a dim
 *                                          copy again, in another colour
 * studio/&lt;name&gt;/textures/entity/under.png   painted with what shows where the paint has come off, the second
 *                                          layer: the texture itself to start with, as gun.png is
 * studio/&lt;name&gt;/original.png                the same texture, never touched again: what is not paint
 * studio/&lt;name&gt;/models/far.geo.json          the model drawn at a distance, when the gun has one, with
 * studio/&lt;name&gt;/textures/entity/far.png     its texture to paint on,
 * studio/&lt;name&gt;/textures/entity/far_wear.png its marks of where the paint comes off,
 * studio/&lt;name&gt;/textures/entity/far_under.png its second layer, and
 * studio/&lt;name&gt;/far_original.png            its texture untouched
 * studio/&lt;name&gt;/studio.json                 which gun and texture layout this is for
 * studio/&lt;name&gt;/written.json                which second layers in the finish's folder were written from here
 * finishes/&lt;name&gt;/paint.png                 the paint alone, written whenever the texture is saved, and taken
 *                                          away when nothing is painted any more
 * finishes/&lt;name&gt;/wear.png                  the marks, while there are any
 * finishes/&lt;name&gt;/glass.png                 the glass marks, while there are any
 * finishes/&lt;name&gt;/under.png                 the second layer, while there is any; one put there by hand is taken
 *                                          into the work folder when the painting is opened, or left alone
 * finishes/&lt;name&gt;/far.png, far_wear.png,
 *   far_under.png                           the same for the far model, while it is painted
 * finishes/&lt;name&gt;/finish.json               written once, then the player's to edit
 * finishes/&lt;name&gt;/lit.png, icon.png, and the
 *   pictures finish.json's "tiles" and
 *   "shapes" name                           the player's own, read with each save and never written
 * finishes/&lt;name&gt;/shapes.geo.json           the groups named shape_... of the model, written whenever the
 *                                          model is saved, and taken away when it has none
 * </pre>
 *
 * A painting is a finish once it has paint on it or marks the gun as glass anywhere. What is painted on the far
 * model alone is not one: without it the painting is carried over to that model, and with nothing to carry over
 * there is nothing to add to.
 *
 * The work folder holds the gun pack's model and texture and stays on the player's computer. The finish folder holds
 * only what the player painted, and is what a server needs.
 *
 * <p>The untouched copy is the one authority on what the gun looked like: paint is whatever differs from it, so a
 * painting goes on being read the same way after the gun pack or a resource pack changes.
 */
public final class StudioWork {
    private static final String ORIGINAL = "original.png";
    private static final String FAR_ORIGINAL = "far_original.png";
    private static final String PAINT = "paint.png";
    private static final String FINISH = "finish.json";
    /** A texture saved from an editor larger than this is not read. */
    private static final long MAX_TEXTURE_FILE = 16 << 20;
    /** How many looks in a row the texture may fail to read (an editor still writing it) before it is said. */
    private static final int PATIENCE = 6;

    /** Something to tell the player: a translation key and what goes into it. */
    public record Note(String key, List<Object> args) {
        public static Note of(String key, Object... args) {
            return new Note(key, List.of(args));
        }
    }

    /** Why a painting could not be started or opened. */
    public static final class Refused extends Exception {
        private final transient Note note;

        public Refused(Note note) {
            super(note.key() + " " + note.args());
            this.note = note;
        }

        public Note note() {
            return note;
        }
    }

    /**
     * What a look at the files found.
     *
     * @param changed  whether {@link StudioWork#look()} is another finish now, so that guns are to be drawn again
     * @param status   what happened, in passing; or null
     * @param problems what went wrong, to be read: each on a line of its own
     * @param remarks  what is not wrong but will not do what its writer meant, said when it changes
     * @param told     what was read from the finish's files, said when it changes
     */
    public record Seen(boolean changed, @Nullable Note status, List<Note> problems, List<Note> remarks,
                       List<Note> told) {
        public Seen {
            problems = List.copyOf(problems);
            remarks = List.copyOf(remarks);
            told = List.copyOf(told);
        }

        public Seen(boolean changed, @Nullable Note status, @Nullable Note problem) {
            this(changed, status, problem == null ? List.of() : List.of(problem), List.of(), List.of());
        }

        /** The first of what went wrong; null when nothing did. */
        @Nullable
        public Note problem() {
            return problems.isEmpty() ? null : problems.get(0);
        }
    }

    /**
     * A gun's model and the texture it is drawn with, as the gun pack has them.
     *
     * @param argb the texture, ARGB row by row
     */
    public record Model(String geoJson, int[] argb, int width, int height) {
    }

    /** The far model's files in a work folder, and its texture as it was. */
    private record Far(Path texture, Path wear, int[] own, int width, int height) {
    }

    /** What is painted on the far model's texture: its picture, the paint it is made of, and the marks used. */
    private record FarRead(@Nullable Picture picture, int[] paint, @Nullable Marks marks, int painted, Drawn under) {
    }

    /** The finish folder could not be written; it may be that a server is reading it this moment. */
    private static final class Unwritten extends IOException {
        Unwritten(IOException cause) {
            super(String.valueOf(cause.getMessage()), cause);
        }
    }

    /**
     * A second layer being painted: the texture it is painted on, and the finish's file it is written to. That file
     * may be one put there by hand, for a second layer or for something else, so it is written over and taken away
     * only while it is the one that was last written from here ({@link #ours(Layer)}).
     */
    private static final class Layer {
        private final Path file;
        private final Path out;
        /** The texture it was painted on as it was. */
        private final int[] own;
        private final int width;
        private final int height;
        /** Why the finish's file, put there by hand, was not taken over; it is left alone for as long as it is there. */
        @Nullable
        private String held;

        Layer(Path file, Path out, int[] own, int width, int height) {
            this.file = file;
            this.out = out;
            this.own = own;
            this.width = width;
            this.height = height;
        }

        String name() {
            return out.getFileName().toString();
        }
    }

    /**
     * What a save of a second layer came to.
     *
     * @param drawn   what is painted, ARGB row by row, alpha 0 where nothing is; null when nothing is anywhere, and
     *                when it could not be read
     * @param known   whether it was read: the finish's file is left as it is otherwise
     * @param problem why it was not, or why what is painted is left out of the finish; null where there is no texture
     */
    private record Drawn(@Nullable int[] drawn, int width, int height, boolean known, @Nullable Note problem) {
        static final Drawn NONE = new Drawn(null, 0, 0, true, null);
        /** The texture to paint it on is not there: thrown away, which is not the same as painted out. */
        static final Drawn GONE = new Drawn(null, 0, 0, false, null);

        static Drawn unread(Note problem) {
            return new Drawn(null, 0, 0, false, problem);
        }

        /** Read, and more than goes into the finish: that has none. */
        static Drawn leftOut(Note problem) {
            return new Drawn(null, 0, 0, true, problem);
        }

        /** Its colour at each pixel of a painting of this size; null when nothing is painted. */
        @Nullable
        int[] on(String name, int w, int h) {
            return drawn == null ? null : Picture.under(name, drawn, width, w, h);
        }

        int painted() {
            return drawn == null ? 0 : StudioFiles.painted(drawn);
        }
    }

    /** What a painter marked on a dim copy of a texture: the marks alone, ARGB row by row. */
    private record Marks(int[] made, int width, int height) {
        BufferedImage image() {
            return StudioWork.image(made, width, height);
        }
    }

    private final String name;
    private final String gun;
    private final String layout;
    private final Path work;
    private final Path texture;
    private final Path wear;
    private final Path glass;
    private final Path finishDir;
    private final int[] own;
    private final int ownWidth;
    private final int ownHeight;
    @Nullable
    private final Far far;
    private final Layer under;
    /** The far model's; null when there is no far model to paint. */
    @Nullable
    private final Layer farUnder;
    /**
     * The digest of each second layer of the finish as it was last written from here or taken into the painting, by
     * its file's name ({@link StudioFiles#WRITTEN}, which outlives the game).
     */
    private final Map<String, String> digests;
    /**
     * The paper the painting is made on, as {@code finish.json} is started with and the painting shown here says
     * ({@link Picture#paper}): the digests of how the gun's textures were laid out where it was started
     * ({@link LayoutKey.Keys}), never how they are laid out where it is opened again; the far one only while the far
     * model is painted. Null where the painting says none.
     */
    @Nullable
    private final String nearPaper;
    @Nullable
    private final String farPaper;
    /** What the player is told when the painting is started or opened: neither stops it. */
    private final List<Note> opening;
    /** The bones of the model written for the editor: what is gone by while the gun's own model is not known. */
    private final Set<String> bones;
    /** The parts the gun has, by the gun pack's own model. */
    private Skeleton skeleton = Skeleton.NONE;
    /** The files a save may change that are always the same ones. */
    private final List<Path> fixed;
    /** Those and the pictures {@code finish.json}'s tiles and shapes name, as it was last read. */
    private List<Path> watched;
    /** The model as it was when its shapes were last taken out of it; null before they first were. */
    @Nullable
    private Stamp shapesFrom;
    /**
     * Whether the model had shapes' groups when they were last taken out of it; null before they first were. Only a
     * model that had some and has none now takes {@code shapes.geo.json} away: one that never had any, as a painting
     * just opened, leaves a file put there some other way as it is.
     */
    @Nullable
    private Boolean hadShapes;
    /** The model's groups that look meant as shapes and are named in another case, as it was last saved. */
    private List<String> miscased = List.of();
    /** How large a frame of a texture of the game's is, {width, height}; null where that is not known. */
    private java.util.function.Function<String, int[]> frameSizes = texture -> null;
    private Predicate<String> items = id -> true;
    /**
     * How many frames a texture of the game's has, -1 where the game has no such texture; null where nothing is known
     * of the game's textures.
     */
    @Nullable
    private ToIntFunction<String> frames;
    /** What was last said of the finish's files, so that it is said again only when it is something else. */
    @Nullable
    private String said;
    /** What was said last of a painting with no paint on it. */
    private List<Note> bareRemarks = List.of();
    /** Something went wrong since: what the files come to is said again once they read, changed or not. */
    private boolean owed;
    /** Whether the save being read changed more than the paint: the paint alone says nothing new of the files. */
    private boolean beyondPaint;
    @Nullable
    private CustomLook look;
    @Nullable
    private Map<Path, Stamp> seen;
    @Nullable
    private Map<Path, Stamp> done;
    /** The file being read, to name when it does not read. */
    private Path reading;
    private int failures;

    /** A file's time and size, which between them change whenever it is written; {@link #GONE} when it is not there. */
    private record Stamp(long time, long size) {
        static final Stamp GONE = new Stamp(0, -1);

        static Stamp of(Path file) {
            try {
                return new Stamp(Files.getLastModifiedTime(file).toMillis(), Files.size(file));
            } catch (IOException e) {
                return GONE;
            }
        }
    }

    /** Something about the saved texture that the player is to be told, found before or after reading it. */
    private static final class Told extends RuntimeException {
        private final transient Note note;

        Told(Note note) {
            super(note.key(), null, false, false);
            this.note = note;
        }
    }

    private StudioWork(String name, String gun, String layout, Path work, Path finishDir, int[] own, int ownWidth,
                       int ownHeight, @Nullable Far far, @Nullable String nearPaper, @Nullable String farPaper,
                       List<Note> opening) {
        this.nearPaper = nearPaper;
        this.farPaper = far == null ? null : farPaper;
        this.opening = new ArrayList<>(opening);
        this.name = name;
        this.gun = gun;
        this.layout = layout;
        this.work = work;
        this.texture = work.resolve(StudioFiles.TEXTURE);
        this.wear = work.resolve(StudioFiles.WEAR);
        this.glass = work.resolve(StudioFiles.GLASS);
        this.finishDir = finishDir;
        this.own = own;
        this.ownWidth = ownWidth;
        this.ownHeight = ownHeight;
        this.far = far;
        this.under = new Layer(work.resolve(StudioFiles.UNDER), finishDir.resolve(CustomFinish.UNDER), own, ownWidth,
                ownHeight);
        this.farUnder = far == null ? null : new Layer(work.resolve(StudioFiles.FAR_UNDER),
                finishDir.resolve(CustomFinish.FAR_UNDER), far.own(), far.width(), far.height());
        this.digests = digests(work);
        this.reading = texture;
        Path json = finishDir.resolve(FINISH);
        // the finish folder's own: how the paint looks lit and the picture it is shown by are put there by hand
        Path lit = finishDir.resolve(CustomFinish.LIT);
        Path png = finishDir.resolve(Icon.PNG);
        Path gif = finishDir.resolve(Icon.GIF);
        // the model: the shapes a finish adds are drawn in it
        Path model = work.resolve(StudioFiles.MODEL);
        this.fixed = far == null ? List.of(texture, json, wear, under.file, glass, lit, png, gif, model)
                : List.of(texture, json, wear, under.file, glass, lit, png, gif, model, far.texture(), far.wear(),
                farUnder.file);
        this.watched = fixed;
        Set<String> names;
        try {
            names = StudioFiles.bones(Files.readString(work.resolve(StudioFiles.MODEL)));
        } catch (IOException e) {
            names = Set.of();
        }
        this.bones = names;
    }

    /**
     * Has the painting ask the game whether an item a finish puts inside the gun exists, to say so when it does not.
     *
     * @param known whether an id names an item
     */
    public StudioWork knowing(Predicate<String> known) {
        this.items = known;
        return this;
    }

    /**
     * Has the painting ask the game how many frames a texture of the game's a tile names has, to say so, and to say
     * when it has no such texture.
     *
     * @param count the frames of a texture, -1 where it cannot be read
     */
    public StudioWork framing(ToIntFunction<String> count) {
        this.frames = count;
        return this;
    }

    /**
     * Has the painting ask the game how large a frame of a texture of the game's a shape names is, to count the
     * pieces its faces are cut into as a client does.
     *
     * @param size {width, height} of a frame as a shape takes it; null where it cannot be read
     */
    public StudioWork sizing(java.util.function.Function<String, int[]> size) {
        this.frameSizes = size;
        return this;
    }

    /**
     * Tells the painting which parts its gun has, from the gun pack's own model: a painting opened again has only
     * the model written for the editor otherwise, which leaves the cartridges and the like out.
     *
     * @param geoJson the gun pack's model file; null when it was not found
     */
    public StudioWork modelled(@Nullable String geoJson) {
        Skeleton read = Skeleton.of(geoJson);
        if (!read.isEmpty()) {
            this.skeleton = read;
        }
        return this;
    }

    /** The paintings there are work folders for, by name. */
    public static List<String> names(Path studio) {
        try (Stream<Path> list = Files.list(studio)) {
            return list.filter(p -> Files.isRegularFile(p.resolve(StudioFiles.ABOUT)))
                    .map(p -> p.getFileName().toString()).sorted().limit(200).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /**
     * Starts a painting: writes its work folder.
     *
     * @param studio   {@code config/taczspray/studio}
     * @param finishes {@code config/taczspray/finishes}
     * @param layouts  the installed TaCZ's texture layouts
     * @param gun      TaCZ's id of the gun
     * @param geoJson  the gun's model as the gun pack has it
     * @param argb     the gun's own texture, ARGB row by row
     * @throws Refused when the name is taken or not a name, the gun has no finishes, or the texture is not the one
     *                 its finishes are made for
     */
    public static StudioWork start(Path studio, Path finishes, Layouts layouts, String name, String gun,
                                   String geoJson, int[] argb, int width, int height) throws Refused {
        return start(studio, finishes, layouts, name, gun, new Model(geoJson, argb, width, height), null);
    }

    /**
     * The same, with the model the gun is drawn by at a distance to paint as well.
     *
     * @param model the gun's own model and texture
     * @param far   the model drawn at a distance, or null when the gun has none
     */
    public static StudioWork start(Path studio, Path finishes, Layouts layouts, String name, String gun, Model model,
                                   @Nullable Model far) throws Refused {
        return start(studio, finishes, layouts, name, gun, model, far, null);
    }

    /**
     * The same, with how the gun's models are laid out here ({@link #checkLaidOut}): a gun laid out otherwise than the
     * default gun packs' guns of its layout is painted all the same, on its own paper, which {@code finish.json} is
     * started with; so is a far model laid out otherwise, which is painted on its own paper too. Either is told
     * ({@link #opening}).
     *
     * @param laid how the gun's models are laid out here; null when that is not known, and then the painting is made
     *             as before there were papers
     */
    public static StudioWork start(Path studio, Path finishes, Layouts layouts, String name, String gun, Model model,
                                   @Nullable Model far, @Nullable Laid laid) throws Refused {
        String geoJson = model.geoJson();
        int[] argb = model.argb();
        int width = model.width();
        int height = model.height();
        if (!CustomLook.FOLDER.matcher(name).matches()) {
            throw new Refused(Note.of("taczspray.studio.bad_name"));
        }
        String layout = layouts.of(gun);
        if (layout == null) {
            throw new Refused(Note.of("taczspray.studio.unsupported"));
        }
        Path work = studio.resolve(name);
        Path finishDir = finishes.resolve(name);
        if (Files.isRegularFile(work.resolve(StudioFiles.ABOUT))) {
            throw new Refused(Note.of("taczspray.studio.exists", name, name));
        }
        // a folder left empty is no painting and is taken over; anything else there is not ours to write into
        if (Files.exists(work) && !isEmptyFolder(work)) {
            throw new Refused(Note.of("taczspray.studio.failed", work + " is in the way: it is not a painting"));
        }
        // never paint into a finish folder that was made some other way
        if (Files.exists(finishDir)) {
            throw new Refused(Note.of("taczspray.studio.taken", name));
        }
        try {
            int[] size = layouts.size(layout);
            if (size[0] != width || size[1] != height) {
                throw new Refused(Note.of("taczspray.studio.other_texture", width, height, size[0], size[1]));
            }
            String editors = StudioFiles.model(geoJson);
            BufferedImage image = image(argb, width, height);
            write(work.resolve(StudioFiles.MODEL), editors.getBytes(StandardCharsets.UTF_8));
            // written by us rather than copied: no colour profile for an editor to convert by, and both copies alike
            writeImage(work.resolve(StudioFiles.TEXTURE), image);
            writeImage(work.resolve(ORIGINAL), image);
            writeImage(work.resolve(StudioFiles.WEAR), image(StudioFiles.wearGround(argb), width, height));
            writeImage(work.resolve(StudioFiles.GLASS), image(StudioFiles.glassGround(argb), width, height));
            writeImage(work.resolve(StudioFiles.UNDER), image);
            // what is painted here is painted on the paper here, the far model's as well as the near one's
            Far farFiles = writeFar(work, layouts, layout, far);
            String nearPaper = laid == null ? null : laid.keys().near();
            String farPaper = laid == null || farFiles == null ? null : laid.keys().far();
            write(work.resolve(StudioFiles.ABOUT), StudioFiles.aboutJson(gun, layout, nearPaper, farPaper)
                    .getBytes(StandardCharsets.UTF_8));
            List<Note> opening = new ArrayList<>();
            if (laid != null && (!laid.nearFits() || farFiles != null && !laid.farFits())) {
                opening.add(Note.of("taczspray.studio.own_model", gun));
            }
            return new StudioWork(name, gun, layout, work, finishDir, argb.clone(), width, height, farFiles,
                    nearPaper, farPaper, opening).modelled(geoJson);
        } catch (IOException | RuntimeException e) {
            // a gun pack's model can be anything: whatever goes wrong reading it is told, not thrown at the game
            discard(work);
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
    }

    private static boolean isEmptyFolder(Path folder) {
        try (Stream<Path> list = Files.list(folder)) {
            return list.findAny().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Writes the far model's files into a work folder, when the gun has such a model and its texture is the one the
     * mod's finishes are made for; a file of the painter's that is there already is left as it is.
     *
     * @return the files, or null when there are none to have
     */
    @Nullable
    private static Far writeFar(Path work, Layouts layouts, String layout, @Nullable Model far) throws IOException {
        int[] size = layouts.farSize(layout);
        if (far == null || size == null) {
            return null;
        }
        if (size[0] != far.width() || size[1] != far.height()) {
            ModLog.LOG.warn("The far model's texture is {}x{} here, not the {}x{} one finishes are made for: it is "
                    + "left out of the painting", far.width(), far.height(), size[0], size[1]);
            return null;
        }
        write(work.resolve(StudioFiles.FAR_MODEL),
                StudioFiles.farModel(far.geoJson()).getBytes(StandardCharsets.UTF_8));
        Path texture = work.resolve(StudioFiles.FAR_TEXTURE);
        Path marks = work.resolve(StudioFiles.FAR_WEAR);
        BufferedImage image = image(far.argb(), far.width(), far.height());
        if (!Files.exists(texture)) {
            writeImage(texture, image);
        }
        if (!Files.exists(marks)) {
            writeImage(marks, image(StudioFiles.wearGround(far.argb()), far.width(), far.height()));
        }
        if (!Files.exists(work.resolve(StudioFiles.FAR_UNDER))) {
            writeImage(work.resolve(StudioFiles.FAR_UNDER), image);
        }
        // last: that it is there says the others are
        writeImage(work.resolve(FAR_ORIGINAL), image);
        return new Far(texture, marks, far.argb().clone(), far.width(), far.height());
    }

    /** Takes back what a start that failed half way wrote, so that the name is free again. Only our own files. */
    static void discard(Path work) {
        for (String file : new String[]{StudioFiles.MODEL, StudioFiles.TEXTURE, StudioFiles.WEAR, StudioFiles.GLASS,
                StudioFiles.UNDER, StudioFiles.FAR_MODEL, StudioFiles.FAR_TEXTURE, StudioFiles.FAR_WEAR,
                StudioFiles.FAR_UNDER, FAR_ORIGINAL, ORIGINAL, StudioFiles.WRITTEN, StudioFiles.ABOUT}) {
            try {
                Path p = work.resolve(file);
                Files.deleteIfExists(p);
                // the folders it was in, while they are empty
                for (Path dir = p.getParent(); dir != null && dir.startsWith(work); dir = dir.getParent()) {
                    Files.delete(dir);
                }
            } catch (IOException e) {
                // not empty, or not there: left as it is
            }
        }
    }

    /**
     * How a gun's models are laid out where it is painted, and whether as a picture painted for a layout fits.
     *
     * @param keys     how the gun's textures are laid out on its models here ({@link LayoutKey})
     * @param nearFits whether the near model is laid out as the default gun packs' guns of the layout are
     * @param farFits  whether the far model is, or there is none here: where it is not, the painting is made on its
     *                 own paper there too, which the player is told when it is started
     */
    public record Laid(LayoutKey.Keys keys, boolean nearFits, boolean farFits) {
    }

    /**
     * How a gun's models, in the gun packs the game has, are laid out next to the default gun packs' guns of
     * {@code layout} ({@link Layouts#fitsNear}, {@link Layouts#fitsFar}). Laid out otherwise is no reason to refuse:
     * a painting made on it is made on its own paper, and drawn wherever a gun is laid out the same way.
     *
     * @param model the gun's model and texture as the game has them
     * @param far   the model drawn at a distance and its texture, or null when the gun has none
     * @throws Refused when the texture is not the size the layout's is, or a model does not read
     */
    public static Laid checkLaidOut(Layouts layouts, String gun, String layout, Model model, @Nullable Model far)
            throws Refused {
        try {
            int[] size = layouts.size(layout);
            if (size[0] != model.width() || size[1] != model.height()) {
                throw new Refused(Note.of("taczspray.studio.other_texture", model.width(), model.height(), size[0],
                        size[1]));
            }
        } catch (IOException e) {
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
        LayoutKey.Keys keys;
        try {
            keys = LayoutKey.ofFiles(model.geoJson().getBytes(StandardCharsets.UTF_8), model.width(), model.height(),
                    far == null ? null : far.geoJson().getBytes(StandardCharsets.UTF_8),
                    far == null ? 0 : far.width(), far == null ? 0 : far.height());
        } catch (RuntimeException e) {
            throw new Refused(Note.of("taczspray.studio.failed", "the model of " + gun + " does not read: "
                    + e.getMessage()));
        }
        try {
            return new Laid(keys, layouts.fitsNear(layout, keys.near()),
                    keys.far() == null || layouts.fitsFar(layout, keys.far()));
        } catch (IOException e) {
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
    }

    /**
     * Opens a painting started before, to go on with it.
     *
     * @throws Refused when there is none of that name, the installed TaCZ lays that gun's texture out differently, or
     *                 the finish folder of that name holds another finish
     */
    public static StudioWork open(Path studio, Path finishes, Layouts layouts, String name) throws Refused {
        return open(studio, finishes, layouts, name, null);
    }

    /**
     * The same; a painting started before there was a far model to paint gets one now.
     *
     * @param farOf the model a gun is drawn by at a distance, by TaCZ's id of the gun, null for a gun that has
     *              none; or null to leave the painting as it is
     */
    public static StudioWork open(Path studio, Path finishes, Layouts layouts, String name,
                                  @Nullable Function<String, Model> farOf) throws Refused {
        return open(studio, finishes, layouts, name, farOf, (gun, layout) -> null);
    }

    /** Asked of a painting opened again before anything is written into its folder. */
    @FunctionalInterface
    public interface Check {
        /**
         * @return how the gun's models are laid out here ({@link #checkLaidOut}); null when that is not known
         * @throws Refused when the painting is not to be opened here
         */
        @Nullable
        Laid check(String gun, String layout) throws Refused;
    }

    /**
     * {@link #open(Path, Path, Layouts, String, Function)}, with {@code check} asked once the painting's gun and layout
     * are known and before anything is written: a painting refused leaves its folder as it was.
     *
     * <p>A painting opens where its gun's near model is laid out as its picture would be drawn on ({@link
     * Layouts#fit}, by the paper the painting says it was painted on: its {@code finish.json}'s once there is one, as
     * the game reads that, and the work folder's before): under another name too (TaCZ releases that lay the gun out
     * the same way). Where the far model is laid out otherwise, the far model is left out, and the far pictures in the
     * finish folder are left as they are.
     */
    public static StudioWork open(Path studio, Path finishes, Layouts layouts, String name,
                                  @Nullable Function<String, Model> farOf, Check check) throws Refused {
        if (!CustomLook.FOLDER.matcher(name).matches()
                || !Files.isRegularFile(studio.resolve(name).resolve(StudioFiles.ABOUT))) {
            throw new Refused(Note.of("taczspray.studio.no_such", name));
        }
        Path work = studio.resolve(name);
        Path finishDir = finishes.resolve(name);
        try {
            String aboutJson = Files.readString(work.resolve(StudioFiles.ABOUT));
            String[] about = StudioFiles.about(aboutJson);
            String here = layouts.of(about[0]);
            if (here == null) {
                throw new Refused(Note.of("taczspray.studio.other_layout", name, about[0]));
            }
            // saving writes paint.png there: never over a finish that came from somewhere else since
            if (!ours(finishDir.resolve(FINISH), about[0], about[1])) {
                throw new Refused(Note.of("taczspray.studio.other_finish", name));
            }
            // a layout of another size is another release's, whatever a pack does to the texture here
            if (!about[1].equals(here) && !Arrays.equals(layouts.size(about[1]), layouts.size(here))) {
                throw new Refused(Note.of("taczspray.studio.other_layout", name, about[0]));
            }
            // the paper the painting was painted on: as finish.json says once there is one, which is what the game
            // goes by (and the player's to edit), or else as the work folder was started on; and so too while
            // finish.json has a mistake, which the painting is opened to have put right (and which is told)
            Path finishJson = finishDir.resolve(FINISH);
            CustomFinish.Paper written = Files.exists(finishJson) ? paperOf(finishJson) : null;
            CustomFinish.Paper paper = written != null ? written : StudioFiles.aboutPaper(aboutJson);
            Laid laid = check.check(about[0], about[1]);
            boolean farFits = true;
            List<Note> opening = new ArrayList<>();
            if (laid == null) {
                // how the gun is laid out here is not known: only a painting for the layout here is opened
                if (!about[1].equals(here)) {
                    throw new Refused(Note.of("taczspray.studio.other_layout", name, about[0]));
                }
            } else {
                if (layouts.fitNear(about[1], paper.near(), laid.keys().near(), here) != Layouts.Fit.TAKES) {
                    throw new Refused(about[1].equals(here) ? Note.of("taczspray.studio.other_model", name, about[0])
                            : Note.of("taczspray.studio.other_layout", name, about[0]));
                }
                String farKey = laid.keys().far();
                Layouts.Fit farFit = farKey == null ? Layouts.Fit.TAKES
                        : layouts.fitFar(about[1], paper.far(), farKey, here);
                farFits = farFit == Layouts.Fit.TAKES;
                if (!farFits) {
                    opening.add(Note.of(farFit == Layouts.Fit.THIS_RELEASE ? "taczspray.studio.other_far_release"
                            : "taczspray.studio.other_far", about[0]));
                }
            }
            int[] size = layouts.size(about[1]);
            BufferedImage original = readImage(work.resolve(ORIGINAL), (w, h) -> {
                if (w != size[0] || h != size[1]) {
                    throw new IllegalArgumentException(ORIGINAL + " is " + w + "x" + h + ", not the gun's texture");
                }
            });
            int[] own = Images.argb(original);
            // a painting from before there were marks, or one whose marks were thrown away, gets them afresh
            if (!Files.exists(work.resolve(StudioFiles.WEAR))) {
                writeImage(work.resolve(StudioFiles.WEAR), image(StudioFiles.wearGround(own), size[0], size[1]));
            }
            if (!Files.exists(work.resolve(StudioFiles.GLASS))) {
                writeImage(work.resolve(StudioFiles.GLASS), image(StudioFiles.glassGround(own), size[0], size[1]));
            }
            return new StudioWork(name, about[0], about[1], work, finishDir, own, size[0], size[1],
                    farFits ? openFar(work, layouts, about[0], about[1], farOf) : null, paper.near(), paper.far(),
                    opening).layered();
        } catch (IOException | RuntimeException e) {
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
    }

    /**
     * The far model's files of a painting opened again; written now when the painting has none yet and the gun has
     * such a model. Nothing about them keeps a painting from being opened: they are left out and it is logged.
     */
    @Nullable
    private static Far openFar(Path work, Layouts layouts, String gun, String layout,
                               @Nullable Function<String, Model> farOf) {
        try {
            int[] size = layouts.farSize(layout);
            if (size == null) {
                return null;
            }
            Path original = work.resolve(FAR_ORIGINAL);
            if (!Files.exists(original)) {
                if (Files.exists(work.resolve(StudioFiles.FAR_TEXTURE))
                        || Files.exists(work.resolve(StudioFiles.FAR_WEAR))
                        || Files.exists(work.resolve(StudioFiles.FAR_UNDER))) {
                    // what was painted on them cannot be told from the gun's texture without it
                    ModLog.LOG.warn("Painting {}: {} is gone, so its far model is left out. Delete {}, {} and {} as "
                            + "well to have them all written afresh", work.getFileName(), FAR_ORIGINAL,
                            StudioFiles.FAR_TEXTURE, StudioFiles.FAR_WEAR, StudioFiles.FAR_UNDER);
                    return null;
                }
                return writeFar(work, layouts, layout, farOf == null ? null : farOf.apply(gun));
            }
            BufferedImage image = readImage(original, (w, h) -> {
                if (w != size[0] || h != size[1]) {
                    throw new IllegalArgumentException(FAR_ORIGINAL + " is " + w + "x" + h + ", not the far model's "
                            + "texture");
                }
            });
            int[] own = Images.argb(image);
            Path marks = work.resolve(StudioFiles.FAR_WEAR);
            if (!Files.exists(marks)) {
                writeImage(marks, image(StudioFiles.wearGround(own), size[0], size[1]));
            }
            return new Far(work.resolve(StudioFiles.FAR_TEXTURE), marks, own, size[0], size[1]);
        } catch (IOException | RuntimeException e) {
            ModLog.LOG.warn("Painting {}: its far model is left out: {}", work.getFileName(), String.valueOf(e));
            return null;
        }
    }

    /**
     * Gets a painting opened again its second layers: one put in the finish's folder by hand is taken into the work
     * folder, where none was painted, and a work folder from before there were second layers gets the textures to paint
     * them on. Whatever goes wrong with one is told, and keeps no painting from being opened.
     */
    private StudioWork layered() {
        layered(under, texture);
        if (farUnder != null) {
            layered(farUnder, far.texture());
        }
        return this;
    }

    /** @param paint the texture the paint itself is on: one to start a second layer on is made as large */
    private void layered(Layer layer, Path paint) {
        try {
            // one written from here is what was painted then: what became of the painting since is in the work folder.
            // With no texture there it is all that is left of the second layer, whoever wrote it
            if (Files.isRegularFile(layer.out) && (!Files.exists(layer.file) || !ours(layer) && unpainted(layer))
                    && naming(layer) == Naming.NOT) {
                String why;
                try {
                    why = takeOver(layer);
                } catch (IOException | RuntimeException e) {
                    why = "it does not read (" + e.getMessage() + ")";
                }
                if (why == null) {
                    written(layer);
                    opening.add(Note.of("taczspray.studio.in_file", layer.name(), "the one in the finish's folder was "
                            + "taken into the painting. It is painted on "
                            + work.relativize(layer.file).toString().replace('\\', '/')));
                } else {
                    layer.held = why;
                }
            }
        } catch (IOException | RuntimeException e) {
            ModLog.LOG.warn("Painting {}: {}: {}", name, layer.file, String.valueOf(e));
        }
        if (Files.exists(layer.file)) {
            return;
        }
        try {
            int times = 1;
            try {
                BufferedImage painted = readImage(paint, (w, h) -> fits(w, h, layer.width, layer.height));
                times = painted.getWidth() / layer.width;
            } catch (IOException | RuntimeException e) {
                // the paint's own trouble, told when it is read: the texture starts as the gun's is
            }
            int w = layer.width * times;
            int h = layer.height * times;
            writeImage(layer.file, image(StudioFiles.onGun(layer.own, layer.width, layer.height, new int[w * h], w, h),
                    w, h));
        } catch (IOException | RuntimeException e) {
            ModLog.LOG.warn("Painting {}: {} could not be written: {}", name, layer.file, String.valueOf(e));
        }
    }

    /** Whether nothing is painted on a second layer's texture yet: it is not there, or as it was written. */
    private static boolean unpainted(Layer layer) throws IOException {
        if (!Files.exists(layer.file)) {
            return true;
        }
        BufferedImage image;
        try {
            image = readImage(layer.file, (w, h) -> fits(w, h, layer.width, layer.height));
        } catch (Told e) {
            return false;
        }
        int[] saved = Images.argb(image);
        return StudioFiles.painted(StudioFiles.changed(layer.own, layer.width, layer.height, saved, image.getWidth(),
                image.getHeight())) == 0;
    }

    /**
     * Writes a second layer put in the finish's folder by hand onto its texture in the work folder, where it can be
     * gone on with.
     *
     * @return why it cannot be, and then nothing is written; null when it was
     */
    @Nullable
    private static String takeOver(Layer layer) throws IOException {
        BufferedImage image;
        try {
            image = readImage(layer.out, (w, h) -> fits(w, h, layer.width, layer.height));
        } catch (Told e) {
            return "it is not " + layer.width + "x" + layer.height + ", or 2 or 4 times that size";
        }
        if (!image.getColorModel().hasAlpha()) {
            return "it has no see-through pixels, so it is not a second layer alone. A server leaves the finish out "
                    + "for it";
        }
        int w = image.getWidth();
        int h = image.getHeight();
        int[] onGun = StudioFiles.onGun(layer.own, layer.width, layer.height, Images.argb(image), w, h);
        if (onGun == null) {
            return "some of its see-through pixels are the gun's own, and would not be told from it";
        }
        replace(layer.file, image(onGun, w, h));
        return null;
    }

    /** Whether the finish's file is there and is the one that was last written from here, or taken into the painting. */
    private boolean ours(Layer layer) throws IOException {
        String digest = digests.get(layer.name());
        return digest != null && Files.isRegularFile(layer.out) && Files.size(layer.out) <= MAX_TEXTURE_FILE
                && digest.equals(digest(layer.out));
    }

    /** Whether the finish's file holds what is painted here and nothing else, whoever put it there. */
    private static boolean holds(Layer layer, Drawn read) {
        int[] drawn = read.drawn();
        if (drawn == null) {
            return false;
        }
        try {
            BufferedImage image = readImage(layer.out, (w, h) -> {
                if (w != read.width() || h != read.height()) {
                    throw new IllegalArgumentException("of another size");
                }
            });
            int[] theirs = Images.argb(image);
            for (int i = 0; i < drawn.length; i++) {
                // what is wholly see-through is nothing, in whatever colour an editor keeps it
                if (theirs[i] != drawn[i] && (theirs[i] >>> 24 != 0 || drawn[i] >>> 24 != 0)) {
                    return false;
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Takes note that the finish's file, or that there is none, is this work's doing. */
    private void written(Layer layer) throws IOException {
        String digest = Files.exists(layer.out) ? digest(layer.out) : null;
        String before = digest == null ? digests.remove(layer.name()) : digests.put(layer.name(), digest);
        if (Objects.equals(digest, before)) {
            return;
        }
        JsonObject o = new JsonObject();
        digests.forEach(o::addProperty);
        try {
            write(work.resolve(StudioFiles.WRITTEN), (o + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // known for as long as the painting is open; opened again, a file that holds what is painted is known by that
            ModLog.LOG.warn("Painting {}: {} could not be written: {}", name, StudioFiles.WRITTEN, String.valueOf(e));
        }
    }

    /** What a work folder says of the second layers written from it; nothing where it says nothing that reads. */
    private static Map<String, String> digests(Path work) {
        Map<String, String> out = new TreeMap<>();
        Path file = work.resolve(StudioFiles.WRITTEN);
        try {
            if (Files.isRegularFile(file)) {
                for (Map.Entry<String, JsonElement> e : JsonParser.parseString(Files.readString(file))
                        .getAsJsonObject().entrySet()) {
                    out.put(e.getKey(), e.getValue().getAsString());
                }
            }
        } catch (IOException | RuntimeException e) {
            ModLog.LOG.warn("Painting {}: {} does not read: {}", work.getFileName(), StudioFiles.WRITTEN,
                    String.valueOf(e));
            out.clear();
        }
        return out;
    }

    private static String digest(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java has SHA-256", e);
        }
    }

    /** Whether {@code finish.json} takes a second layer's file for something else. */
    private enum Naming {
        NOT,
        /** It does not read, so that is not known. */
        UNKNOWN,
        /** Its {@code "tiles"} or {@code "shapes"} name it, as they could before there were second layers. */
        NAMED
    }

    private Naming naming(Layer layer) {
        Path json = finishDir.resolve(FINISH);
        if (!Files.exists(json)) {
            return Naming.NOT;
        }
        try {
            JsonObject o = FinishReport.top(JsonParser.parseString(Files.readString(json)), FINISH);
            return names(o.get("tiles"), layer.name()) || names(o.get("shapes"), layer.name()) ? Naming.NAMED
                    : Naming.NOT;
        } catch (IOException | RuntimeException e) {
            return Naming.UNKNOWN;
        }
    }

    /** Whether a text anywhere in some JSON is {@code file}. */
    private static boolean names(@Nullable JsonElement e, String file) {
        if (e == null || e.isJsonNull()) {
            return false;
        }
        if (e.isJsonPrimitive()) {
            return e.getAsJsonPrimitive().isString() && e.getAsString().equals(file);
        }
        if (e.isJsonArray()) {
            for (JsonElement item : e.getAsJsonArray()) {
                if (names(item, file)) {
                    return true;
                }
            }
            return false;
        }
        for (Map.Entry<String, JsonElement> member : e.getAsJsonObject().entrySet()) {
            if (names(member.getValue(), file)) {
                return true;
            }
        }
        return false;
    }

    /**
     * What is painted on a second layer's texture. What is wrong with it is told of it alone: the painting is shown
     * without it, and the finish's file is left as it is.
     *
     * @throws IOException when it does not read and may still be being written
     */
    private Drawn read(Layer layer) throws IOException {
        if (layer.held != null && Files.exists(layer.out)) {
            return Drawn.unread(Note.of("taczspray.studio.in_file", layer.name(), "the one in the finish's folder was "
                    + "put there by hand and could not be taken into the painting: " + layer.held + ". It is left as "
                    + "it is, and no second layer is shown here. Move it out of that folder and open the painting again"));
        }
        layer.held = null;
        if (!Files.isRegularFile(layer.file)) {
            return Drawn.GONE;
        }
        reading = layer.file;
        try {
            BufferedImage image = readImage(layer.file, (w, h) -> fits(w, h, layer.width, layer.height));
            int w = image.getWidth();
            int h = image.getHeight();
            int[] saved = Images.argb(image);
            if (StudioFiles.enlargedUnscaled(layer.own, layer.width, layer.height, saved, w, h)) {
                throw new Told(Note.of("taczspray.studio.not_scaled"));
            }
            int[] drawn = StudioFiles.changed(layer.own, layer.width, layer.height, saved, w, h);
            return StudioFiles.painted(drawn) == 0 ? Drawn.NONE : new Drawn(drawn, w, h, true, null);
        } catch (Told e) {
            return Drawn.unread(Note.of("taczspray.studio.in_file", layer.name(), e.note));
        } catch (IOException e) {
            if (failures + 1 < PATIENCE) {
                throw e;
            }
            // looked at again and again, and it stays so: it is broken, and the rest is shown without it
            return Drawn.unread(Note.of("taczspray.studio.in_file", layer.name(), "it does not read ("
                    + e.getMessage() + ")"));
        }
    }

    /**
     * Writes a second layer to the finish, or takes it away when nothing is painted on it any more or it is left out.
     * Neither where it was not read, nor where {@code finish.json} takes the file for something else; nor is a file
     * touched that did not come from here: that is said.
     */
    private void write(Layer layer, Drawn read, List<Note> problems, List<Note> remarks) throws IOException {
        if (naming(layer) == Naming.NAMED) {
            return;
        }
        if (!read.known()) {
            if (layer.held == null && Files.exists(layer.out)) {
                remarks.add(Note.of("taczspray.studio.in_file", layer.name(), "the one in the finish's folder is left as "
                        + "it is, and a server reads it with the paint as it is now" + (read.problem() != null ? ""
                        : ". The texture it is painted on is gone from the work folder: opening the painting again "
                        + "makes it anew from that one")));
            }
            return;
        }
        if (Files.exists(layer.out) && !ours(layer) && !holds(layer, read)) {
            if (read.drawn() != null || read.problem() != null) {
                problems.add(Note.of("taczspray.studio.in_file", layer.name(), "the one in the finish's folder was "
                        + "not written from here, and is not the one painted here. It is left as it is, and a server "
                        + "reads it with the rest of the finish. Move it out of that folder and save again"));
            } else {
                remarks.add(Note.of("taczspray.studio.in_file", layer.name(), "it was put in the finish's folder by "
                        + "hand, and is not shown here. Opening the painting again takes it in"));
            }
            return;
        }
        put(layer.out, read.drawn() == null ? null : image(read.drawn(), read.width(), read.height()));
        written(layer);
    }

    /**
     * What to say of a second layer that will not do what was meant.
     *
     * @param read      what is painted on it
     * @param on        the same at each of the painting's pixels
     * @param paint     the painting, ARGB, alpha 0 where nothing is painted
     * @param readiness where its paint comes off; null when it does so nowhere
     * @param marks     the file those marks are on
     */
    private static List<Note> underNotes(Layer layer, Drawn read, int[] on, int[] paint, @Nullable byte[] readiness,
                                         @Nullable byte[] see, String marks) {
        int shows = 0;
        int alike = 0;
        for (int i = 0; readiness != null && i < on.length; i++) {
            if (Picture.underSeen(paint, readiness, see, on, i)) {
                shows++;
                alike += on[i] == paint[i] ? 1 : 0;
            }
        }
        String painted = pixels(read.painted());
        if (shows == 0) {
            return List.of(Note.of("taczspray.studio.in_file", layer.name(), painted + " painted, and none of it "
                    + "shows: the second layer shows only where " + marks + " marks that the paint comes off, and not "
                    + "on glass"));
        }
        // nearly all of what shows
        return alike * 10L < shows * 9L ? List.of() : List.of(Note.of("taczspray.studio.in_file", layer.name(),
                alike + " of the " + pixels(shows) + " that show are the paint's own colour, so that nothing is seen to "
                        + "change where the paint comes off"));
    }

    private static String pixels(int n) {
        return n + (n == 1 ? " pixel" : " pixels");
    }

    /**
     * The paper a painting's existing {@code finish.json} says it was painted on (none where it says none); null
     * where the file, or its {@code "paper"}, does not read, which is told when the painting reads it. Read as none,
     * a mistake made editing the file would refuse a painting on its own paper as laid out otherwise.
     */
    @Nullable
    private static CustomFinish.Paper paperOf(Path finishJson) {
        try {
            return CustomFinish.paper(JsonParser.parseString(Files.readString(finishJson)).getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Whether the finish folder's {@code finish.json} is this painting's: none yet, or one for the same gun and
     * layout. One that does not read counts as ours with a mistake in it, which is told when it is read.
     */
    private static boolean ours(Path finishJson, String gun, String layout) {
        if (!Files.exists(finishJson)) {
            return true;
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(finishJson)).getAsJsonObject();
            return json.has("gun") && json.has("layout") && gun.equals(json.get("gun").getAsString())
                    && layout.equals(json.get("layout").getAsString());
        } catch (IOException | RuntimeException e) {
            return true;
        }
    }

    public String name() {
        return name;
    }

    /** TaCZ's id of the gun this painting is for. */
    public String gun() {
        return gun;
    }

    /** The layout of the gun's texture the painting is made for ({@link Layouts#of}). */
    public String layout() {
        return layout;
    }

    /** What the player is to be told on starting or opening the painting, which goes on all the same. */
    public List<Note> opening() {
        return List.copyOf(opening);
    }

    /** The model file to open in the editor. */
    public Path model() {
        return work.resolve(StudioFiles.MODEL);
    }

    /** Where the finish is written. */
    public Path finishDir() {
        return finishDir;
    }

    /** The far model's file to open in the editor; null when the gun has no such model. */
    @Nullable
    public Path farModel() {
        return far == null ? null : work.resolve(StudioFiles.FAR_MODEL);
    }

    /** Whether there is a finish to take away: something was painted or marked as glass, and written. */
    public boolean hasFinish() {
        return Files.isRegularFile(finishDir.resolve(PAINT))
                || Files.isRegularFile(finishDir.resolve(CustomFinish.GLASS));
    }

    /** The finish as last read from the files; null while nothing is painted and nothing marked as glass. */
    @Nullable
    public CustomLook look() {
        return look;
    }

    /**
     * What there is to see with all the paint off that wear may take off.
     *
     * @param marked how many painted pixels of the gun are marked to wear; when none is, of the far model by its own
     *               marks
     * @param second at how many of them the second layer shows, and not the gun
     */
    public record Peelable(int marked, int second) {
    }

    /** Of the finish as last read; null while there is none. */
    @Nullable
    public Peelable peelable() {
        if (look == null || look.picture() == null) {
            return null;
        }
        Peelable near = peelable(look.picture());
        return near.marked() != 0 || look.far() == null ? near : peelable(look.far());
    }

    private static Peelable peelable(Picture picture) {
        Picture.Pixels pixels = picture.pixels();
        byte[] readiness = pixels.readiness();
        int marked = readiness == null ? 0 : FinishReport.wearMarks(pixels.argb(), readiness);
        int second = 0;
        for (int i = 0; marked != 0 && pixels.under() != null && i < readiness.length; i++) {
            second += Picture.underSeen(pixels.argb(), readiness, pixels.see(), pixels.under(), i) ? 1 : 0;
        }
        return new Peelable(marked, second);
    }

    /**
     * Looks at the painting's files. When a texture, its marks or {@code finish.json} changed and have stayed the
     * same since the time before (the editor is done writing), reads them, writes the finish for a server and has it
     * ready.
     *
     * @return what came of it, or null when there was nothing to do
     */
    @Nullable
    public Seen poll() {
        Map<Path, Stamp> now = new LinkedHashMap<>();
        for (Path file : watched) {
            now.put(file, Stamp.of(file));
        }
        if (now.equals(done)) {
            return null;
        }
        if (!now.equals(seen)) {
            seen = now;
            return null;
        }
        // kept until the files have read: a save that only puts the paint right still answers what came before it
        for (Map.Entry<Path, Stamp> e : now.entrySet()) {
            Path file = e.getKey();
            beyondPaint |= !file.equals(texture) && (far == null || !file.equals(far.texture()))
                    && (done == null || !e.getValue().equals(done.get(file)));
        }
        Seen found;
        try {
            found = read();
            failures = 0;
        } catch (Told e) {
            failures = 0;
            found = new Seen(false, null, e.note);
        } catch (Unwritten e) {
            // whoever holds a file of the finish may let go of it: tried again, and only said when it stays so
            if (++failures < PATIENCE) {
                return null;
            }
            failures = 0;
            found = new Seen(false, null, Note.of("taczspray.studio.failed", String.valueOf(e.getCause())));
        } catch (IOException e) {
            // an editor may still hold the file: look again, and only say so when it stays unreadable
            if (++failures < PATIENCE) {
                return null;
            }
            failures = 0;
            found = new Seen(false, null,
                    Note.of("taczspray.studio.unreadable", reading.toString(), String.valueOf(e.getMessage())));
        } catch (RuntimeException e) {
            // nothing a saved file holds may stop the game: it is told, and the next save is read afresh
            failures = 0;
            found = new Seen(false, null, Note.of("taczspray.studio.failed", String.valueOf(e)));
        }
        // what was read is news again once whatever went wrong is put right
        owed |= !found.problems().isEmpty();
        // reading writes finish.json when there is none: that is not a change to read again. Any other change since
        // the look above shows as one the next time
        Path json = finishDir.resolve(FINISH);
        if (Stamp.GONE.equals(now.get(json))) {
            now.put(json, Stamp.of(json));
        }
        // the files finish.json named as it was read are watched from now on, as they were when it was read
        Map<Path, Stamp> after = new LinkedHashMap<>();
        for (Path file : watched) {
            after.put(file, now.containsKey(file) ? now.get(file) : Stamp.of(file));
        }
        done = after;
        seen = after;
        return found.changed() || found.status() != null || !found.problems().isEmpty()
                || !found.remarks().isEmpty() || !found.told().isEmpty() ? found : null;
    }

    /**
     * Reads the painted textures and their marks, takes the paint out of them and writes it; the finish is
     * {@link #look()} after.
     *
     * @throws IOException when a file does not read (it may still be being written)
     * @throws Told        when what was saved cannot be a painting
     */
    private Seen read() throws IOException {
        reading = texture;
        // refused by what its header says, before a texture of any size is decoded
        BufferedImage image = readImage(texture, (w, h) -> fits(w, h, ownWidth, ownHeight));
        int w = image.getWidth();
        int h = image.getHeight();
        int[] saved = Images.argb(image);
        int[] paint = StudioFiles.paint(own, ownWidth, ownHeight, saved, w, h);
        if (StudioFiles.enlargedUnscaled(own, ownWidth, ownHeight, saved, w, h)) {
            throw new Told(Note.of("taczspray.studio.not_scaled"));
        }
        int painted = StudioFiles.painted(paint);
        // where the paint comes off, and where the gun is glass: what the painter marked on the dim copies of it
        Marks wearMarks = painted == 0 ? null : marks(wear, StudioFiles.wearGround(own), own, ownWidth, ownHeight);
        byte[] readiness = wearMarks == null ? null : Picture.readiness(wearMarks.made(), wearMarks.width(), w, h);
        Marks glassMarks = marks(glass, StudioFiles.glassGround(own), own, ownWidth, ownHeight);
        if (painted == 0 && glassMarks != null) {
            // nothing painted: the finish is as fine as its marks, which is how a server reads the folder
            w = glassMarks.width();
            h = glassMarks.height();
            paint = new int[w * h];
        }
        byte[] see = glassMarks == null ? null : Picture.see(glassMarks.made(), glassMarks.width(), w, h);
        // what shows where the paint has come off. What is wrong with it is said, and the rest is shown without it
        Drawn second = read(under);
        Note underProblem = second.problem();
        // one painted while the texture itself is not: easily done, the two look the same to start with
        Note noPaint = painted != 0 || second.drawn() == null ? null : Note.of("taczspray.studio.in_file",
                CustomFinish.UNDER, pixels(second.painted()) + " painted, and nothing is painted on "
                        + texture.getFileName() + ": the second layer shows only where paint comes off");
        boolean had = look != null;
        if (painted == 0 && see == null) {
            // no paint and no glass, no finish: what an earlier save wrote is not left for a server to load
            look = null;
            try {
                had |= Files.deleteIfExists(finishDir.resolve(PAINT));
                had |= Files.deleteIfExists(finishDir.resolve(CustomFinish.GLASS));
                for (String file : far == null ? new String[]{CustomFinish.WEAR}
                        : new String[]{CustomFinish.WEAR, CustomFinish.FAR, CustomFinish.FAR_WEAR}) {
                    Files.deleteIfExists(finishDir.resolve(file));
                }
                // what lies there from elsewhere is said once there is a painting to say it of
                write(under, second.known() ? Drawn.NONE : second, new ArrayList<>(), new ArrayList<>());
                if (farUnder != null) {
                    write(farUnder, Drawn.NONE, new ArrayList<>(), new ArrayList<>());
                }
            } catch (IOException e) {
                return new Seen(had, null, Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
            }
            List<Note> remarks = noPaint == null ? List.of() : List.of(noPaint);
            boolean news = !remarks.equals(bareRemarks);
            bareRemarks = remarks;
            return new Seen(had, had ? Note.of("taczspray.studio.bare") : null,
                    underProblem == null ? List.of() : List.of(underProblem), news ? remarks : List.of(), List.of());
        }
        bareRemarks = List.of();
        int glassy = 0;
        int hidden = 0;
        if (see != null) {
            for (byte b : see) {
                hidden += (b & 0xFF) == Picture.GONE ? 1 : 0;
                glassy += b != Picture.SOLID && (b & 0xFF) != Picture.GONE ? 1 : 0;
            }
        }
        // how the paint looks lit is not painted here: it is the picture its painter put in the finish's folder
        int[] lit = null;
        Note litProblem = null;
        try {
            lit = CustomFinish.readLit(finishDir.resolve(CustomFinish.LIT), w, h);
        } catch (IOException | RuntimeException e) {
            litProblem = Note.of("taczspray.studio.in_file", CustomFinish.LIT,
                    FinishReport.reason(e, CustomFinish.LIT));
        }
        // nor are the tiles: their pictures of marks and of frames are put there by hand, and finish.json names them
        Written written = written();
        List<Tiling.Written> tiles = written.tiles();
        List<Note> tileProblems = new ArrayList<>();
        List<String> tileNames = new ArrayList<>();
        List<CustomFinish.TileMark> tileMarks = new ArrayList<>();
        List<Tiling.Strip> strips = new ArrayList<>();
        Map<String, Tiling.Strip> readStrips = new java.util.HashMap<>();
        for (Tiling.Written t : tiles) {
            tileNames.add(t.marks());
            CustomFinish.TileMark marked = null;
            try {
                marked = CustomFinish.readTileMark(finishDir.resolve(t.marks()), w, h);
            } catch (IOException | RuntimeException e) {
                tileProblems.add(Note.of("taczspray.studio.in_file", t.marks(), FinishReport.reason(e, t.marks())));
            }
            tileMarks.add(marked);
            Tiling.Strip strip = null;
            if (!t.game() && !readStrips.containsKey(t.texture())) {
                try {
                    strip = CustomFinish.readStrip(finishDir.resolve(t.texture()), t);
                } catch (IOException | RuntimeException e) {
                    // its reason starts with the picture's name, which the note says already
                    String why = FinishReport.reason(e, t.texture());
                    if (why.startsWith(t.texture() + ": ")) {
                        why = why.substring(t.texture().length() + 2);
                    }
                    tileProblems.add(Note.of("taczspray.studio.in_file", t.texture(), why));
                }
                readStrips.put(t.texture(), strip);
            } else if (!t.game()) {
                // a picture two tiles take is read, and said of, once
                strip = readStrips.get(t.texture());
            }
            strips.add(strip);
        }
        byte[][] planes = null;
        try {
            planes = CustomFinish.tilePlanes(tileNames, tileMarks, w);
        } catch (RuntimeException e) {
            tileProblems.add(Note.of("taczspray.studio.in_file", "tiles", FinishReport.reason(e, FINISH)));
        }
        // the shapes: their groups out of the model as it was saved, the frames of their pictures put there by hand
        // what goes wrong taking them out leaves the shapes as they were: said, and they are drawn as they are
        Note shapesTaken = takeShapes();
        // what goes wrong reading them leaves them out, and the rest of the finish is shown
        List<Note> shapeProblems = new ArrayList<>();
        ShapeModel.Read model = ShapeModel.Read.NONE;
        try {
            model = CustomFinish.readGroups(finishDir, written.shapes());
        } catch (IOException | RuntimeException e) {
            shapeProblems.add(Note.of("taczspray.studio.in_file", ShapeModel.FILE, FinishReport.reason(e,
                    ShapeModel.FILE) + "; the shapes are not drawn, the rest of the finish is"));
        }
        Map<String, ShapeModel.Group> groups = model.groups();
        Map<String, Tiling.Strip> shapeStrips = new java.util.HashMap<>();
        for (Shape.Written sh : written.shapes()) {
            if (sh.game() || shapeStrips.containsKey(sh.texture())) {
                continue;
            }
            Tiling.Strip strip = readStrips.get(sh.texture());
            if (strip == null && !readStrips.containsKey(sh.texture())) {
                try {
                    strip = CustomFinish.readStrip(finishDir.resolve(sh.texture()), sh.animation(),
                            "\"shapes\"");
                } catch (IOException | RuntimeException e) {
                    String why = FinishReport.reason(e, sh.texture());
                    if (why.startsWith(sh.texture() + ": ")) {
                        why = why.substring(sh.texture().length() + 2);
                    }
                    shapeProblems.add(Note.of("taczspray.studio.in_file", sh.texture(), why
                            + "; the shapes are not drawn, the rest of the finish is"));
                }
            }
            if (strip != null) {
                shapeStrips.put(sh.texture(), strip);
            }
        }
        // nor is the picture the finish is shown by: one a server would leave the whole finish out for is said here
        Note iconProblem = null;
        try {
            Icon.read(finishDir);
        } catch (IOException | RuntimeException e) {
            iconProblem = Note.of("taczspray.studio.in_file", "icon", FinishReport.reason(e, "the icon"));
        }
        int[] underOn = second.on(CustomFinish.UNDER, w, h);
        // without marks the paint comes off nowhere, and a second layer shows nowhere
        int[] underShown = readiness == null ? null : underOn;
        Picture.Packed packed = Picture.pack(paint, readiness, see, lit, planes == null ? null : planes[0],
                planes == null ? null : planes[1], underShown);
        if (packed.under() && packed.bytes().length > Picture.MAX_PACKED) {
            // too much with it: the painting is shown without it, when it is not too much already
            packed = Picture.pack(paint, readiness, see, lit, planes == null ? null : planes[0],
                    planes == null ? null : planes[1], null);
            underProblem = Note.of("taczspray.studio.in_file", CustomFinish.UNDER,
                    Note.of("taczspray.studio.too_detailed"));
            second = Drawn.leftOut(underProblem);
            underOn = null;
            underShown = null;
        }
        if (packed.bytes().length > Picture.MAX_PACKED) {
            throw new Told(Note.of("taczspray.studio.too_detailed"));
        }
        Picture picture = new Picture(layout, w, h, packed.bytes(), nearPaper, packed.under());
        // the far model's texture, when the gun has such a model and anything is painted on it. What is wrong with
        // it is said, and the gun's own painting is shown without it
        FarRead farRead = null;
        Note farProblem = null;
        try {
            farRead = readFar();
        } catch (Told e) {
            farProblem = e.note;
        }
        Picture farPicture = farRead == null ? null : farRead.picture();
        Marks farMarks = farRead == null ? null : farRead.marks();
        int farPainted = farRead == null ? 0 : farRead.painted();
        Drawn farSecond = farRead == null ? null : farRead.under();
        int[] swatch = CustomFinish.swatch(paint, w);
        List<Note> problems = new ArrayList<>();
        List<Note> remarks = new ArrayList<>();
        CustomFinish parsed = null;
        CustomLook read = null;
        boolean started = false;
        if (noPaint != null) {
            remarks.add(noPaint);
        } else if (underOn != null) {
            remarks.addAll(underNotes(under, second, underOn, paint, readiness, see, CustomFinish.WEAR));
        }
        if (farSecond != null) {
            remarks.addAll(farUnderNotes(farRead, readiness != null, picture.under()));
        }
        // a group meant as a shape and named in capitals is taken for a part of the gun: nothing would say why
        for (String group : miscased) {
            remarks.add(Note.of("taczspray.studio.in_file", StudioFiles.MODEL, "the group " + group + " is no "
                    + "shape: a shape's group is named in lower case, shape_ then lower-case letters, digits and _, "
                    + "like shape_xp. Rename it in Blockbench's Outliner"));
        }
        try {
            Path json = finishDir.resolve(FINISH);
            if (!Files.exists(json)) {
                started = true;
                Files.createDirectories(finishDir);
                // only ever where there is none: the file is the player's from then on
                Files.write(json, StudioFiles.finishJson(name, gun, layout, nearPaper, farPaper)
                                .getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
            try {
                JsonObject o = FinishReport.top(JsonParser.parseString(Files.readString(json)), FINISH);
                for (String unread : FinishReport.unknownFields(o)) {
                    remarks.add(Note.of("taczspray.studio.in_file", FINISH, unread));
                }
                Tiling.Folder tileFolder = new Tiling.Folder(w / ownWidth, strips);
                try {
                    // what the shapes take that did not read is said already: the finish is shown without them,
                    // with everything else it has
                    parsed = CustomFinish.parse(name, shapeProblems.isEmpty() ? o : unshaped(o), CustomFinish.SWATCH,
                            swatch, picture, farPicture, null, tileFolder, new Shape.Folder(groups, shapeStrips,
                            model.others()));
                } catch (Shape.Ungrouped e) {
                    // so is a shape listed whose group the model does not have
                    problems.add(Note.of("taczspray.studio.in_file", FINISH, FinishReport.reason(e, FINISH)
                            + "; the shapes are not drawn, the rest of the finish is"));
                    parsed = CustomFinish.parse(name, unshaped(o), CustomFinish.SWATCH, swatch, picture, farPicture,
                            null, tileFolder, Shape.Folder.NONE);
                }
                read = parsed.look();
                // a tile on what is not painted shows nothing: that is said, the rest is shown
                for (int t = 0; t < read.tilings().size() && planes != null; t++) {
                    int off = CustomFinish.offPaint(paint, see, planes[0], t + 1);
                    if (off > 0) {
                        remarks.add(Note.of("taczspray.studio.in_file", read.tilings().get(t).marks(), off
                                + (off == 1 ? " pixel it marks is on no paint, and shows nothing"
                                : " pixels it marks are on no paint, and show nothing")));
                    }
                }
                // a texture this game does not have: the tile shows as painted here, and the like elsewhere
                for (String texture : missingTextures(read, frames)) {
                    boolean tiled = read.tilings().stream().anyMatch(t -> t.texture().equals(texture));
                    boolean shaped = read.shapes().stream().anyMatch(sh -> sh.texture().equals(texture));
                    remarks.add(Note.of("taczspray.studio.in_file", FINISH, "this game could not take " + texture
                            + " from its resources (it has none of that name, or it is larger than tiles take), so the"
                            + (tiled ? " tiles that take it show " + PAINT + "'s colours" : "")
                            + (tiled && shaped ? ", and the" : "")
                            + (shaped ? " shapes that take it are not drawn" : "")));
                }
                for (int i = 0; i < read.inside().size(); i++) {
                    insideNotes(read.inside().get(i), read.inside().size() == 1 ? "" : "item " + (i + 1) + ": ",
                            problems, remarks);
                }
                for (Shape shape : read.shapes()) {
                    shapeNotes(shape, problems, remarks);
                }
                // more pieces together than a client draws, as it counts them: the game's textures as this game has
                // them, one it cannot read as the fewest pieces it could come to
                for (String crowded : CustomFinish.crowded(read.shapes(), sh -> sh.strip() != null
                        ? new int[]{sh.strip().width(), sh.strip().height()} : frameSizes.apply(sh.texture()))) {
                    problems.add(Note.of("taczspray.studio.bad_shape", crowded));
                }
                for (String group : model.others()) {
                    remarks.add(Note.of("taczspray.studio.in_file", ShapeModel.FILE, "the model has the group "
                            + group + ", and \"shapes\" in " + FINISH + " does not list it, so it is not drawn"));
                }
            } catch (CharacterCodingException | RuntimeException e) {
                // a lit picture, or a tile's picture, that does not read is why "lit" or a tile has nothing to show:
                // that is said, not this
                if ((litProblem == null || !(e instanceof CustomLook.NoLit))
                        && ((tileProblems.isEmpty() && shapeProblems.isEmpty()) || !(e instanceof Tiling.Unread))
                        && (shapeProblems.isEmpty() || !(e instanceof Shape.Ungrouped))) {
                    problems.add(Note.of("taczspray.studio.bad_finish", FinishReport.reason(e, FINISH)));
                }
            }
            if (read == null) {
                // the painting is still shown, by the finish.json a painting starts with, and so without tiles
                Picture untiled = planes == null ? picture : Picture.of(layout, w, h, paint, readiness, see, lit, null,
                        null, underShown).onPaper(nearPaper);
                read = CustomFinish.parse(name, JsonParser.parseString(StudioFiles.finishJson(name, gun, layout))
                        .getAsJsonObject(), CustomFinish.SWATCH, swatch, untiled, farPicture).look();
            }
            // the marks first: a server reloading between the two reads the new marks with the old paint, never paint
            // that comes off where its painter did not say
            put(finishDir.resolve(CustomFinish.WEAR), readiness == null ? null : wearMarks.image());
            write(under, painted == 0 && second.known() ? Drawn.NONE : second, problems, remarks);
            put(finishDir.resolve(CustomFinish.GLASS), see == null ? null : glassMarks.image());
            // a session without the far model (laid out otherwise here, its files in the work folder gone, or none
            // to paint) has nothing to say about the far pictures: those in the finish folder are left as they are
            if (far != null) {
                put(finishDir.resolve(CustomFinish.FAR_WEAR), farMarks == null ? null : farMarks.image());
                if (farSecond != null) {
                    write(farUnder, farPicture == null && farSecond.known() ? Drawn.NONE : farSecond, problems,
                            remarks);
                }
            }
            put(finishDir.resolve(PAINT), painted == 0 ? null : image(paint, w, h));
            if (far != null) {
                put(finishDir.resolve(CustomFinish.FAR),
                        farPicture == null ? null : image(farRead.paint(), farPicture.width(), farPicture.height()));
            }
        } catch (IOException e) {
            // the finish folder, not the texture: the painting shown stays the one written
            throw new Unwritten(e);
        }
        look = read;
        Note status = glassy + hidden + farPainted == 0 ? Note.of("taczspray.studio.updated", painted)
                : Note.of("taczspray.studio.updated_all", painted, glassy, hidden, farPainted);
        problems.addAll(tileProblems);
        problems.addAll(shapeProblems);
        for (Note other : new Note[]{shapesTaken, litProblem, iconProblem, underProblem, farProblem,
                farSecond == null ? null : farSecond.problem()}) {
            if (other != null) {
                problems.add(other);
            }
        }
        // what the files came to, and what in them does nothing: said when a save of anything but the paint makes it
        // something else, and again after anything went wrong, so that putting a mistake right is answered. Never of
        // the finish.json a painting starts with, whether just written or standing in for one that does not read
        // a field nothing reads is said while the file is refused too: it is often why
        List<Note> told = new ArrayList<>();
        if (parsed != null) {
            String files;
            try {
                // the tiles counted as the picture keeps them: on paint that shows
                files = FinishReport.read(parsed, paint, lit, readiness,
                        planes == null ? null : picture.pixels().tiling(), see, painted == 0 ? null : underOn, frames);
            } catch (RuntimeException e) {
                // saying what was read never stands in the way of showing it
                files = "";
            }
            String now = files + remarks;
            if (started) {
                said = now;
            } else if (said == null || (beyondPaint && (owed || !now.equals(said)))) {
                if (!files.isEmpty()) {
                    told.add(Note.of("taczspray.studio.read", files));
                }
                said = now;
            } else {
                // the paint alone changes the counts and nothing else: taken note of, not said
                remarks.clear();
                said = now;
            }
            owed = false;
            beyondPaint = false;
        }
        return new Seen(true, status, problems, remarks, told);
    }

    /** The tiles and the shapes {@code finish.json} lists. */
    private record Written(List<Tiling.Written> tiles, List<Shape.Written> shapes) {
        static final Written NONE = new Written(List.of(), List.of());
    }

    /**
     * The tiles and the shapes {@code finish.json} lists, as far as it reads; none where it does not, which is said
     * where it is read. The pictures they name are watched from now on: a save of one of them alone is read as a save
     * of the finish's.
     */
    private Written written() {
        Path json = finishDir.resolve(FINISH);
        List<Tiling.Written> tiles;
        List<Shape.Written> shapes;
        try {
            if (!Files.isRegularFile(json)) {
                return Written.NONE;
            }
            JsonObject o = FinishReport.top(JsonParser.parseString(Files.readString(json)), FINISH);
            tiles = o.has("tiles") ? Tiling.parseAll(o.get("tiles"), CustomFinish.RESERVED) : List.of();
            shapes = o.has("shapes") ? Shape.parseAll(o.get("shapes"), CustomFinish.RESERVED) : List.of();
        } catch (IOException | RuntimeException e) {
            // the pictures watched so far go on being watched, so that putting one of them right is seen
            return Written.NONE;
        }
        Set<Path> all = new LinkedHashSet<>(fixed);
        for (Tiling.Written t : tiles) {
            all.add(finishDir.resolve(t.marks()));
            if (!t.game()) {
                all.add(finishDir.resolve(t.texture()));
            }
        }
        for (Shape.Written sh : shapes) {
            if (!sh.game()) {
                all.add(finishDir.resolve(sh.texture()));
            }
        }
        watched = List.copyOf(all);
        return new Written(tiles, shapes);
    }

    /**
     * Takes the shapes' groups out of the model when it was saved since they last were, into
     * {@code shapes.geo.json}; takes that away when the model had some the last time and has none now (its painter
     * deleted them). A model that has none, and had none, leaves the file as it is: a painting just opened has the
     * gun's model as the gun pack has it, and the file may have been put there by hand.
     *
     * @return what went wrong, or null
     */
    @Nullable
    private Note takeShapes() {
        Path model = work.resolve(StudioFiles.MODEL);
        Stamp now = Stamp.of(model);
        if (now.equals(shapesFrom)) {
            return null;
        }
        shapesFrom = now;
        Path file = finishDir.resolve(ShapeModel.FILE);
        try {
            if (Stamp.GONE.equals(now)) {
                return null;
            }
            String saved = Files.readString(model);
            String text = ShapeModel.extract(saved);
            miscased = ShapeModel.miscased(saved);
            boolean had = Boolean.TRUE.equals(hadShapes);
            hadShapes = text != null;
            if (text == null) {
                if (had) {
                    Files.deleteIfExists(file);
                }
                return null;
            }
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            if (Files.isRegularFile(file) && java.util.Arrays.equals(Files.readAllBytes(file), bytes)) {
                return null;
            }
            Files.createDirectories(finishDir);
            Path part = file.resolveSibling(ShapeModel.FILE + ".part");
            Files.write(part, bytes);
            try {
                Files.move(part, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return null;
        } catch (IOException | RuntimeException e) {
            // the shapes stay as they were last taken out
            return Note.of("taczspray.studio.in_file", StudioFiles.MODEL, FinishReport.reason(e, StudioFiles.MODEL)
                    + "; the shapes are as they were before");
        }
    }

    /** The files a save is looked for in now: some always, and those finish.json last named. */
    List<Path> watched() {
        return watched;
    }

    /**
     * What is painted on the far model's texture, with the marks of where it comes off.
     *
     * @return null when the gun has no such model; without a picture when nothing is painted on it
     * @throws Told when what was saved cannot be a painting; the note names the file
     */
    @Nullable
    private FarRead readFar() throws IOException {
        if (far == null || !Files.isRegularFile(far.texture())) {
            return null;
        }
        reading = far.texture();
        String file = far.texture().getFileName().toString();
        BufferedImage image;
        try {
            image = readImage(far.texture(), (w, h) -> fits(w, h, far.width(), far.height()));
        } catch (Told e) {
            throw new Told(Note.of("taczspray.studio.in_file", file, e.note));
        }
        int w = image.getWidth();
        int h = image.getHeight();
        int[] saved = Images.argb(image);
        int[] paint = StudioFiles.paint(far.own(), far.width(), far.height(), saved, w, h);
        if (StudioFiles.enlargedUnscaled(far.own(), far.width(), far.height(), saved, w, h)) {
            throw new Told(Note.of("taczspray.studio.in_file", file, Note.of("taczspray.studio.not_scaled")));
        }
        int painted = StudioFiles.painted(paint);
        Drawn second = read(farUnder);
        if (painted == 0) {
            return new FarRead(null, paint, null, 0, second);
        }
        Marks marks = marks(far.wear(), StudioFiles.wearGround(far.own()), far.own(), far.width(), far.height());
        byte[] readiness = marks == null ? null : Picture.readiness(marks.made(), marks.width(), w, h);
        Picture.Packed packed = Picture.pack(paint, readiness, null, null, null, null,
                second.on(CustomFinish.FAR_UNDER, w, h));
        if (packed.under() && packed.bytes().length > Picture.MAX_PACKED) {
            packed = Picture.pack(paint, readiness, null, null, null, null, null);
            second = Drawn.leftOut(Note.of("taczspray.studio.in_file", CustomFinish.FAR_UNDER,
                    Note.of("taczspray.studio.too_detailed")));
        }
        if (packed.bytes().length > Picture.MAX_PACKED) {
            throw new Told(Note.of("taczspray.studio.in_file", file, Note.of("taczspray.studio.too_detailed")));
        }
        return new FarRead(new Picture(layout, w, h, packed.bytes(), farPaper, packed.under()), paint,
                readiness == null ? null : marks, painted, second);
    }

    /**
     * What to say of the far model's second layer that will not do what was meant, or that is missed.
     *
     * @param nearMarks whether the gun's paint comes off anywhere, by whose marks a far model with none of its own goes
     * @param nearUnder whether the gun has a second layer that shows
     */
    private List<Note> farUnderNotes(FarRead read, boolean nearMarks, boolean nearUnder) {
        Drawn second = read.under();
        if (read.picture() == null) {
            return second.drawn() == null ? List.of() : List.of(Note.of("taczspray.studio.in_file",
                    CustomFinish.FAR_UNDER, pixels(second.painted()) + " painted, and nothing is painted on "
                            + far.texture().getFileName() + ": the second layer shows only where paint comes off"));
        }
        // marks of its own on none of its paint are none: it goes by the gun's then
        byte[] readiness = read.picture().pixels().readiness();
        if (second.drawn() != null) {
            // without marks of its own it goes by the gun's, and where those come to lie is not known here
            return readiness == null && nearMarks ? List.of() : underNotes(farUnder, second,
                    second.on(CustomFinish.FAR_UNDER, read.picture().width(), read.picture().height()), read.paint(),
                    readiness, null, CustomFinish.FAR_WEAR);
        }
        boolean missed = readiness != null && nearUnder && second.known() && second.problem() == null;
        return !missed ? List.of() : List.of(Note.of(
                "taczspray.studio.in_file", CustomFinish.FAR_UNDER, "nothing is painted on it, and "
                        + CustomFinish.FAR_WEAR + " marks where the far model's paint comes off: there the far model, "
                        + "which other players see, shows the gun as it is"));
    }

    /** @throws Told when a saved texture is not the gun's texture's size, or 2 or 4 times it, or is too large */
    private static void fits(int w, int h, int ownWidth, int ownHeight) {
        try {
            Picture.times(w, h, ownWidth, ownHeight);
        } catch (IllegalArgumentException e) {
            throw new Told(Note.of("taczspray.studio.bad_size", w, h, ownWidth, ownHeight));
        }
        if (w > Picture.MAX_SIDE || h > Picture.MAX_SIDE) {
            throw new Told(Note.of("taczspray.studio.too_large", w, h, Picture.MAX_SIDE));
        }
    }

    /**
     * What the painter marked on a dim copy of a texture: whatever is no longer that copy, as greys. Only the marks
     * leave the work folder, nothing of the gun's own texture.
     *
     * @param ground the copy as it was written, {@code width} by {@code height}
     * @param theGun the texture the copy was made from
     * @return the marks, or null when the file is not there
     * @throws Told when the file is not that texture's shape
     */
    @Nullable
    private Marks marks(Path file, int[] ground, int[] theGun, int width, int height) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        reading = file;
        BufferedImage marked;
        try {
            marked = readImage(file, (mw, mh) -> {
                Picture.times(mw, mh, width, height);
                Picture.checkSize(mw, mh);
            });
        } catch (IllegalArgumentException e) {
            throw new Told(Note.of("taczspray.studio.failed", file.getFileName() + ": " + e.getMessage()));
        }
        int mw = marked.getWidth();
        int mh = marked.getHeight();
        int[] savedMarks = Images.argb(marked);
        if (StudioFiles.enlargedUnscaled(ground, width, height, savedMarks, mw, mh)) {
            throw new Told(Note.of("taczspray.studio.in_file", file.getFileName().toString(),
                    Note.of("taczspray.studio.not_scaled")));
        }
        // the gun's texture, or another dim copy of it, saved under this name is no mark anywhere
        return new Marks(StudioFiles.marks(ground, width, height, savedMarks, mw, mh, theGun,
                StudioFiles.wearGround(theGun), StudioFiles.glassGround(theGun)), mw, mh);
    }

    /**
     * The textures of the game's a look's tiles take that the game cannot read, each once.
     *
     * @param frames as {@link #framing}; null where nothing is known of the game's textures, and none is said
     */
    static List<String> missingTextures(CustomLook look, @Nullable ToIntFunction<String> frames) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (Tiling t : look.tilings()) {
            if (frames != null && t.game() && frames.applyAsInt(t.texture()) < 0) {
                out.add(t.texture());
            }
        }
        for (Shape sh : look.shapes()) {
            if (frames != null && sh.game() && frames.applyAsInt(sh.texture()) < 0) {
                out.add(sh.texture());
            }
        }
        return List.copyOf(out);
    }

    /**
     * What to say of a look's tiles marking pixels the gun's texture lays outside the parts this mod knows: those
     * show the tile's first frame only.
     *
     * @param loose how many such pixels each tile marks, as the client counted them when it drew the painting
     */
    public static List<Note> looseNotes(CustomLook look, int[] loose) {
        List<Note> out = new ArrayList<>();
        for (int t = 0; t < look.tilings().size() && t < loose.length; t++) {
            Tiling tile = look.tilings().get(t);
            int n = loose[t];
            if (n > 0) {
                out.add(Note.of("taczspray.studio.in_file", tile.marks(), n + (n == 1 ? " pixel it marks is"
                        : " pixels it marks are") + " on parts of the gun's texture this mod does not know, and "
                        + (n == 1 ? "shows" : "show") + " the first frame of " + tile.texture() + " only"));
            }
        }
        return out;
    }

    /**
     * What only shows here about an item a finish puts inside the gun: a part the gun does not have, an item the game
     * does not (the finish is shown all the same, without the item), and what will not do what was meant, a part to
     * be seated in that the item's own is not inside, a part TaCZ shows only at times.
     *
     * @param which which of several items, as a note begins: {@code "item 2: "}, or nothing for the only one
     */
    private void insideNotes(Inside inside, String which, List<Note> problems, List<Note> remarks) {
        String bone = inside.bone();
        boolean known = skeleton.isEmpty()
                // the editor's model leaves cartridges and the like out: nothing is known of such a name from it
                ? bones.isEmpty() || bones.contains(bone) || StudioFiles.leftOut(bone)
                : skeleton.has(bone);
        if (!known) {
            String meant = skeleton.isEmpty() ? Words.meant(bone, bones) : skeleton.meant(bone);
            problems.add(Note.of("taczspray.studio.bad_inside", which + "\"bone\": this gun has no part called "
                    + bone + (meant != null ? ". The closest name is " + meant
                    : ". Copy the folder's name from Blockbench's Outliner. Cartridge folders are only in the gun "
                    + "pack's own model")));
        } else if (skeleton.shownAtTimes(bone)) {
            remarks.add(Note.of("taczspray.studio.in_file", FINISH, which + "\"bone\": " + bone + " is a part TaCZ "
                    + "draws only some of the time (a cartridge only while the gun is loaded). The item is drawn only "
                    + "then"));
        }
        Inside.Seated seated = inside.seated();
        if (seated != null && known) {
            boolean there = skeleton.isEmpty()
                    ? bones.isEmpty() || bones.contains(seated.bone()) || StudioFiles.leftOut(seated.bone())
                    : skeleton.has(seated.bone());
            if (!there) {
                // the item is drawn all the same, with its part: a remark, not an item that is not shown
                String meant = skeleton.isEmpty() ? Words.meant(seated.bone(), bones) : skeleton.meant(seated.bone());
                remarks.add(Note.of("taczspray.studio.in_file", FINISH, which + "\"seated\": \"bone\": this gun has "
                        + "no part called " + seated.bone() + (meant != null ? ". The closest name is " + meant : "") + "."
                        + " The item is drawn as if \"seated\" were not there"));
            } else if (!skeleton.isEmpty() && !skeleton.around(bone).contains(seated.bone())) {
                List<String> outward = skeleton.partsAround(bone);
                remarks.add(Note.of("taczspray.studio.in_file", FINISH, which + "\"seated\": \"bone\" "
                        + seated.bone() + " is not a part that " + bone + " is inside, so \"seated\" does nothing"
                        + (outward.isEmpty() ? "" : ". Going outward from " + bone + ": "
                        + String.join(", ", outward) + ". Write the one that is the gun's body")));
            }
        }
        if (!items.test(inside.item())) {
            problems.add(Note.of("taczspray.studio.bad_inside", which + "there is no item " + inside.item()
                    + " in this game"));
        }
    }

    /**
     * What only shows here about a shape: a part to hang on the gun does not have (the shape is not drawn), one TaCZ
     * shows only at times, and faces cut into more pieces than are drawn.
     */
    private void shapeNotes(Shape shape, List<Note> problems, List<Note> remarks) {
        String bone = shape.bone();
        boolean known = skeleton.isEmpty()
                ? bones.isEmpty() || bones.contains(bone) || StudioFiles.leftOut(bone)
                : skeleton.has(bone);
        if (!known) {
            String meant = skeleton.isEmpty() ? Words.meant(bone, bones) : skeleton.meant(bone);
            problems.add(Note.of("taczspray.studio.bad_shape", shape.name() + " is inside " + bone + ", and this gun "
                    + "has no part called " + bone + (meant != null ? ". The closest name is " + meant + ". In Blockbench's "
                    + "Outliner, drag the group into that part's folder" : ". In Blockbench's Outliner, drag the "
                    + "group into the folder of the part it goes with")));
        } else if (skeleton.shownAtTimes(bone)) {
            remarks.add(Note.of("taczspray.studio.in_file", ShapeModel.FILE, shape.name() + " is inside " + bone
                    + ", a part TaCZ draws only some of the time (a cartridge only while the gun is loaded). The "
                    + "shape is drawn only then"));
        }
    }

    /** {@code finish.json} without its {@code "shapes"}: the finish as it is shown when they cannot be. */
    private static JsonObject unshaped(JsonObject json) {
        JsonObject copy = json.deepCopy();
        copy.remove("shapes");
        return copy;
    }

    private static BufferedImage image(int[] argb, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        return image;
    }

    /** Writes a file of the finish, or takes it away when there is nothing for it to hold. */
    private static void put(Path file, @Nullable BufferedImage image) throws IOException {
        if (image == null) {
            Files.deleteIfExists(file);
        } else {
            replace(file, image);
        }
    }

    /** @throws IOException when the file is not there, too large or no image; whatever {@code size} throws passes */
    private static BufferedImage readImage(Path file, Images.SizeCheck size) throws IOException {
        if (Files.size(file) > MAX_TEXTURE_FILE) {
            throw new IOException("over " + (MAX_TEXTURE_FILE >> 20) + " MB");
        }
        try {
            return Images.read(file, (w, h) -> {
                try {
                    size.check(w, h);
                } catch (Told e) {
                    throw e;
                } catch (IllegalArgumentException e) {
                    throw new Unfit(e.getMessage());
                }
            });
        } catch (Unfit e) {
            throw new IllegalArgumentException(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw new IOException("not an image");
        }
    }

    /** What a size check said, kept apart from a file that is no image at all. */
    private static final class Unfit extends RuntimeException {
        Unfit(String message) {
            super(message, null, false, false);
        }
    }

    /** Written beside it and moved over it: a server reloading at this moment reads the old file or the new. */
    private static void replace(Path file, BufferedImage image) throws IOException {
        Path part = file.resolveSibling(file.getFileName() + ".part");
        writeImage(part, image);
        try {
            Files.move(part, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void writeImage(Path file, BufferedImage image) throws IOException {
        Files.createDirectories(file.getParent());
        if (!ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("could not write " + file);
        }
    }

    private static void write(Path file, byte[] content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }
}
