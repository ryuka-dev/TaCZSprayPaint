package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.FinishOffer;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Goes through the screens once with a made-up player on a made-up server, away from the thread that draws. The first
 * time any code runs its classes are loaded and its calls linked, a millisecond or two for each class behind a mod
 * loader; the screens have some sixty, which together held up the first frame of each page for longer than a frame may
 * take. Nothing it makes is kept, and it may run beside the screens themselves: they share nothing that changes but
 * {@link ScreenCounts}, which may miss a count of theirs meanwhile.
 */
public final class Rehearsal {
    private static final String GUN = "rehearsal:gun";
    private static final String BARE = "rehearsal:bare";
    private static final String OTHER = "rehearsal:other";
    private static final String BOUND = "bound";
    /** By grade, commonest first. */
    private static final List<String> LOOKS = List.of("one", "two", "three", "four", "five");
    /** One that is not had. */
    private static final String LOCKED = LOOKS.get(4);
    /** One that the gun looked at does not take. */
    private static final String ELSEWHERE = LOOKS.get(2);
    private static final List<String> TYPES = List.of("rifle", "pistol");
    /** The longest page has about as many nodes; more are not pressed. */
    private static final int MOST_PRESSES = 40;

    private Rehearsal() {
    }

    public static void run() {
        Metrics font = text -> text.length() * 6;
        Made player = new Made();
        // before the server has told anything of the player, and in a window too small for the wide layout
        walk(new ScreenState(player, font, ScreenState.Last.NONE), new Layers(font));
        player.told();
        ScreenState s = new ScreenState(player, font, ScreenState.Last.NONE);
        Layers layers = new Layers(font);
        for (Tab ignored : Tab.values()) {
            press(player, s, layers);
            s.turn(1, now());
        }
        results(player, font, layers);
        Wrap wrap = new Wrap(font);
        Tips.gun(player.facts(), wrap, GUN, null, true);
        Tips.gun(player.facts(), wrap, GUN, LOOKS.get(0), false);
        Tips.can(player.facts(), wrap, true);
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private static void walk(ScreenState s, Layers layers) {
        for (Tab ignored : Tab.values()) {
            for (Sweep.Way way : Sweep.Way.values()) {
                s.go(way, now());
            }
            s.page(1, now());
            s.wheel(-1, now());
            layers.of(s.drawn());
            s.turn(1, now());
        }
    }

    /** Presses what is on a page, each once, and what a box that comes up asks. */
    private static void press(Made player, ScreenState s, Layers layers) {
        List<String> keys = s.scene().nodes().stream().filter(n -> n.role() != Node.Role.TAB).map(Node::key)
                .limit(MOST_PRESSES).toList();
        Tab tab = s.ui().tab();
        keys.forEach(key -> press(player, s, layers, key, tab));
        if (tab == Tab.LOOKS) {
            // what comes after a preview: a look unlocked, one put on guns of which this one does not take it, and one
            // put on the gun
            for (String key : List.of(LooksPage.CELL + LOCKED, "stage:unlock", LooksPage.CELL + ELSEWHERE,
                    LeftColumn.node(LookPick.Layer.TYPE), LooksPage.CELL + LOOKS.get(1),
                    LeftColumn.node(LookPick.Layer.GUN))) {
                press(player, s, layers, key, tab);
            }
            Node cell = s.scene().node(LooksPage.CELL + LOOKS.get(0));
            if (cell != null) {
                s.edge(false, now());
                for (int k = 0; k < 2; k++) {
                    s.click(cell.x() + 1, cell.y() + 1, now());
                    layers.of(s.drawn());
                }
                s.star(now());
                s.edge(true, now());
            }
        }
        if (tab == Tab.GUNS) {
            s.search("bar", now());
            layers.of(s.drawn());
            s.search("", now());
        }
        s.back(now());
        layers.of(s.drawn());
    }

    private static void press(Made player, ScreenState s, Layers layers, String key, Tab tab) {
        Node n = s.scene().node(key);
        if (n == null) {
            return;
        }
        s.point(n.x() + 1, n.y() + 1 - (n.moving() ? s.scroll() : 0), now());
        s.focus(key, now());
        s.press(true, now());
        layers.of(s.drawn());
        box(player, s, layers);
        answer(player, s);
        if (s.ui().tab() != tab) {
            s.turn(tab.ordinal() - s.ui().tab().ordinal(), now());
        }
    }

    private static void box(Made player, ScreenState s, Layers layers) {
        if (s.ui().box() == null) {
            return;
        }
        s.digit(1, now());
        s.erase(now());
        for (String key : s.scene().nodes().stream().map(Node::key).toList()) {
            if (!key.equals(Dialogs.NO) && !key.equals(Dialogs.YES)) {
                s.focus(key, now());
                s.press(true, now());
            }
        }
        layers.of(s.drawn());
        s.focus(Dialogs.YES, now());
        s.press(true, now());
        answer(player, s);
        s.back(now());
    }

    private static void answer(Made player, ScreenState s) {
        UnlockWire.Request asked = player.asked;
        if (asked == null) {
            return;
        }
        s.update(now());
        player.asked = null;
        for (UnlockWire.Status status : List.of(UnlockWire.Status.LIMITED, UnlockWire.Status.REFUSED,
                UnlockWire.Status.DONE)) {
            boolean refused = status == UnlockWire.Status.REFUSED;
            s.ended(new Asking.Result(asked, new UnlockWire.Reply(asked.nonce(), status, refused ? Texts.NOTE_PRICE : "",
                    refused ? List.of(new UnlockOutcome.Num(1)) : List.of(), List.of())), now());
        }
    }

    /** One look got, and ten: turning over, then told of. */
    private static void results(Made player, Metrics font, Layers layers) {
        List<Got> got = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            int grade = i % LOOKS.size() + 1;
            got.add(new Got(i == 9 ? BOUND : LOOKS.get(grade - 1), grade, i % 2 == 0, i == 3,
                    Got.Placed.values()[i % Got.Placed.values().length], i % 2 == 0 ? 0 : 10, i == 5));
        }
        layers.of(ResultScenes.turning(player.facts(), new Wrap(font), got, 5).drawn(0));
        // the first moments they are pressed in do nothing
        long since = now() - ScreenState.GUARD;
        for (ResultState s : List.of(ResultState.reveal(player, font, got.get(0), null, since),
                ResultState.ten(player, font, got, null, since))) {
            for (String key : s.scene().nodes().stream().map(Node::key).toList()) {
                s.focus(key);
                s.press(true, now());
                s.update();
                layers.of(s.drawn());
            }
            s.go(Sweep.Way.NEXT);
        }
        UnlockPools.Entry plain = player.facts().rules().pools().plain();
        UnlockReel.of(plain == null ? null : plain.pool(), LOOKS.get(0), 1, () -> 0.5);
    }

