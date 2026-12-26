package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookTable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The server's guns by type and name: sorted once for as long as the table and the names stay. */
final class GunIndex {
    private final Facts facts;
    /** The types in the order the game has them, then any other, each to its guns by name; "" for those without one. */
    private final Map<String, List<String>> byType = new LinkedHashMap<>();
    private final Map<String, String> searched = new HashMap<>();

    private GunIndex(Facts facts) {
        this.facts = facts;
        LookTable table = facts.table();
        Set<String> guns = new TreeSet<>(table.typeOf().keySet());
        guns.addAll(table.packGuns());
        table.looks().values().forEach(e -> guns.addAll(e.guns()));
        facts.types().forEach(t -> byType.put(t, new ArrayList<>()));
        new TreeSet<>(table.typeOf().values()).forEach(t -> byType.putIfAbsent(t, new ArrayList<>()));
        byType.put("", new ArrayList<>());
        Map<String, String> names = new HashMap<>();
        for (String gun : guns) {
            String type = table.typeOf(gun);
            byType.get(type == null ? "" : type).add(gun);
            names.put(gun, Words.plain(facts.words().gun(gun), gun));
        }
        byType.values().forEach(of -> of.sort(Comparator.comparing((String g) -> names.get(g))
                .thenComparing(Comparator.naturalOrder())));
        byType.values().removeIf(List::isEmpty);
    }

    static GunIndex of(@Nullable GunIndex before, Facts now) {
        return before != null && before.facts.table() == now.table() && before.facts.sameNames(now)
                && before.facts.types().equals(now.types()) ? before : new GunIndex(now);
    }

    /** Whether the gun's name, its type's or its id has what is searched for in it. */
    boolean found(String gun, String search) {
        if (search.isBlank()) {
            return true;
        }
        String in = searched.computeIfAbsent(gun, g -> {
            String type = facts.table().typeOf(g);
            return lower(facts.words().gun(g) + "\n" + (type == null ? "" : facts.words().type(type)) + "\n" + g);
        });
        for (String word : lower(search).strip().split("\\s+")) {
            if (!in.contains(word)) {
                return false;
            }
        }
        return true;
    }

    private static String lower(String s) {
        return Words.plain(s.replace('\n', ' ')).toLowerCase(Locale.ROOT);
    }

    Map<String, List<String>> byType() {
        return byType;
    }
}
