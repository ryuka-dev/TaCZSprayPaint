package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wear ranks and grime against {@link RanksReference}, the way they were worked out before: the same to the bit,
 * on made-up samples, on values chosen to sit on the ranks' edges (ties, -0.0 and 0.0, NaN), and on the default gun
 * packs' own regions; with a fresh {@link SkinAlgo.Work} and with one left longer and full by a larger composition.
 */
class RanksParityTest {
    /** A work already grown past anything below and full of what a larger composition left. */
    private static SkinAlgo.Work used() {
        SkinAlgo.Work work = new SkinAlgo.Work();
        SkinAlgo.wearRanks(samples(new SplittableRandom(99), 70_000, 70_000), 0.25, 5, 9, work);
        return work;
    }

    /** Samples at random places, axes and exposures: the first {@code standing} of them standing. */
    private static SkinTexels.Samples samples(SplittableRandom random, int count, int standing) {
        SkinTexels.Samples s = new SkinTexels.Samples(count, 64, 1, standing);
        double reach = 1 + random.nextDouble() * 40;
        for (int k = 0; k < count; k++) {
            for (int c = 0; c < 3; c++) {
                // some on whole and half units, where cells and scratches start and end
                s.pos[k * 3 + c] = random.nextInt(4) == 0 ? random.nextInt(-40, 41) / 2.0
                        : (random.nextDouble() * 2 - 1) * reach;
            }
            s.axis[k] = random.nextInt(4) == 0 ? 3 : random.nextInt(3);
            s.exposure[k] = random.nextInt(8) == 0 ? 255 : random.nextInt(8) == 0 ? 0 : random.nextInt(256);
        }
        return s;
    }

    private static void same(SkinTexels.Samples s, double sampleSize, int skin, int wearNo, SkinAlgo.Work work,
                             String what) {
        int[][] want = RanksReference.wearRanks(s, sampleSize, skin, wearNo);
        int[][] fresh = SkinAlgo.wearRanks(s, sampleSize, skin, wearNo);
        assertArrayEquals(want[0], fresh[0], what + ": ranks");
        assertArrayEquals(want[1], fresh[1], what + ": grime");
        SkinAlgo.wearRanks(s, sampleSize, skin, wearNo, work);
        assertArrayEquals(want[0], Arrays.copyOf(work.ranks(), s.count), what + ": ranks in a used work");
        assertArrayEquals(want[1], Arrays.copyOf(work.dirt(), s.count), what + ": grime in a used work");
    }

    @Test
    void madeUpSamples() {
        SplittableRandom random = new SplittableRandom(20261220);
        SkinAlgo.Work work = used();
        int[][] sizes = {{0, 0}, {1, 1}, {1, 0}, {2, 2}, {2, 1}, {3, 0}, {255, 255}, {256, 256}, {257, 200},
                {511, 511}, {1000, 1}, {4000, 4000}, {5000, 1234}, {20000, 20000}};
        for (int[] size : sizes) {
            for (int round = 0; round < 3; round++) {
                SkinTexels.Samples s = samples(random, size[0], size[1]);
                double sampleSize = random.nextInt(3) == 0 ? 0.01 : random.nextDouble();
                int skin = random.nextInt();
                int wearNo = round == 0 ? 0 : random.nextInt(1, 1000);
                same(s, sampleSize, skin, wearNo, work, size[0] + "/" + size[1] + " round " + round);
            }
        }
    }

    /** The rank step on values put where ranks change: many ties, both zeros, NaN, infinities, the same all through. */
    @Test
    void ranksOnTheEdges() {
        SplittableRandom random = new SplittableRandom(7);
        SkinAlgo.Work work = used();
        double[][] pools = {
                {0.0},
                {-0.0, 0.0},
                {-0.0, 0.0, 1.0, -1.0},
                {Double.NaN, 0.0, -0.0, 1.0},
                {Double.NaN},
                {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0, Double.MIN_VALUE, -Double.MIN_VALUE},
                {1.0, Math.nextUp(1.0), Math.nextDown(1.0)},
                {0.1, 0.2, 0.30000000000000004, 0.3},
        };
        int[][] sizes = {{0, 0}, {1, 1}, {2, 1}, {2, 2}, {3, 3}, {10, 4}, {255, 255}, {256, 256}, {257, 257},
                {300, 100}, {1000, 1000}, {3000, 2999}};
        for (double[] pool : pools) {
            for (int[] size : sizes) {
                for (int round = 0; round < 4; round++) {
                    double[] raw = new double[size[0]];
                    for (int k = 0; k < raw.length; k++) {
                        raw[k] = round == 3 && k % 3 != 0 ? random.nextDouble()
                                : pool[random.nextInt(pool.length)];
                    }
                    String what = Arrays.toString(pool) + " " + size[0] + "/" + size[1] + " round " + round;
                    int[] want = RanksReference.ranks(raw, size[1]);
                    SkinAlgo.Work fresh = new SkinAlgo.Work();
                    SkinAlgo.ranks(raw, raw.length, size[1], fresh);
                    assertArrayEquals(want, Arrays.copyOf(fresh.ranks(), raw.length), what);
                    SkinAlgo.ranks(raw, raw.length, size[1], work);
                    assertArrayEquals(want, Arrays.copyOf(work.ranks(), raw.length), what + " in a used work");
                }
            }
        }
    }

