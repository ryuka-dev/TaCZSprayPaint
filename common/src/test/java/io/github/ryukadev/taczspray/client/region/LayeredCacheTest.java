package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.client.perf.PerfText;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which of the two has a say in what: what the pack ships with, and what this machine worked out. */
class LayeredCacheTest {
    private static final LayoutKey.Keys KEYS = new LayoutKey.Keys("d".repeat(64), null);
    private static final LayoutKey.Keys OTHER_KEYS = new LayoutKey.Keys("e".repeat(64), null);
    private static final String A = "a".repeat(64);
    private static final String B = "b".repeat(64);
    private static final String C = "c".repeat(64);
    private static final String D = "d".repeat(64);
    private static final byte[] PACKS = {1};
    private static final byte[] OWN = {2};

    @TempDir
    Path dir;
    private final TreeMap<String, byte[]> bodies = new TreeMap<>();
    private final List<String> refusals = new ArrayList<>();
    private final List<String> said = new ArrayList<>();
    private RegionCache own;
    private BakedRegions pack;

    @BeforeEach
    void start() {
        own = new RegionCache(dir.resolve("own"), 1 << 20);
    }

    private static RegionGenerator.Bins bins(byte[] main, LayoutKey.Keys keys) {
        return new RegionGenerator.Bins(main, null, null, keys);
    }

    private void shipRefusal(String key, String why) {
        bodies.put(key, RegionCache.refused(why));
        refusals.add(key);
    }

    private LayeredCache cache() throws IOException {
        BakedWriter.write(dir.resolve(BakedRegions.NAME), "v", "", bodies.entrySet().stream().map(e -> new BakedWriter.Entry(e.getKey(),
                refusals.contains(e.getKey()), e.getValue().length, "of " + e.getKey().charAt(0))).toList(), bodies::get);
        return nextGame();
    }

    /** The same files, as the next game finds them. */
    private LayeredCache nextGame() {
        pack = new BakedRegions(dir.resolve(BakedRegions.NAME), "v", said::add);
        return new LayeredCache(pack, own);
    }

