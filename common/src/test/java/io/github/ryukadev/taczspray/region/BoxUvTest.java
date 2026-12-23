package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Box UV against TaCZ's own layout of it. */
class BoxUvTest {
    /** One corner of a face as TaCZ draws it: where it is, and where on the texture. */
    private record Vertex(double x, double y, double z, double u, double v) {
    }

    /**
     * {@code BedrockCubeBox}'s six faces, written out as its constructor makes them (its vertex numbers, its
     * texture coordinates before they are divided by the texture's size; {@code BedrockPolygon} gives the first vertex
     * (u2, v1), the second (u1, v1), the third (u1, v2), the fourth (u2, v2)).
     */
    private static Vertex[][] boxFaces(float texOffX, float texOffY, float x, float y, float z, float width,
                                       float height, float depth, float delta, boolean mirror) {
        float xEnd = x + width;
        float yEnd = y + height;
        float zEnd = z + depth;
        x -= delta;
        y -= delta;
        z -= delta;
        xEnd += delta;
        yEnd += delta;
        zEnd += delta;
        if (mirror) {
            float tmp = xEnd;
            xEnd = x;
            x = tmp;
        }
        float[][] p = {null, {x, y, z}, {xEnd, y, z}, {xEnd, yEnd, z}, {x, yEnd, z}, {x, y, zEnd}, {xEnd, y, zEnd},
                {xEnd, yEnd, zEnd}, {x, yEnd, zEnd}};
        int dx = (int) width;
        int dy = (int) height;
        int dz = (int) depth;
        float p1 = texOffX + dz;
        float p2 = texOffX + dz + dx;
        float p3 = texOffX + dz + dx + dx;
        float p4 = texOffX + dz + dx + dz;
        float p5 = texOffX + dz + dx + dz + dx;
        float p6 = texOffY + dz;
        float p7 = texOffY + dz + dy;
        return new Vertex[][]{
                polygon(p, new int[]{6, 5, 1, 2}, p1, texOffY, p2, p6),
                polygon(p, new int[]{3, 4, 8, 7}, p2, p6, p3, texOffY),
                polygon(p, new int[]{1, 5, 8, 4}, texOffX, p6, p1, p7),
                polygon(p, new int[]{2, 1, 4, 3}, p1, p6, p2, p7),
                polygon(p, new int[]{6, 2, 3, 7}, p2, p6, p4, p7),
                polygon(p, new int[]{5, 6, 7, 8}, p4, p6, p5, p7)};
    }

    private static Vertex[] polygon(float[][] p, int[] at, float u1, float v1, float u2, float v2) {
        float[][] uv = {{u2, v1}, {u1, v1}, {u1, v2}, {u2, v2}};
        Vertex[] out = new Vertex[4];
        for (int i = 0; i < 4; i++) {
            float[] c = p[at[i]];
            out[i] = new Vertex(c[0], c[1], c[2], uv[i][0], uv[i][1]);
        }
        return out;
    }

