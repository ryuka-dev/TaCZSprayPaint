package io.github.ryukadev.taczspray.client.region;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.client.RegionSource;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.PackGuns;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionWork;
import io.github.ryukadev.taczspray.region.SmallRegions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** Baking a pack's regions into the file it ships with, and what a player's game then makes of the file. */
class RegionBakeTest {
    /** Two guns the mod has rules for, whose regions a stand-in makes. */
    private static final RegionNames NAMES = RegionNames.read(JsonParser.parseString(
            "{\"ak47\":{\"full\":\"ak47_full\"},\"m4a1\":{\"full\":\"m4a1_full\"}}").getAsJsonObject(), f -> null);
    private static final long ROOMY = 8L << 30;

    @TempDir
    Path dir;
    private final ResourceEpoch epoch = new ResourceEpoch();
    private final AtomicLong index = new AtomicLong();
    private final PackGuns.Pack pack = new PackGuns.Pack();
    /** The guns there are, each with its display file. */
    private final Map<String, String> guns = new TreeMap<>();
    private final List<String> said = Collections.synchronizedList(new ArrayList<>());
    private final List<RegionService> services = new ArrayList<>();
    private final AtomicInteger made = new AtomicInteger();
    private RegionService.Generator generator = (in, cover, work) -> SmallRegions.of(in.gun(), false);
    private HeapWatch heap = new HeapWatch();
    private java.util.function.Consumer<Thread> starts = Thread::start;
    private String release = "1.2.0";
    private RegionNames names = NAMES;
    /** Whether the game works regions out as they are asked for. */
    private volatile boolean generates = true;
    /** Done once, as the game is asked whether it does. */
    private final java.util.concurrent.atomic.AtomicReference<Runnable> asGenerates =
            new java.util.concurrent.atomic.AtomicReference<>();

    @BeforeEach
    void pack() throws IOException {
        for (String gun : List.of("ak47", "m4a1")) {
            pack.put("tacz:display/guns/" + gun + "_display.json", "{\"model\":\"tacz:gun/" + gun
                    + "_geo\",\"texture\":\"tacz:gun/uv/" + gun + "\",\"lod\":{\"model\":\"tacz:gun/" + gun
                    + "_geo\",\"texture\":\"tacz:gun/uv/" + gun + "_lod\"}}");
            pack.put("tacz:geo_models/gun/" + gun + "_geo.json", PackGuns.model("body - 20"));
            pack.put("tacz:textures/gun/uv/" + gun + ".png", png(16, 8));
            pack.put("tacz:textures/gun/uv/" + gun + "_lod.png", png(8, 4));
            guns.put("tacz:" + gun, "tacz:" + gun + "_display");
        }
        other("m4", 12);
        other("m5", 14);
        other("m6", 16);
        // no texture of it is there
        other("bare", 12);
        pack.files.remove("pack:textures/gun/uv/bare.png");
        // painted nowhere: its texture is clear
        other("clear", 12);
        pack.put("pack:textures/gun/uv/clear.png", png(256, 256));
    }

    @AfterEach
    void stop() throws InterruptedException {
        services.forEach(RegionService::stop);
        for (RegionService s : services) {
            assertTrue(s.awaitStopped(10_000));
        }
    }

    private void other(String name, int barrel) {
        pack.files.putAll(PackGuns.gun(name, PackGuns.model("root - 0", "body root 20", "stock root 10",
                "barrel root " + barrel)).files);
        guns.put("pack:" + name, "pack:" + name + "_display");
    }

    private static byte[] png(int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    private Path file() {
        return dir.resolve("config/" + BakedRegions.NAME);
    }

    private Path report() {
        return dir.resolve("cache/baked-regions.txt");
    }

    private RegionCache own() {
        return new RegionCache(dir.resolve("cache/regions"), 1 << 30);
    }

    private RegionCache work() {
        return new RegionCache(dir.resolve("cache/baking"), Long.MAX_VALUE);
    }

    private OverrideFiles overrides() {
        return new OverrideFiles(dir.resolve("config/guns"), RegionBakeTest::known, epoch::now, said::add);
    }

    private static boolean known(String gun) {
        return Set.of("tacz:ak47", "tacz:m4a1", "tacz:later", "tacz:named", "tacz:drawn", "tacz:broken").contains(gun);
    }

    private RegionService.Settings regions(RegionStore cache, OverrideFiles overrides) {
        return new RegionService.Settings(pack, epoch, cache, GunSpec.shipped(), release, names, (in, cover, work) -> {
            made.incrementAndGet();
            return generator.generate(in, cover, work);
        }, overrides::of, Long.MAX_VALUE / 2, heap, Runnable::run, new RegionService.Events() {
            @Override
            public void changed(String region) {
            }

            @Override
            public void warn(String message) {
                said.add(message);
            }
        }, System::currentTimeMillis, () -> {
            Runnable first = asGenerates.getAndSet(null);
            if (first != null) {
                first.run();
            }
            return generates;
        });
    }

    private RegionBake baker() {
        return baker(overrides());
    }

    private RegionBake baker(OverrideFiles overrides) {
        RegionService.Settings r = regions(own(), overrides);
        return baker(overrides, new RegionService(r), new BakedRegions(file(), BakedRegions.versions(release),
                said::add));
    }

    /** @param room the game's own, which has what is baked of {@code file} */
    private RegionBake baker(OverrideFiles overrides, RegionService room, BakedRegions file) {
        RegionService.Settings r = regions(own(), overrides);
        return new RegionBake(new RegionBake.Settings(r, room, own(), work(),
                new RegionBake.Resources() {
                    @Override
                    public List<String> displays() {
                        return pack.files.keySet().stream().filter(f -> f.contains(":display/guns/"))
                                .map(f -> f.replace("display/guns/", "").replace(".json", "")).toList();
                    }

                    @Override
                    public List<String> packs(String file) {
                        return file.equals("pack:textures/gun/uv/m4.png") ? List.of("guns.zip", "file/Shiny")
                                : file.startsWith("moves:") ? List.of("guns.zip", "file/Livelier") : List.of("x");
                    }
                }, index::get, RegionBakeTest::known, overrides::stale, dir.resolve("config/guns"), file, report(),
                dir, "taczspray 1, TaCZ 2", said::add, said::add), 8, ROOMY, t -> starts.accept(t));
    }

    private RegionBake.Request all(int threads) {
        return new RegionBake.Request(guns, false, threads);
    }

    private RegionBake.Outcome bake(int threads) {
        return baker().bakeNow(all(threads));
    }

    private boolean told(String what) {
        synchronized (said) {
            return said.stream().anyMatch(l -> l.contains(what));
        }
    }

    private void reload() {
        epoch.reloadBegins();
        epoch.swapped();
        epoch.reloadDone();
    }

    /** A player's game with the file and nothing worked out yet. */
    private RegionService player(String folder) {
        RegionService s = new RegionService(regions(new LayeredCache(new BakedRegions(file(),
                BakedRegions.versions(release), said::add), new RegionCache(dir.resolve(folder), 1 << 30)),
                overrides()));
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
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        } while (System.currentTimeMillis() < until);
        return fail(region + " is still " + r + "; " + s.stats());
    }

