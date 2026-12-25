package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The patterns as they go on guns of other gun packs: that one gun's files of a pattern stand for every gun's. */
class PackPatternsTest {
    private static final Path FINISHES = Path.of("src/main/resources/assets/taczspray/finishes");

    /** What the pattern is read from on one gun is, but for the region, what it is read from on every other. */
    @Test
    void aPatternsFilesAreTheSameOnEveryGunButForTheRegion() throws IOException {
        FinishTable table = FinishTable.parse(JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/taczspray/finish_table.json"))).getAsJsonObject());
        JsonObject regions = JsonParser.parseString(Files.readString(FINISHES.resolve("regions.json")))
                .getAsJsonObject();
        Set<String> looks = new TreeSet<>();
        for (FinishTable.Entry e : table.entries()) {
            looks.add(e.look());
            PackPatterns.Pattern p = PackPatterns.of(e.look());
            JsonObject here = json(e.id());
            JsonObject there = json(p.files());
            String short_ = e.gun().substring(e.gun().indexOf(':') + 1);
            assertEquals(regions.getAsJsonObject(short_).get(p.full() ? "full" : "shell"), here.get("texels"), e.id());
            here.remove("texels");
            there.remove("texels");
            assertEquals(there, here, e.id());
            assertArrayEquals(Files.readAllBytes(FINISHES.resolve(p.files()).resolve("pattern.png")),
                    Files.readAllBytes(FINISHES.resolve(e.id()).resolve("pattern.png")), e.id());
        }
        assertEquals(looks, PackPatterns.shipped().keySet(), "every pattern of the table, and no other look");
    }

    private static JsonObject json(String finish) throws IOException {
        return JsonParser.parseString(Files.readString(FINISHES.resolve(finish).resolve("finish.json")))
                .getAsJsonObject();
    }

    @Test
    void aFileNotLaidOutSoIsRefused() {
        for (String bad : new String[]{"{\"carbon\": {\"files\": \"ak47_carbon\", \"cover\": \"half\"}}",
                "{\"carbon\": {\"files\": \"ak47_gold\", \"cover\": \"full\"}}",
                "{\"carbon\": {\"files\": \"../ak47_carbon\", \"cover\": \"full\"}}"}) {
            assertThrows(IllegalArgumentException.class, () -> PackPatterns.read(bad.getBytes()), bad);
        }
    }

    /** An owner's pattern for every gun may go on any; one for guns it names, or a painted one, may not. */
    @Test
    void ofTheOwnersFinishesOnlyPatternsForEveryGunAreAmongThem() {
        CustomFinish all = finish("all", "{\"v\": 1, \"grade\": 2}");
        CustomFinish some = finish("some", "{\"v\": 1, \"grade\": 2, \"guns\": [\"tacz:ak47\"]}");
        Set<String> looks = PackPatterns.looks(List.of(all, some));
        assertTrue(looks.contains("custom_all"));
        assertFalse(looks.contains("custom_some"));
        assertTrue(looks.containsAll(PackPatterns.shipped().keySet()));
        assertEquals(PackPatterns.shipped().size() + 1, looks.size());
    }

    private static CustomFinish finish(String folder, String json) {
        return CustomFinish.parse(folder, JsonParser.parseString(json).getAsJsonObject(), 16, new int[16 * 16]);
    }
}
