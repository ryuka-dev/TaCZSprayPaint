package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On small models written here: the layout of the faces, and what is refused. */
class ModelFacesTest {
    private static JsonObject geo(String bones) {
        return JsonParser.parseString("{\"bones\": [" + bones + "]}").getAsJsonObject();
    }

    private static final String SIX = "{\"north\": {\"uv\": [0, 0], \"uv_size\": [2, 3]},"
            + " \"east\": {\"uv\": [2, 0], \"uv_size\": [4, 3]}, \"south\": {\"uv\": [6, 0], \"uv_size\": [2, 3]},"
            + " \"west\": {\"uv\": [8, 0], \"uv_size\": [4, 3]}, \"up\": {\"uv\": [2, 4], \"uv_size\": [2, 4]},"
            + " \"down\": {\"uv\": [4, 8], \"uv_size\": [2, -4]}}";

    /** A cube on a root bone: TaCZ's y runs down from 24, and the faces come up, down, east, north, west, south. */
    @Test
    void oneCube() {
        List<Face> faces = ModelFaces.load(geo("{\"name\": \"body\", \"pivot\": [0, 0, 0], \"cubes\": [{\"origin\": [0, 0, 0],"
                + " \"size\": [2, 3, 4], \"uv\": " + SIX + "}]}"));
        assertEquals(6, faces.size());
        Face up = faces.get(0);
        assertEquals("body", up.bone());
        assertArrayEquals(new double[]{2, 21, 4}, up.v()[0], 0.0);
        assertArrayEquals(new double[]{0, 21, 4}, up.v()[1], 0.0);
        assertArrayEquals(new double[]{0, 21, 0}, up.v()[2], 0.0);
        assertArrayEquals(new double[]{2, 0, 0}, up.ea(), 0.0);
        assertArrayEquals(new double[]{0, 0, -4}, up.eb(), 0.0);
        assertEquals(2, up.la(), 0.0);
        assertEquals(4, up.lb(), 0.0);
        assertArrayEquals(new double[]{0, 1, 0}, up.n(), 0.0);
        assertEquals(21, up.d(), 0.0);
        assertArrayEquals(new double[]{2, 4, 4, 8}, up.uvRect(), 0.0);
        // a face drawn flipped (a negative size) has its rectangle the right way round
        assertArrayEquals(new double[]{4, 4, 6, 8}, faces.get(1).uvRect(), 0.0);
        for (int i = 0; i < faces.size(); i++) {
            assertEquals(i, faces.get(i).index());
        }
    }

    @Test
    void pointsAndParameters() {
        Face f = ModelFaces.load(geo("{\"name\": \"b\", \"pivot\": [1, 2, 3], \"rotation\": [10, 20, 30],"
                + " \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [2, 3, 4], \"uv\": " + SIX + "}]}")).get(3);
        double[] p = f.point(0.25, 0.75);
        double[] ab = f.params(p);
        assertEquals(0.25, ab[0], 1e-12);
        assertEquals(0.75, ab[1], 1e-12);
        assertEquals(f.d(), Blas.dot3(f.n(), p), 1e-12);
    }

    /** A face with no rectangle, or one of no width, is not painted; nor is a cube of no thickness. */
    @Test
    void facesLeftOut() {
        List<Face> faces = ModelFaces.load(geo("{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [2, 3, 4],"
                + " \"uv\": {\"north\": {\"uv\": [0, 0], \"uv_size\": [0, 3]}, \"south\": {}, \"up\": null,"
                + " \"east\": {\"uv\": [1, 1], \"uv_size\": [4, 3]}}}]}"));
        assertEquals(1, faces.size());
        assertEquals(0, faces.get(0).index());
        List<Face> flat = ModelFaces.load(geo("{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0],"
                + " \"size\": [2, 0, 4], \"uv\": " + SIX + "}]}"));
        assertEquals(2, flat.size());   // up and down; the four sides have no height
    }

    /** A child is placed by its pivot against its parent's, and turned about its own pivot. */
    @Test
    void childBonesAndRotation() {
        List<Face> faces = ModelFaces.load(geo(
                "{\"name\": \"root\", \"pivot\": [0, 4, 0]},"
                        + "{\"name\": \"arm\", \"parent\": \"root\", \"pivot\": [0, 4, 0], \"rotation\": [0, 0, 90],"
                        + " \"cubes\": [{\"origin\": [0, 4, 0], \"size\": [2, 1, 1], \"uv\": {\"up\": {\"uv\": [0, 0],"
                        + " \"uv_size\": [2, 1]}}}]}"));
        assertEquals(1, faces.size());
        double[][] v = faces.get(0).v();
        // 90 degrees about z takes (x, y) to (-y, x): the corner (2, -1) of the cube to (1, 2), the root at height 20
        assertEquals(1, v[0][0], 1e-12);
        assertEquals(22, v[0][1], 1e-12);
        assertTrue(Math.abs(v[2][1] - 20) < 1e-12);
    }

    /** Inflating grows the cube on every side. */
    @Test
    void inflate() {
        Face up = ModelFaces.load(geo("{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [2, 3, 4],"
                + " \"inflate\": 0.5, \"uv\": " + SIX + "}]}")).get(0);
        assertArrayEquals(new double[]{2.5, 20.5, 4.5}, up.v()[0], 0.0);
        assertEquals(3, up.la(), 0.0);
    }

