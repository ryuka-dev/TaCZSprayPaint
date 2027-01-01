package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.UnlockResultScreen;
import io.github.ryukadev.taczspray.client.ui.Approved;
import io.github.ryukadev.taczspray.client.ui.Got;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.Rules;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.HttpUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.GameType;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.lwjgl.glfw.GLFW;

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
 * anything else or so near it that both read as one. {@code all} and {@code batch} are several ({@link #several}).
 * Not part of the mod's behaviour.
 */
public final class ScreensCheck extends ScreenScript {
    public static final String PROPERTY = "taczspray.dev.screens";
    /** Where the photographs go. */
    private static final String OUT = "taczspray.dev.screens.out";
    private static final int SCALE = 2;
    /** How many times as large the window and the GUI scale are than the pictures compared with: the same page, sharper. */
    private static final int TIMES = Math.max(1, Math.min(4, Integer.getInteger("taczspray.dev.screens.times", 1)));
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
            return asPictured() && width == of.width() && language.equals(of.language()) && !unicode;
        }

        String name() {
            return of.number() + "-" + language + "-" + width + (unicode ? "-unicode" : "");
        }
    }

    /** Of the pictures that go on the first gun: its type, the look set for that and the one it is painted with. */
    private static final String TYPE = "rifle";
    private static final String SET = "waves";
    private static final String PAINTED = "sakura";
    /** Guns that come with parts, among them. Asked for as {@code gun:<id>}. */
    private static final List<String> OWN_PARTS = List.of("tacz:svd", "tacz:uzi");
    private static final String GUN = "gun:";
    /** What else scrolls past on the reel of one look: of grades below the ones the pictures give. */
    private static final List<String> BESIDE = List.of("sakura", "rust", "celadon");
    /** ... which come less often than it, so that it is had after a few draws. */
    private static final int[] GRADES = {20, 20, 100, 100, 100};
    private static final int DRAWS = 20;
    /** Draws after which the next gives a high grade for sure, with the pictures' rules. */
    private static final int DUE = 89;

    /** A gun and a look on it whose paint is one hue, with nothing that moves over it, to tell from how the gun is lit. */
    private static final String LIT_GUN = "tacz:ak47";
    private static final String LIT_LOOK = "hexgrid";
    /** How bright that paint is in the approved pictures, of 255; and how much another light may make it. */
    private static final double LIT = 119;
    private static final double LIT_MARGIN = 0.12;
    /** Less of it than this, in the screen's own pixels, is no gun in the round. */
    private static final int LIT_LEAST = 300;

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
    protected void check() throws Exception {
        if (!unlockMode()) {
            return;
        }
        // the pictures are of a server with others on it: in a world of one's own there is less to say
        act(() -> mc.getSingleplayerServer().publishServer(GameType.CREATIVE, true, HttpUtil.getAvailablePort()));
        checks.check("the world is open to others", on(() -> mc.getSingleplayerServer().isPublished()), "it is not");
        Approved.Server pictures = approved();
        List<Shot> shots = new ArrayList<>();
        List<String> guns = new ArrayList<>();
        for (String s : System.getProperty(PROPERTY).split(",")) {
            for (String each : several(pictures, s)) {
                if (each.startsWith(GUN)) {
                    guns.add(each.substring(GUN.length()));
                } else {
                    shots.add(Shot.parse(pictures, each));
                }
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
            made(s.name(), () -> one(s));
            log("{} of {}", ++done, shots.size());
        }
        for (String gun : guns) {
            made(gun, () -> ownParts(pictures, gun));
        }
        act(() -> {
            mc.setScreen(null);
            DevWindow.unicodeFont(false);
            DevWindow.language(language);
        });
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
        if (which.equals("all")) {
            OWN_PARTS.forEach(g -> out.add(GUN + g));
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

    private interface Making {
        void run() throws Exception;
    }

    /** One that goes wrong does not keep the others from being made. */
    private void made(String name, Making one) throws Exception {
        try {
            one.run();
        } catch (RuntimeException e) {
            log("{}: {}", name, e.toString());
            checks.check(name + ": made", false, e);
        }
    }

    /** No approved picture: a gun nobody carries chosen among the guns, on the stage with the parts it comes with. */
    private void ownParts(Approved.Server pictures, String gun) throws Exception {
        if (!DevGuns.exists(gun)) {
            log("{}: this TaCZ has none", gun);
            return;
        }
        Approved of = pictures.picture("01");
        var uuid = on(() -> mc.player.getUUID());
        act(() -> {
            mc.setScreen(null);
            DevWindow.unicodeFont(false);
            if (!DevWindow.language().equals("zh_cn")) {
                DevWindow.language("zh_cn");
            }
            DevWindow.size(960 * TIMES, 540 * TIMES, SCALE * TIMES);
        });
        forgetSeries();
        player(r -> of.before(uuid), of.carried(), Map.of());
        open();
        click("tab:guns");
        focus("gun:" + gun);
        ticks(AFTER_PRESS);
        act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
        ticks(AFTER_PRESS);
        checks.check(gun + " chosen among the guns", on(() -> gun.equals(shown().state().last().gun())),
                on(() -> shown().state().last()));
        boolean there = pictures();
        checks.check(gun + ": its pictures are there", there, there ? "" : "still waited for");
        photograph(out.resolve("gun-" + gun.substring(gun.indexOf(':') + 1) + ".png"));
        act(() -> mc.setScreen(null));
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
            DevWindow.size(window[0] * TIMES, window[1] * TIMES, SCALE * TIMES);
            // the larger ones are to be shown to people: nothing of the chat and the hotbar behind the screen
            mc.options.hideGui = TIMES > 1;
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
        String drawn = on(() -> Approved.look(shown().scene()));
        String approved = on(() -> s.of().look(mc.font::width));
        if (!Objects.equals(drawn, approved)) {
            log("{}: the gun is drawn with {}, in the picture with {}: what comes of a random choice goes by the player's "
                    + "own id", title, drawn, approved);
        }
        if (s.asApproved()) {
            report(title + ": as approved, in the game's font", on(() -> s.of().asDrawn(mc.font::width)));
        }
        report(title + ": nothing outside, nothing on or too near anything else",
                on(() -> Approved.problems(shown().state(), mc.font::width)));
        checks.check(title + ": its pictures are there", there, there ? "" : "still waited for");
        ticks(2);
        photograph(out.resolve(s.name() + ".png"));
        if (LIT_LOOK.equals(drawn) && on(() -> LIT_GUN.equals(shown().state().last().gun()))) {
            lit(title);
        }
    }

    /** The gun is lit as in the pictures: from the side it is seen from, and not from behind or above. */
    private void lit(String title) throws Exception {
        double[] paint = on(() -> paint((Op.Gun) shown().scene().under().stream().filter(Op.Gun.class::isInstance)
                .findFirst().orElseThrow()));
        checks.check(title + ": the gun is as bright as approved", paint[0] >= LIT_LEAST
                        && Math.abs(paint[1] - LIT) <= LIT * LIT_MARGIN,
                String.format(Locale.ROOT, "%.0f, approved is %.0f; of %.0f pixels", paint[1], LIT, paint[0]));
    }

    /** How much there is of the look's hue where the gun is drawn, in the screen's own pixels, and how bright. */
    private double[] paint(Op.Gun at) {
        double scale = mc.getWindow().getGuiScale();
        long n = 0;
        long sum = 0;
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int right = Math.min(image.getWidth(), (int) (at.x1() * scale));
            int bottom = Math.min(image.getHeight(), (int) (at.y1() * scale));
            for (int y = (int) (at.y0() * scale); y < bottom; y++) {
                for (int x = (int) (at.x0() * scale); x < right; x++) {
                    int abgr = image.getPixelRGBA(x, y);
                    int r = abgr & 0xFF;
                    int g = abgr >> 8 & 0xFF;
                    int b = abgr >> 16 & 0xFF;
                    if (g > 25 && g > 1.6 * r && b > 1.4 * r) {
                        n++;
                        sum += Math.max(g, b);
                    }
                }
            }
        }
        return new double[]{n / (scale * scale), n == 0 ? 0 : (double) sum / n};
    }

    // --- what a draw gave

    private void gave(Shot s, String title) throws Exception {
        Approved of = s.of();
        Got first = of.got().get(0);
        boolean ten = of.page().equals("ten");
        List<String> looks = new ArrayList<>(BESIDE);
        looks.add(first.look());
        String pool = ten ? UnlockPool.PLAIN : series(first.look(), looks, GRADES);
        var uuid = on(() -> mc.player.getUUID());
        String not = "";
        // which look is the server's to say: drawn again until it is the picture's
        for (int k = 0; k < DRAWS && not != null; k++) {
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
            if (!until(() -> mc.screen instanceof UnlockResultScreen r && r.state() != null, REEL)) {
                not = "open is " + on(() -> mc.screen);
                break;
            }
            String look = on(() -> ((UnlockResultScreen) mc.screen).state().shown().look());
            not = ten || look.equals(first.look()) ? null : look + " again and again";
        }
        if (!checks.check(title + ": come to", not == null, not == null ? "" : not)) {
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
        report(title + ": nothing outside, nothing on or too near anything else", on(() -> Approved.problems(
                ((UnlockResultScreen) mc.screen).state(), mc.font::width)));
        checks.check(title + ": its pictures are there", there, there ? "" : "still waited for");
        photograph(out.resolve(s.name() + ".png"));
        act(() -> mc.setScreen(null));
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
        server(p -> {
            // in creative mode the inventory would be the other screen, with what there is of everything
            p.setGameMode(GameType.SURVIVAL);
            p.getInventory().setItem(9, painted(gun, 0.2));
            p.getInventory().setItem(10, painted(gun, 0.8));
            p.getInventory().setItem(11, new ItemStack(ModItems.SPRAY_CAN.get()));
            p.getInventory().setItem(12, new ItemStack(ModItems.SPRAY_CASE.get()));
            p.inventoryMenu.broadcastChanges();
            return null;
        });
        until(() -> !mc.gameMode.hasInfiniteItems() && mc.player.getInventory().getItem(12).is(ModItems.SPRAY_CASE.get()),
                PATIENCE);
        // one that is being made: let go of and asked for right then
        Runnable making = () -> {
            Finish finish = FinishTextures.finishOf(mc.player.getInventory().getItem(10), Holder.NONE);
            FinishTextures.instance().letGo(finish.id());
            FinishTextures.instance().aheadOnStage(finish);
        };
        act(() -> mc.setScreen(new InventoryScreen(mc.player)));
        ticks(2);
        tip(s, title + ", on a gun drawn as its type is set", 0, want.get(0), 1, () -> { });
        tip(s, title + ", on a painted gun", 9, want.get(1), 2, () -> { });
        tip(s, title + ", on a gun whose finish is being made", 10, want.get(2), 3, making);
        // on a gun nothing goes on: there is none here. The check of guns of other packs has one
        tip(s, title + ", on a can", 11, want.get(4), 4, () -> { });
        tip(s, title + ", on a case", 12, want.get(5), 5, () -> { });
        act(() -> mc.setScreen(null));
    }

    /** The item's lines have these among them, one after another, in these colours; photographed as it is pointed at. */
    private void tip(Shot s, String what, int slot, List<List<Op.Run>> want, int number, Runnable before)
            throws Exception {
        List<List<Op.Run>> got = on(() -> {
            before.run();
            return lines(mc.player.getInventory().getItem(slot)).stream().map(ScreensCheck::runs).toList();
        });
        checks.check(what, !want.isEmpty() && Collections.indexOfSubList(got, want) == 1, got + ", not " + want);
        act(() -> {
            var screen = (AbstractContainerScreen<?>) mc.screen;
            Slot of = screen.getMenu().slots.stream().filter(x -> x.container == mc.player.getInventory()
                    && x.getContainerSlot() == slot).findFirst().orElseThrow();
            mouse.move(screen.getGuiLeft() + of.x + 8, screen.getGuiTop() + of.y + 8);
        });
        ticks(3);
        checks.check(what + ": pointed at", on(() -> mc.screen instanceof InventoryScreen i && i.getSlotUnderMouse()
                != null && i.getSlotUnderMouse().getItem() == mc.player.getInventory().getItem(slot)), "it is not");
        photograph(out.resolve(s.name() + "-" + number + ".png"), before);
    }

    private static ItemStack painted(String gun, double wear) {
        ItemStack stack = DevGuns.make(gun);
        FinishTag.write(FinishTables.current().roll(gun, FinishTable.Pool.of(PAINTED), () -> wear).orElseThrow(), stack);
        return stack;
    }

    private List<Component> lines(ItemStack stack) {
        return stack.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL);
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
