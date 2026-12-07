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
import java.util.List;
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
 * studio/&lt;name&gt;/original.png                the same texture, never touched again: what is not paint
 * studio/&lt;name&gt;/studio.json                 which gun and texture layout this is for
 * finishes/&lt;name&gt;/paint.png                 the paint alone, written whenever the texture is saved, and taken
 *                                          away when nothing is painted any more
 * finishes/&lt;name&gt;/wear.png                  the marks, while there are any
 * finishes/&lt;name&gt;/finish.json               written once, then the player's to edit
 * </pre>
 *
 * The work folder holds the gun pack's model and texture and stays on the player's computer. The finish folder holds
 * only what the player painted, and is what a server needs.
 *
 * <p>The untouched copy is the one authority on what the gun looked like: paint is whatever differs from it, so a
 * painting goes on being read the same way after the gun pack or a resource pack changes.
 */
public final class StudioWork {
    private static final String ORIGINAL = "original.png";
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
     * @param changed whether {@link StudioWork#look()} is another finish now, so that guns are to be drawn again
     * @param status  what happened, in passing; or null
     * @param problem what went wrong, to be read; or null
     */
    public record Seen(boolean changed, @Nullable Note status, @Nullable Note problem) {
    }

    private final String name;
    private final String gun;
    private final String layout;
    private final Path work;
    private final Path texture;
    private final Path wear;
    private final Path finishDir;
    private final int[] own;
    private final int ownWidth;
    private final int ownHeight;
    @Nullable
    private CustomLook look;
    @Nullable
    private Stamp seenTexture;
    @Nullable
    private Stamp seenFinish;
    @Nullable
    private Stamp doneTexture;
    @Nullable
    private Stamp doneFinish;
    @Nullable
    private Stamp seenWear;
    @Nullable
    private Stamp doneWear;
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
                       int ownHeight) {
        this.name = name;
        this.gun = gun;
        this.layout = layout;
        this.work = work;
        this.texture = work.resolve(StudioFiles.TEXTURE);
        this.wear = work.resolve(StudioFiles.WEAR);
        this.finishDir = finishDir;
        this.own = own;
        this.ownWidth = ownWidth;
        this.ownHeight = ownHeight;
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
            String model = StudioFiles.model(geoJson);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, width, height, argb, 0, width);
            write(work.resolve(StudioFiles.MODEL), model.getBytes(StandardCharsets.UTF_8));
            // written by us rather than copied: no colour profile for an editor to convert by, and both copies alike
            writeImage(work.resolve(StudioFiles.TEXTURE), image);
            writeImage(work.resolve(ORIGINAL), image);
            writeGround(work.resolve(StudioFiles.WEAR), argb, width, height);
            write(work.resolve(StudioFiles.ABOUT), StudioFiles.aboutJson(gun, layout).getBytes(StandardCharsets.UTF_8));
            return new StudioWork(name, gun, layout, work, finishDir, argb.clone(), width, height);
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

