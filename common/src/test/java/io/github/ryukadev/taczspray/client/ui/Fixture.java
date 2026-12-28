package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.FinishOffer;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;

import javax.annotation.Nullable;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One of the approved pictures of the screens as data ({@code ui/<number>.json}): the window, the player's record, where
 * they are in the screens, and what was drawn, in order. Guns and types have made-up names.
 */
final class Fixture {
    static final JsonObject TABLE = Widths.read("table.json");
    static final LookTable LOOKS = looks();
    static final Rules RULES = rules(UnlockRules.DEFAULT);
    static final UUID PLAYER = UUID.fromString(TABLE.get("player").getAsString());

    final String number;
    final JsonObject json;
    final Wrap wrap = new Wrap(Widths.FONT);
    final Facts facts;
    final String page;

    private Fixture(String number, JsonObject json, @Nullable Words words, int width, int height, Rules rules) {
        this.number = number;
        this.json = json;
        this.page = json.get("page").getAsString();
        String lang = json.get("lang").getAsString();
        JsonObject p = json.getAsJsonObject("player");
        List<String> unlocked = strings(p.get("unlocked"));
        Map<String, UnlockRecord.Choice> guns = new LinkedHashMap<>();
        p.getAsJsonObject("guns").entrySet().forEach(e -> guns.put(e.getKey(), chosen(e.getValue()).choice()));
        Map<String, UnlockRecord.Choice> types = new LinkedHashMap<>();
        p.getAsJsonObject("types").entrySet().forEach(e -> types.put(e.getKey(), chosen(e.getValue()).choice()));
        Chosen fallback = chosen(p.get("fallback"));
        UnlockWire.Config config = new UnlockWire.Config(strings(p.get("favorites")), guns, types,
                fallback == null ? null : fallback.choice());
        Map<String, String> painted = json.has("painted")
                ? Map.of(json.get("gun").getAsString(), json.get("painted").getAsString()) : Map.of();
        List<String> carried = strings(p.get("carried"));
        this.facts = new Facts(lang, 0, width, height, PLAYER,
                new UnlockProjection.View(TABLE.get("round").getAsInt(), config, unlocked), config,
                new UnlockWire.Mine(Map.of(Wallet.CREDITS, p.get("credits").getAsLong(), Wallet.PIGMENT,
                        p.get("pigment").getAsLong()), Map.of("plain", p.get("pity").getAsInt()), unlocked),
                LOOKS, rules, words == null ? new Named(lang, json) : words,
                new ArrayList<>(TABLE.getAsJsonObject("types").keySet()), carried,
                carried.isEmpty() ? null : carried.get(0), painted, false, false);
    }

    static Fixture read(String number) {
        JsonObject o = Widths.read(number + ".json");
        return new Fixture(number, o, null, o.get("width").getAsInt(), o.get("height").getAsInt(), RULES);
    }

    /** The same state in another language and window. */
    Fixture as(Words words, int width, int height) {
        return new Fixture(number, json, words, width, height, facts.rules());
    }

    /** The same where the owner calls the currencies so. */
    Fixture calling(String credits, String pigment) {
        UnlockRules d = UnlockRules.DEFAULT;
        return new Fixture(number, json, facts.words(), facts.width(), facts.height(), new Rules(new UnlockRules(
                d.craftCans(), d.duplicates(), d.price(), d.tenPrice(), d.pity(), d.pigment(), d.creditsExchange(),
                d.creditsPercent(), d.patternExchange(), d.patternPrices(), Map.of("*", credits), Map.of("*", pigment)),
                RULES.pools()));
    }

    /** Every picture's state in other windows: narrow, the two most common, a wide one. */
    static List<Fixture> everywhere() {
        List<Fixture> out = new ArrayList<>();
        for (String number : numbers()) {
            Fixture f = read(number);
            if (f.scene() != null) {
                for (int[] size : new int[][]{{320, 240}, {427, 240}, {480, 270}, {640, 360}}) {
                    out.add(f.as(f.facts.words(), size[0], size[1]));
                }
            }
        }
        return out;
    }

