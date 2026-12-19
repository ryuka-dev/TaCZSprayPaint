package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link FreezePlan}: the rules the region tables are written by, on made-up tables and regions. */
class FreezePlanTest {
    private static final String R = "rules";
    private static final String R2 = "rules, changed";
    private static final String F118 = "1.1.8-hotfix";
    private static final String FORGE = "1.2.0-hotfix forge";
    private static final String NEO = "1.2.0-hotfix neoforge";

    /** Gun g as the tables have it: one whole-gun directory, a shell per family. */
    private static final String REGIONS = """
            {"g": {"full": "g_full", "shell": {"1.1.8": "g_shell_118", "1.2": "g_shell_12"}}}""";
    private static final String SHA = """
            {"g_full": {"main.bin": "f", "mags.bin": "m"}, "g_shell_118": {"main.bin": "s1"},
             "g_shell_12": {"main.bin": "s2"}}""";

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static SortedMap<String, String> files(String main) {
        SortedMap<String, String> m = new TreeMap<>();
        m.put("main.bin", main);
        return m;
    }

    private static FreezePlan.Generated gen(String label, String gun, GunSpec.Cover cover, SortedMap<String, String> f) {
        String family = label.startsWith("1.1.8") ? "1.1.8" : label.startsWith("1.3") ? "1.3.0"
                : label.startsWith("1.1.7") ? "1.1.7" : "1.2.0";
        return new FreezePlan.Generated(label, family, gun, cover, f, new int[]{64, 64}, null, "near " + gun, null);
    }

    private static SortedMap<String, String> full(String main) {
        SortedMap<String, String> m = files(main);
        m.put("mags.bin", "m");
        return m;
    }

    /** What the releases give when nothing changed: g on 1.1.8 and on 1.2.0 (two loaders). */
    private static List<FreezePlan.Generated> asFrozen() {
        List<FreezePlan.Generated> g = new ArrayList<>();
        for (String label : List.of(F118, FORGE, NEO)) {
            g.add(gen(label, "g", GunSpec.Cover.FULL, full("f")));
            g.add(gen(label, "g", GunSpec.Cover.SHELL, files(label.equals(F118) ? "s1" : "s2")));
        }
        return g;
    }

    private static Map<String, Map<String, String>> recorded() {
        JsonObject sha = json(SHA);
        Map<String, Map<String, String>> r = new TreeMap<>();
        sha.entrySet().forEach(d -> {
            Map<String, String> f = new TreeMap<>();
            d.getValue().getAsJsonObject().entrySet().forEach(e -> f.put(e.getKey(), e.getValue().getAsString()));
            r.put(d.getKey(), new TreeMap<>(Map.of(R, FreezePlan.filesDigest(f))));
        });
        return r;
    }

    private static FreezePlan.Outcome plan(List<String> families, List<FreezePlan.Generated> generated,
                                           Map<String, String> rules, Set<String> accept,
                                           Map<String, List<String>> painted) {
        return FreezePlan.plan(new FreezePlan.Input(families, Set.of("1.1.8", "1.2.0"), json(REGIONS), json(SHA),
                recorded(), rules, generated, accept, painted, packs(generated),
                families.contains("1.3.0") ? Set.of("1.3.0") : Set.of()));
    }

    /** Each release's pack as having the guns it gives regions for; the first of each family unpacked. */
    private static List<FreezePlan.Pack> packs(List<FreezePlan.Generated> generated) {
        Map<String, FreezePlan.Pack> packs = new java.util.LinkedHashMap<>();
        Set<String> families = new java.util.HashSet<>();
        for (FreezePlan.Generated g : generated) {
            packs.computeIfAbsent(g.label(), l -> new FreezePlan.Pack(l, g.family(), families.add(g.family()),
                    new java.util.TreeSet<>())).guns().add(g.gun());
        }
        return new ArrayList<>(packs.values());
    }

