package io.github.ryukadev.taczspray;

import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the server knows that a player's choices are checked against, and that clients pick from: the guns of the
 * server's gun packs and their types, and the table of which looks go on which guns ({@link LookTable}, sent to
 * clients as it is). A look the table has on one gun only (a finish painted for that gun) is bound to it, worked out
 * on the whole table as a can of one finish does. Built when the finish table is (start, {@code /reload}).
 *
 * @param typeOf each of the server's guns, to its type (null-free: a gun whose type is not a type id has none here)
 * @param types  the gun types there are
 * @param table  which looks go on which guns, as clients have it
 */
public record UnlockFacts(Map<String, String> typeOf, Set<String> guns, Set<String> types, LookTable table) {
    public static final UnlockFacts NONE = new UnlockFacts(Map.of(), Set.of(), Set.of(), LookTable.NONE);

    /** The guns the mod has rules of its own for, by their ids. */
    private static final class Shipped {
        static final Set<String> GUNS = GunSpec.shipped().guns().stream()
                .map(g -> GunInputs.NAMESPACE + ":" + g).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public UnlockFacts {
        typeOf = Collections.unmodifiableMap(new LinkedHashMap<>(typeOf));
        guns = Collections.unmodifiableSet(new LinkedHashSet<>(guns));
        types = Collections.unmodifiableSet(new LinkedHashSet<>(types));
        java.util.Objects.requireNonNull(table, "table");
    }

    /**
     * @param serverGuns each gun of the server's gun packs to its type as TaCZ has it (any text; one that is not a type
     *                   id is left out, and so is a gun whose id is not one a record can hold)
     */
    public static UnlockFacts of(FinishTable table, Map<String, String> serverGuns) {
        return of(table, serverGuns, Set.of());
    }

    /**
     * @param packLooks the looks that may go on the server's guns the mod does not know and the table has no rows for
     *                  ({@link PackPatterns#looks})
     */
    public static UnlockFacts of(FinishTable table, Map<String, String> serverGuns, Set<String> packLooks) {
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
        // a gun the mod comes with finishes for that the server's table has none on: its owner took them off it
        Set<String> others = new TreeSet<>(guns);
        others.removeIf(UnlockFacts::known);
        // only what a record can hold, and a client read: one odd id in a data pack's table leaves out that entry
        return new UnlockFacts(typeOf, guns, types, LookTable.of(table, typeOf, others, packLooks));
    }

    /** How many of the server's guns can show no look at all: past what the table takes, or with none to go on them. */
    public int gunsWithoutLooks() {
        return (int) guns.stream().filter(g -> table.looksOn(g).isEmpty()).count();
    }

    /** Whether the mod comes with rules of its own for how a gun is painted: it is never treated as another pack's. */
    public static boolean known(String gun) {
        return Shipped.GUNS.contains(gun);
    }

    /**
     * A gun's type as TaCZ has it, as a type layer can use it: null when it is not a type id. A client choosing by type
     * takes its guns' types through this, as the server checked them.
     */
    @javax.annotation.Nullable
    public static String type(@javax.annotation.Nullable String tacz) {
        return tacz != null && UnlockRecord.TYPE.matcher(tacz).matches() ? tacz : null;
    }

    /** Every look of the table, to the guns it has rows for. */
    public Map<String, Set<String>> gunsOfLook() {
        return table.gunsOfLook();
    }

    /** A look bound to one gun, to that gun. */
    public Map<String, String> bound() {
        return table.bound();
    }

    public boolean inTable(String look) {
        return table.inTable(look);
    }

    /** Whether the table has {@code look} on {@code gun}. */
    public boolean on(String look, String gun) {
        return table.on(look, gun);
    }
}