    static List<String> numbers() {
        File[] files = Widths.DIR.toFile().listFiles((d, n) -> n.matches("\\d\\d[a-z]?\\.json"));
        return Arrays.stream(files).map(f -> f.getName().replace(".json", "")).sorted().toList();
    }

    @Override
    public String toString() {
        return number + " " + json.get("title").getAsString() + " " + facts.width() + "x" + facts.height();
    }

    // --- the state

    /** Where the player is, for the pages with tabs. */
    Ui ui() {
        Tab tab = Tab.valueOf(json.get("tab").getAsString().toUpperCase(Locale.ROOT));
        Ui.Note note = null;
        if (json.has("note")) {
            JsonObject n = json.getAsJsonObject("note");
            note = n.get("kind").getAsString().equals("unlocked") ? new Ui.Note.Unlocked(n.get("look").getAsString())
                    : new Ui.Note.Applied(LookPick.Layer.valueOf(n.get("layer").getAsString()), chosen(n.get("choice")));
        }
        Ui.Box box = null;
        if (json.has("box")) {
            JsonObject b = json.getAsJsonObject("box");
            box = b.has("look") ? new Ui.Box.Unlock(b.get("look").getAsString())
                    : new Ui.Box.Trade(b.get("pigment").getAsLong());
        }
        return new Ui(tab, json.has("gun") ? json.get("gun").getAsString() : facts.firstGun(null), chosen(json.get("preview")),
                json.has("hover") ? "layer:" + json.get("hover").getAsString() : null, note, box, "plain", "", false, false);
    }

    int scroll() {
        return json.has("scroll") ? json.get("scroll").getAsInt() : 0;
    }

    /** The scene the picture is of; null for the two that are texts only. */
    @Nullable
    Scene scene() {
        String gun = json.has("gun") ? json.get("gun").getAsString() : null;
        return switch (page) {
            case "looks", "guns", "draw" -> Pages.scene(facts, wrap, new Explained(facts), GunIndex.of(null, facts), ui());
            case "reveal" -> {
                String look = json.get("look").getAsString();
                String result = json.get("result").getAsString();
                yield ResultScenes.reveal(facts, wrap, new Got(look, LOOKS.grade(look), result.equals("new"),
                        result.equals("pity"), Got.Placed.NONE, 0, result.equals("can")), gun);
            }
            case "ten" -> ResultScenes.ten(facts, wrap, pulls(), json.get("picked").getAsInt(), gun);
            default -> null;
        };
    }

