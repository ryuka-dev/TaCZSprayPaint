package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The names this world has seen its players under, so commands and deposits can find a player who is not on without
 * asking Mojang or making up a UUID: each player's last name and when they last joined. A name two players had goes to
 * the one who joined last; when that cannot be told, to nobody. Names are matched as written (an offline-mode server
 * makes "steve" and "Steve" two players). Kept in {@code <world>/taczspray/players/names.tsv}, one player a line:
 * UUID, name, last joined (milliseconds); lines that do not read are left out. Owned by the server thread.
 */
public final class NameIndex {
    /** @param joined when they last joined, in milliseconds since 1970 (0 when not known) */
    public record Entry(UUID id, String name, long joined) {
    }

    private final Map<UUID, Entry> byId = new LinkedHashMap<>();
    private final Map<String, List<Entry>> byName = new java.util.HashMap<>();
    private final Map<String, List<Entry>> byLowerName = new java.util.HashMap<>();

    public static NameIndex parse(String text) {
        NameIndex index = new NameIndex();
        for (String line : text.split("\n")) {
            String[] f = line.strip().split("\t", -1);
            if (f.length != 3) {
                continue;
            }
            try {
                UUID id = UUID.fromString(f[0]);
                String name = f[1];
                long joined = Long.parseLong(f[2]);
                if (UnlockRecord.NAME.matcher(name).matches() && !name.isEmpty() && joined >= 0
                        && id.toString().equals(f[0].toLowerCase(Locale.ROOT))) {
                    index.put(id, name, joined);
                }
            } catch (IllegalArgumentException e) {
                // left out
            }
        }
        return index;
    }

    public String format() {
        StringBuilder out = new StringBuilder();
        byId.values().forEach(e -> out.append(e.id()).append('\t').append(e.name()).append('\t').append(e.joined())
                .append('\n'));
        return out.toString();
    }

    /** {@code id} is called {@code name} as of {@code joined}; an empty name is not kept. */
    public void put(UUID id, String name, long joined) {
        if (name.isEmpty() || !UnlockRecord.NAME.matcher(name).matches()) {
            return;
        }
        Entry before = byId.get(id);
        if (before == null || joined >= before.joined()) {
            if (before != null) {
                unlist(byName, before.name(), before);
                unlist(byLowerName, before.name().toLowerCase(Locale.ROOT), before);
            }
            Entry now = new Entry(id, name, joined);
            byId.put(id, now);
            byName.computeIfAbsent(name, n -> new ArrayList<>()).add(now);
            byLowerName.computeIfAbsent(name.toLowerCase(Locale.ROOT), n -> new ArrayList<>()).add(now);
        }
    }

    private static void unlist(Map<String, List<Entry>> map, String key, Entry e) {
        List<Entry> list = map.get(key);
        if (list != null) {
            list.remove(e);
            if (list.isEmpty()) {
                map.remove(key);
            }
        }
    }

    public boolean knows(UUID id) {
        return byId.containsKey(id);
    }

    @Nullable
    public Entry get(UUID id) {
        return byId.get(id);
    }

    public int size() {
        return byId.size();
    }

    /** Who {@code name} (as written) is, or null when nobody had it, or nobody can be told. */
    @Nullable
    public UUID find(String name) {
        return pick(byName.getOrDefault(name, List.of()));
    }

    /** Whether more than one player had {@code name} and the last one cannot be told. */
    public boolean ambiguous(String name) {
        List<Entry> had = byName.getOrDefault(name, List.of());
        return had.size() > 1 && pick(had) == null;
    }

    /** Who {@code name} is in any case, when only one player had it in any case; null otherwise. */
    @Nullable
    public UUID findIgnoringCase(String name) {
        List<Entry> had = byLowerName.getOrDefault(name.toLowerCase(Locale.ROOT), List.of()).stream()
                .filter(e -> e.name().equalsIgnoreCase(name)).toList();
        return had.size() == 1 ? had.get(0).id() : null;
    }

    /** How many players had {@code name} in any case. */
    public int countIgnoringCase(String name) {
        return (int) byLowerName.getOrDefault(name.toLowerCase(Locale.ROOT), List.of()).stream()
                .filter(e -> e.name().equalsIgnoreCase(name)).count();
    }

    /** Whether {@code name} is {@code id}'s now (and so their line in a scoreboard is theirs to write or remove). */
    public boolean owns(String name, UUID id) {
        return id.equals(find(name));
    }

    public Collection<Entry> entries() {
        return List.copyOf(byId.values());
    }

    @Nullable
    private static UUID pick(List<Entry> had) {
        if (had.isEmpty()) {
            return null;
        }
        List<Entry> sorted = new ArrayList<>(had);
        sorted.sort(Comparator.comparingLong(Entry::joined).reversed());
        if (sorted.size() > 1 && sorted.get(0).joined() == sorted.get(1).joined()) {
            return null;
        }
        return sorted.get(0).id();
    }
}
