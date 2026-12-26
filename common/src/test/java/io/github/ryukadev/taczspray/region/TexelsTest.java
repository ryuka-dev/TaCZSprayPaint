package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link Texels} against the map of texels in the order first marked that it stands for. */
class TexelsTest {
    private static final double[] ZERO = {0, 0, 0};

    private static Face face(int index) {
        return Face.of(index, "b" + index, new double[][]{{1, 0, index}, {0, 0, index}, {0, 1, index}, {1, 1, index}},
                0, 0, 2, 2);
    }

    private static List<Face> faces(int n) {
        List<Face> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(face(i));
        }
        return out;
    }

    private static void same(Map<Integer, PaintRegion.Texel> want, Texels got) {
        assertEquals(want.size(), got.size());
        int i = 0;
        for (PaintRegion.Texel w : want.values()) {
            PaintRegion.Texel g = got.get(i++);
            assertEquals(w.x(), g.x());
            assertEquals(w.y(), g.y());
            assertSame(w.face(), g.face());
            assertSame(w.owner(), g.owner());
            assertEquals(w.shared(), g.shared());
            assertEquals(w.hidden(), g.hidden());
            assertArrayEquals(w.p(), g.p());
            assertEquals(w.exposure(), g.exposure());
        }
    }

    /** Marked, marked again, shown again: what a map with a new record each time holds. */
    @Test
    void asAMapOfTexels() {
        SplittableRandom r = new SplittableRandom(3);
        for (int round = 0; round < 50; round++) {
            int w = r.nextInt(1, 700);
            int h = r.nextInt(1, 700);
            List<Face> faces = faces(r.nextInt(1, 40));
            Texels texels = new Texels(w, h, faces, RegionWork.unpaused());
            Map<Integer, PaintRegion.Texel> map = new LinkedHashMap<>();
            int n = r.nextInt(0, 20_000);
            for (int i = 0; i < n; i++) {
                int place = r.nextInt(r.nextBoolean() ? Math.min(w * h, 300) : w * h);
                PaintRegion.Texel old = map.get(place);
                int at = texels.find(place);
                assertEquals(old != null, at >= 0);
                if (old != null && r.nextInt(3) == 0) {
                    texels.show(at);
                    map.put(place, new PaintRegion.Texel(old.x(), old.y(), old.face(), old.owner(), old.shared(), false,
                            old.p(), old.exposure()));
                    continue;
                }
                if (at < 0) {
                    at = texels.add(place);
                }
                int face = r.nextInt(faces.size());
                int owner = r.nextInt(-1, faces.size());
                double[] p = {r.nextDouble(), r.nextDouble(), -r.nextDouble()};
                boolean shared = r.nextBoolean();
                boolean hidden = r.nextBoolean();
                double e = r.nextDouble();
                texels.set(at, face, owner, shared, hidden, p);
                texels.exposure(at, e);
                map.put(place, new PaintRegion.Texel(place % w, place / w, faces.get(face),
                        owner < 0 ? null : faces.get(owner), shared, hidden, p.clone(), e));
                p[0] = 9;   // the caller's own again
            }
            same(map, texels);
        }
    }

    /** The first to mark a place keeps it, and equal faces of two markings stay two. */
    @Test
    void joined() {
        SplittableRandom r = new SplittableRandom(5);
        for (int round = 0; round < 30; round++) {
            int w = r.nextInt(1, 300);
            int h = r.nextInt(1, 300);
            Texels all = new Texels(w, h, new ArrayList<>(), RegionWork.unpaused());
            Map<Integer, PaintRegion.Texel> map = new LinkedHashMap<>();
            for (int level = 0; level < 3; level++) {
                List<Face> faces = faces(5);
                Texels one = new Texels(w, h, faces, RegionWork.unpaused());
                int n = r.nextInt(0, 9_000);
                for (int i = 0; i < n; i++) {
                    int place = r.nextInt(w * h);
                    if (one.find(place) < 0) {
                        int at = one.add(place);
                        one.set(at, r.nextInt(3), r.nextInt(-1, 3), r.nextBoolean(), r.nextBoolean(),
                                new double[]{r.nextDouble(), 0, 1});
                        one.exposure(at, r.nextDouble());
                    }
                }
                for (PaintRegion.Texel t : one) {
                    map.putIfAbsent(t.y() * w + t.x(), t);
                }
                all.join(one, RegionWork.unpaused());
            }
            same(map, all);
            // the faces named (never the last two of a level), each once, and no other
            Set<Face> named = Collections.newSetFromMap(new IdentityHashMap<>());
            for (PaintRegion.Texel t : map.values()) {
                named.add(t.face());
                if (t.owner() != null) {
                    named.add(t.owner());
                }
            }
            assertEquals(named.size(), all.faces().size());
            assertTrue(named.containsAll(all.faces()));
        }
    }

    /** At the ends of its pieces, and of the list of them (4 to begin with), all are as they were given. */
    @Test
    void anyNumberOfThem() {
        List<Face> faces = faces(3);
        for (int n : new int[]{0, 1, 4095, 4096, 4097, 16_384, 16_385, 32_769, 70_000}) {
            Texels texels = new Texels(300, 300, faces, RegionWork.unpaused());
            for (int i = 0; i < n; i++) {
                int at = texels.add(89_999 - i);
                assertEquals(i, at);
                texels.set(at, i % 3, i % 4 - 1, i % 2 == 0, i % 5 == 0, new double[]{i, -i, 0.5 * i});
                texels.exposure(at, i / 70_000.0);
            }
            texels.marked();
            assertEquals(n, texels.size());
            for (int i = 0; i < n; i++) {
                PaintRegion.Texel t = texels.get(i);
                assertEquals(89_999 - i, t.y() * 300 + t.x());
                assertSame(faces.get(i % 3), t.face());
                assertSame(i % 4 == 0 ? null : faces.get(i % 4 - 1), t.owner());
                assertEquals(i % 2 == 0, t.shared());
                assertEquals(i % 5 == 0, t.hidden());
                assertArrayEquals(new double[]{i, -i, 0.5 * i}, t.p());
                assertEquals(i / 70_000.0, t.exposure());
            }
        }
    }

    @Test
    void aPlaceIsMarkedOnce() {
        Texels texels = new Texels(4, 4, faces(1), RegionWork.unpaused());
        texels.add(3);
        assertThrows(IllegalStateException.class, () -> texels.add(3));
        assertThrows(IndexOutOfBoundsException.class, () -> texels.get(1));
        Face a = face(0);
        assertThrows(IllegalArgumentException.class, () -> Texels.of(List.of(
                new PaintRegion.Texel(4, 0, a, null, false, false, ZERO, 0)), 4, 4));
    }

    /** A page of the texture is counted when its first texel is marked, as it was when each held an object. */
    @Test
    void pagesAreCounted() {
        RegionWork work = RegionWork.unpaused();
        Texels texels = new Texels(256, 256, faces(1), work);
        assertEquals(0, work.count(RegionWork.Kind.CELL));
        texels.add(0);
        texels.add(16_383);
        assertEquals(16_384, work.count(RegionWork.Kind.CELL));
        texels.add(16_384);
        assertEquals(32_768, work.count(RegionWork.Kind.CELL));
    }
}
