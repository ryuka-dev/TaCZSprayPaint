package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The finishes painted by hand that come with the mod, each for one gun: {@code assets/taczspray/painted/<look>/
 * <layout>/} in the mod's own files. A folder there is what a server owner's painted finish is ({@link CustomFinish}:
 * {@code finish.json}, {@code paint.png} and the pictures beside it), and a look has one for each way a TaCZ release
 * lays that gun's texture out. The one for the installed TaCZ is the finish here; a look with none for it is not a
 * finish on this TaCZ at all.
 *
 * <p>The server and each client read their own copy, so nothing of these is sent. What a roll needs (the gun, the
 * grade, the wear) is read from {@code finish.json} at once; the pictures are read when first asked for, which only
 * a client does, and never on its render thread: a folder of them takes longer than a frame has.
 */
public final class ShippedPaintings {
    public static final ShippedPaintings NONE = new ShippedPaintings(Map.of(), Map.of(), null);
    private static final Pattern LOOK = Pattern.compile("[a-z0-9_]{1,40}");

    /** One of them as a roll sees it: {@code look} on {@code gun} (TaCZ's id), like an entry of the finish table. */
    public record Entry(String look, String gun, int grade, double wearMin, double wearMax) {
    }

    private final Map<String, Entry> entries;
    private final Map<String, Path> folders;
    @Nullable
    private final Layouts layouts;
    private final Map<String, Optional<CustomLook>> pictures = new ConcurrentHashMap<>();
    private final Map<String, Optional<Icon>> icons = new ConcurrentHashMap<>();
    private final Set<String> readers = ConcurrentHashMap.newKeySet();

    private ShippedPaintings(Map<String, Entry> entries, Map<String, Path> folders, @Nullable Layouts layouts) {
        this.entries = Collections.unmodifiableMap(entries);
        this.folders = folders;
        this.layouts = layouts;
    }

    /** The earliest TaCZ the mod's own painted finishes are for. */
    public static final String SINCE = "1.1.7";

    /**
     * Those under {@code root} that were painted for the installed TaCZ's layouts. One whose folder does not read is
     * logged and left out; one painted only for other layouts is left out and said once.
     *
     * @param root    {@code assets/taczspray/painted} in the mod's files, or null when it could not be found
     * @param layouts how the installed TaCZ lays out each gun's texture, or null when that could not be read
     */
    public static ShippedPaintings read(@Nullable Path root, @Nullable Layouts layouts) {
        if (root == null || layouts == null || !Files.isDirectory(root)) {
            return NONE;
        }
        // some of them are painted on a layout an earlier TaCZ has as well: they are for SINCE and later all the same
        if (ReleaseFamily.compare(layouts.tacz(), SINCE) < 0) {
            ModLog.LOG.info("The mod's own painted finishes need TaCZ {} or later; this is {}, so there are none",
                    SINCE, layouts.tacz());
            return NONE;
        }
        Map<String, Entry> entries = new TreeMap<>();
        Map<String, Path> folders = new TreeMap<>();
        try {
            for (Path look : folders(root)) {
                String name = name(look);
                if (!LOOK.matcher(name).matches() || CustomLook.isCustom(name)) {
                    ModLog.LOG.error("Painted finish {} left out: not a name of ours", look);
                    continue;
                }
                boolean here = false;
                for (Path folder : folders(look)) {
                    try {
                        Entry entry = entry(name, folder, layouts);
                        if (entry != null) {
                            entries.put(name, entry);
                            // by the names alone: a path listed out of a jar may end in its separator
                            folders.put(name, root.resolve(name).resolve(name(folder)));
                            here = true;
                        }
                    } catch (Exception e) {
                        ModLog.LOG.error("Painted finish {} left out: {}", folder, e.getMessage() != null
                                ? e.getMessage() : e);
                    }
                }
                if (!here) {
                    ModLog.LOG.info("Painted finish {} is not on TaCZ {}: it was painted for the way other releases "
                            + "lay its gun's texture out", name, layouts.tacz());
                }
            }
        } catch (IOException e) {
            ModLog.LOG.error("Could not list {}; none of the mod's painted finishes", root, e);
            return NONE;
        }
        return new ShippedPaintings(entries, folders, layouts);
    }

