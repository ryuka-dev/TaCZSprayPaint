package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The bytes of the unlock-mode messages: players' views (to every client), a player's own balances (to that player),
 * requests from a client and the server's replies, what a can gave, and which looks each gun can show (with the
 * catalog; the rules that go with it are {@link RulesWire}'s). The loaders carry these bytes as they are and decode
 * them on the main thread, so a bad message is refused alone rather than dropping the connection.
 *
 * <p>Decoding is for outside input: every count is checked against its limit before anything is allocated for it,
 * every text against the pattern the record allows, and anything left over is wrong. It gives a value or throws
 * {@link Bad}, never anything else.
 */
public final class UnlockWire {
    /** Well under the 1 MiB a server-to-client custom payload holds. */
    public static final int BUDGET = 900 * 1024;
    /** What a request may be: far more than any needs (a full list of favourites is about 3 KiB). */
    public static final int MOST_REQUEST = 4096;
    public static final int MOST_ENTRIES = 65_536;
    public static final int MOST_PULLS = 10;
    public static final int MOST_ARGS = 4;
    public static final int MOST_TABLE_GUNS = 16_384;
    public static final int MOST_TABLE_LOOKS = 65_536;
    /**
     * At most this many looks on guns (every look's guns, summed) in a table a client takes in: what a client holds of a
     * table grows with them, where the bytes do not (a look on every gun is a byte). A table of 2000 guns and 300 looks
     * has at most 600 000 (the largest a client takes in holds about 50 MB for a moment); a server whose table has more
     * sends none ({@code UnlockSync}).
     */
    public static final int MOST_TABLE_PAIRS = 1 << 20;
    private static final int VERSION = 1;
    /**
     * The table's version: also that of how clients pick from it ({@link LookPick}), the hash and which looks are
     * candidates in each layer alike. Once a release has it, a change to either is a new version.
     */
    static final int TABLE_VERSION = 3;
    /** A finish id as the table may send it: anything else is refused before it is matched as a finish name. */
    private static final Pattern ODD_ID = Pattern.compile("[a-z0-9_]{1,64}");
    private static final Pattern REASON = Pattern.compile("[a-z0-9_.]{0,96}");
    /** A text argument of a reply: printable ASCII, long enough for any id (a series' is at most 64). */
    public static final Pattern ARG = Pattern.compile("[ -~]{0,96}");
    private static final Pattern CURRENCY = Pattern.compile("[a-z_]{1,32}");
    private static final Pattern POOL_OR_NONE = Pattern.compile(UnlockRecord.KEY.pattern() + "|");
    /** What a pull is, as bits. A look is put on every gun or on its own, never both, and only one that is new. */
    private static final int FRESH = 1;
    private static final int PITY = 2;
    private static final int ON_EVERY_GUN = 4;
    private static final int ON_ITS_GUN = 8;
    private static final int LONGEST_ID = 200;

    private UnlockWire() {
    }

    /** The bytes are not a message of this kind. */
    public static final class Bad extends RuntimeException {
        public Bad(String message) {
            super(message);
        }
    }

    // --- what is said

    /** A player's choices, as every client sees them: {@link UnlockRecord.Plain} for a gun alone. */
    public record Config(List<String> favorites, Map<String, UnlockRecord.Choice> guns,
                         Map<String, UnlockRecord.Choice> types, @Nullable UnlockRecord.Choice fallback) {
        public static final Config NONE = new Config(List.of(), Map.of(), Map.of(), null);

        public Config {
            favorites = List.copyOf(favorites);
            guns = Collections.unmodifiableMap(new LinkedHashMap<>(guns));
            types = Collections.unmodifiableMap(new LinkedHashMap<>(types));
            if (types.containsValue(UnlockRecord.Plain.PLAIN) || fallback == UnlockRecord.Plain.PLAIN) {
                throw new IllegalArgumentException("only a gun can be chosen to be drawn as it is");
            }
        }
    }

    /**
     * What changed of one player's view; null parts did not change. {@code forget}: the player left (no parts).
     *
     * @param unlocked the looks the player has, sent to others only while one of their choices is "random from
     *                 everything unlocked" (else empty)
     */
    public record Entry(UUID player, boolean forget, @Nullable Integer round, @Nullable Config config,
                        @Nullable List<String> unlocked) {
        public Entry {
            if (unlocked != null) {
                unlocked = List.copyOf(unlocked);
            }
        }
    }