    /** A player who has some of everything, carries two guns, and whose server does whatever is asked. */
    private static final class Made implements Host, Words {
        private static final UUID PLAYER = new UUID(0, 1);

        private final LookTable table;
        private final Rules rules;
        private Facts now;
        @Nullable
        private UnlockWire.Request asked;

        Made() {
            Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
            for (String look : LOOKS) {
                looks.put(look, new LookTable.Entry(look.equals(ELSEWHERE) ? Set.of(OTHER) : Set.of(GUN, OTHER),
                        false, LOOKS.indexOf(look) + 1, 0, Map.of()));
            }
            looks.put(BOUND, new LookTable.Entry(Set.of(OTHER), true, 5, 0, Map.of()));
            table = new LookTable(Map.of(GUN, TYPES.get(0), OTHER, TYPES.get(1)), looks);
            FinishOffer offer = new FinishOffer(finishes(looks), Map.of(), Map.of("few", new Series("few",
                    Map.of("*", "Few"), Set.copyOf(LOOKS.subList(0, 2)), null, new Series.Prices(10, 100))),
                    new FinishOffer.Plain(FinishTable.Pool.ALL, null));
            rules = new Rules(UnlockRules.DEFAULT, UnlockPools.build(offer, UnlockRules.DEFAULT, problem -> { }));
            now = new Facts("en_us", 0, Facts.LEAST_WIDTH, Facts.LEAST_HEIGHT, PLAYER, null, UnlockWire.Config.NONE,
                    null, table, rules, this, TYPES, List.of(GUN, BARE), GUN, Map.of(), false, false);
        }

