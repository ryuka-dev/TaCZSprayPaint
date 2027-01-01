package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The files that say how guns of other gun packs are painted. */
class OverrideFileTest {
    private final List<String> said = new ArrayList<>();

    private Map<String, OverrideFile.Gun> read(String json) {
        said.clear();
        return OverrideFile.read(json.getBytes(StandardCharsets.UTF_8), "mine.json", said::add);
    }

    @Test
    void aGunsEntryIsReadAsTheModsOwnAre() {
        Map<String, OverrideFile.Gun> all = read("{\n // which bones\n \"pack:m4\": {\"shell\": {\"include\": [\"root\"], "
                + "\"exclude\": [\"barrel\"]}, \"full\": {\"exclude\": [\"round\"]}, \"lod\": {\"scale\": \"none\", "
                + "\"facing\": 0.5}, \"note\": \"by hand\"},\n \"pack:toy/one\": false}");
        assertEquals(List.of(), said);
        OverrideFile.Gun m4 = all.get("pack:m4");
        assertTrue(m4.painted());
        assertEquals(new GunSpec.Region(List.of("root"), List.of("barrel")), m4.shell());
        assertEquals(List.of("round"), m4.bare());
        assertEquals(new GunSpec.LodFit(true, 0.5), m4.lod());
        assertFalse(all.get("pack:toy/one").painted());
        assertEquals(List.of("pack:m4", "pack:toy/one"), List.copyOf(all.keySet()));
        // a note is for people: what is painted, and so the key, is the same without it
        assertEquals(m4.rules(), read("{\"pack:m4\": {\"shell\": {\"include\": [\"root\"], \"exclude\": [\"barrel\"]}, "
                + "\"full\": {\"exclude\": [\"round\"]}, \"lod\": {\"scale\": \"none\", \"facing\": 0.5}}}")
                .get("pack:m4").rules());
        assertNull(read("{\"pack:m4\": {\"full\": {\"exclude\": []}}}").get("pack:m4").shell());
    }

    @Test
    void aGunWrittenWronglyCostsThatGunOnlyAndIsSaid() {
        String[] wrong = {"true", "3", "null", "[]", "{}", "{\"note\": 1}", "{\"shel\": {}}", "{\"shell\": []}",
                "{\"shell\": {}}", "{\"shell\": {\"exclude\": [\"a\"]}}", "{\"shell\": {\"include\": []}}",
                "{\"shell\": {\"include\": \"root\"}}", "{\"shell\": {\"include\": [3]}}",
                "{\"shell\": {\"include\": [\"\"]}}", "{\"shell\": {\"include\": [\"root\"], \"excludes\": []}}",
                "{\"full\": {}}", "{\"full\": {\"include\": []}}", "{\"lod\": {}}", "{\"lod\": {\"scale\": 1}}",
                "{\"lod\": {\"facing\": 2}}", "{\"lod\": {\"facing\": \"x\"}}", "{\"lod\": {\"near\": 1}}",
                "{\"shell\": {\"include\": [\"" + "x".repeat(300) + "\"]}}"};
        for (String w : wrong) {
            Map<String, OverrideFile.Gun> all = read("{\"pack:m4\": " + w + ", \"pack:ak\": false}");
            assertEquals(List.of("pack:ak"), List.copyOf(all.keySet()), w);
            assertEquals(1, said.size(), w + " " + said);
            assertTrue(said.get(0).contains("pack:m4") && said.get(0).length() < 300, said.get(0));
        }
        for (String id : new String[]{"m4", "Pack:m4", "pack:M4", "pack:a:b", "", "pack:" + "x".repeat(200)}) {
            assertEquals(List.of("pack:ak"), List.copyOf(read("{\"" + id + "\": false, \"pack:ak\": false}").keySet()));
            assertEquals(1, said.size(), id);
        }
    }

    @Test
    void aFileThatIsNotOneIsPassedOverWhole() {
        StringBuilder many = new StringBuilder("{\"pack:g\": false");
        for (int i = 0; i < OverrideFile.MAX_GUNS; i++) {
            many.append(", \"pack:g").append(i).append("\": false");
        }
        StringBuilder bones = new StringBuilder("\"a\"");
        for (int i = 0; i < OverrideFile.MAX_BONES; i++) {
            bones.append(", \"a\"");
        }
        for (String bad : new String[]{"", "[]", "3", "{\"pack:m4\": ", "[".repeat(100), many + "}",
                " ".repeat(OverrideFile.MAX_BYTES + 1)}) {
            assertEquals(Map.of(), read(bad), bad.length() > 60 ? bad.substring(0, 60) : bad);
            assertEquals(1, said.size());
        }
        assertEquals(Map.of(), read("{\"pack:m4\": {\"full\": {\"exclude\": [" + bones + "]}}}"));
        assertEquals(1, said.size());
    }
}
