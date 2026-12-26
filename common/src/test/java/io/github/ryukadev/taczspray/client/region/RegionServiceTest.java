package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.client.RegionSource;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionLimits;
import io.github.ryukadev.taczspray.region.RegionWork;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The service's threads, cache and rules about what is kept, with a stand-in for the generator. */
class RegionServiceTest {
    private static final String AK = "ak47_full_12";
    private static final String M4 = "m4a1_full_12";
    private static final String M16 = "m16a1_full_12";

    @TempDir
    Path dir;
    private final List<RegionService> services = new ArrayList<>();
    private final ResourceEpoch epoch = new ResourceEpoch();
    /** Each gun's files: the texture's bytes stand for the gun (a change to them is a change to the files). */
    private final Map<String, byte[]> textures = new ConcurrentHashMap<>();
    /** Every gun's model file. */
    private volatile String geo = "{}";
    private volatile Function<String, RuntimeException> readFault = path -> null;
    private final AtomicInteger changed = new AtomicInteger();
    private final List<String> warnings = new ArrayList<>();
    /** Whether regions are worked out here. */
    private volatile boolean generates = true;

    @AfterEach
    void stop() throws InterruptedException {
        services.forEach(RegionService::stop);
        // a region still being written into the temporary folder would keep it from being deleted
        for (RegionService s : services) {
            assertTrue(s.awaitStopped(10_000), "the service's threads end once it is stopped");
        }
    }

    /** A gun's region, as if generated: a small one of its own; the AK has longer magazines. */
    private static RegionGenerator.Bins shipped(String gun) {
        return io.github.ryukadev.taczspray.region.SmallRegions.of(gun, gun.equals("ak47"));
    }

