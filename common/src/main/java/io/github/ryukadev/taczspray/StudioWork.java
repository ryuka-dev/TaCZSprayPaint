package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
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
 * studio/&lt;name&gt;/original.png                the same texture, never touched again: what is not paint
 * studio/&lt;name&gt;/models/far.geo.json          the model drawn at a distance, when the gun has one, with
 * studio/&lt;name&gt;/textures/entity/far.png     its texture to paint on,
 * studio/&lt;name&gt;/textures/entity/far_wear.png its marks of where the paint comes off, and
 * studio/&lt;name&gt;/far_original.png            its texture untouched
 * studio/&lt;name&gt;/studio.json                 which gun and texture layout this is for
 * finishes/&lt;name&gt;/paint.png                 the paint alone, written whenever the texture is saved, and taken
 *                                          away when nothing is painted any more
 * finishes/&lt;name&gt;/wear.png                  the marks, while there are any
 * finishes/&lt;name&gt;/glass.png                 the glass marks, while there are any
 * finishes/&lt;name&gt;/far.png, far_wear.png     the same for the far model, while it is painted
 * finishes/&lt;name&gt;/finish.json               written once, then the player's to edit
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
    private record FarRead(Picture picture, int[] paint, @Nullable Marks marks, int painted) {
    }

    /** The finish folder could not be written; it may be that a server is reading it this moment. */
    private static final class Unwritten extends IOException {
        Unwritten(IOException cause) {
            super(String.valueOf(cause.getMessage()), cause);
        }
    }

    /** What a painter marked on a dim copy of a texture: the marks alone, ARGB row by row. */
    private record Marks(int[] made, int width, int height) {
        BufferedImage image() {
            return StudioWork.image(made, width, height);
        }
    }

    private static final int FINISH_AT = 1;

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
    /** The bones of the model written for the editor: what is gone by while the gun's own model is not known. */
    private final Set<String> bones;
    /** The parts the gun has, by the gun pack's own model. */
    private Skeleton skeleton = Skeleton.NONE;
    /** The files a save may change; {@link #FINISH_AT} is finish.json's place among them. */
    private final Path[] watched;
    private Predicate<String> items = id -> true;
    /** What was last said of the finish's files, so that it is said again only when it is something else. */
    @Nullable
    private String said;
    /** Something went wrong since: what the files come to is said again once they read, changed or not. */
    private boolean owed;
    /** Whether the save being read changed more than the paint: the paint alone says nothing new of the files. */
    private boolean beyondPaint;
    @Nullable
    private CustomLook look;
    @Nullable
    private Stamp[] seen;
    @Nullable
    private Stamp[] done;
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
                       int ownHeight, @Nullable Far far) {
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
        this.reading = texture;
        Path json = finishDir.resolve(FINISH);
        // the finish folder's own: how the paint looks lit and the picture it is shown by are put there by hand
        Path lit = finishDir.resolve(CustomFinish.LIT);
        Path png = finishDir.resolve(Icon.PNG);
        Path gif = finishDir.resolve(Icon.GIF);
        this.watched = far == null ? new Path[]{texture, json, wear, glass, lit, png, gif}
                : new Path[]{texture, json, wear, glass, lit, png, gif, far.texture(), far.wear()};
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
            Far farFiles = writeFar(work, layouts, layout, far);
            write(work.resolve(StudioFiles.ABOUT), StudioFiles.aboutJson(gun, layout).getBytes(StandardCharsets.UTF_8));
            return new StudioWork(name, gun, layout, work, finishDir, argb.clone(), width, height, farFiles)
                    .modelled(geoJson);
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
        // last: that it is there says the others are
        writeImage(work.resolve(FAR_ORIGINAL), image);
        return new Far(texture, marks, far.argb().clone(), far.width(), far.height());
    }

    /** Takes back what a start that failed half way wrote, so that the name is free again. Only our own files. */
    static void discard(Path work) {
        for (String file : new String[]{StudioFiles.MODEL, StudioFiles.TEXTURE, StudioFiles.WEAR, StudioFiles.GLASS,
                StudioFiles.FAR_MODEL, StudioFiles.FAR_TEXTURE, StudioFiles.FAR_WEAR, FAR_ORIGINAL, ORIGINAL,
                StudioFiles.ABOUT}) {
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
        if (!CustomLook.FOLDER.matcher(name).matches()
                || !Files.isRegularFile(studio.resolve(name).resolve(StudioFiles.ABOUT))) {
            throw new Refused(Note.of("taczspray.studio.no_such", name));
        }
        Path work = studio.resolve(name);
        Path finishDir = finishes.resolve(name);
        try {
            String[] about = StudioFiles.about(Files.readString(work.resolve(StudioFiles.ABOUT)));
            if (!about[1].equals(layouts.of(about[0]))) {
                throw new Refused(Note.of("taczspray.studio.other_layout", name, about[0]));
            }
            // saving writes paint.png there: never over a finish that came from somewhere else since
            if (!ours(finishDir.resolve(FINISH), about[0], about[1])) {
                throw new Refused(Note.of("taczspray.studio.other_finish", name));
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
                    openFar(work, layouts, about[0], about[1], farOf));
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
                        || Files.exists(work.resolve(StudioFiles.FAR_WEAR))) {
                    // what was painted on them cannot be told from the gun's texture without it
                    ModLog.LOG.warn("Painting {}: {} is gone, so its far model is left out. Delete {} and {} as "
                            + "well to have all three written afresh", work.getFileName(), FAR_ORIGINAL,
                            StudioFiles.FAR_TEXTURE, StudioFiles.FAR_WEAR);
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
     * Looks at the painting's files. When a texture, its marks or {@code finish.json} changed and have stayed the
     * same since the time before (the editor is done writing), reads them, writes the finish for a server and has it
     * ready.
     *
     * @return what came of it, or null when there was nothing to do
     */
    @Nullable
    public Seen poll() {
        Stamp[] now = new Stamp[watched.length];
        for (int i = 0; i < now.length; i++) {
            now[i] = Stamp.of(watched[i]);
        }
        if (Arrays.equals(now, done)) {
            return null;
        }
        if (!Arrays.equals(now, seen)) {
            seen = now;
            return null;
        }
        // kept until the files have read: a save that only puts the paint right still answers what came before it
        for (int i = 0; i < now.length; i++) {
            beyondPaint |= i != 0 && (far == null || !watched[i].equals(far.texture()))
                    && (done == null || !now[i].equals(done[i]));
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
        if (now[FINISH_AT].equals(Stamp.GONE)) {
            now[FINISH_AT] = Stamp.of(watched[FINISH_AT]);
        }
        done = now;
        seen = now;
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
        boolean had = look != null;
        if (painted == 0 && see == null) {
            // no paint and no glass, no finish: what an earlier save wrote is not left for a server to load
            look = null;
            try {
                had |= Files.deleteIfExists(finishDir.resolve(PAINT));
                had |= Files.deleteIfExists(finishDir.resolve(CustomFinish.GLASS));
                for (String file : new String[]{CustomFinish.WEAR, CustomFinish.FAR, CustomFinish.FAR_WEAR}) {
                    Files.deleteIfExists(finishDir.resolve(file));
                }
            } catch (IOException e) {
                return new Seen(had, null, Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
            }
            return new Seen(had, had ? Note.of("taczspray.studio.bare") : null, null);
        }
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
        // nor is the picture the finish is shown by: one a server would leave the whole finish out for is said here
        Note iconProblem = null;
        try {
            Icon.read(finishDir);
        } catch (IOException | RuntimeException e) {
            iconProblem = Note.of("taczspray.studio.in_file", "icon", FinishReport.reason(e, "the icon"));
        }
        byte[] packed = Picture.pack(paint, readiness, see, lit);
        if (packed.length > Picture.MAX_PACKED) {
            throw new Told(Note.of("taczspray.studio.too_detailed"));
        }
        Picture picture = new Picture(layout, w, h, packed);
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
        int[] swatch = CustomFinish.swatch(paint, w);
        List<Note> problems = new ArrayList<>();
        List<Note> remarks = new ArrayList<>();
        CustomFinish parsed = null;
        CustomLook read = null;
        boolean started = false;
        try {
            Path json = finishDir.resolve(FINISH);
            if (!Files.exists(json)) {
                started = true;
                Files.createDirectories(finishDir);
                // only ever where there is none: the file is the player's from then on
                Files.write(json, StudioFiles.finishJson(name, gun, layout).getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
            try {
                JsonObject o = FinishReport.top(JsonParser.parseString(Files.readString(json)), FINISH);
                for (String unread : FinishReport.unknownFields(o)) {
                    remarks.add(Note.of("taczspray.studio.in_file", FINISH, unread));
                }
                parsed = CustomFinish.parse(name, o, CustomFinish.SWATCH, swatch, picture, farPicture);
                read = parsed.look();
                for (int i = 0; i < read.inside().size(); i++) {
                    insideNotes(read.inside().get(i), read.inside().size() == 1 ? "" : "item " + (i + 1) + ": ",
                            problems, remarks);
                }
            } catch (CharacterCodingException | RuntimeException e) {
                // a lit picture that does not read is why "lit" has nothing to show: that is said, not this
                if (litProblem == null || !(e instanceof CustomLook.NoLit)) {
                    problems.add(Note.of("taczspray.studio.bad_finish", FinishReport.reason(e, FINISH)));
                }
            }
            if (read == null) {
                // the painting is still shown, by the finish.json a painting starts with
                read = CustomFinish.parse(name, JsonParser.parseString(StudioFiles.finishJson(name, gun, layout))
                        .getAsJsonObject(), CustomFinish.SWATCH, swatch, picture, farPicture).look();
            }
            // the marks first: a server reloading between the two reads the new marks with the old paint, never paint
            // that comes off where its painter did not say
            put(finishDir.resolve(CustomFinish.WEAR), readiness == null ? null : wearMarks.image());
            put(finishDir.resolve(CustomFinish.GLASS), see == null ? null : glassMarks.image());
            put(finishDir.resolve(CustomFinish.FAR_WEAR), farMarks == null ? null : farMarks.image());
            put(finishDir.resolve(PAINT), painted == 0 ? null : image(paint, w, h));
            put(finishDir.resolve(CustomFinish.FAR),
                    farPicture == null ? null : image(farRead.paint(), farPicture.width(), farPicture.height()));
        } catch (IOException e) {
            // the finish folder, not the texture: the painting shown stays the one written
            throw new Unwritten(e);
        }
        look = read;
        Note status = glassy + hidden + farPainted == 0 ? Note.of("taczspray.studio.updated", painted)
                : Note.of("taczspray.studio.updated_all", painted, glassy, hidden, farPainted);
        for (Note other : new Note[]{litProblem, iconProblem, farProblem}) {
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
                files = FinishReport.read(parsed, paint, lit, readiness);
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

    /**
     * What is painted on the far model's texture, with the marks of where it comes off.
     *
     * @return null when the gun has no such model, or nothing is painted on it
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
        if (painted == 0) {
            return null;
        }
        Marks marks = marks(far.wear(), StudioFiles.wearGround(far.own()), far.own(), far.width(), far.height());
        byte[] readiness = marks == null ? null : Picture.readiness(marks.made(), marks.width(), w, h);
        byte[] packed = Picture.pack(paint, readiness);
        if (packed.length > Picture.MAX_PACKED) {
            throw new Told(Note.of("taczspray.studio.in_file", file, Note.of("taczspray.studio.too_detailed")));
        }
        return new FarRead(new Picture(layout, w, h, packed), paint, readiness == null ? null : marks, painted);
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
                    + bone + (meant != null ? ". Did you mean " + meant + "?"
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
                        + "no part called " + seated.bone() + (meant != null ? ". Did you mean " + meant + "?" : ".")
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