    /** Whether the face shows at each of its corners what the polygon shows there, whichever is counted first. */
    private static boolean same(Face f, Vertex[] polygon) {
        double[][] uv = {{f.u2(), f.v1()}, {f.u1(), f.v1()}, {f.u1(), f.v2()}, {f.u2(), f.v2()}};
        for (Vertex w : polygon) {
            boolean found = false;
            for (int i = 0; i < 4; i++) {
                double[] c = f.v()[i];
                found |= near(c[0], w.x) && near(c[1], w.y) && near(c[2], w.z) && near(uv[i][0], w.u)
                        && near(uv[i][1], w.v);
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1e-4;
    }

    @Test
    void everyFaceShowsWhatTaczDrawsOnIt() {
        SplittableRandom r = new SplittableRandom(9);
        int faces = 0;
        int mirrors = 0;
        for (int round = 0; round < 500; round++) {
            double[] size = {1 + r.nextInt(9), 1 + r.nextInt(9), 1 + r.nextInt(9)};
            if (r.nextInt(3) == 0) {
                size[r.nextInt(3)] += 0.5;   // a fraction of a pixel, dropped from the texture and not from the cube
            }
            double[] origin = {r.nextInt(-9, 9) + 0.25, r.nextInt(-9, 9), r.nextInt(-9, 9)};
            double[] pivot = {r.nextInt(-4, 4), r.nextInt(-4, 4), r.nextInt(-4, 4)};
            double inflate = r.nextInt(3) == 0 ? 0.25 : 0;
            int u = r.nextInt(30);
            int v = r.nextInt(30);
            // said by the cube, or by its bone, or by both and then the cube is right
            int says = r.nextInt(6);
            boolean mirror = says == 1 || says == 2 || says == 3;
            String bone = says == 2 || says == 4 ? "\"mirror\": true," : says == 3 ? "\"mirror\": false," : "";
            String cube = says == 1 || says == 3 ? ",\"mirror\": true" : says == 4 ? ",\"mirror\": false" : "";
            JsonObject g = geometry("{\"name\": \"root\", " + bone + "\"pivot\": " + vec(pivot) + ", \"cubes\": [{"
                    + "\"origin\": " + vec(origin) + ", \"size\": " + vec(size) + ", \"inflate\": " + inflate
                    + ", \"uv\": [" + u + ", " + v + "]" + cube + "}]}");
            List<Face> got = ModelFaces.load(BoxUv.perFace(g, RegionWork.unpaused()));
            // where BedrockModel puts the cube and the bone of a root
            Vertex[][] want = boxFaces(u, v, (float) (origin[0] - pivot[0]),
                    (float) (pivot[1] - origin[1] - size[1]), (float) (origin[2] - pivot[2]), (float) size[0],
                    (float) size[1], (float) size[2], (float) inflate, mirror);
            assertEquals(6, got.size());
            for (Vertex[] w : want) {
                Vertex[] placed = new Vertex[4];
                for (int i = 0; i < 4; i++) {
                    placed[i] = new Vertex(w[i].x + pivot[0], w[i].y + 24 - pivot[1], w[i].z + pivot[2], w[i].u, w[i].v);
                }
                assertTrue(got.stream().anyMatch(f -> same(f, placed)), "round " + round);
                faces++;
            }
            mirrors += mirror ? 1 : 0;
        }
        assertEquals(3000, faces);
        assertTrue(mirrors > 100);
    }

    @Test
    void aSideThinnerThanAPixelHasNoPlaceOnTheTexture() {
        JsonObject g = geometry("{\"name\": \"root\", \"cubes\": [{\"origin\": [0,0,0], \"size\": [0.5, 4, 6], "
                + "\"uv\": [0, 0]}]}");
        List<Face> faces = ModelFaces.load(BoxUv.perFace(g, RegionWork.unpaused()));
        assertEquals(2, faces.size(), "the two sides along the cube; the others would be no pixel wide");
    }

    @Test
    void aCubeWithAFaceEachIsLeftAsItIs() {
        String cube = "{\"origin\": [0,0,0], \"size\": [1,2,3], \"uv\": {\"north\": {\"uv\": [1, 2], \"uv_size\": [1, 2]}}}";
        JsonObject g = geometry("{\"name\": \"root\", \"mirror\": true, \"cubes\": [" + cube + "]}");
        String before = g.toString();
        assertEquals(before, BoxUv.perFace(g, RegionWork.unpaused()).toString());
        assertFalse(ModelFaces.load(g).isEmpty());
    }

    @Test
    void whatIsNoBoxIsRefused() {
        for (String cube : new String[]{"{\"origin\": [0,0,0], \"size\": [1,2,3], \"uv\": [1]}",
                "{\"origin\": [0,0,0], \"size\": [1,2], \"uv\": [1, 2]}", "{\"origin\": [0,0,0], \"uv\": [1, 2]}",
                "{\"origin\": [0,0,0], \"size\": [1,2,\"x\"], \"uv\": [1, 2]}",
                "{\"origin\": [0,0,0], \"size\": [1,2,3], \"uv\": [1, null]}", "3",
                "{\"origin\": [0,0,0], \"size\": [1,2,1e999], \"uv\": [1, 2]}"}) {
            JsonObject g = geometry("{\"name\": \"root\", \"cubes\": [" + cube + "]}");
            assertThrows(BadModelException.class, () -> BoxUv.perFace(g, RegionWork.unpaused()), cube);
        }
        // none at all is ModelFaces' to refuse, as it is for a default gun
        JsonObject none = geometry("{\"name\": \"root\", \"cubes\": [{\"origin\": [0,0,0], \"size\": [1,2,3]}]}");
        BoxUv.perFace(none, RegionWork.unpaused());
        assertThrows(BadModelException.class, () -> ModelFaces.load(none));
        assertNotNull(none);
    }

    /** Refused before they are all written out, and so many as a model may have are not. */
    @Test
    void moreFacesThanAModelMayHaveAreNotWrittenOut() {
        int most = ModelFaces.MAX_FACES / 6;
        for (int cubes : new int[]{most, ModelFaces.MAX_CUBES}) {
            StringBuilder all = new StringBuilder("{\"name\": \"root\", \"cubes\": [");
            for (int i = 0; i < cubes; i++) {
                all.append(i == 0 ? "" : ",").append("{\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0]}");
            }
            JsonObject g = geometry(all.append("]}").toString());
            JsonArray of = g.getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("cubes");
            if (cubes == most) {
                BoxUv.perFace(g, RegionWork.unpaused());
                assertTrue(of.get(cubes - 1).getAsJsonObject().get("uv").isJsonObject());
                continue;
            }
            BadModelException e = assertThrows(BadModelException.class, () -> BoxUv.perFace(g, RegionWork.unpaused()));
            assertTrue(e.getMessage().contains("faces"), e.getMessage());
            long written = 0;
            for (var c : of) {
                written += c.getAsJsonObject().get("uv").isJsonObject() ? 1 : 0;
            }
            assertEquals(most, written, "it stops at the limit");
        }
    }

    private static JsonObject geometry(String bone) {
        return JsonParser.parseString("{\"description\": {\"texture_width\": 64, \"texture_height\": 64}, \"bones\": ["
                + bone + "]}").getAsJsonObject();
    }

    private static JsonArray vec(double[] v) {
        JsonArray a = new JsonArray();
        for (double d : v) {
            a.add(d);
        }
        return a;
    }
}
