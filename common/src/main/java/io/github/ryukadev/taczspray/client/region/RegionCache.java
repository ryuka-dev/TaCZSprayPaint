package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.client.SkinTexels;
import io.github.ryukadev.taczspray.region.RegionLimits;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Pattern;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * The regions this machine has generated, kept on disk by a key over everything they were made from (the gun's files'
 * bytes, its rules, the cover, the TaCZ release, the generator's version): one file a region, deflated. Also the guns
 * whose files the generator refused ({@link #failed}), under the same key, so that they are not generated again; only
 * such refusals are kept, never a failure to read or a lack of memory, which say nothing about the files.
 *
 * <p>Each region is kept with the {@link LayoutKey}s of the files it was made from, and the version of those keys; the
 * keys are not part of the key it is kept under, so that a change to how they are worked out has them worked out
 * again from the gun's files, and never the region.
 *
 * <p>Everything read back is treated as coming from outside: a file that is short, too long, of another format or key
 * is not used and is deleted. Files are written whole under another name and then renamed, so that a reader never
 * sees half of one; past {@link #capacity} bytes the least lately used regions are deleted.
 */
public final class RegionCache implements RegionStore {
    /** Raised when the file format changes. */
    static final int FORMAT = 3;
    private static final byte[] MAGIC = {'T', 'S', 'R', 'G'};
    private static final String REGION = ".region";
    private static final String FAILED = ".failed";
    /** In the name of every file not whole yet. */
    private static final String TEMP = ".tmp-";
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{64}");
    /** As large a texel file as the generator can write: the most faces a file holds and {@link RegionLimits#TEXELS}. */
    static final int MAX_PART = SkinTexels.HEAD + 65535 * SkinTexels.FACE_BYTES
            + RegionLimits.TEXELS * SkinTexels.TEXEL_BYTES;
    /**
     * As long as a kept region may be: the most faces in each of its three files, the texels of all three together, and
     * what packing them adds where nothing gets smaller.
     */
    static final int MAX_KEPT = 3 * (SkinTexels.HEAD + 65535 * SkinTexels.FACE_BYTES)
            + RegionLimits.REGION_PIXELS * SkinTexels.TEXEL_BYTES + (64 << 10);
    /** How much of a region is packed at a time: about a millisecond's worth (1.6 MB takes some 28 ms). */
    private static final int PIECE = 64 << 10;
    /** The layout keys, of whatever version, at the end of a region: this version's take about 140 bytes. */
    private static final int MAX_LAYOUT = 4096;
    /** A refusal's reason, as kept; and a refusal whole, the limits it was made under with it. */
    static final int MAX_REASON = 400;
    static final int MAX_REFUSAL = 8192;
    /** Temporary files older than this are left over from a game that stopped while writing, and are deleted. */
    private static final long STALE_TEMP_MS = 3_600_000L;
    /** A region only asked after ({@link #kept}) is marked as used once this long after it last was. */
    private static final long USED_AGAIN_MS = 86_400_000L;
    /**
     * The limits a refusal was made under: a refusal kept under other limits is not taken for one under these (the
     * limits may be widened without the generator's version being raised).
     */
    static final String LIMITS = String.join(" | ", RegionLimits.refusals());
    /**
     * A refusal's first line. The layout keys are worked out with the region, and may be what refused the files: a
     * refusal kept under keys of another version is not taken for one under these.
     */
    private static final String REFUSED = "taczspray region refused " + FORMAT + " layout " + LayoutKey.VERSION;

    private final Path dir;
    private final long capacity;
    private final AtomicLong size = new AtomicLong();
    /** Opened (the directory made and looked through) on first use, on the thread that uses it. */
    private boolean opened;
    /** What memory ran out over as it was read ({@link #skip}). */
    private final Set<String> skipped = ConcurrentHashMap.newKeySet();
    /** The directory cannot be used: nothing is kept, everything is worked out again. */
    private volatile boolean unusable;

    /**
     * Touches nothing on disk: the directory is made and looked through on first use (so on the service's threads).
     *
     * @param dir      the directory, made when missing; temporary files left in it long ago are deleted
     * @param capacity the bytes the regions may take together before the least lately used go
     */
    public RegionCache(Path dir, long capacity) {
        this.dir = dir;
        this.capacity = capacity;
    }

    /** False when the directory could not be made or read: the cache then keeps nothing. */
    @Override
    public boolean usable() {
        open();
        return !unusable;
    }

    private synchronized void open() {
        if (opened) {
            return;
        }
        opened = true;
        try {
            Files.createDirectories(dir);
            scan();
        } catch (IOException | RuntimeException e) {
            unusable = true;
        }
    }

    /** A name in the directory for a file that takes another's place once it is whole: no two the same. */
    Path temp(String name) {
        return dir.resolve(name + TEMP + UUID.randomUUID());
    }

    /** Deletes what a game that ended while it wrote left behind; not what another running now may be writing. */
    void sweep() {
        long now = System.currentTimeMillis();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*" + TEMP + "*")) {
            for (Path f : files) {
                if (now - modified(f) > STALE_TEMP_MS) {
                    delete(f);
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            // it stays, and only takes room
        }
    }

    private void scan() throws IOException {
        sweep();
        long total = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path f : files) {
                String name = f.getFileName().toString();
                try {
                    if (name.endsWith(REGION) || name.endsWith(FAILED)) {
                        total += Files.size(f);
                    }
                } catch (IOException e) {
                    // one file that cannot be looked at is passed over
                }
            }
        }
        size.set(total);
    }

    /** The key of a region made from {@code inputs} under {@code spec}'s rules for the gun, cover and release. */
    public static String key(GunInputs inputs, GunSpec spec, GunSpec.Cover cover, String release) {
        return key(inputs.key(), spec.rules(inputs.gun()), cover, release);
    }

    static String key(String inputs, String rules, GunSpec.Cover cover, String release) {
        MessageDigest d = sha256();
        // the layout keys are not part of it: a region kept with keys of another version is the same region, and only
        // its keys are worked out again (RegionService)
        for (String part : new String[]{"taczspray region", Integer.toString(RegionGenerator.VERSION), inputs, rules,
                cover.key(), release}) {
            byte[] b = part.getBytes(StandardCharsets.UTF_8);
            d.update(ByteBuffer.allocate(4).putInt(b.length).array());
            d.update(b);
        }
        return HexFormat.of().formatHex(d.digest());
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    @Nullable
    public RegionGenerator.Bins get(String key) {
        Path f = file(key, REGION);
        if (!usable() || skipped.contains(key)) {
            return null;
        }
        byte[] raw;
        try {
            if (!Files.isRegularFile(f) || Files.size(f) > MAX_KEPT) {
                return null;
            }
            raw = Files.readAllBytes(f);
        } catch (IOException e) {
            return null;
        }
        RegionGenerator.Bins bins = decode(raw, key);
        if (bins == null) {
            delete(f);
            return null;
        }
        try {
            Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException e) {
            // used without being marked as used: it may go sooner
        }
        return bins;
    }

    /** Development: a cache in {@code dir} with nothing kept in it: what an earlier one kept there is deleted. */
    public static RegionCache emptied(Path dir, long most) {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path f : files) {
                String name = f.getFileName().toString();
                if (name.endsWith(REGION) || name.endsWith(FAILED)) {
                    Files.deleteIfExists(f);
                }
            }
        } catch (IOException e) {
            // none there yet; one that cannot be deleted is found kept, and is not worked out again
        }
        return new RegionCache(dir, most);
    }

    @Override
    public long kept(String key) {
        Path f = file(key, REGION);
        if (!usable()) {
            return -1;
        }
        try {
            if (Files.isRegularFile(f) && !skipped.contains(key)) {
                long now = System.currentTimeMillis();
                if (now - modified(f) > USED_AGAIN_MS) {
                    Files.setLastModifiedTime(f, FileTime.fromMillis(now));
                }
                return Files.size(f);
            }
        } catch (IOException e) {
            // as if it were not there
        }
        return failed(key) == null ? -1 : sizeOf(file(key, FAILED));
    }

    @Override
    public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
        Path f = file(key, REGION);
        if (!usable()) {
            return false;
        }
        byte[] data = encode(key, bins, LayoutKey.VERSION, between);
        long before = sizeOf(f);
        if (!write(f, data)) {
            return false;
        }
        skipped.remove(key);
        size.addAndGet(data.length - before);
        trim();
        return true;
    }

    @Override
    @Nullable
    public String failed(String key) {
        Path f = file(key, FAILED);
        if (!usable()) {
            return null;
        }
        try {
            if (!Files.isRegularFile(f)) {
                return null;
            }
            String reason = Files.size(f) > MAX_REFUSAL ? null : refusal(Files.readAllBytes(f));
            if (reason == null) {
                // made under other limits, or not ours: worked out again, and kept again if refused again
                delete(f);
            }
            return reason;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The reason of a refusal as {@link #refused} writes one, fit for a line of the log whoever wrote it; null when it
     * was made under other limits, or is none.
     */
    @Nullable
    static String refusal(byte[] kept) {
        String[] lines = new String(kept, StandardCharsets.UTF_8).split("\n", 3);
        return lines.length == 3 && lines[0].equals(REFUSED) && lines[1].equals(LIMITS)
                && lines[2].length() <= MAX_REASON ? lines[2].replaceAll("\\p{Cntrl}", " ") : null;
    }

    static byte[] refused(String reason) {
        String r = reason.replace('\n', ' ').replace('\r', ' ');
        if (r.length() > MAX_REASON) {
            r = r.substring(0, MAX_REASON);
        }
        return (REFUSED + "\n" + LIMITS + "\n" + r).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean fail(String key, String reason) {
        Path f = file(key, FAILED);
        if (!usable()) {
            return false;
        }
        byte[] data = refused(reason);
        if (!write(f, data)) {
            return false;
        }
        // counted with the regions, and trimmed with them: a gun pack being worked on leaves one per change
        size.addAndGet(data.length);
        trim();
        return true;
    }

    @Override
    public void drop(String key) {
        Path f = file(key, REGION);
        if (usable()) {
            long before = sizeOf(f);
            if (delete(f)) {
                size.addAndGet(-before);
            }
        }
    }

    @Override
    public void skip(String key) {
        skipped.add(key);
    }

    /**
     * The bytes of what is kept under {@code key}, as they are on disk.
     *
     * @throws IOException when it is not kept
     */
    byte[] raw(String key, boolean refusal) throws IOException {
        return Files.readAllBytes(file(key, refusal ? FAILED : REGION));
    }

    /** Deletes what is kept under any other key. */
    void keepOnly(Set<String> keys) {
        if (!usable()) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*{" + REGION + "," + FAILED + "}")) {
            for (Path f : files) {
                String name = f.getFileName().toString();
                if (!keys.contains(name.substring(0, name.lastIndexOf('.')))) {
                    long bytes = sizeOf(f);
                    if (delete(f)) {
                        size.addAndGet(-bytes);
                    }
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            // it stays, and only takes room
        }
    }

    /** The bytes the kept regions take, as counted when the directory was looked through and since. */
    public long size() {
        open();
        return size.get();
    }

    private Path file(String key, String suffix) {
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("not a key: " + key);
        }
        return dir.resolve(key + suffix);
    }

    private boolean write(Path f, byte[] data) {
        Path temp = temp(f.getFileName().toString());
        try {
            // the directory may have been deleted while the game runs
            Files.createDirectories(dir);
            Files.write(temp, data);
            try {
                move(temp, f);
            } catch (FileSystemException e) {
                // on Windows a file another program holds open (a virus scanner, the indexer) cannot be replaced
                // for a moment: once more, then not kept this time
                LockSupport.parkNanos(50_000_000L);
                move(temp, f);
            }
            return true;
        } catch (IOException e) {
            delete(temp);
            return false;
        }
    }

    /** Puts a file in the place of another, at once where the disk can. */
    static void move(Path temp, Path f) throws IOException {
        try {
            Files.move(temp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private synchronized void trim() {
        if (size.get() <= capacity) {
            return;
        }
        List<Path> regions = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*{" + REGION + "," + FAILED + "}")) {
            files.forEach(regions::add);
        } catch (IOException e) {
            return;
        }
        regions.sort(Comparator.comparingLong(RegionCache::modified));
        long total = 0;
        for (Path f : regions) {
            total += sizeOf(f);
        }
        long goal = capacity - capacity / 10;
        for (Path f : regions) {
            if (total <= goal) {
                break;
            }
            long s = sizeOf(f);
            if (delete(f)) {
                total -= s;
            }
        }
        size.set(total);
    }

    private static long modified(Path f) {
        try {
            return Files.getLastModifiedTime(f).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static long sizeOf(Path f) {
        try {
            return Files.size(f);
        } catch (IOException e) {
            return 0;
        }
    }

    private static boolean delete(Path f) {
        try {
            Files.delete(f);
            return true;
        } catch (NoSuchFileException e) {
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    static byte[] encode(String key, RegionGenerator.Bins bins) {
        return encode(key, bins, LayoutKey.VERSION);
    }

    /** As {@link #encode(String, RegionGenerator.Bins)}, saying the layout keys are of {@code keyVersion}. */
    static byte[] encode(String key, RegionGenerator.Bins bins, int keyVersion) {
        return encode(key, bins, keyVersion, RegionCheckpoint.NONE);
    }

    /** @param between reached after each {@link #PIECE} bytes packed */
    private static byte[] encode(String key, RegionGenerator.Bins bins, int keyVersion, RegionCheckpoint between) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(MAGIC);
            DataOutputStream head = new DataOutputStream(out);
            head.writeInt(FORMAT);
            head.write(key.getBytes(StandardCharsets.US_ASCII));
            try (DataOutputStream body = new DataOutputStream(new DeflaterOutputStream(out))) {
                for (byte[] part : new byte[][]{bins.main(), bins.lod(), bins.mags()}) {
                    body.writeInt(part == null ? -1 : part.length);
                    for (int at = 0; part != null && at < part.length; at += PIECE) {
                        body.write(part, at, Math.min(PIECE, part.length - at));
                        between.reached();
                    }
                }
                LayoutKey.Keys layout = Objects.requireNonNull(bins.layout(), "a region is kept with its layout");
                body.writeInt(keyVersion);
                body.writeUTF(layout.near());
                body.writeUTF(layout.far() == null ? "" : layout.far());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);   // in memory
        }
        return out.toByteArray();
    }

    /** The region in {@code raw}, or null for anything that is not one under {@code key}. */
    @Nullable
    static RegionGenerator.Bins decode(byte[] raw, String key) {
        int headLength = MAGIC.length + 4 + 64;
        if (raw.length < headLength) {
            return null;
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (raw[i] != MAGIC[i]) {
                return null;
            }
        }
        if (ByteBuffer.wrap(raw, MAGIC.length, 4).getInt() != FORMAT
                || !new String(raw, MAGIC.length + 4, 64, StandardCharsets.US_ASCII).equals(key)) {
            return null;
        }
        try (DataInputStream body = new DataInputStream(new InflaterInputStream(
                new java.io.ByteArrayInputStream(raw, headLength, raw.length - headLength)))) {
            byte[][] parts = new byte[3][];
            long texels = 0;
            for (int i = 0; i < 3; i++) {
                int n = body.readInt();
                if (n < -1 || n > MAX_PART || (n == -1 && i == 0)) {
                    return null;
                }
                if (n < 0) {
                    continue;
                }
                // what it says it has, before there is room made for it: as long as that says, and all three together
                // no more than one region. One shorter than a head is none, and whoever uses it is told so
                byte[] head = new byte[Math.min(n, SkinTexels.HEAD)];
                body.readFully(head);
                if (n >= SkinTexels.HEAD) {
                    SkinTexels.Head says = SkinTexels.head(head);
                    texels += says.count();
                    if (says.bytes() != n || texels > RegionLimits.REGION_PIXELS) {
                        return null;
                    }
                }
                parts[i] = Arrays.copyOf(head, n);
                body.readFully(parts[i], head.length, n - head.length);
            }
            if (body.readInt() != LayoutKey.VERSION) {
                // keys of another version: the region stands, its keys are worked out again before it is used. Read to
                // the stream's end all the same: only there is its checksum looked at
                return body.readNBytes(MAX_LAYOUT + 1).length > MAX_LAYOUT ? null
                        : new RegionGenerator.Bins(parts[0], parts[1], parts[2], null);
            }
            String near = body.readUTF();
            String far = body.readUTF();
            // a LayoutKey's digests are hex SHA-256 too
            if (!KEY.matcher(near).matches() || (!far.isEmpty() && !KEY.matcher(far).matches()) || body.read() != -1) {
                return null;
            }
            return new RegionGenerator.Bins(parts[0], parts[1], parts[2],
                    new LayoutKey.Keys(near, far.isEmpty() ? null : far));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
