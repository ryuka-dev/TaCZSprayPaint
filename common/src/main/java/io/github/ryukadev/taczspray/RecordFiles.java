package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The players' record files in one folder ({@code <world>/taczspray/players/}): {@code <uuid>.json}, and the version
 * before it, {@code <uuid>.json.old}, as Minecraft keeps {@code .dat_old}. Reading falls back to the version before
 * when the file is damaged; a damaged file is never written over, but renamed {@code <uuid>.json.bad-<time>} and left
 * for the owner. A file a later version of the mod wrote is read as nothing and never written: the player's record is
 * read-only until that version runs again. Each file carries a stamp ({@link RecordCodec.Stamped}) so the server can pick
 * the version that goes with the player's own file after a crash ({@link #withStamp}). A version before with another
 * stamp than the current one is kept when the current one is written again with its own stamp (a change made while the
 * player was away does not change it): the player's own file may still go with that version.
 */
public final class RecordFiles {
    private final Path dir;
    private final Consumer<String> log;

    /**
     * @param record   what was read (an empty record when nothing could be)
     * @param writable whether changes to it may be written; false for a later version's file, or one that could not be
     *                 read or moved aside this run
     * @param stamp    the file's stamp ({@link RecordCodec.Stamped}); 0 for a new record
     * @param from     which file it came from, for the log ("" for a new record)
     * @param ceiling  the highest stamp any of the player's files has (the current one, the temporary one, the one
     *                 before), at least {@code stamp}: a new stamp must be above it, or after a version was taken back
     *                 a stamp could come again and match the version that was given up
     */
    public record Read(UnlockRecord record, boolean writable, long stamp, String from, long ceiling) {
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

    private Path temp(UUID player) {
        return dir.resolve(player + ".json.tmp");
    }

    public Read read(UUID player) {
        Path main = file(player);
        Outcome first = decode(main, player, true);
        if (first.stamped != null) {
            return read(first, main);
        }
        if (first.readOnly) {
            return new Read(UnlockRecord.empty(player), false, 0, "", 0);
        }
        if (first.missing) {
            // a crash between the two renames of a write: the new version is whole in the temporary file
            Outcome temp = decode(temp(player), player, false);
            if (temp.stamped != null) {
                log.accept("Read " + player + "'s unlock record from " + temp(player) + " (a save was cut short)");
                return read(temp, temp(player));
            }
        }
        if (first.damaged && !quarantine(main)) {
            // left where it is, the next write would push it over the version before: write nothing this run
            return new Read(UnlockRecord.empty(player), false, 0, "", 0);
        }
        Outcome before = decode(old(player), player, true);
        if (before.stamped != null) {
            if (first.damaged) {
                log.accept("Read the version before of " + player + "'s unlock record instead");
            }
            return read(before, old(player));
        }
        if (before.readOnly || before.damaged && !quarantine(old(player))) {
            return new Read(UnlockRecord.empty(player), false, 0, "", 0);
        }
        if (first.damaged || before.damaged) {
            log.accept("No readable unlock record for " + player + ": starting a new one (the damaged files are kept)");
        }
        return new Read(UnlockRecord.empty(player), true, 0, "", ceiling(player, 0));
    }

    /**
     * The version of the record with this stamp, from the current file, the temporary one or the one before, when one
     * of them has it: after a crash, the one that goes with the player's file. Nothing is moved or logged.
     */
    public Optional<Read> withStamp(UUID player, long stamp) {
        for (Path f : List.of(file(player), temp(player), old(player))) {
            Outcome o = decode(f, player, false);
            if (o.stamped != null && o.stamped.stamp() == stamp) {
                return Optional.of(read(o, f));
            }
        }
        return Optional.empty();
    }

    private Read read(Outcome o, Path from) {
        if (o.stamped.dropped() > 0) {
            log.accept(from + ": left out " + o.stamped.dropped() + " favourites or choices of looks not unlocked");
        }
        UUID player = o.stamped.record().player();
        return new Read(o.stamped.record(), true, o.stamped.stamp(), from.getFileName().toString(),
                ceiling(player, o.stamped.stamp()));
    }

    /** The highest stamp of the player's readable files, and at least {@code atLeast}. */
    private long ceiling(UUID player, long atLeast) {
        long high = atLeast;
        for (Path f : List.of(file(player), temp(player), old(player))) {
            Outcome o = decode(f, player, false);
            if (o.stamped != null) {
                high = Math.max(high, o.stamped.stamp());
            }
        }
        return high;
    }

    /**
     * Writes the record: to a temporary file, then the current file becomes the version before, then the temporary one
     * the current. A crash part way leaves either the temporary file or the version before readable. When the current
     * file has this stamp already and the version before has another, the temporary file replaces the current one in one
     * step and the version before stays. A current file damaged since it was read is kept aside rather than made the
     * version before.
     */
    public void write(UnlockRecord record, long stamp) throws IOException {
        Files.createDirectories(dir);
        UUID player = record.player();
        Path main = file(player);
        Path temp = temp(player);
        Files.write(temp, RecordCodec.encode(record, stamp));
        Outcome current = decode(main, player, false);
        boolean before;
        if (current.missing) {
            before = false;
        } else if (current.damaged) {
            // when it cannot be moved aside it is written over: the version before stays, which matters more
            quarantine(main);
            before = false;
        } else if (current.stamped == null || current.stamped.stamp() != stamp) {
            before = true;
        } else {
            Outcome old = decode(old(player), player, false);
            before = old.stamped == null || old.stamped.stamp() == stamp;
        }
        if (before) {
            Files.move(main, old(player), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        Files.move(temp, main, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * {@code readOnly}: there, but not to be read or written over this run (a later version's, or unreadable now);
     * {@code missing}: not there at all.
     */
    private record Outcome(@Nullable RecordCodec.Stamped stamped, boolean readOnly, boolean damaged, boolean missing) {
    }

    private Outcome decode(Path file, UUID player, boolean logIt) {
        Consumer<String> log = logIt ? this.log : s -> { };
        byte[] bytes;
        try {
            if (Files.size(file) > RecordCodec.MAX_BYTES) {
                log.accept("Unlock record " + file + " is damaged: " + Files.size(file) + " bytes, more than a record can be");
                return new Outcome(null, false, true, false);
            }
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return new Outcome(null, false, false, true);
        } catch (IOException e) {
            // unreadable now (locked, a disk error) is not damaged: leave it, and do not write over it this run
            log.accept("Could not read unlock record " + file + ": " + e + "; the player's record is read-only for now");
            return new Outcome(null, true, false, false);
        }
        try {
            return new Outcome(RecordCodec.decodeStamped(bytes, player), false, false, false);
        } catch (RecordCodec.Newer e) {
            log.accept("Unlock record " + file + " was " + e.getMessage() + "; it is left as it is and the player's "
                    + "record is read-only until that version runs again");
            return new Outcome(null, true, false, false);
        } catch (IllegalArgumentException e) {
            log.accept("Unlock record " + file + " is damaged: " + e.getMessage());
            return new Outcome(null, false, true, false);
        }
    }

    /** Moves a damaged file aside; false when it could not be (it stays, and is not written over). */
    private boolean quarantine(Path file) {
        Path to = file.resolveSibling(file.getFileName() + ".bad-" + System.currentTimeMillis());
        try {
            Files.move(file, to);
            log.accept("Kept the damaged file as " + to);
            return true;
        } catch (IOException e) {
            log.accept("Could not move the damaged file " + file + " aside (" + e + "); the player's record is "
                    + "read-only for now");
            return false;
        }
    }
}
