package io.github.ryukadev.taczspray.client.region;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which of the mod's own guns a game asked for, kept in a small file for the next one to work out first
 * ({@link AheadQueue}): one name a line, the first asked for first. Only the names of guns there are rules for are
 * taken from it, so that nothing in it leads anywhere else. Read and written on the region service's threads, written
 * for all that were asked for since the last time together ({@link #write}); a file that does not read or cannot be
 * written only costs the order.
 */
public final class LastGuns {
    static final int MOST = 32;
    static final int MAX_BYTES = 4096;

    private final Path file;
    private final Set<String> own;
    private final Set<String> asked = new LinkedHashSet<>();
    private List<String> before;
    /** Some were asked for since the file was written. */
    private boolean unwritten;

    /** @param own the mod's own guns, by their short names */
    public LastGuns(Path file, Set<String> own) {
        this.file = file;
        this.own = Set.copyOf(own);
    }

    /** The guns the game before this one asked for. */
    synchronized List<String> before() {
        if (before == null) {
            before = read();
        }
        return before;
    }

    /** A gun is asked for in this game: in the file once it is {@link #write written}. */
    synchronized void asked(String gun) {
        if (asked.size() < MOST && own.contains(gun) && asked.add(gun)) {
            unwritten = true;
        }
    }

    /** Whether {@link #write} has anything to write. */
    synchronized boolean unwritten() {
        return unwritten;
    }

    /** Writes the file afresh, when any gun was asked for that is not in it. One that cannot be written is let be. */
    synchronized void write() {
        if (!unwritten) {
            return;
        }
        unwritten = false;
        before();   // this game's list takes the place of the last one's
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temp, String.join("\n", asked) + "\n", StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            // the next game starts with another gun
        }
    }

    private List<String> read() {
        byte[] bytes;
        try (InputStream in = Files.newInputStream(file)) {
            bytes = in.readNBytes(MAX_BYTES + 1);
        } catch (IOException none) {
            return List.of();
        }
        if (bytes.length > MAX_BYTES) {
            return List.of();   // not one this wrote
        }
        Set<String> guns = new LinkedHashSet<>();
        for (String line : new String(bytes, StandardCharsets.UTF_8).split("\n")) {
            String gun = line.strip();
            if (own.contains(gun) && guns.size() < MOST) {
                guns.add(gun);
            }
        }
        return new ArrayList<>(guns);
    }
}