    List<Got> pulls() {
        List<Got> out = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("pulls")) {
            JsonObject o = e.getAsJsonObject();
            String look = o.get("look").getAsString();
            out.add(new Got(look, LOOKS.grade(look), o.get("fresh").getAsBoolean(), false, Got.Placed.NONE,
                    o.get("pigment").getAsLong(), false));
        }
        return out;
    }

    // --- what was drawn

    /** In order; a gun's look is told apart by {@link #staged}. */
    List<Op> ops() {
        List<Op> out = new ArrayList<>();
        json.getAsJsonArray("ops").forEach(e -> out.add(op(e.getAsJsonArray())));
        return out;
    }

    /** The gun in the round and its look, "" for the gun as it is; null when none is drawn. */
    @Nullable
    String staged() {
        for (JsonElement e : json.getAsJsonArray("ops")) {
            JsonArray a = e.getAsJsonArray();
            if (a.get(0).getAsString().equals("gun")) {
                return a.get(1).getAsString() + " " + (a.get(2).isJsonNull() ? "" : a.get(2).getAsString());
            }
        }
        return null;
    }

    private static Op op(JsonArray a) {
        return switch (a.get(0).getAsString()) {
            case "fill" -> new Op.Fill(f(a, 1), f(a, 2), f(a, 3), f(a, 4), colour(a.get(5)));
            case "frame" -> new Op.Frame(f(a, 1), f(a, 2), f(a, 3), f(a, 4), colour(a.get(5)));
            case "text" -> new Op.Text(runs(a.get(5).getAsJsonArray()), f(a, 1), f(a, 2), a.get(3).getAsInt(),
                    a.get(4).getAsBoolean());
            case "button" -> new Op.Button(a.get(1).getAsString(), f(a, 2), f(a, 3), f(a, 4), f(a, 5),
                    Op.Face.valueOf(a.get(6).getAsString()), "");
            case "edit" -> new Op.Edit(f(a, 1), f(a, 2), f(a, 3), f(a, 4), a.get(5).getAsString());
            case "swatch" -> new Op.Swatch(a.get(1).getAsString(), f(a, 2), f(a, 3), f(a, 4), f(a, 5), f(a, 6));
            case "silhouette" -> new Op.Silhouette(a.get(1).getAsString(), f(a, 2), f(a, 3), f(a, 4), f(a, 5));
            case "icon" -> new Op.Icon(Op.Mark.valueOf(a.get(1).getAsString()), f(a, 2), f(a, 3), colour(a.get(4)),
                    a.get(5).getAsBoolean());
            case "gun" -> new Op.Gun(f(a, 3), f(a, 4), f(a, 5), f(a, 6));
            case "bar" -> new Op.Bar(f(a, 1), f(a, 2), f(a, 3), f(a, 4), f(a, 5));
            case "clip" -> new Op.Clip(f(a, 1), f(a, 2), f(a, 3), f(a, 4));
            case "unclip" -> new Op.Unclip();
            default -> throw new IllegalArgumentException(a.toString());
        };
    }

    static List<Op.Run> runs(JsonArray a) {
        List<Op.Run> out = new ArrayList<>();
        a.forEach(r -> out.add(new Op.Run(r.getAsJsonArray().get(0).getAsString(), colour(r.getAsJsonArray().get(1)))));
        return out;
    }

    private static float f(JsonArray a, int i) {
        return a.get(i).getAsFloat();
    }

    private static int colour(JsonElement e) {
        return (int) Long.parseLong(e.getAsString(), 16);
    }

    // --- the server

    private static LookTable looks() {
        Map<String, String> typeOf = new LinkedHashMap<>();
        TABLE.getAsJsonObject("types").entrySet().forEach(e -> strings(e.getValue()).forEach(g -> typeOf.put(g, e.getKey())));
        Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
        TABLE.getAsJsonObject("looks").entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject();
            looks.put(e.getKey(), new LookTable.Entry(new HashSet<>(strings(o.get("guns"))), o.get("bound").getAsBoolean(),
                    o.get("grade").getAsInt(), 0, Map.of()));
        });
        Set<String> with = new HashSet<>();
        looks.values().forEach(l -> with.addAll(l.guns()));
        typeOf.keySet().retainAll(with);
        return new LookTable(typeOf, looks);
    }

    static Rules rules(UnlockRules rules) {
        return rules(rules, List.of(new Series("metal", Map.of("*", "Metal"),
                Set.of("brushed", "chrome", "anodized", "gold", "titanium"), null, new Series.Prices(140, 1400))));
    }

    static Rules rules(UnlockRules rules, List<Series> series) {
        JsonObject table = new JsonObject();
        table.addProperty("v", 1);
        table.add("grades", TABLE.get("weights"));
        JsonArray bands = new JsonArray();
        for (double upper : new double[]{0.07, 0.15, 0.38, 0.45, 1}) {
            JsonObject b = new JsonObject();
            b.addProperty("upper", upper);
            b.addProperty("weight", 1);
            bands.add(b);
        }
        table.add("bands", bands);
        JsonArray finishes = new JsonArray();
        TABLE.getAsJsonObject("looks").entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject();
            for (String gun : strings(o.get("guns"))) {
                JsonObject f = new JsonObject();
                f.addProperty("id", gun.substring(gun.indexOf(':') + 1) + "_" + e.getKey());
                f.addProperty("gun", gun);
                f.addProperty("look", e.getKey());
                f.add("grade", o.get("grade"));
                f.addProperty("wear_min", 0);
                f.addProperty("wear_max", 1);
                finishes.add(f);
            }
        });
        table.add("finishes", finishes);
        FinishOffer offer = FinishOffer.build(FinishTable.parse(table), () -> null, () -> null, null, List.of(), series);
        return new Rules(rules, UnlockPools.build(offer, rules, p -> { }));
    }

    // --- parts

    static List<String> strings(JsonElement a) {
        List<String> out = new ArrayList<>();
        a.getAsJsonArray().forEach(e -> out.add(e.getAsString()));
        return out;
    }

    @Nullable
    static Chosen chosen(@Nullable JsonElement e) {
        if (e == null || e == JsonNull.INSTANCE) {
            return null;
        }
        return switch (e.getAsString()) {
            case "!" -> Chosen.PLAIN;
            case "?favorites" -> Chosen.FAVORITES;
            case "?unlocked" -> Chosen.UNLOCKED;
            default -> Chosen.look(e.getAsString());
        };
    }

    /** The texts the pictures were drawn with ({@code ui/text-<language>.json}). */
    static final class Named implements Words {
        private static final JsonObject NEW = Widths.read("text-new.json");
        private static final JsonObject ENGLISH = Widths.read("text-en_us.json");
        final Set<String> missing = new HashSet<>();
        private final JsonObject o;
        private final Map<String, String> file;
        private final boolean chinese;

        @Nullable
        private final JsonObject series;

        /** @param fixture the picture whose pools' names it knows */
        Named(String language, JsonObject fixture) {
            series = fixture.getAsJsonObject("pools");
            o = Widths.read("text-" + language + ".json");
            file = Languages.read(language);
            chinese = language.equals("zh_cn");
        }

        @Nullable
        String raw(String key) {
            if (key.startsWith("taczspray.grade.")) {
                return of("grade", key.substring("taczspray.grade.".length()));
            }
            if (key.equals(Texts.IN_USE_LOOK)) {
                // the pictures cut it out of the longer sentence
                String s = raw(Texts.IN_USE_WHERE);
                return s == null ? null : s.replace("（%2$s）", "").replace(" (%2$s)", "");
            }
            String s = of("say", key);
            if (s != null) {
                return s;
            }
            // what the pictures did not need: as it is in the language file, or will be
            JsonElement added = NEW.get(key);
            if (added != null) {
                JsonElement own = added.getAsJsonArray().get(chinese && !added.getAsJsonArray().get(0).isJsonNull() ? 0 : 1);
                return own.getAsString();
            }
            s = file.get(key);
            JsonElement english = ENGLISH.getAsJsonObject("say").get(key);
            return s != null || english == null ? s : english.getAsString();
        }

        @Nullable
        private String of(String part, String key) {
            JsonElement e = o.getAsJsonObject(part).get(key);
            return e == null ? null : e.getAsString();
        }

        @Override
        public String say(String key, Object... args) {
            String s = raw(key);
            if (s == null) {
                missing.add(key);
                return key;
            }
            return String.format(s, args);
        }

        @Override
        public String told(String key, List<UnlockOutcome.Arg> args) {
            return key;
        }

        @Override
        public String modsButton() {
            return "Mods";
        }

        @Override
        public String look(String look) {
            String s = of("look", look);
            return s == null ? look : s;
        }

        @Override
        public String gun(String gun) {
            String s = of("gun", gun);
            return s == null ? gun : s;
        }

        @Override
        public String type(String type) {
            String s = of("type", type);
            return s == null ? type : s;
        }

        @Override
        public String series(String pool) {
            return series == null ? pool : series.getAsJsonObject(pool).get("name").getAsString();
        }
    }
}
