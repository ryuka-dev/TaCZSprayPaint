package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One of the approved pictures of the screens, for the development check that has the game draw them again: the player
 * it is of, how to come to it from an open screen with a mouse, and whether what the game then shows is it. The
 * pictures are data in the test sources ({@code ui/<number>.json}: the window, the player's record, where they are in
 * the screens, what was drawn in order) and do not ship: the check is told where they are.
 *
 * <p>Two things are compared, both exactly. {@link #asDrawn}: the picture laid out with its own words, but with the
 * game's font, is what was approved. {@link #against}: what the screen shows is this picture's state laid out with the
 * words, the types' order and the player of the game. Both together say that the screen is the picture, but for names
 * and sentences, which the pictures have their own of.
 */
public final class Approved {
    private static final Pattern NAME = Pattern.compile("\"([a-z0-9_.-]+(?::[a-z0-9_/.-]+)?)\"");

    /** The server the pictures are of. */
    public static final class Server {
        private final Path dir;
        private final JsonObject json;
        private final LookTable looks;
        private final Rules rules;
        /** What stands in the pictures for names this server has none of. */
        private final Map<String, String> instead;

        /** @param dir the folder of the pictures. @throws UncheckedIOException when it does not read */
        public Server(Path dir) {
            this.dir = dir;
            this.instead = Map.of();
            this.json = read("table.json");
            this.looks = looks(json);
            this.rules = rules(json);
        }

        private Server(Server of, LookTable looks, Rules rules, Map<String, String> instead) {
            this.dir = of.dir;
            this.json = of.json;
            this.looks = looks;
            this.rules = rules;
            this.instead = instead;
        }

        /**
         * The same players on a server with other guns and other looks, that of another TaCZ: where it has none of a
         * name, another of the same kind stands for it. Nothing of these was approved ({@link Approved#asDrawn}): they
         * are what the screens are to make of such a player.
         */
        public Server on(LookTable table, Rules rules) {
            Set<String> named = new TreeSet<>();
            for (String n : numbers()) {
                JsonObject picture = read(n + ".json");
                picture.remove("ops");
                Matcher m = NAME.matcher(picture.toString());
                while (m.find()) {
                    named.add(m.group(1));
                }
            }
            Map<String, String> instead = new TreeMap<>();
            for (String one : named) {
                String type = looks.typeOf().get(one);
                Stream<String> others = type != null && !table.typeOf().containsKey(one)
                        ? table.typeOf().keySet().stream().filter(g -> table.typeOf().get(g).equals(type))
                        : looks.looks().containsKey(one) && !table.looks().containsKey(one)
                        ? table.looks().keySet().stream() : Stream.empty();
                others.filter(o -> !named.contains(o) && !instead.containsValue(o)).sorted().findFirst()
                        .ifPresent(o -> instead.put(one, o));
            }
            return new Server(this, table, rules, instead);
        }

        /** What stands for what in these pictures. */
        public Map<String, String> instead() {
            return instead;
        }

        /** The pictures' numbers, in order. */
        public List<String> numbers() {
            try (Stream<Path> files = Files.list(dir)) {
                return files.map(f -> f.getFileName().toString()).filter(n -> n.matches("\\d\\d[a-z]?\\.json"))
                        .map(n -> n.substring(0, n.length() - ".json".length())).sorted().toList();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        public Approved picture(String number) {
            JsonObject json = read(number + ".json");
            if (!instead.isEmpty()) {
                firstOnAll(json);
            }
            return new Approved(this, number, json);
        }

        /**
         * Where the look just unlocked went on every gun, it was the first that can: one standing in for a look of one
         * gun alone would have been that before, so the player has none of those.
         */
        private void firstOnAll(JsonObject json) {
            JsonObject note = json.has("note") && json.get("note").isJsonObject() ? json.getAsJsonObject("note") : null;
            if (note == null || !note.get("kind").getAsString().equals("unlocked")) {
                return;
            }
            JsonObject player = json.getAsJsonObject("player");
            JsonElement all = player.get("fallback");
            if (all == null || !all.equals(note.get("look"))) {
                return;
            }
            Predicate<JsonElement> before = look -> look.isJsonPrimitive() && !look.equals(all)
                    && looks.looks().containsKey(look.getAsString()) && !looks.looks().get(look.getAsString()).bound();
            for (String list : List.of("unlocked", "favorites")) {
                JsonArray left = new JsonArray();
                player.getAsJsonArray(list).forEach(look -> {
                    if (!before.test(look)) {
                        left.add(look);
                    }
                });
                player.add(list, left);
            }
            for (String layer : List.of("guns", "types")) {
                player.getAsJsonObject(layer).entrySet().removeIf(e -> before.test(e.getValue()));
            }
        }

        /**
         * How the game's server differs from the pictures' in what can be drawn: nothing on the TaCZ release they were
         * made for with the finishes the mod has. A picture of another server cannot be compared.
         */
        public List<String> against(LookTable table, @Nullable Rules rules) {
            List<String> out = new ArrayList<>();
            differ(out, "types of guns", looks.typeOf(), table.typeOf());
            differ(out, "looks", brief(looks), brief(table));
            if (!table.packGuns().isEmpty()) {
                out.add("guns of other packs: " + table.packGuns().size());
            }
            if (rules == null) {
                out.add("no rules");
            } else {
                differ(out, "pools", pools(this.rules), pools(rules));
                if (!this.rules.rules().equals(rules.rules())) {
                    out.add("rules: " + rules.rules() + ", not " + this.rules.rules());
                }
            }
            return out;
        }

        private static Map<String, String> brief(LookTable t) {
            Map<String, String> out = new TreeMap<>();
            t.looks().forEach((look, e) -> out.put(look, "grade " + e.grade() + (e.bound() ? " bound" : "") + " on "
                    + new TreeSet<>(e.guns())));
            return out;
        }

        private static Map<String, String> pools(Rules rules) {
            Map<String, String> out = new TreeMap<>();
            rules.pools().all().forEach((key, e) -> out.put(key, e.prices() + " refunds " + e.refunds() + " "
                    + e.pool().looks() + " " + e.pool().looks().keySet().stream().map(e.pool()::weight).toList()));
            return out;
        }

        private static <V> void differ(List<String> out, String what, Map<String, V> want, Map<String, V> got) {
            Set<String> keys = new TreeSet<>(want.keySet());
            keys.addAll(got.keySet());
            keys.removeIf(k -> Objects.equals(want.get(k), got.get(k)));
            keys.stream().limit(3).forEach(k -> out.add(what + ": " + k + " is " + got.get(k) + ", not " + want.get(k)));
            if (keys.size() > 3) {
                out.add(what + ": and " + (keys.size() - 3) + " more");
            }
        }

        private JsonObject read(String file) {
            try {
                String text = Files.readString(dir.resolve(file), StandardCharsets.UTF_8);
                for (Map.Entry<String, String> e : instead.entrySet()) {
                    text = text.replace('"' + e.getKey() + '"', '"' + e.getValue() + '"');
                }
                return JsonParser.parseString(text).getAsJsonObject();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static LookTable looks(JsonObject json) {
            Map<String, String> typeOf = new LinkedHashMap<>();
            json.getAsJsonObject("types").entrySet()
                    .forEach(e -> strings(e.getValue()).forEach(g -> typeOf.put(g, e.getKey())));
            Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
            Set<String> with = new HashSet<>();
            json.getAsJsonObject("looks").entrySet().forEach(e -> {
                JsonObject o = e.getValue().getAsJsonObject();
                with.addAll(strings(o.get("guns")));
                looks.put(e.getKey(), new LookTable.Entry(new HashSet<>(strings(o.get("guns"))),
                        o.get("bound").getAsBoolean(), o.get("grade").getAsInt(), 0, Map.of()));
            });
            typeOf.keySet().retainAll(with);
            return new LookTable(typeOf, looks);
        }

        private static Rules rules(JsonObject json) {
            JsonObject table = new JsonObject();
            table.addProperty("v", 1);
            table.add("grades", json.get("weights"));
            JsonArray bands = new JsonArray();
            for (double upper : new double[]{0.07, 0.15, 0.38, 0.45, 1}) {
                JsonObject b = new JsonObject();
                b.addProperty("upper", upper);
                b.addProperty("weight", 1);
                bands.add(b);
            }
            table.add("bands", bands);
            JsonArray finishes = new JsonArray();
            json.getAsJsonObject("looks").entrySet().forEach(e -> {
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
            Series metal = new Series("metal", Map.of("*", "Metal"), Set.of("brushed", "chrome", "anodized", "gold",
                    "titanium"), null, new Series.Prices(140, 1400));
            FinishOffer offer = FinishOffer.build(FinishTable.parse(table), () -> null, () -> null, null, List.of(),
                    List.of(metal));
            return new Rules(UnlockRules.DEFAULT, UnlockPools.build(offer, UnlockRules.DEFAULT, p -> { }));
        }
    }

    /** What is done with the mouse to come nearer to the picture, all of it in the screen's own pixels as it is now. */
    public sealed interface Step {
        /** Pressed in the middle of a node that can be seen. */
        record Press(String node, double x, double y) implements Step {
        }

        /** Pointed at. */
        record Point(@Nullable String node, double x, double y) implements Step {
        }

        /** The wheel turned over the page: a notch is 24 pixels. */
        record Wheel(double x, double y, double notches) implements Step {
        }
    }

    /** A gun that is no server's: nothing goes on it. */
    public static final String NO_GUN = "other:gun";

    private final Server server;
    private final String number;
    private final JsonObject json;

    private Approved(Server server, String number, JsonObject json) {
        this.server = server;
        this.number = number;
        this.json = json;
    }

    public String number() {
        return number;
    }

    public String title() {
        return json.get("title").getAsString();
    }

    public String language() {
        return json.get("lang").getAsString();
    }

    /** The window it was drawn for, in the screen's own pixels. */
    public int width() {
        return json.get("width").getAsInt();
    }

    public int height() {
        return json.get("height").getAsInt();
    }

    /** Whether it is of the screen with the tabs: the others are of what a draw gave, of lines on items, of the chat. */
    public boolean tabbed() {
        return json.has("tab");
    }

    /** {@code looks}, {@code guns}, {@code draw}, {@code reveal}, {@code ten}, {@code tips} or {@code spray}. */
    public String page() {
        return json.get("page").getAsString();
    }

    // --- the player

    /** The guns carried, as they lie. */
    public List<String> carried() {
        return strings(player().get("carried"));
    }

    /** The guns carried that are painted, to the look on them. */
    public Map<String, String> painted() {
        return json.has("painted") ? Map.of(json.get("gun").getAsString(), json.get("painted").getAsString()) : Map.of();
    }

    /**
     * The player's record from which the picture's is come to in the screen: the picture's, but without what the note in
     * it says has just been done.
     */
    public UnlockRecord before(UUID player) {
        JsonObject p = player();
        UnlockRecord r = UnlockRecord.empty(player);
        Ui.Note note = note();
        String bought = note instanceof Ui.Note.Unlocked u ? u.look() : null;
        for (String look : strings(p.get("unlocked"))) {
            r = look.equals(bought) ? r : r.unlock(look);
        }
        long pigment = p.get("pigment").getAsLong() + (bought == null ? 0 : server.rules.price(bought));
        r = r.withBalance(Wallet.CREDITS, p.get("credits").getAsLong()).withBalance(Wallet.PIGMENT, pigment)
                .withPity("plain", p.get("pity").getAsInt());
        UnlockWire.Config config = config();
        // one that was the first at all went on every gun as it was unlocked
        boolean first = config.fallback() instanceof UnlockRecord.Look l && l.look().equals(bought);
        r = r.withFavorites(config.favorites()).withFallback(first ? null : config.fallback());
        for (Map.Entry<String, UnlockRecord.Choice> e : config.guns().entrySet()) {
            r = r.withGun(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, UnlockRecord.Choice> e : config.types().entrySet()) {
            r = r.withType(e.getKey(), e.getValue());
        }
        if (note instanceof Ui.Note.Applied a) {
            String gun = Objects.requireNonNull(gun());
            r = switch (a.layer()) {
                case GUN -> r.withGun(gun, null);
                case TYPE -> r.withType(Objects.requireNonNull(server.looks.typeOf(gun)), null);
                case DEFAULT -> r.withFallback(null);
            };
        }
        return r;
    }

    private JsonObject player() {
        return json.getAsJsonObject("player");
    }

    private UnlockWire.Config config() {
        JsonObject p = player();
        Chosen fallback = chosen(p.get("fallback"));
        return new UnlockWire.Config(strings(p.get("favorites")), choices(p.getAsJsonObject("guns")),
                choices(p.getAsJsonObject("types")), fallback == null ? null : fallback.choice());
    }

    private static Map<String, UnlockRecord.Choice> choices(JsonObject of) {
        Map<String, UnlockRecord.Choice> out = new LinkedHashMap<>();
        of.entrySet().forEach(e -> out.put(e.getKey(), Objects.requireNonNull(chosen(e.getValue())).choice()));
        return out;
    }

    // --- where they are in the screens

    @Nullable
    private String gun() {
        return json.has("gun") ? json.get("gun").getAsString() : null;
    }

    private Tab tab() {
        return Tab.valueOf(json.get("tab").getAsString().toUpperCase(Locale.ROOT));
    }

    @Nullable
    private String hover() {
        return json.has("hover") ? "layer:" + json.get("hover").getAsString() : null;
    }

    private int scroll() {
        return json.has("scroll") ? json.get("scroll").getAsInt() : 0;
    }

    @Nullable
    private Ui.Note note() {
        if (!json.has("note")) {
            return null;
        }
        JsonObject n = json.getAsJsonObject("note");
        return n.get("kind").getAsString().equals("unlocked") ? new Ui.Note.Unlocked(n.get("look").getAsString())
                : new Ui.Note.Applied(LookPick.Layer.valueOf(n.get("layer").getAsString()),
                Objects.requireNonNull(chosen(n.get("choice"))));
    }

    @Nullable
    private Ui.Box box() {
        if (!json.has("box")) {
            return null;
        }
        JsonObject b = json.getAsJsonObject("box");
        return b.has("look") ? new Ui.Box.Unlock(b.get("look").getAsString())
                : new Ui.Box.Trade(b.get("pigment").getAsLong());
    }

    /** @param gun the one shown where the picture says none */
    private Ui ui(@Nullable String gun) {
        return new Ui(tab(), gun() == null ? gun : gun(), chosen(json.get("preview")), hover(), note(), box(), "plain", "",
                false, false);
    }

    /**
     * What to do next in a screen that shows another state than the picture's; null once it shows the picture's, or
     * when nothing leads there ({@link #reached} tells which). Each is to have its answer from the server before the
     * next is asked for.
     */
    @Nullable
    public Step next(ScreenState s) {
        Ui now = s.ui();
        Ui want = ui(now.gun());
        if (now.box() != null) {
            // only what the note says was done is confirmed
            return Objects.equals(now.box(), want.box()) ? null : want.note() instanceof Ui.Note.Unlocked
                    ? press(s, Act.Kind.YES) : press(s, Act.Kind.NO);
        }
        if (!Objects.equals(now.gun(), want.gun())) {
            return now.tab() != Tab.GUNS ? press(s, Tab.GUNS.node()) : press(s, GunsPage.GUN + want.gun());
        }
        if (now.tab() != want.tab()) {
            return press(s, want.tab().node());
        }
        if (want.note() instanceof Ui.Note.Applied a && !a.equals(now.note())) {
            return a.choice().equals(now.preview()) ? press(s, LeftColumn.node(a.layer())) : preview(s, a.choice());
        }
        if (want.note() instanceof Ui.Note.Unlocked u && !u.equals(now.note())) {
            Chosen look = Chosen.look(u.look());
            return look.equals(now.preview()) ? press(s, Act.Kind.ASK_LOOK) : preview(s, look);
        }
        if (!Objects.equals(now.preview(), want.preview())) {
            return want.preview() == null ? press(s, Act.Kind.LEAVE_PREVIEW) : preview(s, want.preview());
        }
        int scroll = s.scene().clamp(scroll());
        if (s.scroll() != scroll) {
            return wheel(s, scroll);
        }
        // the page is not scrolled under a box
        if (want.box() instanceof Ui.Box.Unlock) {
            return press(s, Act.Kind.ASK_LOOK);
        }
        if (want.box() instanceof Ui.Box.Trade) {
            return press(s, Act.Kind.ASK_CREDITS);
        }
        if (!Objects.equals(now.hover(), want.hover())) {
            Node on = s.scene().node(want.hover());
            return on == null ? point(s) : new Step.Point(on.key(), on.x() + on.w() / 2, on.y() + on.h() / 2);
        }
        Node looked = s.looked();
        return looked != null && want.hover() == null ? point(s) : null;
    }

    /** Why the screen is not where the picture is; null when it is. */
    @Nullable
    public String reached(ScreenState s) {
        Ui want = ui(s.ui().gun());
        int scroll = s.scene().clamp(scroll());
        return !want.equals(s.ui()) ? s.ui() + ", not " + want
                : s.scroll() != scroll ? "scrolled to " + s.scroll() + ", not " + scroll : null;
    }

    @Nullable
    private static Step preview(ScreenState s, Chosen what) {
        Act act = Act.of(Act.Kind.PREVIEW, switch (what.kind()) {
            case LOOK -> what.look();
            case PLAIN -> LooksPage.PLAIN;
            case FAVORITES, UNLOCKED -> "?" + what.kind().name();
        });
        return press(s, act::equals);
    }

    @Nullable
    private static Step press(ScreenState s, Act.Kind kind) {
        return press(s, (Act a) -> a.kind() == kind);
    }

    @Nullable
    private static Step press(ScreenState s, Predicate<Act> does) {
        return s.scene().nodes().stream().filter(n -> does.test(n.act()) && n.enabled()).findFirst()
                .map(n -> press(s, n.key())).orElse(null);
    }

    /** Null when it is not there, or cannot be pressed. */
    @Nullable
    private static Step press(ScreenState s, String key) {
        Node n = s.scene().node(key);
        if (n == null || !n.enabled()) {
            return null;
        }
        int seen = n.moving() ? s.scene().into(n, s.scroll()) : s.scroll();
        if (seen != s.scroll()) {
            return wheel(s, seen);
        }
        return new Step.Press(key, n.x() + n.w() / 2, n.y() + n.h() / 2 - (n.moving() ? s.scroll() : 0));
    }

    private static Step wheel(ScreenState s, int to) {
        Op.Clip page = Objects.requireNonNull(s.scene().scroll()).clip();
        return new Step.Wheel((page.x0() + page.x1()) / 2, (page.y0() + page.y1()) / 2, (s.scroll() - to) / 24.0);
    }

    /** Somewhere with nothing under it. */
    @Nullable
    private static Step point(ScreenState s) {
        Scene scene = s.scene();
        for (int y = scene.height() - 1; y >= 0; y -= 2) {
            for (int x = 0; x < scene.width(); x += 2) {
                if (scene.at(x, y, s.scroll()) == null) {
                    return new Step.Point(null, x, y);
                }
            }
        }
        return null;
    }

    // --- whether it is the picture

    /**
     * Where the screen's scene is not the picture's state laid out in the game: every operation and every node, what is
     * scrolled out of view too.
     */
    public List<String> against(ScreenState s, Metrics font) {
        Facts facts = in(s.facts());
        Scene want = Pages.scene(facts, new Wrap(font), new Explained(facts), GunIndex.of(null, facts), ui(s.ui().gun()));
        return differences(want, s.scene());
    }

    /**
     * {@link #against(ScreenState, Metrics)} for what a draw gave. Of ten, which are the server's to say, only where
     * everything is: its buttons, and which of them is on the gun. It is the picture's gun where that takes the look.
     */
    public List<String> against(ResultState s, Metrics font) {
        Facts facts = in(s.facts());
        Wrap wrap = new Wrap(font);
        if (!page().equals("ten")) {
            return differences(ResultScenes.reveal(facts, wrap, got().get(0), gun()), s.scene());
        }
        List<String> out = new ArrayList<>();
        String gun = facts.table().on(s.shown().look(), gun()) ? gun() : s.gun();
        differences(out, "button", places(ResultScenes.ten(facts, wrap, got(), picked(), gun)), places(s.scene()));
        differ(out, "gun", gun, s.gun());
        differ(out, "on the gun", s.shown().look(), s.scene().stage() == null || s.scene().stage().pick() == null ? null
                : s.scene().stage().pick().look());
        return out;
    }

    private static List<String> places(Scene of) {
        return of.nodes().stream().map(n -> n.key() + " at " + n.x() + ", " + n.y() + ", " + n.w() + " by " + n.h())
                .toList();
    }

    /**
     * The picture's player on the game's client: in its language, window and words. With others on the server, and cans
     * not crafted, whatever the game has: that is what was approved, and what is left out for another reason shows.
     */
    private Facts in(Facts game) {
        return facts(game.language(), game.width(), game.height(), game.player(), game.view() == null ? 0
                : game.view().round(), game.words(), game.types(), false, false);
    }

    /**
     * The lines on items in the order of the picture of them, as they are to be for the player of the open screen: on a
     * gun drawn with a look their choices say, on one painted {@code painted}, on that one while it cannot be drawn
     * yet, on a gun nothing goes on, on a can, on a case of ten. Under the item's own name, which is left out.
     */
    public static List<List<List<Op.Run>>> tips(ScreenState s, Metrics font, String gun, String painted) {
        return tips(s.facts(), new Wrap(font), gun, painted, painted);
    }

    private static List<List<List<Op.Run>>> tips(Facts facts, Wrap wrap, String gun, String painted,
                                                 @Nullable String waited) {
        return List.of(Tips.gun(facts, wrap, gun, null, true), Tips.gun(facts, wrap, gun, painted, true),
                Tips.gun(facts, wrap, gun, waited, false), Tips.gun(facts, wrap, NO_GUN, null, true),
                Tips.can(facts, wrap, false), Tips.can(facts, wrap, true));
    }

    /** What every gun of the server is called on the screen. */
    public static Map<String, String> gunNames(ScreenState s) {
        Map<String, String> out = new TreeMap<>();
        s.facts().table().typeOf().keySet().forEach(g -> out.put(g, s.facts().words().gun(g)));
        return out;
    }

    /** What of the screen cannot be read as it is laid out ({@link Fits}); for whatever it shows. */
    public static List<String> problems(ScreenState s, Metrics font) {
        return Fits.problems(s.scene(), s.facts(), new Wrap(font));
    }

    public static List<String> problems(ResultState s, Metrics font) {
        return Fits.problems(s.scene(), s.facts(), new Wrap(font));
    }

    /** Where what was approved is not what the picture's own words give with this font: nothing, in the game too. */
    public List<String> asDrawn(Metrics font) {
        Scene scene = scene(font);
        if (scene == null) {
            throw new IllegalStateException(number + " is no scene");
        }
        int at = scene.clamp(scroll());
        List<Op> drawn = scene.drawn(at);
        if (scene.focus() != null) {
            drawn.addAll(scene.ring(Objects.requireNonNull(scene.node(scene.focus())), at));
        }
        List<Op> got = drawn.stream().map(o -> o instanceof Op.Button b ? new Op.Button(b.label(), b.x(), b.y(), b.w(),
                b.h(), b.face() == Op.Face.ON && b.node().equals(hover()) ? Op.Face.HOVER : b.face(), "") : o).toList();
        List<String> out = new ArrayList<>();
        differences(out, "", seen(ops()), got);
        return out;
    }

    /** Whether there is a scene to compare: not for the two that are texts only. */
    public boolean drawn() {
        return !page().equals("tips") && !page().equals("spray");
    }

    @Nullable
    private Scene scene(Metrics font) {
        Wrap wrap = new Wrap(font);
        Facts facts = facts();
        return switch (page()) {
            case "looks", "guns", "draw" -> Pages.scene(facts, wrap, new Explained(facts), GunIndex.of(null, facts),
                    ui(facts.firstGun(null)));
            case "reveal" -> ResultScenes.reveal(facts, wrap, got().get(0), gun());
            case "ten" -> ResultScenes.ten(facts, wrap, got(), picked(), gun());
            default -> null;
        };
    }

    /** The picture's player in the picture's own words and window. */
    Facts facts() {
        return facts(language(), width(), height(), UUID.fromString(server.json.get("player").getAsString()),
                server.json.get("round").getAsInt(), new Named(server, json),
                new ArrayList<>(server.json.getAsJsonObject("types").keySet()), false, false);
    }

    private Facts facts(String language, int width, int height, UUID player, int round, Words words, List<String> types,
                        boolean alone, boolean craft) {
        JsonObject p = player();
        UnlockWire.Config config = config();
        List<String> unlocked = strings(p.get("unlocked"));
        return new Facts(language, 0, width, height, player, new UnlockProjection.View(round, config, unlocked), config,
                new UnlockWire.Mine(Map.of(Wallet.CREDITS, p.get("credits").getAsLong(), Wallet.PIGMENT,
                        p.get("pigment").getAsLong()), Map.of("plain", p.get("pity").getAsInt()), unlocked),
                server.looks, server.rules, words, types, carried(), carried().isEmpty() ? null : carried().get(0),
                painted(), alone, craft);
    }

    // --- what a draw gave

    /** What the draw in the picture gave: one, or ten. */
    public List<Got> got() {
        List<Got> out = new ArrayList<>();
        if (page().equals("reveal")) {
            String look = json.get("look").getAsString();
            String result = json.get("result").getAsString();
            out.add(new Got(look, server.looks.grade(look), result.equals("new"), result.equals("pity"), Got.Placed.NONE, 0,
                    result.equals("can")));
        } else {
            for (JsonElement e : json.getAsJsonArray("pulls")) {
                JsonObject o = e.getAsJsonObject();
                String look = o.get("look").getAsString();
                out.add(new Got(look, server.looks.grade(look), o.get("fresh").getAsBoolean(), false, Got.Placed.NONE,
                        o.get("pigment").getAsLong(), false));
            }
        }
        return out;
    }

    /** Which of the ten is on the gun below. */
    public int picked() {
        return json.get("picked").getAsInt();
    }

    // --- comparing

    static List<String> differences(Scene want, Scene got) {
        List<String> out = new ArrayList<>();
        differ(out, "size", want.width() + "x" + want.height(), got.width() + "x" + got.height());
        differ(out, "scrolls", want.scroll(), got.scroll());
        differences(out, "under", want.under(), got.under());
        differences(out, "moving", want.moving(), got.moving());
        differences(out, "over", want.over(), got.over());
        differences(out, "node", want.nodes(), got.nodes());
        differ(out, "gun shown", staged(want), staged(got));
        differ(out, "focus at first", want.focus(), got.focus());
        return out;
    }

    /** The look the gun is drawn with in the picture; null for none. */
    @Nullable
    public String look(Metrics font) {
        return look(scene(font));
    }

    /** ... and on an open screen. */
    @Nullable
    public static String look(@Nullable Scene of) {
        return of == null || of.stage() == null || of.stage().pick() == null ? null : of.stage().pick().look();
    }

    /** The wear a look starts at on a gun and the finish's name are the server's own, and not in the pictures. */
    @Nullable
    private static String staged(Scene of) {
        Scene.Stage s = of.stage();
        return s == null ? null : s.gun() + " " + (s.pick() == null ? "as it is" : s.pick().look())
                + (s.painted() ? " painted" : "");
    }

    private static void differ(List<String> out, String what, @Nullable Object want, @Nullable Object got) {
        if (!Objects.equals(want, got)) {
            out.add(what + ": " + got + ", not " + want);
        }
    }

    /** Only the first one: those after it are mostly its doing. */
    private static void differences(List<String> out, String what, List<?> want, List<?> got) {
        for (int i = 0; i < Math.max(want.size(), got.size()); i++) {
            Object w = i < want.size() ? want.get(i) : null;
            Object g = i < got.size() ? got.get(i) : null;
            if (!Objects.equals(w, g)) {
                out.add(what + " " + i + " of " + want.size() + " (there are " + got.size() + "): " + g + ", not " + w);
                return;
            }
        }
    }

    /** What a picture drew of what scrolls, without what lies wholly outside: a scene leaves that out. */
    private static List<Op> seen(List<Op> ops) {
        List<Op> out = new ArrayList<>();
        Op.Clip clip = null;
        for (Op o : ops) {
            if (o instanceof Op.Clip c) {
                clip = c;
            } else if (o instanceof Op.Unclip) {
                clip = null;
            } else if (clip != null && (o.bottom() <= clip.y0() || o.top() >= clip.y1())) {
                continue;
            }
            out.add(o);
        }
        return out;
    }

    // --- reading

    private List<Op> ops() {
        List<Op> out = new ArrayList<>();
        json.getAsJsonArray("ops").forEach(e -> out.add(op(e.getAsJsonArray())));
        return out;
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

    private static List<String> strings(JsonElement a) {
        List<String> out = new ArrayList<>();
        a.getAsJsonArray().forEach(e -> out.add(e.getAsString()));
        return out;
    }

    @Nullable
    private static Chosen chosen(@Nullable JsonElement e) {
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

    /** The texts a picture was drawn with ({@code ui/text-<language>.json}); its guns and types have made-up names. */
    private static final class Named implements Words {
        private final JsonObject own;
        private final Supplier<JsonObject> english;
        private final JsonObject added;
        private final Map<String, String> file;
        private final boolean chinese;
        @Nullable
        private final JsonObject pools;

        Named(Server server, JsonObject picture) {
            String language = picture.get("lang").getAsString();
            pools = picture.getAsJsonObject("pools");
            own = server.read("text-" + language + ".json");
            english = () -> server.read("text-en_us.json").getAsJsonObject("say");
            added = server.read("text-new.json");
            file = file(language);
            chinese = language.equals("zh_cn");
        }

        /** The mod's own language file: what the pictures did not need. */
        private static Map<String, String> file(String language) {
            Map<String, String> out = new LinkedHashMap<>();
            try (var in = Approved.class.getResourceAsStream("/assets/taczspray/lang/" + language + ".json")) {
                if (in != null) {
                    JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject()
                            .entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return out;
        }

        @Nullable
        private String raw(String key) {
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
            JsonElement two = added.get(key);
            if (two != null) {
                JsonArray a = two.getAsJsonArray();
                return a.get(chinese && !a.get(0).isJsonNull() ? 0 : 1).getAsString();
            }
            s = file.get(key);
            JsonElement e = s == null ? english.get().get(key) : null;
            return e == null ? s : e.getAsString();
        }

        @Nullable
        private String of(String part, String key) {
            JsonElement e = own.getAsJsonObject(part).get(key);
            return e == null ? null : e.getAsString();
        }

        @Override
        public String modsButton() {
            return "Mods";
        }

        @Override
        public String say(String key, Object... args) {
            String s = raw(key);
            return s == null ? key : String.format(s, args);
        }

        @Override
        public String told(String key, List<UnlockOutcome.Arg> args) {
            return key;
        }

        @Override
        public String look(String look) {
            return Objects.requireNonNullElse(of("look", look), look);
        }

        @Override
        public String gun(String gun) {
            return Objects.requireNonNullElse(of("gun", gun), gun);
        }

        @Override
        public String type(String type) {
            return Objects.requireNonNullElse(of("type", type), type);
        }

        @Override
        public String series(String pool) {
            return pools == null ? pool : pools.getAsJsonObject(pool).get("name").getAsString();
        }
    }
}
