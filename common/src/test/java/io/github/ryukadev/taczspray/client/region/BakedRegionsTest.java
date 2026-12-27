package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.PackGun;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.ShellGuess;
import io.github.ryukadev.taczspray.region.SmallRegions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The file of regions a pack ships with: what is written is read, and what was not written so is not used. */
class BakedRegionsTest {
    private static final String VERSIONS = "sample 1";
    private static final String ABOUT = "made by hand";
    private static final String KEY = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String LAST = "f".repeat(64);
    /**
     * A whole file, put together from the format's description by a program that shares nothing with this one: "sample
     * 1", "made by hand", the region of ak47_full (3 bytes, no far model, magazines of 2, keyed by layout version 2)
     * under {@link #KEY}, and a refusal made under no limits this mod has had under {@link #LAST}. When it is not read
     * any more, files already shipped are not either: that is a new {@link BakedRegions#FORMAT}, {@link
     * RegionCache#FORMAT} or {@link LayoutKey#VERSION}, and a sample made anew.
     */
    private static final byte[] SAMPLE = HexFormat.of().parseHex("""
            54535242414b454400000001000873616d706c652031000c6d6164652062792068616e6400000002000102030405060708090a0b
            0c0d0e0f101112131415161718191a1b1c1d1e1f010000006809616b34375f66756c6cffffffffffffffffffffffffffffffffff
            ffffffffffffffffffffffffffffff0200000041157061636b3a6d345f646973706c6179207368656c6c5d0dd4b6ff64a3579f24
            49c8aeb6e10c32dbdbf85824169b65eac7f10d896e27545352470000000330303031303230333034303530363037303830393061
            306230633064306530663130313131323133313431353136313731383139316131623163316431653166789c63606060666462fe
            0f040c0c0c4c2cac2092c1218542c0c00000b7401d537461637a737072617920726567696f6e20726566757365642030206c6179
            6f757420300a6d61646520756e646572206e6f206c696d6974730a6e6f206d6f64656c
            """.replaceAll("\\s", ""));

    @TempDir
    Path dir;
    private final List<String> said = new ArrayList<>();

    private Path file() {
        return dir.resolve(BakedRegions.NAME);
    }

    private BakedRegions open(byte[] bytes) throws IOException {
        Files.write(file(), bytes);
        said.clear();
        return new BakedRegions(file(), VERSIONS, said::add);
    }

    @Test
    void theSampleIsRead() throws IOException {
        BakedRegions baked = open(SAMPLE);
        RegionGenerator.Bins bins = baked.get(KEY);
        assertArrayEquals(new byte[]{1, 2, 3}, bins.main());
        assertNull(bins.lod());
        assertArrayEquals(new byte[]{4, 5}, bins.mags());
        assertEquals(new LayoutKey.Keys("d".repeat(64), null), bins.layout());
        assertTrue(baked.holds(KEY));
        assertNull(baked.failed(KEY), "a region, not a refusal");
        assertFalse(baked.holds(LAST), "a refusal, not a region");
        assertNull(baked.get(LAST));
        assertNull(baked.failed(LAST), "made under other limits: asked again, and nothing wrong with the file");
        assertNull(baked.get("a".repeat(64)));
        assertEquals("pack:m4_display shell", baked.slots().get(LAST).name());
        assertEquals(new BakedRegions.State(ABOUT, 2, SAMPLE.length, 0, 0, null), baked.state());
        assertEquals(List.of(), said);
    }

    @Test
    void theSampleIsWhatIsWritten() throws IOException {
        // the entries' bytes are given: how small zlib makes them is the machine's matter
        BakedRegions baked = open(SAMPLE);
        Map<String, byte[]> bodies = new TreeMap<>();
        List<BakedWriter.Entry> entries = new ArrayList<>();
        for (String key : List.of(KEY, LAST)) {
            BakedRegions.Slot s = baked.slots().get(key);
            bodies.put(key, Arrays.copyOfRange(SAMPLE, (int) s.at(), (int) s.at() + s.length()));
            entries.add(new BakedWriter.Entry(key, s.refusal(), s.length(), s.name()));
        }
        Path again = dir.resolve("again.bin");
        assertEquals(SAMPLE.length, BakedWriter.write(again, VERSIONS, ABOUT, entries, bodies::get));
        assertArrayEquals(SAMPLE, Files.readAllBytes(again));
        // an entry that is not as long as was said is not written as if it were
        bodies.put(KEY, new byte[1]);
        assertThrows(IOException.class, () -> BakedWriter.write(again, VERSIONS, ABOUT, entries, bodies::get));
    }