    /** Distinct values, so that every place is its own: each threshold sits exactly where a rank changes. */
    @Test
    void ranksOfDistinctValues() {
        SkinAlgo.Work work = used();
        for (int standing : new int[]{1, 2, 3, 254, 255, 256, 257, 509, 510, 511, 1021, 4096}) {
            double[] raw = new double[standing + 50];
            for (int k = 0; k < raw.length; k++) {
                raw[k] = (k * 7919L % raw.length) - 25.0;
            }
            int[] want = RanksReference.ranks(raw, standing);
            SkinAlgo.ranks(raw, raw.length, standing, work);
            assertArrayEquals(want, Arrays.copyOf(work.ranks(), raw.length), "standing " + standing);
        }
    }

    /** Fewer values than standing: the rank step counts the missing ones as zeros, as Arrays.copyOf pads them. */
    @Test
    void ranksWithMoreStandingThanValues() {
        SplittableRandom random = new SplittableRandom(3);
        SkinAlgo.Work work = used();
        for (int[] size : new int[][]{{0, 1}, {1, 2}, {3, 10}, {5, 300}, {100, 1000}}) {
            double[] raw = new double[size[0]];
            for (int k = 0; k < raw.length; k++) {
                raw[k] = random.nextInt(3) == 0 ? 0.0 : random.nextDouble() * 2 - 1;
            }
            int[] want = RanksReference.ranks(raw, size[1]);
            SkinAlgo.ranks(raw, raw.length, size[1], work);
            assertArrayEquals(want, Arrays.copyOf(work.ranks(), raw.length), size[0] + "/" + size[1]);
        }
    }

    /** The fixed-length hashes against the one over an array, which the others were before. */
    @Test
    void fixedHashes() {
        SplittableRandom random = new SplittableRandom(11);
        for (int round = 0; round < 10_000; round++) {
            int a = random.nextInt(), b = random.nextInt(), c = random.nextInt(), d = random.nextInt();
            int e = random.nextInt(), f = random.nextInt();
            assertEquals(SkinAlgo.h32(new int[]{a, b, c}), SkinAlgo.h32(a, b, c));
            assertEquals(SkinAlgo.h32(new int[]{a, b, c, d}), SkinAlgo.h32(a, b, c, d));
            assertEquals(SkinAlgo.h32(new int[]{a, b, c, d, e, f}), SkinAlgo.h32(a, b, c, d, e, f));
        }
    }

    /** What prepare and preparePicture give in a work a larger composition left, against a fresh one. */
    @Test
    void prepareInAUsedWork() {
        SplittableRandom random = new SplittableRandom(5);
        int side = 64;
        int[] base = new int[side * side];
        for (int k = 0; k < base.length; k++) {
            base[k] = 0xFF000000 | random.nextInt(1 << 24);
        }
        int[] picture = new int[side * side];
        byte[] readiness = new byte[side * side];
        for (int k = 0; k < picture.length; k++) {
            picture[k] = random.nextInt(4) == 0 ? 0 : 0xFF000000 | random.nextInt(1 << 24);
            readiness[k] = picture[k] == 0 ? 0 : (byte) random.nextInt(256);
        }
        // one work through them all, largest first, so that each after the first is longer than it needs and full
        SkinAlgo.Work work = used();
        for (int count : new int[]{3000, 500, 17, 1, 0}) {
            SkinTexels.Samples t = samples(random, count, count);
            for (int k = 0; k < count; k++) {
                t.texel[k] = random.nextInt(base.length);
                t.at[k] = random.nextInt(side * side);
                t.from[k] = random.nextInt(4) == 0 ? random.nextInt(side * side) : t.at[k];
                t.hidden[k] = random.nextInt(5) == 0;
                t.shared[k] = random.nextInt(7) == 0;
            }
            SkinAlgo.Prepared want = SkinAlgo.prepare(base, side, t, 0.3, 16, 0.25, 77, 0.6, 3, 9, false);
            SkinAlgo.Prepared got = SkinAlgo.prepare(base, side, t, 0.3, 16, 0.25, 77, 0.6, 3, 9, false, work);
            same(want, got, "pattern " + count);
            want = SkinAlgo.preparePicture(base, t, 0.3, picture, side, readiness, null, null, null, 77, 0.6, 9);
            got = SkinAlgo.preparePicture(base, t, 0.3, picture, side, readiness, null, null, null, null, 77, 0.6, 9,
                    false, work);
            same(want, got, "picture " + count);
        }
    }