    private static FreezePlan.Outcome plan(List<FreezePlan.Generated> generated, Map<String, String> rules,
                                           Set<String> accept) {
        return plan(List.of("1.1.8", "1.2.0"), generated, rules, accept, Map.of());
    }

    private static List<FreezePlan.Generated> replace(List<FreezePlan.Generated> all, String label,
                                                      GunSpec.Cover cover, SortedMap<String, String> f) {
        List<FreezePlan.Generated> out = new ArrayList<>();
        for (FreezePlan.Generated g : all) {
            out.add(g.label().equals(label) && g.cover() == cover ? gen(label, g.gun(), cover, f) : g);
        }
        return out;
    }

    private static void refused(FreezePlan.Outcome o, String saying) {
        assertTrue(o.refused(), "not refused");
        assertTrue(o.refusals().stream().anyMatch(r -> r.contains(saying)), o.refusals().toString());
        assertEquals(null, o.regions());
    }

    @Test
    void nothingChanged() {
        FreezePlan.Outcome o = plan(asFrozen(), Map.of("g", R), Set.of());
        assertFalse(o.refused(), o.refusals().toString());
        assertEquals(json(REGIONS), o.regions());
        assertEquals(json(SHA), o.sha());
        assertEquals(recorded(), o.recorded());
        assertEquals(List.of(), o.notes());
        assertEquals(json("""
                {"size": [64, 64], "near_keys": {"near g": ["1.1.8-hotfix", "1.2.0-hotfix forge",
                 "1.2.0-hotfix neoforge"]}, "far_keys": {}}"""), o.layouts().getAsJsonObject("layouts")
                .getAsJsonObject("g_full"));
        assertEquals(Set.of("g_full", "g_shell_118", "g_shell_12"), o.layouts().getAsJsonObject("layouts").keySet());
    }

    @Test
    void aNewGunAlikeOnEveryFamilyHasOneDirectory() {
        List<FreezePlan.Generated> g = asFrozen();
        for (String label : List.of(F118, FORGE, NEO)) {
            g.add(gen(label, "h", GunSpec.Cover.FULL, files("hf")));
            g.add(gen(label, "h", GunSpec.Cover.SHELL, files("hs")));
        }
        FreezePlan.Outcome o = plan(g, Map.of("g", R, "h", R), Set.of());
        assertFalse(o.refused(), o.refusals().toString());
        assertEquals(json("{\"full\": \"h_full\", \"shell\": \"h_shell\"}"), o.regions().getAsJsonObject("h"));
        assertEquals(json("{\"main.bin\": \"hs\"}"), o.sha().getAsJsonObject("h_shell"));
        assertEquals(Map.of(R, FreezePlan.filesDigest(Map.of("main.bin", "hf"))), o.recorded().get("h_full"));
        assertEquals(json(REGIONS).getAsJsonObject("g"), o.regions().getAsJsonObject("g"));
    }

    @Test
    void aNewGunThatDiffersIsNamedByTheOldestFamilyGivingEachRegion() {
        List<FreezePlan.Generated> g = new ArrayList<>();
        g.add(gen("1.1.7-hotfix", "h", GunSpec.Cover.SHELL, files("a")));
        g.add(gen(F118, "h", GunSpec.Cover.SHELL, files("b")));
        g.add(gen(FORGE, "h", GunSpec.Cover.SHELL, files("a")));
        g.add(gen(F118, "h", GunSpec.Cover.FULL, files("c")));
        g.add(gen(FORGE, "h", GunSpec.Cover.FULL, files("c")));
        FreezePlan.Outcome o = FreezePlan.plan(new FreezePlan.Input(List.of("1.1.7", "1.1.8", "1.2.0"),
                Set.of("1.1.7", "1.1.8", "1.2.0"), new JsonObject(), new JsonObject(), Map.of(), Map.of("h", R), g,
                Set.of(), Map.of(), packs(g), Set.of()));
        assertFalse(o.refused(), o.refusals().toString());
        assertEquals(json("""
                {"full": "h_full", "shell": {"1.1.7": "h_shell_117", "1.1.8": "h_shell_118", "1.2": "h_shell_117"}}"""),
                o.regions().getAsJsonObject("h"));
        assertEquals(Set.of("h_full", "h_shell_117", "h_shell_118"), o.sha().keySet());
    }