    /** As the mod writes and reads them: regions and refusals of its own. */
    @Test
    void whatIsWrittenIsReadBack() throws IOException {
        RegionGenerator.Bins bins = new RegionGenerator.Bins(SmallRegions.noise(5000), new byte[]{7}, null,
                new LayoutKey.Keys("d".repeat(64), "9".repeat(64)));
        Map<String, byte[]> bodies = new TreeMap<>(Map.of(KEY, RegionCache.encode(KEY, bins),
                LAST, RegionCache.refused("no model\nat all")));
        BakedWriter.write(file(), VERSIONS, "caf\u00e9 " + "x".repeat(400), entries(bodies, "n\u00e9 " + "y".repeat(400)),
                bodies::get);
        BakedRegions baked = new BakedRegions(file(), VERSIONS, said::add);
        assertArrayEquals(bins.lod(), baked.get(KEY).lod());
        assertEquals(bins.layout(), baked.get(KEY).layout());
        assertEquals("no model at all", baked.failed(LAST));
        // for people, so what does not fit is cut and not refused
        assertEquals("caf? " + "x".repeat(251), baked.state().about());
        assertEquals("n? " + "y".repeat(252), baked.slots().get(KEY).name());
        assertEquals(List.of(), said);
        // a refusal of a generator that would take less: asked again, and nothing wrong with the file
        bodies.put(LAST, RegionCacheTest.underOtherLimits("no model").getBytes(StandardCharsets.UTF_8));
        BakedWriter.write(file(), VERSIONS, ABOUT, entries(bodies, "n"), bodies::get);
        assertNull(new BakedRegions(file(), VERSIONS, said::add).failed(LAST));
        assertEquals(List.of(), said);
    }

    private static List<BakedWriter.Entry> entries(Map<String, byte[]> bodies, String name) {
        return bodies.entrySet().stream().map(e -> new BakedWriter.Entry(e.getKey(), e.getKey().equals(LAST),
                e.getValue().length, name)).toList();
    }

    @Test
    void noFileIsNothingToTell() {
        BakedRegions baked = new BakedRegions(file(), VERSIONS, said::add);
        assertNull(baked.get(KEY));
        assertNull(baked.failed(KEY));
        assertEquals(new BakedRegions.State(null, 0, 0, 0, 0, null), baked.state());
        assertEquals(List.of(), said);
    }

    // ---- a head put together field by field, its sum made anew after each change: only the check under test can tell

    /** One entry as the head has it. */
    private record Head(byte[] key, int kind, int length, String name) {
    }