    /** @param reset the first of a snapshot: the client forgets every view it has before taking these */
    public record Looks(boolean reset, List<Entry> entries) {
        public Looks {
            entries = List.copyOf(entries);
        }
    }

    /** The player's own: balances, pity, and every look they have. */
    public record Mine(Map<String, Long> balances, Map<String, Integer> pity, List<String> unlocked) {
        public Mine {
            balances = Collections.unmodifiableMap(new LinkedHashMap<>(balances));
            pity = Collections.unmodifiableMap(new LinkedHashMap<>(pity));
            unlocked = List.copyOf(unlocked);
        }
    }

    public enum Layer { GUN, TYPE, DEFAULT }

    /** A client asks; {@code nonce} comes back in the reply. The request never names a player: it is the sender's. */
    public sealed interface Request permits Choose, Favorites, Reroll, ExchangeCredits, ExchangePattern, Draw {
        int nonce();
    }

    /** @param key the gun's id or the gun type; null for the default layer. A null choice takes the choice away. */
    public record Choose(int nonce, Layer layer, @Nullable String key, @Nullable UnlockRecord.Choice choice)
            implements Request {
    }

    /** The whole list of favourites, in place of the one the player has. */
    public record Favorites(int nonce, List<String> looks) implements Request {
        public Favorites {
            looks = List.copyOf(looks);
        }
    }

    public record Reroll(int nonce) implements Request {
    }

    /** @param seen the credits the player was shown it gives: at any other rate nothing is exchanged */
    public record ExchangeCredits(int nonce, long pigment, long seen) implements Request {
        public ExchangeCredits {
            if (pigment < 1) {
                throw new IllegalArgumentException("pigment " + pigment);
            }
            amount(pigment);
            amount(seen);
        }
    }

    /** @param seen the pigment the player was shown it takes: at any other price nothing is exchanged */
    public record ExchangePattern(int nonce, String look, long seen) implements Request {
        public ExchangePattern {
            UnlockRecord.check(UnlockRecord.LOOK, look, "look");
            amount(seen);
        }
    }

    /**
     * @param pool the pool's key ({@link UnlockPool#key}), not the word a command has for it: a series may be called
     *             "plain" as well
     * @param seen the credits the player was shown it costs, all ten when {@code ten}: at any other price nothing is
     *             drawn
     */
    public record Draw(int nonce, boolean ten, String pool, long seen) implements Request {
        public Draw {
            UnlockRecord.check(UnlockRecord.KEY, pool, "pool");
            amount(seen);
        }
    }

    private static void amount(long n) {
        if (n < 0 || n > UnlockRecord.MOST) {
            throw new IllegalArgumentException("amount " + n);
        }
    }

    /**
     * How a request went. {@code UNAVAILABLE}: the record could not be changed (read-only this run), or doing the
     * request failed, possibly after it was done; the player's own data and view, sent ahead, say which
     * ({@link UnlockRequests}).
     */
    public enum Status { DONE, REFUSED, LIMITED, UNAVAILABLE }

    /**
     * What a pull gave, for the client to show.
     *
     * @param fresh   the player did not have it
     * @param pity    the pity gave it
     * @param applied what unlocking it put it on, as the server's record then had it; what a gun shows is the view's
     *                to say, not this
     */
    public record Pull(String look, int grade, boolean fresh, boolean pity, UnlockDraw.Applied applied, long pigment) {
        public Pull {
            UnlockRecord.check(UnlockRecord.LOOK, look, "look");
            if (grade < 1 || grade > Finish.GRADES) {
                throw new IllegalArgumentException("grade " + grade);
            }
            if (applied != UnlockDraw.Applied.NONE && !fresh) {
                throw new IllegalArgumentException("a look the player had is put on nothing");
            }
            if (pigment < 0 || pigment > UnlockRecord.MOST) {
                throw new IllegalArgumentException("pigment " + pigment);
            }
        }
    }

    /**
     * What a can or a case gave in unlock mode, told to the player who used it, after what it changed: their own data
     * and view say what they have, this only what to show. Nobody asked with a number, so it carries none.
     *
     * @param pool the pool's key; "" for a can of one finish
     */
    public record CanResult(String pool, List<Pull> pulls) {
        public CanResult {
            if (!pool.isEmpty()) {
                UnlockRecord.check(UnlockRecord.KEY, pool, "pool");
            }
            pulls = List.copyOf(pulls);
            if (pulls.isEmpty() || pulls.size() > MOST_PULLS) {
                throw new IllegalArgumentException(pulls.size() + " pulls");
            }
        }
    }

