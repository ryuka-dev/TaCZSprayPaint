package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.OverrideFile;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * The player's (or their modpack's) override files, {@code config/taczspray/guns/*.json}: how guns of other gun packs
 * are painted ({@link OverrideFile}). Read when a region first needs one, and again once the game's resources have been
 * loaded again (F3+T), always on the region service's threads. Whatever is wrong with them is said once each time they
 * are read, and costs only the gun or file it is about.
 */
public final class OverrideFiles {
    /** At most this many files, in the order of their names, and guns in all of them. */
    static final int MAX_FILES = 64;
    static final int MAX_GUNS = 4096;

    private final Path dir;
    private final Predicate<String> known;
    private final LongSupplier epoch;
    private final Consumer<String> said;
    private long readIn;
    private Map<String, OverrideFile.Gun> guns;

    /**
     * @param dir   the folder; none there is no overrides
     * @param known the guns the mod has its own rules for: an entry for one of those is not taken
     * @param epoch the resource epoch
     * @param said  the player's log
     */
    public OverrideFiles(Path dir, Predicate<String> known, LongSupplier epoch, Consumer<String> said) {
        this.dir = dir;
        this.known = known;
        this.epoch = epoch;
        this.said = said;
    }

    /** What they say of a gun ({@code <namespace>:<path>}); null for nothing. */
    @Nullable
    public synchronized OverrideFile.Gun of(String gun) {
        long now = epoch.getAsLong();
        if (guns == null || readIn != now) {
            guns = read(said);
            readIn = now;
        }
        return guns.get(gun);
    }

    /**
     * Whether the files say something else now than what is in use since they were read: a player's game, which reads
     * them as it starts, would then ask for other regions than this one does. Reads them again and says nothing.
     */
    public synchronized boolean stale() {
        if (guns == null || readIn != epoch.getAsLong()) {
            return false;   // read afresh before anything is made of them
        }
        return !rules(guns).equals(rules(read(why -> { })));
    }

    private static Map<String, String> rules(Map<String, OverrideFile.Gun> guns) {
        Map<String, String> out = new HashMap<>();
        guns.forEach((gun, says) -> out.put(gun, says.rules()));
        return out;
    }

    private Map<String, OverrideFile.Gun> read(Consumer<String> said) {
        TreeSet<Path> files = new TreeSet<>();
        try (DirectoryStream<Path> in = Files.newDirectoryStream(dir, "*.json")) {
            in.forEach(files::add);
        } catch (NoSuchFileException | NotDirectoryException none) {
            return Map.of();
        } catch (IOException | RuntimeException e) {
            said.accept("the override files in " + dir + " could not be listed: " + e);
            return Map.of();
        }
        Map<String, OverrideFile.Gun> out = new HashMap<>();
        Map<String, String> from = new HashMap<>();
        int read = 0;
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (++read > MAX_FILES) {
                said.accept("override files past the first " + MAX_FILES + " are not read, from " + name + " on");
                break;
            }
            byte[] bytes;
            try {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                try (InputStream in = Files.newInputStream(file)) {
                    bytes = in.readNBytes(OverrideFile.MAX_BYTES + 1);
                }
            } catch (IOException | RuntimeException e) {
                said.accept("override file " + name + " could not be read: " + e);
                continue;
            }
            for (Map.Entry<String, OverrideFile.Gun> e : OverrideFile.read(bytes, name, why -> said.accept("override file "
                    + name + ": " + why)).entrySet()) {
                String gun = e.getKey();
                if (known.test(gun)) {
                    said.accept("override file " + name + ": " + gun + " left out: the mod has its own rules for it");
                } else if (from.containsKey(gun)) {
                    said.accept("override file " + name + ": " + gun + " left out: " + from.get(gun) + " has it already");
                } else if (out.size() == MAX_GUNS) {
                    said.accept("override file " + name + ": guns past the first " + MAX_GUNS + " are not taken");
                    return Map.copyOf(out);
                } else {
                    out.put(gun, e.getValue());
                    from.put(gun, name);
                }
            }
        }
        return Map.copyOf(out);
    }
}
