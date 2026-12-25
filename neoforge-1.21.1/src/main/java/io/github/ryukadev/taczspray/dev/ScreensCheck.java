package io.github.ryukadev.taczspray.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.client.ComposeQueue;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.UnlockResultScreen;
import io.github.ryukadev.taczspray.client.ui.Approved;
import io.github.ryukadev.taczspray.client.ui.Got;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.Rules;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The screens as the approved pictures have them, off unless the game is started with
 * {@code -Dtaczspray.dev.screens=<which>} ({@code selftest.sh <version> screens}): for each picture the player is made
 * to be the one in it, the screen opened and gone through with the mouse to where the picture is, and what it then
 * shows held to the picture, exactly ({@link Approved}); and photographed. A picture that is not come to has failed, and
 * so has one asked for that this cannot show. What a draw gives is the server's to say and is drawn here in earnest:
 * from a series of one look it can be nothing else; ten are ten others each time, and held to the picture only in where
 * everything is.
 *
 * <p>Which: numbers of pictures, by commas, each as it was approved; with {@code @<window>}, {@code @<language>} or
 * {@code @unicode} after it in another window (480, 427 or 320 wide), language or font, where there is no picture to
 * hold it to but the picture's state laid out so, and what goes for all: nothing outside the window, nothing on
 * anything else. {@code all} and {@code batch} are several ({@link #several}). Not part of the mod's behaviour.
 */
public final class ScreensCheck extends ScreenScript {
    public static final String PROPERTY = "taczspray.dev.screens";
    /** The folder of the pictures ({@code common/src/test/resources/ui}): they do not ship. */
    private static final String PICTURES = "taczspray.dev.screens.pictures";
    /** Where the photographs go. */
    private static final String OUT = "taczspray.dev.screens.out";
    private static final int SCALE = 2;
    private static final Map<Integer, int[]> WINDOWS = Map.of(480, new int[]{960, 540}, 427, new int[]{854, 480},
            320, new int[]{640, 480});

    /** One of each kind of page, note and box, those with the longest texts. */
    private static final List<String> SOME = List.of("01", "02", "04", "05", "07", "08", "24", "26", "27", "28", "29",
            "36");

    /** A picture to be made: where it differs from the approved one, that is what it is made in. */
    private record Shot(Approved of, int width, String language, boolean unicode) {
        static Shot parse(Approved.Server pictures, String text) {
            String[] parts = text.split("@");
            Approved of = pictures.picture(parts[0]);
            int width = of.width();
            String language = of.language();
            boolean unicode = false;
            for (String p : Arrays.asList(parts).subList(1, parts.length)) {
                if (p.equals("unicode")) {
                    unicode = true;
                } else if (p.matches("\\d+")) {
                    width = Integer.parseInt(p);
                } else {
                    language = p;
                }
            }
            if (!WINDOWS.containsKey(width)) {
                throw new IllegalArgumentException("no window for a width of " + width);
            }
            return new Shot(of, width, language, unicode);
        }

        boolean asApproved() {
            return width == of.width() && language.equals(of.language()) && !unicode;
        }

        String name() {
            return of.number() + "-" + language + "-" + width + (unicode ? "-unicode" : "");
        }
    }

    /** Of the pictures that go on the first gun: its type, the look set for that and the one it is painted with. */
    private static final String TYPE = "rifle";
    private static final String SET = "waves";
    private static final String PAINTED = "sakura";
    /** Ticks a reel may take to stop and tell what it was. */
    private static final int REEL = 400;
    /** Draws after which the next gives a high grade for sure, with the pictures' rules. */
    private static final int DUE = 89;

    private final Set<Path> written = new HashSet<>();
    private final Path out = Path.of(System.getProperty(OUT, "screenshots/taczspray-screens"));
    private Map<String, String> gunNames = Map.of();
    private String namesIn = "";

    private ScreensCheck() {
        super("screens", 40);
    }

    public static boolean enabled() {
        return !System.getProperty(PROPERTY, "").isEmpty();
    }

    public static void begin() {
        new ScreensCheck().start();
    }

    @Override
    protected void run() throws Exception {
        if (!unlockMode()) {
            return;
        }
        Approved.Server pictures = new Approved.Server(Path.of(System.getProperty(PICTURES)));
        List<Shot> shots = new ArrayList<>();
        for (String s : System.getProperty(PROPERTY).split(",")) {
            for (String each : several(pictures, s)) {
                shots.add(Shot.parse(pictures, each));
            }
        }
        List<String> other = on(() -> {
            RulesWire.Rules rules = ClientUnlocks.rules();
            return pictures.against(ClientUnlocks.projection().table(), rules == null ? null
                    : new Rules(rules.rules(), rules.pools()));
        });
        other.forEach(line -> log("not the pictures' server: {}", line));
        checks.check("the server is as the pictures' is", other.isEmpty(), other.size() + " differences");
        String language = on(DevWindow::language);
        int done = 0;
        for (Shot s : shots) {
            try {
                one(s);
            } catch (RuntimeException e) {
                log("{}: {}", s.name(), e.toString());
                checks.check(s.name() + ": made", false, e);
            }
            log("{} of {}", ++done, shots.size());
        }
        for (Path file : written) {
            Files.deleteIfExists(file);
        }
        act(() -> {
            mc.setScreen(null);
            DevWindow.unicodeFont(false);
            DevWindow.language(language);
        });
        checks.check("the mouse was left alone", !on(mouse::moved), "a hand on it makes other pictures");
    }

    /**
     * {@code all}: every picture, as approved. {@code batch}: those, and then what was not approved but is to be seen
     * once: the Chinese ones in the other window, some in three languages and both windows and in German in the
     * narrowest, the Chinese ones with the other font.
     */
    private static List<String> several(Approved.Server pictures, String s) {
        String how = s.contains("@") ? s.substring(s.indexOf('@')) : "";
        String which = s.substring(0, s.length() - how.length());
        List<String> out = new ArrayList<>();
        if (which.equals("all") || which.equals("batch")) {
            // what the key says in the other mode is seen in a world of that mode, by the check of the keys
            pictures.numbers().stream().filter(n -> !pictures.picture(n).page().equals("spray"))
                    .forEach(n -> out.add(n + how));
        } else {
            out.add(s);
        }
        if (which.equals("batch")) {
            List<String> chinese = pictures.numbers().stream().filter(n -> pictures.picture(n).drawn()
                    && pictures.picture(n).language().equals("zh_cn")).toList();
            chinese.forEach(n -> out.add(n + "@" + (pictures.picture(n).width() == 480 ? 427 : 480)));
            for (String language : List.of("en_us", "de_de", "ru_ru")) {
                for (int width : new int[]{480, 427}) {
                    SOME.forEach(n -> out.add(n + "@" + width + "@" + language));
                }
            }
            SOME.forEach(n -> out.add(n + "@320@de_de"));
            SOME.forEach(n -> out.add(n + "@427@zh_cn@unicode"));
        }
        return out;
    }

    private void one(Shot s) throws Exception {
        String title = s.name() + " " + s.of().title();
        int[] window = WINDOWS.get(s.width());
        act(() -> {
            mc.setScreen(null);
            DevWindow.unicodeFont(s.unicode());
            if (!DevWindow.language().equals(s.language())) {
                DevWindow.language(s.language());
            }
            DevWindow.size(window[0], window[1], SCALE);
        });
        switch (s.of().page()) {
            case "reveal", "ten" -> {
                gave(s, title);
                return;
            }
            case "tips" -> {
                tips(s, title);
                return;
            }
            case "spray" -> {
                checks.check(title + ": come to", false, "in a world of spray mode only: the check of the keys");
                return;
            }
            default -> {
            }
        }
        forgetSeries();
        var uuid = on(() -> mc.player.getUUID());
        player(r -> s.of().before(uuid), s.of().carried(), s.of().painted());
        open();
        names(s.language());
        String not = go(s.of());
        if (!checks.check(title + ": come to", not == null, not == null ? "" : not)) {
            photograph(out.resolve(s.name() + "-instead.png"));
            return;
        }
        boolean there = pictures();
        List<String> differ = on(() -> s.of().against(shown().state(), mc.font::width));
        report(title + ": laid out as the picture's state is", differ);
        if (s.asApproved()) {
            report(title + ": as approved, in the game's font", on(() -> s.of().asDrawn(mc.font::width)));
        }
        report(title + ": nothing outside, nothing on anything else",
                on(() -> Approved.problems(shown().state(), mc.font::width)));
        checks.check(title + ": its pictures are there", there, "still waited for");
        ticks(2);
        photograph(out.resolve(s.name() + ".png"));
    }

    // --- what a draw gave

    private void gave(Shot s, String title) throws Exception {
        Approved of = s.of();
        Got first = of.got().get(0);
        boolean ten = of.page().equals("ten");
        String pool = ten ? UnlockPool.PLAIN : seriesOf(first.look());
        var uuid = on(() -> mc.player.getUUID());
        player(r -> first.pity() && !ten ? of.before(uuid).withPity(pool, DUE) : of.before(uuid), of.carried(),
                of.painted());
        if (first.can()) {
            can(CanLabel.ofSeries(pool.substring(UnlockPool.seriesKey("").length())), of.carried().size());
        } else {
            open();
            names(s.language());
            click("tab:draw");
            click("pool:" + pool);
            click(ten ? "draw:ten" : "draw:one");
        }
        boolean told = until(() -> mc.screen instanceof UnlockResultScreen r && r.state() != null, REEL);
        if (!checks.check(title + ": come to", told, told ? "" : "open is " + on(() -> mc.screen))) {
            photograph(out.resolve(s.name() + "-instead.png"));
            return;
        }
        ticks(AFTER_PRESS);
        if (ten) {
            act(() -> click(((UnlockResultScreen) mc.screen).scene().node("pull:" + of.picked()), 0));
            ticks(AFTER_PRESS);
        }
        // nothing pointed at
        act(() -> mouse.move(0, 0));
        ticks(2);
        boolean there = pictures();
        report(title + ": laid out as the picture's state is", on(() -> of.against(
                ((UnlockResultScreen) mc.screen).state(), mc.font::width)));
        if (s.asApproved()) {
            report(title + ": as approved, in the game's font", on(() -> of.asDrawn(mc.font::width)));
        }
        report(title + ": nothing outside, nothing on anything else", on(() -> Approved.problems(
                ((UnlockResultScreen) mc.screen).state(), mc.font::width)));
        checks.check(title + ": its pictures are there", there, "still waited for");
        photograph(out.resolve(s.name() + ".png"));
        act(() -> mc.setScreen(null));
    }

    /** The key of a series that has this look alone, which the server has from now on: a pack's owner writes such a file. */
    private String seriesOf(String look) throws Exception {
        String id = "only_" + look;
        String key = UnlockPool.seriesKey(id);
        Path file = FinishTables.folder().resolve("series").resolve(id + ".json");
        if (written.add(file)) {
            JsonObject json = new JsonObject();
            json.addProperty("v", 1);
            json.addProperty("name", "Only " + look);
            JsonArray looks = new JsonArray();
            looks.add(look);
            json.add("looks", looks);
            JsonObject price = new JsonObject();
            price.addProperty("price", 140);
            price.addProperty("ten_price", 1400);
            json.add("credits", price);
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        } else if (on(() -> ClientUnlocks.rules().pools().all().containsKey(key))) {
            return key;
        }
        reload();
        if (!until(() -> ClientUnlocks.rules() != null && ClientUnlocks.rules().pools().all().containsKey(key), REEL)) {
            throw new IllegalStateException("the client knows no pool " + key + ": " + on(() -> ClientUnlocks.rules()
                    .pools().all().keySet()));
        }
        return key;
    }

    private void reload() throws Exception {
        server(p -> {
            p.server.getCommands().performPrefixedCommand(p.server.createCommandSourceStack(), "reload");
            return null;
        });
    }

    /** Takes the series away again: the draw pages have two pools to choose from. */
    private void forgetSeries() throws Exception {
        if (written.isEmpty()) {
            return;
        }
        for (Path file : written) {
            Files.deleteIfExists(file);
        }
        written.clear();
        reload();
        if (!until(() -> ClientUnlocks.rules().pools().all().keySet().stream().noneMatch(k -> k.contains("only_")),
                REEL)) {
            throw new IllegalStateException("the client still has the pools " + on(() -> ClientUnlocks.rules().pools()
                    .all().keySet()));
        }
    }

    /** Uses a can up, in the hand and beside the guns. */
    private void can(CanLabel label, int slot) throws Exception {
        act(() -> mc.player.getInventory().selected = slot);
        if (!waitServer(slot)) {
            throw new IllegalStateException("the server does not have slot " + slot + " in hand");
        }
        server(p -> {
            ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
            label.writeTo(can);
            p.setItemInHand(InteractionHand.MAIN_HAND, can);
            can.getItem().finishUsingItem(can, p.level(), p);
            return null;
        });
    }

    private boolean waitServer(int slot) throws Exception {
        for (int k = 0; k < 100; k++) {
            ticks(1);
            if (server(p -> p.getInventory().selected) == slot) {
                return true;
            }
        }
        return false;
    }

    // --- the lines on items

    private void tips(Shot s, String title) throws Exception {
        Approved of = s.of();
        String gun = of.carried().get(0);
        var uuid = on(() -> mc.player.getUUID());
        player(r -> of.before(uuid).withType(TYPE, new UnlockRecord.Look(SET)).withGun(gun, null), of.carried(), Map.of());
        open();
        names(s.language());
        List<List<List<Op.Run>>> want = on(() -> Approved.tips(shown().state(), mc.font::width, gun, PAINTED));
        act(() -> mc.setScreen(null));
        pictures();
        ItemStack painted = server(p -> painted(gun, 0.2));
        lines(title + ", on a gun drawn as its type is set", want.get(0), () -> mc.player.getInventory().getItem(0));
        lines(title + ", on a painted gun", want.get(1), () -> painted);
        // one that is being made: another wear than any gun here has, asked for now
        ItemStack waited = server(p -> painted(gun, 0.8));
        lines(title + ", on a gun whose finish is being made", want.get(2), () -> {
            FinishTextures.instance().want(waited, Holder.NONE, ComposeQueue.Rank.SCREEN);
            return waited;
        });
        // on a gun nothing goes on: there is none here. The check of guns of other packs has one
        lines(title + ", on a can", want.get(4), () -> new ItemStack(ModItems.SPRAY_CAN.get()));
        lines(title + ", on a case", want.get(5), () -> new ItemStack(ModItems.SPRAY_CASE.get()));
        act(() -> mc.setScreen(new InventoryScreen(mc.player)));
        ticks(2);
        act(() -> {
            var screen = (AbstractContainerScreen<?>) mc.screen;
            Slot slot = screen.getMenu().slots.stream().filter(x -> x.container == mc.player.getInventory()
                    && x.getContainerSlot() == 0).findFirst().orElseThrow();
            mouse.move(screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8);
        });
        ticks(3);
        photograph(out.resolve(s.name() + ".png"));
        act(() -> mc.setScreen(null));
    }

    private static ItemStack painted(String gun, double wear) {
        ItemStack stack = DevGuns.make(gun);
        FinishTag.write(FinishTables.current().roll(gun, FinishTable.Pool.of(PAINTED), () -> wear).orElseThrow(), stack);
        return stack;
    }

    /** The item's lines have these among them, one after another, in these colours. */
    private void lines(String what, List<List<Op.Run>> want, Supplier<ItemStack> of) throws Exception {
        List<List<Op.Run>> got = on(() -> of.get().getTooltipLines(Item.TooltipContext.of(mc.level), mc.player,
                TooltipFlag.NORMAL).stream()
                .map(ScreensCheck::runs).toList());
        checks.check(what, !want.isEmpty() && Collections.indexOfSubList(got, want) == 1, got + ", not " + want);
    }

    private static List<Op.Run> runs(Component line) {
        List<Op.Run> out = new ArrayList<>();
        line.visit((style, text) -> {
            if (!text.isEmpty()) {
                out.add(new Op.Run(text, style.getColor() == null ? 0xFFFFFF : style.getColor().getValue()));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    private void report(String what, List<String> wrong) {
        wrong.stream().limit(5).forEach(line -> log("{}: {}", what, line));
        checks.check(what, wrong.isEmpty(), wrong.isEmpty() ? "" : wrong.size() + ", first: " + wrong.get(0));
    }

    /** The guns' names are the gun pack's, not the mod's: they are to be of the language set too. */
    private void names(String language) throws Exception {
        if (language.equals(namesIn)) {
            return;
        }
        Map<String, String> now = on(() -> Approved.gunNames(shown().state()));
        if (!namesIn.isEmpty()) {
            Map<String, String> before = gunNames;
            long changed = now.entrySet().stream().filter(e -> !e.getValue().equals(before.get(e.getKey()))).count();
            checks.check("guns are named in " + language + ", not in " + namesIn, changed > 0,
                    changed + " of " + now.size() + " names are others");
        }
        gunNames = now;
        namesIn = language;
    }
}
