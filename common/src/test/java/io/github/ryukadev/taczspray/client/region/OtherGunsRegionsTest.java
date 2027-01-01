package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.client.LookState;
import io.github.ryukadev.taczspray.client.RegionSource;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.PackGuns;
import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** Regions of guns the mod has no rules for, through the service that works them out: read, keyed, kept, refused. */
class OtherGunsRegionsTest {
    private static final String MODEL = PackGuns.model("root - 0", "body root 20", "stock root 10", "barrel root 12");
    private static final String SHELL = RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.SHELL);
    private static final String FULL = RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.FULL);

    @TempDir
    Path dir;
    private final List<RegionService> services = new ArrayList<>();
    private final ResourceEpoch epoch = new ResourceEpoch();
    private final PackGuns.Pack pack = PackGuns.gun("m4", MODEL);
    private final AtomicInteger changed = new AtomicInteger();
    /** How far the service's clock is ahead. */
    private final AtomicLong skipped = new AtomicLong();
    private boolean generates = true;
    private final List<String> warnings = java.util.Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    void stop() throws InterruptedException {
        services.forEach(RegionService::stop);
        for (RegionService s : services) {
            assertTrue(s.awaitStopped(10_000), "the service's threads end once it is stopped");
        }
    }

    private RegionService service() {
        return service(Long.MAX_VALUE / 2);
    }

    /** @param most what the regions of these guns may take together */
    private RegionService service(long most) {
        return service(most, new RegionCache(dir.resolve("cache"), 1 << 30));
    }

    private RegionService service(long most, RegionStore cache) {
        RegionService.Events events = new RegionService.Events() {
            @Override
            public void changed(String region) {
                changed.incrementAndGet();
            }

            @Override
            public void warn(String message) {
                warnings.add(message);
            }
        };
        OverrideFiles overrides = new OverrideFiles(dir.resolve("guns"), UnlockFacts::known, epoch::now, events::warn);
        RegionService s = new RegionService(new RegionService.Settings(pack, epoch, cache, GunSpec.shipped(), "1.2.0",
                RegionNames.read(JsonParser.parseString("{\"tacz:ak47\": {\"full\": \"ak47_full\"}}").getAsJsonObject(),
                        f -> null), (in, cover, work) -> {
                    throw new AssertionError("a gun the mod has no rules for, worked out by them");
                }, overrides::of, most, new HeapWatch(), Runnable::run, events,
                () -> System.currentTimeMillis() + skipped.get(), () -> generates));
        services.add(s);
        s.start();
        return s;
    }

    private static <R extends RegionSource.Result> R await(RegionService s, String region, Class<R> kind) {
        long until = System.currentTimeMillis() + 20_000;
        RegionSource.Result r;
        do {
            r = s.get(region);
            if (kind.isInstance(r)) {
                return kind.cast(r);
            }
            sleep();
        } while (System.currentTimeMillis() < until);
        return fail(region + " is still " + r + ", not " + kind.getSimpleName() + "; " + s.stats());
    }

    private static void sleep() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void override(String json) throws IOException {
        Files.createDirectories(dir.resolve("guns"));
        Files.writeString(dir.resolve("guns").resolve("mine.json"), json);
    }

    private void reload() {
        epoch.reloadBegins();
        epoch.swapped();
        epoch.reloadDone();
    }

    private long kept(String kind) throws IOException {
        if (!Files.isDirectory(dir.resolve("cache"))) {
            return 0;
        }
        try (var files = Files.list(dir.resolve("cache"))) {
            return files.filter(f -> f.toString().endsWith(kind)).count();
        }
    }

    @Test
    void itIsWorkedOutOnceAndKept() {
        RegionService a = service();
        assertInstanceOf(RegionSource.Pending.class, a.get(SHELL));
        RegionSource.Models shell = await(a, SHELL, RegionSource.Ready.class).models();
        RegionSource.Models full = await(a, FULL, RegionSource.Ready.class).models();
        assertEquals("pack:textures/gun/uv/m4.png", shell.texture(false), "where TaCZ binds it, as the display names it");
        assertTrue(full.main().count > shell.main().count, "the barrel is not of the shell");
        assertInstanceOf(RegionSource.Ready.class, a.peek(SHELL));
        a.stop();
        RegionService b = service();
        assertEquals(shell.main().count, await(b, SHELL, RegionSource.Ready.class).models().main().count);
        assertEquals(0, b.stats().generated());
        assertEquals(1, b.stats().cached());
        assertEquals(List.of(), warnings);
    }

    @Test
    void anOverrideIsTakenOnceTheResourcesAreLoadedAgain() throws IOException {
        RegionService s = service();
        int guessed = await(s, SHELL, RegionSource.Ready.class).models().main().count;
        override("{\"pack:m4\": {\"shell\": {\"include\": [\"stock\"]}}}");
        reload();
        long until = System.currentTimeMillis() + 20_000;
        int now;
        do {
            now = await(s, SHELL, RegionSource.Ready.class).models().main().count;
            sleep();
        } while (now == guessed && System.currentTimeMillis() < until);
        assertTrue(now < guessed, now + " and " + guessed);
        assertEquals(1, changed.get(), "what was painted by the guess is made again");
        assertEquals(models(s, SHELL).main().heapBytes(), s.othersBytes(), "counted as what it is now");
        assertEquals(2, s.stats().generated());
        // and back: what the guess gave is still kept
        Files.delete(dir.resolve("guns").resolve("mine.json"));
        reload();
        do {
            now = await(s, SHELL, RegionSource.Ready.class).models().main().count;
            sleep();
        } while (now != guessed && System.currentTimeMillis() < until);
        assertEquals(guessed, now);
        assertEquals(2, s.stats().generated());
    }

    @Test
    void anOverrideThatDoesNotFitIsToldAndTheGunPaintedAllTheSame() throws IOException {
        override("{\"pack:m4\": {\"shell\": {\"include\": [\"receiver\"]}}}");
        await(service(), SHELL, RegionSource.Ready.class);
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("pack:m4") && warnings.get(0).contains("receiver")
                && warnings.get(0).contains("mine.json"), warnings.get(0));
        // the region is kept on disk, and with it nothing is said again
        await(service(), SHELL, RegionSource.Ready.class);
        assertEquals(1, warnings.size(), warnings.toString());
    }

    @Test
    void aGunItsFilesGiveNothingForIsRefusedForGood() throws IOException {
        pack.put("pack:geo_models/gun/m4_geo.json", PackGuns.model("root - 0"));
        RegionService a = service();
        assertTrue(await(a, FULL, RegionSource.Failed.class).refused());
        String why = await(a, FULL, RegionSource.Failed.class).cause().getMessage();
        assertTrue(why.contains("pack:m4"), why);
        assertNull(a.peek(SHELL), "not asked for, so not known");
        assertEquals(1, a.stats().known(), "nor asked for by looking");
        a.stop();
        RegionService b = service();
        assertTrue(await(b, FULL, RegionSource.Failed.class).refused());
        assertEquals(0, b.stats().refused(), "taken from the cache");
        assertEquals(1, kept(".failed"));
        // as one an override says not to paint is, until it no longer says so
        pack.put("pack:geo_models/gun/m4_geo.json", MODEL);
        override("{\"pack:m4\": false}");
        RegionService c = service();
        assertTrue(await(c, FULL, RegionSource.Failed.class).refused());
        Files.delete(dir.resolve("guns").resolve("mine.json"));
        reload();
        await(c, FULL, RegionSource.Ready.class);
    }

    /** One that no reader would take is refused once and for all, not worked out in every game to be thrown away. */
    @Test
    void aGunFurtherOutThanARegionReachesIsRefusedOnce() throws IOException {
        pack.put("pack:geo_models/gun/m4_geo.json", MODEL.replace("\"origin\": [0, 6, 0]", "\"origin\": [99999, 6, 0]"));
        RegionService a = service();
        RegionSource.Failed failed = await(a, FULL, RegionSource.Failed.class);
        assertTrue(failed.refused() && failed.cause().getMessage().contains("past"), failed.cause().getMessage());
        assertEquals(1, a.stats().refused());
        a.stop();
        assertEquals(1, kept(".failed"));
        assertEquals(0, kept(".region"));
        RegionService b = service();
        assertTrue(await(b, FULL, RegionSource.Failed.class).refused());
        assertEquals(0, b.stats().refused() + b.stats().generated(), "taken from the cache");
    }

    /**
     * With a file that came with the pack: its region is used and counted apart; a refusal in it hides no region this
     * machine worked out; and a region in it that is of another texture is passed over for one worked out here.
     */
    @Test
    void whatCameWithThePackIsUsedAsFarAsItIsRight() throws IOException {
        RegionService a = service();
        int shell = await(a, SHELL, RegionSource.Ready.class).models().main().count;
        a.stop();
        String key;
        try (var files = Files.list(dir.resolve("cache"))) {
            key = files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".region")).findFirst().orElseThrow()
                    .replace(".region", "");
        }
        byte[] region = Files.readAllBytes(dir.resolve("cache").resolve(key + ".region"));

        // nothing of this machine's own
        RegionService fresh = service(Long.MAX_VALUE / 2, layered("fresh", key, false, region));
        assertEquals(shell, await(fresh, SHELL, RegionSource.Ready.class).models().main().count);
        await(fresh, FULL, RegionSource.Ready.class);
        assertEquals(1, fresh.stats().shipped());
        assertEquals(0, fresh.stats().cached());
        assertEquals(1, fresh.stats().generated(), "the one that is not in the file");

        RegionService refused = service(Long.MAX_VALUE / 2, layered("cache", key, true, RegionCache.refused("no")));
        assertEquals(shell, await(refused, SHELL, RegionSource.Ready.class).models().main().count);
        assertEquals(1, refused.stats().cached());
        assertEquals(0, refused.stats().shipped());
        RegionService only = service(Long.MAX_VALUE / 2, layered("none", key, true, RegionCache.refused("no")));
        assertTrue(await(only, SHELL, RegionSource.Failed.class).cause().getMessage().endsWith("no"));
        assertEquals(0, only.stats().generated());

        io.github.ryukadev.taczspray.region.RegionGenerator.Bins other =
                io.github.ryukadev.taczspray.region.SmallRegions.of("m4", false);
        RegionService odd = service(Long.MAX_VALUE / 2, layered("odd", key, false, RegionCache.encode(key, other)));
        assertEquals(shell, await(odd, SHELL, RegionSource.Ready.class).models().main().count);
        assertEquals(1, odd.stats().generated());
        assertEquals(0, odd.stats().shipped());
    }

    /** The key the shell is kept under, and its region as this machine works it out; nothing is kept after. */
    private Map.Entry<String, byte[]> shell() throws IOException {
        RegionService s = service();
        await(s, SHELL, RegionSource.Ready.class);
        s.stop();
        Path kept;
        try (var files = Files.list(dir.resolve("cache"))) {
            kept = files.filter(f -> f.toString().endsWith(".region")).findFirst().orElseThrow();
        }
        byte[] region = Files.readAllBytes(kept);
        Files.delete(kept);
        return Map.entry(kept.getFileName().toString().replace(".region", ""), region);
    }

    private List<String> keptIn(String folder) throws IOException {
        if (!Files.isDirectory(dir.resolve(folder))) {
            return List.of();
        }
        try (var files = Files.list(dir.resolve(folder))) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * A region the pack ships with whose layout keys are of another version: they are worked out again in each game,
     * for that game. Kept on this machine it would pass for its own work, wrong or right, and go from there into the
     * next file its player bakes.
     */
    @Test
    void theKeysOfOneOfThePacksAreWorkedOutForThisGameAlone() throws IOException {
        Map.Entry<String, byte[]> shell = shell();
        String key = shell.getKey();
        byte[] older = RegionCache.encode(key, RegionCache.decode(shell.getValue(), key), LayoutKey.VERSION - 1);
        for (int game = 0; game < 2; game++) {
            RegionService s = service(Long.MAX_VALUE / 2, layered("own", key, false, older));
            RegionSource.Models models = await(s, SHELL, RegionSource.Ready.class).models();
            assertEquals(RegionCache.decode(shell.getValue(), key).layout(), models.layout());
            assertEquals(1, s.stats().rekeyed());
            assertEquals(1, s.stats().shipped());
            assertEquals(0, s.stats().generated());
            assertEquals(List.of(), keptIn("own"));
        }
    }

    /**
     * What the pack has turns out not to be the gun's, and this machine has it right: that is used, where no region is
     * worked out too. With this machine's wrong as well, both are passed over and it is worked out once.
     */
    @Test
    void whatThePackHasWrongIsAskedOfThisMachine() throws IOException {
        Map.Entry<String, byte[]> shell = shell();
        String key = shell.getKey();
        byte[] odd = RegionCache.encode(key, io.github.ryukadev.taczspray.region.SmallRegions.of("m4", false));
        byte[] unkeyed = RegionCache.encode(key, io.github.ryukadev.taczspray.region.SmallRegions.of("m4", false),
                LayoutKey.VERSION - 1);
        for (byte[] wrong : new byte[][]{odd, unkeyed}) {
            generates = false;
            Files.createDirectories(dir.resolve("own"));
            Files.write(dir.resolve("own").resolve(key + ".region"), shell.getValue());
            RegionService s = service(Long.MAX_VALUE / 2, layered("own", key, false, wrong));
            await(s, SHELL, RegionSource.Ready.class);
            assertEquals(1, s.stats().cached());
            assertEquals(0, s.stats().shipped());
            s.stop();
            generates = true;
            warnings.clear();
            Files.write(dir.resolve("own").resolve(key + ".region"), odd);
            RegionService both = service(Long.MAX_VALUE / 2, layered("own", key, false, wrong));
            await(both, SHELL, RegionSource.Ready.class);
            assertEquals(1, both.stats().generated());
            assertEquals(2, warnings.stream().filter(w -> w.contains("the cached one does not read")).count(),
                    "each once: " + warnings);
            both.stop();
        }
    }

    /** The same where no keys can be worked out for what the pack has: the gun's model does not read. */
    @Test
    void whatThePackHasThatCannotBeKeyedIsAskedOfThisMachine() throws IOException {
        Map.Entry<String, byte[]> shell = shell();
        RegionGenerator.Bins right = RegionCache.decode(shell.getValue(), shell.getKey());
        pack.put("pack:geo_models/gun/m4_geo.json", "{");
        RegionService refusing = service();
        await(refusing, SHELL, RegionSource.Failed.class);
        refusing.stop();
        String key = keptIn("cache").stream().filter(f -> f.endsWith(".failed")).findFirst().orElseThrow()
                .replace(".failed", "");
        generates = false;
        Files.createDirectories(dir.resolve("own"));
        Files.write(dir.resolve("own").resolve(key + ".region"), RegionCache.encode(key, right));
        RegionService s = service(Long.MAX_VALUE / 2, layered("own", key, false,
                RegionCache.encode(key, right, LayoutKey.VERSION - 1)));
        await(s, SHELL, RegionSource.Ready.class);
        assertEquals(1, s.stats().cached());
        assertEquals(0, s.stats().rekeyed());
    }

    /** A store over whose regions memory runs out each time one is read: those the pack ships with, or every one. */
    private static final class Short implements RegionStore {
        final LayeredCache in;
        final boolean all;
        final AtomicInteger ranOut = new AtomicInteger();

        Short(LayeredCache in, boolean all) {
            this.in = in;
            this.all = all;
        }

        @Override
        public RegionGenerator.Bins get(String key) {
            RegionGenerator.Bins bins = in.get(key);
            if (bins != null && (all || in.shipped(key))) {
                ranOut.incrementAndGet();
                throw new OutOfMemoryError("made up");
            }
            return bins;
        }

        @Override
        public String failed(String key) {
            return in.failed(key);
        }

        @Override
        public long kept(String key) {
            return in.kept(key);
        }

        @Override
        public boolean put(String key, RegionGenerator.Bins bins, RegionCheckpoint between) {
            return in.put(key, bins, between);
        }

        @Override
        public boolean fail(String key, String reason) {
            return in.fail(key, reason);
        }

        @Override
        public void drop(String key) {
            in.drop(key);
        }

        @Override
        public void skip(String key) {
            in.skip(key);
        }

        @Override
        public boolean shipped(String key) {
            return in.shipped(key);
        }

        @Override
        public boolean usable() {
            return in.usable();
        }
    }

    /** Memory runs out over a region as it is read: once, and not each time the resources are loaded again. */
    @Test
    void whatMemoryRunsOutOverIsReadOnce() throws IOException {
        Map.Entry<String, byte[]> shell = shell();
        generates = false;
        Short store = new Short(layered("own", shell.getKey(), false, shell.getValue()), false);
        RegionService s = service(Long.MAX_VALUE / 2, store);
        await(s, SHELL, RegionSource.Failed.class);
        for (int turn = 0; turn < 2; turn++) {
            long reads = s.stats().reads();
            reload();
            long until = System.currentTimeMillis() + 20_000;
            while (s.stats().reads() == reads && System.currentTimeMillis() < until) {
                s.get(SHELL);
                sleep();
            }
            await(s, SHELL, RegionSource.Failed.class);
        }
        assertEquals(1, store.ranOut.get());
        assertEquals(1, warnings.stream().filter(w -> w.contains("not enough memory to read")).count(),
                warnings.toString());
        s.stop();
        // and where it may be worked out it is, at once
        generates = true;
        store = new Short(layered("own", shell.getKey(), false, shell.getValue()), false);
        RegionService other = service(Long.MAX_VALUE / 2, store);
        await(other, SHELL, RegionSource.Ready.class);
        assertEquals(1, store.ranOut.get());
        assertEquals(1, other.stats().generated());
        assertEquals(List.of(shell.getKey() + ".region"), keptIn("own"));
        other.stop();
        // over this machine's own too: neither is read again, and its file stays for the next game
        generates = false;
        store = new Short(layered("own", shell.getKey(), false, shell.getValue()), true);
        RegionService neither = service(Long.MAX_VALUE / 2, store);
        await(neither, SHELL, RegionSource.Failed.class);
        assertEquals(2, store.ranOut.get());
        assertEquals(List.of(shell.getKey() + ".region"), keptIn("own"));
    }

    private LayeredCache layered(String own, String key, boolean refusal, byte[] body) throws IOException {
        Path file = dir.resolve(own + ".bin");
        BakedWriter.write(file, "v", "", List.of(new BakedWriter.Entry(key, refusal, body.length, "m4")), k -> body);
        return new LayeredCache(new BakedRegions(file, "v", warnings::add), new RegionCache(dir.resolve(own), 1 << 30));
    }

    /** Two guns drawn from one display file have one region, worked out once; each keeps what its own override says. */
    @Test
    void gunsOfOneDisplayShareWhatIsWorkedOut() throws IOException {
        String twin = RegionNames.other("pack:m5", "pack:m4_display", GunSpec.Cover.FULL);
        RegionService a = service();
        int count = await(a, FULL, RegionSource.Ready.class).models().main().count;
        assertEquals(count, await(a, twin, RegionSource.Ready.class).models().main().count);
        assertEquals(1, a.stats().generated());
        assertEquals(1, kept(".region"));
        a.stop();
        override("{\"pack:m5\": false}");
        RegionService b = service();
        await(b, FULL, RegionSource.Ready.class);
        String why = await(b, twin, RegionSource.Failed.class).cause().getMessage();
        assertTrue(why.contains("pack:m5") && why.contains("mine.json"), why);
        // kept for every gun of these files and rules, so without the name of this player's file
        try (var files = Files.list(dir.resolve("cache"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".failed")).toList()) {
                assertFalse(Files.readString(f).contains("mine.json"), Files.readString(f));
            }
        }
        assertEquals(1, kept(".failed"));
        b.stop();
        Files.move(dir.resolve("guns").resolve("mine.json"), dir.resolve("guns").resolve("yours.json"));
        why = await(service(), twin, RegionSource.Failed.class).cause().getMessage();
        assertTrue(why.contains("yours.json"), "read back, and told as it is now: " + why);
    }

    @Test
    void aFileThatIsNotThereIsRefusedWhileItIsNotAndNotKept() throws IOException {
        byte[] model = pack.files.remove("pack:geo_models/gun/m4_geo.json");
        RegionService s = service();
        assertTrue(await(s, FULL, RegionSource.Failed.class).refused());
        assertEquals(0, kept(".failed"));
        pack.put("pack:geo_models/gun/m4_geo.json", model);
        reload();
        await(s, FULL, RegionSource.Ready.class);
    }

    @Test
    void whatTheResourcesWouldNotGiveIsNoRefusal() {
        pack.fault = path -> path.endsWith(".png") ? new ResourceUnavailable(path, new IllegalStateException("closed"))
                : null;
        RegionService s = service();
        assertInstanceOf(RegionSource.Pending.class, s.get(FULL));
        long until = System.currentTimeMillis() + 20_000;
        while (!(s.get(FULL) instanceof RegionSource.Failed) && System.currentTimeMillis() < until) {
            skipped.addAndGet(1_000);   // it is tried again after a while, and then once more
            sleep();
        }
        assertFalse(await(s, FULL, RegionSource.Failed.class).refused());
        assertTrue(s.stats().unread() > 1, s.stats().toString());
    }

    /** Two servers may mean different guns by one id: each is drawn from its own display file. */
    @Test
    void oneGunIdWithTwoDisplaysIsTwoRegions() {
        pack.put("pack:display/guns/other.json", "{\"model\": \"pack:gun/other\", \"texture\": \"pack:gun/uv/m4\"}")
                .put("pack:geo_models/gun/other.json", PackGuns.model("root - 0", "body root 5"));
        RegionService s = service();
        String other = RegionNames.other("pack:m4", "pack:other", GunSpec.Cover.FULL);
        assertNotEquals(await(s, FULL, RegionSource.Ready.class).models().main().count,
                await(s, other, RegionSource.Ready.class).models().main().count);
        assertEquals(2, s.stats().known());
    }

    /** Another server has other guns: what was found for those of the one left goes, on this machine's disk it stays. */
    @Test
    void whatWasFoundForAServersGunsGoesWhenItIsLeft() {
        RegionService s = service();
        s.get("ak47_full");
        int full = await(s, FULL, RegionSource.Ready.class).models().main().count;
        await(s, SHELL, RegionSource.Ready.class);
        assertEquals(3, s.stats().known());
        assertEquals(Set.of(FULL, SHELL), Set.copyOf(s.forgetOthers()));
        assertEquals(1, s.stats().known(), "the mod's own guns are every server's");
        assertEquals(List.of(), s.forgetOthers());
        assertInstanceOf(RegionSource.Pending.class, s.get(FULL));
        assertEquals(full, await(s, FULL, RegionSource.Ready.class).models().main().count);
        assertEquals(2, s.stats().generated(), "read from the cache");
    }

    /**
     * The server is left just while the files of one of its guns are read, or the resources will not give them: what
     * comes of the reading is nobody's, and nothing is left waiting for ever.
     */
    @Test
    void whatIsBeingReadAsTheServerIsLeftIsLetGo() throws InterruptedException {
        for (String how : new String[]{"read", "refused", "not given", "reloaded"}) {
            CountDownLatch reading = new CountDownLatch(1);
            CountDownLatch go = new CountDownLatch(1);
            pack.fault = path -> {
                if (!path.endsWith(".png")) {
                    return null;
                }
                reading.countDown();
                try {
                    assertTrue(go.await(20, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return how.equals("not given") ? new ResourceUnavailable(path, new IllegalStateException("closed"))
                        : how.equals("refused") ? new BadModelException("not a texture") : null;
            };
            RegionService s = service();
            s.get(FULL);
            assertTrue(reading.await(20, TimeUnit.SECONDS), how);
            assertEquals(List.of(FULL), s.forgetOthers());
            if (how.equals("reloaded")) {
                reload();
            }
            pack.fault = path -> null;
            go.countDown();
            // another gun's region is found meanwhile: the threads have gone on past the one let go
            String other = RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.SHELL);
            await(s, other, RegionSource.Ready.class);
            long until = System.currentTimeMillis() + 5_000;
            while (s.stats().waiting() > 0 && System.currentTimeMillis() < until) {
                sleep();
            }
            assertEquals(0, s.stats().waiting(), how + ": " + s.stats());
            assertEquals(1, s.stats().known(), how);
            assertNull(s.peek(FULL), how);
            // asked for again, it is found like any other
            await(s, FULL, RegionSource.Ready.class);
            s.stop();
        }
    }

    @Test
    void aGunTakesNoFinishOnlyWhenNeitherOfItsRegionsCanBe() {
        pack.fault = path -> new BadModelException("past the limits");
        RegionService s = service();
        String display = "pack:m4_display";
        assertFalse(s.refused("pack:m4", display), "nothing is known");
        assertEquals(0, s.stats().known(), "and nothing was asked for");
        await(s, FULL, RegionSource.Failed.class);
        assertTrue(((RegionSource.Failed) s.peek(FULL)).refused());
        assertFalse(s.refused("pack:m4", display), "the shell may be painted all the same");
        pack.fault = path -> null;
        await(s, SHELL, RegionSource.Ready.class);
        assertFalse(s.refused("pack:m4", display));
        RegionService other = service();
        String odd = "pack:odd_display";
        PackGuns.gun("odd", PackGuns.model("root - 0")).files.forEach(pack::put);
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            assertFalse(other.refused("pack:odd", odd));
            await(other, RegionNames.other("pack:odd", odd, cover), RegionSource.Failed.class);
        }
        assertTrue(other.refused("pack:odd", odd));
    }

    private static RegionSource.Models models(RegionService s, String region) {
        return ((RegionSource.Ready) s.peek(region)).models();
    }

    /** So many guns all alike, by the region of each. */
    private List<String> guns(int count) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            PackGuns.gun("g" + i, MODEL).files.forEach(pack::put);
            out.add(RegionNames.other("pack:g" + i, "pack:g" + i + "_display", GunSpec.Cover.FULL));
        }
        return out;
    }

    /** What a tooltip says of a finish on such a gun: known from the region alone, and asking makes nothing of it. */
    @Test
    void whatIsSaidOfAFinishNeverDrawnGoesByItsRegion() throws IOException {
        override("{\"pack:m4\": false}");
        RegionService s = service();
        for (int i = 0; i < 20; i++) {
            assertEquals(LookState.IDLE, said(s, SHELL));
            sleep();
        }
        assertEquals(0, s.stats().known(), "asked for nothing");
        assertEquals(0, s.stats().reads());
        await(s, SHELL, RegionSource.Failed.class);
        assertEquals(LookState.UNSUPPORTED, said(s, SHELL), "no look that paints the shell will be drawn");
        assertEquals(LookState.IDLE, said(s, FULL), "of the whole gun nothing is known yet");
        assertEquals(1, s.stats().known());
        Files.delete(dir.resolve("guns").resolve("mine.json"));
        reload();
        CountDownLatch go = new CountDownLatch(1);
        pack.fault = path -> {
            try {
                go.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        s.get(FULL);
        assertEquals(LookState.PREPARING, said(s, FULL), "another finish of its kind is to be drawn");
        go.countDown();
        await(s, FULL, RegionSource.Ready.class);
        assertEquals(LookState.IDLE, said(s, FULL), "its region is there, but nothing is under way for this finish");
    }

    /** Of a finish that was not read, as {@code FinishTextures.state} asks. */
    private static LookState said(RegionService s, String region) {
        return LookState.of(LookState.Read.NOT_YET, s.peek(region), LookState.Texture.NOT_YET, false);
    }

    /** What the region of one of {@link #guns} takes. */
    private long one() {
        RegionService s = service();
        await(s, guns(1).get(0), RegionSource.Ready.class);
        long bytes = s.othersBytes();
        assertEquals(models(s, guns(1).get(0)).main().heapBytes(), bytes);
        assertTrue(bytes > 11 * 256, "at least its texels: " + bytes);
        s.stop();
        return bytes;
    }

    @Test
    void whenTheyTakeTooMuchTheOnesNotAskedForTheLongestGo() {
        long one = one();
        List<String> g = guns(6);
        // room for four; those over three and a half go
        RegionService s = service(4 * one);
        for (int i = 0; i < 3; i++) {
            await(s, g.get(i), RegionSource.Ready.class);
            skipped.addAndGet(1_000);
        }
        assertEquals(3 * one, s.othersBytes());
        assertEquals(List.of(), s.makeRoom(() -> fail("asked what is drawn while there is room")));
        await(s, g.get(3), RegionSource.Ready.class);
        // all of them were asked for of late: none goes, and no more come
        assertEquals(List.of(), s.makeRoom(Set::of));
        assertEquals(4 * one, s.othersBytes());
        long reads = s.stats().reads();
        assertInstanceOf(RegionSource.Pending.class, s.get(g.get(4)));
        for (int i = 0; i < 40; i++) {
            assertInstanceOf(RegionSource.Pending.class, s.get(g.get(4)));
            assertEquals(List.of(), s.makeRoom(Set::of));
            sleep();
        }
        assertEquals(reads, s.stats().reads(), "not even read");
        assertEquals(1, warnings.size(), "said once: " + warnings);
        // a while later: the first is drawn still, the second was asked for again, so the third is the eldest
        skipped.addAndGet(RegionService.LATELY_MS + 5_000);
        s.get(g.get(1));
        s.get(g.get(4));
        assertEquals(List.of(g.get(2)), s.makeRoom(() -> Set.of(g.get(0))));
        assertNull(s.peek(g.get(2)));
        for (int i : new int[]{0, 1, 3}) {
            assertInstanceOf(RegionSource.Ready.class, s.peek(g.get(i)), "gun " + i);
        }
        await(s, g.get(4), RegionSource.Ready.class);
        assertEquals(4 * one, s.othersBytes());
        // the one let go comes back from the disk
        long generated = s.stats().generated();
        skipped.addAndGet(RegionService.LATELY_MS + 5_000);
        s.get(g.get(2));
        assertEquals(1, s.makeRoom(Set::of).size());
        await(s, g.get(2), RegionSource.Ready.class);
        assertEquals(generated, s.stats().generated());
        assertEquals(1, warnings.size(), warnings.toString());
        s.forgetOthers();
        assertEquals(0, s.othersBytes());
    }

    /** Read while there was room and waiting to be worked out when it is gone: those wait too. */
    @Test
    void whatIsReadAlreadyWaitsForRoomAsWell() throws InterruptedException {
        long one = one();
        List<String> g = guns(7).subList(1, 7);   // the first is on disk by now
        CountDownLatch go = new CountDownLatch(1);
        // the files are read once more by the thread that works the region out: it waits there
        pack.fault = path -> {
            if (!Thread.currentThread().getName().contains("-io")) {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            return null;
        };
        RegionService s = service(one);
        g.forEach(s::get);
        long until = System.currentTimeMillis() + 20_000;
        while (s.stats().reads() < 6 && System.currentTimeMillis() < until) {
            sleep();
        }
        assertEquals(6, s.stats().reads(), "all read while there is room");
        go.countDown();
        while (s.othersBytes() < one && System.currentTimeMillis() < until) {
            sleep();
        }
        Thread.sleep(300);
        g.forEach(s::get);
        assertTrue(s.othersBytes() >= one && s.othersBytes() <= RegionService.GENERATORS * one,
                "no more than were being worked out as it was spent: " + s.othersBytes() / one);
        long left = g.stream().filter(r -> s.peek(r) instanceof RegionSource.Pending).count();
        assertEquals(6 - s.othersBytes() / one, left);
    }

    /** All asked for at once: only what is under way as the bytes are spent still comes. */
    @Test
    void manyAskedForAtOnceComeInTurnsAndNeverFarOverWhatThereIs() {
        long one = one();
        List<String> g = guns(12);
        long most = 3 * one;
        RegionService s = service(most);
        List<String> left = new ArrayList<>(g);
        long until = System.currentTimeMillis() + 40_000;
        while (!left.isEmpty() && System.currentTimeMillis() < until) {
            left.removeIf(r -> s.get(r) instanceof RegionSource.Ready);
            long bytes = s.othersBytes();
            assertTrue(bytes <= most + (1 + RegionService.GENERATORS) * one, bytes + " of " + most);
            if (bytes >= most) {
                skipped.addAndGet(RegionService.LATELY_MS + 1);
                left.forEach(s::get);
                s.makeRoom(Set::of);
            }
            sleep();
        }
        assertEquals(List.of(), left, s.stats().toString());
        assertEquals(12, s.stats().generated() + s.stats().cached());
    }

    /** Asks for each as only carried, or held by others, until all are there. */
    private static void carry(RegionService s, List<String> bag) {
        long until = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < until) {
            boolean all = true;
            for (String r : bag) {
                all &= s.get(r, RegionService.Priority.PREDICT) instanceof RegionSource.Ready;
            }
            if (all) {
                return;
            }
            sleep();
        }
        fail(s.stats().toString());
    }

    /** What is only carried is asked for all along: the gun in the hand is not left waiting for it to be put away. */
    @Test
    void theGunInTheHandTakesTheRoomOfOneOnlyCarried() {
        long one = one();
        List<String> g = guns(6);
        String seen = g.get(0);   // on disk by now: there at once if it is let in
        List<String> bag = g.subList(1, 5);
        String hand = g.get(5);
        String shown = bag.get(1);
        RegionService s = service(4 * one);
        carry(s, bag);
        assertEquals(4 * one, s.othersBytes());
        List<String> gone = new ArrayList<>();
        long until = System.currentTimeMillis() + 20_000;
        while (!(s.get(hand, RegionService.Priority.HELD) instanceof RegionSource.Ready)
                && System.currentTimeMillis() < until) {
            s.get(seen);
            bag.forEach(r -> s.want(r, RegionService.Priority.PREDICT));
            gone.addAll(s.makeRoom(() -> Set.of(shown)));
            sleep();
        }
        assertInstanceOf(RegionSource.Ready.class, s.peek(hand), s.stats().toString());
        assertEquals(1, gone.size(), "just enough: " + gone);
        assertFalse(gone.contains(shown), "it is being drawn");
        long reads = s.stats().reads();
        long found = s.stats().generated() + s.stats().cached();
        for (int i = 0; i < 60; i++) {
            s.get(hand, RegionService.Priority.HELD);
            s.get(seen);
            bag.forEach(r -> s.want(r, RegionService.Priority.PREDICT));
            assertEquals(List.of(), s.makeRoom(() -> Set.of(shown)), "nothing is given up for one only seen or carried");
            sleep();
        }
        assertInstanceOf(RegionSource.Pending.class, s.peek(seen), "the room made was for the one in the hand");
        assertInstanceOf(RegionSource.Pending.class, s.peek(gone.get(0)), "and is not taken back");
        assertEquals(reads, s.stats().reads());
        assertEquals(found, s.stats().generated() + s.stats().cached());
        assertEquals(4 * one, s.othersBytes());
    }

    @Test
    void whatWasDrawnOfLateIsNotGivenUpForTheGunInTheHand() {
        long one = one();
        List<String> g = guns(4);
        List<String> bag = g.subList(0, 3);
        String hand = g.get(3);
        RegionService s = service(3 * one);
        bag.forEach(r -> await(s, r, RegionSource.Ready.class));
        for (int i = 0; i < 40; i++) {
            assertInstanceOf(RegionSource.Pending.class, s.get(hand, RegionService.Priority.HELD));
            bag.forEach(r -> s.want(r, RegionService.Priority.PREDICT));
            assertEquals(List.of(), s.makeRoom(Set::of));
            sleep();
        }
        skipped.addAndGet(RegionService.LATELY_MS + 1_000);
        s.get(hand, RegionService.Priority.HELD);
        bag.forEach(r -> s.want(r, RegionService.Priority.PREDICT));
        assertEquals(1, s.makeRoom(Set::of).size(), "carried still, but not drawn for a while");
        long until = System.currentTimeMillis() + 20_000;
        while (!(s.get(hand, RegionService.Priority.HELD) instanceof RegionSource.Ready)
                && System.currentTimeMillis() < until) {
            sleep();
        }
        assertInstanceOf(RegionSource.Ready.class, s.peek(hand));
    }

    /**
     * A gun in another's hand is asked for as being drawn only until its texture is composed: that it was on the screen
     * is told by what is painted on guns drawn just now.
     */
    @Test
    void whatWasOnTheScreenOfLateIsNotGivenUpForTheGunInTheHand() {
        long one = one();
        List<String> g = guns(4);
        List<String> bag = g.subList(0, 3);
        String hand = g.get(3);
        RegionService s = service(3 * one);
        bag.forEach(r -> await(s, r, RegionSource.Ready.class));   // the first of them asked for the longest ago
        skipped.addAndGet(RegionService.LATELY_MS + 1_000);
        bag.forEach(r -> s.want(r, RegionService.Priority.PREDICT));
        assertEquals(List.of(), s.makeRoom(() -> Set.of(bag.get(0))));
        skipped.addAndGet(2_000);
        bag.forEach(r -> s.want(r, RegionService.Priority.PREDICT));
        assertInstanceOf(RegionSource.Pending.class, s.get(hand, RegionService.Priority.HELD));
        assertEquals(List.of(bag.get(1)), s.makeRoom(Set::of), "the other two were not seen for longer");
        assertInstanceOf(RegionSource.Ready.class, s.peek(bag.get(0)));
    }

    /** The last of the room is for what is drawn: a gun carried or likely to come does not take it. */
    @Test
    void whatIsOnlyCarriedLeavesRoomForWhatIsDrawn() {
        long one = one();
        List<String> g = guns(6);
        RegionService s = service(4 * one + one / 4);   // an eighth of it is a little over a half of one
        carry(s, g.subList(0, 4));
        for (int i = 0; i < 40; i++) {
            assertInstanceOf(RegionSource.Pending.class, s.get(g.get(4), RegionService.Priority.PREDICT));
            sleep();
        }
        await(s, g.get(5), RegionSource.Ready.class);
        assertEquals(5 * one, s.othersBytes());
    }

    @Test
    void whatTheyMayTakeIsNoMoreThanAnEighthOfTheHeap() {
        assertEquals(RegionService.OTHERS_BYTES, RegionService.othersMost(8L << 30));
        assertEquals(128L << 20, RegionService.othersMost(1L << 30));
        assertEquals(RegionService.OTHERS_BYTES, RegionService.othersMost(Long.MAX_VALUE));
    }

    @Test
    void aNameThatIsNoneOfTheseIsNoRegion() {
        RegionNames names = RegionNames.read(new JsonObject(), f -> null);
        RegionNames.Target t = names.target(SHELL);
        assertEquals(new RegionNames.Target("pack:m4", GunSpec.Cover.SHELL, "pack:m4_display"), t);
        for (String bad : new String[]{"pack", "pack ", "pack shell pack:m4", "pack shell pack:m4 pack:m4 x",
                "pack half pack:m4 pack:m4", "pack shell pack:M4 pack:m4", "pack shell pack:m4 m4",
                "pack  shell pack:m4 pack:m4", "pack shell pack:m4 pack:" + "x".repeat(200), "ak47_full_12",
                " pack shell pack:m4 pack:m4", "pack shell pack:m4 "}) {
            assertNull(names.target(bad), bad);
        }
        assertFalse(names.names().contains(SHELL));
    }
}
