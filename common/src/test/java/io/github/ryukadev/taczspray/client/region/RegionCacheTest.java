package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.client.SkinTexels;
import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.RegionCheckpoint;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionLimits;
import io.github.ryukadev.taczspray.region.SmallRegions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionCacheTest {
    private static final LayoutKey.Keys LAYOUT = new LayoutKey.Keys("d".repeat(64), "9".repeat(64));
    @TempDir
    Path dir;

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static final GunInputs IN = new GunInputs("ak47", b("{\"model\":\"m\"}"), b("{\"a\":1}"), new byte[]{1, 2},
            b("{\"far\":1}"), new byte[]{3}, Map.of("animations/x.animation.json", b("{\"y\":2}")));

    @Test
    void theKeyChangesWithEveryInput() {
        GunSpec spec = GunSpec.shipped();
        Set<String> keys = new HashSet<>();
        keys.add(RegionCache.key(IN, spec, GunSpec.Cover.FULL, "1.2.0"));
        keys.add(RegionCache.key(IN, spec, GunSpec.Cover.SHELL, "1.2.0"));
        keys.add(RegionCache.key(IN, spec, GunSpec.Cover.FULL, "1.1.8"));
        keys.add(RegionCache.key(IN.key(), spec.rules("ak47") + " ", GunSpec.Cover.FULL, "1.2.0"));
        // each byte of each file changed in turn
        byte[][] files = {IN.display(), IN.model(), IN.texture(), IN.farModel(), IN.farTexture()};
        for (int f = 0; f < files.length; f++) {
            for (int i = 0; i < files[f].length; i++) {
                byte[][] changed = new byte[files.length][];
                for (int g = 0; g < files.length; g++) {
                    changed[g] = files[g].clone();
                }
                changed[f][i]++;
                GunInputs other = new GunInputs("ak47", changed[0], changed[1], changed[2], changed[3], changed[4],
                        IN.animations());
                assertTrue(keys.add(RegionCache.key(other, spec, GunSpec.Cover.FULL, "1.2.0")), "file " + f + " byte " + i);
            }
        }
        GunInputs otherAnimation = new GunInputs("ak47", IN.display(), IN.model(), IN.texture(), IN.farModel(),
                IN.farTexture(), Map.of("animations/x.animation.json", b("{\"y\":3}")));
        assertTrue(keys.add(RegionCache.key(otherAnimation, spec, GunSpec.Cover.FULL, "1.2.0")));
        GunInputs noFar = new GunInputs("ak47", IN.display(), IN.model(), IN.texture(), null, null, IN.animations());
        assertTrue(keys.add(RegionCache.key(noFar, spec, GunSpec.Cover.FULL, "1.2.0")));
    }

    @Test
    void keptAndReadBack() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "a".repeat(64);
        assertNull(cache.get(key));
        RegionGenerator.Bins bins = new RegionGenerator.Bins(new byte[]{1, 2, 3}, null, new byte[]{4}, LAYOUT);
        cache.put(key, bins);
        RegionGenerator.Bins back = cache.get(key);
        assertArrayEquals(bins.main(), back.main());
        assertNull(back.lod());
        assertArrayEquals(bins.mags(), back.mags());
        assertEquals(LAYOUT, back.layout());
        assertTrue(cache.size() > 0);
        assertEquals(cache.size(), new RegionCache(dir, 1 << 20).size(), "counted again when opened");
    }

    /** A region without a far model is kept without a far key. */
    /** Packing one stops between two pieces of 64 KB when it is told to, and then leaves nothing behind. */
    @Test
    void oneGivenUpAsItIsPackedIsNotKept() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "9".repeat(64);
        RegionGenerator.Bins bins = new RegionGenerator.Bins(SmallRegions.noise((128 << 10) + 10),
                SmallRegions.noise(64 << 10), null, LAYOUT);
        int[] pieces = {0};
        assertThrows(RegionCheckpoint.Stopped.class, () -> cache.put(key, bins, () -> {
            if (++pieces[0] == 3) {
                throw new RegionCheckpoint.Stopped();
            }
        }));
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals(List.of(), files.toList());
        }
        assertEquals(0, cache.size());
        pieces[0] = 10;
        assertTrue(cache.put(key, bins, () -> pieces[0]++));
        assertEquals(14, pieces[0]);
        assertArrayEquals(bins.main(), cache.get(key).main());
    }

    @Test
    void anEmptiedOneKeepsNothingOfBefore() throws IOException {
        String region = "1".repeat(64);
        String refused = "2".repeat(64);
        RegionCache cache = RegionCache.emptied(dir.resolve("loop"), 1 << 20);
        assertTrue(cache.usable());
        assertTrue(cache.put(region, new RegionGenerator.Bins(new byte[]{1}, null, null, LAYOUT)));
        assertTrue(cache.fail(refused, "no faces"));
        Files.write(dir.resolve("loop").resolve("mine.txt"), new byte[]{1});
        RegionCache after = RegionCache.emptied(dir.resolve("loop"), 1 << 20);
        assertEquals(-1, after.kept(region));
        assertEquals(-1, after.kept(refused));
        assertTrue(Files.exists(dir.resolve("loop").resolve("mine.txt")), "only what a cache keeps is deleted");
    }

    @Test
    void noFarKeyIsKeptAsNone() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "7".repeat(64);
        LayoutKey.Keys nearOnly = new LayoutKey.Keys("d".repeat(64), null);
        cache.put(key, new RegionGenerator.Bins(new byte[]{1}, null, null, nearOnly));
        assertEquals(nearOnly, cache.get(key).layout());
    }

    /**
     * The layout keys are not part of a region's key, and keys of another version are read as none: the region stands
     * and only its keys are worked out again ({@code RegionService}).
     */
    @Test
    void keysOfAnotherVersionAreReadAsNone() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "8".repeat(64);
        Files.write(dir.resolve(key + ".region"), RegionCache.encode(key,
                new RegionGenerator.Bins(new byte[]{5, 6}, null, null, LAYOUT), LayoutKey.VERSION - 1));
        RegionGenerator.Bins back = cache.get(key);
        assertArrayEquals(new byte[]{5, 6}, back.main());
        assertNull(back.layout());
        assertTrue(Files.exists(dir.resolve(key + ".region")), "kept: the region is good");
        // kept again with its keys, read back with them
        cache.put(key, back.with(LAYOUT));
        assertEquals(LAYOUT, cache.get(key).layout());
    }

    /** The format a region is kept in is this one's: one of the format before is not read. */
    @Test
    void theFormatIsThree() {
        assertEquals(3, RegionCache.FORMAT);
        byte[] raw = RegionCache.encode("6".repeat(64), new RegionGenerator.Bins(new byte[]{1}, null, null, LAYOUT));
        assertEquals(3, java.nio.ByteBuffer.wrap(raw, 4, 4).getInt());
        byte[] older = raw.clone();
        java.nio.ByteBuffer.wrap(older, 4, 4).putInt(2);
        assertNull(RegionCache.decode(older, "6".repeat(64)));
    }

    @Test
    void whatDoesNotReadIsNotUsedAndGoes() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "b".repeat(64);
        byte[] good = RegionCache.encode(key,
                new RegionGenerator.Bins(SmallRegions.noise(100), new byte[5], null, LAYOUT));
        byte[][] bad = {Arrays.copyOf(good, good.length - 3), Arrays.copyOf(good, 10), new byte[0],
                RegionCache.encode("c".repeat(64), new RegionGenerator.Bins(new byte[1], null, null, LAYOUT)),
                RegionCache.encode(key, new RegionGenerator.Bins(SmallRegions.noise(100), new byte[5], null,
                        new LayoutKey.Keys("not a layout", null))),
                RegionCache.encode(key, new RegionGenerator.Bins(SmallRegions.noise(100), new byte[5], null,
                        new LayoutKey.Keys("d".repeat(64), "not a layout"))),
                withByte(good, 4, (byte) 9)};
        for (byte[] b : bad) {
            Files.write(dir.resolve(key + ".region"), b);
            assertNull(cache.get(key));
            assertFalse(Files.exists(dir.resolve(key + ".region")), "deleted");
        }
        assertThrows(IllegalArgumentException.class, () -> cache.get("../x"));
    }

    /**
     * One bit wrong anywhere in what is kept is found out, by the checksum its stream ends with if by nothing else: in a
     * region kept with this version's layout keys and in one with another's, whose keys are not looked at.
     */
    @Test
    void aBitWrongAnywhereIsFoundOut() {
        String key = "a".repeat(64);
        byte[] main = SmallRegions.noise(3000);   // kept nearly as it is, so that most bits are the region's own
        RegionGenerator.Bins bins = new RegionGenerator.Bins(main, null, null, LAYOUT);
        for (int version : new int[]{LayoutKey.VERSION, LayoutKey.VERSION - 1}) {
            byte[] good = RegionCache.encode(key, bins, version);
            assertArrayEquals(main, RegionCache.decode(good, key).main());
            int taken = 0;
            for (int at = 0; at < good.length; at += 7) {
                RegionGenerator.Bins back = RegionCache.decode(withByte(good, at, (byte) (good[at] ^ 1 << at % 8)), key);
                // zlib's own head has bits that say nothing of what is in it
                if (back != null) {
                    assertArrayEquals(main, back.main(), "byte " + at + ", keys of version " + version);
                    taken++;
                }
            }
            assertTrue(taken <= 1, taken + " of them taken");
        }
    }

    /** A texel file that says that many texels and has as many bytes, all of them zero. */
    private static byte[] says(int texels) {
        byte[] b = new byte[SkinTexels.HEAD + texels * SkinTexels.TEXEL_BYTES];
        System.arraycopy(SmallRegions.noise(0), 0, b, 0, SkinTexels.HEAD);
        java.nio.ByteBuffer.wrap(b).putInt(18, texels);
        return b;
    }

    /**
     * What is packed small may be large: three files, each within what one may have, come to twice a region. Their heads
     * are looked at first, and nothing is unpacked past one region.
     */
    @Test
    void moreThanOneRegionIsNotUnpacked() {
        String key = "a".repeat(64);
        int half = RegionLimits.REGION_PIXELS / 2;
        byte[] whole = RegionCache.encode(key, new RegionGenerator.Bins(says(half), says(half), null, LAYOUT));
        assertEquals(says(half).length, RegionCache.decode(whole, key).lod().length, "as large as one may be");
        assertNull(RegionCache.decode(RegionCache.encode(key, new RegionGenerator.Bins(says(half), says(half), says(1),
                LAYOUT)), key));
        // a file longer or shorter than its head says, or of no size a texture has
        for (int texels : new int[]{0, 2, -1, Integer.MAX_VALUE}) {
            byte[] lie = says(1);
            java.nio.ByteBuffer.wrap(lie).putInt(18, texels);
            assertNull(RegionCache.decode(RegionCache.encode(key, new RegionGenerator.Bins(lie, null, null, LAYOUT)),
                    key), texels + " said");
        }
    }

    /**
     * What memory ran out over is not read again in this game, and not deleted: it may well be a region. Worked out
     * anew it is read as any.
     */
    @Test
    void whatIsSkippedIsNotReadInThisGame() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "a".repeat(64);
        RegionGenerator.Bins bins = new RegionGenerator.Bins(SmallRegions.noise(100), null, null, LAYOUT);
        cache.put(key, bins);
        cache.skip(key);
        assertNull(cache.get(key));
        assertEquals(-1, cache.kept(key), "to be worked out as if there were none");
        assertArrayEquals(bins.main(), new RegionCache(dir, 1 << 20).get(key).main(), "the next game's");
        cache.put(key, bins);
        assertArrayEquals(bins.main(), cache.get(key).main());
        assertTrue(cache.kept(key) > 0);
    }

    /** Keys of another version may be laid out otherwise, but not take any amount of room. */
    @Test
    void whatFollowsARegionWithKeysOfAnotherVersionIsBounded() throws IOException {
        String key = "a".repeat(64);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int more : new int[]{100, 1 << 26}) {
            out.reset();
            out.write(RegionCache.encode(key, new RegionGenerator.Bins(new byte[1], null, null, LAYOUT)), 0, 72);
            try (java.io.DataOutputStream body = new java.io.DataOutputStream(
                    new java.util.zip.DeflaterOutputStream(out))) {
                body.writeInt(1);
                body.writeByte(5);
                body.writeInt(-1);
                body.writeInt(-1);
                body.writeInt(LayoutKey.VERSION + 1);
                byte[] zeros = new byte[1 << 16];
                for (int left = more; left > 0; left -= zeros.length) {
                    body.write(zeros, 0, Math.min(left, zeros.length));
                }
            }
            assertEquals(more == 100, RegionCache.decode(out.toByteArray(), key) != null, more + " bytes");
        }
    }

    private static byte[] withByte(byte[] b, int at, byte v) {
        byte[] c = b.clone();
        c[at] = v;
        return c;
    }

    @Test
    void refusalsAreKeptUnderTheLimitsTheyWereMadeUnder() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "d".repeat(64);
        assertNull(cache.failed(key));
        cache.fail(key, "no faces\nto paint" + "x".repeat(1000));
        String why = cache.failed(key);
        assertTrue(why.startsWith("no faces to paint"));
        assertEquals(RegionCache.MAX_REASON, why.length());
        // made under other limits: not taken for a refusal under these
        Files.writeString(dir.resolve(key + ".failed"), underOtherLimits("no faces"));
        assertNull(cache.failed(key));
    }

    @Test
    void pastCapacityTheLeastLatelyUsedGo() throws IOException {
        RegionCache cache = new RegionCache(dir, 3000);
        String[] keys = {"1".repeat(64), "2".repeat(64), "3".repeat(64)};
        long t = System.currentTimeMillis() - 100_000;
        for (String k : keys) {
            // deflates to about itself
            cache.put(k, new RegionGenerator.Bins(SmallRegions.noise(1200), null, null, LAYOUT));
            Files.setLastModifiedTime(dir.resolve(k + ".region"), FileTime.fromMillis(t += 1000));
        }
        assertNull(cache.get(keys[0]), "the oldest went");
        assertNotEquals(null, cache.get(keys[2]));
        assertTrue(cache.size() <= 3000);
    }

    @Test
    void whatIsKeptIsKnownWithoutReadingItAndCountsAsUsed() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String region = "7".repeat(64);
        String refused = "8".repeat(64);
        assertEquals(-1, cache.kept(region));
        assertTrue(cache.put(region, new RegionGenerator.Bins(new byte[]{1, 2}, null, null, LAYOUT)));
        assertTrue(cache.fail(refused, "no faces"));
        Path f = dir.resolve(region + ".region");
        assertEquals(Files.size(f), cache.kept(region));
        assertEquals(Files.size(dir.resolve(refused + ".failed")), cache.kept(refused));
        // marked as used again only once in a while, so that asking after every gun at each start writes nothing
        FileTime anHourAgo = FileTime.fromMillis(System.currentTimeMillis() / 1000 * 1000 - 3_600_000L);
        Files.setLastModifiedTime(f, anHourAgo);
        cache.kept(region);
        assertEquals(anHourAgo, Files.getLastModifiedTime(f));
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() - 200_000_000L));
        cache.kept(region);
        assertTrue(Files.getLastModifiedTime(f).toMillis() > System.currentTimeMillis() - 60_000);
        Files.writeString(dir.resolve(refused + ".failed"), underOtherLimits("no faces"));
        assertEquals(-1, cache.kept(refused), "a refusal under other limits is none");
    }

    @Test
    void aDirectoryThatCannotBeMadeKeepsNothing() throws IOException {
        Path file = dir.resolve("taken");
        Files.write(file, new byte[1]);
        RegionCache cache = new RegionCache(file.resolve("regions"), 1 << 20);
        String key = "e".repeat(64);
        assertFalse(cache.put(key, new RegionGenerator.Bins(new byte[]{1}, null, null, LAYOUT)));
        assertNull(cache.get(key));
        assertFalse(cache.fail(key, "no"));
        assertNull(cache.failed(key));
        assertEquals(-1, cache.kept(key));
        assertFalse(cache.usable());
    }

    @Test
    void aRefusalUnderOtherLimitsGoes() throws IOException {
        RegionCache cache = new RegionCache(dir, 1 << 20);
        String key = "f".repeat(64);
        String good = new String(RegionCache.refused("no faces"), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(key + ".failed"), good);
        assertEquals("no faces", cache.failed(key), "what the ones below are changes of");
        for (String other : List.of(underOtherLimits("no faces"), good.replaceFirst("[0-9]+", "0"),
                good.replaceFirst("layout [0-9]+", "layout 0"))) {
            assertNotEquals(good, other);
            Files.writeString(dir.resolve(key + ".failed"), other);
            assertNull(cache.failed(key), other);
            assertFalse(Files.exists(dir.resolve(key + ".failed")), other);
        }
    }

    /** A refusal as this version writes it, but for its second line, what the generator would take. */
    static String underOtherLimits(String why) {
        String[] lines = new String(RegionCache.refused(why), StandardCharsets.UTF_8).split("\n", 3);
        return lines[0] + "\n" + lines[1].replaceFirst("[0-9]+", "1") + "\n" + lines[2];
    }

    @Test
    void oldTemporaryFilesAreCleared() throws IOException {
        Path old = dir.resolve("x.region.tmp-1");
        Path fresh = dir.resolve("y.region.tmp-2");
        Files.write(old, new byte[1]);
        Files.write(fresh, new byte[1]);
        Files.setLastModifiedTime(old, FileTime.fromMillis(System.currentTimeMillis() - 7_200_000L));
        RegionCache cache = new RegionCache(dir, 1 << 20);
        assertTrue(Files.exists(old), "nothing is touched until it is used");
        cache.size();
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(fresh));
    }
}
