package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Shape;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A shape's cubes as the quads that draw them: where they are, how the texture lies on them, and where it is cut. */
class ShapeMeshTest {
    private static final double CLOSE = 1e-4;

    /** The cube one of P90's magazine's bars is, turned 45 degrees about z, from the gun pack's model. */
    private static final Shape.Cube BAR = new Shape.Cube(-0.54097f, 9.75264f, -1.375f, 0.26516f, 0.1875f, 11.375f, 0,
            -0.0625f, 8.13584f, 5.48438f, 0, 0, 45);
    private static final Shape.Cube OTHER_BAR = new Shape.Cube(0.27581f, 9.75264f, -1.375f, 0.26516f, 0.1875f,
            11.375f, 0, 0.0625f, 8.13584f, 5.48438f, 0, 0, -45);
    private static final Shape.Cube ACROSS = new Shape.Cube(3.50479f, 9.75f, 8.75314f, 0.125f, 0.05f, 0.86125f, 0,
            0.0125f, 8.13584f, 5.98438f, 0, -45, 0);
    /** All three turned at once, and inflated, to tell the order of the turns apart. */
    private static final Shape.Cube ALL_WAYS = new Shape.Cube(1, 2, 3, 2, 3, 4, 0.25f, 1.5f, 2.5f, 3.5f, 30, -60, 20);

