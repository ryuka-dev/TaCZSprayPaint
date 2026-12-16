package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunSpecTest {
    private static GunSpec spec(String json) {
        return GunSpec.read(json.getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject geometry(String bones) {
        return JsonParser.parseString("{\"description\": {\"texture_width\": 16}, \"bones\": [" + bones + "]}")
                .getAsJsonObject();
    }

    @Test
    void theShippedFileHasEveryGunsShell() {
        GunSpec spec = GunSpec.shipped();
        assertEquals(70, spec.guns().size());
        JsonObject geo = geometry("{\"name\": \"root\"}");
        for (String gun : spec.guns()) {
            for (String release : GunSpec.RELEASES) {
                assertFalse(spec.region(gun, GunSpec.Cover.SHELL, release, geo).include().isEmpty(), gun);
            }
        }
    }

    @Test
    void aReleaseOfItsOwnTakesItsShellAndFit() {
        GunSpec spec = spec("{\"g\": {\"shell\": {\"include\": [\"a\"]}, \"shell@1.1.6\": {\"include\": [\"b\"],"
                + " \"exclude\": [\"c\"]}, \"lod@1.2.0\": {\"scale\": \"none\"}, \"lod\": {\"facing\": 0.6}}}");
        JsonObject geo = geometry("{\"name\": \"root\"}");
        assertEquals(new GunSpec.Region(List.of("a"), List.of()), spec.region("g", GunSpec.Cover.SHELL, "1.2.0", geo));
        assertEquals(new GunSpec.Region(List.of("b"), List.of("c")),
                spec.region("g", GunSpec.Cover.SHELL, "1.1.6", geo));
        assertEquals(new GunSpec.LodFit(true, null), spec.lodFit("g", GunSpec.Cover.SHELL, "1.2.0"));
        assertEquals(new GunSpec.LodFit(false, 0.6), spec.lodFit("g", GunSpec.Cover.SHELL, "1.1.8"));
        assertNull(spec.lodFit("g", GunSpec.Cover.FULL, "1.2.0"), "the whole gun's far model goes by the boxes");
    }

    @Test
    void theWholeGunIsTheRootsLessTheAmmunition() {
        GunSpec spec = spec("{\"g\": {\"shell\": {\"include\": [\"a\"]}, \"full\": {\"exclude\": [\"round\"]}},"
                + " \"h\": {\"shell\": {\"include\": [\"a\"]}}}");
        JsonObject named = geometry("{\"name\": \"body\"}, {\"name\": \"root\", \"parent\": \"body\"}");
        assertEquals(new GunSpec.Region(List.of("root"), List.of("round")),
                spec.region("g", GunSpec.Cover.FULL, "1.2.0", named));
        JsonObject loose = geometry("{\"name\": \"a\"}, {\"name\": \"b\", \"parent\": \"\"}, {\"name\": \"c\","
                + " \"parent\": \"a\"}, {\"name\": \"d\", \"parent\": null}");
        assertEquals(new GunSpec.Region(List.of("a", "b", "d"), List.of()),
                spec.region("h", GunSpec.Cover.FULL, "1.2.0", loose));
    }

    @Test
    void paintedBonesLeaveOutTheHiddenTheUnpaintedAndTheExcluded() {
        JsonObject geo = geometry("{\"name\": \"root\"}, {\"name\": \"body\", \"parent\": \"root\"},"
                + " {\"name\": \"sight_illuminated\", \"parent\": \"body\"}, {\"name\": \"muzzle_flash\","
                + " \"parent\": \"root\"}, {\"name\": \"barrel\", \"parent\": \"root\"}, {\"name\": \"tip\","
                + " \"parent\": \"barrel\"}");
        assertEquals(Set.of("root", "body"),
                GunSpec.paintedBones(geo, new GunSpec.Region(List.of("root"), List.of("barrel"))));
    }

    @Test
    void whatTheGeneratorRefusedIsRefused() {
        for (String bad : new String[]{
                "[]",
                "{\"g\": {}}",
                "{\"g\": {\"shel\": {\"include\": []}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"shell@1.3.0\": {\"include\": []}}}",
                "{\"g\": {\"shell\": {\"exclude\": []}}}",
                "{\"g\": {\"shell\": {\"include\": [], \"also\": []}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"full@1.2.0\": {\"exclude\": []}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"full\": {\"exclude\": [], \"x\": 1}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"lod\": null}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"lod\": {}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"lod\": {\"scale\": \"box\"}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"lod\": {\"facing\": 1.5}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"lod\": {\"facing\": true}}}",
                "{\"g\": {\"shell\": {\"include\": []}, \"lod\": {\"turn\": 1}}}"}) {
            assertThrows(IllegalArgumentException.class, () -> spec(bad), bad);
        }
        assertTrue(spec("{\"g\": {\"shell\": {\"include\": []}, \"note\": [1], \"note@1.2.0\": 2}}").has("g"));
    }

    /** Stricter than the generator, which let these by (a key no lookup reaches, a bone that is not a name). */
    @Test
    void whatTheGeneratorLetByIsRefusedToo() {
        for (String bad : new String[]{
                "{\"g\": {\"shell\": {\"include\": []}, \"shell@\": {\"include\": []}}}",
                "{\"g\": {\"shell\": {\"include\": [3]}}}",
                "{\"g\": {\"shell\": {\"include\": [], \"exclude\": \"barrel\"}}}"}) {
            assertThrows(IllegalArgumentException.class, () -> spec(bad), bad);
        }
    }

    @Test
    void aGunNotInTheFileIsAnError() {
        GunSpec spec = spec("{\"g\": {\"shell\": {\"include\": [\"a\"]}}}");
        assertThrows(IllegalArgumentException.class,
                () -> spec.region("h", GunSpec.Cover.SHELL, "1.2.0", geometry("{\"name\": \"a\"}")));
    }
}
