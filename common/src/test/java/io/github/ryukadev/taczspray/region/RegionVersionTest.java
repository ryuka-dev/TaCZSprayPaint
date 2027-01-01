package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Regions are kept on players' machines by {@link RegionGenerator#VERSION} and the gun's rules in {@code guns.json}
 * (and its files): whatever changes what is generated from the same files under the same rules must raise the version,
 * or a player keeps regions of the old generator and the new one's for other guns, side by side. This holds the
 * generator to that. Each version's line of {@code region-version.json} records
 *
 * <ul>
 *   <li>{@code fixtures}: a fingerprint of the made-up guns of {@link RegionFixtures} generated here and of the limits
 *       and weights that decide which guns are refused, which must be the current version's;
 *   <li>{@code regions}: for each region directory, the hash of its gun's rules to the digest of its frozen files
 *       ({@code regions-sha.json}). Under rules a directory is recorded with, its frozen files must be the recorded
 *       ones. New directories and new rules are recorded, not failed: {@code ./gradlew :common:regionFreeze -Pwrite}
 *       adds them when it writes the hashes, so a gun added or a shell changed does not make every player generate
 *       every region again.
 * </ul>
 *
 * <p>When it fails on purpose: raise {@code VERSION}; {@code regionFreeze -Pwrite} (with {@code -Paccept} for the
 * changed regions) writes the new version's line. Never edit a released version's line, or take a record from it. Until
 * the generator first ships (1.4), version 1's line is recorded again.
 */
class RegionVersionTest {
    private static final int SEEDS = 12;

    @Test
    void whatIsGeneratedHasNotChangedUnderThisVersion() throws IOException {
        JsonObject history = json("/region-version.json");
        int version = RegionGenerator.VERSION;
        for (Map.Entry<String, JsonElement> e : history.entrySet()) {
            int v = Integer.parseInt(e.getKey());
            assertTrue(v >= 1 && v <= version, "region-version.json has a line for version " + v + ", past "
                    + version);
            assertTrue(e.getValue().isJsonObject() && e.getValue().getAsJsonObject().has("fixtures")
                    && e.getValue().getAsJsonObject().has("regions"), "version " + v + "'s line is not {fixtures, "
                    + "regions}");
        }
        JsonElement recorded = history.get(String.valueOf(version));
        if (recorded == null) {
            fail("region-version.json has no line for version " + version + ": ./gradlew :common:regionFreeze -Pwrite "
                    + "writes it");
        }
        JsonObject line = recorded.getAsJsonObject();
        String now = fixtures();
        if (!line.get("fixtures").getAsString().equals(now)) {
            fail("what the region generator gives the made-up guns has changed (fingerprint " + now + ", version "
                    + version + " recorded " + line.get("fixtures").getAsString() + "): raise RegionGenerator.VERSION");
        }
        List<String> changed = new ArrayList<>();
        List<String> unrecorded = new ArrayList<>();
        Map<String, Map<String, String>> records = records(line);
        Map<String, String> rules = rulesByDirectory();
        JsonObject sha = json("/regions-sha.json");
        for (Map.Entry<String, JsonElement> d : sha.entrySet()) {
            String rule = rules.get(d.getKey());
            assertNotNull(rule, d.getKey() + " is in regions-sha.json and not in regions.json");
            String digest = FreezePlan.filesDigest(files(d.getValue().getAsJsonObject()));
            String was = records.getOrDefault(d.getKey(), Map.of()).get(rule);
            if (was == null) {
                unrecorded.add(d.getKey());
            } else if (!was.equals(digest)) {
                changed.add(d.getKey());
            }
        }
        assertEquals(List.of(), changed, "frozen files that differ from those recorded under version " + version
                + " with the same rules: the generator changed, raise RegionGenerator.VERSION");
        assertEquals(List.of(), unrecorded, "directories and rules not recorded under version " + version
                + ": ./gradlew :common:regionFreeze -Pwrite records them");
    }

    @Test
    void theMadeUpGunsAreGeneratedAndNotAllRefused() {
        List<String> outcomes = RegionFixtures.outcomes(SEEDS);
        long refused = outcomes.stream().filter(s -> s.contains("refused")).count();
        assertTrue(refused < outcomes.size() / 2, "most made-up guns are refused: " + outcomes);
        assertTrue(outcomes.stream().anyMatch(s -> s.contains(" full ") && !s.contains("refused") && !s.endsWith(" -")),
                "no made-up gun has longer magazines' texels: " + outcomes);
        assertEquals(outcomes, RegionFixtures.outcomes(SEEDS), "generated twice, differently");
    }

    /** The fingerprint of the made-up guns' regions and of the limits and weights that refuse guns. */
    static String fixtures() {
        List<String> parts = new ArrayList<>(RegionLimits.refusals());
        parts.addAll(RegionFixtures.outcomes(SEEDS));
        return RegionParityTest.sha256(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
    }

    /** A line's records as {@code region-version.json} writes them: directory to rules hash to files' digest. */
    static JsonObject regionsJson(Map<String, Map<String, String>> records) {
        JsonObject o = new JsonObject();
        new TreeMap<>(records).forEach((dir, r) -> {
            JsonObject byRules = new JsonObject();
            new TreeMap<>(r).forEach(byRules::addProperty);
            o.add(dir, byRules);
        });
        return o;
    }

    private static Map<String, Map<String, String>> records(JsonObject line) {
        Map<String, Map<String, String>> out = new TreeMap<>();
        line.getAsJsonObject("regions").entrySet().forEach(d -> {
            Map<String, String> r = new TreeMap<>();
            d.getValue().getAsJsonObject().entrySet().forEach(e -> r.put(e.getKey(), e.getValue().getAsString()));
            out.put(d.getKey(), r);
        });
        return out;
    }

    /** Every directory regions.json names to the hash of its gun's rules in the jar's guns.json. */
    static Map<String, String> rulesByDirectory() throws IOException {
        GunSpec spec = GunSpec.shipped();
        Map<String, String> out = new TreeMap<>();
        for (Map.Entry<String, JsonElement> g : json("/assets/taczspray/finishes/regions.json").entrySet()) {
            String rule = FreezePlan.rulesHash(spec.rules(g.getKey()));
            for (Map.Entry<String, JsonElement> c : g.getValue().getAsJsonObject().entrySet()) {
                if (c.getValue().isJsonPrimitive()) {
                    out.put(c.getValue().getAsString(), rule);
                } else {
                    c.getValue().getAsJsonObject().entrySet().forEach(f -> out.put(f.getValue().getAsString(), rule));
                }
            }
        }
        return out;
    }

    private static Map<String, String> files(JsonObject o) {
        Map<String, String> m = new TreeMap<>();
        o.entrySet().forEach(e -> m.put(e.getKey(), e.getValue().getAsString()));
        return m;
    }

    private static JsonObject json(String resource) throws IOException {
        try (InputStream in = RegionVersionTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "no " + resource);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
