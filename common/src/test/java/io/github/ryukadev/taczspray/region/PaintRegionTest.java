package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On small models written here: what is painted, what is shared, and what is left bare or transparent. */
class PaintRegionTest {
    private static final int SIDE = 64;

    /** A model of the bones given, on a 64 by 64 texture drawn one texel to a unit. */
    private static JsonObject geo(String... bones) {
        return JsonParser.parseString("{\"description\": {\"texture_width\": 64, \"texture_height\": 64},"
                + " \"bones\": [" + String.join(",", bones) + "]}").getAsJsonObject();
    }

    private static String bone(String name, String parent, String... cubes) {
        return "{\"name\": \"" + name + "\"" + (parent == null ? "" : ", \"parent\": \"" + parent + "\"")
                + ", \"pivot\": [0, 0, 0], \"cubes\": [" + String.join(",", cubes) + "]}";
    }

    /**
     * A cube at {@code o} of size {@code s}, its six faces laid out in a row from {@code (u, v)}: up, down (x by z),
     * east (z by y), north (x by y), west (z by y), south (x by y).
     */
    private static String cube(int[] o, int[] s, int u, int v) {
        int[][] sizes = {{s[0], s[2]}, {s[0], s[2]}, {s[2], s[1]}, {s[0], s[1]}, {s[2], s[1]}, {s[0], s[1]}};
        String[] keys = {"up", "down", "east", "north", "west", "south"};
        StringBuilder uv = new StringBuilder("{");
        int at = u;
        for (int i = 0; i < 6; i++) {
            uv.append(i > 0 ? ", " : "").append('"').append(keys[i]).append("\": {\"uv\": [").append(at).append(", ")
                    .append(v).append("], \"uv_size\": [").append(sizes[i][0]).append(", ").append(sizes[i][1])
                    .append("]}");
            at += sizes[i][0];
        }
        return "{\"origin\": " + Arrays.toString(o) + ", \"size\": " + Arrays.toString(s) + ", \"uv\": " + uv + "}}";
    }

    private static int[] xyz(int x, int y, int z) {
        return new int[]{x, y, z};
    }

    private static TextureAlpha opaque() {
        boolean[] all = new boolean[SIDE * SIDE];
        Arrays.fill(all, true);
        return new TextureAlpha(SIDE, SIDE, all);
    }

    private static Map<Long, PaintRegion.Texel> byTexel(PaintRegion.Result r) {
        Map<Long, PaintRegion.Texel> out = new HashMap<>();
        r.texels().forEach(t -> out.put(((long) t.y() << 32) | t.x(), t));
        return out;
    }

    private static PaintRegion.Result mark(JsonObject geo, TextureAlpha alpha, List<String> bones, List<String> exclude,
                                           Set<String> moving) {
        return PaintRegion.mark(alpha, geo, PaintRegion.Selection.bones(bones, exclude, moving));
    }

