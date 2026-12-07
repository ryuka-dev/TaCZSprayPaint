package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
 * studio/&lt;name&gt;/original.png                the same texture, never touched again: what is not paint
 * studio/&lt;name&gt;/studio.json                 which gun and texture layout this is for
 * finishes/&lt;name&gt;/paint.png                 the paint alone, written whenever the texture is saved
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
    private final Path finishDir;
    private final int[] own;
    private final int ownWidth;
    private final int ownHeight;
    @Nullable
    private CustomLook look;
    private long seenTexture = -1;
    private long seenFinish = -1;
    private long doneTexture = -1;
    private long doneFinish = -1;
    private int failures;

    private StudioWork(String name, String gun, String layout, Path work, Path finishDir, int[] own, int ownWidth,
                       int ownHeight) {
        this.name = name;
        this.gun = gun;
        this.layout = layout;
        this.work = work;
        this.texture = work.resolve(StudioFiles.TEXTURE);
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
        if (Files.exists(work)) {
            throw new Refused(Note.of("taczspray.studio.exists", name, name));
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
            write(work.resolve(StudioFiles.ABOUT), StudioFiles.aboutJson(gun, layout).getBytes(StandardCharsets.UTF_8));
            return new StudioWork(name, gun, layout, work, finishDir, argb.clone(), width, height);
        } catch (IOException | IllegalArgumentException e) {
            discard(work);
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
    }

    /** Takes back what a start that failed half way wrote, so that the name is free again. Only our own files. */
    private static void discard(Path work) {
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
     * @throws Refused when there is none of that name, or the installed TaCZ lays that gun's texture out differently
     */
    public static StudioWork open(Path studio, Path finishes, Layouts layouts, String name) throws Refused {
        Path work = studio.resolve(name);
        if (!CustomLook.FOLDER.matcher(name).matches() || !Files.isRegularFile(work.resolve(StudioFiles.ABOUT))) {
            throw new Refused(Note.of("taczspray.studio.no_such", name));
        }
        try {
            String[] about = StudioFiles.about(Files.readString(work.resolve(StudioFiles.ABOUT)));
            if (!about[1].equals(layouts.of(about[0]))) {
                throw new Refused(Note.of("taczspray.studio.other_layout", name, about[0]));
            }
            BufferedImage original = readImage(work.resolve(ORIGINAL));
            int w = original.getWidth();
            int h = original.getHeight();
            return new StudioWork(name, about[0], about[1], work, finishes.resolve(name),
                    original.getRGB(0, 0, w, h, null, 0, w), w, h);
        } catch (IOException | IllegalArgumentException e) {
            throw new Refused(Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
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
     * Looks at the painting's files. When the texture or {@code finish.json} changed and has stayed the same since the
     * time before (the editor is done writing), reads them, writes the paint for a server and has the finish ready.
     *
     * @return what came of it, or null when there was nothing to do
     */
    @Nullable
    public Seen poll() {
        long textureNow = stamp(texture);
        long finishNow = stamp(finishDir.resolve(FINISH));
        if (textureNow == doneTexture && finishNow == doneFinish) {
            return null;
        }
        if (textureNow != seenTexture || finishNow != seenFinish) {
            seenTexture = textureNow;
            seenFinish = finishNow;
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
        }
        doneTexture = textureNow;
        // reading may have written finish.json itself
        doneFinish = stamp(finishDir.resolve(FINISH));
        seenFinish = doneFinish;
        return seen.changed() || seen.status() != null || seen.problem() != null ? seen : null;
    }

    /** A file's time and size as one number that changes when either does; 0 when it is not there. */
    private static long stamp(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis() * 31 + Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    /** Reads the painted texture, takes the paint out of it and writes it; the finish is {@link #look()} after. */
    private Seen read() throws IOException {
        BufferedImage image = readImage(texture);
        int w = image.getWidth();
        int h = image.getHeight();
        boolean had = look != null;
        int[] saved = image.getRGB(0, 0, w, h, null, 0, w);
        int[] paint;
        try {
            paint = StudioFiles.paint(own, ownWidth, ownHeight, saved, w, h);
            if (StudioFiles.enlargedUnscaled(own, ownWidth, ownHeight, saved, w, h)) {
                return new Seen(false, null, Note.of("taczspray.studio.not_scaled"));
            }
        } catch (IllegalArgumentException e) {
            return new Seen(false, null, Note.of("taczspray.studio.bad_size", w, h, ownWidth, ownHeight));
        }
        int painted = StudioFiles.painted(paint);
        if (painted == 0) {
            look = null;
            return new Seen(had, had ? Note.of("taczspray.studio.bare") : null, null);
        }
        Note problem = null;
        CustomLook read;
        try {
            Picture picture = Picture.of(layout, w, h, paint);
            Path json = finishDir.resolve(FINISH);
            if (!Files.isRegularFile(json)) {
                write(json, StudioFiles.finishJson(name, gun, layout).getBytes(StandardCharsets.UTF_8));
            }
            int[] swatch = CustomFinish.swatch(paint, w);
            try {
                JsonObject o = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
                read = CustomFinish.parse(name, o, CustomFinish.SWATCH, swatch, picture).look();
            } catch (RuntimeException e) {
                // the painting is still shown, by the finish.json a painting starts with
                problem = Note.of("taczspray.studio.bad_finish", String.valueOf(e.getMessage()));
                read = CustomFinish.parse(name, JsonParser.parseString(StudioFiles.finishJson(name, gun, layout))
                        .getAsJsonObject(), CustomFinish.SWATCH, swatch, picture).look();
            }
        } catch (IllegalArgumentException e) {
            return new Seen(false, null, Note.of("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, paint, 0, w);
        // written whole or not at all: a server reloading at this moment never reads half a file
        Path part = finishDir.resolve(PAINT + ".part");
        writeImage(part, out);
        Files.move(part, finishDir.resolve(PAINT), StandardCopyOption.REPLACE_EXISTING);
        look = read;
        return new Seen(true, Note.of("taczspray.studio.updated", painted), problem);
    }

    private static BufferedImage readImage(Path file) throws IOException {
        if (Files.size(file) > MAX_TEXTURE_FILE) {
            throw new IOException("over " + (MAX_TEXTURE_FILE >> 20) + " MB");
        }
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) {
            throw new IOException("not an image");
        }
        return image;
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
