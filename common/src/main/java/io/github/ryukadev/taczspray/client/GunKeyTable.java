package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.LookPicks;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.PackPatterns;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.client.region.RegionNames;
import io.github.ryukadev.taczspray.region.GunSpec;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * What this client calls the finishes of guns the server's table has no rows for ({@link LookTable#packGuns}). Such a
 * gun can have any id its pack gives it, and two servers may mean different guns by one id, so its finishes are not
 * named after it: the pair of the gun's id and the display file it is drawn from is given a number the first time a
 * finish of it is asked for, and the finish is called {@code _pack<number>_<look>}. What a name stands for is looked
 * up here, never read out of the name.
 *
 * <p>The numbers are this client's own and mean nothing to anyone else: they are never written on an item nor sent. A
 * number is not given twice while the game runs, so what was made for a gun of one server is never taken for a gun of
 * another. {@link #clear} forgets the guns when the server is left. The client's game thread only.
 */
public final class GunKeyTable {
    /** At most this many guns (each with its display) and finishes are named on one server; the rest are drawn plain. */
    public static final int MOST_GUNS = 4096;
    public static final int MOST_FINISHES = 1 << 16;
    /**
     * The highest number given in a game: a name then still fits a finish's ({@link LookTable#PACK_LOOK}), and is one
     * {@link LookPicks#isOwn} knows.
     */
    private static final int LAST = 999_999;
    /** A look's name ({@code Finish}), as long as one on these guns may be. */
    private static final Pattern LOOK = Pattern.compile("[a-z0-9_]{1," + LookTable.PACK_LOOK + "}");

    /**
     * A gun as this client draws it.
     *
     * @param gun     its id, {@code <namespace>:<path>}
     * @param display its display file's, likewise
     */
    public record Gun(String gun, String display) {
    }

    /** What a finish's name stands for. */
    public record Named(Gun gun, String look) {
        /**
         * What the pattern is laid out by, the same on every client (the finish's name is this client's own): two
         * players looking at one gun see one pattern.
         */
        public String seed() {
            return gun.gun() + " " + look;
        }

        /** The region of the gun a finish of this look paints: the whole gun's, or its shell's. */
        public String region(boolean full) {
            return RegionNames.other(gun.gun(), gun.display(), full ? GunSpec.Cover.FULL : GunSpec.Cover.SHELL);
        }

        /**
         * That region, told from the look alone, before anything of the finish is read; null when the look is not known
         * to go on any gun.
         *
         * @param owners the server owner's looks by name; null for one not known
         */
        @Nullable
        public String region(Function<String, CustomLook> owners) {
            if (CustomLook.isCustom(look)) {
                CustomLook own = owners.apply(look);
                return own == null ? null : region(own.full());
            }
            PackPatterns.Pattern pattern = PackPatterns.of(look);
            return pattern == null ? null : region(pattern.full());
        }
    }

    private static final class Numbered {
        final Gun gun;
        final int number;
        final Map<String, String> ids = new HashMap<>();

        Numbered(Gun gun, int number) {
            this.gun = gun;
            this.number = number;
        }
    }

    /** By gun id, then by display: nothing is made to look one up, as is done for every gun drawn. */
    private final Map<String, Map<String, Numbered>> guns = new HashMap<>();
    private final Map<String, Named> named = new HashMap<>();
    private int size;
    private int last;

    public GunKeyTable() {
        this(0);
    }

    /** For tests: the numbers go on from {@code last}. */
    GunKeyTable(int last) {
        this.last = last;
    }

    /**
     * What the finish of {@code look} on the gun is called, the same each time until {@link #clear}. Null when the
     * names are not names of a gun, a display and a look, or there are more than this table takes.
     */
    @Nullable
    public String id(String gun, String display, String look) {
        Map<String, Numbered> of = guns.get(gun);
        Numbered n = of == null ? null : of.get(display);
        if (n == null) {
            if (size >= MOST_GUNS || last >= LAST || !UnlockRecord.GUN.matcher(gun).matches()
                    || !UnlockRecord.GUN.matcher(display).matches()) {
                return null;
            }
            n = new Numbered(new Gun(gun, display), ++last);
            guns.computeIfAbsent(gun, g -> new HashMap<>()).put(display, n);
            size++;
        }
        String id = n.ids.get(look);
        if (id == null) {
            if (named.size() >= MOST_FINISHES || !LOOK.matcher(look).matches()) {
                return null;
            }
            id = LookPicks.OWN + n.number + "_" + look;
            n.ids.put(look, id);
            named.put(id, new Named(n.gun, look));
        }
        return id;
    }

    /** What a finish's name given by {@link #id} stands for; null for any other name. */
    @Nullable
    public Named named(String finish) {
        return named.get(finish);
    }

    /** The server was left: no gun of it is known by its number any more. */
    public void clear() {
        guns.clear();
        named.clear();
        size = 0;
    }

    /** How many guns have a number now. For tests and diagnostics. */
    public int size() {
        return size;
    }
}
