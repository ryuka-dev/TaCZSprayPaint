package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.client.RegionSource;
import io.github.ryukadev.taczspray.client.region.AheadGate.Facts;
import io.github.ryukadev.taczspray.client.region.AheadGate.Prewarm;
import io.github.ryukadev.taczspray.client.region.AheadGate.Screen;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Gun;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Wishes;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.PackGuns;
import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionWork;
import io.github.ryukadev.taczspray.region.SmallRegions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Regions worked out before anything asks for them: when it goes on and stands still, that it takes nothing from those
 * asked for, and what is left of it. The generator is a stand-in that goes on for as long as a test says; "it stands
 * still" is read off the service, and "it still does" is after it looked again a few times ({@link #afterLooks}).
 */
class AheadServiceTest {
    /** The mod's own guns there are here, each with one region. */
    private static final List<String> OWN = List.of("ak47", "m4a1", "m16a1", "ai_awp");
    private static final Facts TITLE = new Facts(Prewarm.ALL_GUNS, Screen.TITLE, false, false, false, false, false,
            false, false, false);
    private static final Facts IN_WORLD = new Facts(Prewarm.ALL_GUNS, Screen.OTHER, true, true, true, true, false,
            true, false, false);
    private static final Facts LOADING = new Facts(Prewarm.ALL_GUNS, Screen.LOADING, false, false, true, false, false,
            false, false, false);
    /** In a world on a computer with two processors. */
    private static final Facts FEW = new Facts(Prewarm.ALL_GUNS, Screen.OTHER, true, true, true, true, false, true,
            false, true);

    @TempDir
    Path dir;
    private final List<RegionService> services = new ArrayList<>();
    private final ResourceEpoch epoch = new ResourceEpoch();
    private final PackGuns.Pack pack = new PackGuns.Pack();
    private final Heap heap = new Heap();
    private final Gen gen = new Gen();
    private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
    /** How often the thread that works ahead asked the time, which it does each time it looks whether it may go on. */
    private final AtomicInteger looks = new AtomicInteger();
    /** How far the gate's clock is off. */
    private final AtomicLong skipped = new AtomicLong();
    /** The tests tick it when something changes, and never else. */
    private final AheadGate gate = new AheadGate(() -> System.nanoTime() + skipped.get(), Long.MAX_VALUE);

    // what the services are made with
    private volatile boolean generates = true;
    private int threads = 1;
    private long onDisk = 1 << 30;
    private long parked = 1 << 20;
    private long othersMost = Long.MAX_VALUE / 2;
    private Path last;
    private Supplier<RegionStore> loop;
    private RegionStore store;

    private static final class Heap extends HeapWatch {
        volatile long room = 1L << 40;
        volatile boolean pressed;

        @Override
        public long room() {
            return room;
        }

        @Override
        public boolean pressed() {
            return pressed;
        }
    }

    /** The stand-in: a gun takes a few steps, with a checkpoint after each, or goes on until it is let go. */
    private static final class Gen implements RegionService.Generator {
        static final int STEPS = 5;
        /** Guns that go on and on. */
        final Set<String> endless = ConcurrentHashMap.newKeySet();
        /** The pixels a gun marks to begin with. */
        final Map<String, Long> pixels = new ConcurrentHashMap<>();
        /** What working a gun out ends in, instead of a region. */
        final Map<String, Supplier<Throwable>> fault = new ConcurrentHashMap<>();
        /** Regions as large as said, that are no region to read. */
        final Map<String, Integer> large = new ConcurrentHashMap<>();
        final List<String> begun = Collections.synchronizedList(new ArrayList<>());
        final List<String> done = Collections.synchronizedList(new ArrayList<>());
        final Map<String, AtomicInteger> steps = new ConcurrentHashMap<>();
        /** How many were between two checkpoints at once, now and at most. */
        final AtomicInteger inside = new AtomicInteger();
        final AtomicInteger most = new AtomicInteger();

        @Override
        public RegionGenerator.Bins generate(GunInputs in, GunSpec.Cover cover, RegionWork work) {
            String gun = in.gun();
            begun.add(gun);
            if (pixels.containsKey(gun)) {
                work.marking(pixels.get(gun));
            }
            for (int i = 0; i < STEPS || endless.contains(gun); i++) {
                most.accumulateAndGet(inside.incrementAndGet(), Math::max);
                sleep(1);
                inside.decrementAndGet();
                work.add(RegionWork.Kind.SOLVE, 20_000);
                steps(gun).incrementAndGet();
            }
            if (fault.containsKey(gun)) {
                Throwable t = fault.get(gun).get();
                if (t instanceof Error e) {
                    throw e;
                }
                throw (RuntimeException) t;
            }
            done.add(gun);
            return large.containsKey(gun) ? new RegionGenerator.Bins(SmallRegions.noise(large.get(gun)), null, null,
                    new LayoutKey.Keys("e".repeat(64), null))
                    : SmallRegions.of(gun, false);
        }

        AtomicInteger steps(String gun) {
            return steps.computeIfAbsent(gun, g -> new AtomicInteger());
        }

        int begun(String gun) {
            return Collections.frequency(List.copyOf(begun), gun);
        }
    }

    AheadServiceTest() {
        int size = 0;
        for (String gun : OWN) {
            // each one's model a little larger than the last's
            pack.put("tacz:display/guns/" + gun + "_display.json", "{\"model\": \"tacz:gun/" + gun
                            + "_geo\", \"texture\": \"tacz:gun/uv/" + gun + "\"}")
                    .put("tacz:geo_models/gun/" + gun + "_geo.json", "{}" + " ".repeat(++size))
                    .put("tacz:textures/gun/uv/" + gun + ".png", gun);
        }
    }

    @AfterEach
    void stop() throws InterruptedException {
        services.forEach(RegionService::stop);
        for (RegionService s : services) {
            assertTrue(s.awaitStopped(10_000), "the service's threads end once it is stopped");
        }
    }

    private RegionService service() {
        return service(dir.resolve("cache"));
    }

