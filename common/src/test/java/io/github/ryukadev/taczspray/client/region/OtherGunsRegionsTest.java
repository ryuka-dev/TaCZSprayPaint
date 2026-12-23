package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.client.RegionSource;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.PackGuns;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
    private final List<String> warnings = java.util.Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    void stop() throws InterruptedException {
        services.forEach(RegionService::stop);
        for (RegionService s : services) {
            assertTrue(s.awaitStopped(10_000), "the service's threads end once it is stopped");
        }
    }

    private RegionService service() {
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
        RegionService s = new RegionService(new RegionService.Settings(pack, epoch,
                new RegionCache(dir.resolve("cache"), 1 << 30), GunSpec.shipped(), "1.2.0",
                RegionNames.read(JsonParser.parseString("{\"tacz:ak47\": {\"full\": \"ak47_full\"}}").getAsJsonObject(),
                        f -> null), (in, cover, work) -> {
                    throw new AssertionError("a gun the mod has no rules for, worked out by them");
                }, overrides::of, new HeapWatch(), Runnable::run, events,
                () -> System.currentTimeMillis() + skipped.get(), () -> true));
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
        assertTrue(warnings.get(0).contains("pack:m4") && warnings.get(0).contains("receiver"), warnings.get(0));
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
