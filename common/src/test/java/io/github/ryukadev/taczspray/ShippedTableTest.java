package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The finish data tools/pack.py generates, as it ships: what was released stays, every gun can take a server owner's
 * finishes, the English pattern names are English.
 */
class ShippedTableTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    /** The finishes TaCZ Spray Paint 1.2.0 shipped: id, gun and grade. A finish a player has must not disappear. */
    private static final Path RELEASED = Path.of("src/test/resources/shipped/finishes-1.2.0.tsv");

    private static JsonObject json(String path) throws IOException {
        return JsonParser.parseString(Files.readString(RESOURCES.resolve(path), StandardCharsets.UTF_8))
                .getAsJsonObject();
    }

    private static Map<String, JsonObject> table() throws IOException {
        Map<String, JsonObject> out = new HashMap<>();
        for (JsonElement e : json("data/taczspray/finish_table.json").getAsJsonArray("finishes")) {
            JsonObject f = e.getAsJsonObject();
            assertTrue(out.put(f.get("id").getAsString(), f) == null, "twice in the table: " + f.get("id"));
        }
        return out;
    }

    @Test
    void everyReleasedFinishIsStillThereWithItsGunAndGrade() throws IOException {
        Map<String, JsonObject> table = table();
        List<String> lines = Files.readAllLines(RELEASED, StandardCharsets.UTF_8);
        List<String> wrong = new ArrayList<>();
        for (String line : lines) {
            String[] c = line.split("\t");
            JsonObject f = table.get(c[0]);
            if (f == null) {
                wrong.add(c[0] + " is gone");
            } else if (!f.get("gun").getAsString().equals(c[1]) || f.get("grade").getAsInt() != Integer.parseInt(c[2])) {
                wrong.add(c[0] + " is now " + f);
            }
        }
        assertEquals(492, lines.size());
        assertEquals(List.of(), wrong);
    }

    @Test
    void malachiteIsNeverWornPastItsLimit() throws IOException {
        int n = 0;
        for (JsonObject f : table().values()) {
            if (f.get("look").getAsString().equals("malachite")) {
                n++;
                assertTrue(f.get("wear_max").getAsDouble() <= 0.45, f.toString());
            }
        }
        assertTrue(n > 0, "no malachite finishes");
    }

    /**
     * Every gun in the table has a shell and a whole-gun region, and each names directories the frozen layouts have: one
     * directory for every release, or one per release family that includes "1.2" (without it, TaCZ 1.2 would take
     * the layout of an older family and paint in the wrong places).
     */
    @Test
    void everyGunInTheTableHasBothRegions() throws IOException {
        JsonObject regions = json("assets/taczspray/finishes/regions.json");
        JsonObject layouts = json("assets/taczspray/finishes/layouts.json").getAsJsonObject("layouts");
        TreeSet<String> guns = new TreeSet<>();
        for (JsonObject f : table().values()) {
            guns.add(f.get("gun").getAsString());
        }
        List<String> wrong = new ArrayList<>();
        for (String gun : guns) {
            JsonObject r = regions.getAsJsonObject(gun.substring(gun.indexOf(':') + 1));
            for (String cover : new String[]{"shell", "full"}) {
                JsonElement e = r == null ? null : r.get(cover);
                List<String> dirs = new ArrayList<>();
                if (e == null) {
                    wrong.add(gun + " " + cover + ": none");
                } else if (e.isJsonPrimitive()) {
                    dirs.add(e.getAsString());
                } else if (!e.getAsJsonObject().has("1.2")) {
                    wrong.add(gun + " " + cover + ": no \"1.2\" in " + e);
                } else {
                    e.getAsJsonObject().entrySet().forEach(f -> dirs.add(f.getValue().getAsString()));
                }
                for (String dir : dirs) {
                    if (!layouts.has(dir)) {
                        wrong.add(gun + " " + cover + ": " + dir + " is not in layouts.json");
                    }
                }
            }
        }
        assertEquals(List.of(), wrong);
        assertEquals(70, guns.size(), "TaCZ 1.2.0's default gun pack has 70 guns");
    }

    /** Every gun has 5 to 6 Standard, 5 to 6 Modified, 3 to 4 Custom and 2 to 3 Collector's patterns. */
    @Test
    void everyGunHasItsShareOfEachGrade() throws IOException {
        int[][] range = {{5, 6}, {5, 6}, {3, 4}, {2, 3}};
        Map<String, int[]> counts = new HashMap<>();
        for (JsonObject f : table().values()) {
            int grade = f.get("grade").getAsInt();
            assertTrue(grade >= 1 && grade <= 4, "a pattern finish of grade " + grade + ": " + f);
            counts.computeIfAbsent(f.get("gun").getAsString(), g -> new int[4])[grade - 1]++;
        }
        List<String> wrong = new ArrayList<>();
        counts.forEach((gun, n) -> {
            for (int g = 0; g < 4; g++) {
                if (n[g] < range[g][0] || n[g] > range[g][1]) {
                    wrong.add(gun + " has " + n[g] + " of grade " + (g + 1));
                }
            }
        });
        wrong.sort(null);
        assertEquals(List.of(), wrong);
    }

    @Test
    void englishPatternNamesHaveNoChinese() throws IOException {
        JsonObject english = json("assets/taczspray/lang/en_us.json");
        List<String> wrong = new ArrayList<>();
        for (String key : english.keySet()) {
            String name = english.get(key).getAsString();
            if (key.startsWith("taczspray.pattern.") && name.codePoints().anyMatch(
                    cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN)) {
                wrong.add(key + " = " + name);
            }
        }
        assertFalse(english.keySet().stream().noneMatch(k -> k.startsWith("taczspray.pattern.")));
        assertEquals(List.of(), wrong);
    }
}