    /** Takes back what a start that failed half way wrote, so that the name is free again. Only our own files. */
    static void discard(Path work) {
        for (String file : new String[]{StudioFiles.MODEL, StudioFiles.TEXTURE, ORIGINAL, StudioFiles.ABOUT}) {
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
                writeGround(work.resolve(StudioFiles.WEAR), own, size[0], size[1]);
            }
            return new StudioWork(name, about[0], about[1], work, finishDir, own, size[0], size[1]);
        } catch (IOException | RuntimeException e) {
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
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

    /** Whether there is a finish to take away: something was painted and written. */
    public boolean hasFinish() {
        return Files.isRegularFile(finishDir.resolve(PAINT));
    }

    /** The finish as last read from the files; null while nothing is painted. */
    @Nullable
    public CustomLook look() {
        return look;
    }

    /**
     * Looks at the painting's files. When the texture, the wear marks or {@code finish.json} changed and have stayed
     * the same since the time before (the editor is done writing), reads them, writes the paint for a server and has
     * the finish ready.
     *
     * @return what came of it, or null when there was nothing to do
     */
    @Nullable
    public Seen poll() {
        Path json = finishDir.resolve(FINISH);
        Stamp textureNow = Stamp.of(texture);
        Stamp finishNow = Stamp.of(json);
        Stamp wearNow = Stamp.of(wear);
        if (textureNow.equals(doneTexture) && finishNow.equals(doneFinish) && wearNow.equals(doneWear)) {
            return null;
        }
        if (!textureNow.equals(seenTexture) || !finishNow.equals(seenFinish) || !wearNow.equals(seenWear)) {
            seenTexture = textureNow;
            seenFinish = finishNow;
            seenWear = wearNow;
            return null;
        }
        Seen seen;
        try {
            seen = read();
            failures = 0;
        } catch (IOException e) {
            // an editor may still hold the file: look again, and only say so when it stays unreadable
            if (++failures < PATIENCE) {
                return null;
            }
            failures = 0;
            seen = new Seen(false, null,
                    Note.of("taczspray.studio.unreadable", texture.toString(), String.valueOf(e.getMessage())));
        } catch (RuntimeException e) {
            // nothing a saved file holds may stop the game: it is told, and the next save is read afresh
            failures = 0;
            seen = new Seen(false, null, Note.of("taczspray.studio.failed", String.valueOf(e)));
        }
        doneTexture = textureNow;
        doneWear = wearNow;
        // reading writes finish.json when there is none: that is not a change to read again. Any other change since
        // the look above shows as one the next time
        doneFinish = finishNow.equals(Stamp.GONE) ? Stamp.of(json) : finishNow;
        seenFinish = doneFinish;
        return seen.changed() || seen.status() != null || seen.problem() != null ? seen : null;
    }

    /**
     * Reads the painted texture, takes the paint out of it and writes it; the finish is {@link #look()} after.
     *
     * @throws IOException when the texture does not read (it may still be being written)
     */
    private Seen read() throws IOException {
        BufferedImage image;
        try {
            // refused by what its header says, before a texture of any size is decoded
            image = readImage(texture, (w, h) -> {
                try {
                    Picture.times(w, h, ownWidth, ownHeight);
                } catch (IllegalArgumentException e) {
                    throw new Told(Note.of("taczspray.studio.bad_size", w, h, ownWidth, ownHeight));
                }
                if (w > Picture.MAX_SIDE || h > Picture.MAX_SIDE) {
                    throw new Told(Note.of("taczspray.studio.too_large", w, h, Picture.MAX_SIDE));
                }
            });
        } catch (Told e) {
            return new Seen(false, null, e.note);
        }
        int w = image.getWidth();
        int h = image.getHeight();
        int[] saved = Images.argb(image);
        int[] paint = StudioFiles.paint(own, ownWidth, ownHeight, saved, w, h);
        if (StudioFiles.enlargedUnscaled(own, ownWidth, ownHeight, saved, w, h)) {
            return new Seen(false, null, Note.of("taczspray.studio.not_scaled"));
        }
        boolean had = look != null;
        int painted = StudioFiles.painted(paint);
        if (painted == 0) {
            // no paint, no finish: what an earlier save wrote is not left for a server to load
            look = null;
            try {
                had |= Files.deleteIfExists(finishDir.resolve(PAINT));
                Files.deleteIfExists(finishDir.resolve(CustomFinish.WEAR));
            } catch (IOException e) {
                return new Seen(had, null, Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
            }
            return new Seen(had, had ? Note.of("taczspray.studio.bare") : null, null);
        }
        // where the paint comes off: what the painter marked on the dim copy of the gun, when anything
        BufferedImage marks = null;
        byte[] readiness = null;
        if (Files.isRegularFile(wear)) {
            BufferedImage marked;
            try {
                marked = readImage(wear, (mw, mh) -> {
                    Picture.times(mw, mh, ownWidth, ownHeight);
                    Picture.checkSize(mw, mh);
                });
            } catch (IllegalArgumentException e) {
                return new Seen(false, null, Note.of("taczspray.studio.failed", "wear.png: " + e.getMessage()));
            } catch (IOException e) {
                throw new IOException("wear.png: " + e.getMessage());
            }
            int mw = marked.getWidth();
            int mh = marked.getHeight();
            int[] ground = StudioFiles.wearGround(own);
            int[] savedMarks = Images.argb(marked);
            if (StudioFiles.enlargedUnscaled(ground, ownWidth, ownHeight, savedMarks, mw, mh)) {
                return new Seen(false, null, Note.of("taczspray.studio.not_scaled"));
            }
            int[] made = StudioFiles.paint(ground, ownWidth, ownHeight, savedMarks, mw, mh);
            readiness = Picture.readiness(made, mw, w, h);
            if (readiness != null) {
                // only the marks go to the finish folder: nothing of the gun's own texture
                marks = new BufferedImage(mw, mh, BufferedImage.TYPE_INT_ARGB);
                marks.setRGB(0, 0, mw, mh, made, 0, mw);
            }
        }
        byte[] packed = Picture.pack(paint, readiness);
        if (packed.length > Picture.MAX_PACKED) {
            return new Seen(false, null, Note.of("taczspray.studio.too_detailed"));
        }
        Picture picture = new Picture(layout, w, h, packed);
        int[] swatch = CustomFinish.swatch(paint, w);
        Note problem = null;
        CustomLook read = null;
        try {
            Path json = finishDir.resolve(FINISH);
            if (!Files.exists(json)) {
                Files.createDirectories(finishDir);
                // only ever where there is none: the file is the player's from then on
                Files.write(json, StudioFiles.finishJson(name, gun, layout).getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
            try {
                JsonObject o = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
                read = CustomFinish.parse(name, o, CustomFinish.SWATCH, swatch, picture).look();
            } catch (CharacterCodingException e) {
                problem = Note.of("taczspray.studio.bad_finish", "it is not UTF-8 text");
            } catch (RuntimeException e) {
                problem = Note.of("taczspray.studio.bad_finish", String.valueOf(e.getMessage()));
            }
            if (read == null) {
                // the painting is still shown, by the finish.json a painting starts with
                read = CustomFinish.parse(name, JsonParser.parseString(StudioFiles.finishJson(name, gun, layout))
                        .getAsJsonObject(), CustomFinish.SWATCH, swatch, picture).look();
            }
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            out.setRGB(0, 0, w, h, paint, 0, w);
            // the marks first: a server reloading between the two reads the new marks with the old paint, never paint
            // that comes off where its painter did not say
            if (readiness != null) {
                replace(finishDir.resolve(CustomFinish.WEAR), marks);
            } else {
                Files.deleteIfExists(finishDir.resolve(CustomFinish.WEAR));
            }
            replace(finishDir.resolve(PAINT), out);
        } catch (IOException e) {
            // the finish folder, not the texture: nothing to wait for, and the painting shown stays the one written
            return new Seen(false, null, Note.of("taczspray.studio.failed", String.valueOf(e)));
        }
        look = read;
        return new Seen(true, Note.of("taczspray.studio.updated", painted), problem);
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

    private static void writeGround(Path file, int[] own, int width, int height) throws IOException {
        BufferedImage ground = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ground.setRGB(0, 0, width, height, StudioFiles.wearGround(own), 0, width);
        writeImage(file, ground);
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
