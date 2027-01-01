package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One player's unlock-mode record: what they unlocked, their balances, their pity counts, the deposit batches already
 * entered, the price list they last saw, their favourites and what they chose for their guns. Immutable: every change
 * gives a new record, so a change that fails part way (a ten-draw refused, a payment short) leaves the old one as it
 * was. The server's store is the one owner; clients only ever see a projection.
 *
 * <p>Ids are checked here, so a record can never hold one that would not encode: a look as the finish table has it
 * ({@code gold}, {@code custom_x}), a gun or a gun type as TaCZ has it ({@code tacz:ak47}, {@code rifle}), a pool
 * ({@code plain} or a series id), a currency key ({@code credits}, {@code pigment}), a deposit source (a scoreboard
 * objective's name).
 *
 * @param player    whose record (the file is named by it too)
 * @param name      the player's name when last seen, for deposits by name while they are offline; "" if never seen
 * @param unlocked  looks unlocked, in the order they were
 * @param balances  currency key to amount, never negative; a currency at 0 is left out
 * @param pity      pool to draws since its pity grade last came out; a pool at 0 is left out
 * @param batches   deposit source to the last batch entered from it
 * @param prices    the fingerprint of the price list the player last saw in unlock mode ("" if none)
 * @param seen      the world's mode when the player last joined: {@link #SEEN_SPRAY}, {@link #SEEN_UNLOCK}, or "" if
 *                  not known
 * @param favorites looks the player marked, at most {@link #MAX_FAVORITES}
 * @param guns      what the player chose for a gun (by its id)
 * @param types     what the player chose for a kind of gun (TaCZ's type)
 * @param fallback  what the player chose for every other gun, or null for nothing (the gun as TaCZ draws it); like
 *                  {@code types}, never {@link Plain}
 * @param round     bumped to pick the random choices again
 */
public record UnlockRecord(UUID player, String name, Set<String> unlocked, Map<String, Long> balances,
                           Map<String, Integer> pity, Map<String, Long> batches, String prices, String seen,
                           List<String> favorites,
                           Map<String, Choice> guns, Map<String, Choice> types, @Nullable Choice fallback, int round) {
    // a player's whole view must go to every client in one custom payload (1 MiB): 2048 looks and 1024 guns at their
    // longest ids still do (UnlockWireTest)
    public static final int MAX_UNLOCKED = 2048;
    public static final int MAX_FAVORITES = 32;
    public static final int MAX_GUNS = 1024;
    public static final int MAX_TYPES = 64;
    public static final int MAX_KEYS = 256;
    /** No balance goes over this: far more than any server hands out, far below what a long holds. */
    public static final long MOST = 1_000_000_000_000_000L;

    public static final Pattern LOOK = Pattern.compile("[a-z0-9_]{1,96}");
    public static final Pattern GUN = Pattern.compile("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}");
    public static final Pattern TYPE = Pattern.compile("[a-z0-9_.-]{1,64}");
    public static final Pattern KEY = Pattern.compile("[a-z0-9_.]{1,72}");
    /** A scoreboard objective's name, as Minecraft allows it (no spaces). */
    public static final Pattern SOURCE = Pattern.compile("[!-~]{1,64}");
    /** A player's name as last seen: printable ASCII (Bedrock players through Floodgate start with a prefix). */
    public static final Pattern NAME = Pattern.compile("[!-~]{0,32}");
    public static final Pattern FINGERPRINT = Pattern.compile("[0-9a-f]{0,64}");
    public static final String SEEN_SPRAY = "spray";
    public static final String SEEN_UNLOCK = "unlock";

    /** What a choice is. Whatever handles a choice switches over these, so that a new one cannot be passed over. */
    public enum Kind { LOOK, FAVORITES, UNLOCKED, PLAIN }

    /** What a player chose for a gun, a kind of gun, or every gun. */
    public sealed interface Choice permits Look, Random, Plain {
        Kind kind();
    }

    /** One look. */
    public record Look(String look) implements Choice {
        public Look {
            check(LOOK, look, "look");
        }

        @Override
        public Kind kind() {
            return Kind.LOOK;
        }
    }

    /**
     * The gun as TaCZ draws it, whatever the layers after say: only ever chosen for one gun (for a type or every gun,
     * choosing nothing says it already).
     */
    public enum Plain implements Choice {
        PLAIN;

        @Override
        public Kind kind() {
            return Kind.PLAIN;
        }
    }

    /** One picked at random (again each round) from the favourites, or from everything unlocked. */
    public enum Random implements Choice {
        FAVORITES("favorites"), UNLOCKED("unlocked");

        private final String key;

        Random(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        @Override
        public Kind kind() {
            return switch (this) {
                case FAVORITES -> Kind.FAVORITES;
                case UNLOCKED -> Kind.UNLOCKED;
            };
        }

        @Nullable
        public static Random of(String key) {
            for (Random r : values()) {
                if (r.key.equals(key)) {
                    return r;
                }
            }
            return null;
        }
    }

    public UnlockRecord {
        Objects.requireNonNull(player, "player");
        check(NAME, name, "name");
        check(FINGERPRINT, prices, "price fingerprint");
        if (!seen.isEmpty() && !seen.equals(SEEN_SPRAY) && !seen.equals(SEEN_UNLOCK)) {
            throw new IllegalArgumentException("seen mode " + quote(seen) + " is not allowed");
        }
        unlocked = Collections.unmodifiableSet(new LinkedHashSet<>(unlocked));
        unlocked.forEach(l -> check(LOOK, l, "look"));
        limit(unlocked.size(), MAX_UNLOCKED, "unlocked looks");
        balances = amounts(balances, KEY, "currency", Long::longValue, MOST, true);
        pity = amounts(pity, KEY, "pool", Integer::longValue, Integer.MAX_VALUE, true);
        // a batch numbered 0 is still a batch entered: kept
        batches = amounts(batches, SOURCE, "deposit source", Long::longValue, Long.MAX_VALUE, false);
        favorites = List.copyOf(new LinkedHashSet<>(favorites));
        favorites.forEach(l -> check(LOOK, l, "favourite"));
        limit(favorites.size(), MAX_FAVORITES, "favourites");
        guns = choices(guns, GUN, "gun", MAX_GUNS);
        types = choices(types, TYPE, "gun type", MAX_TYPES);
        // a favourite or a chosen look is always one the player has
        for (String f : favorites) {
            if (!unlocked.contains(f)) {
                throw new IllegalArgumentException("favourite " + f + " is not unlocked");
            }
        }
        for (Choice c : chosen(guns, types, fallback)) {
            if (c instanceof Look l && !unlocked.contains(l.look())) {
                throw new IllegalArgumentException("chosen look " + l.look() + " is not unlocked");
            }
        }
        if (types.containsValue(Plain.PLAIN) || fallback == Plain.PLAIN) {
            throw new IllegalArgumentException("only a gun can be chosen to be drawn as it is");
        }
        if (round < 0) {
            throw new IllegalArgumentException("round " + round + " is below 0");
        }
    }

    private static List<Choice> chosen(Map<String, Choice> guns, Map<String, Choice> types, @Nullable Choice fallback) {
        List<Choice> all = new ArrayList<>(guns.values());
        all.addAll(types.values());
        if (fallback != null) {
            all.add(fallback);
        }
        return all;
    }

    /** A player's record before anything happened to it. */
    public static UnlockRecord empty(UUID player) {
        return new UnlockRecord(player, "", Set.of(), Map.of(), Map.of(), Map.of(), "", "", List.of(), Map.of(),
                Map.of(), null, 0);
    }

    // --- reading

    public long balance(String currency) {
        return balances.getOrDefault(currency, 0L);
    }

    public int pity(String pool) {
        return pity.getOrDefault(pool, 0);
    }

    public boolean has(String look) {
        return unlocked.contains(look);
    }

    // --- changes; each checks what it is given, and gives a new record

    /** With the player's name as now seen ({@link #cleanName}: one that cannot be kept is kept as nothing). */
    public UnlockRecord withName(String name) {
        return new UnlockRecord(player, cleanName(name), unlocked, balances, pity, batches, prices, seen, favorites,
                guns, types, fallback, round);
    }

    /** With {@code look} unlocked (the same record if it already was). */
    public UnlockRecord unlock(String look) {
        if (unlocked.contains(look)) {
            return this;
        }
        Set<String> u = new LinkedHashSet<>(unlocked);
        u.add(look);
        return new UnlockRecord(player, name, u, balances, pity, batches, prices, seen, favorites, guns, types,
                fallback, round);
    }

    /** Without {@code look}, and without it as a favourite or a choice. */
    public UnlockRecord lock(String look) {
        Set<String> u = new LinkedHashSet<>(unlocked);
        u.remove(look);
        List<String> f = new ArrayList<>(favorites);
        f.remove(look);
        Choice gone = new Look(look);
        Map<String, Choice> g = new LinkedHashMap<>(guns);
        g.values().removeIf(gone::equals);
        Map<String, Choice> t = new LinkedHashMap<>(types);
        t.values().removeIf(gone::equals);
        return new UnlockRecord(player, name, u, balances, pity, batches, prices, seen, f, g, t,
                gone.equals(fallback) ? null : fallback, round);
    }

    /** With {@code currency} set to {@code amount} (0 to {@link #MOST}). */
    public UnlockRecord withBalance(String currency, long amount) {
        Map<String, Long> b = new LinkedHashMap<>(balances);
        b.put(currency, amount);
        return new UnlockRecord(player, name, unlocked, b, pity, batches, prices, seen, favorites, guns, types,
                fallback, round);
    }

    public UnlockRecord withPity(String pool, int draws) {
        Map<String, Integer> p = new LinkedHashMap<>(pity);
        p.put(pool, draws);
        return new UnlockRecord(player, name, unlocked, balances, p, batches, prices, seen, favorites, guns, types,
                fallback, round);
    }

    public UnlockRecord withBatch(String source, long batch) {
        Map<String, Long> b = new LinkedHashMap<>(batches);
        b.put(source, batch);
        return new UnlockRecord(player, name, unlocked, balances, pity, b, prices, seen, favorites, guns, types,
                fallback, round);
    }

    public UnlockRecord withPrices(String fingerprint) {
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, fingerprint, seen, favorites, guns,
                types, fallback, round);
    }

    /** With the world's mode as the player saw it when joining ({@link #SEEN_SPRAY} or {@link #SEEN_UNLOCK}). */
    public UnlockRecord withSeen(String mode) {
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, prices, mode, favorites, guns, types,
                fallback, round);
    }

    public UnlockRecord withFavorites(List<String> favorites) {
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, prices, seen, favorites, guns, types,
                fallback, round);
    }

    /** With {@code choice} for {@code gun}; null takes the choice away. */
    public UnlockRecord withGun(String gun, @Nullable Choice choice) {
        Map<String, Choice> g = new LinkedHashMap<>(guns);
        put(g, gun, choice);
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, prices, seen, favorites, g, types,
                fallback, round);
    }

    public UnlockRecord withType(String type, @Nullable Choice choice) {
        Map<String, Choice> t = new LinkedHashMap<>(types);
        put(t, type, choice);
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, prices, seen, favorites, guns, t,
                fallback, round);
    }

    public UnlockRecord withFallback(@Nullable Choice choice) {
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, prices, seen, favorites, guns, types,
                choice, round);
    }

    /** The next round of random choices (wrapping to 0 at the top, which no player reaches). */
    public UnlockRecord nextRound() {
        return new UnlockRecord(player, name, unlocked, balances, pity, batches, prices, seen, favorites, guns, types,
                fallback, round == Integer.MAX_VALUE ? 0 : round + 1);
    }

    // --- checks

    private static void put(Map<String, Choice> map, String key, @Nullable Choice choice) {
        if (choice == null) {
            map.remove(key);
        } else {
            map.put(key, choice);
        }
    }

    static void check(Pattern pattern, String value, String what) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException(what + " " + quote(value) + " is not allowed");
        }
    }

    /** Text from a file or a player, for a message: cut short, and anything unprintable shown as a code. */
    static String quote(@Nullable String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder b = new StringBuilder("\"");
        int most = 48;
        for (int i = 0; i < value.length(); i++) {
            if (i == most) {
                b.append("...(").append(value.length()).append(" characters)");
                break;
            }
            char c = value.charAt(i);
            if (c >= ' ' && c <= '~' && c != '\\' && c != '"') {
                b.append(c);
            } else {
                b.append(String.format("\\u%04x", (int) c));
            }
        }
        return b.append('"').toString();
    }

    /** The name kept for a player: {@code name} when it can be, else nothing (the record does not need it). */
    public static String cleanName(@Nullable String name) {
        return name != null && NAME.matcher(name).matches() ? name : "";
    }

    private static void limit(int size, int most, String what) {
        if (size > most) {
            throw new IllegalArgumentException(size + " " + what + ", more than " + most);
        }
    }

    /** The map, each key and amount checked; without the zero entries if {@code dropZero}. */
    private static <N extends Number> Map<String, N> amounts(Map<String, N> in, Pattern key, String what,
                                                            java.util.function.ToLongFunction<N> value, long most,
                                                            boolean dropZero) {
        Map<String, N> out = new LinkedHashMap<>();
        in.forEach((k, v) -> {
            check(key, k, what);
            long n = value.applyAsLong(Objects.requireNonNull(v, what + " " + k));
            if (n < 0 || n > most) {
                throw new IllegalArgumentException(what + " " + k + " = " + n + ", outside 0 to " + most);
            }
            if (n != 0 || !dropZero) {
                out.put(k, v);
            }
        });
        limit(out.size(), MAX_KEYS, what + "s");
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Choice> choices(Map<String, Choice> in, Pattern key, String what, int most) {
        Map<String, Choice> out = new LinkedHashMap<>();
        in.forEach((k, v) -> {
            check(key, k, what);
            out.put(k, Objects.requireNonNull(v, what + " " + k));
        });
        limit(out.size(), most, what + "s");
        return Collections.unmodifiableMap(out);
    }
}
