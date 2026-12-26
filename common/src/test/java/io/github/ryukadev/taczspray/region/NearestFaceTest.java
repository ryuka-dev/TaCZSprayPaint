package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NearestFace}, and {@link LodMap} by it, against looking at every face in turn ({@link LodMapBefore}): the same
 * face to the index, faces as close as one another included, and the same work counted at the same places. The gate on
 * the default gun packs ({@code regionParity}) sees only which far faces come out painted, and needs the packs.
 */
class NearestFaceTest {
    /** Guns of the default pack to go through where it is unpacked: small ones, together with every kind of fit. */
    private static final String[] GUNS = {"glock_17", "db_short", "m107"};

    @Test
    void theFaceLookingAtEachFinds() {
        SplittableRandom r = new SplittableRandom(20261226);
        long ties = 0;
        for (int i = 0; i < 6000; i++) {
            List<Face> faces = faces(r, 1 + r.nextInt(r.nextInt(8) == 0 ? 400 : 40), 1);
            ties += compare(r, faces, 40, 1);
        }
        assertTrue(ties > 20_000, "points as close to several faces: " + ties);
    }

    /** From numbers whose squares are nothing to ones whose distances overflow or are not numbers. */
    @Test
    void atEveryScale() {
        SplittableRandom r = new SplittableRandom(7);
        for (int i = 0; i < 6000; i++) {
            double scale = Math.scalb(1.0, r.nextInt(-1074, 1021));
            List<Face> faces = faces(r, 1 + r.nextInt(24), scale);
            if (r.nextInt(3) == 0) {
                // among ordinary faces, one or two of another scale
                faces.addAll(faces(r, 1 + r.nextInt(2), Math.scalb(1.0, r.nextInt(-1074, 1021))));
                Collections.swap(faces, r.nextInt(faces.size()), faces.size() - 1);
            }
            compare(r, faces, 20, r.nextInt(4) == 0 ? Math.scalb(1.0, r.nextInt(-1074, 1021)) : scale);
        }
        double[] odd = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE, -0.0};
        for (int i = 0; i < 2000; i++) {
            List<Face> faces = faces(r, 1 + r.nextInt(24), 1);
            double[] c = point(r, faces, 1);
            c[r.nextInt(3)] = odd[r.nextInt(odd.length)];
            assertEquals(eachInTurn(c, faces, null), new NearestFace(faces, RegionWork.unpaused()).find(c, null, -1));
        }
    }

    @Test
    void aLargeModelIsLaidOutInPieces() {
        SplittableRandom r = new SplittableRandom(3);
        List<Face> faces = faces(r, 2 * NearestFace.PIECE + 1, 1);
        int[] calls = {0};
        RegionWork work = new RegionWork(() -> calls[0]++);
        NearestFace lookup = new NearestFace(faces, work);
        assertEquals(3, calls[0]);
        assertEquals(0, work.done());
        for (int i = 0; i < 200; i++) {
            double[] c = point(r, faces, 1);
            assertEquals(eachInTurn(c, faces, null), lookup.find(c, null, -1));
        }
        new NearestFace(faces.subList(0, NearestFace.PIECE), work);
        assertEquals(3, calls[0], "no more than a piece: not paused");
    }

    @Test
    void theSameFarFacesAndTheSameWork() throws IOException {
        int maps = 0;
        for (int seed = 1; seed <= 12; seed++) {
            GunInputs in = RegionFixtures.gun(seed);
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                GunSpec.Region region = RegionFixtures.spec().region(in.gun(), cover, "1.2.0", in.geometry());
                for (GunSpec.LodFit fit : new GunSpec.LodFit[]{null, new GunSpec.LodFit(true, null),
                        new GunSpec.LodFit(false, 0.6), new GunSpec.LodFit(true, 0.999), new GunSpec.LodFit(true, 2.0)}) {
                    maps += same("made-up gun " + seed, in.geometry(), in.farGeometry(), region, fit);
                }
            }
        }
        assertTrue(maps > 80, "maps compared: " + maps);
        Path pack = PaintRegionParityTest.root().resolve("build/tacz-pack/1.2.0");
        for (String gun : GUNS) {
            if (!Files.isRegularFile(pack.resolve("pack").resolve(GunInputs.displayPath(gun)))) {
                System.out.println("[nearest] skipped " + gun + ": not unpacked in " + pack.toAbsolutePath().normalize());
                continue;
            }
            GunInputs in = GunInputs.read(gun, PaintRegionParityTest.files("1.2.0"));
            GunSpec spec = GunSpec.shipped();
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                same(gun, in.geometry(), in.farGeometry(), spec.region(gun, cover, "1.2.0", in.geometry()),
                        spec.lodFit(gun, cover, "1.2.0"));
            }
            System.out.println("[nearest] " + gun + " compared");
        }
    }

    /** Both ways' far faces, work, checkpoints and refusal; 1 when some far face is painted. */
    private static int same(String what, JsonObject near, JsonObject far, GunSpec.Region region, GunSpec.LodFit fit) {
        List<Long> before = new ArrayList<>();
        List<Long> now = new ArrayList<>();
        RegionWork[] work = new RegionWork[2];
        work[0] = new RegionWork(() -> before.add(work[0].done()));
        work[1] = new RegionWork(() -> now.add(work[1].done()));
        Set<Integer> want = LodMapBefore.map(near, far, region, fit, work[0]);
        assertEquals(want, LodMap.map(near, far, region, fit, work[1]), what + " " + fit);
        assertEquals(work[0].done(), work[1].done(), what + ": work");
        assertEquals(work[0].count(RegionWork.Kind.LOD), work[1].count(RegionWork.Kind.LOD), what + ": points by faces");
        assertEquals(before, now, what + ": checkpoints");
        // a unit short of it, both refuse it, with as much done
        RegionWork short0 = new RegionWork(RegionCheckpoint.NONE, work[0].done() - 1);
        RegionWork short1 = new RegionWork(RegionCheckpoint.NONE, work[0].done() - 1);
        String refused = assertThrows(RegionWork.TooMuch.class,
                () -> LodMapBefore.map(near, far, region, fit, short0)).getMessage();
        assertEquals(refused, assertThrows(RegionWork.TooMuch.class,
                () -> LodMap.map(near, far, region, fit, short1)).getMessage(), what);
        assertEquals(short0.done(), short1.done(), what + ": work before it is refused");
        return want.isEmpty() ? 0 : 1;
    }

    /** Points against the faces, all of them and only some: the number of points as close to more than one face. */
    private static int compare(SplittableRandom r, List<Face> faces, int points, double scale) {
        NearestFace lookup = new NearestFace(faces, RegionWork.unpaused());
        List<Face> backwards = new ArrayList<>(faces);
        Collections.reverse(backwards);
        int ties = 0;
        int guess = -1;
        for (int i = 0; i < points; i++) {
            double[] c = point(r, faces, scale);
            boolean[] only = null;
            if (r.nextInt(3) == 0) {
                only = new boolean[faces.size()];
                only[r.nextInt(only.length)] = true;
                for (int j = 0; j < only.length; j++) {
                    only[j] |= r.nextInt(3) == 0;
                }
            }
            int want = eachInTurn(c, faces, only);
            int from = r.nextInt(4) == 0 ? r.nextInt(-1, faces.size() + 1) : guess;
            guess = lookup.find(c, only, from);
            assertEquals(want, guess, () -> faces.size() + " faces of scale " + scale + ", from " + from);
            if (only == null && faces.size() - 1 - eachInTurn(c, backwards, null) != want) {
                ties++;
            }
        }
        return ties;
    }

    private static int eachInTurn(double[] c, List<Face> faces, boolean[] only) {
        double[] la2 = new double[faces.size()];
        double[] lb2 = new double[faces.size()];
        for (int j = 0; j < la2.length; j++) {
            la2[j] = LodMapBefore.edge2(faces.get(j).ea());
            lb2[j] = LodMapBefore.edge2(faces.get(j).eb());
        }
        return LodMapBefore.nearest(c, faces, la2, lb2, only);
    }

    /**
     * Faces of a made-up model: most the sides of boxes at whole numbers, which touch, overlap and are doubled, some
     * slanted, some with next to no width, a few further off.
     */
    private static List<Face> faces(SplittableRandom r, int n, double scale) {
        List<Face> out = new ArrayList<>();
        while (out.size() < n) {
            double[] v1 = {r.nextInt(-6, 7), r.nextInt(-3, 4), r.nextInt(-9, 10)};
            double[] ea = new double[3];
            double[] eb = new double[3];
            int axis = r.nextInt(3);
            ea[axis] = r.nextInt(1, 5) * (r.nextBoolean() ? 1 : -1);
            eb[(axis + r.nextInt(1, 3)) % 3] = r.nextInt(1, 5) * (r.nextBoolean() ? 1 : -1);
            int kind = r.nextInt(8);
            for (int k = 0; k < 3; k++) {
                if (kind == 0) {
                    ea[k] += r.nextDouble(-1, 1);
                    eb[k] += r.nextDouble(-1, 1);
                } else if (kind == 1) {
                    eb[k] *= 1e-6;
                } else if (kind == 2) {
                    v1[k] += r.nextDouble(-0.1, 0.1);
                }
            }
            for (int copies = r.nextInt(6) == 0 ? 2 : 1; copies > 0 && out.size() < n; copies--) {
                double[][] v = new double[4][3];
                for (int k = 0; k < 3; k++) {
                    v[0][k] = (v1[k] + ea[k]) * scale;
                    v[1][k] = v1[k] * scale;
                    v[2][k] = (v1[k] + eb[k]) * scale;
                    v[3][k] = (v1[k] + ea[k] + eb[k]) * scale;
                }
                out.add(Face.of(out.size(), "b", v, 0, 0, 1, 1));
            }
        }
        return out;
    }

    /** On a face, at a whole or half number, or anywhere about. */
    private static double[] point(SplittableRandom r, List<Face> faces, double scale) {
        int kind = r.nextInt(4);
        if (kind == 0) {
            return faces.get(r.nextInt(faces.size())).point((r.nextInt(5) + 0.5) / 5, (r.nextInt(5) + 0.5) / 5);
        }
        double[] c = {r.nextInt(-16, 17) * 0.5, r.nextInt(-8, 9) * 0.5, r.nextInt(-24, 25) * 0.5};
        for (int k = 0; k < 3; k++) {
            c[k] = (kind == 1 ? c[k] + r.nextDouble(-1, 1) : c[k]) * scale;
        }
        return c;
    }
}
