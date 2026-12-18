package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Regions are kept on players' machines by {@link RegionGenerator#VERSION}: whatever changes what is generated from the
 * same files must raise it, or a player keeps regions of the old generator and the new one's for other guns, side by
 * side. This holds the generator to that: a fingerprint of what it gives (the default gun packs' frozen hashes, the
 * made-up guns of {@link RegionFixtures} generated here, and the limits and weights that decide which guns are refused)
 * is recorded for each version in {@code region-version.json}, and a fingerprint that differs from the current
 * version's fails.
 *
 * <p>When it fails on purpose: raise {@code VERSION} and add a line for it with the fingerprint the failure prints.
 * Never edit a released version's line. Until the generator first ships (1.4), version 1's line is recorded again.
 */
class RegionVersionTest {
    private static final int SEEDS = 12;

    @Test
    void whatIsGeneratedHasNotChangedUnderThisVersion() throws IOException {
        String now = fingerprint();
        JsonObject history = json("/region-version.json");
        int version = RegionGenerator.VERSION;
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, com.google.gson.JsonElement> e : history.entrySet()) {
            int v = Integer.parseInt(e.getKey());
            assertTrue(v >= 1 && v <= version, "region-version.json has a line for version " + v + ", past "
                    + version);
            assertTrue(seen.add(e.getValue().getAsString()), "two versions with one fingerprint: " + e.getKey());
        }
        com.google.gson.JsonElement recorded = history.get(String.valueOf(version));
        if (recorded == null) {
            fail("region-version.json has no line for version " + version + "; this one's fingerprint is " + now);
        }
        if (!recorded.getAsString().equals(now)) {
            fail("what the region generator gives has changed (fingerprint " + now + ", version " + version
                    + " recorded " + recorded.getAsString() + "): raise RegionGenerator.VERSION and add a line for it");
        }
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

    static String fingerprint() throws IOException {
        List<String> parts = new ArrayList<>();
        parts.add("work " + RegionLimits.WORK + " texels " + RegionLimits.TEXELS + " pixels " + RegionLimits.MARK_PIXELS
                + " " + RegionLimits.REGION_PIXELS + " values " + RegionLimits.FILE_VALUES + " " + RegionLimits.GUN_VALUES);
        // the other limits a gun is refused by
        parts.add("files " + GunInputs.MAX_DISPLAY_BYTES + " " + GunInputs.MAX_MODEL_BYTES + " "
                + GunInputs.MAX_ANIMATION_BYTES + " " + GunInputs.MAX_JSON_DEPTH + " texture " + TextureAlpha.MAX_SIDE
                + " " + TextureAlpha.MAX_BYTES + " model " + ModelFaces.MAX_BONES + " " + ModelFaces.DEEPEST + " "
                + ModelFaces.MAX_CUBES + " " + ModelFaces.MAX_FACES + " " + ModelFaces.MAX_NAME + " written "
                + TexelsWriter.MAX_N + " " + TexelsWriter.MAX_SIZE + " step "
                + RegionWork.STEP + " chunk " + RegionWork.Kind.CHUNK);
        for (RegionWork.Kind k : RegionWork.Kind.values()) {
            parts.add(k.name() + " " + k.weight);
        }
        JsonObject sha = json("/regions-sha.json");
        Set<String> frozen = new TreeSet<>();
        sha.entrySet().forEach(d -> d.getValue().getAsJsonObject().entrySet().forEach(f ->
                frozen.add(d.getKey() + "/" + f.getKey() + " " + f.getValue().getAsString())));
        parts.addAll(frozen);
        parts.addAll(RegionFixtures.outcomes(SEEDS));
        return RegionParityTest.sha256(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject json(String resource) throws IOException {
        try (InputStream in = RegionVersionTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "no " + resource);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