    private GunInputs.Files files() {
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                RuntimeException fault = readFault.apply(path);
                if (fault != null) {
                    throw fault;
                }
                if (path.startsWith("display/guns/")) {
                    String gun = path.substring("display/guns/".length(), path.length() - "_display.json".length());
                    return ("{\"model\":\"tacz:gun/" + gun + "_geo\",\"texture\":\"tacz:gun/uv/" + gun
                            + "\",\"lod\":{\"model\":\"tacz:gun/" + gun + "_geo\",\"texture\":\"tacz:gun/uv/" + gun
                            + "_lod\"}}").getBytes(StandardCharsets.UTF_8);
                }
                if (path.startsWith("geo_models/")) {
                    return geo.getBytes(StandardCharsets.UTF_8);
                }
                if (path.startsWith("textures/gun/uv/")) {
                    return textures.get(path.substring("textures/gun/uv/".length(), path.length() - 4));
                }
                return null;
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                return null;
            }
        };
    }

    private RegionService service(RegionService.Generator generator) throws IOException {
        RegionNames names = RegionNames.read(JsonParser.parseString(
                "{\"ak47\":{\"full\":\"" + AK + "\"},\"m4a1\":{\"full\":\"" + M4 + "\"},\"m16a1\":{\"full\":\"" + M16
                        + "\"}}").getAsJsonObject(), f -> null);
        RegionService s = new RegionService(new RegionService.Settings(files(), epoch, new RegionCache(dir, 1 << 30),
                GunSpec.shipped(), "1.2.0", names, generator, RegionService.Overrides.NONE,
                0,   // for guns the mod has no rules for: what those it has take is no matter
                new HeapWatch(), Runnable::run,
                new RegionService.Events() {
                    @Override
                    public void changed(String region) {
                        changed.incrementAndGet();
                    }

                    @Override
                    public void warn(String message) {
                        synchronized (warnings) {
                            warnings.add(message);
                        }
                    }
                }, System::currentTimeMillis, () -> generates));
        services.add(s);
        s.start();
        return s;
    }

    private static RegionSource.Result await(RegionService s, String region, Class<?> kind) {
        long until = System.currentTimeMillis() + 20_000;
        RegionSource.Result r;
        do {
            r = s.get(region);
            if (kind.isInstance(r)) {
                return r;
            }
            sleep(5);
        } while (System.currentTimeMillis() < until);
        StringBuilder dump = new StringBuilder(" stats " + s.stats());
        Thread.getAllStackTraces().forEach((t, st) -> {
            if (t.getName().startsWith("taczspray")) {
                dump.append("\n").append(t.getName()).append(' ').append(t.getState());
                for (int i = 0; i < Math.min(8, st.length); i++) {
                    dump.append("\n    ").append(st[i]);
                }
            }
        });
        fail(region + " is still " + r + ", not " + kind.getSimpleName() + dump);
        return r;
    }

    /** A texture of that size: the made-up regions are of a 16x8 one, and an 8x4 far one. */
    private static byte[] png(int width, int height) throws IOException {
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(width, height,
                java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", png);
        return png.toByteArray();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A generator that counts, and gives the gun's shipped region (passing its checkpoints as it goes). */
    private RegionService.Generator counting(AtomicInteger count) {
        return (in, cover, work) -> {
            count.incrementAndGet();
            work.add(RegionWork.Kind.SOLVE, 20_000);
            return shipped(in.gun());
        };
    }

    @Test
    void generatedOnceThenTakenFromTheCache() throws IOException {
        textures.put("ak47", new byte[]{1});
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        assertInstanceOf(RegionSource.Pending.class, a.get(AK));
        RegionSource.Ready ready = (RegionSource.Ready) await(a, AK, RegionSource.Ready.class);
        assertEquals(1, count.get());
        assertTrue(ready.models().painted() != ready.models().main(), "the longer magazines are joined on");
        assertEquals("tacz:textures/gun/uv/ak47.png", ready.models().texture(false),
                "the texture where TaCZ binds it, as the display names it");
        a.stop();
        RegionService b = service(counting(count));
        RegionSource.Ready cached = (RegionSource.Ready) await(b, AK, RegionSource.Ready.class);
        assertEquals(1, count.get(), "the second game takes it from the cache");
        assertEquals("tacz:textures/gun/uv/ak47.png", cached.models().texture(false),
                "named the same when taken from the cache");
        assertEquals(1, b.stats().cached());
    }

    @Test
    void aRefusalIsKeptAndNotGeneratedAgain() throws IOException {
        textures.put("ak47", new byte[]{2});
        AtomicInteger count = new AtomicInteger();
        RegionService.Generator refusing = (in, cover, work) -> {
            count.incrementAndGet();
            throw new BadModelException("no faces");
        };
        RegionService a = service(refusing);
        RegionSource.Failed failed = (RegionSource.Failed) await(a, AK, RegionSource.Failed.class);
        assertTrue(failed.cause().getMessage().contains("no faces"), failed.cause().getMessage());
        a.stop();
        RegionService b = service(refusing);
        await(b, AK, RegionSource.Failed.class);
        assertEquals(1, count.get());
    }

    @Test
    void whatTheResourcesWouldNotGiveIsTriedAgainAndNeverKept() throws IOException {
        textures.put("ak47", new byte[]{3});
        AtomicInteger faults = new AtomicInteger();
        readFault = path -> path.startsWith("textures/") && faults.incrementAndGet() <= 1
                ? new ResourceUnavailable(path, new IllegalStateException("zip file closed")) : null;
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        assertTrue(a.stats().unread() >= 1);
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.toString().endsWith(".failed")), "a read that failed is not kept");
        }
    }

    @Test
    void aFileMissingAsReadIsNotKept() throws IOException {
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));   // no texture for the gun
        await(a, AK, RegionSource.Failed.class);
        assertEquals(0, count.get());
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.toString().endsWith(".failed")));
        }
        // the resources change and the file is there: looked for again
        textures.put("ak47", new byte[]{4});
        reload();
        await(a, AK, RegionSource.Ready.class);
        // told just after it is there to be found
        long until = System.currentTimeMillis() + 10_000;
        while (changed.get() == 0 && System.currentTimeMillis() < until) {
            sleep(5);
        }
        assertEquals(1, changed.get(), "textures found to have no region are told it has one now");
    }

    @Test
    void aRegionForFilesPutBackMeanwhileIsNotReplacedByTheOldJob() throws IOException {
        textures.put("ak47", new byte[]{40});
        AtomicBoolean release = new AtomicBoolean();
        AtomicInteger count = new AtomicInteger();
        RegionService a = service((in, cover, work) -> {
            count.incrementAndGet();
            // the other files' region takes long and passes no checkpoint while it does
            while (in.texture()[0] == 41 && !release.get()) {
                sleep(1);
            }
            return shipped(in.gun());
        });
        RegionSource.Ready first = (RegionSource.Ready) await(a, AK, RegionSource.Ready.class);
        textures.put("ak47", new byte[]{41});
        reload();
        long until = System.currentTimeMillis() + 10_000;
        while (count.get() < 2 && System.currentTimeMillis() < until) {
            a.get(AK);
            sleep(5);
        }
        assertEquals(2, count.get(), "the other files are being generated");
        // a resource pack switched on and off again: the first files are back
        textures.put("ak47", new byte[]{40});
        reload();
        long reads = a.stats().reads();
        until = System.currentTimeMillis() + 10_000;
        while (a.stats().reads() == reads && System.currentTimeMillis() < until) {
            a.get(AK);
            sleep(5);
        }
        sleep(100);
        release.set(true);
        sleep(300);
        RegionSource.Ready now = (RegionSource.Ready) a.get(AK);
        assertTrue(now.models() == first.models(), "the region of the files there now stands");
        assertEquals(0, changed.get());
    }

    @Test
    void aCachedRegionThatDoesNotReadIsDroppedAndGeneratedAgain() throws IOException {
        textures.put("ak47", new byte[]{42});
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        a.stop();
        Path kept;
        try (var files = Files.list(dir)) {
            kept = files.filter(f -> f.toString().endsWith(".region")).findFirst().orElseThrow();
        }
        String key = kept.getFileName().toString().replace(".region", "");
        // a texel on no face is found when it is used, and said so; 2^27 of them on a texture of 16384 x 16384 are not
        // believed as they are unpacked
        for (int texels : new int[]{1, 1 << 27}) {
            short side = (short) (texels == 1 ? 16 : 16384);
            byte[] lie = java.nio.ByteBuffer.allocate(32).put("DSK1".getBytes(StandardCharsets.US_ASCII))
                    .putShort((short) 3).putShort(side).putShort(side).put((byte) 1).put((byte) 0)
                    .putFloat(1f).putShort((short) 0).putInt(texels).array();
            Files.write(kept, RegionCache.encode(key, new RegionGenerator.Bins(lie, null, null,
                    new LayoutKey.Keys("e".repeat(64), null))));
            int before = count.get();
            RegionService b = service(counting(count));
            await(b, AK, RegionSource.Ready.class);
            assertEquals(before + 1, count.get(), "generated again");
            b.stop();
            synchronized (warnings) {
                assertEquals(1, warnings.stream().filter(w -> w.contains("does not read")).count(), warnings.toString());
            }
        }
    }

    /** A model of one cube, so that a far model is one. */
    private static final String CUBE = """
            {"format_version": "1.12.0", "minecraft:geometry": [{
              "description": {"identifier": "geometry.x", "texture_width": 16, "texture_height": 16},
              "bones": [{"name": "body", "pivot": [0, 0, 0], "cubes": [
                {"origin": [0, 0, 0], "size": [2, 3, 4], "uv": {"north": {"uv": [0, 0], "uv_size": [2, 3]}}}]}]}]}
            """;

    /** Texels of a texture that is not the gun's, near or far, are not its region: dropped, and made again. */
    @Test
    void aCachedRegionOfATextureOfAnotherSizeIsDroppedAndGeneratedAgain() throws IOException {
        geo = CUBE;
        textures.put("ak47", png(16, 8));
        textures.put("ak47_lod", png(8, 4));
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        a.stop();
        Path kept;
        try (var files = Files.list(dir)) {
            kept = files.filter(f -> f.toString().endsWith(".region")).findFirst().orElseThrow();
        }
        String key = kept.getFileName().toString().replace(".region", "");
        RegionGenerator.Bins good = shipped("ak47");
        int made = 1;
        for (RegionGenerator.Bins odd : List.of(
                new RegionGenerator.Bins(sized(good.main(), 16, 16), good.lod(), null, good.layout()),
                new RegionGenerator.Bins(good.main(), sized(good.lod(), 8, 8), null, good.layout()))) {
            Files.write(kept, RegionCache.encode(key, odd));
            RegionService b = service(counting(count));
            RegionSource.Ready ready = (RegionSource.Ready) await(b, AK, RegionSource.Ready.class);
            assertEquals(++made, count.get(), "generated again");
            assertEquals(8, ready.models().main().height);
            assertEquals(4, ready.models().lod().height);
            b.stop();
        }
        // and texels of a far texture the gun does not have
        textures.remove("ak47_lod");
        RegionService c = service(counting(new AtomicInteger()));
        RegionSource.Failed none = (RegionSource.Failed) await(c, AK, RegionSource.Failed.class);
        assertTrue(none.cause().getMessage().contains("texture"), none.cause().getMessage());
    }

    /** The same texels, said to be of a texture of that size. */
    private static byte[] sized(byte[] texels, int width, int height) {
        byte[] b = texels.clone();
        java.nio.ByteBuffer.wrap(b).putShort(6, (short) width).putShort(8, (short) height);
        return b;
    }

    /** Each part within what one marking may paint, and together more than a region has. */
    @Test
    void moreTexelsThanARegionHasAreNotOne() throws IOException {
        byte[] near = many(2048, 1 << 21);
        byte[] far = many(1024, 1 << 20);
        LayoutKey.Keys keys = new LayoutKey.Keys("e".repeat(64), null);
        RegionService.Textures any = new RegionService.Textures("a", "b", null, null);
        assertEquals(1 << 21, RegionService.models(new RegionGenerator.Bins(near, far, null, keys), GunSpec.Cover.FULL,
                any).main().count);
        byte[] mags = many(2048, 1);
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> RegionService.models(
                new RegionGenerator.Bins(near, far, mags, keys), GunSpec.Cover.FULL, any));
        assertTrue(e.getMessage().contains("more than a region has"), e.getMessage());
    }

    /** What the three files say of themselves is looked at first, before anything is made of one. */
    @Test
    void theHeadsAreHeldToTheGunBeforeAnythingIsMadeOfThem() throws IOException {
        LayoutKey.Keys keys = new LayoutKey.Keys("e".repeat(64), null);
        byte[] near = many(16, 1);
        java.nio.ByteBuffer.wrap(near).putFloat(22, Float.NaN);
        RegionService.Textures of = RegionService.Textures.of("a", png(16, 16), "b", png(8, 8));
        for (byte[] far : new byte[][]{many(32, 1), many(2048, RegionLimits.TEXELS)}) {
            IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> RegionService.models(
                    new RegionGenerator.Bins(near, far, far, keys), GunSpec.Cover.FULL, of));
            assertTrue(e.getMessage().contains(far.length < 1000 ? "a 32x32 far one" : "more than a region has"),
                    e.getMessage());
        }
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> RegionService.models(
                new RegionGenerator.Bins(near, null, null, keys), GunSpec.Cover.FULL, of));
        assertTrue(e.getMessage().contains("face 0"), e.getMessage());
        e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> RegionService.models(
                new RegionGenerator.Bins(new byte[3], null, null, keys), GunSpec.Cover.FULL, of));
        assertTrue(e.getMessage().contains("cut short"), e.getMessage());
    }

    /** So many texels in the order of their places on a square texture, on one face over all of it. */
    private static byte[] many(int side, int count) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(22 + 53 + count * 10);
        b.put("DSK1".getBytes(StandardCharsets.US_ASCII)).putShort((short) 3).putShort((short) side)
                .putShort((short) side).put((byte) 1).put((byte) 0).putFloat(1f).putShort((short) 1).putInt(count);
        for (float v : new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, side, side}) {
            b.putFloat(v);
        }
        b.put((byte) 2);
        for (int k = 0; k < count; k++) {
            b.putShort((short) (k % side)).putShort((short) (k / side)).putShort((short) 0).putShort((short) -1)
                    .put((byte) 0).put((byte) 0);
        }
        return b.array();
    }

    /**
     * A region kept with layout keys of another version is the same region: only its keys are worked out again, from
     * the gun's files, and it is kept with them; it is not generated again.
     */
    @Test
    void aRegionKeptWithOlderKeysHasOnlyItsKeysWorkedOutAgain() throws IOException {
        geo = CUBE;
        textures.put("ak47", png(16, 8));
        textures.put("ak47_lod", png(8, 4));
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        a.stop();
        Path kept;
        try (var files = Files.list(dir)) {
            kept = files.filter(f -> f.toString().endsWith(".region")).findFirst().orElseThrow();
        }
        String key = kept.getFileName().toString().replace(".region", "");
        RegionGenerator.Bins region = shipped("ak47");
        Files.write(kept, RegionCache.encode(key, region, LayoutKey.VERSION - 1));

        RegionService b = service(counting(count));
        RegionSource.Ready ready = (RegionSource.Ready) await(b, AK, RegionSource.Ready.class);
        assertEquals(1, count.get(), "not generated again");
        assertEquals(0, b.stats().generated());
        assertEquals(1, b.stats().rekeyed());
        LayoutKey.Keys keys = LayoutKey.of(GunInputs.read("ak47", files()));
        assertEquals(keys, ready.models().layout(), "the keys of the files, worked out afresh");
        assertEquals(keys, new RegionCache(dir, 1 << 30).get(key).layout(), "and kept with them");
        RegionService c = service(counting(count));
        await(c, AK, RegionSource.Ready.class);
        assertEquals(0, c.stats().rekeyed(), "once kept so, read as it is");
        assertEquals(1, count.get());
    }

    /**
     * The same where the old region comes to the cache after the files were looked for and before the region is
     * generated (another job for the same files kept it meanwhile): the generating thread works out only the keys.
     */
    @Test
    void aRegionKeptWithOlderKeysMeanwhileHasOnlyItsKeysWorkedOutAgain() throws IOException {
        geo = CUBE;
        textures.put("ak47", png(16, 8));
        textures.put("ak47_lod", png(8, 4));
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        a.stop();
        Path kept;
        try (var files = Files.list(dir)) {
            kept = files.filter(f -> f.toString().endsWith(".region")).findFirst().orElseThrow();
        }
        String key = kept.getFileName().toString().replace(".region", "");
        Files.delete(kept);

        // wanted while both threads have a region each: looked for, not found, and left waiting for one of them
        textures.put("m4a1", new byte[]{43});
        textures.put("m16a1", new byte[]{44});
        AtomicInteger busy = new AtomicInteger();
        AtomicBoolean release = new AtomicBoolean();
        RegionService b = service((in, cover, work) -> {
            if (in.gun().equals("ak47")) {
                return counting(count).generate(in, cover, work);
            }
            busy.incrementAndGet();
            while (!release.get()) {
                sleep(1);
            }
            return shipped(in.gun());
        });
        b.want(M4, RegionService.Priority.DRAWN);
        b.want(M16, RegionService.Priority.DRAWN);
        long until = System.currentTimeMillis() + 20_000;
        while (!(busy.get() == 1 && b.stats().reads() == 2 && b.stats().waiting() == 0)) {
            assertTrue(System.currentTimeMillis() < until, "both threads have a region: " + b.stats());
            sleep(5);
        }
        b.want(AK, RegionService.Priority.PREDICT);
        while (!(b.stats().reads() == 3 && b.stats().waiting() == 1)) {
            assertTrue(System.currentTimeMillis() < until, "the region waits to be generated: " + b.stats());
            sleep(5);
        }
        assertEquals(0, b.stats().cached());
        Files.write(kept, RegionCache.encode(key, shipped("ak47"), LayoutKey.VERSION - 1));
        release.set(true);
        RegionSource.Ready ready = (RegionSource.Ready) await(b, AK, RegionSource.Ready.class);
        assertEquals(1, count.get(), "not generated again");
        assertEquals(1, b.stats().rekeyed());
        LayoutKey.Keys keys = LayoutKey.of(GunInputs.read("ak47", files()));
        assertEquals(keys, ready.models().layout());
        assertEquals(keys, new RegionCache(dir, 1 << 30).get(key).layout(), "and kept with them");
    }

    @Test
    void aReadThatAReloadCutAcrossIsReadAgain() throws IOException {
        textures.put("ak47", new byte[]{5});
        AtomicBoolean once = new AtomicBoolean();
        readFault = path -> {
            if (path.startsWith("geo_models/") && once.compareAndSet(false, true)) {
                epoch.reloadBegins();   // the packs close under the read; it finishes before the new are in place
                new Thread(() -> {
                    sleep(100);
                    epoch.swapped();
                    epoch.reloadDone();
                }).start();
            }
            return null;
        };
        RegionService a = service(counting(new AtomicInteger()));
        await(a, AK, RegionSource.Ready.class);
        assertTrue(a.stats().readsAgain() >= 1, "read again: " + a.stats());
    }

    private void reload() {
        epoch.reloadBegins();
        epoch.swapped();
        epoch.reloadDone();
    }

    @Test
    void theSameFilesAfterAReloadAreNotGeneratedAgain() throws IOException {
        textures.put("ak47", new byte[]{6});
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        reload();
        // served as it was while it is looked for again
        assertInstanceOf(RegionSource.Ready.class, a.get(AK));
        long reads = a.stats().reads();
        long until = System.currentTimeMillis() + 10_000;
        while (a.stats().reads() == reads && System.currentTimeMillis() < until) {
            a.get(AK);
            sleep(5);
        }
        sleep(100);
        assertEquals(1, count.get());
        assertEquals(0, changed.get());
    }

    @Test
    void otherFilesAfterAReloadAreGeneratedAndTheTexturesTold() throws IOException {
        textures.put("ak47", new byte[]{7});
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        textures.put("ak47", new byte[]{8});
        reload();
        long until = System.currentTimeMillis() + 10_000;
        while (changed.get() == 0 && System.currentTimeMillis() < until) {
            a.get(AK);
            sleep(5);
        }
        assertEquals(2, count.get());
        assertEquals(1, changed.get());
    }

    @Test
    void oneMoreWantedIsGeneratedFirstAndTheOtherKept() throws IOException {
        textures.put("ak47", new byte[]{9});
        textures.put("m4a1", new byte[]{10});
        AtomicBoolean release = new AtomicBoolean();
        AtomicInteger akStarts = new AtomicInteger();
        RegionService a = service((in, cover, work) -> {
            if (in.gun().equals("ak47")) {
                akStarts.incrementAndGet();
                while (!release.get()) {
                    work.add(RegionWork.Kind.SOLVE, 20_000);   // a checkpoint each time
                    sleep(1);
                }
            }
            return shipped(in.gun());
        });
        a.want(AK, RegionService.Priority.PREDICT);
        long until = System.currentTimeMillis() + 10_000;
        while (akStarts.get() == 0 && System.currentTimeMillis() < until) {
            sleep(5);
        }
        a.want(M4, RegionService.Priority.REVEAL);
        await(a, M4, RegionSource.Ready.class);
        assertInstanceOf(RegionSource.Pending.class, a.get(AK));
        release.set(true);
        await(a, AK, RegionSource.Ready.class);
        assertEquals(1, akStarts.get(), "it waited at its checkpoint and went on, not over again");
    }

    @Test
    void generatingWaitsOutAReload() throws IOException {
        textures.put("ak47", new byte[]{11});
        AtomicInteger passes = new AtomicInteger();
        AtomicBoolean done = new AtomicBoolean();
        RegionService a = service((in, cover, work) -> {
            for (int i = 0; i < 40; i++) {
                work.add(RegionWork.Kind.SOLVE, 20_000);
                passes.incrementAndGet();
                sleep(1);
            }
            done.set(true);
            return shipped(in.gun());
        });
        a.get(AK);
        long until = System.currentTimeMillis() + 10_000;
        while (passes.get() < 3 && System.currentTimeMillis() < until) {
            sleep(1);
        }
        epoch.reloadBegins();
        epoch.swapped();
        int at = passes.get();
        sleep(300);
        assertTrue(passes.get() <= at + 1, "went on during the reload: " + at + " -> " + passes.get());
        assertFalse(done.get());
        epoch.reloadDone();
        await(a, AK, RegionSource.Ready.class);
    }

    @Test
    void stoppedNothingMoreIsGeneratedOrKept() throws IOException {
        textures.put("ak47", new byte[]{12});
        AtomicBoolean started = new AtomicBoolean();
        RegionService a = service((in, cover, work) -> {
            started.set(true);
            for (int i = 0; i < 10_000; i++) {
                work.add(RegionWork.Kind.SOLVE, 20_000);
                sleep(1);
            }
            return shipped(in.gun());
        });
        a.get(AK);
        long until = System.currentTimeMillis() + 10_000;
        while (!started.get() && System.currentTimeMillis() < until) {
            sleep(5);
        }
        a.stop();
        sleep(300);
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.toString().endsWith(".region") || f.toString().endsWith(".failed")));
        }
        assertEquals(0, a.stats().generated());
    }

    @Test
    void whileBeingGeneratedTheFilesAreNotReadAgainEachFrame() throws IOException {
        textures.put("ak47", new byte[]{13});
        AtomicBoolean release = new AtomicBoolean();
        RegionService a = service((in, cover, work) -> {
            while (!release.get()) {
                work.add(RegionWork.Kind.SOLVE, 20_000);
                sleep(1);
            }
            return shipped(in.gun());
        });
        for (int i = 0; i < 200; i++) {
            assertInstanceOf(RegionSource.Pending.class, a.get(AK));
            sleep(2);
        }
        assertEquals(1, a.stats().reads(), "looked for once in this epoch");
        release.set(true);
        await(a, AK, RegionSource.Ready.class);
    }

    @Test
    void anotherWorldsWishesAreForgotten() throws IOException {
        textures.put("ak47", new byte[]{14});
        AtomicBoolean release = new AtomicBoolean();
        AtomicInteger starts = new AtomicInteger();
        RegionService a = service((in, cover, work) -> {
            if (!in.gun().equals("ak47")) {
                return shipped(in.gun());
            }
            starts.incrementAndGet();
            while (!release.get()) {
                work.add(RegionWork.Kind.SOLVE, 20_000);
                sleep(1);
            }
            return shipped(in.gun());
        });
        a.want(AK, RegionService.Priority.PREDICT);
        long until = System.currentTimeMillis() + 10_000;
        while (starts.get() == 0 && System.currentTimeMillis() < until) {
            sleep(5);
        }
        a.forgetWishes();
        a.want(M4, RegionService.Priority.PREDICT);
        textures.put("m4a1", new byte[]{15});
        await(a, M4, RegionSource.Ready.class);
        release.set(true);
    }

    /** Turned off, only what is kept is to be had: said once, and nothing written that would outlast it. */
    @Test
    void whereNoneIsWorkedOutOnlyTheKeptAreToBeHad() throws IOException {
        textures.put("ak47", new byte[]{31});
        textures.put("m4a1", new byte[]{32});
        textures.put("m16a1", new byte[]{33});
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        await(a, AK, RegionSource.Ready.class);
        a.stop();
        generates = false;
        RegionService b = service(counting(count));
        await(b, AK, RegionSource.Ready.class);
        await(b, M4, RegionSource.Failed.class);
        await(b, M16, RegionSource.Failed.class);
        assertEquals(1, count.get());
        synchronized (warnings) {
            assertEquals(1, warnings.stream().filter(w -> w.contains("turned off")).count(), warnings.toString());
        }
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.toString().endsWith(".failed")), "not a refusal of the files");
        }
        generates = true;
        await(service(counting(count)), M4, RegionSource.Ready.class);
    }

    @Test
    void noRegionByThatNameFails() throws IOException {
        RegionService a = service(counting(new AtomicInteger()));
        assertInstanceOf(RegionSource.Failed.class, a.get("nothing_full"));
    }

    @Test
    void lookingAtARegionDoesNotAskForIt() throws IOException {
        textures.put("ak47", new byte[]{21});
        AtomicInteger count = new AtomicInteger();
        RegionService a = service(counting(count));
        assertNull(a.peek(AK));
        assertEquals(-1, a.foundAt(AK));
        sleep(100);
        assertNull(a.peek(AK));
        assertEquals(0, count.get());
        assertEquals(0, a.stats().known());
        assertInstanceOf(RegionSource.Failed.class, a.peek("nothing_full"));
        long before = System.nanoTime();
        assertInstanceOf(RegionSource.Pending.class, a.get(AK));
        await(a, AK, RegionSource.Ready.class);
        assertInstanceOf(RegionSource.Ready.class, a.peek(AK));
        long found = a.foundAt(AK);
        assertTrue(found >= before && found <= System.nanoTime(), "found while it was waited for");
        // another world's wishes forgotten, what was found stays, and one only asked for is asked for no more
        a.forgetWishes();
        assertInstanceOf(RegionSource.Ready.class, a.peek(AK));
        assertEquals(found, a.foundAt(AK));
    }

    @Test
    void lookingAtARegionBeingWorkedOutKeepsNoWishForIt() throws IOException {
        textures.put("ak47", new byte[]{22});
        AtomicBoolean release = new AtomicBoolean();
        RegionService a = service((in, cover, work) -> {
            while (!release.get()) {
                work.add(RegionWork.Kind.SOLVE, 20_000);
                sleep(1);
            }
            return shipped(in.gun());
        });
        assertInstanceOf(RegionSource.Pending.class, a.get(AK));
        assertInstanceOf(RegionSource.Pending.class, a.peek(AK));
        a.forgetWishes();
        assertNull(a.peek(AK), "asked for by nobody any more");
        assertNull(a.peek(AK), "nor by having been looked at");
        release.set(true);
    }
}
