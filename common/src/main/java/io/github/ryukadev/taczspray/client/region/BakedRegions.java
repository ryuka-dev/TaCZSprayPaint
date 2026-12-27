package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.PackGun;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.ShellGuess;

import javax.annotation.Nullable;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;

/**
 * The regions a modpack ships with ({@code config/taczspray/baked-regions.bin}), worked out once on its author's machine
 * ({@link RegionBake}) for the gun packs in it: one file of regions and refusals under the keys the players' machines
 * work out for themselves, so that what is in it and does not fit is never asked for. Only read here, and never
 * changed; what is wrong with it costs the player the time to work a region out, as without it.
 *
 * <p>Big-endian:
 * <pre>
 * "TSRBAKED", i32 {@link #FORMAT}
 * u16 and so many bytes: {@link #versions}, what the regions were made by
 * u16 and so many bytes: what a person is told of the file
 * i32 how many entries; each: the key's 32 bytes, u8 {@link #REGION} or {@link #REFUSAL}, i32 how many bytes it has,
 *     u8 and so many bytes: what it is of, for a person
 * 32 bytes: the SHA-256 of all of the above
 * the entries' bytes one after another, each as {@link RegionCache} keeps a file of its own
 * </pre>
 * The keys rise strictly, and what the entries have comes to the file's end exactly: so there are no two of a key, and
 * no place for an entry to point to. The sum tells a file cut short or damaged; it does not tell one made up. That one
 * can have a gun painted wrongly, or not at all. Its texels are held to the bounds of any that were kept ({@link
 * RegionService#models}, {@link io.github.ryukadev.taczspray.client.SkinTexels#read}), within which they may still lie
 * thicker than a gun's do: composing counts what it takes, and gives such a gun up.
 *
 * <p>Opened on first use and read an entry at a time, closed each time: never mapped, which would keep the file from
 * being replaced ({@link #replace}, by a bake in this game). Asked on the region threads; {@link #state} on any.
 */
public final class BakedRegions {
    /** The file's name, in the mod's configuration folder. */
    public static final String NAME = "baked-regions.bin";
    static final byte[] MAGIC = "TSRBAKED".getBytes(StandardCharsets.US_ASCII);
    static final int FORMAT = 1;
    static final int REGION = 1;
    static final int REFUSAL = 2;
    static final int MAX_ENTRIES = 16384;
    static final long MAX_BYTES = 1L << 30;
    static final int MAX_TEXT = 256;
    /** A name's length is one byte: a display's id takes up to 193 and what is painted of it six more. */
    static final int MAX_NAME = 255;
    /** Entries that do not read are told of one by one up to this many. */
    private static final int TOLD = 5;
    private static final String UNREAD = "does not read";
    /** How often another file is tried to be put in this one's place. */
    private static final int MOVES = 4;

    /**
     * What of the file is used, for {@code /taczspray perf}.
     *
     * @param about   what the file says of itself; null when there is no file, or none that reads
     * @param entries how many regions and refusals it has
     * @param bytes   its length
     * @param bad     how many of them did not read, and are not used
     * @param refused how many of its refusals were taken for an answer: guns the player sees no finish on for its sake
     * @param unused  why the file is not used; null when it is, or when there is none
     */
    public record State(@Nullable String about, int entries, long bytes, int bad, int refused,
                        @Nullable String unused) {
    }

    /** One entry's place. */
    record Slot(boolean refusal, long at, int length, String name) {
    }

    /**
     * What the file's head says, with the file it was read from as it was then, and what was found of it since.
     *
     * @param bad     the entries found not to be what they say, by key: not used again while the game runs
     * @param refused the refusals given ({@link #failed}), by key
     */
    record Index(long size, FileTime modified, String about, Map<String, Slot> slots, Set<String> bad,
                 Set<String> refused) {
        Index(long size, FileTime modified, String about, Map<String, Slot> slots) {
            this(size, modified, about, slots, ConcurrentHashMap.newKeySet(), ConcurrentHashMap.newKeySet());
        }
    }