    /**
     * The server's answer to a request.
     *
     * @param reason a translation key (empty when done)
     * @param args   the key's arguments, or what was done (numbers, a look): the client words them
     * @param pulls  what a draw gave
     */
    public record Reply(int nonce, Status status, String reason, List<UnlockOutcome.Arg> args, List<Pull> pulls) {
        public Reply {
            args = List.copyOf(args);
            pulls = List.copyOf(pulls);
            for (UnlockOutcome.Arg a : args) {
                if (a instanceof UnlockOutcome.Text t && !ARG.matcher(t.text()).matches()
                        || a instanceof UnlockOutcome.Currency c && !CURRENCY.matcher(c.key()).matches()
                        || a instanceof UnlockOutcome.Look l && !UnlockRecord.LOOK.matcher(l.look()).matches()) {
                    throw new IllegalArgumentException("an argument that cannot be sent: " + a);
                }
            }
        }
    }

    // --- views

    public static byte[] round(int round) {
        Out o = new Out();
        o.varInt(round);
        return o.bytes();
    }

    public static byte[] config(Config c) {
        Out o = new Out();
        o.list(c.favorites());
        o.varInt(c.guns().size());
        c.guns().forEach((k, v) -> {
            o.text(k);
            o.choice(v);
        });
        o.varInt(c.types().size());
        c.types().forEach((k, v) -> {
            o.text(k);
            o.choice(v);
        });
        o.optChoice(c.fallback());
        return o.bytes();
    }

    public static byte[] unlocked(List<String> looks) {
        Out o = new Out();
        o.list(looks);
        return o.bytes();
    }

    /** An entry's head: the player and which parts follow (in the order round, config, unlocked). */
    static byte[] head(UUID player, boolean forget, boolean round, boolean config, boolean unlocked) {
        Out o = new Out();
        o.uuid(player);
        o.raw((forget ? 8 : 0) | (round ? 1 : 0) | (config ? 2 : 0) | (unlocked ? 4 : 0));
        return o.bytes();
    }

    /** A message of entries already in bytes (each a head and its parts). */
    static byte[] looks(boolean reset, List<byte[]> entries) {
        Out o = new Out();
        o.raw(VERSION);
        o.raw(reset ? 1 : 0);
        o.varInt(entries.size());
        entries.forEach(o::append);
        return o.bytes();
    }

    /** The bytes of a message of {@code count} entries of these sizes, without making it. */
    static int looksSize(int count, int entryBytes) {
        return 2 + varIntSize(count) + entryBytes;
    }

    public static byte[] encode(Looks l) {
        List<byte[]> entries = new ArrayList<>();
        for (Entry e : l.entries()) {
            Out o = new Out();
            o.append(head(e.player(), e.forget(), e.round() != null, e.config() != null, e.unlocked() != null));
            if (e.round() != null) {
                o.append(round(e.round()));
            }
            if (e.config() != null) {
                o.append(config(e.config()));
            }
            if (e.unlocked() != null) {
                o.append(unlocked(e.unlocked()));
            }
            entries.add(o.bytes());
        }
        return looks(l.reset(), entries);
    }

    public static Looks decodeLooks(byte[] bytes) {
        In in = new In(bytes);
        if (in.raw() != VERSION) {
            throw new Bad("not this version of the message");
        }
        int flags = in.raw();
        if ((flags & ~1) != 0) {
            throw new Bad("unknown flags");
        }
        int n = in.count(MOST_ENTRIES, 17);
        List<Entry> entries = new ArrayList<>(n);
        Set<UUID> seen = new LinkedHashSet<>();
        for (int i = 0; i < n; i++) {
            UUID player = in.uuid();
            if (!seen.add(player)) {
                throw new Bad("a player twice");
            }
            int parts = in.raw();
            if ((parts & ~15) != 0 || (parts & 8) != 0 && parts != 8) {
                throw new Bad("unknown parts");
            }
            Integer round = (parts & 1) != 0 ? in.varInt(0, Integer.MAX_VALUE) : null;
            Config config = (parts & 2) != 0 ? in.config() : null;
            List<String> unlocked = (parts & 4) != 0 ? in.list(UnlockRecord.LOOK, UnlockRecord.MAX_UNLOCKED) : null;
            entries.add(new Entry(player, parts == 8, round, config, unlocked));
        }
        in.end();
        return new Looks((flags & 1) != 0, entries);
    }

