package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
                        one.set(at, r.nextInt(5), r.nextInt(-1, 5), r.nextBoolean(), r.nextBoolean(),
                                new double[]{r.nextDouble(), 0, 1});
                        one.exposure(at, r.nextDouble());
                    }
                }
                for (PaintRegion.Texel t : one) {
                    map.putIfAbsent(t.y() * w + t.x(), t);
                }
                all.join(one, RegionWork.unpaused());
            }
            assertEquals(15, all.faces().size());
            assertNotSame(all.faces().get(0), all.faces().get(5));
            same(map, all);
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
