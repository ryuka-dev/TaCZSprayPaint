package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.client.RegionSource;
import io.github.ryukadev.taczspray.client.SkinTexels;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.OverrideFile;
import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionLimits;
import io.github.ryukadev.taczspray.region.RegionWork;
import io.github.ryukadev.taczspray.region.TextureAlpha;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The regions of the guns being played with, worked out on this machine from the guns' files: the one owner of region
 * texels on the client ({@code FinishTextures} only reads them).
 *
 * <p>Three threads, none of them the render thread, which only asks ({@link #get}, {@link #want}) and is never kept
 * waiting. {@code region-io} reads a gun's files, works out its key and looks it up in the cache; it never generates,
 * so a region already on disk is never held up behind one being generated. Two {@code region} threads generate what
 * the cache lacks, one at a time: the other, if busy, waits at a checkpoint of its own region (keeping it) for the one
 * that is wanted more. A region less wanted than all that waits is given up at its next checkpoint and taken up again
 * later.
 *
 * <p>What is right rests on two things, not on catching every resource reload: what is kept on disk is keyed by the
 * bytes it was made from; and a region found for a gun is bound to the resource epoch it was read in, and is looked
 * for again once the resources change (served as it was meanwhile). A region whose files changed while it was being
 * generated is still kept, under the key of the files it was made from.
 *
 * <p>Only the generator's refusal of a gun's files is kept as a reason it has no region. A file that could not be read,
 * one past a limit as it was read, a lack of memory, a region given up: none of these is kept on disk.
 */
public final class RegionService implements RegionSource, RegionBake.Room {
    /** How much a region is wanted, least first. */
    public enum Priority {
        /** Worked out ahead, for guns that may come. Only while {@link Settings#prewarmAllowed} says. */
        PREWARM(Long.MAX_VALUE),
        /** A gun likely to be drawn soon: in the player's inventory, seen in another's hands. */
        PREDICT(60_000),
        /** Being drawn. */
        DRAWN(2_000),
        /** In the player's hands. */
        HELD(2_000),
        /** Being revealed: just painted. */
        REVEAL(10_000);

        /** How long a wish lasts without being made again. */
        final long lasts;

        Priority(long lasts) {
            this.lasts = lasts;
        }
    }

    /** What a pixel a marking looks at may take while the region lasts, in bytes, for the room it is given. */
    static final long BYTES_PER_PIXEL = 150;
    /** When a read that the game's resources refused is tried again; then not again until they change. */
    static final long[] RETRY_MS = {1_000, 5_000, 30_000};
    /** How often a waiting thread looks again, at most. */
    private static final long POLL_MS = 20;
    /**
     * What the regions of guns the mod has no rules for may take together in memory ({@link #othersMost}). The guns of
     * other packs measured take 0.1 to 0.15 MB for a region at the median, a little under 0.5 MB on average and 4.5 MB
     * at most, so this holds some six hundred of them; one may come to 35 MB within {@link
     * io.github.ryukadev.taczspray.region.RegionLimits}, and a server may have 4096 such guns.
     */
    static final long OTHERS_BYTES = 256L << 20;
    /**
     * How long a region is not let go after it was asked for: what is carried and what others hold is asked for twice
     * a second, so one let go sooner would be read back at once.
     */
    static final long LATELY_MS = 10_000;
    /** The epoch of what holds for the rest of the game. */
    private static final long FOR_THIS_GAME = Long.MAX_VALUE;
    /** For a name no gun's region has: made once, its trace left out (asked for each frame). */
    private static final Failed NO_SUCH = new Failed(new IOException("no gun's region is called that", null) {
        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    });
    /** How many threads generate (one at a time). */
    static final int GENERATORS = 2;

    /** Generates one region (the generator, or a stand-in in tests). */
    @FunctionalInterface
    public interface Generator {
        RegionGenerator.Bins generate(GunInputs in, GunSpec.Cover cover, RegionWork work);
    }

    /** What the service tells the game. Called on the service's threads unless said otherwise. */
    public interface Events {
        /**
         * A region already handed out changed (its gun's files did, or it now has texels where it had none): textures
         * made with it, or found to have none for it, are out of date. Runs on {@link Settings#main}.
         */
        void changed(String region);

        /** Something the player's log should have. */
        void warn(String message);

        /** A region was found: generated now, or read from the cache. For checks; nothing may rest on it. */
        default void found(String region, String key, RegionGenerator.Bins bins, boolean cached) {
        }

        /** A region was found to have none: for checks, as {@link #found}. */
        default void failed(String region, String why) {
        }
    }

    /** What the player says of guns the mod has no rules for ({@link OverrideFiles}); asked on the service's threads. */
    @FunctionalInterface
    public interface Overrides {
        Overrides NONE = gun -> null;

        @Nullable
        OverrideFile.Gun of(String gun);
    }

    /**
     * @param files          the gun's files (read on the service's threads; throws {@link ResourceUnavailable} for
     *                       what the game threw)
     * @param generator      of the guns the mod has rules for ({@code spec}); the others' regions are {@link
     *                       io.github.ryukadev.taczspray.region.PackRegions}'s
     * @param othersBytes    what the regions of those others may take together ({@link #othersMost})
     * @param main           where {@link Events#changed} runs: the render thread
     * @param prewarmAllowed whether regions wanted only ahead of time may be generated now
     */
    public record Settings(GunInputs.Files files, ResourceEpoch epoch, RegionStore cache, GunSpec spec,
                           String release, RegionNames names, Generator generator, Overrides overrides,
                           long othersBytes, HeapWatch heap, Executor main, Events events, LongSupplier clock,
                           BooleanSupplier prewarmAllowed) {
    }

    /**
     * Counts, for {@code /taczspray perf}: {@code cached} regions were read from this machine's own cache, {@code
     * shipped} from the file that came with the pack.
     */
    public record Stats(long reads, long readsAgain, long cached, long generated, long refused, long unread,
                        long givenUp, int waiting, int known, long rekeyed, long shipped) {
    }

    private final Settings s;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    /** Regions to look for, and jobs to generate: guarded by {@link #lock}. */
    private final Set<Entry> toRead = new LinkedHashSet<>();
    private final Set<Job> toGenerate = new LinkedHashSet<>();
    private final Object lock = new Object();
    /** The job generating now; the others with a thread wait for it. Guarded by {@link #lock}. */
    @Nullable
    private Job holder;
    private final Set<Job> waiting = new HashSet<>();
    private final Set<Job> alive = new HashSet<>();
    private long reserved;
    /** After a lack of memory, one region is generated at a time for the rest of the game. Guarded by {@link #lock}. */
    private boolean oneAtATime;
    /** What the regions found of guns the mod has no rules for take. Written under {@link #lock}. */
    private volatile long othersBytes;
    /** It was said that they take all they may; once until the server is left. Guarded by {@link #lock}. */
    private boolean saidFull;
    /** {@link #makeRoom} let go of some for a gun in the hand: while it waits, only such a gun takes the room. */
    private boolean keptForHeld;
    private volatile boolean stopped;
    private final List<Thread> threads = new ArrayList<>();
    private final AtomicLong reads = new AtomicLong();
    private final AtomicLong readsAgain = new AtomicLong();
    private final AtomicLong cached = new AtomicLong();
    private final AtomicLong shipped = new AtomicLong();
    private final AtomicLong generated = new AtomicLong();
    private final AtomicLong refused = new AtomicLong();
    private final AtomicLong unread = new AtomicLong();
    private final AtomicLong givenUp = new AtomicLong();
    /** Regions read from the cache with layout keys of another version, whose keys were worked out again. */
    private final AtomicLong rekeyed = new AtomicLong();

    public RegionService(Settings settings) {
        this.s = settings;
    }

    /** Starts the threads (daemons, lowest priority). */
    public synchronized void start() {
        if (!threads.isEmpty() || stopped) {
            return;
        }
        threads.add(thread("taczspray-region-io", this::readLoop));
        for (int i = 0; i < GENERATORS; i++) {
            threads.add(thread("taczspray-region-" + i, this::generateLoop));
        }
        threads.forEach(Thread::start);
    }

    private static Thread thread(String name, Runnable body) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    }

    /**
     * Stops for good: nothing more is read, generated or written; a region being generated stops at its next
     * checkpoint. The threads are never interrupted (an interrupt closes a zipped pack's channel for every reader).
     */
    public void stop() {
        stopped = true;
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    /**
     * Waits up to {@code millis} for the threads to end once {@link #stop stopped}, a write under way included: for a
     * test that deletes the cache's folder after. Never asked in the game, where the threads are daemons.
     *
     * @return whether every thread has ended
     */
    boolean awaitStopped(long millis) throws InterruptedException {
        long until = System.currentTimeMillis() + millis;
        List<Thread> all;
        synchronized (this) {
            all = new ArrayList<>(threads);
        }
        for (Thread t : all) {
            t.join(Math.max(1, until - System.currentTimeMillis()));
            if (t.isAlive()) {
                return false;
            }
        }
        return true;
    }

    // ---- the render thread's side

    /** A region's texels, or why there are none yet; asks for it as being drawn. Never waits. */
    @Override
    public Result get(String region) {
        return ask(region, Priority.DRAWN);
    }

    /** A region's texels, or why there are none yet; asks for it as {@code priority}. Never waits. */
    public Result get(String region, Priority priority) {
        return ask(region, priority);
    }

    /** Asks for a region ahead of being drawn, or more than as drawn (held, revealed). */
    public void want(String region, Priority priority) {
        ask(region, priority);
    }

    /**
     * What a region came to so far, as {@link #get} gives it, without asking for it: null where nothing was found and
     * nobody asks for it.
     */
    @Nullable
    public Result peek(String region) {
        if (s.names().target(region) == null) {
            return NO_SUCH;
        }
        Entry en = entries.get(region);
        if (en == null) {
            return null;
        }
        Result found = answer(en);
        return found instanceof Pending && en.rank(s.clock().getAsLong()) < 0 ? null : found;
    }

    /** {@link System#nanoTime} when a region's texels were last found; -1 for one that has none so far. For timing. */
    public long foundAt(String region) {
        Entry en = entries.get(region);
        return en == null || en.models == null ? -1 : en.foundAt;
    }

    private Result ask(String region, Priority priority) {
        Entry en = entries.get(region);
        if (en == null) {
            RegionNames.Target target = s.names().target(region);
            if (target == null) {
                return NO_SUCH;
            }
            en = entries.computeIfAbsent(region, r -> new Entry(r, target));
        }
        long now = s.clock().getAsLong();
        en.wanted.set(priority.ordinal(), now);
        Result found = answer(en);
        // looked for in this epoch already (found, refused, or being generated): not again until it changes
        if (!fresh(en) && en.lookedIn != s.epoch().now()) {
            lookFor(en);
        }
        return found;
    }

    /** Whether what was found for a region holds now. */
    private boolean fresh(Entry en) {
        long bound = en.epoch;
        return bound == s.epoch().now() || bound == FOR_THIS_GAME;
    }

    private Result answer(Entry en) {
        Models models = en.models;
        IOException failure = en.failure;
        if (failure != null && (fresh(en) || en.failureKept)) {
            return new Failed(failure, en.refused);
        }
        return models != null ? new Ready(models) : new Pending();
    }

    /**
     * Forgets the regions of guns the mod has no rules for, and what was found for them: the server that had the guns
     * was left. Those kept on disk stay there.
     *
     * @return the regions forgotten, by name
     */
    public List<String> forgetOthers() {
        List<String> gone = new ArrayList<>();
        synchronized (lock) {
            saidFull = false;
            keptForHeld = false;
            for (Entry en : entries.values()) {
                if (en.target.display() != null) {
                    forget(en);
                    gone.add(en.region);
                }
            }
            lock.notifyAll();
        }
        return gone;
    }

    /** Lets go of a region, whatever is being done for it (guarded by {@link #lock}). */
    private void forget(Entry en) {
        en.gone = true;
        toRead.remove(en);
        detach(en);
        en.forgetWishes();
        hold(en, null);
        entries.remove(en.region, en);
    }

    /** What the regions of guns the mod has no rules for may take in a heap of at most so many bytes. */
    public static long othersMost(long maxHeap) {
        return Math.min(OTHERS_BYTES, maxHeap / 8);
    }

    /**
     * Lets go of regions of guns the mod has no rules for, those not asked for the longest first, once they come near
     * all they may take together ({@link Settings#othersBytes}): on one server a player may see any number of them.
     * One asked for of late stays, as does one being drawn. When those alone take it all, no more are read or worked
     * out until there is room, and the guns waiting for one are drawn as they are; said once. The one being read then
     * and those being generated still come, so that it may be gone over by as many. What is let go stays on disk, and
     * is read back once it is asked for again. The mod's own guns are not counted: there are only so many. Render
     * thread, after what is drawn and carried was asked for.
     *
     * <p>A gun in the player's hands or on a screen does not wait for that: what is asked for only as carried or held
     * by others ({@link Priority#PREDICT}), and was not drawn of late, gives way to it, as much as it takes to let it
     * in. The room is kept for it meanwhile, and what gave way does not come back while there is so little ({@link
     * #waits}): the two would take it from each other for ever.
     *
     * @param drawn the regions painted on guns drawn just now; asked for only when some are to go
     * @return the regions let go, by name
     */
    public List<String> makeRoom(Supplier<Set<String>> drawn) {
        long most = s.othersBytes();
        long aim = aim();
        if (othersBytes <= aim) {
            return List.of();
        }
        Set<String> stay = drawn.get();
        List<String> gone = new ArrayList<>();
        boolean say = false;
        synchronized (lock) {
            long now = s.clock().getAsLong();
            List<Entry> idle = new ArrayList<>();
            for (String region : stay) {
                Entry en = entries.get(region);
                if (en != null) {
                    en.seenAt = now;
                }
            }
            for (Entry en : entries.values()) {
                if (en.target.display() != null && en.models != null && now - en.lastWanted() > LATELY_MS
                        && !stay.contains(en.region)) {
                    idle.add(en);
                }
            }
            idle.sort(Comparator.comparingLong(Entry::lastWanted));
            for (Entry en : idle) {
                if (othersBytes <= aim) {
                    break;
                }
                forget(en);
                gone.add(en.region);
            }
            if (full() && heldWaits(now)) {
                for (Entry en : givingWay(now, stay)) {
                    forget(en);
                    gone.add(en.region);
                    keptForHeld = true;
                }
            }
            if (full() && !saidFull) {
                saidFull = true;
                say = true;
            }
            lock.notifyAll();
        }
        if (say) {
            s.events().warn("the regions of the guns of other gun packs drawn or carried now take all the memory they "
                    + "may (" + (most >> 20) + " MB); more such guns are drawn without a finish until some are put away");
        }
        return gone;
    }

    /** Whether no more regions of guns the mod has no rules for are taken in for now. */
    private boolean full() {
        return othersBytes >= s.othersBytes();
    }

    /** What they are brought down to: some room is kept free, so that a gun first drawn need not wait for a look there. */
    private long aim() {
        long most = s.othersBytes();
        return most - most / 8;
    }

    /**
     * Whether a region of a gun the mod has no rules for, with nothing yet, is not to be taken in for now, wanted as it
     * is: there is no room; or the room was made for the gun in the hand, and this is another; or it is not drawn, and
     * only the room for those that are is left.
     *
     * @param kept {@link #roomKept} now
     */
    private boolean waits(int rank, boolean kept) {
        return full() || kept && rank < Priority.HELD.ordinal()
                || rank < Priority.DRAWN.ordinal() && othersBytes >= aim();
    }

    /** Whether the room made for a gun in the hand is still kept for it (guarded by {@link #lock}). */
    private boolean roomKept(long now) {
        keptForHeld = keptForHeld && heldWaits(now);
        return keptForHeld;
    }

    /**
     * Whether a gun the mod has no rules for, in the player's hands or on a screen, has no region yet and may get one
     * (guarded by {@link #lock}). One to be read again only later keeps no room until then.
     */
    private boolean heldWaits(long now) {
        for (Entry en : entries.values()) {
            if (en.target.display() != null && en.rank(now) >= Priority.HELD.ordinal() && en.retryAt <= now
                    && answer(en) instanceof Pending) {
                return true;
            }
        }
        return false;
    }

    /**
     * The regions to let go of for the gun in the hand, those drawn the longest ago first: just enough to be no longer
     * {@link #full}, none if all of them are not (guarded by {@link #lock}).
     */
    private List<Entry> givingWay(long now, Set<String> stay) {
        List<Entry> carried = new ArrayList<>();
        for (Entry en : entries.values()) {
            if (en.target.display() != null && en.models != null && now - en.lastDrawn() > LATELY_MS
                    && !stay.contains(en.region)) {
                carried.add(en);
            }
        }
        carried.sort(Comparator.comparingLong(Entry::lastDrawn).thenComparingLong(Entry::lastWanted));
        long left = othersBytes;
        for (int i = 0; i < carried.size(); i++) {
            left -= bytes(carried.get(i).models);
            if (left < s.othersBytes()) {
                return carried.subList(0, i + 1);
            }
        }
        return List.of();
    }

    /**
     * Whether a gun the mod has no rules for takes no finish at all, for its own files' or its override's sake: both
     * its shell and the whole of it were refused. One of them refused says nothing of the gun yet, as the shell may be
     * within the limits the whole gun is past; while the other was not asked for this is false. Asks for nothing.
     */
    public boolean refused(String gun, String display) {
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            if (!(peek(RegionNames.other(gun, display, cover)) instanceof RegionSource.Failed f && f.refused())) {
                return false;
            }
        }
        return true;
    }

    /** What the regions found of guns the mod has no rules for take, in bytes. */
    long othersBytes() {
        return othersBytes;
    }

    /** Sets the texels found for a region, counting what they take (guarded by {@link #lock}). */
    private void hold(Entry en, @Nullable Models models) {
        if (en.target.display() != null) {
            othersBytes += bytes(models) - bytes(en.models);
        }
        en.models = models;
    }

    private static long bytes(@Nullable Models models) {
        if (models == null) {
            return 0;
        }
        long bytes = 0;
        Set<SkinTexels> each = new HashSet<>(Arrays.asList(models.array()));   // painted may be main itself
        for (SkinTexels t : each) {
            bytes += t == null ? 0 : t.heapBytes();
        }
        return bytes;
    }

    /**
     * Forgets how much each region was wanted (another world's guns): what was found stays, and a region being
     * generated for them gives way to any asked for again.
     */
    public void forgetWishes() {
        entries.values().forEach(Entry::forgetWishes);
    }

    public Stats stats() {
        synchronized (lock) {
            return new Stats(reads.get(), readsAgain.get(), cached.get(), generated.get(), refused.get(), unread.get(),
                    givenUp.get(), toRead.size() + toGenerate.size(), entries.size(), rekeyed.get(), shipped.get());
        }
    }

    // ---- looking for a region (region-io)

    private void lookFor(Entry en) {
        if (en.queued.compareAndSet(false, true)) {
            synchronized (lock) {
                if (!en.gone) {
                    toRead.add(en);
                    lock.notifyAll();
                }
            }
        }
    }

    private void readLoop() {
        while (!stopped) {
            try {
                Entry en = takeToRead();
                if (en == null) {
                    continue;
                }
                try {
                    resolve(en);
                } catch (Throwable t) {
                    // whatever went wrong costs this region, for this epoch, and the thread goes on
                    bindFailure(en, s.epoch().now(), null, "could not be looked for: " + t, null);
                    s.events().warn("region " + en.region + ": " + t);
                }
            } catch (Throwable t) {
                // even what handles a failure may fail (short of memory): the thread is never lost
                pause();
            }
        }
    }

    private void pause() {
        synchronized (lock) {
            waitOn(POLL_MS * 5);
        }
    }

    @Nullable
    private Entry takeToRead() {
        synchronized (lock) {
            while (!stopped) {
                long now = s.clock().getAsLong();
                Entry best = null;
                int bestRank = -1;
                boolean kept = roomKept(now);
                long nextRetry = Long.MAX_VALUE;
                for (Entry en : toRead) {
                    if (en.retryAt > now) {
                        nextRetry = Math.min(nextRetry, en.retryAt);
                        continue;
                    }
                    int rank = en.rank(now);
                    if (en.target.display() != null && en.models == null && waits(rank, kept)) {
                        continue;   // until there is room for it (makeRoom)
                    }
                    if (rank > bestRank) {
                        best = en;
                        bestRank = rank;
                    }
                }
                if (best != null) {
                    toRead.remove(best);
                    // looked for in this epoch from now: asking again while it is read queues it no second time
                    best.lookedIn = s.epoch().now();
                    best.queued.set(false);
                    return best;
                }
                waitOn(nextRetry == Long.MAX_VALUE ? POLL_MS * 50 : Math.max(1, Math.min(nextRetry - now, POLL_MS * 50)));
            }
            return null;
        }
    }

    private void resolve(Entry en) {
        long e = s.epoch().settled(() -> !stopped);
        if (e < 0) {
            return;
        }
        if (en.readIn == e) {
            return;   // read in this epoch already (queued again while being read)
        }
        RegionFiles in;
        try {
            reads.incrementAndGet();
            in = RegionFiles.read(en.target, s);
        } catch (ResourceUnavailable | BadModelException ex) {
            readFailed(en, e, ex);
            return;
        }
        if (!s.epoch().sound(e)) {
            readAgain(en);
            return;
        }
        en.tries = 0;
        en.lookedIn = e;
        en.readIn = e;
        String key = in.key();
        synchronized (lock) {
            if (key.equals(en.key) && (en.models != null || en.failureKept)) {
                // the same files: what was found stands, and whatever was being generated for other files is not
                detach(en);
                en.epoch = e;
                return;
            }
        }
        RegionGenerator.Bins bins = rekeyed(s.cache().get(key), key, in);
        // where TaCZ binds the textures: a function of the display, which the key covers, so the same for every region
        // of these files
        Textures textures = in.textures();
        if (bins != null) {
            try {
                Models models = models(bins, en.target.cover(), textures);
                countKept(key);
                if (publish(en, e, key, models, null)) {
                    s.events().found(en.region, key, bins, true);
                }
                return;
            } catch (IOException | RuntimeException bad) {
                // not what it says it is: dropped, and generated again
                s.cache().drop(key);
                s.events().warn("region " + en.region + ": the cached one does not read (" + bad.getMessage()
                        + "); generating it again");
            }
        }
        // a region is asked for first: wherever one is kept, a refusal kept elsewhere does not hide it
        String refusal = s.cache().failed(key);
        if (refusal != null) {
            bindFailure(en, e, key, in.told(refusal), null);
            return;
        }
        in = null;   // the bytes are not kept while the region waits its turn: they are read again to generate it
        generateFor(en, key, e, textures);
    }

    /** A region kept under that key is used: counted by where it was kept. */
    private void countKept(String key) {
        (s.cache().shipped(key) ? shipped : cached).incrementAndGet();
    }

    /** No longer waits for a region being generated for it (guarded by {@link #lock}). */
    private void detach(Entry en) {
        String before = en.pendingKey;
        if (before != null) {
            Job old = jobs.get(before);
            if (old != null) {
                old.wanters.remove(en);
            }
            en.pendingKey = null;
        }
    }

    private void readFailed(Entry en, long e, RuntimeException ex) {
        if (en.gone) {
            return;   // so far, and it may be let go still: checked under the lock wherever it is put back
        }
        if (!s.epoch().sound(e)) {
            readAgain(en);
            return;
        }
        if (ex instanceof ResourceUnavailable) {
            unread.incrementAndGet();
            if (en.triesIn != e) {
                en.triesIn = e;
                en.tries = 0;
            }
            if (en.tries < RETRY_MS.length) {
                en.retryAt = s.clock().getAsLong() + RETRY_MS[en.tries++];
                synchronized (lock) {
                    if (!en.gone && en.queued.compareAndSet(false, true)) {
                        toRead.add(en);
                    }
                    lock.notifyAll();
                }
                return;
            }
            s.events().warn("region " + en.region + ": the game's resources would not give " + en.target.gun()
                    + "'s files: " + ex.getMessage());
            if (en.models != null) {
                // what was found before stays in use until the resources change and it is looked for again
                en.lookedIn = e;
                return;
            }
        }
        // read as far as it went, in this epoch: not kept, looked for again once the resources change
        bindFailure(en, e, null, ex.getMessage(), null, ex instanceof BadModelException);
    }

    private void readAgain(Entry en) {
        readsAgain.incrementAndGet();
        lookFor(en);
    }

    // ---- generating (region-0, region-1)

    private void generateFor(Entry en, String key, long e, Textures textures) {
        synchronized (lock) {
            if (en.gone) {
                return;   // let go while its files were read: nobody would ever take the job up, or drop it
            }
            if (!key.equals(en.pendingKey)) {
                detach(en);
            }
            en.pendingKey = key;
            Job job = jobs.computeIfAbsent(key, k -> new Job(k, en.target, textures));
            job.wanters.add(en);
            if (!alive.contains(job)) {
                toGenerate.add(job);
            }
            lock.notifyAll();
        }
    }

    private void generateLoop() {
        while (!stopped) {
            try {
                Job job = takeToGenerate();
                if (job != null) {
                    generate(job);
                }
            } catch (Throwable t) {
                // what handles a failure failed too (short of memory): the thread is never lost
                pause();
            }
        }
    }

    @Nullable
    private Job takeToGenerate() {
        synchronized (lock) {
            while (!stopped) {
                long now = s.clock().getAsLong();
                Job best = null;
                int bestRank = -1;
                boolean kept = roomKept(now);
                for (Job j : toGenerate) {
                    int rank = j.rank(now);
                    if (rank == Priority.PREWARM.ordinal() && !s.prewarmAllowed().getAsBoolean()) {
                        continue;
                    }
                    if (j.target.display() != null && waits(rank, kept) && j.adds()) {
                        continue;   // until there is room for it (makeRoom)
                    }
                    // given up for want of memory: not taken up again (its files read again) while another region
                    // still keeps it; and after a lack of memory, one region at a time
                    if (!alive.isEmpty() && (j.forMemory || oneAtATime)) {
                        continue;
                    }
                    if (rank > bestRank) {
                        best = j;
                        bestRank = rank;
                    }
                }
                for (Job j : List.copyOf(toGenerate)) {
                    if (j.unwanted()) {
                        toGenerate.remove(j);
                        jobs.remove(j.key, j);
                    }
                }
                if (best != null && !best.unwanted()) {
                    toGenerate.remove(best);
                    alive.add(best);
                    best.stop = false;
                    best.forMemory = false;
                    return best;
                }
                waitOn(POLL_MS * 10);
            }
            return null;
        }
    }

    private void generate(Job job) {
        boolean stoppedHere = false;
        try {
            // the epoch the files are read in now: what is found is bound to it (the same key as looked for)
            long e = s.epoch().settled(() -> !stopped);
            if (e < 0) {
                return;
            }
            // kept meanwhile by a job before this one for the same files (found just as it finished); one kept with
            // layout keys of another version waits for the files, read below, to have its keys worked out again
            RegionGenerator.Bins kept = s.cache().get(job.key);
            RegionGenerator.Bins stale = kept != null && kept.layout() == null ? kept : null;
            if (kept != null && stale == null) {
                try {
                    Models models = models(kept, job.target.cover(), job.textures);
                    countKept(job.key);
                    for (Entry en : job.wantersNow()) {
                        if (publish(en, e, job.key, models, job.key)) {
                            s.events().found(en.region, job.key, kept, true);
                        }
                    }
                    return;
                } catch (IOException | RuntimeException bad) {
                    s.cache().drop(job.key);
                }
            }
            RegionFiles in;
            try {
                in = RegionFiles.read(job.target, s);
            } catch (ResourceUnavailable | BadModelException ex) {
                // the files changed or would not read since they were looked for: look for them again
                lookForAgain(job);
                return;
            }
            if (!s.epoch().sound(e) || !job.key.equals(in.key())) {
                lookForAgain(job);
                return;
            }
            // only the keys are worked out from the files then, and the region kept is used as it is
            RegionGenerator.Bins rekeyedNow = rekeyed(stale, job.key, in);
            if (rekeyedNow != null) {
                Models models = null;
                try {
                    models = models(rekeyedNow, job.target.cover(), job.textures);
                } catch (IOException | RuntimeException bad) {
                    // not what it says it is: dropped, and generated below from the files read
                    s.cache().drop(job.key);
                }
                if (models != null) {
                    countKept(job.key);
                    for (Entry en : job.wantersNow()) {
                        if (publish(en, e, job.key, models, job.key)) {
                            s.events().found(en.region, job.key, rekeyedNow, true);
                        }
                    }
                    return;
                }
            }
            Checkpoint checkpoint = new Checkpoint(job);
            acquire(job);
            RegionGenerator.Bins bins;
            try {
                bins = in.generate(new RegionWork(checkpoint), said -> s.events().warn("region " + job.target.gun()
                        + " " + job.target.cover().key() + ": " + said));
            } catch (BadModelException ex) {
                String why = in.told(ex.getMessage());
                in = null;
                refused.incrementAndGet();
                s.cache().fail(job.key, ex.getMessage());
                for (Entry en : job.wantersNow()) {
                    bindFailure(en, e, job.key, why, job.key);
                }
                return;
            }
            in = null;
            generated.incrementAndGet();
            s.cache().put(job.key, bins);
            Models models;
            try {
                models = models(bins, job.target.cover(), job.textures);
            } catch (IOException bad) {
                // the generator wrote what does not read: ours to fix, not the gun's
                s.events().warn("region " + job.target.gun() + " " + job.target.cover().key() + ": " + bad);
                failAll(job, "generated texels that do not read: " + bad.getMessage());
                return;
            }
            for (Entry en : job.wantersNow()) {
                if (publish(en, e, job.key, models, job.key)) {
                    s.events().found(en.region, job.key, bins, false);
                }
            }
        } catch (RegionCheckpoint.Stopped stopped) {
            givenUp.incrementAndGet();
            stoppedHere = true;
        } catch (OutOfMemoryError oom) {
            synchronized (lock) {
                oneAtATime = true;
            }
            failAll(job, "not enough memory to work it out on this machine");
            s.events().warn("region " + job.target.gun() + " " + job.target.cover().key()
                    + ": not enough memory to work it out; given up for this game");
        } catch (Throwable ex) {
            // the generator's fault, not the files': not kept, not tried again this game
            failAll(job, "could not be worked out: " + ex);
            s.events().warn("region " + job.target.gun() + " " + job.target.cover().key() + ": " + ex);
        } finally {
            synchronized (lock) {
                if (holder == job) {
                    holder = null;
                }
                alive.remove(job);
                reserved -= job.reserved;
                job.reserved = 0;
                // decided here, under the lock, so that a region that joined the job as it ended is not left waiting
                if (stoppedHere && !stopped && !s.epoch().closed() && !job.unwanted()) {
                    toGenerate.add(job);
                } else {
                    jobs.remove(job.key, job);
                    for (Entry en : job.wanters) {
                        if (job.key.equals(en.pendingKey)) {
                            // joined after the others were served: looked for again (found in the cache, if kept)
                            en.pendingKey = null;
                            en.lookedIn = -1;
                            en.readIn = -1;
                            lookFor(en);
                        }
                    }
                }
                lock.notifyAll();
            }
        }
    }

    private void lookForAgain(Job job) {
        synchronized (lock) {
            for (Entry en : job.wantersNow()) {
                if (job.key.equals(en.pendingKey)) {
                    en.pendingKey = null;
                    en.epoch = -1;
                    en.lookedIn = -1;
                    en.readIn = -1;
                    lookFor(en);
                }
            }
        }
    }

    private void failAll(Job job, String why) {
        for (Entry en : job.wantersNow()) {
            // for this game only: bound to no key, and never looked for again
            bindFailure(en, FOR_THIS_GAME, null, why, job.key);
        }
    }

    /** Waits for the job's turn to generate: no other generating, none more wanted waiting. */
    private void acquire(Job job) {
        synchronized (lock) {
            waiting.add(job);
            try {
                while (true) {
                    check(job);
                    long now = s.clock().getAsLong();
                    if ((holder == null || holder == job) && !outranked(job, now)) {
                        holder = job;
                        return;
                    }
                    // a job that waits holds a thread: when one more wanted has no thread to run on, this one gives
                    // way altogether
                    if (holder != job && outrankedUntaken(job, now) && alive.size() >= GENERATORS) {
                        job.stop = true;
                        check(job);
                    }
                    waitOn(POLL_MS);
                }
            } finally {
                waiting.remove(job);
            }
        }
    }

    private boolean outranked(Job job, long now) {
        int rank = job.rank(now);
        for (Job w : waiting) {
            if (w != job && w.rank(now) > rank) {
                return true;
            }
        }
        return false;
    }

    private boolean outrankedUntaken(Job job, long now) {
        int rank = job.rank(now);
        for (Job w : toGenerate) {
            if (w.rank(now) > rank && !w.unwanted()) {
                return true;
            }
        }
        return false;
    }

    private void check(Job job) {
        if (stopped || s.epoch().closed() || job.stop || job.unwanted()) {
            throw new RegionCheckpoint.Stopped();
        }
    }

    /** Where a region being generated pauses, gives way or stops: never touches what it is made from. */
    private final class Checkpoint implements RegionCheckpoint {
        private final Job job;
        private int calls;

        Checkpoint(Job job) {
            this.job = job;
        }

        @Override
        public void reached() {
            synchronized (lock) {
                check(job);
                // a resource reload takes memory of its own: what takes much waits it out
                while (s.epoch().reloading()) {
                    waitOn(POLL_MS);
                    check(job);
                }
                if (++calls % 16 == 0 && s.heap().pressed()) {
                    Job least = leastAliveBut(null);
                    if (least != null && least != job && alive.size() > 1) {
                        least.stop = true;
                        least.forMemory = true;
                    } else if (least == job && alive.size() > 1) {
                        job.stop = true;
                        job.forMemory = true;
                        check(job);
                    }
                }
                long now = s.clock().getAsLong();
                if (job.rank(now) == Priority.PREWARM.ordinal() && !s.prewarmAllowed().getAsBoolean()) {
                    // wanted only ahead, and that is not allowed now: given up (taken up again when it is), so as
                    // not to hold a thread a region being drawn needs
                    throw new RegionCheckpoint.Stopped();
                }
                if (outranked(job, now)) {
                    holder = null;
                    lock.notifyAll();
                    acquire(job);
                }
            }
        }

        @Override
        public void marking(long pixels) {
            long need = pixels * BYTES_PER_PIXEL;
            synchronized (lock) {
                while (true) {
                    check(job);
                    if (reserved + need <= s.heap().room() || alone(job)) {
                        job.reserved += need;
                        reserved += need;
                        return;
                    }
                    // another region keeps memory: one less wanted gives it up
                    Job least = leastAliveBut(job);
                    long now = s.clock().getAsLong();
                    if (least != null && least.rank(now) <= job.rank(now)) {
                        least.stop = true;
                        least.forMemory = true;
                    } else if (outranked(job, now)) {
                        // the one keeping memory is wanted more and waits for this one's turn: this one gives way
                        job.stop = true;
                        job.forMemory = true;
                        check(job);
                    }
                    waitOn(POLL_MS);
                }
            }
        }
    }

    /** Room for a region worked out beside this service's own ({@link RegionBake}), in the same book. */
    @Override
    public boolean reserve(long bytes, boolean first) {
        synchronized (lock) {
            if (reserved + bytes > s.heap().room() && !(first && alone(null))) {
                return false;
            }
            reserved += bytes;
            return true;
        }
    }

    @Override
    public void release(long bytes) {
        synchronized (lock) {
            reserved -= bytes;
            lock.notifyAll();
        }
    }

    private boolean alone(@Nullable Job job) {
        for (Job a : alive) {
            if (a != job && a.reserved > 0) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private Job leastAliveBut(@Nullable Job but) {
        long now = s.clock().getAsLong();
        Job least = null;
        for (Job a : alive) {
            if (a != but && (least == null || a.rank(now) < least.rank(now))) {
                least = a;
            }
        }
        return least;
    }

    private void waitOn(long ms) {
        try {
            lock.wait(ms);
        } catch (InterruptedException e) {
            // never interrupted on purpose, and the flag is not carried on: with it set, every wait would throw at
            // once without letting go of the lock, and the render thread waits for the lock to ask
        }
    }

    /**
     * A region read from the cache, with its layout keys worked out again from the files it was made from when it was
     * kept with keys of another version, and kept again so; null when there is none, or its keys cannot be worked out
     * (it is dropped, and the region generated again, which says why).
     */
    @Nullable
    private RegionGenerator.Bins rekeyed(@Nullable RegionGenerator.Bins bins, String key, RegionFiles in) {
        if (bins == null || bins.layout() != null) {
            return bins;
        }
        RegionGenerator.Bins keyed;
        try {
            keyed = bins.with(in.layout(bins.lod() != null));
        } catch (BadModelException | IllegalArgumentException e) {
            s.cache().drop(key);
            return null;
        }
        s.cache().put(key, keyed);
        rekeyed.incrementAndGet();
        return keyed;
    }

    // ---- results

    /**
     * Binds what was found to a region.
     *
     * @param onlyFor when given, only if the region still waits for that key (a job's result: the region may have
     *                been found to be other files meanwhile); otherwise whatever it waited for is let go
     * @return whether it was bound: not to a region let go meanwhile
     */
    private boolean publish(Entry en, long e, String key, Models models, @Nullable String onlyFor) {
        boolean replaced;
        synchronized (lock) {
            if (en.gone || onlyFor != null && !onlyFor.equals(en.pendingKey)) {
                return false;
            }
            detach(en);
            // textures made with the old texels, or found to have none, are out of date
            replaced = (en.models != null && !key.equals(en.key)) || en.failure != null;
            if (en.models == null || replaced) {
                en.foundAt = System.nanoTime();
            }
            hold(en, models);
            en.key = key;
            en.failure = null;
            en.failureKept = false;
            en.epoch = e;
        }
        if (replaced) {
            s.main().execute(() -> s.events().changed(en.region));
        }
        return true;
    }

    /** As {@link #publish}, for a reason the region has none. */
    private void bindFailure(Entry en, long e, @Nullable String key, String why, @Nullable String onlyFor) {
        bindFailure(en, e, key, why, onlyFor, key != null);
    }

    /** @param refused whether it is the gun's files that give no region, and not what befell the reading of them */
    private void bindFailure(Entry en, long e, @Nullable String key, String why, @Nullable String onlyFor,
                             boolean refused) {
        boolean hadModels;
        synchronized (lock) {
            if (en.gone || onlyFor != null && !onlyFor.equals(en.pendingKey)) {
                return;
            }
            detach(en);
            en.failure = new IOException(en.target.gun() + " " + en.target.cover().key() + ": " + why);
            en.failureKept = key != null;
            en.refused = refused;
            en.key = key;
            hadModels = en.models != null;
            hold(en, null);
            en.epoch = e;
        }
        if (hadModels) {
            s.main().execute(() -> s.events().changed(en.region));
        }
        s.events().failed(en.region, why);
    }

    /**
     * Where TaCZ binds a gun's textures, as its files name them ({@link GunInputs#textureName}), and their sizes: the
     * full-detail model's, and the far model's where the generator reads one.
     *
     * @param nearSize null for a texture whose header does not read: the generator gives such a gun no region, so there
     *                 is none to hold to it
     */
    record Textures(String near, @Nullable String far, @Nullable Size nearSize, @Nullable Size farSize) {
        record Size(int width, int height) {
            @Nullable
            private static Size of(@Nullable byte[] png) {
                try {
                    int[] size = png == null ? null : TextureAlpha.size(png);
                    return size == null ? null : new Size(size[0], size[1]);
                } catch (BadModelException e) {
                    return null;
                }
            }

            private boolean fits(SkinTexels t) {
                return t.width == width && t.height == height;
            }
        }

        static Textures of(String near, byte[] nearPng, @Nullable String far, @Nullable byte[] farPng) {
            return new Textures(near, far, Size.of(nearPng), Size.of(farPng));
        }
    }

    /**
     * A region's texels as the textures index them, from what the generator wrote; it may have been kept on disk since,
     * so it is held to what the generator gives for these textures.
     *
     * @throws IOException for texels that do not read, more of them than any region has, or ones of other textures
     */
    static Models models(RegionGenerator.Bins bins, GunSpec.Cover cover, Textures textures) throws IOException {
        SkinTexels main = read(bins.main());
        SkinTexels lod = bins.lod() == null ? null : read(bins.lod());
        SkinTexels mags = bins.mags() == null ? null : read(bins.mags());
        long texels = (long) main.count + (lod == null ? 0 : lod.count) + (mags == null ? 0 : mags.count);
        if (texels > RegionLimits.REGION_PIXELS) {
            throw new IOException(texels + " texels, more than a region has");
        }
        if (textures.nearSize() != null && !(textures.nearSize().fits(main)
                && (lod == null || textures.farSize() != null && textures.farSize().fits(lod)))) {
            throw new IOException("texels of a " + main.width + "x" + main.height + " texture"
                    + (lod == null ? "" : " and a " + lod.width + "x" + lod.height + " far one") + ", for "
                    + textures.nearSize() + " and " + textures.farSize());
        }
        SkinTexels painted = main;
        if (mags != null) {
            try {
                painted = main.with(mags);
                main = painted.standingAlone();
            } catch (IllegalArgumentException e) {
                throw new IOException("the longer magazines' texels do not fit: " + e.getMessage());
            }
        }
        return new Models(main, lod, painted, bins.layout(), textures.near(), lod == null ? null : textures.far());
    }

    private static SkinTexels read(byte[] bytes) throws IOException {
        return SkinTexels.read(new ByteArrayInputStream(bytes), bytes.length);
    }

    // ---- state

    /** A region asked for: what was found for it, in which epoch, and how much it is wanted. */
    private final class Entry {
        final String region;
        final RegionNames.Target target;
        final AtomicLongArray wanted = new AtomicLongArray(Priority.values().length);
        final AtomicBoolean queued = new AtomicBoolean();
        /** Set by {@link #hold} only. */
        volatile Models models;
        /** When they were found. */
        volatile long foundAt = -1;
        volatile IOException failure;
        /** The failure is the generator's refusal of the files under {@link #key}, kept on disk. */
        volatile boolean failureKept;
        /** The failure is of the gun's files, whether kept or found as they were read. */
        volatile boolean refused;
        volatile String key;
        /** The epoch what was found is bound to; -1 for none, {@link #FOR_THIS_GAME} for this game. */
        volatile long epoch = -1;
        /** The epoch it was last looked for in (taken to be read, or its files read and keyed); -1 for none. */
        volatile long lookedIn = -1;
        /** The epoch its files were last read and keyed in; -1 for none. */
        volatile long readIn = -1;
        /** The epoch {@link #tries} counts in: the reads put off are counted again in each. */
        volatile long triesIn = -1;
        /** The key being generated for it. */
        volatile String pendingKey;
        volatile long retryAt;
        volatile int tries;
        /**
         * Let go ({@link #forget}) and no longer in {@link #entries}: what a thread still finds for it is dropped, and
         * it is not queued again. Set under the lock, for good; one asked for again by its name is another.
         */
        volatile boolean gone;
        /** When it was last among what is painted on guns drawn, or being composed ({@link #makeRoom}, once room is short). */
        volatile long seenAt;

        Entry(String region, RegionNames.Target target) {
            this.region = region;
            this.target = target;
            forgetWishes();
        }

        /** When it was last asked for, for whatever reason. */
        long lastWanted() {
            return lastWanted(Priority.PREWARM);
        }

        /**
         * When it was last drawn, or asked for as being drawn or more: once its texture is composed it is not asked for
         * that way, unless the player's own hands or hotbar have it.
         */
        long lastDrawn() {
            return Math.max(seenAt, lastWanted(Priority.DRAWN));
        }

        private long lastWanted(Priority least) {
            long last = wanted.get(least.ordinal());
            for (int i = least.ordinal() + 1; i < wanted.length(); i++) {
                last = Math.max(last, wanted.get(i));
            }
            return last;
        }

        void forgetWishes() {
            seenAt = Long.MIN_VALUE / 2;
            for (int i = 0; i < Priority.values().length; i++) {
                wanted.set(i, Long.MIN_VALUE / 2);
            }
        }

        /**
         * The most it is wanted now: the highest wish still lasting. A gun wanted once for being drawn or more stays
         * a prediction for the rest of the game; one only ever wanted ahead stays that; -1 for none.
         */
        int rank(long now) {
            int ever = -1;
            for (int i = Priority.values().length - 1; i >= 0; i--) {
                Priority p = Priority.values()[i];
                long at = wanted.get(i);
                if (at <= Long.MIN_VALUE / 2) {
                    continue;
                }
                if (now - at <= p.lasts) {
                    return i;
                }
                ever = Math.max(ever, Math.min(i, Priority.PREDICT.ordinal()));
            }
            return ever;
        }
    }

    /** A region to generate: its key and the regions waiting for it. */
    private final class Job {
        final String key;
        final RegionNames.Target target;
        /** Where TaCZ binds the textures of the files the key is of. */
        final Textures textures;
        final Set<Entry> wanters = ConcurrentHashMap.newKeySet();
        volatile boolean stop;
        /** Given up to leave memory to another: not taken up while another region is generated. Under the lock. */
        boolean forMemory;
        long reserved;

        Job(String key, RegionNames.Target target, Textures textures) {
            this.key = key;
            this.target = target;
            this.textures = textures;
        }

        List<Entry> wantersNow() {
            return List.copyOf(wanters);
        }

        int rank(long now) {
            int best = -1;
            for (Entry en : wanters) {
                if (key.equals(en.pendingKey)) {
                    best = Math.max(best, en.rank(now));
                }
            }
            return best;
        }

        /** Whether each region it is for has nothing yet: it takes the place of none. */
        boolean adds() {
            for (Entry en : wanters) {
                if (en.models != null) {
                    return false;
                }
            }
            return true;
        }

        /** No region waits for it any more (looked for again and found to be other files). */
        boolean unwanted() {
            for (Entry en : wanters) {
                if (key.equals(en.pendingKey)) {
                    return false;
                }
            }
            return true;
        }
    }
}
