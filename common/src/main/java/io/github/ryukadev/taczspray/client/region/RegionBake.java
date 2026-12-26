package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionWork;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Works out every region of the guns a modpack has and writes them to the file it ships with ({@link BakedRegions}):
 * {@code /taczspray regions bake}, for the pack's author, and {@code check}, which tells whether the file still fits the
 * guns. On threads of its own, beside the {@link RegionService}, whose bookkeeping of memory it shares.
 *
 * <p>What is worked out is kept in a folder of its own ({@link Settings#work}) as it comes, so that a bake stopped, by
 * the author or because the guns' files changed, goes on from there the next time. Regions are taken from there and
 * from this machine's own cache, both worked out here; never from a file baked before, whose mistakes would be carried
 * on with it. The new file is written in that folder, read back whole as a player's game reads it, and only then takes
 * the old one's place: what a game that ends meanwhile leaves behind is not among the files a pack is made of.
 */
public final class RegionBake {
    public static final int MAX_THREADS = 8;
    /** Below this limit of the heap one region is worked out at a time: two large ones at once fill a heap of 2 GB. */
    static final long ROOMY_HEAP = 4L << 30;
    /** How often a waiting thread looks again. */
    private static final long POLL_MS = 20;
    /** A file the game's resources did not give is asked for this many times. */
    private static final int READS = 3;
    /** How many of a kind a chat line and the report's tables name. */
    private static final int NAMED = 10;
    /** What the display file of a gun the mod has rules for is called, after the gun. */
    private static final String DISPLAY = "_display";
    private static final String AGAIN = "What was worked out is kept: the same command goes on from there.";

    /** The memory regions are worked out in, shared with whoever else works some out ({@link RegionService}). */
    interface Room {
        /**
         * Takes that much of it; false when there is not as much.
         *
         * @param first the one that must go on: it takes what it needs, however little there is, once the game's own
         *              regions being worked out have none of it
         */
        boolean reserve(long bytes, boolean first);

        void release(long bytes);
    }

    /** What the game's resources have, asked on the bake's threads; throws {@link ResourceUnavailable}. */
    public interface Resources {
        /** The ids of every gun display file, of guns the mod has rules for too. */
        Collection<String> displays();

        /** The names of the packs that have the file at {@code <namespace>:<path>}, the one it is read from last. */
        List<String> packs(String file);
    }

    /**
     * @param regions   how the game's own regions are worked out; its cache is not used
     * @param room      the service working those out
     * @param own       this machine's own cache, whose regions are taken as they are
     * @param work      where a bake keeps what it has worked out
     * @param index     changes when TaCZ reads its guns afresh
     * @param known     the guns the mod has rules for, by their ids
     * @param changed   whether the override files say something else now than what is in use
     * @param overrides the folder of the override files
     * @param file      the file baked
     * @param report    where the bake's report goes
     * @param game      the game's folder: paths are told from there, not from the root of the author's disk
     * @param about     what a person is told of the file: the mod's and TaCZ's versions
     * @param said      tells the author a line, on any thread
     * @param logged    the same for the log alone
     */
    public record Settings(RegionService.Settings regions, RegionService room, RegionCache own, RegionCache work,
                           Resources resources, LongSupplier index, Predicate<String> known, BooleanSupplier changed,
                           Path overrides, Path file, Path report, Path game, String about, Consumer<String> said,
                           Consumer<String> logged) {
    }

    /**
     * What a bake or check is of.
     *
     * @param guns     every gun there is, each with its display file, as the world has them now
     * @param defaults only the guns the mod has rules for
     * @param threads  how many regions to work out at once; 0 for as many as fit this machine
     */
    public record Request(Map<String, String> guns, boolean defaults, int threads) {
    }

    /** What came of a bake. For its caller in tests; the game has the lines and the report. */
    record Outcome(@Nullable String stopped, int regions, int refusals, int reused, int made, int leftOut, int most,
                   @Nullable String content) {
    }

    /** One region to bake. */
    private static final class Item {
        final RegionNames.Target target;
        /** What it is of, in the file and to the author. */
        final String name;
        final String gun;
        /** Its files do not read: no region, and nothing kept of it, as its files have no key. */
        @Nullable
        volatile String unread;
        /** One the mod has rules for that does not read because it is not there: older versions of TaCZ have fewer. */
        volatile boolean absent;
        /** Not in the file for want of memory, or for a fault that is not the gun's. */
        @Nullable
        volatile String leftOut;
        @Nullable
        volatile Piece piece;

        Item(String region, RegionNames.Target target, Map<String, String> guns) {
            this.target = target;
            boolean other = target.display() != null;
            this.name = other ? target.display() + " " + target.cover().key() : region;
            this.gun = !other ? GunInputs.NAMESPACE + ":" + target.gun()
                    : target.display().equals(guns.get(target.gun())) ? target.gun()
                    : target.display() + " (a display no gun has as its own)";
        }
    }

    /** One entry of the file: of the first item that came to its key. */
    private static final class Piece {
        final String key;
        final Item by;
        final RegionService.Textures textures;
        volatile boolean made;
        volatile boolean reused;
        volatile long nanos;
        /** Why there is no region, once {@link #made} and it is a refusal. */
        @Nullable
        volatile String refusal;

        Piece(String key, Item by, RegionService.Textures textures) {
            this.key = key;
            this.by = by;
            this.textures = textures;
        }

        String name() {
            return by.name;
        }

        /** Its texture's, for the report; 0 where it has no region, which takes no room in the file. */
        long pixels() {
            return refusal != null || textures.nearSize() == null ? 0 : (long) textures.nearSize().width() * textures.nearSize().height();
        }
    }

    private final Settings s;
    private final int processors;
    private final long heap;
    private final Consumer<Thread> starts;
    private final AtomicReference<Run> running = new AtomicReference<>();

    public RegionBake(Settings settings) {
        this(settings, Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory());
    }

    RegionBake(Settings settings, int processors, long heap) {
        this(settings, processors, heap, Thread::start);
    }

    /** @param starts starts a thread, or throws what {@link Thread#start} does */
    RegionBake(Settings settings, int processors, long heap, Consumer<Thread> starts) {
        this.s = settings;
        this.processors = processors;
        this.heap = heap;
        this.starts = starts;
    }

    /** Whether a bake or a check is under way. */
    public boolean running() {
        return running.get() != null;
    }

    /** Starts a bake on a thread of its own. */
    public void bake(Request request) {
        start(request, Run::bake);
    }

    /** Starts looking, on a thread of its own, for what the file has of each region. */
    public void check(Request request) {
        start(request, Run::check);
    }

    /** Has what is under way stop soon; it says so itself. */
    public void stop() {
        Run run = running.get();
        if (run == null) {
            s.said().accept("No bake is running.");
        } else {
            run.stop("it was told to stop");
        }
    }

    private void start(Request request, Consumer<Run> what) {
        Run run = new Run(request);
        if (!running.compareAndSet(null, run)) {
            s.said().accept("A bake or check is running already; /taczspray regions stop ends it.");
            return;
        }
        try {
            starts.accept(thread("taczspray-bake", () -> {
                try {
                    what.accept(run);
                } catch (Throwable t) {
                    s.said().accept("Failed: " + t);
                } finally {
                    running.set(null);
                }
            }));
        } catch (Throwable t) {
            // a process out of threads or of memory for one: nothing runs that would say so, or end
            running.set(null);
            s.said().accept("Failed: no thread could be started for it: " + t);
        }
    }

    /** As {@link #bake}, on this thread. */
    Outcome bakeNow(Request request) {
        return new Run(request).bake();
    }

    /** As {@link #check}, on this thread. */
    void checkNow(Request request) {
        new Run(request).check();
    }

    private static Thread thread(String name, Runnable body) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    }

    /** How many regions to work out at once: never more than one in a heap that has no room for two. */
    static int threads(int asked, int processors, long heap) {
        if (heap < ROOMY_HEAP) {
            return 1;
        }
        return asked > 0 ? Math.min(asked, MAX_THREADS) : Math.max(1, Math.min(4, processors - 2));
    }

    /**
     * The regions to bake, by name: of the guns the mod has rules for, then of the others' display files. A display
     * that is no gun's own is one a gun may hold instead ({@code GunDisplayId}); its region is the same whichever does.
     */
    static List<String> regions(RegionNames names, Predicate<String> known, Request request,
                                Collection<String> displays) {
        List<String> out = new ArrayList<>(new TreeSet<>(names.names()));
        if (request.defaults()) {
            return out;
        }
        TreeMap<String, String> guns = new TreeMap<>(request.guns());
        guns.keySet().removeIf(known);
        guns.forEach((gun, display) -> covers(out, names, gun, display));
        TreeSet<String> left = new TreeSet<>(displays);
        left.removeAll(guns.values());
        left.removeIf(d -> d.endsWith(DISPLAY) && known.test(d.substring(0, d.length() - DISPLAY.length())));
        left.forEach(display -> covers(out, names, display, display));
        return out;
    }

    private static void covers(List<String> out, RegionNames names, String gun, String display) {
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            String region = RegionNames.other(gun, display, cover);
            if (names.target(region) != null) {
                out.add(region);
            }
        }
    }

    /** What {@link Run#check} finds of a region in the file. */
    private enum Found { GOOD, OLD, BAD, NONE }

    /** One bake or check. */
    private final class Run {
        private final Request request;
        private final int threads;
        private final Object lock = new Object();
        /** Why it is over before its end; the first reason given stands. */
        private final AtomicReference<String> stopped = new AtomicReference<>();
        private final Map<String, Piece> pieces = new ConcurrentHashMap<>();
        /** The files read of the resources, by {@code <namespace>:<path>}. */
        private final Set<String> read = ConcurrentHashMap.newKeySet();
        /** Those asked for that are in no pack. */
        private final Set<String> missing = ConcurrentHashMap.newKeySet();
        /** The regions being worked out, the one begun first first. Guarded by {@link #lock}. */
        private final TreeMap<Integer, Work> alive = new TreeMap<>();
        private int begun;
        private int most;
        /** Memory ran out: only one thread goes on. */
        private volatile boolean single;
        private final Set<Item> again = ConcurrentHashMap.newKeySet();
        private final AtomicInteger done = new AtomicInteger();
        private final RegionService.Settings regions;
        private long epoch;
        private long index;

        Run(Request request) {
            this.request = request;
            this.threads = threads(request.threads(), processors, heap);
            RegionService.Settings r = s.regions();
            // asked for by hand: the player's setting not to work regions out is not about it
            this.regions = new RegionService.Settings(recorded(r.files()), r.epoch(), r.cache(), r.spec(), r.release(),
                    r.names(), r.generator(), r.overrides(), r.othersBytes(), r.heap(), r.main(), r.events(), r.clock(),
                    () -> true);
        }

        void stop(String why) {
            stopped.compareAndSet(null, why);
            synchronized (lock) {
                lock.notifyAll();
            }
        }

        /** What is being worked on is still what the game has: otherwise stops. */
        private boolean sound() {
            if (regions.epoch().closed()) {
                stop("the game is closing");
            } else if (!regions.epoch().sound(epoch)) {
                stop("the game's resources were loaded again meanwhile");
            } else if (s.index().getAsLong() != index) {
                stop("the guns were loaded again meanwhile");
            }
            return stopped.get() == null;
        }

        /** What a bake and a check begin with: false when it is not to be done now. */
        private boolean begin() {
            index = s.index().getAsLong();
            epoch = regions.epoch().settled(() -> stopped.get() == null);
            return sound() && overridesInUse();
        }

        /** The regions the game works out now follow the override files as they are now, as a player's would. */
        private boolean overridesInUse() {
            if (s.changed().getAsBoolean()) {
                stop("the override files in " + shown(s.overrides()) + " have changed since the resources were"
                        + " loaded; F3+T loads them");
                return false;
            }
            return true;
        }

        private List<Item> items() {
            List<Item> out = new ArrayList<>();
            for (String region : regions(regions.names(), s.known(), request, request.defaults() ? List.of()
                    : s.resources().displays())) {
                out.add(new Item(region, regions.names().target(region), request.guns()));
            }
            return out;
        }

        // ---- check

        void check() {
            BakedRegions file = new BakedRegions(s.file(), BakedRegions.versions(regions.release()), s.said());
            Map<String, BakedRegions.Slot> slots = file.slots();
            if (slots.isEmpty() && file.state().unused() == null) {
                s.said().accept(file.state().about() == null ? "There is no " + s.file().getFileName() + "."
                        : s.file().getFileName() + " has no entries.");
                return;
            }
            if (file.state().unused() != null) {
                return;   // said why
            }
            List<String> old = new ArrayList<>();
            List<String> none = new ArrayList<>();
            List<String> bad = new ArrayList<>();
            int has = 0;
            int unread = 0;
            try {
                Set<String> names = new HashSet<>();
                slots.values().forEach(slot -> names.add(slot.name()));
                for (Item item : begin() ? items() : List.<Item>of()) {
                    RegionFiles in = files(item);
                    if (stopped.get() != null) {
                        break;
                    }
                    if (in == null) {
                        unread += item.absent ? 0 : 1;
                        continue;
                    }
                    switch (state(file, slots.get(in.key()), in, item)) {
                        case GOOD -> has++;
                        case OLD -> old.add(item.name);
                        case BAD -> bad.add(item.name);
                        case NONE -> (names.contains(item.name) ? old : none).add(item.name);
                    }
                    if (file.state().unused() != null) {
                        return;   // changed meanwhile: said so
                    }
                }
            } catch (ResourceUnavailable e) {
                stop("the game's resources did not give " + e.getMessage());
            }
            if (stopped.get() != null) {
                s.said().accept("Check stopped: " + stopped.get() + ".");
                return;
            }
            s.said().accept(s.file().getFileName() + ": " + has + " regions are up to date, " + old.size()
                    + " are out of date, " + none.size() + " are not in it"
                    + (bad.isEmpty() ? "" : ", " + bad.size() + " in it are damaged")
                    + (unread == 0 ? "" : ", " + unread + " have files that do not read") + ".");
            names("Out of date (the gun's files, its override or this mod changed)", old);
            names("Not in it", none);
            names("Damaged", bad);
            if (!old.isEmpty() || !none.isEmpty() || !bad.isEmpty()) {
                s.said().accept("/taczspray regions bake writes the file again.");
            }
        }

        /** What an entry of the file is worth to a player's game that asks for it. */
        private Found state(BakedRegions file, @Nullable BakedRegions.Slot slot, RegionFiles in, Item item) {
            String key = in.key();
            if (slot == null) {
                return Found.NONE;
            }
            if (slot.refusal()) {
                // one that is no longer taken was made under other limits
                return file.refuses(key) ? Found.GOOD : Found.OLD;
            }
            RegionGenerator.Bins bins = file.get(key);
            if (bins == null) {
                return Found.BAD;
            }
            if (bins.layout() == null) {
                return Found.OLD;   // its layout keys are another version's: used, and worked out anew in every game
            }
            try {
                RegionService.models(bins, item.target.cover(), in.textures());
            } catch (IOException | RuntimeException e) {
                return Found.BAD;
            }
            return Found.GOOD;
        }

        private void names(String what, List<String> names) {
            if (names.isEmpty()) {
                return;
            }
            boolean all = names.size() <= NAMED;
            s.said().accept(what + ": " + String.join(", ", names.subList(0, Math.min(NAMED, names.size())))
                    + (all ? "" : " and " + (names.size() - NAMED) + " more, all in the log"));
            if (!all) {
                names.forEach(n -> s.logged().accept(what + ": " + n));
            }
        }

        // ---- bake

        Outcome bake() {
            long start = System.nanoTime();
            List<Item> items = List.of();
            try {
                if (begin()) {
                    items = items();
                    if (!s.work().usable()) {
                        stop("the folder of what is worked out cannot be written to");
                    } else {
                        s.work().sweep();
                        s.said().accept("Baking the regions of " + guns(items).size() + " guns on " + threads
                                + (threads == 1 ? " thread" : " threads") + (request.threads() > threads
                                ? " (" + request.threads() + " asked for)" : "") + ". /taczspray regions stop ends it.");
                        workOut(items);
                    }
                }
                if (stopped.get() == null && sound() && overridesInUse()) {
                    return write(items, start);
                }
            } catch (ResourceUnavailable e) {
                stop("the game's resources did not give " + e.getMessage());
            } catch (IOException e) {
                stop(s.file().getFileName() + " could not be written: " + e.getMessage());
            }
            s.said().accept("Bake stopped, no file written: " + stopped.get() + ". " + AGAIN);
            return outcome(stopped.get(), items, 0, 0, null);
        }

        private void workOut(List<Item> items) {
            AtomicInteger next = new AtomicInteger();
            List<Thread> workers = new ArrayList<>();
            for (int i = 1; i < Math.min(threads, items.size()); i++) {
                Thread worker = thread("taczspray-bake-" + i, () -> work(items, next, false));
                try {
                    starts.accept(worker);
                } catch (OutOfMemoryError e) {
                    s.logged().accept("Baking on " + i + " of " + threads + " threads: no more could be started");
                    break;
                }
                workers.add(worker);
            }
            // this thread is one of them, so that there is one however few could be started
            try {
                work(items, next, true);
            } finally {
                workers.forEach(Run::join);
            }
            // what gave way for want of memory, or ran out of it, once more with nothing beside it
            List<Item> left = new ArrayList<>(again);
            left.sort(Comparator.comparingInt(items::indexOf));
            for (Item item : left) {
                if (stopped.get() != null) {
                    return;
                }
                guarded(item, true);
            }
        }

        /** Works out what is left of the items, one after another. */
        private void work(List<Item> items, AtomicInteger next, boolean first) {
            int at;
            while ((first || !single) && stopped.get() == null && (at = next.getAndIncrement()) < items.size()) {
                guarded(items.get(at), false);
                progress(items.size());
            }
        }

        private void progress(int of) {
            int now = done.incrementAndGet();
            int tenth = now * 10 / of;
            if (tenth > (now - 1) * 10 / of && tenth < 10) {
                s.said().accept("Baking: " + tenth * 10 + "%");
            }
        }

        private static void join(Thread t) {
            while (t.isAlive()) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    // never on purpose; the threads are not left behind
                }
            }
        }

        /** Works out one item, and never throws: whatever goes wrong with it is its own. */
        private void guarded(Item item, boolean last) {
            try {
                one(item, last);
            } catch (RegionCheckpoint.Stopped e) {
                if (stopped.get() == null) {
                    again.add(item);
                }
            } catch (OutOfMemoryError e) {
                single = true;
                if (last) {
                    item.leftOut = "not enough memory";
                } else {
                    again.add(item);
                }
            } catch (ResourceUnavailable e) {
                item.leftOut = "the game's resources did not give " + e.getMessage();
            } catch (Throwable e) {
                item.leftOut = "could not be worked out: " + e;
            }
        }

        /** An item's files, read whole in one epoch; null when they do not read, or it is all over. */
        @Nullable
        private RegionFiles files(Item item) {
            for (int turn = 1; ; turn++) {
                if (!sound()) {
                    return null;
                }
                try {
                    RegionFiles in = RegionFiles.read(item.target, regions);
                    return sound() ? in : null;
                } catch (BadModelException e) {
                    if (sound()) {
                        item.unread = e.getMessage();
                        item.absent = item.target.display() == null && (!request.guns().containsKey(item.gun)
                                || missing.contains(GunInputs.NAMESPACE + ":" + GunInputs.displayPath(item.target.gun())));
                    }
                    return null;
                } catch (ResourceUnavailable e) {
                    if (!sound()) {
                        return null;
                    }
                    if (turn == READS) {
                        throw e;
                    }
                    LockSupport.parkNanos(100_000_000L);
                }
            }
        }

        private void one(Item item, boolean last) {
            RegionFiles in = files(item);
            if (in == null) {
                return;
            }
            String key = in.key();
            Piece mine = item.piece;
            if (mine == null || !mine.key.equals(key)) {
                mine = new Piece(key, item, in.textures());
                Piece first = pieces.putIfAbsent(key, mine);
                if (first != null) {
                    item.piece = first;   // of the same files and rules: worked out once
                    return;
                }
                item.piece = mine;
            }
            if (!kept(mine, in, s.work(), false) && !kept(mine, in, s.own(), true)) {
                make(mine, in, last);
            }
        }

        /**
         * Takes a region or refusal worked out before.
         *
         * @param copy whether to keep it with this bake's too
         */
        private boolean kept(Piece piece, RegionFiles in, RegionCache from, boolean copy) {
            RegionGenerator.Bins bins = from.get(piece.key);
            if (bins != null) {
                try {
                    boolean keyed = bins.layout() != null;
                    if (!keyed) {
                        bins = bins.with(in.layout(bins.lod() != null));
                    }
                    RegionService.models(bins, piece.by.target.cover(), piece.textures);
                    if (copy || !keyed) {
                        keep(s.work().put(piece.key, bins));
                    }
                    piece.reused = true;
                    piece.made = true;
                    return true;
                } catch (IOException | BadModelException | IllegalArgumentException e) {
                    from.drop(piece.key);
                }
            }
            String refusal = from.failed(piece.key);
            if (refusal == null) {
                return false;
            }
            if (copy) {
                keep(s.work().fail(piece.key, refusal));
            }
            piece.refusal = refusal;
            piece.reused = true;
            piece.made = true;
            return true;
        }

        private void keep(boolean kept) {
            if (!kept) {
                stop("the folder of what is worked out cannot be written to");
                throw new RegionCheckpoint.Stopped();
            }
        }

        private void make(Piece piece, RegionFiles in, boolean last) {
            Work work = new Work(last);
            synchronized (lock) {
                work.order = begun++;
                alive.put(work.order, work);
                most = Math.max(most, alive.size());
            }
            long start = System.nanoTime();
            try {
                RegionGenerator.Bins bins = in.generate(new RegionWork(work),
                        said -> s.logged().accept(piece.name() + ": " + said));
                // what the generator wrote does not read: its fault, and not to be shipped
                RegionService.models(bins, piece.by.target.cover(), piece.textures);
                keep(s.work().put(piece.key, bins));
            } catch (BadModelException e) {
                keep(s.work().fail(piece.key, e.getMessage()));
                // as it reads back, cut where it is long
                piece.refusal = s.work().failed(piece.key);
            } catch (IOException e) {
                throw new IllegalStateException("texels that do not read: " + e.getMessage());
            } finally {
                synchronized (lock) {
                    alive.remove(work.order);
                    lock.notifyAll();
                }
                s.room().release(work.reserved);
            }
            piece.nanos = System.nanoTime() - start;
            piece.made = true;
        }

        /** Where a region being worked out waits for room, gives way or stops. */
        private final class Work implements RegionCheckpoint {
            private final boolean last;
            private int order;
            private long reserved;
            private int calls;

            Work(boolean last) {
                this.last = last;
            }

            @Override
            public void reached() {
                if (!sound()) {
                    throw new Stopped();
                }
                if (++calls % 16 == 0 && !last && regions.heap().pressed()) {
                    synchronized (lock) {
                        // near full even after collecting: the one begun last gives way, never the only one
                        if (alive.size() > 1 && alive.lastKey() == order) {
                            throw new Stopped();
                        }
                    }
                }
            }

            @Override
            public void marking(long pixels) {
                long need = pixels * RegionService.BYTES_PER_PIXEL;
                synchronized (lock) {
                    // the one begun first need not wait for the others, so that one always goes on
                    while (!s.room().reserve(need, alive.firstKey() == order)) {
                        try {
                            lock.wait(POLL_MS);
                        } catch (InterruptedException e) {
                            // never on purpose
                        }
                        if (!sound()) {
                            throw new Stopped();
                        }
                    }
                }
                reserved += need;
            }
        }

        // ---- the file

        private Outcome write(List<Item> items, long start) throws IOException {
            TreeMap<String, Piece> made = new TreeMap<>();
            for (Item item : items) {
                Piece piece = item.piece;
                if (piece != null && piece.made) {
                    made.put(piece.key, piece);
                } else if (item.unread == null && item.leftOut == null) {
                    // shares the files of one left out, or gave way to the last
                    item.leftOut = piece == null || piece.by.leftOut == null ? "not enough memory" : piece.by.leftOut;
                }
            }
            if (made.isEmpty()) {
                s.said().accept("No region could be worked out; no file is written.");
                report(items, made, start, 0, null);
                return outcome("no region", items, 0, 0, null);
            }
            List<BakedWriter.Entry> entries = new ArrayList<>();
            for (Piece p : made.values()) {
                entries.add(new BakedWriter.Entry(p.key, p.refusal != null, s.work().raw(p.key, p.refusal != null).length,
                        p.name()));
            }
            String versions = BakedRegions.versions(regions.release());
            Path temp = s.work().temp(s.file().getFileName().toString());
            long bytes;
            String content;
            try {
                Files.createDirectories(s.file().toAbsolutePath().getParent());
                bytes = BakedWriter.write(temp, versions, s.about(), entries,
                        key -> s.work().raw(key, made.get(key).refusal != null));
                content = readBack(temp, versions, made);
                try {
                    RegionCache.move(temp, s.file());
                } catch (FileSystemException e) {
                    // another program holds the old one open for a moment (a virus scanner, the indexer)
                    LockSupport.parkNanos(50_000_000L);
                    RegionCache.move(temp, s.file());
                }
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(temp);
                throw e;
            }
            if (!request.defaults()) {
                // of files no gun has any more; a bake of only some guns says nothing of the others
                s.work().keepOnly(made.keySet());
            }
            report(items, made, start, bytes, content);
            long leftOut = items.stream().filter(i -> i.leftOut != null).count();
            s.said().accept((leftOut == 0 ? "" : "NOT COMPLETE: " + leftOut + " regions are left out. ")
                    + s.file().getFileName() + ": " + made.size() + " entries, " + megabytes(bytes) + ", in "
                    + (System.nanoTime() - start) / 1_000_000_000L + " s. This game uses it after a restart. Report: "
                    + shown(s.report()));
            return outcome(null, items, (int) made.values().stream().filter(p -> p.refusal == null).count(),
                    (int) made.values().stream().filter(p -> p.refusal != null).count(), content);
        }

        /**
         * Reads the new file as a player's game does, every entry of it.
         *
         * @return the SHA-256 of what the entries hold, which is the same on every machine: how small zlib makes them
         *         may not be
         * @throws IOException when anything of it does not read
         */
        private String readBack(Path file, String versions, Map<String, Piece> made) throws IOException {
            BakedRegions back = new BakedRegions(file, versions, s.logged());
            if (!back.slots().keySet().equals(made.keySet())) {
                throw new IOException("it does not read back: " + back.state().unused());
            }
            MessageDigest digest = RegionCache.sha256();
            for (Piece p : made.values()) {
                digest.update(HexFormat.of().parseHex(p.key));
                String refusal = back.failed(p.key);
                RegionGenerator.Bins bins = back.get(p.key);
                if (p.refusal != null ? !p.refusal.equals(refusal) : bins == null || bins.layout() == null) {
                    throw new IOException(p.name() + " does not read back");
                }
                if (p.refusal != null) {
                    update(digest, refusal.getBytes(StandardCharsets.UTF_8));
                    continue;
                }
                RegionService.models(bins, p.by.target.cover(), p.textures);
                update(digest, bins.main());
                update(digest, bins.lod());
                update(digest, bins.mags());
                update(digest, (bins.layout().near() + " " + bins.layout().far()).getBytes(StandardCharsets.US_ASCII));
            }
            return HexFormat.of().formatHex(digest.digest());
        }

        private static void update(MessageDigest digest, @Nullable byte[] part) {
            digest.update(ByteBuffer.allocate(4).putInt(part == null ? -1 : part.length).array());
            if (part != null) {
                digest.update(part);
            }
        }

        private Outcome outcome(@Nullable String why, List<Item> items, int written, int refusals,
                                @Nullable String content) {
            return new Outcome(why, written, refusals, count(true), count(false),
                    (int) items.stream().filter(i -> i.leftOut != null).count(), most, content);
        }

        private int count(boolean reused) {
            return (int) pieces.values().stream().filter(p -> p.made && p.reused == reused).count();
        }

        // ---- the report

        private void report(List<Item> items, Map<String, Piece> made, long start, long bytes,
                            @Nullable String content) {
            List<String> out = new ArrayList<>();
            List<Item> left = items.stream().filter(i -> i.leftOut != null).toList();
            String file = s.file().getFileName().toString();
            if (content == null) {
                out.add("NO FILE WRITTEN: no region could be worked out.");
            } else if (left.isEmpty()) {
                out.add("COMPLETE: " + file + " has every region of the guns below.");
            } else {
                out.add("NOT COMPLETE: " + left.size() + " regions are not in " + file
                        + "; a player's game works them out for itself.");
            }
            left.forEach(i -> out.add("  " + i.name + ": " + i.leftOut));
            out.add("");
            if (content != null) {
                out.add(file + ": " + bytes + " bytes, " + made.size() + " entries");
                out.add("  what it holds (SHA-256, the same for the same guns on any computer): " + content);
                out.add("  " + s.about() + "; " + BakedRegions.versions(regions.release()));
            }
            out.add(count(true) + " regions were worked out before and used again, " + count(false)
                    + " were worked out now, in " + (System.nanoTime() - start) / 1_000_000_000L + " s; " + threads
                    + " at once" + (request.threads() > 0 ? " (" + request.threads() + " asked for)" : "")
                    + ", " + most + " at most in fact");
            out.add(request.defaults() ? "It does not include guns of other gun packs (default_guns)."
                    : items.stream().allMatch(i -> i.gun.startsWith(GunInputs.NAMESPACE + ":"))
                    ? "This game has no guns of other gun packs." : "It includes the guns of other gun packs.");

            Map<String, List<Item>> guns = guns(items);
            int absent = guns.size();
            guns.values().removeIf(of -> of.stream().allMatch(i -> i.absent));
            absent -= guns.size();
            Map<String, Set<String>> not = new TreeMap<>();
            guns.forEach((gun, of) -> {
                if (of.stream().allMatch(i -> why(i) != null)) {
                    not.computeIfAbsent(why(of.get(0)), w -> new TreeSet<>()).add(gun);
                }
            });
            int unsupported = not.values().stream().mapToInt(Set::size).sum();
            out.add("");
            out.add(guns.values().stream().filter(of -> of.stream().anyMatch(i -> i.piece != null && i.piece.made
                    && i.piece.refusal == null)).count() + " guns can be painted, " + unsupported + " cannot"
                    + (unsupported == 0 ? "" : ":"));
            not.forEach((why, of) -> out.add("  " + why + ": " + String.join(", ", of)));
            if (absent > 0) {
                out.add("not in this TaCZ version: " + absent + (absent == 1 ? " gun" : " guns"));
            }

            out.add("");
            out.add("To ship together:");
            out.add("  " + shown(s.file()));
            for (Path p : overrideFiles()) {
                out.add("  " + shown(p));
            }
            Set<String> packs = new TreeSet<>();
            read.forEach(f -> packs.add(f.substring(0, f.indexOf(':'))));
            out.add("The file is worked out from the models and textures of these gun packs, and sharing it is subject to"
                    + " their licenses: " + String.join(", ", packs));
            Map<String, Integer> over = over();
            if (!over.isEmpty()) {
                out.add("");
                out.add("Packs in use that replace files of these guns. Without the same pack a gun's files are"
                        + " others, and its region is worked out on the player's computer. The file is worked out from"
                        + " these packs too, and their licenses apply as well:");
                over.forEach((pack, files) -> out.add("  " + pack + ": " + files + (files == 1 ? " file" : " files")));
            }

            table(out, "The largest textures:", made, Piece::pixels, p -> p.textures.nearSize().width() + "x"
                    + p.textures.nearSize().height());
            table(out, "The longest to work out:", made, p -> p.nanos, p -> p.nanos / 1_000_000 + " ms");
            try {
                Files.createDirectories(s.report().toAbsolutePath().getParent());
                Files.write(s.report(), out, StandardCharsets.UTF_8);
            } catch (IOException e) {
                s.said().accept("The report could not be written: " + e);
            }
        }

        /** Why an item has no region for its files' sake; null for one that has, or that was left out. */
        @Nullable
        private static String why(Item item) {
            Piece p = item.piece;
            return item.unread != null ? item.unread : p != null && p.made ? p.refusal : null;
        }

        private static Map<String, List<Item>> guns(List<Item> items) {
            Map<String, List<Item>> out = new TreeMap<>();
            items.forEach(i -> out.computeIfAbsent(i.gun, g -> new ArrayList<>()).add(i));
            return out;
        }

        private void table(List<String> out, String title, Map<String, Piece> made,
                           java.util.function.ToLongFunction<Piece> by,
                           java.util.function.Function<Piece, String> shown) {
            List<Piece> all = new ArrayList<>(made.values());
            all.removeIf(p -> by.applyAsLong(p) == 0);
            all.sort(Comparator.comparingLong(by).reversed().thenComparing(Piece::name));
            if (all.isEmpty()) {
                return;
            }
            out.add("");
            out.add(title);
            all.stream().limit(NAMED).forEach(p -> out.add("  " + p.name() + ": " + shown.apply(p)));
        }

        private List<Path> overrideFiles() {
            try (var files = Files.list(s.overrides())) {
                return files.filter(f -> f.toString().endsWith(".json")).sorted().toList();
            } catch (IOException e) {
                return List.of();   // none is the usual thing
            }
        }

        /** How many of the guns' files each pack replaces that another pack has too. */
        private Map<String, Integer> over() {
            Map<String, Integer> out = new TreeMap<>();
            for (String file : new TreeSet<>(read)) {
                try {
                    List<String> packs = s.resources().packs(file);
                    if (packs.size() > 1) {
                        out.merge(packs.get(packs.size() - 1), 1, Integer::sum);
                    }
                } catch (ResourceUnavailable e) {
                    return out;   // reloaded meanwhile: only the report is the poorer
                }
            }
            return out;
        }

        /** The files as they are, noting which there are and which are not. */
        private GunInputs.Files recorded(GunInputs.Files files) {
            return new GunInputs.Files() {
                @Override
                public byte[] pack(String path, int maxBytes) {
                    return note(GunInputs.NAMESPACE, path, files.pack(path, maxBytes));
                }

                @Override
                public byte[] pack(String namespace, String path, int maxBytes) {
                    return note(namespace, path, files.pack(namespace, path, maxBytes));
                }

                @Override
                public byte[] internalAnimation(String name, int maxBytes) {
                    return files.internalAnimation(name, maxBytes);
                }

                private byte[] note(String namespace, String path, @Nullable byte[] bytes) {
                    (bytes != null ? read : missing).add(namespace + ":" + path);
                    return bytes;
                }
            };
        }
    }

    private static String megabytes(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }

    private String shown(Path p) {
        try {
            return s.game().toAbsolutePath().normalize().relativize(p.toAbsolutePath().normalize()).toString()
                    .replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return p.getFileName().toString();   // on another drive
        }
    }
}
