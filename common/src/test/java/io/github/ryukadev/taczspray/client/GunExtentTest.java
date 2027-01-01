package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class GunExtentTest {
    private static final float[] TURNS = {-24, -20, -16, -12, -8};

    /** The six faces of a box. */
    private static void box(GunExtent.Corners to, double x0, double x1, double y0, double y1, double z0, double z1) {
        double[][] at = {{x0, x1}, {y0, y1}, {z0, z1}};
        for (int axis = 0; axis < 3; axis++) {
            for (int side = 0; side < 2; side++) {
                for (int[] c : new int[][]{{0, 0}, {0, 1}, {1, 1}, {1, 0}}) {
                    double[] p = new double[3];
                    p[axis] = at[axis][side];
                    p[(axis + 1) % 3] = at[(axis + 1) % 3][c[0]];
                    p[(axis + 2) % 3] = at[(axis + 2) % 3][c[1]];
                    to.add((float) p[0], (float) p[1], (float) p[2]);
                }
            }
        }
    }

    private static GunExtent.Corners gun(Random r) {
        GunExtent.Corners c = new GunExtent.Corners();
        box(c, -2, 2, -0.5, 0.25, -0.125, 0.125);
        for (int i = 0; i < 600; i++) {
            double x = r.nextDouble() * 3.5 - 2;
            double y = r.nextDouble() * 0.5 - 0.5;
            double z = r.nextDouble() * 0.2 - 0.125;
            box(c, x, x + 0.25, y, y + 0.25, z, z + 0.05);
        }
        return c;
    }

    /** A sheet above the gun and a point at the muzzle, which nobody sees, are not part of it. */
    @Test
    void facesApartFromTheGunAreLeftOut() {
        GunExtent.Corners c = gun(new Random(1));
        int corners = c.count();
        for (float[] p : new float[][]{{-3, 4}, {3, 4}, {3, 5}, {-3, 5}}) {
            c.add(p[0], p[1], 0);
        }
        for (int i = 0; i < 4; i++) {
            c.add(-9, 0, 0);
        }
        assertEquals(corners + 8, c.count());
        GunExtent e = c.extent();
        assertEquals(-0.5f, e.minY());
        assertEquals(0.25f, e.maxY());
        // the sheet is over the gun: what reaches further across is still one with it there
        assertEquals(-3, e.minX());
        assertEquals(3, e.maxX());
        assertEquals(6, e.width());
        assertNull(e.seen());
        // and is not seen as part of it
        GunExtent.Seen seen = c.extent(0, 0).seen();
        assertEquals(-2, seen.minX(), 1e-5);
        assertEquals(2, seen.maxX(), 1e-5);
    }

    /** It fits in every pose of its swing: as each of its corners turned by itself. */
    @Test
    void howItIsSeenIsThatOfEveryCornerInEveryPose() {
        GunExtent.Seen seen = gun(new Random(2)).extent(12, TURNS).seen();
        double minX = 9;
        double maxX = -9;
        double minY = 9;
        double maxY = -9;
        // the outermost corners are the box's, whose middle is a little below
        for (float turn : TURNS) {
            for (int i = 0; i < 8; i++) {
                double x = (i & 1) == 0 ? -2 : 2;
                double y = (i & 2) == 0 ? -0.375 : 0.375;
                double z = (i & 4) == 0 ? -0.125 : 0.125;
                double a = Math.toRadians(turn);
                double t = Math.toRadians(12);
                double across = x * Math.cos(a) + z * Math.sin(a);
                double deep = z * Math.cos(a) - x * Math.sin(a);
                double up = y * Math.cos(t) - deep * Math.sin(t);
                minX = Math.min(minX, across);
                maxX = Math.max(maxX, across);
                minY = Math.min(minY, up);
                maxY = Math.max(maxY, up);
            }
        }
        assertEquals(minX, seen.minX(), 1e-4);
        assertEquals(maxX, seen.maxX(), 1e-4);
        assertEquals(minY, seen.minY(), 1e-4);
        assertEquals(maxY, seen.maxY(), 1e-4);
        assertEquals(maxX - minX, seen.width(), 1e-4);
        assertEquals(maxY - minY, seen.height(), 1e-4);
    }

    /** Which way it is turned: a slanting plate is seen in its whole length one way and on its edge the other. */
    @Test
    void itIsTurnedAndTippedAsItIsDrawn() {
        GunExtent.Corners across = new GunExtent.Corners();
        GunExtent.Corners up = new GunExtent.Corners();
        for (int[] c : new int[][]{{-1, -1}, {-1, 1}, {1, 1}, {1, -1}}) {
            across.add(c[0], c[1], c[0]);
            up.add(c[1], c[0], c[0]);
        }
        float length = (float) Math.sqrt(8);
        assertEquals(length, across.extent(0, 45).seen().width(), 1e-5);
        assertNull(across.extent(0, -45).seen(), "on its edge");
        assertEquals(length, up.extent(-45, 0).seen().height(), 1e-5);
        assertNull(up.extent(45, 0).seen(), "on its edge");
    }

    @Test
    void aModelWithoutSizeHasNone() {
        GunExtent.Corners c = new GunExtent.Corners();
        assertNull(c.extent());
        for (int i = 0; i < 3; i++) {
            c.add(i, i, i);
        }
        assertNull(c.extent(), "not a face yet");
        c.add(0, 2, 0);
        assertNotNull(c.extent());
        GunExtent.Corners flat = new GunExtent.Corners();
        for (int i = 0; i < 8; i++) {
            flat.add(i, 1, 0);
        }
        assertNull(flat.extent());
    }
}