    @Test
    void aNewReleaseOfAFamilyChangesOnlyTheLayoutsReleases() {
        List<FreezePlan.Generated> g = asFrozen();
        g.add(gen("1.2.0-hotfix2 forge", "g", GunSpec.Cover.FULL, full("f")));
        g.add(gen("1.2.0-hotfix2 forge", "g", GunSpec.Cover.SHELL, files("s2")));
        FreezePlan.Outcome o = plan(g, Map.of("g", R), Set.of());
        assertFalse(o.refused(), o.refusals().toString());
        assertEquals(json(REGIONS), o.regions());
        assertEquals(json(SHA), o.sha());
        assertEquals(recorded(), o.recorded());
        assertTrue(o.layouts().getAsJsonObject("layouts").getAsJsonObject("g_shell_12").getAsJsonObject("near_keys")
                .getAsJsonArray("near g").toString().contains("1.2.0-hotfix2 forge"));
        assertFalse(o.layouts().getAsJsonObject("layouts").getAsJsonObject("g_shell_118").getAsJsonObject("near_keys")
                .getAsJsonArray("near g").toString().contains("hotfix2"));
    }

    @Test
    void aNewFamilyJoinsADirectoryWithItsRegionOrStartsOne() {
        List<FreezePlan.Generated> g = asFrozen();
        g.add(gen("1.3.0", "g", GunSpec.Cover.SHELL, files("s2")));
        g.add(gen("1.3.0", "g", GunSpec.Cover.FULL, full("f")));
        FreezePlan.Outcome same = plan(List.of("1.1.8", "1.2.0", "1.3.0"), g, Map.of("g", R), Set.of(), Map.of());
        assertFalse(same.refused(), same.refusals().toString());
        assertEquals(json("""
                {"full": "g_full", "shell": {"1.1.8": "g_shell_118", "1.2": "g_shell_12", "1.3": "g_shell_12"}}"""),
                same.regions().getAsJsonObject("g"));
        assertEquals(json(SHA), same.sha());

        List<FreezePlan.Generated> other = replace(g, "1.3.0", GunSpec.Cover.FULL, full("f3"));
        FreezePlan.Outcome o = plan(List.of("1.1.8", "1.2.0", "1.3.0"), other, Map.of("g", R), Set.of(), Map.of());
        assertFalse(o.refused(), o.refusals().toString());
        assertEquals(json("{\"1.1.8\": \"g_full\", \"1.2\": \"g_full\", \"1.3\": \"g_full_13\"}"),
                o.regions().getAsJsonObject("g").getAsJsonObject("full"));
        assertEquals(json("{\"main.bin\": \"f3\", \"mags.bin\": \"m\"}"), o.sha().getAsJsonObject("g_full_13"));
        assertEquals(json(SHA).getAsJsonObject("g_full"), o.sha().getAsJsonObject("g_full"));
    }

    @Test
    void anAcceptedChangeOfShellUnderNewRulesReplacesTheHashesAndIsRecorded() {
        List<FreezePlan.Generated> g = asFrozen();
        g = replace(g, FORGE, GunSpec.Cover.SHELL, files("s2x"));
        g = replace(g, NEO, GunSpec.Cover.SHELL, files("s2x"));
        FreezePlan.Outcome o = plan(g, Map.of("g", R2), Set.of("g"));
        assertFalse(o.refused(), o.refusals().toString());
        assertEquals(json(REGIONS), o.regions(), "names stay");
        assertEquals(json("{\"main.bin\": \"s2x\"}"), o.sha().getAsJsonObject("g_shell_12"));
        assertEquals(json(SHA).getAsJsonObject("g_shell_118"), o.sha().getAsJsonObject("g_shell_118"));
        Map<String, String> r = o.recorded().get("g_shell_12");
        assertEquals(FreezePlan.filesDigest(Map.of("main.bin", "s2")), r.get(R), "a record is never taken back");
        assertEquals(FreezePlan.filesDigest(Map.of("main.bin", "s2x")), r.get(R2));
        assertTrue(o.notes().stream().anyMatch(n -> n.startsWith("g_shell_12: accepted")), o.notes().toString());
    }