    // --- the player's own

    public static byte[] encode(Mine m) {
        Out o = new Out();
        o.varInt(m.balances().size());
        m.balances().forEach((k, v) -> {
            o.text(k);
            o.varLong(v);
        });
        o.varInt(m.pity().size());
        m.pity().forEach((k, v) -> {
            o.text(k);
            o.varInt(v);
        });
        o.list(m.unlocked());
        return o.bytes();
    }

    public static Mine decodeMine(byte[] bytes) {
        In in = new In(bytes);
        int n = in.count(UnlockRecord.MAX_KEYS, 2);
        Map<String, Long> balances = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            String k = in.text(UnlockRecord.KEY);
            if (balances.put(k, in.varLong(0, UnlockRecord.MOST)) != null) {
                throw new Bad("a currency twice");
            }
        }
        n = in.count(UnlockRecord.MAX_KEYS, 2);
        Map<String, Integer> pity = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            String k = in.text(UnlockRecord.KEY);
            if (pity.put(k, in.varInt(0, Integer.MAX_VALUE)) != null) {
                throw new Bad("a pool twice");
            }
        }
        List<String> unlocked = in.list(UnlockRecord.LOOK, UnlockRecord.MAX_UNLOCKED);
        in.end();
        return new Mine(balances, pity, unlocked);
    }

    // --- requests and replies

    public static byte[] encode(Request q) {
        Out o = new Out();
        o.varInt(q.nonce());
        if (q instanceof Choose c) {
            o.raw(0);
            o.raw(c.layer().ordinal());
            if (c.layer() != Layer.DEFAULT) {
                o.text(c.key());
            }
            o.optChoice(c.choice());
        } else if (q instanceof Favorites f) {
            o.raw(1);
            o.list(f.looks());
        } else if (q instanceof Reroll) {
            o.raw(2);
        } else if (q instanceof ExchangeCredits e) {
            o.raw(3);
            o.varLong(e.pigment());
            o.varLong(e.seen());
        } else if (q instanceof ExchangePattern e) {
            o.raw(4);
            o.text(e.look());
            o.varLong(e.seen());
        } else {
            Draw d = (Draw) q;
            o.raw(5);
            o.raw(d.ten() ? 1 : 0);
            o.text(d.pool());
            o.varLong(d.seen());
        }
        byte[] bytes = o.bytes();
        if (bytes.length > MOST_REQUEST) {
            throw new IllegalArgumentException("a request of " + bytes.length + " bytes");
        }
        return bytes;
    }

    public static Request decodeRequest(byte[] bytes) {
        if (bytes.length > MOST_REQUEST) {
            throw new Bad(bytes.length + " bytes, more than a request can be");
        }
        In in = new In(bytes);
        int nonce = in.varInt(0, Integer.MAX_VALUE);
        Request q = switch (in.raw()) {
            case 0 -> {
                int layer = in.raw();
                if (layer >= Layer.values().length) {
                    throw new Bad("unknown layer");
                }
                Layer l = Layer.values()[layer];
                String key = switch (l) {
                    case GUN -> in.text(UnlockRecord.GUN);
                    case TYPE -> in.text(UnlockRecord.TYPE);
                    case DEFAULT -> null;
                };
                yield new Choose(nonce, l, key, in.optChoice());
            }
            case 1 -> {
                List<String> looks = in.list(UnlockRecord.LOOK, UnlockRecord.MAX_FAVORITES);
                yield new Favorites(nonce, looks);
            }
            case 2 -> new Reroll(nonce);
            case 3 -> new ExchangeCredits(nonce, in.varLong(1, UnlockRecord.MOST), in.varLong(0, UnlockRecord.MOST));
            case 4 -> new ExchangePattern(nonce, in.text(UnlockRecord.LOOK), in.varLong(0, UnlockRecord.MOST));
            case 5 -> {
                int ten = in.raw();
                if (ten > 1) {
                    throw new Bad("bad draw");
                }
                yield new Draw(nonce, ten == 1, in.text(UnlockRecord.KEY), in.varLong(0, UnlockRecord.MOST));
            }
            default -> throw new Bad("unknown request");
        };
        in.end();
        return q;
    }

    public static byte[] encode(Reply r) {
        Out o = new Out();
        o.varInt(r.nonce());
        o.raw(r.status().ordinal());
        o.text(r.reason());
        o.varInt(r.args().size());
        for (UnlockOutcome.Arg a : r.args()) {
            if (a instanceof UnlockOutcome.Num n) {
                o.raw(0);
                o.varLong(n.n() << 1 ^ n.n() >> 63);
            } else if (a instanceof UnlockOutcome.Text t) {
                o.raw(1);
                o.text(t.text());
            } else if (a instanceof UnlockOutcome.Currency c) {
                o.raw(2);
                o.text(c.key());
            } else {
                o.raw(3);
                o.text(((UnlockOutcome.Look) a).look());
            }
        }
        o.pulls(r.pulls());
        return o.bytes();
    }

    public static byte[] encode(CanResult r) {
        Out o = new Out();
        o.text(r.pool());
        o.pulls(r.pulls());
        return o.bytes();
    }

    public static CanResult decodeCanResult(byte[] bytes) {
        In in = new In(bytes);
        String pool = in.text(POOL_OR_NONE);
        List<Pull> pulls = in.pulls();
        in.end();
        try {
            return new CanResult(pool, pulls);
        } catch (IllegalArgumentException e) {
            throw new Bad(e.getMessage());
        }
    }

    /** The number of the request a reply answers, for one whose rest does not read; empty when that does not either. */
    public static OptionalInt answeredNonce(byte[] bytes) {
        try {
            return OptionalInt.of(new In(bytes).varInt(0, Integer.MAX_VALUE));
        } catch (Bad e) {
            return OptionalInt.empty();
        }
    }

    public static Reply decodeReply(byte[] bytes) {
        In in = new In(bytes);
        int nonce = in.varInt(0, Integer.MAX_VALUE);
        int status = in.raw();
        if (status >= Status.values().length) {
            throw new Bad("unknown status");
        }
        String reason = in.text(REASON);
        int a = in.count(MOST_ARGS, 2);
        List<UnlockOutcome.Arg> args = new ArrayList<>(a);
        for (int i = 0; i < a; i++) {
            int tag = in.raw();
            args.add(switch (tag) {
                case 0 -> {
                    long z = in.varLong(Long.MIN_VALUE, Long.MAX_VALUE);
                    yield new UnlockOutcome.Num(z >>> 1 ^ -(z & 1));
                }
                case 1 -> new UnlockOutcome.Text(in.text(ARG));
                case 2 -> new UnlockOutcome.Currency(in.text(CURRENCY));
                case 3 -> new UnlockOutcome.Look(in.text(UnlockRecord.LOOK));
                default -> throw new Bad("unknown argument");
            });
        }
        List<Pull> pulls = in.pulls();
        in.end();
        return new Reply(nonce, Status.values()[status], reason, args, pulls);
    }

    // --- which looks each gun can show

    /**
     * The table of which looks go on which guns ({@link LookTable}): a version, every gun id once (first those looks have
     * rows for, then the {@link LookTable#packGuns} without), the gun types and each gun's, then each look with a mark
     * for "every gun in the first list" or a bitset of that list, whether it is bound to its gun, whether it goes on
     * the second list too, its grade and starting wear, and the guns its finish is odd on. A look costs its id, at most
     * {@code guns/8 + 12} bytes and its odd guns, so the table is about {@code guns * (id + 2) + looks * (id + 12 +
     * guns / 8)} bytes: 2000 guns and 300 looks, ids of about 60 characters, come to under 220 KiB
     * ({@code UnlockSyncTest}). The catalog that carries it holds it to its bound ({@code CatalogMessage.MOST}).
     *
     * <p>Clients pick looks from this table with a hash ({@link LookPick}) that is part of what the version stands
     * for: a change to how picks are worked out is a new version of the table, refused by clients of the old.
     *
     * @throws IllegalArgumentException for a table of more than {@link #MOST_TABLE_PAIRS} looks on guns, which no
     *                                  client would take in
     */
    public static byte[] encodeTable(LookTable table) {
        if (table.pairs() > MOST_TABLE_PAIRS) {
            throw new IllegalArgumentException("a table of " + table.pairs() + " looks on guns, more than a client "
                    + "takes in");
        }
        Map<String, Integer> index = new LinkedHashMap<>();
        table.looks().values().forEach(e -> e.guns().forEach(g -> index.putIfAbsent(g, index.size())));
        Map<String, Integer> types = new LinkedHashMap<>();
        List<String> every = new ArrayList<>(index.keySet());
        every.addAll(table.packGuns());
        every.forEach(g -> {
            String t = table.typeOf(g);
            if (t != null) {
                types.putIfAbsent(t, types.size());
            }
        });
        Out o = new Out();
        o.raw(TABLE_VERSION);
        o.list(new ArrayList<>(index.keySet()));
        o.list(new ArrayList<>(table.packGuns()));
        o.list(new ArrayList<>(types.keySet()));
        every.forEach(g -> {
            String t = table.typeOf(g);
            o.varInt(t == null ? 0 : types.get(t) + 1);
        });
        o.varInt(table.looks().size());
        byte[] bits = new byte[(index.size() + 7) / 8];
        table.looks().forEach((look, e) -> {
            o.text(look);
            boolean some = e.guns().size() != index.size();
            o.raw((some ? 1 : 0) | (e.bound() ? 2 : 0) | (e.onPackGuns() ? 4 : 0));
            if (some) {
                java.util.Arrays.fill(bits, (byte) 0);
                e.guns().forEach(g -> {
                    int at = index.get(g);
                    bits[at >> 3] |= (byte) (1 << (at & 7));
                });
                o.append(bits);
            }
            o.raw(e.grade());
            o.dbl(e.wearMin());
            Map<Integer, LookTable.Odd> odd = new java.util.TreeMap<>();
            e.odd().forEach((g, x) -> odd.put(index.get(g), x));
            o.varInt(odd.size());
            odd.forEach((at, x) -> {
                o.varInt(at);
                o.text(x.id());
                o.dbl(x.wearMin());
            });
        });
        return o.bytes();
    }

    /**
     * A table as {@link #encodeTable} writes it; one that is not, that could give a finish that cannot be, or that has
     * more than {@link #MOST_TABLE_PAIRS} looks on guns (counted before each look is kept), is Bad.
     */
    public static LookTable decodeTable(byte[] bytes) {
        In in = new In(bytes);
        if (in.raw() != TABLE_VERSION) {
            throw new Bad("not this version of the table");
        }
        List<String> guns = in.list(UnlockRecord.GUN, MOST_TABLE_GUNS);
        List<String> packGuns = in.list(UnlockRecord.GUN, LookTable.MOST_PACK_GUNS);
        List<String> types = in.list(UnlockRecord.TYPE, MOST_TABLE_GUNS + LookTable.MOST_PACK_GUNS);
        Map<String, String> typeOf = new LinkedHashMap<>();
        for (List<String> some : List.of(guns, packGuns)) {
            for (String g : some) {
                int t = in.varInt(0, types.size());
                if (t > 0) {
                    typeOf.put(g, types.get(t - 1));
                }
            }
        }
        int n = in.count(MOST_TABLE_LOOKS, 13);
        int width = (guns.size() + 7) / 8;
        // one set for every look on every gun: an entry keeps it as it is
        Set<String> all = LookTable.guns(guns);
        Map<String, LookTable.Entry> out = new LinkedHashMap<>();
        long pairs = 0;
        try {
            for (int i = 0; i < n; i++) {
                String look = in.text(UnlockRecord.LOOK);
                int flags = in.raw();
                if ((flags & ~7) != 0) {
                    throw new Bad("unknown kind of look");
                }
                Set<String> on;
                if ((flags & 1) == 0) {
                    on = all;
                } else {
                    Set<String> some = new LinkedHashSet<>();
                    for (int k = 0; k < width; k++) {
                        int b = in.raw();
                        for (int bit = 0; bit < 8; bit++) {
                            if ((b >> bit & 1) != 0) {
                                int at = k * 8 + bit;
                                if (at >= guns.size()) {
                                    throw new Bad("a gun past the list");
                                }
                                some.add(guns.get(at));
                            }
                        }
                    }
                    on = some;
                }
                pairs += on.size();
                if (pairs > MOST_TABLE_PAIRS) {
                    throw new Bad("more looks on guns than a table holds");
                }
                int grade = in.raw();
                double wearMin = in.dbl();
                int odds = in.count(on.size(), 11);
                Map<String, LookTable.Odd> odd = new LinkedHashMap<>();
                int last = -1;
                for (int k = 0; k < odds; k++) {
                    int at = in.varInt(0, guns.size() - 1);
                    if (at <= last || !on.contains(guns.get(at))) {
                        throw new Bad("odd guns out of order, or not the look's");
                    }
                    last = at;
                    odd.put(guns.get(at), new LookTable.Odd(in.text(ODD_ID), in.dbl()));
                }
                if (out.put(look, new LookTable.Entry(on, (flags & 2) != 0, grade, wearMin, odd, (flags & 4) != 0))
                        != null) {
                    throw new Bad("a look twice");
                }
            }
            in.end();
            return new LookTable(typeOf, out, new LinkedHashSet<>(packGuns));
        } catch (IllegalArgumentException e) {
            // a value no finish could be made of: the whole table is refused
            throw new Bad("a table that gives no finish: " + e.getMessage());
        }
    }

    // --- bytes

    static int varIntSize(int v) {
        int n = 1;
        while ((v & ~0x7F) != 0) {
            v >>>= 7;
            n++;
        }
        return n;
    }

    static final class Out {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        void raw(int b) {
            out.write(b);
        }

        void append(byte[] b) {
            out.writeBytes(b);
        }

        void varInt(int v) {
            varLong(v & 0xFFFFFFFFL);
        }

        void varLong(long v) {
            while ((v & ~0x7FL) != 0) {
                out.write((int) (v & 0x7F) | 0x80);
                v >>>= 7;
            }
            out.write((int) v);
        }

        void dbl(double d) {
            long bits = Double.doubleToRawLongBits(d);
            for (int i = 56; i >= 0; i -= 8) {
                out.write((int) (bits >>> i) & 0xFF);
            }
        }

        void uuid(UUID u) {
            long[] halves = {u.getMostSignificantBits(), u.getLeastSignificantBits()};
            for (long h : halves) {
                for (int i = 56; i >= 0; i -= 8) {
                    out.write((int) (h >>> i) & 0xFF);
                }
            }
        }

        void text(String s) {
            byte[] b = s.getBytes(StandardCharsets.US_ASCII);
            varInt(b.length);
            out.writeBytes(b);
        }

        /** Text a person wrote: {@link #text} is for ids. */
        void utf8(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            varInt(b.length);
            out.writeBytes(b);
        }

        void list(List<String> l) {
            varInt(l.size());
            l.forEach(this::text);
        }

        void pulls(List<Pull> pulls) {
            varInt(pulls.size());
            for (Pull p : pulls) {
                text(p.look());
                raw(p.grade());
                raw((p.fresh() ? FRESH : 0) | (p.pity() ? PITY : 0) | switch (p.applied()) {
                    case NONE -> 0;
                    case EVERY_GUN -> ON_EVERY_GUN;
                    case ITS_GUN -> ON_ITS_GUN;
                });
                varLong(p.pigment());
            }
        }

        void choice(UnlockRecord.Choice c) {
            // 3 is no choice (optChoice)
            raw(switch (c.kind()) {
                case LOOK -> 0;
                case FAVORITES -> 1;
                case UNLOCKED -> 2;
                case PLAIN -> 4;
            });
            if (c instanceof UnlockRecord.Look l) {
                text(l.look());
            }
        }

        void optChoice(@Nullable UnlockRecord.Choice c) {
            if (c == null) {
                raw(3);
            } else {
                choice(c);
            }
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    static final class In {
        private final byte[] b;
        private int at;

        In(byte[] b) {
            this.b = b;
        }

        int raw() {
            if (at >= b.length) {
                throw new Bad("ends early");
            }
            return b[at++] & 0xFF;
        }

        long varLong(long least, long most) {
            long v = 0;
            for (int shift = 0; ; shift += 7) {
                if (shift > 63) {
                    throw new Bad("a number too long");
                }
                int x = raw();
                v |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) {
                    break;
                }
            }
            if (v < least || v > most) {
                throw new Bad("a number outside " + least + " to " + most);
            }
            return v;
        }

        int varInt(int least, int most) {
            return (int) varLong(least, most);
        }

        /** A count of things each at least {@code each} bytes: checked against what is left, too. */
        int count(int most, int each) {
            int n = varInt(0, most);
            if ((long) n * each > b.length - at) {
                throw new Bad("more said than there is");
            }
            return n;
        }

        private double anyDbl() {
            long bits = 0;
            for (int i = 0; i < 8; i++) {
                bits = bits << 8 | raw();
            }
            return Double.longBitsToDouble(bits);
        }

        /** A number from 0 to 1, as a wear is. */
        double dbl() {
            double d = anyDbl();
            if (!(d >= 0 && d <= 1)) {
                throw new Bad("a wear outside 0 to 1");
            }
            return d;
        }

        /** A number of 0 or more, as what something weighs in a draw is. */
        double weight() {
            double d = anyDbl();
            if (!(d >= 0 && d <= Double.MAX_VALUE)) {
                throw new Bad("a weight that is none");
            }
            return d;
        }

        /** Text a person wrote, of at most so many bytes. */
        String utf8(int most) {
            int n = count(most, 1);
            try {
                // a new decoder reports what is not UTF-8, where a String made of the bytes would hide it
                String s = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b, at, n)).toString();
                at += n;
                return s;
            } catch (CharacterCodingException e) {
                throw new Bad("text that is not UTF-8");
            }
        }

        UUID uuid() {
            long[] halves = new long[2];
            for (int h = 0; h < 2; h++) {
                for (int i = 0; i < 8; i++) {
                    halves[h] = halves[h] << 8 | raw();
                }
            }
            return new UUID(halves[0], halves[1]);
        }

        String text(Pattern pattern) {
            int n = count(LONGEST_ID, 1);
            String s = new String(b, at, n, StandardCharsets.ISO_8859_1);
            at += n;
            if (!pattern.matcher(s).matches()) {
                throw new Bad("text that is not allowed");
            }
            return s;
        }

        List<String> list(Pattern pattern, int most) {
            int n = count(most, 1);
            List<String> out = new ArrayList<>(n);
            Set<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < n; i++) {
                String s = text(pattern);
                if (!seen.add(s)) {
                    throw new Bad("an entry twice");
                }
                out.add(s);
            }
            return out;
        }

        List<Pull> pulls() {
            int n = count(MOST_PULLS, 4);
            List<Pull> pulls = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String look = text(UnlockRecord.LOOK);
                int grade = raw();
                int flags = raw();
                if ((flags & ~(FRESH | PITY | ON_EVERY_GUN | ON_ITS_GUN)) != 0) {
                    throw new Bad("unknown flags");
                }
                UnlockDraw.Applied applied = switch (flags & (ON_EVERY_GUN | ON_ITS_GUN)) {
                    case 0 -> UnlockDraw.Applied.NONE;
                    case ON_EVERY_GUN -> UnlockDraw.Applied.EVERY_GUN;
                    case ON_ITS_GUN -> UnlockDraw.Applied.ITS_GUN;
                    default -> throw new Bad("put on every gun and on its own");
                };
                long pigment = varLong(0, UnlockRecord.MOST);
                try {
                    pulls.add(new Pull(look, grade, (flags & FRESH) != 0, (flags & PITY) != 0, applied, pigment));
                } catch (IllegalArgumentException e) {
                    throw new Bad(e.getMessage());
                }
            }
            return pulls;
        }

        @Nullable
        UnlockRecord.Choice optChoice() {
            return switch (raw()) {
                case 0 -> new UnlockRecord.Look(text(UnlockRecord.LOOK));
                case 1 -> UnlockRecord.Random.FAVORITES;
                case 2 -> UnlockRecord.Random.UNLOCKED;
                case 3 -> null;
                case 4 -> UnlockRecord.Plain.PLAIN;
                default -> throw new Bad("unknown choice");
            };
        }

        UnlockRecord.Choice choice() {
            UnlockRecord.Choice c = optChoice();
            if (c == null) {
                throw new Bad("no choice");
            }
            return c;
        }

        Map<String, UnlockRecord.Choice> choices(Pattern key, int most) {
            int n = count(most, 2);
            Map<String, UnlockRecord.Choice> out = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                String k = text(key);
                if (out.put(k, choice()) != null) {
                    throw new Bad("a key twice");
                }
            }
            return out;
        }

        Config config() {
            List<String> favorites = list(UnlockRecord.LOOK, UnlockRecord.MAX_FAVORITES);
            Map<String, UnlockRecord.Choice> guns = choices(UnlockRecord.GUN, UnlockRecord.MAX_GUNS);
            Map<String, UnlockRecord.Choice> types = choices(UnlockRecord.TYPE, UnlockRecord.MAX_TYPES);
            try {
                return new Config(favorites, guns, types, optChoice());
            } catch (IllegalArgumentException e) {
                throw new Bad(e.getMessage());
            }
        }

        void end() {
            if (at != b.length) {
                throw new Bad("more after the message");
            }
        }
    }
}