    private List<String> kept() throws IOException {
        if (!Files.isDirectory(dir.resolve("own"))) {
            return List.of();
        }
        try (var files = Files.list(dir.resolve("own"))) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void thePacksRegionIsBeforeThisMachinesAndNotCopiedThere() throws IOException {
        bodies.put(A, RegionCache.encode(A, bins(PACKS, KEYS)));
        bodies.put(B, RegionCache.encode(B, bins(PACKS, KEYS)));
        own.put(A, bins(OWN, KEYS));
        own.put(C, bins(OWN, KEYS));
        LayeredCache cache = cache();
        assertArrayEquals(PACKS, cache.get(A).main());
        assertTrue(cache.shipped(A));
        assertArrayEquals(PACKS, cache.get(B).main());
        assertArrayEquals(OWN, cache.get(C).main());
        assertFalse(cache.shipped(C));
        assertEquals(List.of(A + ".region", C + ".region"), kept(), "nothing copied");
        assertEquals(0, cache.kept(A), "the pack's takes none of this machine's cache");
        assertTrue(cache.kept(C) > 0);
        assertEquals(-1, cache.kept("0".repeat(64)));
        assertTrue(cache.usable());
    }

    /** One refusal wherever it is kept hides no region: a region is asked for first. */
    @Test
    void whatOneRefusesTheOtherMayHave() throws IOException {
        shipRefusal(A, "the pack's says no");
        shipRefusal(B, "the pack's says no");
        shipRefusal(C, "the pack's says no");
        own.put(A, bins(OWN, KEYS));
        own.fail(B, "this machine's says no");
        LayeredCache cache = cache();
        assertArrayEquals(OWN, cache.get(A).main());
        assertFalse(cache.shipped(A));
        assertNull(cache.get(B));
        assertEquals(0, cache.kept(C), "kept, a refusal");
        assertEquals(0, pack.state().refused(), "looked for, and not yet an answer to anyone");
        assertEquals(BakedRegions.NAME + " says: the pack's says no", cache.failed(B));
        assertEquals(BakedRegions.NAME + " says: the pack's says no", cache.failed(C));
        assertEquals(BakedRegions.NAME + " says: the pack's says no", cache.failed(C));
        assertEquals(2, pack.state().refused());
        assertTrue(PerfText.baked(pack.state()).contains("0 do not read, 2 refusals used"), PerfText.baked(pack.state()));
        assertTrue(cache.kept(A) > 0);
        // this machine's own are told as they are
        own.fail(D, "this machine's says no");
        assertEquals("this machine's says no", cache.failed(D));
    }

    /** What the pack has of a region does not read: this machine's is used, and with none it is worked out here. */
    @Test
    void aBadOneOfThePacksFallsBackOnThisMachines() throws IOException {
        bodies.put(A, "nothing of the kind".getBytes(StandardCharsets.US_ASCII));
        bodies.put(B, "nothing of the kind".getBytes(StandardCharsets.US_ASCII));
        own.put(A, bins(OWN, KEYS));
        LayeredCache cache = cache();
        assertArrayEquals(OWN, cache.get(A).main());
        assertFalse(cache.shipped(A));
        assertNull(cache.get(B));
        assertEquals(-1, cache.kept(B));
        cache.put(B, bins(OWN, KEYS));
        assertArrayEquals(OWN, cache.get(B).main());
        assertEquals(2, said.size(), said.toString());
    }

    /**
     * What the pack has turns out not to be a region of the gun's: dropping it leaves this machine's, and dropping
     * that leaves none. The pack's file is not touched.
     */
    @Test
    void whatWasGivenIsWhatIsDropped() throws IOException {
        bodies.put(A, RegionCache.encode(A, bins(PACKS, KEYS)));
        own.put(A, bins(OWN, KEYS));
        LayeredCache cache = cache();
        byte[] before = Files.readAllBytes(dir.resolve(BakedRegions.NAME));
        assertArrayEquals(PACKS, cache.get(A).main());
        cache.drop(A);
        assertArrayEquals(OWN, cache.get(A).main());
        assertFalse(cache.shipped(A));
        cache.drop(A);
        assertNull(cache.get(A));
        assertEquals(List.of(), kept());
        assertArrayEquals(before, Files.readAllBytes(dir.resolve(BakedRegions.NAME)));
    }

    /**
     * The pack's file is older than the layout keys: a region of it is given without them, and comes with the pack
     * still, so that whoever works them out knows not to keep it here.
     */
    @Test
    void oneOfThePacksWithoutKeysIsStillThePacks() throws IOException {
        bodies.put(A, RegionCache.encode(A, bins(PACKS, OTHER_KEYS), LayoutKey.VERSION - 1));
        own.put(A, bins(OWN, KEYS));
        LayeredCache cache = cache();
        for (int turn = 0; turn < 2; turn++) {
            RegionGenerator.Bins stale = cache.get(A);
            assertArrayEquals(PACKS, stale.main());
            assertNull(stale.layout());
            assertTrue(cache.shipped(A));
        }
        assertEquals(List.of(), said, "out of date, not wrong");
    }

    /**
     * Memory ran out over the pack's: it is not read again in this game, this machine's is asked for, and when it
     * runs out over that too, that is not either; the next game reads both again.
     */
    @Test
    void whatMemoryRanOutOverIsNotReadAgainInThisGame() throws IOException {
        bodies.put(A, RegionCache.encode(A, bins(PACKS, KEYS)));
        own.put(A, bins(OWN, KEYS));
        LayeredCache cache = cache();
        cache.skip(A);
        assertFalse(cache.shipped(A));
        assertArrayEquals(OWN, cache.get(A).main());
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.get(0).contains("memory"), said.get(0));
        cache.skip(A);
        assertNull(cache.get(A));
        assertEquals(-1, cache.kept(A), "worked out as if there were none");
        own = new RegionCache(dir.resolve("own"), 1 << 20);
        LayeredCache next = nextGame();
        assertArrayEquals(PACKS, next.get(A).main());
        next.drop(A);
        assertArrayEquals(OWN, next.get(A).main());
    }

    /** One of the pack's found to be none is not counted as kept: it is worked out ahead of time like any other. */
    @Test
    void oneFoundBadIsNotCountedAsKept() throws IOException {
        bodies.put(A, RegionCache.encode(A, bins(PACKS, KEYS)));
        LayeredCache cache = cache();
        assertEquals(0, cache.kept(A));
        cache.drop(A);
        assertEquals(-1, cache.kept(A));
        own.put(A, bins(OWN, KEYS));
        assertTrue(cache.kept(A) > 0, "this machine's");
    }

    /** Whatever the player's machine cannot do with its own folder, what the pack has is still used. */
    @Test
    void thePacksIsUsedWhereThisMachineCanKeepNothing() throws IOException {
        Files.writeString(dir.resolve("own"), "in the way of the folder");
        bodies.put(A, RegionCache.encode(A, bins(PACKS, KEYS)));
        LayeredCache cache = cache();
        assertFalse(cache.usable());
        assertArrayEquals(PACKS, cache.get(A).main());
        assertEquals(0, cache.kept(A));
        assertFalse(cache.put(B, bins(OWN, KEYS)));
    }
}
