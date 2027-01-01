package io.github.ryukadev.taczspray;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Look tables for tests: every finish the usual one, grade 1, new. */
final class TestTables {
    private TestTables() {
    }

    /** @param bound a look bound to one gun, to that gun; @param typeOf of these, the table's guns' types */
    static LookTable of(Map<String, Set<String>> gunsOfLook, Map<String, String> bound, Map<String, String> typeOf) {
        Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
        gunsOfLook.forEach((look, guns) -> looks.put(look,
                new LookTable.Entry(guns, bound.containsKey(look), 1, 0, Map.of())));
        Map<String, String> types = new LinkedHashMap<>();
        typeOf.forEach((gun, type) -> {
            if (gunsOfLook.values().stream().anyMatch(g -> g.contains(gun))) {
                types.put(gun, type);
            }
        });
        return new LookTable(types, looks);
    }
}