    /**
     * The corners TaCZ draws a cube at, as its Bedrock model loader and parts make them: a turned cube is a part of
     * its own at its pivot, its box about that pivot, the part turned by z, then y, then x as a pose stack takes
     * them; the faces' corners as its cube boxes go round them. Places in model units, as drawn.
     */
    private static double[][] tacz(Shape.Cube c) {
        double i = c.inflate();
        // the box about the cube's pivot, y downwards (the loader's convertOrigin for a turned cube)
        double[] lo = {c.ox() - c.px() - i, c.py() - c.oy() - c.sy() - i, c.oz() - c.pz() - i};
        double[] hi = {c.ox() - c.px() + c.sx() + i, c.py() - c.oy() + i, c.oz() - c.pz() + c.sz() + i};
        // the part's place (convertPivot summed up the bones: the pivot as drawn)
        double[] at = {c.px(), 24 - c.py(), c.pz()};
        double[][] corners = new double[8][];
        // v1 to v8 of a cube box
        int[][] ends = {{0, 0, 0}, {1, 0, 0}, {1, 1, 0}, {0, 1, 0}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}};
        for (int v = 0; v < 8; v++) {
            double[] p = {ends[v][0] == 0 ? lo[0] : hi[0], ends[v][1] == 0 ? lo[1] : hi[1],
                    ends[v][2] == 0 ? lo[2] : hi[2]};
            // mulPose(z) then mulPose(y) then mulPose(x): the matrix is Rz Ry Rx, so a corner is turned by x first
            p = rotate(p, 0, Math.toRadians(c.rx()));
            p = rotate(p, 1, Math.toRadians(c.ry()));
            p = rotate(p, 2, Math.toRadians(c.rz()));
            corners[v] = new double[]{at[0] + p[0], at[1] + p[1], at[2] + p[2]};
        }
        // the faces as TaCZ's cube box has them: down, up, west, north, east, south
        int[][] faces = {{6, 5, 1, 2}, {3, 4, 8, 7}, {1, 5, 8, 4}, {2, 1, 4, 3}, {6, 2, 3, 7}, {5, 6, 7, 8}};
        double[][] out = new double[24][];
        for (int f = 0; f < 6; f++) {
            for (int k = 0; k < 4; k++) {
                out[f * 4 + k] = corners[faces[f][k] - 1];
            }
        }
        return out;
    }

    /** A right-handed turn about one axis, as JOML's rotationX, Y and Z are. */
    private static double[] rotate(double[] p, int axis, double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return switch (axis) {
            case 0 -> new double[]{p[0], p[1] * c - p[2] * s, p[1] * s + p[2] * c};
            case 1 -> new double[]{p[0] * c + p[2] * s, p[1], -p[0] * s + p[2] * c};
            default -> new double[]{p[0] * c - p[1] * s, p[0] * s + p[1] * c, p[2]};
        };
    }

    private static void sameAsTacz(Shape.Cube cube) {
        // a frame of one pixel is not cut: one quad a face, in TaCZ's order
        ShapeMesh mesh = ShapeMesh.of(List.of(cube), 1, 1, 1, ShapeMesh.MAX_QUADS);
        assertEquals(6, mesh.quads);
        double[][] expected = tacz(cube);
        for (int v = 0; v < 24; v++) {
            for (int a = 0; a < 3; a++) {
                assertEquals(expected[v][a], mesh.corners[v * 3 + a], CLOSE, "corner " + v + ", axis " + a);
            }
        }
    }

    @Test
    void aCubeCopiedFromTheGunsModelLiesWhereTheGunsOwnIs() {
        sameAsTacz(BAR);
        sameAsTacz(OTHER_BAR);
        sameAsTacz(ACROSS);
        sameAsTacz(ALL_WAYS);
        sameAsTacz(new Shape.Cube(-1, 8.875f, -1.375f, 2, 0.75f, 10.5625f, 0));
    }

    @Test
    void eachQuadFacesOutOfItsCube() {
        ShapeMesh mesh = ShapeMesh.of(List.of(ALL_WAYS), 1, 1, 1, ShapeMesh.MAX_QUADS);
        double[] middle = new double[3];
        for (int v = 0; v < 24; v++) {
            for (int a = 0; a < 3; a++) {
                middle[a] += mesh.corners[v * 3 + a] / 24;
            }
        }
        for (int q = 0; q < mesh.quads; q++) {
            double out = 0;
            double length = 0;
            for (int a = 0; a < 3; a++) {
                double centre = 0;
                for (int k = 0; k < 4; k++) {
                    centre += mesh.corners[q * 12 + k * 3 + a] / 4;
                }
                out += (centre - middle[a]) * mesh.facing[q * 3 + a];
                length += mesh.facing[q * 3 + a] * mesh.facing[q * 3 + a];
            }
            assertTrue(out > 0, "quad " + q + " faces in");
            assertEquals(1, length, CLOSE);
        }
    }

    @Test
    void theTextureLiesFromTheModelsOriginItsTopUp() {
        // a cube one unit each way at the origin, a frame of 16, a pixel a unit: each face a sixteenth of the frame
        ShapeMesh mesh = ShapeMesh.of(List.of(new Shape.Cube(0, 0, 0, 1, 1, 1, 0)), 1, 16, 16, ShapeMesh.MAX_QUADS);
        assertEquals(6, mesh.quads);
        // east (+x), the fifth face: along z and y. Its corners v6 (z high, y low as drawn: the file's high y), v2, v3,
        // v7
        int east = 4;
        float[] uv = new float[8];
        System.arraycopy(mesh.uv, east * 8, uv, 0, 8);
        // z 0 to 1 is the first sixteenth of a frame across
        assertEquals(1 / 16f, uv[0], CLOSE);
        assertEquals(0, uv[2], CLOSE);
        // y up to 1 is the bottom sixteenth of the frame above the origin: the higher, the nearer the top
        assertEquals(15 / 16f, uv[1], CLOSE);
        assertEquals(1, uv[5], CLOSE);
    }

    @Test
    void twoCubesMeetingInAPlaneTakeTheSamePixelsThere() {
        ShapeMesh a = ShapeMesh.of(List.of(new Shape.Cube(0, 0, 0, 3, 2, 5, 0)), 1, 16, 16, ShapeMesh.MAX_QUADS);
        ShapeMesh b = ShapeMesh.of(List.of(new Shape.Cube(3, 0, 0, 4, 2, 5, 0)), 1, 16, 16, ShapeMesh.MAX_QUADS);
        // the tops (up, the second face) go on from each other: where they meet, x = 3, they are at one u
        float[] at = uAt(a, 1, 3);
        float[] bt = uAt(b, 1, 3);
        assertEquals(at[0], bt[0], CLOSE);
        // and their v along z agrees at every corner
        assertEquals(vAt(a, 1, 5), vAt(b, 1, 5), CLOSE);
    }

    /** The u where a face's corners lie at that x of the file. */
    private static float[] uAt(ShapeMesh mesh, int quad, float fileX) {
        for (int k = 0; k < 4; k++) {
            if (Math.abs(mesh.corners[quad * 12 + k * 3] - fileX) < CLOSE) {
                return new float[]{mesh.uv[quad * 8 + k * 2]};
            }
        }
        throw new AssertionError("no corner at x " + fileX);
    }

    private static float vAt(ShapeMesh mesh, int quad, float z) {
        for (int k = 0; k < 4; k++) {
            if (Math.abs(mesh.corners[quad * 12 + k * 3 + 2] - z) < CLOSE) {
                return mesh.uv[quad * 8 + k * 2 + 1];
            }
        }
        throw new AssertionError("no corner at z " + z);
    }

    @Test
    void aFaceIsCutWhereTheFramesEnd() {
        // 40 units along z at a pixel a unit: a frame of 16 is laid three times (8 into the first, 16, then 16 into
        // the next): -8 to 32
        Shape.Cube long_ = new Shape.Cube(0, 0, -8, 1, 1, 40, 0);
        ShapeMesh mesh = ShapeMesh.of(List.of(long_), 1, 16, 16, ShapeMesh.MAX_QUADS);
        // up and down: x one piece, z three; east and west: z three, y one; north and south: one
        assertEquals(3 + 3 + 3 + 3 + 1 + 1, mesh.quads);
        assertEquals(mesh.quads, ShapeMesh.count(List.of(long_), 1, 16, 16));
        // every piece takes the frame once: its u and v within it
        for (int i = 0; i < mesh.quads * 8; i++) {
            assertTrue(mesh.uv[i] >= -CLOSE && mesh.uv[i] <= 1 + CLOSE, "uv " + mesh.uv[i]);
        }
        // at a texture's pixel two units, the frame is 32 units long: two pieces
        assertEquals(2 + 2 + 2 + 2 + 1 + 1, ShapeMesh.count(List.of(long_), 2, 16, 16));
        // a frame one pixel across is the same however far it is laid that way: not cut, and it takes its middle
        assertEquals(1 + 1 + 3 + 3 + 1 + 1, ShapeMesh.count(List.of(long_), 1, 16, 1));
        ShapeMesh flat = ShapeMesh.of(List.of(long_), 1, 1, 1, ShapeMesh.MAX_QUADS);
        assertEquals(6, flat.quads);
        assertEquals(0.5f, flat.uv[0], CLOSE);
    }

    @Test
    void aCutOnAnEdgeMakesNoSliver() {
        // from 0 to 16 exactly: one frame, not a frame and a piece of nothing
        Shape.Cube exact = new Shape.Cube(0, 0, 0, 1, 1, 16, 0);
        assertEquals(6, ShapeMesh.count(List.of(exact), 1, 16, 16));
    }

    @Test
    void moreQuadsThanThereIsRoomForAreRefused() {
        // 64 units each way at a quarter of a unit a pixel, in frames of 1 by 2: thousands of pieces
        Shape.Cube big = new Shape.Cube(-32, -32, -32, 64, 64, 64, 0);
        int pieces = ShapeMesh.count(List.of(big), 0.25, 2, 2);
        assertTrue(pieces > ShapeMesh.MAX_QUADS, String.valueOf(pieces));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ShapeMesh.of(List.of(big), 0.25, 2, 2, ShapeMesh.MAX_QUADS));
        assertTrue(e.getMessage().contains(String.valueOf(pieces)), e.getMessage());
    }

    private static Shape big(String name, String texture, int cubes) {
        List<Shape.Cube> all = java.util.Collections.nCopies(cubes, new Shape.Cube(-32, -32, -32, 64, 64, 64, 0));
        return new Shape(name, "Mag", all, texture, null, null, 1, 0);
    }

    @Test
    void theShapesShareTheirQuadsAndOneThatDoesNotFitIsLeftOut() {
        // 64 units at a quarter of a unit a pixel is 256 pixels: 16 frames of 16 each way, 256 pieces a face
        Shape two = big("shape_a", "minecraft:block/lava_still", 2);
        Shape one = big("shape_b", "minecraft:block/lava_still", 1);
        Shape small = new Shape("shape_c", "Mag", List.of(new Shape.Cube(0, 0, 0, 1, 1, 1, 0)),
                "minecraft:block/lava_still", null, null, 4, 0);
        java.util.function.Function<Shape, int[]> sixteen = s -> new int[]{16, 16};
        assertEquals(3072, ShapeMesh.fit(List.of(two), sixteen)[0]);
        assertEquals(1536, ShapeMesh.fit(List.of(one), sixteen)[0]);
        // each fits alone; together the second does not, and one after it that fits is drawn
        int[] fit = ShapeMesh.fit(List.of(two, one, small), sixteen);
        assertEquals(3072, fit[0]);
        assertEquals(-1, fit[1]);
        assertEquals(6, fit[2]);
        // a frame not known counts the fewest quads it can: six a cube
        assertEquals(12, ShapeMesh.fit(List.of(two), s -> null)[0]);
        List<String> said = io.github.ryukadev.taczspray.CustomFinish.crowded(List.of(two, one, small), sixteen);
        assertEquals(1, said.size());
        assertTrue(said.get(0).startsWith("shape_b: "), said.get(0));
        assertTrue(said.get(0).contains("1536 pieces, and those of the shapes before it to 3072"), said.get(0));
        assertTrue(said.get(0).endsWith("Make \"scale\" larger, or the cubes smaller"), said.get(0));
        assertEquals(List.of(), io.github.ryukadev.taczspray.CustomFinish.crowded(List.of(two), sixteen));
    }

    @Test
    void theBoneEachHangsOnIsReadFromTheChildren() {
        // as a model of the older format has its bones: children, and no parent noted on any
        record Bone(String name, List<Bone> children) {
        }
        Bone leaf = new Bone("Mag", List.of());
        Bone mid = new Bone("body", List.of(leaf));
        Bone root = new Bone("root", List.of(mid));
        Bone other = new Bone("lefthand", List.of());
        java.util.Map<Bone, Bone> parents = Parents.of(List.of(root, other), Bone::children);
        assertEquals(mid, parents.get(leaf));
        assertEquals(root, parents.get(mid));
        assertEquals(null, parents.get(root));
        assertEquals(null, parents.get(other));
        // a loop, or a model deeper than any, ends
        List<Bone> loop = new java.util.ArrayList<>();
        Bone a = new Bone("a", loop);
        loop.add(a);
        assertEquals(java.util.Map.of(), Parents.of(List.of(a), Bone::children));
        Bone deep = new Bone("x", List.of());
        for (int i = 0; i < Parents.DEEPEST + 10; i++) {
            deep = new Bone("x", List.of(deep));
        }
        assertEquals(Parents.DEEPEST, Parents.of(List.of(deep), Bone::children).size());
    }
}