    private RegionService service(Path cache) {
        last = last == null ? dir.resolve("last-guns.txt") : last;
        RegionService.Events events = new RegionService.Events() {
            @Override
            public void changed(String region) {
            }

            @Override
            public void warn(String message) {
                warnings.add(message);
            }

            @Override
            public void note(String message) {
                notes.add(message);
            }
        };
        JsonObject names = new JsonObject();
        for (String gun : OWN) {
            JsonObject of = new JsonObject();
            of.addProperty("full", region(gun));
            names.add(gun, of);
        }
        RegionService s = new RegionService(new RegionService.Settings(pack, epoch,
                store != null ? store : new RegionCache(cache, 1 << 30), GunSpec.shipped(), "1.2.0",
                RegionNames.read(names, f -> null), gen, RegionService.Overrides.NONE, othersMost, heap,
                Runnable::run, events, () -> {
                    if (Thread.currentThread().getName().equals("taczspray-region-ahead")) {
                        looks.incrementAndGet();
                    }
                    return System.currentTimeMillis();
                }, () -> generates),
                new RegionService.Ahead(gate, new LastGuns(last, Set.copyOf(OWN)),
                        () -> pack.files.keySet().stream().filter(f -> f.startsWith("pack:display/guns/"))
                                .map(f -> f.replace("display/guns/", "").replace(".json", "")).toList(),
                        () -> threads, onDisk, parked, loop));
        services.add(s);
        s.start();
        return s;
    }

    private static String region(String gun) {
        return gun + "_full";
    }

    private static Wishes wishes(String... guns) {
        return new Wishes(List.of(), List.of(), Stream.of(guns).map(g -> new Gun(g, null)).toList(), false);
    }

    /** The game has been at rest for a while, and says so. */
    private void open(Facts at) {
        skipped.set(-2 * AheadGate.STEADY_NANOS);
        gate.tick(() -> at);
        skipped.set(0);
        gate.tick(() -> at);
        assertTrue(gate.open());
    }

    private void open(RegionService s, String... guns) {
        open(IN_WORLD);
        s.ahead(wishes(guns));
    }

    private void shut() {
        gate.shut(() -> IN_WORLD);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void await(String what, BooleanSupplier is) {
        long until = System.currentTimeMillis() + 10_000;
        while (!is.getAsBoolean()) {
            if (System.currentTimeMillis() > until) {
                fail(what + "; " + services.stream().map(s -> s.stats() + " " + s.aheadStats()).toList() + " begun "
                        + gen.begun + " done " + gen.done + " " + warnings);
            }
            sleep(2);
        }
    }

    private RegionSource.Models ready(RegionService s, String region) {
        await(region + " is found", () -> s.get(region) instanceof RegionSource.Ready);
        return ((RegionSource.Ready) s.get(region)).models();
    }

    /** Waits until the thread that works ahead has looked a few more times whether it may go on. */
    private void afterLooks() {
        int from = looks.get();
        await("it looks again whether it may go on", () -> looks.get() >= from + 5);
    }

    /** Works a gun out ahead, and shuts the gate once it is half way: returns when it stands still. */
    private void halfWay(RegionService s, String gun) {
        gen.endless.add(gun);
        int from = gen.steps(gun).get();
        open(s, gun);
        await(gun + " is begun", () -> gen.steps(gun).get() >= from + 3);
        shut();
        await("it stands still", () -> !s.aheadStats().working());
    }

    private void over(RegionService s) {
        await("the thread that works ahead is done", () -> s.aheadStats().threads() == 0);
    }

    private static Map<String, byte[]> kept(Path cache) throws IOException {
        Map<String, byte[]> out = new TreeMap<>();
        if (Files.isDirectory(cache)) {
            try (Stream<Path> files = Files.list(cache)) {
                for (Path f : files.toList()) {
                    out.put(f.getFileName().toString(), Files.readAllBytes(f));
                }
            }
        }
        return out;
    }

    private Map<String, byte[]> kept() throws IOException {
        return kept(dir.resolve("cache"));
    }

    private static void same(Map<String, byte[]> want, Map<String, byte[]> got) {
        assertEquals(want.keySet(), got.keySet());
        want.forEach((name, bytes) -> assertArrayEquals(bytes, got.get(name), name));
    }

    @Test
    void itStandsStillWhileTheGateIsShutAndGoesOnWhereItWas() throws IOException {
        RegionService s = service();
        halfWay(s, "ak47");
        int steps = gen.steps("ak47").get();
        long work = s.aheadStats().work();
        afterLooks();
        assertEquals(steps, gen.steps("ak47").get(), "nothing is done meanwhile");
        assertEquals(work, s.aheadStats().work());
        assertEquals(1, s.aheadStats().stops());
        assertTrue(s.aheadStats().stopMost() > 0 && s.aheadStats().stopMid() <= s.aheadStats().stopMost());
        assertEquals(Map.of(), kept());
        gen.endless.clear();
        open(s, "ak47");
        over(s);
        assertEquals(1, gen.begun("ak47"), "it went on, not over again");
        assertTrue(s.aheadStats().work() > work);
        assertEquals(1, s.aheadStats().made());

        // the same as one worked out for being drawn, without a stop
        RegionService plain = service(dir.resolve("plain"));
        ready(plain, region("ak47"));
        same(kept(dir.resolve("plain")), kept());
    }

    /** What is written is packed a piece at a time, and stands still between two as working it out does. */
    @Test
    void itStandsStillWhileItWritesToo() throws IOException {
        RegionCache cache = new RegionCache(dir.resolve("cache"), 1 << 30);
        AtomicInteger pieces = new AtomicInteger();
        store = new Broken(true, new AtomicInteger()) {
            @Override
            public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
                return cache.put(key, bins, () -> {
                    if (pieces.incrementAndGet() == 2) {
                        gate.shut();
                    }
                    between.reached();
                });
            }
        };
        gen.large.put("ak47", 600_000);
        gen.pixels.put("ak47", 1_000_000L);
        RegionService s = service();
        open(s, "ak47");
        await("it is written", () -> pieces.get() >= 2);
        await("it stands still", () -> !s.aheadStats().working());
        afterLooks();
        assertEquals(2, pieces.get());
        assertEquals(Map.of(), kept());
        // a world being entered lets it stay: what it was worked out from is no longer kept
        gate.shut(() -> LOADING);
        afterLooks();
        open(s, "ak47");
        over(s);
        assertEquals(10, pieces.get());
        assertEquals(1, kept().size());
        assertEquals(1, gen.begun("ak47"));
        assertEquals(0, s.aheadStats().dropped());
    }

