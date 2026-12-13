package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The players' record files in one folder ({@code <world>/taczspray/players/}): {@code <uuid>.json}, and the version
 * before it, {@code <uuid>.json.old}, as Minecraft keeps {@code .dat_old}. Reading falls back to the version before
 * when the file is damaged; a damaged file is never written over, but renamed {@code <uuid>.json.bad-<time>} and left
 * for the owner. A file a later version of the mod wrote is read as nothing and never written: the player's record is
 * read-only until that version runs again.
 */
public final class RecordFiles {
    private final Path dir;
    private final Consumer<String> log;

    /**
     * @param record   what was read (an empty record when nothing could be)
     * @param writable whether changes to it may be written; false for a later version's file
     */
    public record Read(UnlockRecord record, boolean writable) {
    }

    public RecordFiles(Path dir, Consumer<String> log) {
        this.dir = dir;
        this.log = log;
    }

    public Path file(UUID player) {
        return dir.resolve(player + ".json");
    }

    private Path old(UUID player) {
        return dir.resolve(player + ".json.old");
    }

    public Read read(UUID player) {
        Path main = file(player);
        Outcome first = decode(main, player);
        if (first.record != null) {
            return new Read(first.record, true);
        }
        if (first.readOnly) {
            return new Read(UnlockRecord.empty(player), false);
        }
        Outcome before = decode(old(player), player);
        if (first.damaged) {
            quarantine(main);
        }
        if (before.record != null) {
            if (first.damaged) {
                log.accept("Read the version before of " + player + "'s unlock record instead");
            }
            return new Read(before.record, true);
        }
        if (before.readOnly) {
            return new Read(UnlockRecord.empty(player), false);
        }
        if (before.damaged) {
            quarantine(old(player));
        }
        if (first.damaged || before.damaged) {
            log.accept("No readable unlock record for " + player + ": starting a new one (the damaged files are kept)");
        }
        return new Read(UnlockRecord.empty(player), true);
    }

    /**
     * Writes the record: to a temporary file, then the current file becomes the version before, then the temporary one
     * the current. A crash part way leaves the version before readable.
     */
    public void write(UnlockRecord record) throws IOException {
        Files.createDirectories(dir);
        Path main = file(record.player());
        Path temp = dir.resolve(record.player() + ".json.tmp");
        Files.write(temp, RecordCodec.encode(record));
        if (Files.exists(main)) {
            Files.move(main, old(record.player()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        Files.move(temp, main, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** {@code readOnly}: there, but not to be read or written over this run (a later version's, or unreadable now). */
    private record Outcome(@Nullable UnlockRecord record, boolean readOnly, boolean damaged) {
    }

    private Outcome decode(Path file, UUID player) {
        byte[] bytes;
        try {
            if (Files.size(file) > RecordCodec.MAX_BYTES) {
                log.accept("Unlock record " + file + " is damaged: " + Files.size(file) + " bytes, more than a record can be");
                return new Outcome(null, false, true);
            }
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return new Outcome(null, false, false);
        } catch (IOException e) {
            // unreadable now (locked, a disk error) is not damaged: leave it, and do not write over it this run
            log.accept("Could not read unlock record " + file + ": " + e + "; the player's record is read-only for now");
            return new Outcome(null, true, false);
        }
        try {
            return new Outcome(RecordCodec.decode(bytes, player), false, false);
        } catch (RecordCodec.Newer e) {
            log.accept("Unlock record " + file + " was " + e.getMessage() + "; it is left as it is and the player's "
                    + "record is read-only until that version runs again");
            return new Outcome(null, true, false);
        } catch (IllegalArgumentException e) {
            log.accept("Unlock record " + file + " is damaged: " + e.getMessage());
            return new Outcome(null, false, true);
        }
    }

    private void quarantine(Path file) {
        Path to = file.resolveSibling(file.getFileName() + ".bad-" + System.currentTimeMillis());
        try {
            Files.move(file, to);
            log.accept("Kept the damaged file as " + to);
        } catch (IOException e) {
            log.accept("Could not move the damaged file " + file + " aside (" + e + ")");
        }
    }
}