    /** An entry's bytes, and what they were found by. */
    private record Raw(Index of, byte[] bytes) {
    }

    /** Made by another version of what makes regions, and nothing wrong with it. */
    static final class OtherVersions extends IOException {
        OtherVersions(String why) {
            super(why);
        }
    }

    private final Path file;
    private final String versions;
    private final Consumer<String> said;
    private boolean opened;
    @Nullable
    private volatile Index index;
    @Nullable
    private volatile String unused;
    /** Shared while an entry is read, held alone while another file is put in this one's place. */
    private final ReadWriteLock place = new ReentrantReadWriteLock();
    /** What each thread last asked for an entry: one it then finds wrong is that file's, whichever is here by now. */
    private final ThreadLocal<Index> asked = new ThreadLocal<>();
    /** Asked for an entry when there was no file. */
    private static final Index NONE = new Index(0, FileTime.fromMillis(0), "", Map.of());

    /**
     * Reads nothing yet.
     *
     * @param file     the file; there need be none
     * @param versions {@link #versions} of this game: a file made under others is not used
     * @param said     the player's log
     */
    public BakedRegions(Path file, String versions, Consumer<String> said) {
        this.file = file;
        this.versions = versions;
        this.said = said;
    }

    /**
     * What decides regions besides the guns' files and rules: with any of it another, no key in a file would be asked
     * for, or no entry read. In words, as the player is told both when they differ.
     *
     * @param release the family of TaCZ releases the regions are made for
     */
    public static String versions(String release) {
        return "generator " + RegionGenerator.VERSION + ", files " + GunInputs.KEY_VERSION + ", pack guns "
                + PackGun.VERSION + ", guess " + ShellGuess.VERSION + ", kept " + RegionCache.FORMAT + ", TaCZ " + release;
    }

    /** The region the file has under {@code key}; null for none, a refusal, or one that does not read. */
    @Nullable
    public RegionGenerator.Bins get(String key) {
        Raw raw = raw(key, false);
        if (raw == null) {
            return null;
        }
        RegionGenerator.Bins bins = RegionCache.decode(raw.bytes(), key);
        if (bins == null) {
            ignore(raw.of(), key, UNREAD);
        }
        return bins;
    }

    /** The refusal the file has under {@code key}, made under these limits; null for none. */
    @Nullable
    public String failed(String key) {
        Raw raw = raw(key, true);
        String why = raw == null ? null : RegionCache.refusal(raw.bytes());
        if (why != null) {
            raw.of().refused().add(key);
        }
        return why;
    }

    /** Whether {@link #failed} has one to give. */
    boolean refuses(String key) {
        Raw raw = raw(key, true);
        return raw != null && RegionCache.refusal(raw.bytes()) != null;
    }

    /** What the file has under {@code key}, of that kind; looked for again when the file was replaced meanwhile. */
    @Nullable
    private Raw raw(String key, boolean refusal) {
        Index ix = opened();
        asked.set(ix == null ? NONE : ix);
        for (; ix != null; ix = index) {
            asked.set(ix);
            Slot slot = slot(ix, key);
            if (slot == null || slot.refusal() != refusal) {
                return null;
            }
            byte[] bytes = bytes(ix, slot);
            if (bytes != null) {
                return new Raw(ix, bytes);
            }
            if (index == ix) {
                return null;   // it cannot be read now
            }
        }
        return null;
    }

    /** Whether the file has a region under {@code key}, not found to be none so far. */
    public boolean holds(String key) {
        Slot slot = slot(opened(), key);
        return slot != null && !slot.refusal();
    }

    /** The entry this thread was given for {@code key} is not what it says: it is not used again while the game runs. */
    void ignore(String key) {
        ignore(asked(), key, UNREAD);
    }

    /** Memory ran out over the one it was given: it is not used again while the game runs either. */
    void skip(String key) {
        ignore(asked(), key, "takes more memory than there is to read it");
    }

    @Nullable
    private Index asked() {
        Index ix = asked.get();
        return ix == null ? opened() : ix;
    }