    @Test
    void rulesChangedBackToOnesRecordedWithTheirFilesAreTaken() {
        // R -> R2 written, then R2 -> R again: the files are those R was recorded with
        List<FreezePlan.Generated> changed = replace(replace(asFrozen(), FORGE, GunSpec.Cover.SHELL, files("s2x")), NEO,
                GunSpec.Cover.SHELL, files("s2x"));
        FreezePlan.Outcome there = plan(changed, Map.of("g", R2), Set.of("g"));
        assertFalse(there.refused(), there.refusals().toString());
        FreezePlan.Outcome back = FreezePlan.plan(new FreezePlan.Input(List.of("1.1.8", "1.2.0"),
                Set.of("1.1.8", "1.2.0"), json(REGIONS), there.sha(), there.recorded(), Map.of("g", R), asFrozen(),
                Set.of("g"), Map.of(), packs(asFrozen()), Set.of()));
        assertFalse(back.refused(), back.refusals().toString());
        assertEquals(json(SHA), back.sha());
        assertEquals(there.recorded(), back.recorded(), "nothing new to record");
    }

    @Test
    void theUnpackedReleaseOfAFamilyHasEveryGunOfIt() {
        List<FreezePlan.Generated> g = asFrozen();
        g.add(gen(NEO, "h", GunSpec.Cover.FULL, files("hf")));
        g.add(gen(NEO, "h", GunSpec.Cover.SHELL, files("hs")));
        // forge 1.2.0-hotfix, unpacked, lacks h
        refused(plan(g, Map.of("g", R, "h", R), Set.of()), "the release tools/extract.py unpacks, lacks [h]");
        List<FreezePlan.Pack> moved = new ArrayList<>();
        for (FreezePlan.Pack p : packs(g)) {
            moved.add(new FreezePlan.Pack(p.label(), p.family(), p.label().equals(F118) || p.label().equals(NEO),
                    p.guns()));
        }
        FreezePlan.Outcome o = FreezePlan.plan(new FreezePlan.Input(List.of("1.1.8", "1.2.0"), Set.of("1.1.8", "1.2.0"),
                json(REGIONS), json(SHA), recorded(), Map.of("g", R, "h", R), g, Set.of(), Map.of(), moved, Set.of()));
        assertFalse(o.refused(), o.refusals().toString());
        assertTrue(o.notes().stream().anyMatch(n -> n.contains(FORGE + " lacks [h]")), o.notes().toString());
    }

    @Test
    void aFamilyNewToTheTablesIsTakenOnlyWhenNamed() {
        List<FreezePlan.Generated> g = asFrozen();
        g.add(gen("1.3.0", "g", GunSpec.Cover.SHELL, files("s2")));
        g.add(gen("1.3.0", "g", GunSpec.Cover.FULL, full("f")));
        FreezePlan.Outcome o = FreezePlan.plan(new FreezePlan.Input(List.of("1.1.8", "1.2.0", "1.3.0"),
                Set.of("1.1.8", "1.2.0"), json(REGIONS), json(SHA), recorded(), Map.of("g", R), g, Set.of(), Map.of(),
                packs(g), Set.of()));
        refused(o, "family 1.3.0 is new to the tables");
        refused(FreezePlan.plan(new FreezePlan.Input(List.of("1.1.8", "1.2.0"), Set.of("1.1.8", "1.2.0"),
                json(REGIONS), json(SHA), recorded(), Map.of("g", R), asFrozen(), Set.of(), Map.of(),
                packs(asFrozen()), Set.of("1.3.0"))), "-PnewFamily names 1.3.0");
    }