    /** One cube alone: every texel of its six faces, each at its texel's centre on its face, none shared, exposed. */
    @Test
    void oneCube() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)));
        PaintRegion.Result r = mark(g, opaque(), List.of("body"), List.of(), Set.of());
        // up and down 2x4, east and west 4x3, north and south 2x3
        assertEquals(8 + 8 + 12 + 6 + 12 + 6, r.texels().size());
        assertEquals(r.texels().size(), r.report().painted());
        assertEquals(6, r.report().faces());
        List<Face> faces = ModelFaces.load(g);
        for (PaintRegion.Texel t : r.texels()) {
            assertNull(t.owner());
            assertFalse(t.shared());
            assertFalse(t.hidden());
            // on the outline (the cube is its own hull): fully exposed, plus the edge bonus
            assertEquals(Exposure.of(new double[][]{t.p()}, r.hull().planes())[0], t.exposure(), 0.0);
            assertTrue(t.exposure() >= 0.35 && t.exposure() <= 1, "exposure " + t.exposure());
            Face f = t.face();
            double a = ((t.x() + 0.5) - f.u1()) / (f.u2() - f.u1());
            double b = ((t.y() + 0.5) - f.v1()) / (f.v2() - f.v1());
            assertArrayEquals(f.point(a, b), t.p(), 0.0);
            assertSame(faces.get(f.index()).bone(), f.bone());
        }
        // the first face's texels come first, row by row
        assertEquals(0, r.texels().get(0).face().index());
        assertEquals(0, r.texels().get(0).x());
        assertEquals(1, r.texels().get(1).x());
        // every face is a texel to a unit: the median texel size is 1
        assertEquals(1.0, r.texelSize(), 0.0);
    }

    /** A face mostly transparent on the texture is a decal: left as it is, and its texels not painted. */
    @Test
    void decals() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)));
        boolean[] mask = new boolean[SIDE * SIDE];
        Arrays.fill(mask, true);
        // the up face is 0..2 by 0..4: keep only 3 of its 8 texels
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 2; x++) {
                mask[y * SIDE + x] = y * 2 + x < 3;
            }
        }
        PaintRegion.Result r = mark(g, new TextureAlpha(SIDE, SIDE, mask), List.of("body"), List.of(), Set.of());
        assertEquals(1, r.report().decals());
        assertEquals(5, r.report().faces());
        assertTrue(r.texels().stream().noneMatch(t -> t.face().index() == 0));
    }

    /** Texels a face of the gun that is not painted uses as well are left bare. */
    @Test
    void sharedWithAnUnpaintedFace() {
        JsonObject g = geo(bone("root", null),
                bone("body", "root", cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)),
                bone("grip", "root", cube(xyz(10, 0, 0), xyz(2, 3, 4), 0, 0)));
        PaintRegion.Result r = mark(g, opaque(), List.of("root"), List.of("grip"), Set.of());
        assertEquals(0, r.texels().size());
        assertEquals(52, r.report().sharedUv());
        assertEquals(0.1, r.texelSize(), 0.0, "no texel: the generator's default");
        // the same grip in another place on the texture leaves the body whole
        JsonObject apart = geo(bone("root", null),
                bone("body", "root", cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)),
                bone("grip", "root", cube(xyz(10, 0, 0), xyz(2, 3, 4), 0, 10)));
        assertEquals(52, mark(apart, opaque(), List.of("root"), List.of("grip"), Set.of()).texels().size());
    }

    /** A face that is not painted, lying on a painted one in its plane, takes the texels it covers. */
    @Test
    void anUnpaintedFaceOnTop() {
        // the plate is 4 wide in x and 1 deep in z, on the body's face at z = 0, covering x 0..4 of 0..8
        JsonObject g = geo(bone("root", null),
                bone("body", "root", cube(xyz(0, 0, 0), xyz(8, 4, 4), 0, 0)),
                bone("plate", "root", cube(xyz(0, 0, -1), xyz(4, 4, 1), 0, 20)));
        PaintRegion.Result r = mark(g, opaque(), List.of("root"), List.of("plate"), Set.of());
        assertEquals(16, r.report().zFight());
        assertEquals(Set.of("body"), r.report().zFightBones());
        // the body's face at z = 0 (north) is 8 by 4 texels: the half under the plate is bare; the column beside it
        // only touches the plate's edge, and keeps its paint
        long left = r.texels().stream().filter(t -> t.face().index() == 3).count();
        assertEquals(16, left);
        assertTrue(r.texels().stream().filter(t -> t.face().index() == 3).allMatch(t -> t.x() >= 24));
    }

    /**
     * Two painted cubes in one place: the later one's texels share with the earlier's faces, take their positions from
     * them, and are transparent beneath them.
     */
    @Test
    void twinsAreDrawnAfterTheFirst() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0),
                cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 10)));
        PaintRegion.Result r = mark(g, opaque(), List.of("body"), List.of(), Set.of());
        List<Face> faces = ModelFaces.load(g);
        assertEquals(104, r.texels().size());
        for (PaintRegion.Texel t : r.texels()) {
            assertTrue(t.shared());
            Face lead = faces.get(t.face().index() % 6);
            assertSame(lead.index(), t.owner().index());
            assertEquals(t.face().index() >= 6, t.hidden(), "the later cube is transparent under the first");
            if (t.face().index() >= 6) {
                Face f = t.face();
                double a = ((t.x() + 0.5) - f.u1()) / (f.u2() - f.u1());
                double b = ((t.y() - 10 + 0.5) - (f.v1() - 10)) / (f.v2() - f.v1());
                assertArrayEquals(lead.point(a, b), t.p(), 1e-12, "the leading face's texel centre");
            }
        }
        assertEquals(52, r.report().hidden());
    }

    /** Transparent only where both faces follow the same moving bone: a slide drawn out would show the hole. */
    @Test
    void movingBonesKeepTheirTexels() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)),
                bone("slide", "body", cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 10)));
        assertEquals(52, mark(g, opaque(), List.of("body"), List.of(), Set.of()).report().hidden());
        assertEquals(0, mark(g, opaque(), List.of("body"), List.of(), Set.of("slide")).report().hidden());
        assertEquals(52, mark(g, opaque(), List.of("body"), List.of(), Set.of("body")).report().hidden(),
                "the slide follows the body");
    }

    /** A texel two painted faces use is never transparent, and its record follows the later face of equal rank. */
    @Test
    void aTexelTwoFacesUse() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0),
                cube(xyz(20, 0, 0), xyz(2, 3, 4), 0, 0)));
        PaintRegion.Result r = mark(g, opaque(), List.of("body"), List.of(), Set.of());
        assertEquals(52, r.texels().size());
        assertTrue(r.texels().stream().allMatch(t -> t.face().index() >= 6 && !t.shared()));
        // in the order the first cube marked them
        assertEquals(0, r.texels().get(0).x());
        assertEquals(0, r.texels().get(0).y());
    }

    /**
     * A texel left transparent under its owner shows once another face turns out to use it, though it keeps its place:
     * such a face starts left of the texture, where the count of who uses a texel (as the generator's slices had it)
     * passes over it.
     */
    @Test
    void aTransparentTexelAnotherFaceUses() {
        String[] twins = {cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0), cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 10)};
        String left = "{\"origin\": [30, 0, 0], \"size\": [4, 2, 1], \"uv\": {\"north\": {\"uv\": [-2, 10],"
                + " \"uv_size\": [4, 2]}}}";
        PaintRegion.Result before = mark(geo(bone("body", null, twins)), opaque(), List.of("body"), List.of(),
                Set.of());
        PaintRegion.Result r = mark(geo(bone("body", null, twins[0], twins[1], left)), opaque(), List.of("body"),
                List.of(), Set.of());
        assertEquals(before.texels().size(), r.texels().size());
        assertEquals(52, before.report().hidden());
        assertEquals(48, r.report().hidden());
        Map<Long, PaintRegion.Texel> was = byTexel(before);
        int shown = 0;
        for (PaintRegion.Texel t : r.texels()) {
            PaintRegion.Texel old = was.get(((long) t.y() << 32) | t.x());
            boolean used = t.x() < 2 && (t.y() == 10 || t.y() == 11);
            assertEquals(old.face().index(), t.face().index(), "the one lying on another keeps it");
            assertEquals(old.owner().index(), t.owner().index());
            assertTrue(t.shared());
            assertEquals(old.hidden() && !used, t.hidden());
            assertArrayEquals(old.p(), t.p(), 0.0);
            shown += used ? 1 : 0;
        }
        assertEquals(4, shown);
    }

    /**
     * A single texel's exposure is taken in the other order the library multiplies one place in, which is another
     * number for some places: on a small tilted cube inside a larger one that is not painted, a texel at a time.
     */
    @Test
    void oneTexel() {
        String small = "{\"name\": \"body\", \"parent\": \"root\", \"pivot\": [1, 1, 1], \"rotation\": [20, 33, 7],"
                + " \"cubes\": [" + cube(xyz(0, 0, 0), xyz(4, 3, 4), 0, 0) + "]}";
        String large = "{\"name\": \"grip\", \"parent\": \"root\", \"pivot\": [2, 1, 0], \"rotation\": [11, 5, 40],"
                + " \"cubes\": [" + cube(xyz(-1, -1, -1), xyz(6, 5, 6), 0, 20) + "]}";
        int differ = 0;
        for (int at = 0; at < 16; at++) {
            boolean[] mask = new boolean[SIDE * SIDE];
            // up is the only face opaque enough to be painted (0..4 by 0..4), and all but one of its texels the plate's
            for (int k = 0; k < 16; k++) {
                mask[(k / 4) * SIDE + k % 4] = true;
            }
            String other = "{\"name\": \"plate\", \"parent\": \"root\", \"pivot\": [0, 0, 0], \"cubes\": ["
                    + others(at) + "]}";
            PaintRegion.Result r = mark(geo(bone("root", null), small, large, other), new TextureAlpha(SIDE, SIDE, mask),
                    List.of("root"), List.of("grip", "plate"), Set.of());
            assertEquals(1, r.texels().size());
            PaintRegion.Texel t = r.texels().get(0);
            double[][] planes = r.hull().planes();
            assertEquals(Exposure.of(new double[][]{t.p()}, planes)[0], t.exposure(), 0.0);
            differ += Exposure.of(new double[][]{t.p(), t.p()}, planes)[0] != t.exposure() ? 1 : 0;
        }
        assertTrue(differ > 0, "the two orders are told apart");
    }

    /** A cube beside for each texel of the 4 by 4 at the texture's corner but one, using it. */
    private static String others(int but) {
        List<String> out = new ArrayList<>();
        for (int k = 0; k < 16; k++) {
            if (k != but) {
                out.add("{\"origin\": [" + (6 + k % 2) + ", 0, 0], \"size\": [1, 1, 1], \"uv\": {\"north\": {\"uv\": ["
                        + k % 4 + ", " + k / 4 + "], \"uv_size\": [1, 1]}}}");
            }
        }
        return String.join(",", out);
    }

    /** The longer magazines together: a texel two levels use is the lower level's, the rest of the higher's follow. */
    @Test
    void longerMagazinesTogether() {
        JsonObject g = geo(bone("root", null),
                bone("body", "root", cube(xyz(0, 0, 0), xyz(8, 4, 4), 0, 0)),
                bone("mag_standard", "root", cube(xyz(2, -4, 1), xyz(2, 4, 2), 0, 20)),
                bone("mag_extended_1", "root", cube(xyz(2, -6, 1), xyz(2, 6, 2), 0, 30)),
                bone("mag_extended_2", "root", cube(xyz(2, -8, 1), xyz(2, 8, 2), 0, 30)));
        List<PaintRegion.Texel> one = PaintRegion.mark(opaque(), g,
                PaintRegion.Selection.magazine(List.of("root"), "mag_extended_1", Set.of())).texels();
        List<PaintRegion.Texel> two = PaintRegion.mark(opaque(), g,
                PaintRegion.Selection.magazine(List.of("root"), "mag_extended_2", Set.of())).texels();
        Set<Integer> first = new HashSet<>();
        one.forEach(t -> first.add(t.y() * SIDE + t.x()));
        List<PaintRegion.Texel> want = new ArrayList<>(one);
        two.stream().filter(t -> !first.contains(t.y() * SIDE + t.x())).forEach(want::add);
        assertTrue(want.size() > one.size() && want.size() < one.size() + two.size(), "some shared, some not");
        List<PaintRegion.Texel> got = MagRegion.mark(opaque(), g, List.of("root"), Set.of());
        assertEquals(want.size(), got.size());
        for (int i = 0; i < want.size(); i++) {
            assertEquals(want.get(i).x(), got.get(i).x());
            assertEquals(want.get(i).y(), got.get(i).y());
            assertEquals(want.get(i).face().bone(), got.get(i).face().bone());
            assertEquals(want.get(i).face().index(), got.get(i).face().index());
            assertEquals(want.get(i).exposure(), got.get(i).exposure(), 0.0);
        }
    }

    /**
     * A face crossing another at an angle shares the texels within three quarters of a texel of it. The fin is lower
     * than the body, so that none of its faces lies in a plane of the body's.
     */
    @Test
    void crossingFaces() {
        String tilted = "{\"name\": \"fin\", \"parent\": \"body\", \"pivot\": [4, 2, 2], \"rotation\": [0, 30, 0],"
                + " \"cubes\": [" + cube(xyz(1, 1, 1), xyz(6, 2, 2), 0, 20) + "]}";
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(8, 4, 4), 0, 0)), tilted);
        PaintRegion.Result r = mark(g, opaque(), List.of("body"), List.of(), Set.of());
        long shared = r.texels().stream().filter(PaintRegion.Texel::shared).count();
        assertTrue(shared > 0, "texels along the crossing");
        assertTrue(shared < r.texels().size(), "and only those");
        for (PaintRegion.Texel t : r.texels()) {
            if (t.shared()) {
                assertTrue(t.owner().index() <= t.face().index(), "the lower number leads");
                assertFalse(t.hidden(), "never transparent: the faces are not parallel");
            }
        }
    }

    /** A far model's faces are chosen by their place in the model, not by bone. */
    @Test
    void facesByNumber() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)));
        PaintRegion.Result r = PaintRegion.mark(opaque(), g, PaintRegion.Selection.faces(Set.of(0, 3), Set.of()));
        assertEquals(8 + 6, r.texels().size());
        assertTrue(r.texels().stream().allMatch(t -> t.face().index() == 0 || t.face().index() == 3));
    }

    /** A longer magazine marked alone: only the texels it has to itself, the standard magazine put away. */
    @Test
    void aLongerMagazine() {
        JsonObject g = geo(bone("root", null),
                bone("body", "root", cube(xyz(0, 0, 0), xyz(8, 4, 4), 0, 0)),
                bone("mag_standard", "root", cube(xyz(2, -4, 1), xyz(2, 4, 2), 0, 20)),
                bone("mag_extended_1", "root", cube(xyz(2, -6, 1), xyz(2, 6, 2), 0, 30)),
                bone("mag_extended_2", "root", cube(xyz(2, -8, 1), xyz(2, 8, 2), 0, 30)));
        PaintRegion.Result whole = mark(g, opaque(), List.of("root"), List.of(), Set.of());
        assertTrue(whole.texels().stream().noneMatch(t -> t.face().bone().startsWith("mag_extended")),
                "the whole gun leaves the longer magazines out");
        PaintRegion.Result one = PaintRegion.mark(opaque(), g,
                PaintRegion.Selection.magazine(List.of("root"), "mag_extended_1", Set.of()));
        assertFalse(one.texels().isEmpty());
        assertTrue(one.texels().stream().allMatch(t -> t.face().bone().equals("mag_extended_1")));
        assertEquals(0, one.report().sharedUv(), "the body's faces are not walked at all");
        // the second level uses the same texels; marked on its own, those of the first's size are its too
        PaintRegion.Result two = PaintRegion.mark(opaque(), g,
                PaintRegion.Selection.magazine(List.of("root"), "mag_extended_2", Set.of()));
        assertTrue(two.texels().stream().allMatch(t -> t.face().bone().equals("mag_extended_2")));
    }

    @Test
    void refused() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)));
        assertThrows(BadModelException.class, () -> mark(g, opaque(), List.of("barrel"), List.of(), Set.of()));
        assertThrows(BadModelException.class, () -> mark(g, opaque(), List.of("body"), List.of("barrel"), Set.of()));
        assertThrows(BadModelException.class, () -> PaintRegion.mark(opaque(), g,
                PaintRegion.Selection.faces(Set.of(), Set.of())), "nothing chosen");
        assertThrows(BadModelException.class, () -> PaintRegion.mark(opaque(), g,
                PaintRegion.Selection.magazine(List.of("body"), "mag_extended_1", Set.of())));
        JsonObject noWidth = JsonParser.parseString("{\"bones\": [" + bone("body", null,
                cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)) + "]}").getAsJsonObject();
        assertThrows(BadModelException.class, () -> mark(noWidth, opaque(), List.of("body"), List.of(), Set.of()));
        JsonObject zero = JsonParser.parseString("{\"description\": {\"texture_width\": 0}, \"bones\": ["
                + bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)) + "]}").getAsJsonObject();
        assertThrows(BadModelException.class, () -> mark(zero, opaque(), List.of("body"), List.of(), Set.of()));
        // where the generator overflows, refused rather than marked: a scale that is not finite, a UV that is not once scaled
        JsonObject tiny = JsonParser.parseString("{\"description\": {\"texture_width\": 1e-307}, \"bones\": ["
                + bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)) + "]}").getAsJsonObject();
        assertThrows(BadModelException.class, () -> mark(tiny, opaque(), List.of("body"), List.of(), Set.of()));
        JsonObject far = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 0)),
                bone("grip", null, "{\"origin\": [9, 0, 0], \"size\": [1, 1, 1], \"uv\": {\"north\": {\"uv\": [1e308, 0],"
                        + " \"uv_size\": [1e308, 1]}}}"));
        assertThrows(BadModelException.class, () -> mark(far, opaque(), List.of("body"), List.of(), Set.of()));
    }

    /** A face whose rectangle is off the texture has nothing opaque: a decal, so a cube all off it has no face. */
    @Test
    void offTheTexture() {
        JsonObject g = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 100, 0)));
        assertThrows(BadModelException.class, () -> mark(g, opaque(), List.of("body"), List.of(), Set.of()));
        // partly off: only what is on it
        JsonObject half = geo(bone("body", null, cube(xyz(0, 0, 0), xyz(2, 3, 4), 0, 62)));
        PaintRegion.Result r = mark(half, opaque(), List.of("body"), List.of(), Set.of());
        assertTrue(r.texels().stream().allMatch(t -> t.y() < SIDE));
        assertEquals(2 * (2 + 2 + 4 + 2 + 4 + 2), r.texels().size());
    }
}