    private void ignore(@Nullable Index ix, String key, String why) {
        Slot slot = ix == null ? null : ix.slots().get(key);
        if (slot != null && ix.bad().add(key) && ix.bad().size() <= TOLD) {
            said.accept(file.getFileName() + ": " + slot.name() + " " + why + ", and is not used"
                    + (ix.bad().size() == TOLD ? "; others that do not are not told of" : ""));
        }
    }

    /** What the file is, as far as it was looked at: reads nothing. */
    public State state() {
        Index ix = index;
        return ix == null ? new State(null, 0, 0, 0, 0, unused)
                : new State(ix.about(), ix.slots().size(), ix.size(), ix.bad().size(), ix.refused().size(), null);
    }

    /** What the file's entries are of, by their keys; none when it is not used. */
    Map<String, Slot> slots() {
        Index ix = opened();
        return ix == null ? Map.of() : ix.slots();
    }

    @Nullable
    private Slot slot(@Nullable Index ix, String key) {
        return ix == null || ix.bad().contains(key) ? null : ix.slots().get(key);
    }

    @Nullable
    private Index opened() {
        synchronized (this) {
            if (!opened) {
                opened = true;
                try {
                    index = read(file, versions);
                } catch (NoSuchFileException e) {
                    // none is the usual thing
                } catch (OtherVersions e) {
                    unused(e.getMessage());
                } catch (IOException | RuntimeException e) {
                    unused("it does not read: " + (e instanceof EOFException ? "it is cut short" : e.getMessage()));
                }
            }
        }
        return index;
    }

    /** Where the file is. */
    Path file() {
        return file;
    }

    /**
     * Puts another file in this one's place and uses that from now on, whatever was found of the one before. Its head
     * is read first; nothing of the file is read while it is moved, as not every system moves one over a file that is
     * open.
     *
     * @return the keys of the regions it has
     * @throws IOException when it does not read or could not be moved: the file there is stays in use, unless the disk
     *                     moves by copying and that was cut short, which is found out when it is next read
     */
    Set<String> replace(Path by) throws IOException {
        Index next = read(by, versions);
        place.writeLock().lock();
        try {
            synchronized (this) {
                moved(by);
                FileTime modified = next.modified();
                try {
                    modified = Files.getLastModifiedTime(file);
                } catch (IOException e) {
                    // it is there all the same, and a move keeps the time
                }
                opened = true;
                unused = null;
                index = new Index(next.size(), modified, next.about(), next.slots());
            }
        } finally {
            place.writeLock().unlock();
        }
        Set<String> regions = new HashSet<>();
        next.slots().forEach((key, slot) -> {
            if (!slot.refusal()) {
                regions.add(key);
            }
        });
        return regions;
    }

    private void moved(Path by) throws IOException {
        for (int turn = 1; ; turn++) {
            try {
                RegionCache.move(by, file);
                return;
            } catch (FileSystemException e) {
                // another program holds the old one open for a moment (a virus scanner, the indexer)
                if (turn == MOVES) {
                    throw e;
                }
                LockSupport.parkNanos(50_000_000L);
            }
        }
    }

    private void unused(String why) {
        unused = why;
        index = null;
        said.accept(file.getFileName() + " is not used: " + why);
    }

    /** An entry's bytes; null when they cannot be read now, or the file is not the one the index is of any more. */
    @Nullable
    private byte[] bytes(Index ix, Slot slot) {
        place.readLock().lock();
        try {
            return index == ix ? read(ix, slot) : null;
        } finally {
            place.readLock().unlock();
        }
    }

    @Nullable
    private byte[] read(Index ix, Slot slot) {
        try (SeekableByteChannel in = Files.newByteChannel(file)) {
            if (in.size() == ix.size() && Files.getLastModifiedTime(file).equals(ix.modified())) {
                ByteBuffer b = ByteBuffer.allocate(slot.length());
                in.position(slot.at());
                while (b.hasRemaining()) {
                    if (in.read(b) < 0) {
                        return null;
                    }
                }
                return b.array();
            }
        } catch (NoSuchFileException e) {
            // taken away: as if another were in its place
        } catch (IOException e) {
            return null;
        }
        synchronized (this) {
            if (index != null) {
                unused("it was changed while the game runs; what is there now is used after a restart");
            }
        }
        return null;
    }