    /** What a roll needs of the painting in {@code folder}, or null when it is for another layout than is here. */
    @Nullable
    private static Entry entry(String look, Path folder, Layouts layouts) throws IOException {
        JsonObject json;
        try (Reader in = Files.newBufferedReader(folder.resolve("finish.json"), StandardCharsets.UTF_8)) {
            json = JsonParser.parseReader(in).getAsJsonObject();
        }
        if (!json.has("v") || json.get("v").getAsInt() != 1) {
            throw new IllegalArgumentException("\"v\" must be 1");
        }
        if (!json.has("gun") || !json.has("layout") || !json.has("grade")) {
            throw new IllegalArgumentException("finish.json needs \"gun\", \"layout\" and \"grade\"");
        }
        String gun = json.get("gun").getAsString();
        if (!json.get("layout").getAsString().equals(name(folder))) {
            throw new IllegalArgumentException("the folder is named for another layout than finish.json says");
        }
        if (!name(folder).equals(layouts.of(gun))) {
            return null;
        }
        int grade = json.get("grade").getAsInt();
        double[] wear = CustomFinish.wear(json);
        if (grade < 1 || grade > Finish.GRADES || !(wear[0] >= 0 && wear[0] <= wear[1] && wear[1] <= 1)) {
            throw new IllegalArgumentException("\"grade\" or \"wear\" out of range");
        }
        return new Entry(look, gun, grade, wear[0], wear[1]);
    }

    private static List<Path> folders(Path dir) throws IOException {
        try (Stream<Path> list = Files.list(dir)) {
            return list.filter(Files::isDirectory).sorted().toList();
        }
    }

    /** A folder's name, without the separator a path inside a jar may end it with. */
    private static String name(Path folder) {
        String name = folder.getFileName().toString();
        return name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
    }

    /** Those on the installed TaCZ, by look. */
    public Collection<Entry> entries() {
        return entries.values();
    }

    /** Whether {@code look} is one of them on the installed TaCZ. */
    public boolean has(String look) {
        return entries.containsKey(look);
    }

    /**
     * How one looks: its pictures, effects and the item inside, read the first time they are asked for. Empty for a
     * look that is not one of these, and for one that does not read, which is logged the once. The name the look
     * carries is not its name here: only what it holds is of use.
     *
     * <p>Reads a whole folder of pictures, tens to hundreds of milliseconds: not for the render thread, which has
     * {@link #icon}.
     */
    public Optional<CustomLook> content(String look) {
        Path folder = folders.get(look);
        if (folder == null) {
            return Optional.empty();
        }
        readers.add(Thread.currentThread().getName());
        return pictures.computeIfAbsent(look, l -> {
            try {
                return Optional.of(CustomFinish.readFolder(folder, layouts).look());
            } catch (Exception e) {
                ModLog.LOG.error("Painted finish {} does not read ({}): {}", l, folder, e.getMessage() != null
                        ? e.getMessage() : e);
                return Optional.empty();
            }
        });
    }

    /** Whether {@link #content} has its answer already and gives it at once. Never waits. */
    public boolean read(String look) {
        return pictures.containsKey(look);
    }

    /** The icon of one alone, for where finishes are listed: read the first time it is asked for, without the rest. */
    public Optional<Icon> icon(String look) {
        Path folder = folders.get(look);
        if (folder == null) {
            return Optional.empty();
        }
        return icons.computeIfAbsent(look, l -> {
            try {
                return Optional.ofNullable(Icon.read(folder));
            } catch (Exception e) {
                ModLog.LOG.error("The icon of painted finish {} does not read ({}): {}", l, folder,
                        e.getMessage() != null ? e.getMessage() : e);
                return Optional.empty();
            }
        });
    }

    /** Development checks: the threads {@link #content} was asked on since this was last called, by name. */
    public Set<String> takeReaders() {
        Set<String> were = new TreeSet<>(readers);
        readers.removeAll(were);
        return were;
    }

    /** Development checks: the pictures of one are read again when next asked for, as if this were the first time. */
    public void forget(String look) {
        pictures.remove(look);
    }
}
