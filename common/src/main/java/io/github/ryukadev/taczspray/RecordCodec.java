package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Gson;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.JsonPrimitive;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * A player's {@link UnlockRecord} as the file the server keeps for it ({@code <world>/taczspray/players/<uuid>.json}):
 * JSON, with a version. The file is outside input (an admin may edit it, a disk may damage it): reading checks all of
 * it and gives a record or an exception saying what is wrong, never half a record. A file from a later version of the
 * mod is refused as such ({@link Newer}), so an older mod never reads and then overwrites what it does not know.
 */
public final class RecordCodec {
    public static final int VERSION = 1;
    /** Larger than any record the limits allow, by far; a file over this is not read. */
    public static final int MAX_BYTES = 4 << 20;
    private static final java.util.regex.Pattern WHOLE = java.util.regex.Pattern.compile("-?[0-9]{1,19}");
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);

    /**
     * A record as a file holds it, with the file's stamp: the count of the saves that changed the record while its
     * player was on, which Minecraft's player file carries too, so the two can be matched after a crash.
     *
     * @param dropped favourites and choices left out because the look they name is not unlocked (an edited file)
     */
    public record Stamped(UnlockRecord record, long stamp, int dropped) {
    }

    private RecordCodec() {
    }

    /** The file is from a later version of the mod than this one. */
    public static final class Newer extends IllegalArgumentException {
        public final int version;

        Newer(int version) {
            super("written by a later version of TaCZ Spray Paint (record version " + version + ", this one reads up to "
                    + VERSION + ")");
            this.version = version;
        }
    }

    public static byte[] encode(UnlockRecord r) {
        return encode(r, 0);
    }

    public static byte[] encode(UnlockRecord r, long stamp) {
        if (stamp < 0) {
            throw new IllegalArgumentException("stamp " + stamp);
        }
        JsonObject o = new JsonObject();
        o.addProperty("v", VERSION);
        o.addProperty("stamp", stamp);
        o.addProperty("player", r.player().toString());
        o.addProperty("name", r.name());
        o.add("unlocked", strings(r.unlocked()));
        o.add("balances", numbers(r.balances()));
        o.add("pity", numbers(r.pity()));
        o.add("batches", numbers(r.batches()));
        o.addProperty("prices", r.prices());
        o.addProperty("seen", r.seen());
        o.add("favorites", strings(r.favorites()));
        o.add("guns", choices(r.guns()));
        o.add("types", choices(r.types()));
        if (r.fallback() != null) {
            o.add("default", choice(r.fallback()));
        }
        o.addProperty("round", r.round());
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * @param expected whose record the file should be (the file's name); a file for someone else is refused
     * @throws Newer                    when a later version wrote it
     * @throws IllegalArgumentException saying what is wrong, for anything else that is not a record
     */
    public static UnlockRecord decode(byte[] bytes, UUID expected) {
        return decodeStamped(bytes, expected).record();
    }

    /** As {@link #decode}, with the file's stamp. */
    public static Stamped decodeStamped(byte[] bytes, UUID expected) {
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException(bytes.length + " bytes, more than a record can be");
        }
        JsonObject o;
        try {
            // strict JSON: no comments, no unquoted text, nothing after the object
            JsonReader reader = new JsonReader(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
            reader.setLenient(false);
            JsonElement e = JSON.read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException("more after the record");
            }
            if (e == null || !e.isJsonObject()) {
                throw new IllegalArgumentException("not a JSON object");
            }
            o = e.getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException iae) {
                throw iae;
            }
            // the parser's message carries a path into the file, which can be long
            String why = String.valueOf(e.getMessage());
            throw new IllegalArgumentException("not JSON: " + (why.length() > 120 ? why.substring(0, 120) + "..." : why));
        }
        int version = (int) whole(o, "v", 1, Integer.MAX_VALUE);
        if (version > VERSION) {
            throw new Newer(version);
        }
        UUID player;
        try {
            player = UUID.fromString(string(o, "player"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("player is not a UUID");
        }
        if (!player.equals(expected)) {
            throw new IllegalArgumentException("the record is for " + player + ", not " + expected);
        }
        long stamp = o.has("stamp") ? whole(o, "stamp", 0, Long.MAX_VALUE) : 0;
        try {
            Set<String> unlocked = new LinkedHashSet<>(stringList(o, "unlocked", UnlockRecord.MAX_UNLOCKED));
            int[] dropped = {0};
            // a favourite or a choice of a look not unlocked (a hand edit) is left out, not the whole record
            List<String> favorites = new ArrayList<>(stringList(o, "favorites", UnlockRecord.MAX_FAVORITES));
            int before = favorites.size();
            favorites.removeIf(f -> !unlocked.contains(f));
            dropped[0] += before - favorites.size();
            Function<UnlockRecord.Choice, Boolean> dangling = c -> switch (c.kind()) {
                case LOOK -> !unlocked.contains(((UnlockRecord.Look) c).look());
                case FAVORITES, UNLOCKED, PLAIN -> false;
            };
            Map<String, UnlockRecord.Choice> guns = choiceMap(o, "guns", UnlockRecord.MAX_GUNS);
            Map<String, UnlockRecord.Choice> types = choiceMap(o, "types", UnlockRecord.MAX_TYPES);
            for (Map<String, UnlockRecord.Choice> m : List.of(guns, types)) {
                int n = m.size();
                m.values().removeIf(dangling::apply);
                dropped[0] += n - m.size();
            }
            UnlockRecord.Choice fallback = o.has("default") ? choiceOf(o.get("default"), "default") : null;
            if (fallback != null && dangling.apply(fallback)) {
                fallback = null;
                dropped[0]++;
            }
            UnlockRecord r = new UnlockRecord(player, UnlockRecord.cleanName(string(o, "name")), unlocked,
                    numberMap(o, "balances", n -> n),
                    numberMap(o, "pity", n -> {
                        if (n > Integer.MAX_VALUE) {
                            throw new IllegalArgumentException("pity count " + n + " too large");
                        }
                        return (int) (long) n;
                    }),
                    numberMap(o, "batches", n -> n),
                    string(o, "prices"), seen(o), favorites, guns, types, fallback,
                    (int) whole(o, "round", 0, Integer.MAX_VALUE));
            return new Stamped(r, stamp, dropped[0]);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    // --- writing

    private static JsonArray strings(Iterable<String> values) {
        JsonArray a = new JsonArray();
        values.forEach(a::add);
        return a;
    }

    private static JsonObject numbers(Map<String, ? extends Number> values) {
        JsonObject o = new JsonObject();
        values.forEach(o::addProperty);
        return o;
    }

    private static JsonObject choices(Map<String, UnlockRecord.Choice> values) {
        JsonObject o = new JsonObject();
        values.forEach((k, v) -> o.add(k, choice(v)));
        return o;
    }

    private static JsonObject choice(UnlockRecord.Choice c) {
        JsonObject o = new JsonObject();
        return switch (c.kind()) {
            case LOOK -> {
                o.addProperty("look", ((UnlockRecord.Look) c).look());
                yield o;
            }
            case FAVORITES, UNLOCKED -> {
                o.addProperty("random", ((UnlockRecord.Random) c).key());
                yield o;
            }
            case PLAIN -> {
                o.addProperty("plain", true);
                yield o;
            }
        };
    }

    // --- reading; every value checked for its kind here, for its content by the record

    private static JsonElement field(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null) {
            throw new IllegalArgumentException("no \"" + key + "\"");
        }
        return e;
    }

    /**
     * The mode the player last saw. Only a hint's memory: a value this version does not know (a later one's, or an
     * edit) is read as none, not a reason to refuse the record.
     */
    private static String seen(JsonObject o) {
        JsonElement e = o.get("seen");
        if (e instanceof JsonPrimitive p && p.isString()
                && (UnlockRecord.SEEN_SPRAY.equals(p.getAsString()) || UnlockRecord.SEEN_UNLOCK.equals(p.getAsString()))) {
            return p.getAsString();
        }
        return "";
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = field(o, key);
        if (!(e instanceof JsonPrimitive p) || !p.isString()) {
            throw new IllegalArgumentException("\"" + key + "\" is not text");
        }
        return p.getAsString();
    }

    private static long whole(JsonElement e, String what, long least, long most) {
        if (!(e instanceof JsonPrimitive p) || !p.isNumber()) {
            throw new IllegalArgumentException(what + " is not a number");
        }
        // digits only: no fractions, no exponents (a number like 1e999999999 is costly to even convert)
        String text = p.getAsString();
        if (!WHOLE.matcher(text).matches()) {
            throw new IllegalArgumentException(what + " = " + (text.length() > 24 ? text.substring(0, 24) + "..." : text)
                    + " is not a whole number");
        }
        long n;
        try {
            n = Long.parseLong(text);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(what + " is too large");
        }
        if (n < least || n > most) {
            throw new IllegalArgumentException(what + " = " + n + ", outside " + least + " to " + most);
        }
        return n;
    }

    private static long whole(JsonObject o, String key, long least, long most) {
        return whole(field(o, key), "\"" + key + "\"", least, most);
    }

    private static List<String> stringList(JsonObject o, String key, int most) {
        JsonElement e = field(o, key);
        if (!e.isJsonArray()) {
            throw new IllegalArgumentException("\"" + key + "\" is not a list");
        }
        JsonArray a = e.getAsJsonArray();
        if (a.size() > most) {
            throw new IllegalArgumentException("\"" + key + "\" has " + a.size() + " entries, more than " + most);
        }
        List<String> out = new ArrayList<>(a.size());
        Set<String> seen = new LinkedHashSet<>();
        for (JsonElement x : a) {
            if (!(x instanceof JsonPrimitive p) || !p.isString()) {
                throw new IllegalArgumentException("\"" + key + "\" has an entry that is not text");
            }
            if (!seen.add(p.getAsString())) {
                throw new IllegalArgumentException("\"" + key + "\" has " + UnlockRecord.quote(p.getAsString())
                        + " twice");
            }
            out.add(p.getAsString());
        }
        return out;
    }

    private static JsonObject object(JsonObject o, String key, int most) {
        JsonElement e = field(o, key);
        if (!e.isJsonObject()) {
            throw new IllegalArgumentException("\"" + key + "\" is not an object");
        }
        JsonObject m = e.getAsJsonObject();
        if (m.size() > most) {
            throw new IllegalArgumentException("\"" + key + "\" has " + m.size() + " entries, more than " + most);
        }
        return m;
    }

    private static <N extends Number> Map<String, N> numberMap(JsonObject o, String key, Function<Long, N> convert) {
        Map<String, N> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : object(o, key, UnlockRecord.MAX_KEYS).entrySet()) {
            out.put(e.getKey(), convert.apply(whole(e.getValue(), "\"" + key + "\"." + UnlockRecord.quote(e.getKey()), 0,
                    Long.MAX_VALUE)));
        }
        return out;
    }

    private static Map<String, UnlockRecord.Choice> choiceMap(JsonObject o, String key, int most) {
        Map<String, UnlockRecord.Choice> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : object(o, key, most).entrySet()) {
            out.put(e.getKey(), choiceOf(e.getValue(), "\"" + key + "\"." + UnlockRecord.quote(e.getKey())));
        }
        return out;
    }

    private static UnlockRecord.Choice choiceOf(@Nullable JsonElement e, String what) {
        String should = " is not {\"look\": ...}, {\"random\": ...} or {\"plain\": true}";
        if (e == null || !e.isJsonObject() || e.getAsJsonObject().size() != 1) {
            throw new IllegalArgumentException(what + should);
        }
        JsonObject c = e.getAsJsonObject();
        if (c.has("look")) {
            return new UnlockRecord.Look(string(c, "look"));
        }
        if (c.has("random")) {
            UnlockRecord.Random r = UnlockRecord.Random.of(string(c, "random"));
            if (r == null) {
                throw new IllegalArgumentException(what + ": random is \"favorites\" or \"unlocked\"");
            }
            return r;
        }
        if (new JsonPrimitive(true).equals(c.get("plain"))) {
            return UnlockRecord.Plain.PLAIN;
        }
        throw new IllegalArgumentException(what + should);
    }
}