    private static void same(SkinAlgo.Prepared want, SkinAlgo.Prepared got, String what) {
        assertEquals(want.n, got.n, what);
        assertArrayEquals(want.at, got.at, what);
        assertArrayEquals(want.base, got.base, what);
        assertArrayEquals(want.hidden, got.hidden, what);
        assertArrayEquals(want.chipped, got.chipped, what);
        assertArrayEquals(want.shade, got.shade, what);
        assertArrayEquals(want.grime, got.grime, what);
        assertArrayEquals(want.i, got.i, what);
        assertArrayEquals(want.j, got.j, what);
        assertArrayEquals(want.z, got.z, what);
        assertEquals(want.zmin, got.zmin, what);
        assertEquals(want.zmax, got.zmax, what);
        assertEquals(want.turns, got.turns, what);
        assertArrayEquals(want.colour, got.colour, what);
    }

    /** A work keeps what a composition grew it to, up to its limit; past that, and when cleared, nothing. */
    @Test
    void workKeepsUpToItsLimit() {
        SkinAlgo.Work work = new SkinAlgo.Work();
        double[] raw = new double[1000];
        SkinAlgo.ranks(raw, raw.length, raw.length, work);
        work.settle();
        assertEquals(1000, work.capacity());
        work.clear();
        assertEquals(0, work.capacity());
        double[] large = new double[SkinAlgo.Work.KEPT + 1];
        SkinAlgo.ranks(large, large.length, large.length, work);
        assertEquals(SkinAlgo.Work.KEPT + 1, work.capacity());
        work.settle();
        assertEquals(0, work.capacity());
    }

    /** The default gun packs' own regions, as the region export has them (skipped without one): every 16th. */
    @Test
    void someRegionsOfTheDefaultPacks() throws IOException {
        List<Path> bins = regions();
        List<Path> some = new ArrayList<>();
        for (int k = 0; k < bins.size(); k += 16) {
            some.add(bins.get(k));
        }
        regions(some);
    }

    /** Every region of the default gun packs (heavy: {@code ./gradlew :common:parityTest}). */
    @Test
    @Tag("parity")
    void everyRegionOfTheDefaultPacks() throws IOException {
        regions(regions());
    }

    private static List<Path> regions() throws IOException {
        Path root = Path.of(System.getProperty("taczspray.parity.root", "..")).resolve("build/regions-java");
        Assumptions.assumeTrue(Files.isRegularFile(root.resolve("export.json")), "no region export");
        List<Path> bins;
        try (Stream<Path> files = Files.walk(root)) {
            bins = files.filter(f -> f.toString().endsWith(".bin")).sorted().toList();
        }
        assertTrue(bins.size() > 400, bins.size() + " files");
        return bins;
    }

    private static void regions(List<Path> bins) throws IOException {
        SkinAlgo.Work work = new SkinAlgo.Work();
        int samples = 0;
        for (Path f : bins) {
            byte[] b = Files.readAllBytes(f);
            SkinTexels t;
            try (InputStream in = new ByteArrayInputStream(b)) {
                t = SkinTexels.read(in, b.length);
            }
            SkinTexels.Samples s = t.expand();
            String name = f.getParent().getFileName() + "/" + f.getFileName();
            int skin = SkinAlgo.strHash(name);
            same(s, t.texelSize / t.scale, skin, 0, work, name + " wear 0");
            same(s, t.texelSize / t.scale, skin, 1 + Math.floorMod(skin, 999), work, name);
            samples += s.count;
        }
        assertTrue(samples > 0);
    }
}
