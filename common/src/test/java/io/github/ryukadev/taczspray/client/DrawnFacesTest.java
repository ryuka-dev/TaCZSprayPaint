package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.DrawnFaces.Quad;
import io.github.ryukadev.taczspray.client.DrawnFaces.Share;
import io.github.ryukadev.taczspray.region.Face;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.PackGun;
import io.github.ryukadev.taczspray.region.PackGuns;
import io.github.ryukadev.taczspray.region.PackRegions;
import io.github.ryukadev.taczspray.region.RegionWork;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the checks in the game go by must itself tell a region drawn elsewhere: each way it can be, made on purpose. */
class DrawnFacesTest {
    /** The body's cube is mirrored, the barrel's is not. */
    private static final String MODEL = "{\"minecraft:geometry\": [{\"description\": {\"texture_width\": 64, "
            + "\"texture_height\": 64}, \"bones\": [{\"name\": \"root\", \"pivot\": [0, 4, 2]}, {\"name\": \"body\", "
            + "\"parent\": \"root\", \"pivot\": [0, 4, 0], \"rotation\": [0, 0, 20], \"cubes\": [{\"origin\": [-1.5, 3, -6], "
            + "\"size\": [3, 5, 14], \"uv\": [0, 0], \"mirror\": true}]}, {\"name\": \"barrel\", \"parent\": \"root\", "
            + "\"pivot\": [0, 5, -16], \"cubes\": [{\"origin\": [-0.5, 5, -14], \"size\": [1, 2, 6], \"uv\": [0, 24]}]}]}]}";

    private static SkinTexels region() throws IOException {
        PackGun gun = PackGun.read("pack:m4", "pack:m4_display", PackGuns.gun("m4", MODEL));
        byte[] main = PackRegions.generate(gun, null, GunSpec.Cover.SHELL, said -> { }, RegionWork.unpaused()).main();
        return SkinTexels.read(new ByteArrayInputStream(main));
    }

    /** The model's faces as they would be drawn. */
    private static List<Quad> drawn(String model) {
        List<Quad> out = new ArrayList<>();
        for (Face f : PackGuns.faces(model)) {
            double[] at = new double[12];
            for (int i = 0; i < 12; i++) {
                at[i] = f.v()[i / 3][i % 3];
            }
            out.add(new Quad(f.bone(), at, new double[]{f.u2() / 64, f.v1() / 64, f.u1() / 64, f.v1() / 64, f.u1() / 64,
                    f.v2() / 64, f.u2() / 64, f.v2() / 64}));
        }
        return out;
    }

    @Test
    void aRegionDrawnWhereItIsIsFoundThere() throws IOException {
        SkinTexels region = region();
        DrawnFaces.Found found = DrawnFaces.compare(region, drawn(MODEL));
        assertEquals(0, found.astray(), found.first());
        assertNull(found.first());
        assertEquals(new Share(0, 40 * 16), found.bones().get("barrel"), "2(1 2 + 1 6 + 2 6) units of 4 by 4 pixels");
        Share body = found.bones().get("body");
        assertEquals(254 * 16, body.of());
        assertEquals(region.count, body.painted());
        assertEquals(1, body.part());
    }

    @Test
    void oneDrawnElsewhereIsNot() throws IOException {
        SkinTexels region = region();
        // the sides changed over: the same pixels, on the other side of the gun
        astray(region, drawn(MODEL.replace("\"mirror\": true", "\"mirror\": false")), 0.8);
        // half as high a texture as the model says: every row but the first is another
        List<Quad> squeezed = new ArrayList<>();
        List<Quad> shifted = new ArrayList<>();
        List<Quad> moved = new ArrayList<>();
        for (Quad q : drawn(MODEL)) {
            double[] half = q.uv().clone();
            double[] row = q.uv().clone();
            double[] at = q.at().clone();
            for (int i = 0; i < 4; i++) {
                half[i * 2 + 1] /= 2;
                row[i * 2 + 1] += 1 / 256.0;
                at[i * 3 + 2] += 0.1;
            }
            squeezed.add(new Quad(q.bone(), q.at(), half));
            shifted.add(new Quad(q.bone(), q.at(), row));
            moved.add(new Quad(q.bone(), at, q.uv()));
        }
        astray(region, squeezed, 0.8);
        astray(region, shifted, 0.8);
        astray(region, moved, 1);
        astray(region, List.of(), 1);
        // and paint on the wrong part shows in what is painted of each
        List<Quad> swapped = new ArrayList<>();
        for (Quad q : drawn(MODEL)) {
            swapped.add(new Quad(q.bone().equals("body") ? "barrel" : "body", q.at(), q.uv()));
        }
        assertEquals(0, DrawnFaces.compare(region, swapped).bones().get("body").painted());
    }

    private static void astray(SkinTexels region, List<Quad> faces, double least) {
        DrawnFaces.Found found = DrawnFaces.compare(region, faces);
        assertTrue(found.astray() >= least * region.count, found.astray() + " of " + region.count);
        assertNotNull(found.first());
    }

    @Test
    void whichColoursChangedIsTold() {
        int red = 0xffff0000;
        int blue = 0xff0000ff;
        int[] before = {4, 2, red, red, blue, 0, red, red, blue, 0};
        int[] same = drawnUp(before, 3);
        assertEquals(Map.of(red, new Share(0, 4), blue, new Share(0, 2)), DrawnFaces.changed(before, same));
        // one sample of nine is enough for a texel
        int[] after = same.clone();
        after[2 + 5 * 12 + 1] = 0xff00ff00;
        assertEquals(Map.of(red, new Share(1, 4), blue, new Share(0, 2)), DrawnFaces.changed(before, after));
        Arrays.fill(after, 2, after.length, 0xff00ff00);
        assertEquals(Map.of(red, new Share(4, 4), blue, new Share(2, 2)), DrawnFaces.changed(before, after));
        assertThrows(IllegalArgumentException.class, () -> DrawnFaces.changed(before, new int[]{6, 2}));
        assertThrows(IllegalArgumentException.class, () -> DrawnFaces.changed(before, new int[]{8, 2}));
    }

    private static int[] drawnUp(int[] texture, int n) {
        int w = texture[0] * n;
        int h = texture[1] * n;
        int[] out = new int[2 + w * h];
        out[0] = w;
        out[1] = h;
        for (int i = 0; i < w * h; i++) {
            out[2 + i] = texture[2 + i / w / n * texture[0] + i % w / n];
        }
        return out;
    }
}
