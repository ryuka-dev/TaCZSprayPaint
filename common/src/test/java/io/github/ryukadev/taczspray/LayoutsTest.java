package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.client.SkinTexels;
import io.github.ryukadev.taczspray.region.LayoutKey;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The frozen table of layouts ({@code layouts.json}) and what {@link Layouts} reads from it. */
class LayoutsTest {
    private static JsonObject resource(String name) throws IOException {
        try (InputStream in = LayoutsTest.class.getResourceAsStream("/assets/taczspray/finishes/" + name)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    /** Every directory regions.json names has an entry, with a size and at least one key, and nothing else has one. */
    @Test
    void everyDirectoryAndNoOther() throws IOException {
        JsonObject regions = resource("regions.json");
        JsonObject table = resource("layouts.json");
        assertEquals(Layouts.TABLE, table.get("v").getAsInt());
        assertEquals(LayoutKey.VERSION, table.get("key").getAsInt());
        JsonObject layouts = table.getAsJsonObject("layouts");
        java.util.Set<String> named = new java.util.TreeSet<>();
        for (Map.Entry<String, JsonElement> g : regions.entrySet()) {
            for (Map.Entry<String, JsonElement> c : g.getValue().getAsJsonObject().entrySet()) {
                if (c.getValue().isJsonPrimitive()) {
                    named.add(c.getValue().getAsString());
                } else {
                    c.getValue().getAsJsonObject().entrySet().forEach(f -> named.add(f.getValue().getAsString()));
                }
            }
        }
        assertEquals(named, layouts.keySet());
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : layouts.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            if (!o.has("size") || o.getAsJsonObject("keys").isEmpty()) {
                wrong.add(e.getKey());
            }
            o.getAsJsonObject("keys").keySet().forEach(k -> {
                if (!k.matches("[0-9a-f]{64}")) {
                    wrong.add(e.getKey() + " " + k);
                }
            });
        }
        assertTrue(wrong.isEmpty(), wrong.toString());
    }

    /**
     * The sizes are those of the regions the mod once shipped, which the server read from their files before the
     * table: as the region export has them ({@code ./gradlew :common:regionExport}; skipped without one).
     */
    @Test
    void sizesAsTheShippedRegions() throws IOException {
        java.nio.file.Path export = java.nio.file.Path.of(System.getProperty("taczspray.parity.root", ".."))
                .resolve("build/regions-java/export.json");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isRegularFile(export), "no region export");
        org.junit.jupiter.api.Assumptions.assumeFalse(com.google.gson.JsonParser.parseString(
                java.nio.file.Files.readString(export)).getAsJsonObject().get("partial").getAsBoolean(),
                "a partial export");
        Layouts layouts = Layouts.load("1.2.0");
        JsonObject table = resource("layouts.json").getAsJsonObject("layouts");
        int compared = 0;
        for (String dir : table.keySet()) {
            int[] main = header(dir, "main.bin");
            if (main == null) {
                continue;
            }
            compared++;
            assertArrayEquals(main, layouts.size(dir), dir);
            int[] lod = header(dir, "lod.bin");
            if (lod == null) {
                assertNull(layouts.farSize(dir), dir);
            } else {
                assertArrayEquals(lod, layouts.farSize(dir), dir);
            }
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(compared > 0, "no region export to compare with");
        assertEquals(table.size(), compared, "every directory compared");
    }

    private static int[] header(String dir, String file) throws IOException {
        // the tests run in common/; the export is the repository's
        java.nio.file.Path p = java.nio.file.Path.of(System.getProperty("taczspray.parity.root", ".."))
                .resolve("build/regions-java").resolve(dir).resolve(file);
        if (!java.nio.file.Files.isRegularFile(p)) {
            return null;
        }
        try (InputStream in = java.nio.file.Files.newInputStream(p)) {
            return SkinTexels.size(in);
        }
    }

    @Test
    void fitsOnlyTheKeysOfItsLayout() throws IOException {
        Layouts layouts = Layouts.load("1.2.0");
        JsonObject table = resource("layouts.json").getAsJsonObject("layouts");
        String ak = layouts.of("tacz:ak47");
        String key = table.getAsJsonObject(ak).getAsJsonObject("keys").keySet().iterator().next();
        assertTrue(layouts.fits(ak, key));
        assertFalse(layouts.fits(ak, "0".repeat(64)));
        assertFalse(layouts.releasesOf(ak, key).isEmpty());
        String other = layouts.of("tacz:m4a1");
        String m4 = table.getAsJsonObject(other).getAsJsonObject("keys").keySet().iterator().next();
        assertFalse(layouts.fits(ak, m4), "another gun's key");
        assertThrows(IOException.class, () -> layouts.size("no_such_layout"));
        assertThrows(IOException.class, () -> layouts.fits("../x", key));
    }

    @Test
    void anotherVersionOfTheTableIsRefused() throws IOException {
        JsonObject regions = resource("regions.json");
        JsonObject table = resource("layouts.json");
        table.addProperty("key", LayoutKey.VERSION + 1);
        assertThrows(IOException.class, () -> Layouts.of(regions, table, "1.2.0"));
        JsonObject broken = new JsonObject();
        assertThrows(IOException.class, () -> Layouts.of(regions, broken, "1.2.0"));
        JsonObject empty = resource("layouts.json");
        empty.remove("layouts");
        assertThrows(IOException.class, () -> Layouts.of(regions, empty, "1.2.0"));
    }
}