    /** Two bones of one name: the cubes of both, placed as the later one is. */
    @Test
    void theLaterOfTwoNames() {
        List<Face> faces = ModelFaces.load(geo(
                "{\"name\": \"b\", \"pivot\": [0, 0, 0], \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1],"
                        + " \"uv\": {\"up\": {\"uv\": [0, 0], \"uv_size\": [1, 1]}}}]},"
                        + "{\"name\": \"b\", \"pivot\": [10, 0, 0]}"));
        assertEquals(1, faces.size());
        // the bone placed at the later one's pivot (10), the cube against the earlier one's (0): x 10 + 1
        assertEquals(11, faces.get(0).v()[0][0], 0.0);
    }

    @Test
    void refused() {
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"uv\": [0, 0]}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"parent\": \"nobody\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1],"
                        + " \"uv\": {}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"a\", \"parent\": \"b\"}, {\"name\": \"b\", \"parent\": \"a\", \"cubes\": [{\"origin\":"
                        + " [0, 0, 0], \"size\": [1, 1, 1], \"uv\": {}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"rotation\": [1, 2], \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1],"
                        + " \"uv\": {}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"cubes\": [{\"origin\": [0, \"x\", 0], \"size\": [1, 1, 1], \"uv\": {}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo("{\"pivot\": [0, 0, 0]}")));
    }

    private static final String CUBE = "\"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1],"
            + " \"uv\": {\"up\": {\"uv\": [0, 0], \"uv_size\": [1, 1]}}}]";

    /** Bad input of other kinds: each a BadModelException, nothing else. */
    @Test
    void refusedBadInput() {
        // a number past a double's range (Gson reads it as infinity)
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"cubes\": [{\"origin\": [1e999, 0, 0], \"size\": [1, 1, 1], \"uv\": {}}]}")));
        // cubes not a list, a cube not an object, a face not an object, a size of two
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo("{\"name\": \"b\", \"cubes\": {}}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo("{\"name\": \"b\", \"cubes\": [3]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"uv\": {\"up\": [1]}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1], \"uv\": {}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(
                "{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"uv\": {\"up\":"
                        + " {\"uv\": [0, 0], \"uv_size\": [1]}}}]}")));
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo("{\"name\": 7}")));
    }

    /** Bones nested deeper than {@link ModelFaces#DEEPEST}. */
    @Test
    void tooDeep() {
        StringBuilder bones = new StringBuilder("{\"name\": \"b0\"}");
        for (int i = 1; i <= ModelFaces.DEEPEST + 1; i++) {
            bones.append(", {\"name\": \"b").append(i).append("\", \"parent\": \"b").append(i - 1).append("\"}");
        }
        bones.append(", {\"name\": \"leaf\", \"parent\": \"b").append(ModelFaces.DEEPEST + 1).append("\", ")
                .append(CUBE).append("}");
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(bones.toString())));
    }

    /** One bone with {@code cubes} cubes, each with the six faces when {@code faces}, else none. */
    private static JsonObject cubes(int cubes, boolean faces) {
        String cube = "{\"origin\": [0, 0, 0], \"size\": [1, 1, 1], \"uv\": " + (faces ? SIX : "{}") + "}";
        return geo("{\"name\": \"b\", \"cubes\": [" + String.join(", ", java.util.Collections.nCopies(cubes, cube))
                + "]}");
    }

    @Test
    void cubeAndFaceLimits() {
        assertEquals(0, ModelFaces.load(cubes(ModelFaces.MAX_CUBES, false)).size());
        assertThrows(BadModelException.class, () -> ModelFaces.load(cubes(ModelFaces.MAX_CUBES + 1, false)));
        int whole = ModelFaces.MAX_FACES / 6;
        assertEquals(whole * 6, ModelFaces.load(cubes(whole, true)).size());
        assertThrows(BadModelException.class, () -> ModelFaces.load(cubes(whole + 1, true)));
    }

    @Test
    void tooMany() {
        StringBuilder bones = new StringBuilder("{\"name\": \"b\"}");
        for (int i = 0; i < ModelFaces.MAX_BONES; i++) {
            bones.append(", {\"name\": \"b").append(i).append("\"}");
        }
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo(bones.toString())));
    }

    /**
     * Read where the generator read it: a pivot not used (a bone without cubes, and no child) is not checked, and a
     * face whose first size is nought is passed over before the rest of it is read.
     */
    @Test
    void readWhereUsed() {
        assertEquals(1, ModelFaces.load(geo("{\"name\": \"x\", \"pivot\": \"nowhere\"}, {\"name\": \"b\", " + CUBE
                + "}")).size());
        assertEquals(0, ModelFaces.load(geo("{\"name\": \"b\", \"cubes\": [{\"origin\": [0, 0, 0], \"size\": [1, 1, 1],"
                + " \"uv\": {\"up\": {\"uv_size\": [0]}}}]}")).size());
        assertThrows(BadModelException.class, () -> ModelFaces.load(geo("{\"name\": \"p\", \"pivot\": \"x\"},"
                + " {\"name\": \"b\", \"parent\": \"p\", " + CUBE + "}")));
    }

    /** No rotation and a rotation of nought place a cube alike. */
    @Test
    void noughtRotation() {
        String cube = "\"cubes\": [{\"origin\": [1, 2, 3], \"size\": [1, 1, 1], \"uv\": " + SIX + "}]";
        List<Face> a = ModelFaces.load(geo("{\"name\": \"b\", \"pivot\": [1, 1, 1], " + cube + "}"));
        List<Face> b = ModelFaces.load(geo("{\"name\": \"b\", \"pivot\": [1, 1, 1], \"rotation\": [0, 0, 0], " + cube + "}"));
        for (int i = 0; i < a.size(); i++) {
            for (int k = 0; k < 4; k++) {
                assertArrayEquals(a.get(i).v()[k], b.get(i).v()[k], 0.0);
            }
        }
    }
}