        private static FinishTable finishes(Map<String, LookTable.Entry> looks) {
            JsonObject json = new JsonObject();
            json.addProperty("v", 1);
            JsonArray grades = new JsonArray();
            LOOKS.forEach(l -> grades.add(1));
            json.add("grades", grades);
            JsonArray bands = new JsonArray();
            for (int i = 1; i <= 5; i++) {
                JsonObject band = new JsonObject();
                band.addProperty("upper", i == 5 ? 1 : i / 5.0);
                band.addProperty("weight", 1);
                bands.add(band);
            }
            json.add("bands", bands);
            JsonArray finishes = new JsonArray();
            looks.forEach((look, e) -> e.guns().forEach(gun -> {
                JsonObject f = new JsonObject();
                f.addProperty("id", gun.substring(gun.indexOf(':') + 1) + "_" + look);
                f.addProperty("gun", gun);
                f.addProperty("look", look);
                f.addProperty("grade", e.grade());
                f.addProperty("wear_min", 0);
                f.addProperty("wear_max", 1);
                finishes.add(f);
            }));
            json.add("finishes", finishes);
            return FinishTable.parse(json);
        }

        /** What the server tells of the player comes, and the window is of the usual size. */
        void told() {
            // half of the looks, so that there is something to unlock
            List<String> has = LOOKS.subList(0, 3);
            now = with(480, 270, new UnlockWire.Config(List.of(LOOKS.get(1)), Map.of(GUN,
                    Chosen.look(BOUND).choice()), Map.of(TYPES.get(0),
                    Chosen.FAVORITES.choice()), Chosen.UNLOCKED.choice()), new UnlockWire.Mine(
                    Map.of(Wallet.CREDITS, 5000L, Wallet.PIGMENT, 5000L), Map.of(), has));
        }

        private Facts with(int width, int height, UnlockWire.Config config, UnlockWire.Mine mine) {
            return new Facts(now.language(), now.reloads(), width, height, PLAYER, new UnlockProjection.View(0, config,
                    mine.unlocked()), config, mine, table, rules, this, TYPES, now.carried(), now.held(),
                    Map.of(OTHER, LOOKS.get(0)), false, true);
        }

        @Override
        public Facts facts() {
            return now;
        }

        @Override
        public boolean asking() {
            return asked != null;
        }

        @Override
        public boolean slow() {
            return true;
        }

        private void config(UnlockWire.Config config) {
            if (now.mine() != null) {
                now = with(now.width(), now.height(), config, now.mine());
            }
        }

        @Override
        public void choose(UnlockWire.Layer layer, @Nullable String key, @Nullable Chosen choice) {
            config(Wishes.with(now.config(), layer, key, choice == null ? null : choice.choice()));
        }

        @Override
        public void favorite(String look, boolean on) {
            config(new UnlockWire.Config(on ? List.of(look) : List.of(), now.config().guns(), now.config().types(),
                    now.config().fallback()));
        }

        @Override
        public void reroll() {
        }

        @Override
        public void draw(String pool, boolean ten, long seen) {
            asked = new UnlockWire.Draw(1, ten, pool, seen);
        }

        @Override
        public void exchangePattern(String look, long seen) {
            asked = new UnlockWire.ExchangePattern(1, look, seen);
        }

        @Override
        public void exchangeCredits(long pigment, long seen) {
            asked = new UnlockWire.ExchangeCredits(1, pigment, seen);
        }

        // --- what things are called: as long as such texts are, so that they are broken into lines

        @Override
        public String modsButton() {
            return "Mods";
        }

        @Override
        public String say(String key, Object... args) {
            return "What this says is " + args.length;
        }

        @Override
        public String look(String look) {
            return look;
        }

        @Override
        public String gun(String gun) {
            return gun;
        }

        @Override
        public String type(String type) {
            return type;
        }

        @Override
        public String series(String pool) {
            return pool;
        }

        @Override
        public String told(String key, List<UnlockOutcome.Arg> args) {
            return say(key, args.toArray());
        }
    }
}