    private static byte[] signed(int format, String versions, String about, int count, List<Head> heads, int bodies)
            throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write("TSRBAKED".getBytes(StandardCharsets.US_ASCII));
        out.writeInt(format);
        for (String s : new String[]{versions, about}) {
            out.writeShort(s.length());
            out.write(s.getBytes(StandardCharsets.ISO_8859_1));
        }
        out.writeInt(count);
        for (Head h : heads) {
            out.write(h.key());
            out.writeByte(h.kind());
            out.writeInt(h.length());
            out.writeByte(h.name().length());
            out.write(h.name().getBytes(StandardCharsets.ISO_8859_1));
        }
        return bodied(bytes.toByteArray(), bodies);
    }

    private static byte[] bodied(byte[] head, int bodies) {
        byte[] sum;
        try {
            sum = MessageDigest.getInstance("SHA-256").digest(head);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        return ByteBuffer.allocate(head.length + 32 + bodies).put(head).put(sum).array();
    }

    private static byte[] key(int last) {
        byte[] k = new byte[32];
        k[31] = (byte) last;
        return k;
    }

    private void assertUnused(byte[] bytes, String why) throws IOException {
        BakedRegions baked = open(bytes);
        assertNull(baked.get(HexFormat.of().formatHex(key(1))), why);
        assertNull(baked.failed(HexFormat.of().formatHex(key(1))), why);
        assertEquals(Map.of(), baked.slots(), why);
        assertEquals(1, said.size(), why + ": told once, " + said);
        assertTrue(said.get(0).contains(why), why + ": " + said);
        assertNotNull(baked.state().unused(), why);
        assertArrayEquals(bytes, Files.readAllBytes(file()), "never changed");
    }

    @Test
    void aHeadThatIsNotOneIsNotUsedHoweverWellSigned() throws IOException {
        Head one = new Head(key(1), 1, 10, "one");
        Head two = new Head(key(2), 2, 5, "two");
        // as it should be: what the changes below are changes of
        BakedRegions good = open(signed(1, VERSIONS, ABOUT, 2, List.of(one, two), 15));
        assertEquals(2, good.slots().size());
        assertEquals(List.of(), said);

        assertUnused(signed(1, VERSIONS, ABOUT, 2, List.of(two, one), 15), "out of order");
        assertUnused(signed(1, VERSIONS, ABOUT, 2, List.of(one, one), 20), "out of order");
        // the first key after another whose first bit is set: compared as bytes are, not as numbers with a sign
        byte[] high = key(0);
        high[0] = (byte) 0x80;
        assertUnused(signed(1, VERSIONS, ABOUT, 2, List.of(new Head(high, 1, 10, "h"), one), 20), "out of order");
        assertEquals(2, open(signed(1, VERSIONS, ABOUT, 2, List.of(one, new Head(high, 1, 10, "h")), 20)).slots()
                .size());

        assertUnused(signed(1, VERSIONS, ABOUT, 2, List.of(one, two), 14), "come to");
        assertUnused(signed(1, VERSIONS, ABOUT, 2, List.of(one, two), 16), "come to");
        // with as many bytes after the head as it says where there can be, so that they come to the file's end
        for (int length : new int[]{0, -1, Integer.MIN_VALUE, RegionCache.MAX_KEPT + 1, Integer.MAX_VALUE}) {
            assertUnused(signed(1, VERSIONS, ABOUT, 1, List.of(new Head(key(1), 1, length, "")), 0),
                    "an entry says it has " + length + " bytes");
        }
        assertUnused(signed(1, VERSIONS, ABOUT, 1, List.of(new Head(key(1), 2, 8193, "")), 8193), "says it has 8193");
        // lengths each within its bound that come to 2^32 more than there is: right to an int, which holds none of that
        List<Head> many = new ArrayList<>();
        for (long left = (1L << 32) + 10; left > 0; left -= many.get(many.size() - 1).length()) {
            many.add(new Head(key(many.size() + 1), 1, (int) Math.min(left, RegionCache.MAX_KEPT), ""));
        }
        assertTrue(many.size() < 128, "its keys rise");
        assertUnused(signed(1, VERSIONS, ABOUT, many.size(), many, 10), "come to");

        assertUnused(signed(1, VERSIONS, ABOUT, 1, List.of(new Head(key(1), 0, 10, "")), 10), "kind 0");
        assertUnused(signed(1, VERSIONS, ABOUT, 1, List.of(new Head(key(1), 3, 10, "")), 10), "kind 3");
        for (int count : new int[]{-1, BakedRegions.MAX_ENTRIES + 1, Integer.MAX_VALUE}) {
            assertUnused(signed(1, VERSIONS, ABOUT, count, List.of(one), 10), count + " entries");
        }
        assertUnused(signed(1, VERSIONS, ABOUT, 1, List.of(new Head(key(1), 1, 10, "a\nb")), 10), "a line");
        assertUnused(signed(1, VERSIONS, ABOUT, 1, List.of(new Head(key(1), 1, 10, "\u00e9")), 10), "a line");
        assertUnused(signed(1, VERSIONS, "a\u001b[31m", 1, List.of(one), 10), "a line");
        assertUnused(signed(1, VERSIONS, "a".repeat(257), 1, List.of(one), 10), "a line of 257");
    }

    /** Cut anywhere, or with one bit of its head wrong anywhere, a file is not used; and is never a fault. */
    @Test
    void aFileCutShortOrDamagedIsNotUsed() throws IOException {
        for (int length = 0; length < SAMPLE.length; length++) {
            BakedRegions cut = open(Arrays.copyOf(SAMPLE, length));
            assertNull(cut.get(KEY), length + " bytes");
            assertNotNull(cut.state().unused(), length + " bytes");
        }
        int head = (int) open(SAMPLE).slots().get(KEY).at();
        for (int at = 0; at < head; at++) {
            for (int bit = 0; bit < 8; bit++) {
                byte[] bad = SAMPLE.clone();
                bad[at] ^= 1 << bit;
                BakedRegions baked = open(bad);
                assertNull(baked.get(KEY), "byte " + at);
                assertNotNull(baked.state().unused(), "byte " + at);
            }
        }
        assertUnused(new byte[5000], "no file of baked regions");
        Files.delete(file());
        Files.createDirectory(file());
        BakedRegions folder = new BakedRegions(file(), VERSIONS, said::add);
        assertNull(folder.get(KEY));
        assertNotNull(folder.state().unused());
    }

    /** Made by another version, a file is whole and out of date: that is what is told, with both versions. */
    @Test
    void aFileOfOtherVersionsNeedsBakingAgain() throws IOException {
        Head one = new Head(key(1), 1, 10, "one");
        assertUnused(signed(1, "sample 0", ABOUT, 1, List.of(one), 10), "it was made for [sample 0], and this game has ["
                + VERSIONS + "]: it needs baking again");
        // whatever comes after the format is another format's
        assertUnused(bodied(ByteBuffer.allocate(40).put("TSRBAKED".getBytes(StandardCharsets.US_ASCII)).putInt(2)
                .array(), 0), "needs baking again");
        for (String s : said) {
            assertFalse(s.contains("damaged") || s.contains("does not read"), s);
        }
    }

    /** What decides keys and what is kept is in the versions a file is made for, so that raising any is told so. */
    @Test
    void theVersionsNameAllThatDecidesRegions() {
        assertEquals("generator " + RegionGenerator.VERSION + ", files " + GunInputs.KEY_VERSION + ", pack guns "
                + PackGun.VERSION + ", guess " + ShellGuess.VERSION + ", kept " + RegionCache.FORMAT + ", TaCZ 1.1.8",
                BakedRegions.versions("1.1.8"));
        assertTrue(BakedRegions.versions("1.2.0").length() <= BakedRegions.MAX_TEXT);
        assertTrue(BakedRegions.printable(BakedRegions.versions("1.2.0")));
    }

    /** An entry whose bytes are damaged costs only itself: the file's others are used. */
    @Test
    void anEntryThatDoesNotReadCostsOnlyItself() throws IOException {
        RegionGenerator.Bins bins = new RegionGenerator.Bins(new byte[]{1}, null, null,
                new LayoutKey.Keys("d".repeat(64), null));
        TreeMap<String, byte[]> bodies = new TreeMap<>();
        for (int i = 1; i <= 9; i++) {
            String k = HexFormat.of().formatHex(key(i));
            // the last is another entry's: whole, and not what its key says
            bodies.put(k, i == 1 ? RegionCache.encode(k, bins) : i == 9 ? bodies.firstEntry().getValue().clone()
                    : new byte[20]);
        }
        BakedWriter.write(file(), VERSIONS, ABOUT, bodies.entrySet().stream().map(e -> new BakedWriter.Entry(e.getKey(),
                false, e.getValue().length, "entry " + e.getKey().charAt(63))).toList(), bodies::get);
        BakedRegions baked = new BakedRegions(file(), VERSIONS, said::add);
        for (int turn = 0; turn < 2; turn++) {
            for (String k : bodies.keySet()) {
                assertEquals(k.equals(bodies.firstKey()), baked.get(k) != null, k);
                assertEquals(k.equals(bodies.firstKey()), baked.holds(k), k);
            }
        }
        assertEquals(8, baked.state().bad());
        assertNull(baked.state().unused());
        assertEquals(5, said.size(), "told of one by one up to five: " + said);
        assertTrue(said.get(0).contains("entry 2"), said.toString());
    }

    /** The file is replaced while the game runs (a launcher updates the pack): told once, and nothing of it is used. */
    @Test
    void aFileChangedWhileTheGameRunsIsNotUsedUntilARestart() throws IOException {
        for (int how = 0; how < 3; how++) {
            BakedRegions baked = open(SAMPLE);
            assertNotNull(baked.get(KEY));
            switch (how) {
                case 0 -> Files.write(file(), Arrays.copyOf(SAMPLE, SAMPLE.length + 1));
                // of the same length, as one made of the same guns may be
                case 1 -> Files.setLastModifiedTime(file(), java.nio.file.attribute.FileTime.fromMillis(12345));
                default -> Files.delete(file());
            }
            assertNull(baked.get(KEY), "way " + how);
            assertNull(baked.failed(LAST), "way " + how);
            assertFalse(baked.holds(KEY), "way " + how);
            assertEquals(1, said.size(), said.toString());
            assertTrue(said.get(0).contains("after a restart"), said.get(0));
            assertTrue(baked.state().unused().contains("after a restart"));
        }
    }

    /** Nothing holds the file open between reads: another may take its place at any time. */
    @Test
    void theFileMayBeReplacedAtAnyTime() throws IOException {
        BakedRegions baked = open(SAMPLE);
        assertNotNull(baked.get(KEY));
        Path other = dir.resolve("other.bin");
        Files.write(other, new byte[1]);
        Files.move(other, file(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertEquals(1, Files.size(file()));
    }

    private Path other(Map<String, byte[]> bodies, String about) throws IOException {
        Path by = dir.resolve("by.bin");
        BakedWriter.write(by, VERSIONS, about, entries(new TreeMap<>(bodies), "n"), bodies::get);
        return by;
    }

    /** One baked in this game is used at once, and nothing found of the one before counts against it. */
    @Test
    void aFilePutInItsPlaceIsUsedFromThenOn() throws IOException {
        RegionGenerator.Bins bins = new RegionGenerator.Bins(SmallRegions.noise(3000), null, null,
                new LayoutKey.Keys("d".repeat(64), null));
        byte[] region = RegionCache.encode(KEY, bins);
        byte[] refusal = RegionCache.refused("no model");
        // where there was none
        BakedRegions baked = new BakedRegions(file(), VERSIONS, said::add);
        assertNull(baked.get(KEY));
        assertEquals(Set.of(KEY), baked.replace(other(Map.of(KEY, region, LAST, refusal), "one")));
        assertArrayEquals(bins.main(), baked.get(KEY).main());
        assertEquals("no model", baked.failed(LAST));
        assertEquals("one", baked.state().about());
        assertEquals(1, baked.state().refused());
        // over one with an entry that does not read
        baked.replace(other(Map.of(KEY, new byte[region.length], LAST, refusal), "two"));
        assertNull(baked.get(KEY));
        assertFalse(baked.holds(KEY));
        assertEquals(1, baked.state().bad());
        said.clear();
        baked.replace(other(Map.of(KEY, region), "three"));
        assertArrayEquals(bins.main(), baked.get(KEY).main());
        assertNull(baked.failed(LAST));
        assertEquals(new BakedRegions.State("three", 1, Files.size(file()), 0, 0, null), baked.state());
        // over one that was not used
        baked = open(new byte[]{1, 2, 3});
        assertNull(baked.get(KEY));
        assertNotNull(baked.state().unused());
        said.clear();
        baked.replace(other(Map.of(KEY, region), "four"));
        assertTrue(baked.holds(KEY));
        assertNull(baked.state().unused());
        // changed by another program since, it is as any other
        Files.setLastModifiedTime(file(), java.nio.file.attribute.FileTime.fromMillis(12345));
        assertNull(baked.get(KEY));
        assertTrue(said.get(0).contains("after a restart"), said.toString());
    }

    /** What was read of the file before, and is found wrong after another took its place, is not that one's fault. */
    @Test
    void anEntryFoundWrongIsOfTheFileItWasReadOf() throws IOException {
        RegionGenerator.Bins bins = new RegionGenerator.Bins(SmallRegions.noise(3000), null, null,
                new LayoutKey.Keys("d".repeat(64), null));
        byte[] region = RegionCache.encode(KEY, bins);
        BakedRegions baked = new BakedRegions(file(), VERSIONS, said::add);
        baked.replace(other(Map.of(KEY, region), "one"));
        assertNotNull(baked.get(KEY));
        baked.replace(other(Map.of(KEY, region), "two"));
        baked.ignore(KEY);
        baked.skip(KEY);
        assertTrue(baked.holds(KEY));
        assertEquals(0, baked.state().bad());
        assertNotNull(baked.get(KEY));
        baked.ignore(KEY);
        assertFalse(baked.holds(KEY));
        assertEquals(1, baked.state().bad());
        // and where there was no file yet, it was another store's
        Files.delete(file());
        BakedRegions first = new BakedRegions(file(), VERSIONS, said::add);
        assertNull(first.get(KEY));
        first.replace(other(Map.of(KEY, region), "three"));
        first.ignore(KEY);
        assertTrue(first.holds(KEY));
    }

    @Test
    void aFileThatCannotTakeItsPlaceChangesNothing() throws IOException {
        BakedRegions baked = open(SAMPLE);
        Path by = Files.write(dir.resolve("by.bin"), Arrays.copyOf(SAMPLE, SAMPLE.length - 1));
        assertThrows(IOException.class, () -> baked.replace(by));
        assertThrows(IOException.class, () -> baked.replace(dir.resolve("none.bin")));
        assertNotNull(baked.get(KEY));
        assertArrayEquals(SAMPLE, Files.readAllBytes(file()));
        assertEquals(List.of(), said);
    }

    /** A region asked for while the file is replaced, again and again: always there, and nothing said of the file. */
    @Test
    void whoReadsWhileItIsReplacedHasTheOneOrTheOther() throws Exception {
        List<RegionGenerator.Bins> each = new ArrayList<>();
        for (int k = 0; k < 2; k++) {
            each.add(new RegionGenerator.Bins(SmallRegions.noise(40_000 + 9000 * k), null, null,
                    new LayoutKey.Keys("d".repeat(64), null)));
        }
        List<String> told = java.util.Collections.synchronizedList(new ArrayList<>());
        BakedRegions baked = new BakedRegions(file(), VERSIONS, told::add);
        baked.replace(other(Map.of(KEY, RegionCache.encode(KEY, each.get(0))), "0"));
        java.util.concurrent.atomic.AtomicBoolean over = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Thread> readers = new ArrayList<>();
        for (int k = 0; k < 3; k++) {
            Thread t = new Thread(() -> {
                while (!over.get()) {
                    RegionGenerator.Bins got = baked.get(KEY);
                    if (got == null || each.stream().noneMatch(b -> Arrays.equals(b.main(), got.main()))) {
                        wrong.add(got == null ? "none" : "neither");
                        return;
                    }
                    reads.incrementAndGet();
                }
            });
            readers.add(t);
            t.start();
        }
        try {
            for (int k = 1; k <= 60; k++) {
                baked.replace(other(Map.of(KEY, RegionCache.encode(KEY, each.get(k % 2))), "" + k));
            }
        } finally {
            over.set(true);
            for (Thread t : readers) {
                t.join();
            }
        }
        assertEquals(List.of(), wrong);
        assertEquals(List.of(), told);
        assertTrue(reads.get() > 0);
        assertEquals("60", baked.state().about());
    }
}
