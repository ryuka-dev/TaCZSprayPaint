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
            if (!o.has("size") || o.getAsJsonObject("near_keys").isEmpty() || o.has("keys")) {
                wrong.add(e.getKey());
            }
            // a far key only where there is a far texture for it
            if (!o.has("far") && !o.getAsJsonObject("far_keys").isEmpty()) {
                wrong.add(e.getKey() + " has far keys and no far texture");
            }
            for (String which : new String[]{"near_keys", "far_keys"}) {
                o.getAsJsonObject(which).keySet().forEach(k -> {
                    if (!k.matches("[0-9a-f]{64}")) {
                        wrong.add(e.getKey() + " " + k);
                    }
                });
            }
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
        String near = first(table, ak, "near_keys");
        String far = first(table, ak, "far_keys");
        assertTrue(layouts.fitsNear(ak, near));
        assertTrue(layouts.fitsFar(ak, far));
        assertFalse(layouts.fitsNear(ak, far), "a far key is no near key");
        assertFalse(layouts.fitsFar(ak, near), "nor the other way round");
        assertFalse(layouts.fitsNear(ak, "0".repeat(64)));
        assertFalse(layouts.releasesOf(ak, near).isEmpty());
        assertTrue(layouts.releasesOf(ak, far).isEmpty(), "releases are said of near keys");
        String other = layouts.of("tacz:m4a1");
        assertFalse(layouts.fitsNear(ak, first(table, other, "near_keys")), "another gun's key");
        assertThrows(IOException.class, () -> layouts.size("no_such_layout"));
        assertThrows(IOException.class, () -> layouts.fitsNear("../x", near));
        assertThrows(IOException.class, () -> layouts.fitsFar("no_such_layout", far));
    }

    private static String first(JsonObject table, String layout, String which) {
        return table.getAsJsonObject(layout).getAsJsonObject(which).keySet().iterator().next();
    }

    /**
     * Two layouts are one paper when a gun of each is laid out alike: the names were split for their regions, not for
     * their textures (mk14 across TaCZ releases), and a gun's layouts across releases that lay it out otherwise are
     * not.
     */
    @Test
    void layoutsWithAKeyInCommonAreOnePaper() throws IOException {
        Layouts layouts = Layouts.load("1.2.0");
        JsonObject table = resource("layouts.json").getAsJsonObject("layouts");
        assertTrue(layouts.sameNear("ak47_full_12", "ak47_full_12"));
        assertTrue(layouts.sameNear("mk14_full_116", "mk14_full_117"));
        assertTrue(layouts.sameNear("mk14_full_117", "mk14_full_116"));
        assertFalse(layouts.sameNear("ak47_full_117", "ak47_full_12"));
        assertFalse(layouts.sameNear("ak47_full_12", "m4a1_full_12"));
        assertThrows(IOException.class, () -> layouts.sameNear("ak47_full_12", "no_such_layout"));
        assertThrows(IOException.class, () -> layouts.sameNear("no_such_layout", "no_such_layout"));
        // and it is the keys that say so, for every pair of layouts of one gun
        int pairs = 0;
        for (String a : table.keySet()) {
            for (String b : table.keySet()) {
                java.util.Set<String> common = new java.util.HashSet<>(table.getAsJsonObject(a)
                        .getAsJsonObject("near_keys").keySet());
                common.retainAll(table.getAsJsonObject(b).getAsJsonObject("near_keys").keySet());
                assertEquals(!common.isEmpty(), layouts.sameNear(a, b), a + " " + b);
                pairs += a.equals(b) || common.isEmpty() ? 0 : 1;
            }
        }
        assertTrue(pairs > 0, "layouts of the frozen table that are laid out alike");
        assertTrue(layouts.sameNear("rpk_full_118", "rpk_full_12"), "the far models differ, the near ones do not");
        assertTrue(layouts.sameNear("timeless50_full_116", "timeless50_full_117"), "one without a far model");
    }

    /**
     * The rule a picture is drawn by: on its layout's papers where it was painted on one of them (or says none), on
     * its own paper alone where it was painted on a model no default gun pack has; never on both, which would draw a
     * painting made on a changed model on the unchanged one.
     */
    @Test
    void aPictureOnItsOwnPaperIsDrawnOnThatAlone() {
        java.util.Set<String> painted = java.util.Set.of("a", "b");
        java.util.Set<String> here = java.util.Set.of("c");
        // painted on one of the layout's papers, or before papers were kept: any of the layout's
        assertEquals(Layouts.Fit.TAKES, Layouts.fit(painted, null, "a", here));
        assertEquals(Layouts.Fit.TAKES, Layouts.fit(painted, "a", "b", here));
        assertEquals(Layouts.Fit.THIS_RELEASE, Layouts.fit(painted, "a", "c", here));
        assertEquals(Layouts.Fit.OTHERWISE, Layouts.fit(painted, null, "x", here));
        // painted on its own: that alone
        assertEquals(Layouts.Fit.TAKES, Layouts.fit(painted, "p", "p", here));
        assertEquals(Layouts.Fit.OWN_PAPER, Layouts.fit(painted, "p", "a", here), "not the default pack's model");
        assertEquals(Layouts.Fit.OWN_PAPER, Layouts.fit(painted, "p", "c", here));
        assertEquals(Layouts.Fit.OWN_PAPER, Layouts.fit(painted, "p", "x", here));
        // a layout with no far model: a picture for it is drawn on no far model but its own paper's
        assertEquals(Layouts.Fit.OTHERWISE, Layouts.fit(java.util.Set.of(), null, "a", java.util.Set.of()));
        assertEquals(Layouts.Fit.TAKES, Layouts.fit(java.util.Set.of(), "p", "p", java.util.Set.of()));
    }

    /** The same on the frozen table, and what a server offers by it. */
    @Test
    void theRuleOnTheFrozenTable() throws IOException {
        Layouts layouts = Layouts.load("1.2.0");
        String official = new java.util.TreeSet<>(layouts.nearKeys("ak47_full_12")).first();
        String older = new java.util.TreeSet<>(layouts.nearKeys("ak47_full_117")).first();
        String own = "1".repeat(64);
        assertEquals(Layouts.Fit.TAKES, layouts.fitNear("ak47_full_12", null, official, "ak47_full_12"));
        assertEquals(Layouts.Fit.OWN_PAPER, layouts.fitNear("ak47_full_12", own, official, "ak47_full_12"));
        assertEquals(Layouts.Fit.TAKES, layouts.fitNear("ak47_full_12", own, own, "ak47_full_12"));
        assertEquals(Layouts.Fit.THIS_RELEASE, layouts.fitNear("ak47_full_117", older, official, "ak47_full_12"));
        assertEquals(Layouts.Fit.OTHERWISE, layouts.fitNear("ak47_full_12", null, older, "ak47_full_12"),
                "the default pack of another release, left in tacz/");
        assertEquals(Layouts.Fit.OTHERWISE, layouts.fitNear("ak47_full_12", null, own, null));
        // rpk: the near model alike from 1.1.8 to 1.2, the far one not
        String rpkFar = new java.util.TreeSet<>(layouts.farKeys("rpk_full_118")).first();
        String rpkFarHere = new java.util.TreeSet<>(layouts.farKeys("rpk_full_12")).first();
        assertEquals(Layouts.Fit.THIS_RELEASE, layouts.fitFar("rpk_full_118", rpkFar, rpkFarHere, "rpk_full_12"));
        // a server offers a picture where its layout is the gun's, or a gun of the gun's is laid out as it is drawn on
        assertTrue(layouts.offers("ak47_full_12", own, "ak47_full_12"), "a client with the pack draws it");
        assertTrue(layouts.offers("mk14_full_116", null, "mk14_full_12"));
        assertFalse(layouts.offers("ak47_full_117", null, "ak47_full_12"));
        assertFalse(layouts.offers("ak47_full_117", own, "ak47_full_12"));
        assertTrue(layouts.offers("ak47_full_117", official, "ak47_full_12"), "a paper a gun here is laid out as");
        assertFalse(layouts.offers("ak47_full_117", older, "ak47_full_12"), "the older release's own paper");
    }

    /** The table this reads is the second: near and far keys apart. One of the first is refused. */
    @Test
    void theTableIsOfTheSecondVersion() throws IOException {
        JsonObject regions = resource("regions.json");
        JsonObject table = resource("layouts.json");
        assertEquals(2, table.get("v").getAsInt());
        assertEquals(2, table.get("key").getAsInt());
        JsonObject first = resource("layouts.json");
        first.addProperty("v", 1);
        assertThrows(IOException.class, () -> Layouts.of(regions, first, "1.2.0"));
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
