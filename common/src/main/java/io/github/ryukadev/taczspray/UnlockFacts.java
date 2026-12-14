package io.github.ryukadev.taczspray;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the server knows that a player's choices are checked against, and that clients pick from: the guns of the
 * server's gun packs and their types, and which looks the finish table has on which guns. A look the table has on one
 * gun only (a finish painted for that gun) is bound to it, worked out on the whole table as a can of one finish does.
 * Built when the finish table is (start, {@code /reload}).
 *
 * @param typeOf    each of the server's guns, to its type (null-free: a gun whose type is not a type id has none here)
 * @param types     the gun types there are
 * @param gunsOfLook every look of the table, to the guns it is on
 * @param bound     a look bound to one gun, to that gun
 */
public record UnlockFacts(Map<String, String> typeOf, Set<String> guns, Set<String> types,
                          Map<String, Set<String>> gunsOfLook, Map<String, String> bound) {
    public static final UnlockFacts NONE = new UnlockFacts(Map.of(), Set.of(), Set.of(), Map.of(), Map.of());
    private static final double[] ANY_GRADE = {1, 1, 1, 1, 1};

    public UnlockFacts {
        typeOf = Collections.unmodifiableMap(new LinkedHashMap<>(typeOf));
        guns = Collections.unmodifiableSet(new LinkedHashSet<>(guns));
        types = Collections.unmodifiableSet(new LinkedHashSet<>(types));
        gunsOfLook = Collections.unmodifiableMap(new LinkedHashMap<>(gunsOfLook));
        bound = Collections.unmodifiableMap(new LinkedHashMap<>(bound));
    }

    /**
     * @param serverGuns each gun of the server's gun packs to its type as TaCZ has it (any text; one that is not a type
     *                   id is left out, and so is a gun whose id is not one a record can hold)
     */
    public static UnlockFacts of(FinishTable table, Map<String, String> serverGuns) {
        Map<String, String> typeOf = new TreeMap<>();
        Set<String> guns = new TreeSet<>();
        Set<String> types = new TreeSet<>();
        serverGuns.forEach((gun, type) -> {
            if (gun == null || !UnlockRecord.GUN.matcher(gun).matches()) {
                return;
            }
            guns.add(gun);
            String t = type(type);
            if (t != null) {
                typeOf.put(gun, t);
                types.add(t);
            }
        });
        Map<String, Set<String>> gunsOfLook = new TreeMap<>();
        for (FinishTable.Entry e : table.entries()) {
            // only what a record can hold, and a client read: one odd id in a data pack's table leaves out that entry
            if (UnlockRecord.GUN.matcher(e.gun()).matches() && UnlockRecord.LOOK.matcher(e.look()).matches()) {
                gunsOfLook.computeIfAbsent(e.look(), x -> new TreeSet<>()).add(e.gun());
            }
        }
        gunsOfLook.replaceAll((look, on) -> Collections.unmodifiableSet(on));
        Map<String, String> bound = new TreeMap<>();
        UnlockPool.of("look", table, new FinishTable.Pool(null, ANY_GRADE), p -> { }).boundGuns().forEach((l, g) -> {
            if (gunsOfLook.containsKey(l) && UnlockRecord.GUN.matcher(g).matches()) {
                bound.put(l, g);
            }
        });
        return new UnlockFacts(typeOf, guns, types, gunsOfLook, bound);
    }

    /**
     * A gun's type as TaCZ has it, as a type layer can use it: null when it is not a type id. A client choosing by type
     * takes its guns' types through this, as the server checked them.
     */
    @javax.annotation.Nullable
    public static String type(@javax.annotation.Nullable String tacz) {
        return tacz != null && UnlockRecord.TYPE.matcher(tacz).matches() ? tacz : null;
    }

    public boolean inTable(String look) {
        return gunsOfLook.containsKey(look);
    }

    /** Whether the table has {@code look} on {@code gun}. */
    public boolean on(String look, String gun) {
        Set<String> on = gunsOfLook.get(look);
        return on != null && on.contains(gun);
    }
}