    @Test
    void aChangeNotAcceptedIsRefused() {
        List<FreezePlan.Generated> g = replace(replace(asFrozen(), FORGE, GunSpec.Cover.SHELL, files("s2x")), NEO,
                GunSpec.Cover.SHELL, files("s2x"));
        refused(plan(g, Map.of("g", R2), Set.of()), "regionParity");
    }

    @Test
    void anAcceptedChangeUnderTheRecordedRulesIsTheGeneratorsAndRefused() {
        List<FreezePlan.Generated> g = replace(replace(asFrozen(), FORGE, GunSpec.Cover.SHELL, files("s2x")), NEO,
                GunSpec.Cover.SHELL, files("s2x"));
        refused(plan(g, Map.of("g", R), Set.of("g")), "raise RegionGenerator.VERSION");
        refused(plan(g, Map.of("g", R), Set.of("*")), "raise RegionGenerator.VERSION");
    }

    @Test
    void aDirectoryThatWouldSplitIsRefused() {
        // g_full serves both families; under new rules they would differ
        List<FreezePlan.Generated> g = replace(asFrozen(), F118, GunSpec.Cover.FULL, full("f1"));
        refused(plan(g, Map.of("g", R2), Set.of("g")), "a split");
    }

    @Test
    void twoDirectoriesThatWouldMergeAreRefused() {
        List<FreezePlan.Generated> g = replace(asFrozen(), F118, GunSpec.Cover.SHELL, files("s2"));
        refused(plan(g, Map.of("g", R2), Set.of("g")), "a merge");
    }

    @Test
    void releasesOfOneFamilyThatDifferAreRefused() {
        List<FreezePlan.Generated> g = replace(asFrozen(), NEO, GunSpec.Cover.FULL, full("fx"));
        refused(plan(g, Map.of("g", R2), Set.of("g")), "the releases of family 1.2.0 give different regions");
    }

    @Test
    void anAcceptedWholeGunListsTheHandPaintedFinishesOnIt() {
        List<FreezePlan.Generated> g = asFrozen();
        for (String label : List.of(F118, FORGE, NEO)) {
            g = replace(g, label, GunSpec.Cover.FULL, full("f2"));
        }
        FreezePlan.Outcome o = plan(List.of("1.1.8", "1.2.0"), g, Map.of("g", R2), Set.of("g"),
                Map.of("g_full", List.of("amethyst")));
        assertFalse(o.refused(), o.refusals().toString());
        assertTrue(o.notes().stream().anyMatch(n -> n.startsWith("g_full: hand-painted") && n.contains("amethyst")),
                o.notes().toString());
    }

    @Test
    void aDirectoryLaidOutOtherwiseAcrossReleasesIsRefused() {
        List<FreezePlan.Generated> g = new ArrayList<>(asFrozen());
        FreezePlan.Generated neo = g.stream().filter(x -> x.label().equals(NEO) && x.cover() == GunSpec.Cover.FULL)
                .findFirst().orElseThrow();
        g.set(g.indexOf(neo), new FreezePlan.Generated(NEO, "1.2.0", "g", GunSpec.Cover.FULL, full("f"),
                new int[]{128, 64}, null, "near g", null));
        refused(plan(g, Map.of("g", R), Set.of()), "texture size");
    }

    @Test
    void aGunTakenFromGunsJsonOrAnUnknownAcceptIsRefused() {
        refused(plan(asFrozen(), Map.of("g", R, "h", R), Set.of()), "h: no supported release has it");
        refused(plan(asFrozen(), Map.of("g", R), Set.of("nope")), "-Paccept names nope");
        refused(plan(List.of(), Map.of(), Set.of()), "guns.json does not");
    }
}