    /** With the file and an empty cache of their own, a player's game works nothing out. */
    @Test
    void aPlayersGameWorksOutNothingOfWhatWasBaked() throws IOException {
        RegionBake.Outcome o = bake(2);
        assertNull(o.stopped(), said.toString());
        assertEquals(0, o.leftOut());
        // two of the mod's, and shell and full of three others; and of the clear one, that it has none
        assertEquals(8, o.regions());
        assertEquals(2, o.refusals());
        made.set(0);
        RegionService s = player("player");
        for (String region : List.of("ak47_full", "m4a1_full")) {
            await(s, region, RegionSource.Ready.class);
        }
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            for (String gun : List.of("m4", "m5", "m6")) {
                await(s, RegionNames.other("pack:" + gun, "pack:" + gun + "_display", cover), RegionSource.Ready.class);
            }
            await(s, RegionNames.other("pack:clear", "pack:clear_display", cover), RegionSource.Failed.class);
        }
        RegionService.Stats stats = s.stats();
        assertEquals(8, stats.shipped());
        assertEquals(0, stats.cached());
        assertEquals(0, stats.generated());
        assertEquals(0, stats.refused(), "the refusals are shipped too");
        assertEquals(0, made.get());
        assertEquals(0, files("player"), "nothing copied");
        // a pack over one gun's texture: that gun alone is worked out here
        pack.put("tacz:textures/gun/uv/ak47.png", concat(png(16, 8), new byte[]{0}));
        RegionService changed = player("other");
        await(changed, "ak47_full", RegionSource.Ready.class);
        await(changed, "m4a1_full", RegionSource.Ready.class);
        assertEquals(1, changed.stats().generated());
        assertEquals(1, changed.stats().shipped());
    }

    /** The game that baked has what was baked at once, and once more after the next bake of changed guns. */
    @Test
    void theGameThatBakedUsesItWithoutARestart() throws IOException {
        generates = false;   // so what it has can only be of the file
        OverrideFiles overrides = overrides();
        BakedRegions shipped = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        RegionService s = new RegionService(regions(new LayeredCache(shipped,
                new RegionCache(dir.resolve("player"), 1 << 30)), overrides));
        services.add(s);
        s.start();
        await(s, "ak47_full", RegionSource.Failed.class);
        assertNull(baker(overrides, s, shipped).bakeNow(all(2)).stopped(), said.toString());
        assertTrue(told("This game uses it from now on."), said.toString());
        await(s, "ak47_full", RegionSource.Ready.class);
        await(s, "m4a1_full", RegionSource.Ready.class);
        assertEquals(2, s.stats().shipped());
        assertEquals(10, shipped.state().entries());
        pack.put("tacz:textures/gun/uv/ak47.png", concat(png(16, 8), new byte[]{0}));
        reload();
        await(s, "ak47_full", RegionSource.Failed.class);
        assertNull(baker(overrides, s, shipped).bakeNow(all(2)).stopped(), said.toString());
        await(s, "ak47_full", RegionSource.Ready.class);
        assertEquals(0, s.stats().generated());
        assertEquals(0, files("player"));
        assertFalse(told("restart"), said.toString());
    }

    /** The file is there just as a gun is found to be in none: after the asking, before that is written down. */
    @Test
    void aBakeThatEndsWhileAGunIsLookedForIsNotMissed() throws IOException {
        generates = false;
        OverrideFiles overrides = overrides();
        BakedRegions shipped = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        RegionService s = new RegionService(regions(new LayeredCache(shipped,
                new RegionCache(dir.resolve("player"), 1 << 30)), overrides));
        services.add(s);
        asGenerates.set(() -> assertNull(baker(overrides, s, shipped).bakeNow(all(1)).stopped(), said.toString()));
        s.start();
        await(s, "ak47_full", RegionSource.Ready.class);
        assertEquals(1, s.stats().shipped());
    }

    /** One the file before said has none, and this one has. */
    @Test
    void aGunRefusedByTheFileBeforeIsLookedForAgain() throws IOException {
        OverrideFiles overrides = overrides();
        generator = (in, cover, work) -> {
            throw new io.github.ryukadev.taczspray.region.BadModelException("no");
        };
        BakedRegions shipped = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        RegionService s = new RegionService(regions(new LayeredCache(shipped,
                new RegionCache(dir.resolve("player"), 1 << 30)), overrides));
        services.add(s);
        s.start();
        assertNull(baker(overrides, s, shipped).bakeNow(all(1)).stopped(), said.toString());
        await(s, "ak47_full", RegionSource.Failed.class);
        generator = (in, cover, work) -> SmallRegions.of(in.gun(), false);
        for (String kept : List.of("cache/regions", "cache/baking")) {
            try (var files = Files.walk(dir.resolve(kept))) {
                for (Path f : files.filter(Files::isRegularFile).toList()) {
                    Files.delete(f);
                }
            }
        }
        assertNull(baker(overrides, s, shipped).bakeNow(all(1)).stopped(), said.toString());
        await(s, "ak47_full", RegionSource.Ready.class);
    }

    private RegionBake.Request without(String... namespaces) {
        return new RegionBake.Request(guns, Set.of("pack:nodisplay", "third:nodisplay"), false, 2, Set.of(namespaces));
    }

    private String reportNow() throws IOException {
        return Files.readString(report()).replace("\r\n", "\n");
    }

    /**
     * What may not be shared is left out by its namespace: guns of it, and those of others that have a model, a texture
     * or the display file of it; and nothing the report says of the files the bake was made of is of them.
     */
    @Test
    void whatIsOfANamespaceLeftOutIsNotInTheFile() throws IOException {
        for (String gun : List.of("own", "borrows", "drawn")) {
            pack.files.putAll(PackGuns.gun(gun, PackGuns.model("root - 0", "body root 20", "stock root 10",
                    "barrel root 13")).files);
        }
        // one all of the pack left out, one with a texture of it, and one that only names a display of it
        for (String file : List.of("display/guns/own_display.json", "geo_models/gun/own_geo.json",
                "textures/gun/uv/own.png", "textures/gun/uv/borrows.png", "display/guns/drawn_display.json")) {
            pack.files.put("third:" + file, pack.files.remove("pack:" + file));
        }
        for (String gun : List.of("own", "borrows")) {
            String display = (gun.equals("own") ? "third" : "pack") + ":display/guns/" + gun + "_display.json";
            String text = new String(pack.files.get(display), java.nio.charset.StandardCharsets.UTF_8);
            pack.put(display, text.replace("pack:gun/uv/" + gun, "third:gun/uv/" + gun)
                    .replace("pack:gun/own_geo", "third:gun/own_geo"));
        }
        guns.put("third:own", "third:own_display");
        guns.put("pack:borrows", "pack:borrows_display");
        guns.put("pack:drawn", "third:drawn_display");
        RegionBake.Outcome all = bake(2);
        assertNull(all.stopped(), said.toString());
        assertEquals(0, all.leftOut());
        assertEquals(14, all.regions(), said.toString());
        long worked = files("cache/baking");

        RegionBake.Outcome o = baker().bakeNow(without("third"));
        assertNull(o.stopped(), said.toString());
        assertEquals(8, o.regions());
        assertEquals(0, o.leftOut(), "it is as it was asked for");
        BakedRegions file = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        assertEquals(List.of(), file.slots().values().stream().map(BakedRegions.Slot::name)
                .filter(n -> n.contains("own") || n.contains("borrows") || n.contains("drawn")).toList());
        assertEquals("taczspray 1, TaCZ 2; without third", file.state().about());
        assertEquals(worked, files("cache/baking"), "what was worked out of them is kept for the next bake");
        String report = reportNow();
        assertTrue(report.startsWith("COMPLETE"), report);
        assertTrue(report.contains("\nleft out, as asked: 3 guns\n  third: pack:borrows (third:textures/gun/uv/borrows.png), "
                + "pack:drawn (third:display/guns/drawn_display.json), third:own\n"), report);
        assertTrue(report.contains("\n5 guns can be painted, 2 cannot"), report);
        assertTrue(report.contains("subject to their licenses: pack, tacz"), report);
        assertTrue(report.contains("It includes the guns of other gun packs."), report);
        assertTrue(report.contains("pack:nodisplay: it names none\n"), report);
        assertFalse(report.contains("third:nodisplay"), report);

        // the check of the same: nothing of it is missing; of the file with all of them, what is too much is told
        said.clear();
        baker().checkNow(without("third"));
        assertTrue(told("10 regions are up to date, 0 are out of date, 0 are not in it, 2 have files that do not read."),
                said.toString());
        assertFalse(told("left out here"), said.toString());
        assertFalse(told("It was baked"), said.toString());
        said.clear();
        baker().checkNow(all(1));
        assertTrue(told("It was baked with \"without third\", and is checked for every gun pack"), said.toString());
        assertTrue(told("0 are out of date, 6 are not in it"), said.toString());
        assertTrue(told(BakedRegions.NAME + " (taczspray 1, TaCZ 2; without third): 10 regions"), said.toString());
        bake(1);
        said.clear();
        baker().checkNow(without("third"));
        assertTrue(told("10 regions are up to date"), said.toString());
        assertTrue(said.stream().anyMatch(l -> l.startsWith("In it, though left out here: ") && l.contains("third:own")
                && l.contains("pack:borrows") && l.contains("drawn")), said.toString());
        assertTrue(told("/taczspray regions bake without third writes the file again."), said.toString());

        // all the other packs' guns
        assertNull(baker().bakeNow(without("third", "pack")).stopped(), said.toString());
        report = reportNow();
        assertTrue(report.contains("It does not include guns of other gun packs: all are left out."), report);
        assertTrue(report.contains("subject to their licenses: tacz\n"), report);
        assertFalse(report.contains("nodisplay"), report);
    }

    /**
     * What is in the file of a namespace to be left out is told by its name too: its files may have changed since, or
     * their pack be here no more. Guns of it that have no display file are not counted either.
     */
    @Test
    void whatTheFileHasOfANamespaceIsToldWhateverBecameOfItsGuns() throws IOException {
        for (String gun : List.of("own", "gone")) {
            pack.files.putAll(PackGuns.gun(gun, PackGuns.model("root - 0", "body root 20", "stock root 10",
                    "barrel root 13")).files);
            pack.files.put("third:display/guns/" + gun + "_display.json",
                    pack.files.remove("pack:display/guns/" + gun + "_display.json"));
            guns.put("third:" + gun, "third:" + gun + "_display");
        }
        assertNull(bake(1).stopped(), said.toString());
        pack.put("pack:textures/gun/uv/own.png", concat(png(16, 8), new byte[]{0}));
        guns.put("third:lost", "third:lost_display");
        for (String all : List.of("third:own and third:gone", "third:gone alone")) {
            guns.remove("third:gone");
            pack.files.remove("third:display/guns/gone_display.json");
            said.clear();
            baker().checkNow(new RegionBake.Request(guns, Set.of(), false, 1, Set.of("third")));
            String over = said.stream().filter(l -> l.startsWith("In it, though left out here: ")).findFirst()
                    .orElse("nothing");
            assertTrue(over.contains("third:own") && over.contains("third:gone"), all + ": " + said);
            assertTrue(told("10 regions are up to date, 0 are out of date, 0 are not in it"), said.toString());
            assertFalse(told("whose display file is in no pack"), said.toString());
            assertTrue(told("It was baked with every gun pack, and is checked with \"without third\""), said.toString());
            // no gun of it is here at all by the second time
            guns.keySet().removeIf(g -> g.startsWith("third:"));
            pack.files.keySet().removeIf(f -> f.startsWith("third:"));
        }
        // what the check says to do can be done, and the same words can be written ever after
        for (int k = 0; k < 2; k++) {
            assertNull(baker().bakeNow(new RegionBake.Request(guns, Set.of(), false, 1, Set.of("third"))).stopped(),
                    said.toString());
            said.clear();
            baker().checkNow(new RegionBake.Request(guns, Set.of(), false, 1, Set.of("third")));
            assertTrue(told("10 regions are up to date, 0 are out of date, 0 are not in it"), said.toString());
            assertFalse(told("left out here"), said.toString());
        }
    }

    /** A gun of another namespace that has a file of one left out is known by its own name, once its files changed. */
    @Test
    void whatABorrowerWasIsToldAfterItChanged() throws IOException {
        other("borrows", 13);
        pack.files.put("third:textures/gun/uv/borrows.png", pack.files.remove("pack:textures/gun/uv/borrows.png"));
        String display = "pack:display/guns/borrows_display.json";
        pack.put(display, new String(pack.files.get(display), java.nio.charset.StandardCharsets.UTF_8)
                .replace("pack:gun/uv/borrows", "third:gun/uv/borrows"));
        assertNull(bake(1).stopped(), said.toString());
        pack.put("third:textures/gun/uv/borrows.png", concat(png(256, 256), new byte[]{0}));
        said.clear();
        baker().checkNow(without("third"));
        assertTrue(said.stream().anyMatch(l -> l.startsWith("In it, though left out here: ")
                && l.contains("pack:borrows") && !l.contains("m4")), said.toString());
    }

    /** With TaCZ's own guns alone, what the file has of others is too much. */
    @Test
    void whatTheFileHasOfOthersIsToldOfTaczsAlone() throws IOException {
        assertNull(bake(1).stopped(), said.toString());
        said.clear();
        baker().checkNow(new RegionBake.Request(Map.of(), true, 1));
        assertTrue(told("2 regions are up to date, 0 are out of date, 0 are not in it"), said.toString());
        assertTrue(said.stream().anyMatch(l -> l.startsWith("In it, though left out here: ") && l.contains("pack:m4")
                && !l.contains("ak47")), said.toString());
        assertTrue(told("/taczspray regions bake default_guns writes the file again."), said.toString());
    }

    /**
     * Nothing of an animation is in a region, only which parts it moves was asked: whose it is does not leave a gun out,
     * nor count for a license; a resource pack that replaces it is listed all the same, as the guns were worked out by it.
     */
    @Test
    void anAnimationIsReadOnly() throws IOException {
        String display = "pack:display/guns/m4_display.json";
        pack.put(display, new String(pack.files.get(display), java.nio.charset.StandardCharsets.UTF_8)
                .replaceFirst("\\{", "{\"animation\":\"moves:m4\","));
        pack.put("moves:animations/m4.animation.json", "{\"animations\":{}}");
        assertNull(bake(1).stopped(), said.toString());
        String report = reportNow();
        assertTrue(report.contains("and nothing else of them. Nothing of these is in the file, but without the same pack"
                + " those guns are worked out on the player's computer:\n  file/Livelier: 1 file\n"), report);
        assertTrue(report.contains("their licenses apply as well:\n  file/Shiny: 1 file\n"), report);
        assertTrue(report.contains("subject to their licenses: pack, tacz\n"), report);
        assertNotNull(baker().bakeNow(without("moves")).stopped());
        assertTrue(told("no gun has anything of moves"), said.toString());
    }

    /** One that is of no gun is a mistake in the author's typing, and the file would have what they meant to leave out. */
    @Test
    void aNamespaceOfNoGunStopsTheBake() throws IOException {
        bake(1);
        byte[] before = Files.readAllBytes(file());
        RegionBake.Outcome o = baker().bakeNow(without("pakc"));
        assertNotNull(o.stopped());
        assertTrue(told("no gun has anything of pakc; what the guns have is of pack, tacz, third"), said.toString());
        assertArrayEquals(before, Files.readAllBytes(file()));
        said.clear();
        baker().checkNow(without("pakc"));
        assertTrue(told("no gun has anything of pakc"), said.toString());
        assertFalse(told("are up to date"), said.toString());
        // one that only a gun without a display has is one there is
        assertNull(baker().bakeNow(without("third")).stopped(), said.toString());
    }

    @Test
    void moreNamespacesThanTheFileCanNameAreCounted() throws IOException {
        String[] all = new String[30];
        for (int i = 0; i < all.length; i++) {
            all[i] = "a_rather_long_namespace_" + i;
            guns.put(all[i] + ":gun", all[i] + ":gun_display");
        }
        assertNull(baker().bakeNow(without(all)).stopped(), said.toString());
        BakedRegions file = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        assertEquals(10, file.slots().size());
        assertEquals("taczspray 1, TaCZ 2; without 30 gun packs' namespaces", file.state().about());
    }

    /** A game told to work none out still bakes when it is told to, and then has what was baked, and nothing else. */
    @Test
    void aBakeWorksOutRegionsWhereTheGameDoesNot() throws IOException {
        generates = false;
        RegionBake.Outcome o = bake(2);
        assertNull(o.stopped(), said.toString());
        assertEquals(0, o.leftOut(), said.toString());
        assertEquals(8, o.regions());
        assertEquals(0, o.reused());
        assertEquals(2, made.get());
        pack.put("tacz:textures/gun/uv/m4a1.png", concat(png(16, 8), new byte[]{0}));
        RegionService s = player("player");
        await(s, "ak47_full", RegionSource.Ready.class);
        await(s, RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.FULL), RegionSource.Ready.class);
        await(s, "m4a1_full", RegionSource.Failed.class);
        assertEquals(2, s.stats().shipped());
        assertEquals(0, s.stats().generated());
        assertEquals(2, made.get());
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** However many threads, and in whatever order they are done: the same bytes. */
    @Test
    void theFileIsTheSameHoweverManyThreadsMadeIt() throws IOException {
        for (int i = 0; i < 12; i++) {
            other("more" + i, 11 + i % 7);
        }
        byte[] first = null;
        String content = null;
        for (int threads : new int[]{1, 2, 4, 4, 8}) {
            Random random = new Random(threads);
            pack.fault = path -> {
                if (path.startsWith("textures/")) {
                    sleep(random.nextInt(12));
                }
                return null;
            };
            RegionBake.Outcome o = bake(threads);
            assertNull(o.stopped(), said.toString());
            assertEquals(0, o.reused());
            byte[] bytes = Files.readAllBytes(file());
            if (first == null) {
                first = bytes;
                content = o.content();
            }
            assertArrayEquals(first, bytes, threads + " threads");
            assertEquals(content, o.content());
            clean(dir.resolve("cache"));
            Files.delete(file());
        }
    }

    private static void sleep(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private long files(String folder) throws IOException {
        if (!Files.isDirectory(dir.resolve(folder))) {
            return 0;
        }
        try (var files = Files.list(dir.resolve(folder))) {
            return files.count();
        }
    }

    private static void clean(Path dir) throws IOException {
        try (var all = Files.walk(dir)) {
            for (Path p : all.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    /**
     * The guns' files, or the guns, change under a bake: it stops, says why, leaves the file before as it is, and goes
     * on from where it was the next time, to the file it would have written at once.
     */
    @Test
    void aBakeCutShortWritesNothingAndIsGoneOnWith() throws IOException {
        bake(1);
        byte[] whole = Files.readAllBytes(file());
        for (int how = 0; how < 2; how++) {
            clean(dir.resolve("cache"));
            Files.writeString(file(), "the one before");
            said.clear();
            int kind = how;
            generator = (in, cover, work) -> {
                if (in.gun().equals("m4a1")) {
                    if (kind == 0) {
                        reload();
                    } else {
                        index.incrementAndGet();
                    }
                    work.add(RegionWork.Kind.SOLVE, 10_000_000);
                }
                return SmallRegions.of(in.gun(), false);
            };
            RegionBake.Outcome o = bake(1);
            assertNotNull(o.stopped());
            assertTrue(told(how == 0 ? "resources were loaded again" : "guns were loaded again"), said.toString());
            assertTrue(told("no file written") && told("goes on from there"), said.toString());
            assertEquals("the one before", Files.readString(file()));
            assertEquals(1, files("config"), "nothing beside it");
            assertEquals(0, temporary());

            generator = (in, cover, work) -> SmallRegions.of(in.gun(), false);
            o = bake(1);
            assertNull(o.stopped());
            assertEquals(1, o.reused(), "the AK was done");
            assertArrayEquals(whole, Files.readAllBytes(file()));
        }
    }

    /** An override changed and not yet loaded: players' games would ask for other regions than the ones baked. */
    @Test
    void overridesNotLoadedYetAreToldAndNothingIsBaked() throws IOException {
        OverrideFiles overrides = overrides();
        overrides.of("pack:m4");   // the game has read them: there are none
        RegionBake baker = baker(overrides);
        Files.createDirectories(dir.resolve("config/guns"));
        Files.writeString(dir.resolve("config/guns/mine.json"), "{\"pack:m4\": {\"shell\": {\"include\": [\"stock\"]}}}");
        assertNotNull(baker.bakeNow(all(1)).stopped());
        assertTrue(told("config/guns") && told("F3+T"), said.toString());
        assertFalse(Files.exists(file()));
        reload();
        assertNull(baker.bakeNow(all(1)).stopped());
        assertTrue(Files.readString(report()).contains("config/guns/mine.json"), "to be shipped with it");
        said.clear();
        baker.checkNow(all(1));
        assertTrue(told("10 regions are up to date, 0 are out of date, 0 are not in it"), said.toString());

        // a check by the rules in use would say that all is well
        Files.writeString(dir.resolve("config/guns/mine.json"), "{\"pack:m4\": {\"shell\": {\"include\": [\"body\"]}}}");
        said.clear();
        baker.checkNow(all(1));
        assertTrue(told("Check stopped") && told("F3+T"), said.toString());
        assertFalse(told("up to date"), said.toString());
        // said otherwise and meaning the same is no change
        Files.writeString(dir.resolve("config/guns/yours.json"), "{}");
        Files.writeString(dir.resolve("config/guns/mine.json"),
                "{ \"pack:m4\": { \"shell\": { \"include\": [ \"stock\" ] } } }");
        said.clear();
        baker.checkNow(all(1));
        assertTrue(told("0 are out of date"), said.toString());
        // nor is another file saying it
        Files.move(dir.resolve("config/guns/mine.json"), dir.resolve("config/guns/theirs.json"));
        said.clear();
        baker.checkNow(all(1));
        assertTrue(told("0 are out of date"), said.toString());
    }

    /** An override changed while it bakes is found before the file is written. */
    @Test
    void overridesChangedWhileItBakesAreFound() throws IOException {
        generator = (in, cover, work) -> {
            try {
                Files.createDirectories(dir.resolve("config/guns"));
                Files.writeString(dir.resolve("config/guns/mine.json"), "{\"pack:m4\": false}");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return SmallRegions.of(in.gun(), false);
        };
        OverrideFiles overrides = overrides();
        overrides.of("pack:m4");
        assertNotNull(baker(overrides).bakeNow(all(1)).stopped());
        assertFalse(Files.exists(file()));
    }

    @Test
    void withNothingToWriteTheFileBeforeStays() throws IOException {
        Files.createDirectories(dir.resolve("config"));
        Files.writeString(file(), "the one before");
        pack.files.keySet().removeIf(f -> f.contains("textures/"));
        assertNotNull(bake(2).stopped());
        assertEquals("the one before", Files.readString(file()));
        assertTrue(told("No region could be worked out"), said.toString());
        assertTrue(Files.readAllLines(report()).get(0).startsWith("NO FILE WRITTEN"));
    }

    /** Memory runs out under several at once: they are worked out one by one in the end. */
    @Test
    void whatRanOutOfMemoryIsWorkedOutOnceMoreAlone() throws IOException {
        AtomicInteger tries = new AtomicInteger();
        generator = (in, cover, work) -> {
            if (in.gun().equals("ak47") && tries.incrementAndGet() == 1) {
                throw new OutOfMemoryError("made up");
            }
            return SmallRegions.of(in.gun(), false);
        };
        RegionBake.Outcome o = bake(4);
        assertNull(o.stopped());
        assertEquals(0, o.leftOut());
        assertEquals(2, tries.get());
        assertEquals(8, o.regions());
        assertTrue(Files.readAllLines(report()).get(0).startsWith("COMPLETE"));
    }

    /** What cannot be worked out here is left out, named first of all, and the others are shipped. */
    @Test
    void whatIsLeftOutIsNamedAndTheRestIsWritten() throws IOException {
        generator = (in, cover, work) -> {
            if (in.gun().equals("ak47")) {
                throw new OutOfMemoryError("made up");
            }
            throw new IllegalStateException("a fault of the generator's");
        };
        RegionBake.Outcome o = bake(2);
        assertNull(o.stopped());
        assertEquals(2, o.leftOut());
        assertEquals(6, o.regions());
        List<String> report = Files.readAllLines(report());
        assertTrue(report.get(0).startsWith("NOT COMPLETE: 2 regions"), report.get(0));
        assertTrue(report.contains("  ak47_full: not enough memory"), report.toString());
        assertTrue(report.get(2).contains("m4a1_full: could not be worked out")
                && report.get(2).contains("a fault of the generator's"), report.get(2));
        assertTrue(told("NOT COMPLETE: 2"), said.toString());
        // neither is kept as a refusal: a player's machine works them out
        generator = (in, cover, work) -> SmallRegions.of(in.gun(), false);
        RegionService s = player("player");
        await(s, "ak47_full", RegionSource.Ready.class);
        assertEquals(1, s.stats().generated());
    }

    /** Near a full heap the ones begun last give way, one always goes on, and none is lost. */
    @Test
    void inAFullHeapAllButOneGiveWay() throws IOException {
        heap = new HeapWatch() {
            @Override
            public boolean pressed() {
                return true;
            }
        };
        CountDownLatch both = new CountDownLatch(2);
        generator = (in, cover, work) -> {
            both.countDown();
            try {
                both.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            for (int i = 0; i < 60; i++) {
                sleep(1);
                work.add(RegionWork.Kind.SOLVE, 20_000);
            }
            return SmallRegions.of(in.gun(), false);
        };
        RegionBake.Outcome o = baker().bakeNow(new RegionBake.Request(Map.of(), true, 2));
        assertNull(o.stopped());
        assertEquals(2, o.regions());
        assertEquals(0, o.leftOut());
        assertEquals(2, o.most());
        assertEquals(3, made.get(), "one gave way, and was begun again");
    }

    /**
     * What was worked out here before is taken as it is, but for one that is not of the gun's textures; the file baked
     * before is never taken from, so that what is wrong in it is not carried on.
     */
    @Test
    void onlyWhatWasWorkedOutHereIsUsedAgain() throws IOException {
        bake(1);
        byte[] right = Files.readAllBytes(file());
        BakedRegions baked = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        String ak = key(baked, "ak47_full");
        String m4 = key(baked, "m4a1_full");
        // the file before says the AK's region is the M4's, and it is signed
        TreeMap<String, byte[]> bodies = new TreeMap<>();
        for (Map.Entry<String, BakedRegions.Slot> e : baked.slots().entrySet()) {
            byte[] body = java.util.Arrays.copyOfRange(right, (int) e.getValue().at(),
                    (int) e.getValue().at() + e.getValue().length());
            bodies.put(e.getKey(), e.getKey().equals(ak) ? RegionCache.encode(ak, baked.get(m4)) : body);
        }
        BakedWriter.write(file(), BakedRegions.versions(release), "", baked.slots().entrySet().stream().sorted(
                Map.Entry.comparingByKey()).map(e -> new BakedWriter.Entry(e.getKey(), e.getValue().refusal(),
                bodies.get(e.getKey()).length, e.getValue().name())).toList(), bodies::get);
        clean(dir.resolve("cache"));
        // this machine's own has the M4's with keys of another version, and for the AK one of another texture
        RegionGenerator.Bins m4s = SmallRegions.of("m4a1", false);
        Files.createDirectories(dir.resolve("cache/regions"));
        Files.write(dir.resolve("cache/regions/" + m4 + ".region"), RegionCache.encode(m4, new RegionGenerator.Bins(
                m4s.main(), m4s.lod(), null, new LayoutKey.Keys("0".repeat(64), null)), LayoutKey.VERSION - 1));
        byte[] odd = SmallRegions.of("ak47", false).main().clone();
        java.nio.ByteBuffer.wrap(odd).putShort(6, (short) 32);
        own().put(ak, new RegionGenerator.Bins(odd, null, null, m4s.layout()));
        made.set(0);
        RegionBake.Outcome o = bake(1);
        assertEquals(1, o.reused());
        assertEquals(1, made.get(), "the AK's alone");
        BakedRegions now = new BakedRegions(file(), BakedRegions.versions(release), said::add);
        assertArrayEquals(SmallRegions.of("ak47", false).main(), now.get(ak).main());
        assertArrayEquals(m4s.main(), now.get(m4).main());
        assertNotNull(now.get(m4).layout());
        assertNotEquals("0".repeat(64), now.get(m4).layout().near(), "keyed as this version does");
        // and once more: all of it from the bake before
        o = bake(1);
        assertEquals(0, o.made());
        assertEquals(10, o.reused());
        assertEquals(1, made.get());
    }

    private static String key(BakedRegions baked, String name) {
        return baked.slots().entrySet().stream().filter(e -> e.getValue().name().equals(name)).findFirst().orElseThrow()
                .getKey();
    }

    @Test
    void theCheckTellsWhatIsOutOfDateFromWhatIsNotThere() throws IOException {
        baker().checkNow(all(1));
        assertTrue(told("There is no " + BakedRegions.NAME), said.toString());
        baker().bakeNow(new RegionBake.Request(guns, true, 1));
        said.clear();
        baker().checkNow(all(1));
        assertTrue(told("2 regions are up to date, 0 are out of date, 8 are not in it, 2 have files that do not read"),
                said.toString());
        assertTrue(told("Not in it: pack:"), said.toString());
        bake(1);
        pack.put("tacz:textures/gun/uv/ak47.png", concat(png(16, 8), new byte[]{0}));
        said.clear();
        baker().checkNow(all(1));
        assertTrue(told("9 regions are up to date, 1 are out of date, 0 are not in it"), said.toString());
        assertTrue(told("Out of date (the gun's files, its override or this mod changed): ak47_full"), said.toString());
        assertFalse(told("damaged"), said.toString());
        // out of date altogether: told once, by the file's own words
        release = "1.1.8";
        said.clear();
        baker().checkNow(all(1));
        assertEquals(1, said.size(), said.toString());
        assertTrue(told("needs baking again"), said.toString());
    }

    /** The file as it is, but for the bytes of one of its entries, by what it is of. */
    private void rewrite(String name, java.util.function.UnaryOperator<byte[]> change) throws IOException {
        byte[] now = Files.readAllBytes(file());
        TreeMap<String, byte[]> bodies = new TreeMap<>();
        List<BakedWriter.Entry> entries = new ArrayList<>();
        new TreeMap<>(new BakedRegions(file(), BakedRegions.versions(release), said::add).slots()).forEach((key, slot) -> {
            byte[] body = java.util.Arrays.copyOfRange(now, (int) slot.at(), (int) slot.at() + slot.length());
            bodies.put(key, slot.name().equals(name) ? change.apply(body) : body);
            entries.add(new BakedWriter.Entry(key, slot.refusal(), bodies.get(key).length, slot.name()));
        });
        BakedWriter.write(file(), BakedRegions.versions(release), "", entries, bodies::get);
    }

    /** The key a kept region says it is under: the first 64 hex digits in a row. */
    private static String keyIn(byte[] region) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[0-9a-f]{64}")
                .matcher(new String(region, java.nio.charset.StandardCharsets.ISO_8859_1));
        assertTrue(m.find());
        return m.group();
    }

    /**
     * What a player's game would do with each entry is what the author is told: a region without the layout keys of
     * this version has them worked out in every game, and one that is no region of the gun's is worked out anew.
     */
    @Test
    void theCheckTellsWhatIsOldFromWhatIsDamaged() throws IOException {
        bake(1);
        rewrite("ak47_full", body -> {
            String key = keyIn(body);
            return RegionCache.encode(key, RegionCache.decode(body, key), LayoutKey.VERSION - 1);
        });
        rewrite("m4a1_full", body -> new byte[body.length]);
        rewrite("pack:m4_display shell", body -> {
            // whole, and of another texture
            String key = keyIn(body);
            return RegionCache.encode(key, SmallRegions.of("m4", false));
        });
        rewrite("pack:clear_display full", body -> new String(body, java.nio.charset.StandardCharsets.UTF_8)
                .replace("work ", "work 1").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        said.clear();
        baker().checkNow(all(1));
        assertTrue(told("6 regions are up to date, 2 are out of date, 0 are not in it, 2 in it are damaged, 2 have files"),
                said.toString());
        assertTrue(told("changed): ak47_full, pack:clear_display full"), said.toString());
        assertTrue(told("Damaged: m4a1_full, pack:m4_display shell"), said.toString());
        assertTrue(told("writes the file again"), said.toString());
    }

    private long temporary() throws IOException {
        try (var files = Files.walk(dir)) {
            return files.filter(f -> f.getFileName().toString().contains(".tmp")).count();
        }
    }

    /**
     * The file is put together in the folder of what is worked out, under a name no other game in the same folder has:
     * what one that ended meanwhile left there goes with the next bake, what one is writing now does not.
     */
    @Test
    void whatIsWrittenIsNotAmongThePacksFilesUntilItIsWhole() throws IOException {
        Path work = dir.resolve("cache/baking");
        Files.createDirectories(work);
        Path left = Files.write(work.resolve(BakedRegions.NAME + ".tmp-1"), new byte[1]);
        java.nio.file.attribute.FileTime longAgo =
                java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 7_200_000);
        Files.setLastModifiedTime(left, longAgo);
        Path others = Files.write(work.resolve(BakedRegions.NAME + ".tmp-2"), new byte[1]);
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        RegionBake baker = baker();
        generator = (in, cover, w) -> {
            // left behind since the folder was first looked at
            seen.add(Files.exists(left) + "");
            return SmallRegions.of(in.gun(), false);
        };
        assertTrue(own().usable());
        assertNull(baker.bakeNow(all(1)).stopped(), said.toString());
        assertEquals(List.of("false", "false"), seen);
        assertTrue(Files.exists(others));
        assertEquals(1, temporary());
        assertEquals(1, files("config"));
        // the same game bakes again, and another ended meanwhile
        Files.write(left, new byte[1]);
        Files.setLastModifiedTime(left, longAgo);
        baker.bakeNow(all(1));
        assertFalse(Files.exists(left));
        // nothing beside the file is written, so nothing there is in the way
        Files.createDirectories(file().resolveSibling(BakedRegions.NAME + ".tmp").resolve("mine"));
        assertNull(baker.bakeNow(all(1)).stopped(), said.toString());
    }

    /** No thread for it: told so, and not taken for running ever after; and with only some of the threads, on those. */
    @Test
    void whereNoThreadCanBeStartedItIsSaidAndOver() throws Exception {
        starts = t -> {
            throw new OutOfMemoryError("unable to create native thread");
        };
        RegionBake baker = baker();
        baker.bake(all(1));
        assertFalse(baker.running());
        assertTrue(told("no thread could be started"), said.toString());
        baker.check(all(1));
        assertFalse(told("is running already"), said.toString());
        AtomicInteger asked = new AtomicInteger();
        starts = t -> {
            if (asked.incrementAndGet() > 1) {
                throw new OutOfMemoryError("unable to create native thread");
            }
            t.start();
        };
        said.clear();
        RegionBake.Outcome o = baker.bakeNow(all(4));
        assertNull(o.stopped(), said.toString());
        assertEquals(0, o.leftOut());
        assertEquals(10, o.regions() + o.refusals());
        assertEquals(2, asked.get(), "not asked for more once one could not be");
        assertTrue(told("Baking on 2 of 4 threads"), said.toString());
        // none at all beside this one
        starts = t -> {
            throw new OutOfMemoryError("unable to create native thread");
        };
        clean(dir.resolve("cache"));
        o = baker().bakeNow(all(4));
        assertNull(o.stopped(), said.toString());
        assertEquals(0, o.leftOut());
    }

    @Test
    void theReportSaysWhatTheAuthorHasToKnow() throws IOException {
        bake(2);
        String report = Files.readString(report()).replace("\r\n", "\n");
        for (String line : List.of("COMPLETE: baked-regions.bin has every region",
                "5 guns can be painted, 2 cannot", "pack:bare", "pack:clear", "  config/baked-regions.bin\n",
                "It includes the guns of other gun packs.", "subject to their licenses: pack, tacz",
                "their licenses apply as well", "  file/Shiny: 1 file",
                "The largest textures:", "pack:m4_display shell: 256x256", "The longest to work out:",
                "taczspray 1, TaCZ 2; generator ")) {
            assertTrue(report.contains(line), line + "\n" + report);
        }
        assertFalse(report.contains(dir.toString()), "no path of the author's disk");
        assertFalse(report.contains("pack:clear_display full: 256x256"), "it has no region, so none that is large\n" + report);
        said.clear();
        baker().bakeNow(new RegionBake.Request(guns, true, 0));
        assertTrue(Files.readString(report()).contains("It does not include guns of other gun packs"));
        // a bake of the default guns alone does not take away what the others came to
        assertEquals(10, files("cache/baking"));
        // one of all does: what is of no gun any more goes
        guns.remove("pack:m6");
        pack.files.keySet().removeIf(f -> f.contains("m6"));
        bake(1);
        assertEquals(8, files("cache/baking"));
        // asked for all of them where there are no others
        guns.keySet().removeIf(g -> !g.startsWith("tacz:"));
        pack.files.keySet().removeIf(f -> f.startsWith("pack:"));
        bake(1);
        report = Files.readString(report());
        assertTrue(report.contains("This game has no guns of other gun packs."), report);
        assertFalse(report.contains("includes the guns"), report);
    }

    /**
     * A gun this version of TaCZ does not have yet is no gun that cannot be painted: only counted in the report, and not
     * by the check. One it has whose files do not read is told of as before.
     */
    @Test
    void gunsThisVersionHasNotAreNotThoseThatCannotBePainted() throws IOException {
        names = RegionNames.read(JsonParser.parseString("{\"ak47\":{\"full\":\"ak47_full\"},\"m4a1\":{\"full\":"
                + "\"m4a1_full\"},\"later\":{\"shell\":\"later_shell\",\"full\":\"later_full\"},\"named\":{\"full\":"
                + "\"named_full\"},\"drawn\":{\"full\":\"drawn_full\"},\"broken\":{\"full\":\"broken_full\"}}")
                .getAsJsonObject(), f -> null);
        // one is nowhere, one has no display, and of one there is but the display, which no gun has
        guns.put("tacz:named", "tacz:named_display");
        guns.put("tacz:broken", "tacz:broken_display");
        for (String gun : List.of("drawn", "broken")) {
            pack.put("tacz:display/guns/" + gun + "_display.json", "{\"model\":\"tacz:gun/" + gun
                    + "_geo\",\"texture\":\"tacz:gun/uv/" + gun + "\"}");
        }
        RegionBake.Outcome o = bake(2);
        assertNull(o.stopped(), said.toString());
        assertEquals(8, o.regions());
        String report = Files.readString(report()).replace("\r\n", "\n");
        assertTrue(report.startsWith("COMPLETE"), report);
        assertTrue(report.contains("5 guns can be painted, 3 cannot:\n"), report);
        assertTrue(report.contains("  geo_models/gun/broken_geo.json is not in the gun pack: tacz:broken\n"), report);
        assertTrue(report.contains("\nnot in this TaCZ version: 2 guns: tacz:drawn, tacz:later\n"), report);
        assertTrue(report.contains("\nin the game, but without a display file, so not drawn: 1 gun\n"
                + "  tacz:named: tacz:display/guns/named_display.json is in no pack\n"), report);
        said.clear();
        baker().checkNow(all(1));
        assertTrue(told("10 regions are up to date, 0 are out of date, 0 are not in it, 3 have files that do not read, "
                + "1 are of guns whose display file is in no pack."), said.toString());
    }

    /** One entry for each display file: whichever guns are drawn from it, and those a gun may hold instead of its own. */
    @Test
    void everyDisplayIsBakedOnce() throws IOException {
        guns.clear();
        guns.put("pack:m4", "pack:m4_display");
        guns.put("pack:twin", "pack:m4_display");
        guns.put("tacz:ak47", "tacz:ak47_display");
        List<String> regions = RegionBake.regions(NAMES, RegionBakeTest::known, all(1), List.of("pack:m4_display",
                "pack:m5_display", "tacz:ak47_display", "tacz:new_display", "pack:m4"));
        assertEquals(List.of("ak47_full", "m4a1_full",
                RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.values()[0]),
                RegionNames.other("pack:m4", "pack:m4_display", GunSpec.Cover.values()[1]),
                RegionNames.other("pack:twin", "pack:m4_display", GunSpec.Cover.values()[0]),
                RegionNames.other("pack:twin", "pack:m4_display", GunSpec.Cover.values()[1]),
                RegionNames.other("pack:m4", "pack:m4", GunSpec.Cover.values()[0]),
                RegionNames.other("pack:m4", "pack:m4", GunSpec.Cover.values()[1]),
                RegionNames.other("pack:m5_display", "pack:m5_display", GunSpec.Cover.values()[0]),
                RegionNames.other("pack:m5_display", "pack:m5_display", GunSpec.Cover.values()[1]),
                RegionNames.other("tacz:new_display", "tacz:new_display", GunSpec.Cover.values()[0]),
                RegionNames.other("tacz:new_display", "tacz:new_display", GunSpec.Cover.values()[1])), regions);
        assertEquals(List.of("ak47_full", "m4a1_full"), RegionBake.regions(NAMES, RegionBakeTest::known,
                new RegionBake.Request(guns, true, 0), List.of()));

        RegionBake.Outcome o = bake(3);
        assertEquals(8, o.regions(), "the twins share theirs, and m5 and m6 are baked though no gun has them");
        RegionService s = player("player");
        await(s, RegionNames.other("pack:twin", "pack:m4_display", GunSpec.Cover.FULL), RegionSource.Ready.class);
        // held by whichever gun
        await(s, RegionNames.other("pack:m4", "pack:m5_display", GunSpec.Cover.SHELL), RegionSource.Ready.class);
        assertEquals(2, s.stats().shipped());
        assertEquals(0, s.stats().generated());
    }

    /** What was written does not read back as a player's game would read it: the file before stays. */
    @Test
    void aFileThatDoesNotReadBackDoesNotTakeItsPlace() throws IOException {
        Files.createDirectories(dir.resolve("config"));
        Files.writeString(file(), "the one before");
        release = "x".repeat(300);   // versions longer than the file holds, so cut in it
        RegionBake.Outcome o = bake(1);
        assertNotNull(o.stopped());
        assertEquals("the one before", Files.readString(file()));
        assertTrue(told("does not read back"), said.toString());
        assertEquals(1, files("config"), "nothing left beside it");
        assertEquals(0, temporary());
    }

    @Test
    void aFolderThatCannotBeWrittenToStopsIt() throws IOException {
        Files.createDirectories(dir.resolve("cache"));
        Files.writeString(dir.resolve("cache/baking"), "in the way of the folder");
        assertNotNull(bake(1).stopped());
        assertTrue(told("cannot be written to"), said.toString());
        assertEquals(0, made.get(), "told before anything is worked out for nothing");
        assertFalse(Files.exists(file()));
    }

    /** On a thread of its own, one at a time, until told to stop. */
    @Test
    void oneAtATimeAndStoppedWhenTold() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        generator = (in, cover, work) -> {
            begun.countDown();
            for (int i = 0; i < 20_000; i++) {
                sleep(1);
                work.add(RegionWork.Kind.SOLVE, 20_000);
            }
            throw new BadModelException("never told to stop");
        };
        RegionBake baker = baker();
        baker.stop();
        assertTrue(told("No bake is running"), said.toString());
        baker.bake(all(1));
        assertTrue(begun.await(10, TimeUnit.SECONDS));
        assertTrue(baker.running());
        baker.bake(all(1));
        baker.check(all(1));
        assertEquals(2, said.stream().filter(l -> l.contains("is running already")).count(), said.toString());
        baker.stop();
        long until = System.currentTimeMillis() + 10_000;
        while (baker.running() && System.currentTimeMillis() < until) {
            sleep(5);
        }
        assertFalse(baker.running());
        assertTrue(told("it was told to stop"), said.toString());
        assertFalse(Files.exists(file()));
    }

    @Test
    void oneThreadInASmallHeapWhateverIsAskedFor() {
        long small = (4L << 30) - 1;
        assertEquals(1, RegionBake.threads(0, 16, small));
        assertEquals(1, RegionBake.threads(8, 16, small));
        assertEquals(4, RegionBake.threads(0, 16, ROOMY));
        assertEquals(2, RegionBake.threads(0, 4, ROOMY));
        assertEquals(1, RegionBake.threads(0, 2, ROOMY));
        assertEquals(1, RegionBake.threads(0, 1, ROOMY));
        assertEquals(6, RegionBake.threads(6, 4, ROOMY));
        assertEquals(8, RegionBake.threads(100, 4, ROOMY));
    }

    /** The game's regions and a bake's are counted in one book: together they never take more than there is. */
    @Test
    void theRoomIsSharedWithTheGamesOwnRegions() throws Exception {
        heap = new HeapWatch() {
            @Override
            public long room() {
                return 1000 * RegionService.BYTES_PER_PIXEL;
            }
        };
        CountDownLatch marked = new CountDownLatch(1);
        CountDownLatch go = new CountDownLatch(1);
        generator = (in, cover, work) -> {
            work.marking(800);
            marked.countDown();
            try {
                go.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return SmallRegions.of(in.gun(), false);
        };
        RegionService s = player("player");
        long pixel = RegionService.BYTES_PER_PIXEL;
        assertTrue(s.reserve(300 * pixel, false));
        assertFalse(s.reserve(701 * pixel, false));
        assertTrue(s.reserve(700 * pixel, false));
        s.release(1000 * pixel);
        assertTrue(s.reserve(5000 * pixel, true), "the first goes on however little there is");
        s.release(5000 * pixel);
        assertInstanceOf(RegionSource.Pending.class, s.get("ak47_full"));
        assertTrue(marked.await(10, TimeUnit.SECONDS));
        assertTrue(s.reserve(200 * pixel, false));
        s.release(200 * pixel);
        assertFalse(s.reserve(201 * pixel, false));
        assertFalse(s.reserve(201 * pixel, true), "once the game's own are done");
        go.countDown();
        await(s, "ak47_full", RegionSource.Ready.class);
        long until = System.currentTimeMillis() + 10_000;
        while (!s.reserve(1000 * pixel, false)) {
            assertTrue(System.currentTimeMillis() < until, "given back");
            sleep(5);
        }
    }
}