    /**
     * The head of a file, every number in it checked before it is used.
     *
     * @throws OtherVersions when it was made under other versions
     * @throws IOException   when it is no such file, or not a whole one
     */
    static Index read(Path file, String versions) throws IOException {
        BasicFileAttributes of = Files.readAttributes(file, BasicFileAttributes.class);
        if (!of.isRegularFile()) {
            throw new IOException("it is not a file");
        }
        if (of.size() > MAX_BYTES) {
            throw new IOException("it is longer than " + MAX_BYTES + " bytes");
        }
        MessageDigest digest = RegionCache.sha256();
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(file), 1 << 16);
             DataInputStream in = new DataInputStream(new DigestInputStream(raw, digest))) {
            if (!Arrays.equals(exactly(in, MAGIC.length), MAGIC)) {
                throw new IOException("it is no file of baked regions");
            }
            int format = in.readInt();
            if (format != FORMAT) {
                throw new OtherVersions("it is laid out as version " + format + ", and this mod reads " + FORMAT
                        + ": it needs baking again");
            }
            String made = text(in, in.readUnsignedShort(), MAX_TEXT);
            if (!made.equals(versions)) {
                throw new OtherVersions("it was made for [" + made + "], and this game has [" + versions
                        + "]: it needs baking again");
            }
            String about = text(in, in.readUnsignedShort(), MAX_TEXT);
            int count = in.readInt();
            if (count < 0 || count > MAX_ENTRIES) {
                throw new IOException("it says it has " + count + " entries");
            }
            // the head's length: what was read, the entries' heads and the sum
            long at = MAGIC.length + 4L + 2 + made.length() + 2 + about.length() + 4 + count * 38L + 32;
            Map<String, Slot> slots = new HashMap<>();
            String before = "";
            String[] keys = new String[count];
            Slot[] read = new Slot[count];
            for (int i = 0; i < count; i++) {
                String key = HexFormat.of().formatHex(exactly(in, 32));
                if (key.compareTo(before) <= 0) {
                    throw new IOException("its entries are out of order");
                }
                before = key;
                int kind = in.readUnsignedByte();
                if (kind != REGION && kind != REFUSAL) {
                    throw new IOException("an entry is of kind " + kind);
                }
                int length = in.readInt();
                if (length < 1 || length > (kind == REGION ? RegionCache.MAX_KEPT : RegionCache.MAX_REFUSAL)) {
                    throw new IOException("an entry says it has " + length + " bytes");
                }
                String name = text(in, in.readUnsignedByte(), MAX_NAME);
                at += name.length();
                keys[i] = key;
                read[i] = new Slot(kind == REFUSAL, 0, length, name);
            }
            byte[] sum = digest.digest();
            if (!Arrays.equals(exactly(in, 32), sum)) {
                throw new IOException("its head is damaged");
            }
            for (int i = 0; i < count; i++) {
                slots.put(keys[i], new Slot(read[i].refusal(), at, read[i].length(), read[i].name()));
                at += read[i].length();
            }
            if (at != of.size()) {
                throw new IOException("it has " + of.size() + " bytes, and its entries come to " + at);
            }
            return new Index(of.size(), of.lastModifiedTime(), about, Map.copyOf(slots));
        }
    }

    private static byte[] exactly(DataInputStream in, int length) throws IOException {
        byte[] b = new byte[length];
        in.readFully(b);
        return b;
    }

    /** A line for people: printable ASCII only, as it goes into the log. */
    private static String text(DataInputStream in, int length, int most) throws IOException {
        if (length > most) {
            throw new IOException("it has a line of " + length + " bytes");
        }
        String s = new String(exactly(in, length), StandardCharsets.US_ASCII);
        if (!printable(s)) {
            throw new IOException("it has a line that is not one");
        }
        return s;
    }

    static boolean printable(String s) {
        return s.chars().allMatch(c -> c >= ' ' && c <= '~');
    }
}