    /** One worked out and only being written is not kept waiting while another asked for is worked out. */
    @Test
    void oneAskedForAsItIsWrittenWaitsForNoOther() {
        AtomicInteger pieces = new AtomicInteger();
        RegionCache cache = new RegionCache(dir.resolve("cache"), 1 << 30);
        store = new Broken(true, new AtomicInteger()) {
            @Override
            public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
                return cache.put(key, bins, () -> {
                    if (between != RegionCheckpoint.NONE && pieces.incrementAndGet() == 1) {
                        gate.shut();
                    }
                    between.reached();
                });
            }
        };
        RegionService s = service();
        open(s, "ak47");
        await("it is written", () -> pieces.get() >= 1);
        await("it stands still", () -> !s.aheadStats().working());
        gen.endless.add("m4a1");
        s.want(region("m4a1"), RegionService.Priority.HELD);
        await("m4a1 is begun", () -> gen.steps("m4a1").get() >= 1);
        s.want(region("ak47"), RegionService.Priority.PREDICT);
        await("ak47 is there", () -> s.peek(region("ak47")) instanceof RegionSource.Ready);
        assertEquals(List.of("ak47"), gen.done, "the other is still being worked out");
        assertTrue(pieces.get() > 1);
        assertEquals(1, s.aheadStats().made());
        gen.endless.clear();
        ready(s, region("m4a1"));
        assertEquals(0, s.stats().givenUp());
        assertEquals(1, gen.begun("ak47"));
    }

    @Test
    void nothingOfItStaysInMemory() throws IOException {
        RegionService s = service();
        open(s, "ak47", "m4a1");
        over(s);
        assertEquals(2, kept().size());
        assertEquals(0, s.stats().known(), "no region is known of that nobody asked for");
        assertEquals(0, s.stats().waiting());
        assertNull(s.peek(region("ak47")));
        assertEquals(-1, s.foundAt(region("ak47")));
        // and what was kept is there for whoever asks
        shut();
        ready(s, region("ak47"));
        assertEquals(1, gen.begun("ak47"));
        assertEquals(1, s.stats().cached());
        assertEquals(0, s.stats().generated());
    }

    @Test
    void whatIsAskedForDoesNotWaitForItNorGoesOnBesideIt() {
        RegionService s = service();
        gen.endless.add("ak47");
        open(s, "ak47");
        await("ak47 is begun", () -> gen.steps("ak47").get() >= 3);
        // the gate stays open: what is asked for is reason enough
        gen.endless.add("m4a1");
        s.want(region("m4a1"), RegionService.Priority.PREDICT);
        await("m4a1 is begun", () -> gen.steps("m4a1").get() >= 1);
        int steps = gen.steps("ak47").get();
        s.want(region("m16a1"), RegionService.Priority.HELD);
        ready(s, region("m16a1"));
        afterLooks();
        assertEquals(steps, gen.steps("ak47").get(), "it stands still while any region is asked for");
        gen.endless.remove("m4a1");
        ready(s, region("m4a1"));
        assertEquals(0, s.stats().givenUp(), "each kept its thread");
        int then = gen.steps("ak47").get();
        await("it goes on by itself", () -> gen.steps("ak47").get() > then);
        gen.endless.clear();
        over(s);
        assertEquals(1, gen.most.get(), "only ever one at a time");
        assertEquals(1, gen.begun("ak47"));
        assertEquals(List.of("m16a1", "m4a1", "ak47"), gen.done);
        assertEquals(0, s.aheadStats().stops(), "the gate did not shut");
    }

    @Test
    void oneAskedForNoLongerMindsTheGate() {
        RegionService s = service();
        halfWay(s, "ak47");
        gen.endless.clear();
        assertFalse(gate.open());
        assertNotNull(ready(s, region("ak47")));
        assertEquals(1, gen.begun("ak47"), "it went on where it was");
        assertEquals(1, s.aheadStats().stops());
        over(s);
        assertEquals(0, s.stats().waiting());
    }

    @Test
    void oneAskedForByAWorldThatWasLeftMindsTheGateAgain() {
        RegionService s = service();
        halfWay(s, "ak47");
        int steps = gen.steps("ak47").get();
        s.want(region("ak47"), RegionService.Priority.HELD);
        await("it goes on", () -> gen.steps("ak47").get() > steps + 3);
        s.forgetWishes();
        int looked = looks.get();
        await("it looks whether it may go on", () -> looks.get() > looked + 20);
        int then = gen.steps("ak47").get();
        afterLooks();
        assertEquals(then, gen.steps("ak47").get());
        // another is not kept waiting by it
        ready(s, region("m4a1"));
        gen.endless.clear();
        open(s, "ak47");
        over(s);
        assertEquals(1, gen.begun("ak47"));
        assertInstanceOf(RegionSource.Ready.class, s.get(region("ak47")), "whoever asked has it");
    }

    @Test
    void oneGivenUpForMemoryIsNoRefusalAndNotBegunAThirdTime() throws IOException {
        RegionService s = service();
        for (int i = 1; i <= 2; i++) {
            halfWay(s, "ak47");
            heap.pressed = true;
            over(s);
            heap.pressed = false;
            assertEquals(i, s.aheadStats().dropped());
            assertEquals(0, s.stats().waiting(), "it waits for nobody");
            assertEquals(Map.of(), kept(), "neither a region nor a reason it has none");
            assertNull(s.aheadStats().halted());
        }
        assertEquals(2, gen.begun("ak47"));
        assertEquals(1, s.aheadStats().skipped());
        gen.endless.clear();
        open(s, "ak47", "m4a1");
        await("the next is worked out", () -> s.aheadStats().made() == 1);
        over(s);
        assertEquals(2, gen.begun("ak47"), "not a third time ahead");
        assertNotNull(ready(s, region("ak47")), "but still for whoever asks");
    }

    @Test
    void oneIsNotBegunWithoutRoom() {
        RegionService s = service();
        heap.room = RegionService.AHEAD_LEAST - 1;
        open(s, "ak47");
        assertEquals(0, s.aheadStats().threads());
        heap.room = RegionService.AHEAD_LEAST;
        // it turns out to take more than there is: given up, as it takes no memory from the game
        gen.pixels.put("ak47", 400_000L);
        s.ahead(wishes("ak47"));
        await("it is given up twice", () -> s.aheadStats().skipped() == 1);
        over(s);
        assertEquals(List.of(), gen.done);
        assertNotNull(ready(s, region("ak47")), "one asked for is worked out all the same, there being no other");
    }

    /** Two asked for that do not both fit settle it between them: one begun ahead that has no room to give stays. */
    @Test
    void oneThatKeepsNothingIsNotGivenUpForRoom() {
        gen.pixels.put("m4a1", 1000L);
        gen.pixels.put("m16a1", 1000L);
        gen.endless.add("m4a1");
        RegionService s = service();
        halfWay(s, "ak47");
        heap.room = 1000 * RegionService.BYTES_PER_PIXEL;
        s.want(region("m4a1"), RegionService.Priority.PREDICT);
        await("m4a1 takes all there is", () -> gen.steps("m4a1").get() >= 1);
        s.want(region("m16a1"), RegionService.Priority.HELD);
        ready(s, region("m16a1"));
        assertEquals(1, s.stats().givenUp(), "m4a1");
        assertEquals(0, s.aheadStats().dropped());
        gen.endless.clear();
        ready(s, region("m4a1"));
        heap.room = 1L << 40;
        open(s, "ak47");
        over(s);
        assertEquals(1, gen.begun("ak47"));
        assertEquals(1, s.aheadStats().made());
    }

    /** One standing still is not in the way of the next asked for, once memory ran out with another. */
    @Test
    void afterALackOfMemoryNoneIsBegunAheadAndTheNextAskedForIsNotKeptWaiting() {
        RegionService s = service();
        gen.pixels.put("ak47", 100L);
        gen.pixels.put("m16a1", 100L);
        halfWay(s, "ak47");
        gen.fault.put("m4a1", () -> new OutOfMemoryError("test"));
        await("it is refused", () -> s.get(region("m4a1")) instanceof RegionSource.Failed);
        over(s);
        assertNotNull(s.aheadStats().halted());
        assertNotNull(ready(s, region("m16a1")));
        gen.endless.clear();
        open(s, "ak47", "ai_awp");
        assertEquals(0, s.aheadStats().threads());
        assertEquals(1, warnings.stream().filter(w -> w.contains("ahead")).count(), warnings.toString());
        assertEquals(1, gen.begun("ak47"));
        assertEquals(0, gen.begun("ai_awp"));
    }

    @Test
    void itStopsWhereItsRegionsTakeAllTheyMayOnDisk() throws IOException {
        onDisk = 1;
        RegionService s = service();
        open(s, "ak47", "m4a1", "ai_awp");
        over(s);
        Map<String, byte[]> one = kept();
        assertEquals(1, one.size());
        assertTrue(s.aheadStats().full());
        assertEquals(List.of("ak47"), gen.done);
        // nor in the next game, which finds it there
        RegionService next = service();
        next.ahead(wishes("ak47", "m4a1", "ai_awp"));
        over(next);
        assertEquals(1, next.aheadStats().kept());
        assertEquals(List.of("ak47"), gen.done);
        same(one, kept());
        assertEquals(2, warnings.stream().filter(w -> w.contains("all they may on disk")).count(), "said once a game");
    }

    /** What earlier games kept is not counted: the store has room for the list by letting go of the oldest. */
    @Test
    void aCacheFullOfOtherRegionsIsNoReasonToStop() throws IOException {
        Path cache = Files.createDirectories(dir.resolve("cache"));
        onDisk = 4096;
        for (int i = 0; i < 8; i++) {
            Path old = cache.resolve(String.format("%064x", i) + ".region");
            Files.write(old, new byte[1024]);
            Files.setLastModifiedTime(old, FileTime.fromMillis(System.currentTimeMillis() - (100L - i) * 86_400_000L));
        }
        store = new RegionCache(cache, 8 * 1024);
        RegionService s = service();
        open(s, "ak47", "m4a1", "ai_awp");
        over(s);
        assertEquals(3, gen.done.size());
        assertFalse(s.aheadStats().full());
        for (String gun : List.of("ak47", "m4a1", "ai_awp")) {
            assertInstanceOf(RegionSource.Ready.class, awaitCached(s, gun));
        }
        assertEquals(3, s.stats().cached(), "all of the list are there");
    }

    private RegionSource.Result awaitCached(RegionService s, String gun) {
        ready(s, region(gun));
        return s.get(region(gun));
    }

    /** A store in which nothing can be written, from the start or as it is tried. */
    private static class Broken implements RegionStore {
        private final boolean usable;
        private final AtomicInteger puts;

        Broken(boolean usable, AtomicInteger puts) {
            this.usable = usable;
            this.puts = puts;
        }

        @Override
        public boolean usable() {
            return usable;
        }

        @Override
        public RegionGenerator.Bins get(String key) {
            return null;
        }

        @Override
        public String failed(String key) {
            return null;
        }

        @Override
        public long kept(String key) {
            return -1;
        }

        @Override
        public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
            puts.incrementAndGet();
            return false;
        }

        @Override
        public boolean fail(String key, String reason) {
            puts.incrementAndGet();
            return false;
        }

        @Override
        public void drop(String key) {
        }
    }

    @Test
    void whereNothingCanBeKeptNoneIsWorkedOutAhead() {
        for (boolean usable : new boolean[]{false, true}) {
            AtomicInteger puts = new AtomicInteger();
            store = new Broken(usable, puts);
            gen.begun.clear();
            warnings.clear();
            RegionService s = service();
            open(s, "ak47", "m4a1");
            over(s);
            open(s, "ak47", "m4a1");
            assertEquals(0, s.aheadStats().threads());
            assertEquals(usable ? 1 : 0, gen.begun.size(), "at most one is worked out to find out");
            assertEquals(usable ? 1 : 0, puts.get());
            assertNotNull(s.aheadStats().halted());
            assertEquals(1, warnings.size(), warnings.toString());
            shut();
            assertNotNull(ready(s, region("m4a1")), "what is asked for is worked out for this game");
        }
    }

    @Test
    void whereNoneIsWorkedOutNorIsAnyAhead() {
        generates = false;
        RegionService s = service();
        open(s, "ak47");
        assertEquals(0, s.aheadStats().threads());
        assertEquals(List.of(), gen.begun);
    }

    @Test
    void aRefusalIsKeptAheadToo() throws IOException {
        gen.fault.put("ak47", () -> new BadModelException("no faces"));
        RegionService s = service();
        open(s, "ak47", "m4a1");
        over(s);
        assertEquals(1, s.aheadStats().refused());
        assertEquals(1, s.aheadStats().made());
        assertEquals(1, kept().keySet().stream().filter(f -> f.endsWith(".failed")).count());
        assertEquals(List.of(), warnings, "said once it is asked for");
        // the next game looks at it no more
        RegionService next = service();
        next.ahead(wishes("ak47", "m4a1"));
        over(next);
        assertEquals(2, next.aheadStats().kept());
        assertEquals(1, gen.begun("ak47"));
    }

    @Test
    void aFaultOfTheGeneratorCostsThatGun() {
        gen.fault.put("ak47", () -> new IllegalStateException("a fault"));
        RegionService s = service();
        open(s, "ak47", "m4a1");
        over(s);
        assertEquals(1, s.aheadStats().made());
        reload();
        s.ahead(wishes("ak47", "m4a1"));
        over(s);
        assertEquals(1, gen.begun("ak47"), "not again in this game");
        assertEquals(1, warnings.size(), warnings.toString());
    }

    private void reload() {
        epoch.reloadBegins();
        epoch.swapped();
        epoch.reloadDone();
    }

    /** The files a reload closes under a reader say nothing of the files there are after it. */
    @Test
    void whatWouldNotReadDuringAReloadIsReadAgainAfterIt() {
        AtomicInteger faults = new AtomicInteger();
        pack.fault = path -> {
            if (path.startsWith("geo_models/") && faults.getAndIncrement() == 0) {
                reload();
                return new ResourceUnavailable(path, new IllegalStateException("zip file closed"));
            }
            return null;
        };
        RegionService s = service();
        open(s, "ak47");
        await("it is worked out after all", () -> s.aheadStats().made() == 1);
        over(s);
        // one that would not read with no reload at all is left alone until there is one
        pack.fault = path -> path.contains("m4a1") ? new ResourceUnavailable(path, new IllegalStateException()) : null;
        s.ahead(wishes("m4a1"));
        over(s);
        assertEquals(0, gen.begun("m4a1"));
        s.ahead(wishes("m4a1"));
        assertEquals(0, s.aheadStats().threads());
        pack.fault = path -> null;
        reload();
        s.ahead(wishes("m4a1"));
        await("the resources changed", () -> s.aheadStats().made() == 2);
    }

    @Test
    void aWorldBeingEnteredLeavesOnlyWhatKeepsLittle() {
        parked = 1000 * RegionService.BYTES_PER_PIXEL;
        RegionService s = service();
        gen.pixels.put("ak47", 1001L);
        gen.pixels.put("m4a1", 1000L);
        halfWay(s, "m4a1");
        gate.shut(() -> LOADING);
        afterLooks();
        assertEquals(1, s.aheadStats().threads(), "it keeps little: it stays where it is");
        gen.endless.clear();
        open(s, "m4a1");
        over(s);
        assertEquals(1, gen.begun("m4a1"));
        halfWay(s, "ak47");
        gate.shut(() -> LOADING);
        over(s);
        assertEquals(1, s.aheadStats().dropped());
        gen.endless.clear();
        open(s, "ak47");
        over(s);
        assertEquals(2, gen.begun("ak47"), "begun again");
        assertEquals(0, s.aheadStats().skipped());
    }

    /** A reload takes much memory too; however often there is one, the region it cost is begun again. */
    @Test
    void aReloadLeavesOnlyWhatKeepsLittle() {
        parked = 1000 * RegionService.BYTES_PER_PIXEL;
        gen.pixels.put("ak47", 1001L);
        gen.pixels.put("m4a1", 1000L);
        RegionService s = service();
        halfWay(s, "m4a1");
        epoch.reloadBegins();
        afterLooks();
        assertEquals(1, s.aheadStats().threads(), "it keeps little: it stays where it is");
        epoch.swapped();
        epoch.reloadDone();
        gen.endless.clear();
        open(s, "m4a1");
        over(s);
        assertEquals(1, gen.begun("m4a1"), "its files are the same after the reload");
        for (int i = 1; i <= 2; i++) {
            halfWay(s, "ak47");
            epoch.reloadBegins();
            over(s);
            epoch.swapped();
            epoch.reloadDone();
            assertEquals(i, gen.begun("ak47"));
        }
        assertEquals(0, s.aheadStats().skipped());
        gen.endless.clear();
        open(s, "ak47");
        over(s);
        assertEquals(3, gen.begun("ak47"));
        assertEquals(2, s.aheadStats().made());
    }

    /** Turned off while one stands still: it goes, and what it kept with it. */
    @Test
    void whatStandsStillGoesOnceThePlayerTurnsItOff() throws IOException {
        RegionService s = service();
        halfWay(s, "ak47");
        gate.tick(() -> new Facts(Prewarm.OFF, Screen.NONE, true, true, true, true, false, true, false, false));
        over(s);
        assertEquals(1, s.aheadStats().dropped());
        assertEquals(Map.of(), kept());
        // and on again
        gen.endless.clear();
        open(s, "ak47");
        over(s);
        assertEquals(1, s.aheadStats().made());
        assertEquals(0, s.aheadStats().skipped());
    }

    /** With few processors nothing is half way in a world: it is let go as one is entered, and begun again after. */
    @Test
    void withFewProcessorsWhatStandsStillGoesAsAWorldIsEntered() throws IOException {
        RegionService s = service();
        halfWay(s, "ak47");
        gate.shut(() -> FEW);
        over(s);
        assertEquals(Map.of(), kept());
        assertTrue(s.aheadStats().titleOnly());
        s.ahead(wishes("ak47"));
        assertEquals(0, s.aheadStats().threads());
        // one asked for is worked out as ever
        ready(s, region("m4a1"));
        // however often: it says nothing of the region
        for (int k = 0; k < 4; k++) {
            halfWay(s, "ak47");
            assertFalse(s.aheadStats().titleOnly());
            gate.shut(() -> FEW);
            over(s);
        }
        gen.endless.clear();
        open(TITLE);
        s.ahead(wishes("ak47"));
        over(s);
        assertEquals(1, s.aheadStats().made());
        assertEquals(0, s.aheadStats().skipped());
        assertEquals(6, gen.begun("ak47"));
    }

    /** ... but for one that is worked out, and only being written: little is left to do. */
    @Test
    void withFewProcessorsWhatIsBeingWrittenIsWrittenToTheEnd() throws IOException {
        RegionCache cache = new RegionCache(dir.resolve("cache"), 1 << 30);
        AtomicInteger pieces = new AtomicInteger();
        store = new Broken(true, new AtomicInteger()) {
            @Override
            public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
                return cache.put(key, bins, () -> {
                    if (pieces.incrementAndGet() == 2) {
                        gate.shut(() -> FEW);
                    }
                    between.reached();
                });
            }
        };
        gen.large.put("ak47", 600_000);
        RegionService s = service();
        open(s, "ak47");
        over(s);
        assertEquals(10, pieces.get());
        assertEquals(1, kept().size());
        assertEquals(0, s.aheadStats().dropped());
        assertEquals(1, s.aheadStats().stops());
    }

    @Test
    void onTheTitleScreenAsManyAsThePlayerAllowsAndInAWorldOne() {
        threads = 2;
        heap.room = 2 * RegionService.AHEAD_BYTES;
        parked = Long.MAX_VALUE;
        gen.pixels.put("ak47", 200L);
        gen.pixels.put("m4a1", 100L);
        gen.endless.addAll(List.of("ak47", "m4a1"));
        RegionService s = service();
        open(TITLE);
        s.ahead(wishes("ak47", "m4a1", "m16a1"));
        await("both are begun", () -> {
            s.ahead(wishes("ak47", "m4a1", "m16a1"));   // the first thread reads the last game's list alone
            return gen.steps("ak47").get() >= 3 && gen.steps("m4a1").get() >= 3;
        });
        assertEquals(2, s.aheadStats().threads());
        gate.shut(() -> TITLE);
        await("they stand still", () -> !s.aheadStats().working());
        assertEquals(2, s.aheadStats().stops());
        // back from the options: both go on
        open(TITLE);
        int ak = gen.steps("ak47").get();
        int m4 = gen.steps("m4a1").get();
        await("both go on", () -> gen.steps("ak47").get() > ak && gen.steps("m4a1").get() > m4);
        // into a world: only the one that keeps least stays, and the other is not counted as short of memory
        gate.shut(() -> LOADING);
        await("only one stays", () -> s.aheadStats().threads() == 1);
        afterLooks();
        assertEquals(1, s.aheadStats().threads());
        assertEquals(0, s.aheadStats().skipped());
        gen.endless.remove("m4a1");
        gen.endless.add("m16a1");
        gen.most.set(0);
        open(s, "ak47", "m4a1", "m16a1");
        await("the next is begun", () -> s.aheadStats().made() == 1 && gen.begun.size() == 3);
        s.ahead(wishes("ak47", "m4a1", "m16a1"));
        afterLooks();
        assertEquals(1, s.aheadStats().threads());
        gen.endless.clear();
        over(s);
        assertEquals(1, gen.most.get());
        assertEquals(1, gen.begun("m4a1"));
        assertEquals(2, gen.begun("ak47"));
        assertEquals(3, s.aheadStats().made());
    }

    /** With less room than thought, as many threads as the memory is enough for; none asked for pays for it. */
    @Test
    void tooManyAtOnceForTheMemoryAreFewer() {
        threads = 2;
        heap.room = 2 * RegionService.AHEAD_BYTES;
        long most = heap.room / RegionService.BYTES_PER_PIXEL;
        gen.pixels.put("ak47", most - 10);
        gen.pixels.put("m4a1", most - 10);
        RegionService s = service();
        open(TITLE);
        await("both are worked out", () -> {
            s.ahead(wishes("ak47", "m4a1"));
            return s.aheadStats().made() == 2;
        });
        over(s);
        assertEquals(0, s.aheadStats().skipped());
        assertNull(s.aheadStats().halted());
    }

    /** Guns of other packs that wait for room in memory wait for that alone, and nothing for them. */
    @Test
    void whatWaitsForRoomInMemoryDoesNotHoldItUp() {
        othersMost = 1;
        for (String gun : List.of("a", "b", "c")) {
            pack.files.putAll(PackGuns.gun(gun, PackGuns.model("root - 0", "body root 20", "barrel root 12")).files);
            pack.put("pack:textures/gun/uv/" + gun + ".png", PackGuns.png(256, 0xff000000 | gun.charAt(0)));
        }
        RegionService s = service();
        // both threads are busy while the three are looked for
        gen.endless.addAll(List.of("m4a1", "m16a1"));
        s.want(region("m4a1"), RegionService.Priority.HELD);
        s.want(region("m16a1"), RegionService.Priority.HELD);
        await("both threads have one", () -> s.stats().reads() == 2 && s.stats().waiting() == 0);
        for (String gun : List.of("a", "b", "c")) {
            s.want(RegionNames.other("pack:" + gun, "pack:" + gun + "_display", GunSpec.Cover.FULL),
                    RegionService.Priority.DRAWN);
        }
        await("the three wait", () -> s.stats().reads() == 5 && s.stats().waiting() == 3);
        gen.endless.clear();
        ready(s, region("m4a1"));
        ready(s, region("m16a1"));
        await("one takes all there is", () -> s.stats().generated() >= 3 && s.stats().waiting() >= 1);
        await("the others wait for room", () -> s.stats().generated() + s.stats().waiting() == 5);
        open(s, "ak47", "ai_awp");
        over(s);
        assertEquals(2, s.aheadStats().made());
        assertTrue(s.stats().waiting() >= 1);
    }

    /** On the title screen, every gun there is a display of; the real generator, the gate opening and shutting. */
    @Test
    void everyPacksGunsComeOutTheSameHoweverOftenItStops() throws Exception {
        Random random = new Random(7);
        List<String> guns = List.of("a", "b", "c", "d", "e", "f");
        for (String gun : guns) {
            List<String> bones = new ArrayList<>(List.of("root - 0", "body root " + (12 + random.nextInt(20))));
            for (int i = random.nextInt(8); i >= 0; i--) {
                bones.add("part" + i + " body " + (3 + random.nextInt(25)));
            }
            pack.files.putAll(PackGuns.gun(gun, PackGuns.model(bones.toArray(String[]::new))).files);
        }
        RegionService plain = service(dir.resolve("plain"));
        for (String gun : guns) {
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                ready(plain, RegionNames.other("pack:" + gun + "_display", "pack:" + gun + "_display", cover));
            }
        }
        plain.stop();

        RegionService s = service();
        Wishes every = new Wishes(List.of(), List.of(), List.of(), true);
        int stops = 0;
        for (int i = 0; i < 2000 && s.aheadStats().made() < 12; i++) {
            open(TITLE);
            s.ahead(every);
            long from = s.aheadStats().work();
            long far = 1 + random.nextInt(3) * 1_000_000L;
            await("it goes on", () -> s.aheadStats().work() >= from + far || s.aheadStats().made() == 12);
            gate.shut(() -> TITLE);
            await("it stands still", () -> !s.aheadStats().working());
            stops++;
        }
        assertEquals(12, s.aheadStats().made());
        assertTrue(stops > 24, "it was stopped " + stops + " times");
        same(kept(dir.resolve("plain")), kept());
        assertEquals(0, s.aheadStats().dropped());
    }

    /** A display's region, worked out before anything says which gun it is of, is that of every gun drawn from it. */
    @Test
    void whatIsWorkedOutForADisplayIsFoundByTheGunsDrawnFromIt() throws IOException {
        pack.files.putAll(PackGuns.gun("a", PackGuns.model("root - 0", "body root 20", "barrel root 12")).files);
        RegionService title = service();
        open(TITLE);
        title.ahead(new Wishes(List.of(), List.of(), List.of(), true));
        over(title);
        int covers = GunSpec.Cover.values().length;
        assertEquals(covers, title.aheadStats().made());
        title.stop();
        shut();
        Map<String, byte[]> kept = kept();
        assertEquals(covers, kept.size());

        RegionService s = service();
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            ready(s, RegionNames.other("pack:a", "pack:a_display", cover));
            ready(s, RegionNames.other("pack:a_of_gold", "pack:a_display", cover));
        }
        assertEquals(0, s.stats().generated());
        assertEquals(2 * covers, s.stats().cached());
        same(kept, kept());
    }

    /** What the pack ships with takes nothing of what those worked out ahead may take on disk, either. */
    @Test
    void whatThePackShipsWithIsNotWorkedOutAhead() throws IOException {
        gen.fault.put("m4a1", () -> new BadModelException("no faces"));
        RegionService author = service(dir.resolve("author"));
        ready(author, region("ak47"));
        await("m4a1 is refused", () -> author.get(region("m4a1")) instanceof RegionSource.Failed);
        author.stop();
        Map<String, byte[]> bodies = new TreeMap<>();
        List<BakedWriter.Entry> entries = new ArrayList<>();
        kept(dir.resolve("author")).forEach((name, bytes) -> {
            String key = name.substring(0, name.indexOf('.'));
            bodies.put(key, bytes);
            entries.add(new BakedWriter.Entry(key, name.endsWith(".failed"), bytes.length, name.substring(65)));
        });
        assertEquals(List.of("failed", "region"), entries.stream().map(BakedWriter.Entry::name).sorted().toList());
        BakedWriter.write(dir.resolve(BakedRegions.NAME), "v", "", entries, bodies::get);
        store = new LayeredCache(new BakedRegions(dir.resolve(BakedRegions.NAME), "v", warnings::add),
                new RegionCache(dir.resolve("cache"), 1 << 30));
        onDisk = 1;   // with anything counted, the next is not begun
        gen.begun.clear();

        RegionService s = service();
        open(s, "ak47", "m4a1", "m16a1");
        over(s);
        assertEquals(List.of("m16a1"), gen.begun);
        assertEquals(2, s.aheadStats().kept());
        assertEquals(1, kept().size());
        ready(s, region("ak47"));
        ready(s, region("m16a1"));
        assertEquals(1, s.stats().shipped());
        assertEquals(1, s.stats().cached());
        assertEquals(0, s.stats().generated());
        assertEquals(List.of("m16a1"), gen.begun);
    }

    /**
     * The file is baked anew in this game: what is half way is had from it instead, whether the list or somebody waits
     * for it, and so is what could not be had here.
     */
    @Test
    void aFileBakedMeanwhileIsUsedAtOnce() throws IOException {
        List<String> guns = List.of("ak47", "m4a1", "m16a1");
        RegionService author = service(dir.resolve("author"));
        guns.forEach(g -> ready(author, region(g)));
        author.stop();
        Map<String, byte[]> bodies = new TreeMap<>();
        kept(dir.resolve("author")).forEach((name, bytes) -> bodies.put(name.substring(0, name.indexOf('.')), bytes));
        Path temp = dir.resolve("baking.tmp");
        BakedWriter.write(temp, "v", "", bodies.entrySet().stream()
                .map(e -> new BakedWriter.Entry(e.getKey(), false, e.getValue().length, "one")).toList(), bodies::get);
        BakedRegions pack = new BakedRegions(dir.resolve(BakedRegions.NAME), "v", warnings::add);
        store = new LayeredCache(pack, new RegionCache(dir.resolve("cache"), 1 << 30));
        gen.begun.clear();
        gen.done.clear();

        gen.fault.put("m16a1", () -> new IllegalStateException("not in this game"));
        RegionService s = service();
        await("m16a1 is given up for this game", () -> s.get(region("m16a1")) instanceof RegionSource.Failed);
        gen.endless.add("m4a1");
        halfWay(s, "ak47");
        s.want(region("m4a1"), RegionService.Priority.HELD);
        await("m4a1 is begun", () -> gen.steps("m4a1").get() >= 1);

        s.renewed(pack.replace(temp));
        ready(s, region("m4a1"));
        ready(s, region("m16a1"));
        over(s);
        assertEquals(2, s.stats().shipped());
        assertEquals(List.of(), gen.done, "none was worked out to its end");
        assertEquals(0, s.aheadStats().made());
        open(s, "ak47");
        over(s);
        assertEquals(0, s.aheadStats().toMake(), "the list finds it there");
        assertEquals(0, s.aheadStats().made());
        assertEquals(1, gen.begun("ak47"));
        assertEquals(Map.of(), kept());
        // of one it does not have nothing changes
        gen.endless.clear();
        halfWay(s, "ai_awp");
        s.renewed(Set.of("f".repeat(64)));
        afterLooks();
        assertEquals(1, s.aheadStats().threads());
    }

    /** One that stands still, and may for long, keeps no memory from what is worked out beside the service. */
    @Test
    void whatIsWorkedOutBesideItGetsTheRoomOfOneNobodyWaitsFor() {
        long all = 1000 * RegionService.BYTES_PER_PIXEL;
        gen.pixels.put("ak47", 1000L);
        gen.pixels.put("m4a1", 1000L);
        RegionService s = service();
        halfWay(s, "ak47");
        long roomy = heap.room;
        heap.room = all;
        assertFalse(s.reserve(all, true), "not over what it keeps");
        over(s);
        assertTrue(s.reserve(all, true));
        assertEquals(1, s.aheadStats().dropped());
        assertNull(s.aheadStats().halted());
        s.release(all);

        // one begun ahead that somebody waits for by now goes on, and its room comes once it is done
        heap.room = roomy;
        halfWay(s, "m4a1");
        heap.room = all;
        s.want(region("m4a1"), RegionService.Priority.HELD);
        int steps = gen.steps("m4a1").get();
        await("it goes on", () -> gen.steps("m4a1").get() > steps);
        assertFalse(s.reserve(all, true));
        int then = gen.steps("m4a1").get();
        await("it goes on all the same", () -> gen.steps("m4a1").get() > then + 3);
        assertFalse(s.reserve(all, true));
        gen.endless.clear();
        ready(s, region("m4a1"));
        await("its room is free", () -> s.reserve(all, true));
        assertEquals(1, gen.begun("m4a1"));
        assertEquals(1, s.aheadStats().dropped());
        assertEquals(0, s.stats().givenUp());
        s.release(all);
    }

    @Test
    void thoseOfTheLastGameComeBeforeTheOthers() throws InterruptedException {
        RegionService a = service();
        ready(a, region("ai_awp"));
        ready(a, region("m16a1"));
        assertEquals(List.of("ai_awp", "m16a1"), writtenDown("ai_awp", "m16a1"));
        a.stop();
        assertTrue(a.awaitStopped(10_000));
        gen.done.clear();
        RegionService b = service(dir.resolve("another"));
        open(b, "ak47", "m4a1", "m16a1", "ai_awp");
        over(b);
        assertEquals(List.of("ai_awp", "m16a1", "ak47", "m4a1"), gen.done, "then the smallest first");
    }

    /** Which guns are asked for is written down after the region was looked for, and whatever comes of that. */
    @Test
    void writingDownWhatIsAskedForIsInNoRegionsWay() throws InterruptedException {
        AtomicInteger before = new AtomicInteger();
        pack.fault = path -> {
            if (Thread.currentThread().getName().equals("taczspray-region-io") && Files.exists(last)) {
                before.incrementAndGet();
            }
            return null;
        };
        RegionService s = service();
        ready(s, region("ak47"));
        writtenDown("ak47");
        s.stop();
        assertTrue(s.awaitStopped(10_000));
        assertEquals(0, before.get(), "while its files were looked at");

        // a file in no folder has the writing fail as it never should
        last = Path.of("last-guns-of-no-folder.txt");
        RegionService next = service(dir.resolve("another"));
        ready(next, region("m4a1"));
        assertEquals(List.of(), warnings);
    }

    /**
     * Waits until these guns, and no others, are written down.
     *
     * @return them, as they are in the file: it is opened only now, as on Windows nothing takes an open file's place
     */
    private List<String> writtenDown(String... guns) {
        long size = Stream.of(guns).mapToInt(g -> g.length() + 1).sum();
        await(List.of(guns) + " are written down", () -> last.toFile().length() == size);
        try {
            List<String> lines = Files.readAllLines(last);
            assertEquals(Set.of(guns), Set.copyOf(lines));
            return lines;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Holds the thread that looks regions up at the first file it reads until it is let go. */
    private CountDownLatch holdTheFirst(Map<String, Boolean> written) {
        CountDownLatch go = new CountDownLatch(1);
        pack.fault = path -> {
            if (Thread.currentThread().getName().equals("taczspray-region-io")) {
                try {
                    assertTrue(go.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                written.put(path, Files.exists(last));
            }
            return null;
        };
        return go;
    }

    /** All asked for are written down together, once none waits to be looked for. */
    @Test
    void whatIsAskedForTogetherIsWrittenDownTogether() {
        Map<String, Boolean> written = new ConcurrentHashMap<>();
        CountDownLatch go = holdTheFirst(written);
        RegionService s = service();
        for (String gun : List.of("ak47", "m4a1", "m16a1", "ai_awp")) {
            s.want(region(gun), RegionService.Priority.DRAWN);
        }
        go.countDown();
        writtenDown("ak47", "m4a1", "m16a1", "ai_awp");
        assertTrue(written.size() >= 4, written.toString());
        assertFalse(written.containsValue(true), "not while any waits: " + written);
    }

    /** One whose files the game would not give waits to be tried again: the others are written down meanwhile. */
    @Test
    void oneToBeTriedAgainKeepsNoneFromBeingWrittenDown() {
        pack.fault = path -> path.contains("m4a1") ? new ResourceUnavailable("a test", null) : null;
        RegionService s = service();
        s.want(region("m4a1"), RegionService.Priority.DRAWN);
        await("it is tried", () -> s.stats().unread() > 0);
        s.want(region("ak47"), RegionService.Priority.DRAWN);
        writtenDown("m4a1", "ak47");
        assertInstanceOf(RegionSource.Pending.class, s.get(region("m4a1")), "it waits still");
    }

    /** What is not written when the game ends is not, and nothing waits for it. */
    @Test
    void whatIsNotWrittenAsTheGameEndsIsNot() throws InterruptedException {
        CountDownLatch go = holdTheFirst(new ConcurrentHashMap<>());
        RegionService s = service();
        s.want(region("ak47"), RegionService.Priority.DRAWN);
        await("it is being looked for", () -> s.stats().reads() > 0);
        s.stop();
        go.countDown();
        assertTrue(s.awaitStopped(10_000));
        assertFalse(Files.exists(last));
    }

    /** Development: the list is gone through again and again, each time with nothing kept. */
    @Test
    void theListCanBeGoneThroughAgainAndAgain() throws IOException {
        AtomicInteger stores = new AtomicInteger();
        loop = () -> new RegionCache(dir.resolve("loop" + stores.incrementAndGet()), 1 << 30);
        RegionService s = service();
        open(IN_WORLD);
        s.ahead(wishes("ak47", "m4a1"));
        await("it is through a few times", () -> s.aheadStats().rounds() >= 3);
        shut();
        await("it stands still, or is done", () -> !s.aheadStats().working());
        assertTrue(gen.begun("ak47") >= 3);
        assertEquals(s.aheadStats().rounds(), notes.size());
        assertTrue(notes.get(0).contains("2 guns, 2 regions"), notes.toString());
        assertEquals(Map.of(), kept(), "the player's own store is left alone");
        assertNull(s.aheadStats().halted());
    }
}
