package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.JoinHints;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.SettingsForm;
import io.github.ryukadev.taczspray.TenPull;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import io.github.ryukadev.taczspray.client.FinishesScreen;
import io.github.ryukadev.taczspray.client.HeldKeys;
import io.github.ryukadev.taczspray.client.PickScreen;
import io.github.ryukadev.taczspray.client.UnlockResultScreen;
import io.github.ryukadev.taczspray.client.ui.Act;
import io.github.ryukadev.taczspray.client.ui.Approved;
import io.github.ryukadev.taczspray.client.ui.Node;
import io.github.ryukadev.taczspray.client.ui.Route;
import io.github.ryukadev.taczspray.client.ui.Rules;
import io.github.ryukadev.taczspray.client.ui.Sweep;
import io.github.ryukadev.taczspray.client.ui.Texts;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * The screens of unlock mode gone through with the keyboard alone, off unless the game is started with
 * {@code -Dtaczspray.dev.screenKeys=true} ({@code selftest.sh <version> screenkeys}). Each key goes in where the game
 * takes it from its window; which keys lead to a button is worked out ({@link Route}) and then seen to be so. After each
 * step the record the server has of the player is held to what the step is to make of it; what the screen shows proves
 * nothing here. The mouse does nothing the whole time. In a world of spray mode it is what there is of the keys there:
 * what the key says, and one chosen of ten. Not part of the mod's behaviour.
 */
public final class KeysCheck extends ScreenScript {
    public static final String PROPERTY = "taczspray.dev.screenKeys";
    /** The gun in hand, and its type; the picture the player is taken from has a look of its own for it. */
    private static final String GUN = "tacz:ak47";
    private static final String TYPE = "rifle";
    private static final String OTHER = "tacz:m870";
    private static final long CREDITS = 9000;
    private static final long PIGMENT = 3000;
    /** Ticks a key is held down: three seconds, in which it repeats some ninety times. */
    private static final int HELD = 60;

    /** What the server is to have. */
    private UnlockRecord want;
    private Approved first;
    private volatile int mouseEvents;
    /** Screens that opened or closed, as the game says. */
    private volatile int screens;
    /** How often each screen opened, by its class: another mod's screens can be on the same key. */
    private final Map<String, Integer> opened = new TreeMap<>();
    /** What the focus was on after the last press, or was led to: it may stay there, whatever that spends. */
    private String left;

    private KeysCheck() {
        super("screenkeys", 15);
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void begin() {
        KeysCheck check = new KeysCheck();
        check.listen();
        check.start();
    }

    private void listen() {
        MinecraftForge.EVENT_BUS.addListener((InputEvent.MouseButton.Pre e) -> mouseEvents++);
        MinecraftForge.EVENT_BUS.addListener((InputEvent.MouseScrollingEvent e) -> mouseEvents++);
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Opening e) -> {
            screens++;
            opened.merge(e.getNewScreen().getClass().getName(), 1, Integer::sum);
        });
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Closing e) -> screens++);
    }

    @Override
    protected void check() throws Exception {
        boolean spray = until(ClientCatalog::known, 400) && on(ClientCatalog::mode) == Mode.SPRAY;
        if (!spray && !unlockMode()) {
            return;
        }
        HeldKeys.source(keys::isDown);
        try {
            if (spray) {
                spray();
                checks.check("no part of it was the mouse's", mouseEvents == 0, mouseEvents + " events");
                return;
            }
            Approved.Server pictures = approved();
            first = pictures.picture("01");
            act(() -> DevWindow.size(960, 540, 2));
            fresh();
            // in a corner, where nothing is
            act(() -> mouse.move(0, 0));
            ticks(2);
            mouseEvents = 0;
            everything();
            looks();
            shortcuts();
            unlock();
            guns();
            draws();
            held();
            sizes();
            checks.check("no part of it was the mouse's", mouseEvents == 0, mouseEvents + " events");
            onTheMouse();
            twice();
            hurt();
        } finally {
            HeldKeys.source(null);
            act(keys::releaseAll);
        }
    }

    // --- the route

    /** Every button of each page, those too that cannot be pressed, and those scrolled away. */
    private void everything() throws Exception {
        key(GLFW.GLFW_KEY_U);
        step("the key opens the screen", there(), r -> r);
        String at = on(this::focused);
        checks.check("opened with a key it has the focus nowhere yet", at == null, at);
        for (String page : List.of("tab:looks", "tab:guns", "tab:draw")) {
            press(page);
            List<String> all = on(() -> shown().scene().nodes().stream().map(Node::key).toList());
            for (String node : all) {
                focus(node);
                String seen = on(() -> shown().scene().seen(shown().scene().node(node), shown().state().scroll()) ? null
                        : node);
                if (seen != null) {
                    checks.check(page + ": what has the focus is in view", false, seen);
                }
            }
            checks.check(page + ": the keys lead to everything", !all.isEmpty(), all.size() + " buttons");
        }
        press("tab:looks");
        step("nothing of it changed anything", true, r -> r);
    }

    private void looks() throws Exception {
        press("look:waves");
        press("layer:type");
        step("a look for all rifles", true, r -> r.withType(TYPE, new UnlockRecord.Look("waves")));
        press("layer:gun");
        step("the gun's own look taken away", true, r -> r.withGun(GUN, null));
        press("look:!");
        press("layer:gun");
        step("the gun as it is", true, r -> r.withGun(GUN, UnlockRecord.Plain.PLAIN));
        press("look:marble");
        press("star:marble");
        step("a favourite more", true, r -> {
            List<String> more = new ArrayList<>(r.favorites());
            more.add("marble");
            return r.withFavorites(more);
        });
        press("random:unlocked");
        press("layer:default");
        step("random from everything unlocked for every gun", true,
                r -> r.withFallback(UnlockRecord.Random.UNLOCKED));
        press(n -> n.act().kind() == Act.Kind.REROLL);
        step("drawn anew", true, UnlockRecord::nextRound);
    }

    /** The keys that are there to save a way with the others. */
    private void shortcuts() throws Exception {
        focus("look:marble");
        key(GLFW.GLFW_KEY_F);
        step("F takes the look with the focus out of the favourites", true, r -> r.withFavorites(r.favorites().stream()
                .filter(l -> !l.equals("marble")).toList()));
        focus("look:marble");
        key(GLFW.GLFW_KEY_F);
        step("... and marks it again", true, r -> {
            List<String> more = new ArrayList<>(r.favorites());
            more.add("marble");
            return r.withFavorites(more);
        });
        key(GLFW.GLFW_KEY_END);
        int end = on(() -> shown().state().scroll());
        checks.check("End goes to the end of the page", end > 0 && on(() -> shown().scene().clamp(Integer.MAX_VALUE)) == end,
                end);
        key(GLFW.GLFW_KEY_HOME);
        int top = on(() -> shown().state().scroll());
        checks.check("Home goes to the top", top == 0, top);
        act(() -> keys.press(GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_LEFT_CONTROL));
        ticks(2);
        checks.check("Ctrl and 2 turn to the guns", on(() -> shown().scene().node("guns:search") != null), "");
        focus("guns:search");
        act(() -> keys.press(GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_LEFT_CONTROL));
        ticks(2);
        checks.check("Ctrl and 3 turn to the draws, and write nothing where text is typed",
                on(() -> shown().scene().node("draw:one") != null && shown().state().search().isEmpty()),
                on(() -> shown().state().search()));
        act(() -> keys.press(GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_LEFT_CONTROL));
        ticks(2);
        checks.check("Ctrl and 1 turn back to the looks", on(() -> shown().scene().node("look:marble") != null), "");
        step("none of those changed anything", true, r -> r);
    }

    /** The box that asks before pigment is spent. */
    private void unlock() throws Exception {
        String look = on(() -> shown().scene().nodes().stream().map(Node::act)
                .filter(a -> a.kind() == Act.Kind.PREVIEW && affordable(a.on())).map(Act::on).findFirst().orElse(null));
        if (!checks.check("a look on the gun that pigment can unlock", look != null, look)) {
            return;
        }
        long price = on(() -> price(look));
        press("look:" + look);
        press(n -> n.act().kind() == Act.Kind.ASK_LOOK);
        key(GLFW.GLFW_KEY_ENTER);
        step("Enter straight on the box spends nothing", !box(), r -> r);
        press(n -> n.act().kind() == Act.Kind.ASK_LOOK);
        key(GLFW.GLFW_KEY_ESCAPE);
        step("Esc in the box closes the box alone", !box() && there(), r -> r);
        press(n -> n.act().kind() == Act.Kind.ASK_LOOK);
        press("box:yes");
        step("a look unlocked for pigment", !box(),
                r -> r.unlock(look).withBalance(Wallet.PIGMENT, r.balance(Wallet.PIGMENT) - price));
        key(GLFW.GLFW_KEY_ESCAPE);
        step("Esc ends the preview alone", there(), r -> r);
    }

    private void guns() throws Exception {
        act(() -> keys.press(GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_LEFT_CONTROL));
        ticks(2);
        step("Ctrl and Tab turn to the guns", on(() -> shown().scene().node("guns:search") != null), r -> r);
        focus("guns:search");
        String before = on(() -> guns(shown()).toString());
        // the letter of the key that closes the screen is one of them
        act(() -> keys.type("gun"));
        ticks(3);
        step("a letter typed is not the screen's key", on(() -> mc.screen instanceof FinishesScreen f
                && f.state().search().equals("gun")), r -> r);
        for (int k = 0; k < 3; k++) {
            key(GLFW.GLFW_KEY_BACKSPACE);
        }
        act(() -> keys.type("870"));
        ticks(3);
        String found = on(() -> guns(shown()).toString());
        checks.check("typing finds guns", found.contains(OTHER) && !found.equals(before), found);
        press("gun:" + OTHER);
        step("another gun is chosen", on(() -> OTHER.equals(shown().state().last().gun())), r -> r);
        for (int k = 0; k < 3; k++) {
            focus("guns:search");
            key(GLFW.GLFW_KEY_BACKSPACE);
        }
    }

    private void draws() throws Exception {
        press("tab:draw");
        press("pool:series.metal");
        step("another pool", true, r -> r);
        press("draw:trade");
        key(GLFW.GLFW_KEY_ENTER);
        step("Enter straight on the box trades nothing", !box(), r -> r);
        press("draw:trade");
        for (int k = 0; k < 4; k++) {
            key(GLFW.GLFW_KEY_BACKSPACE);
        }
        act(() -> keys.type("50"));
        ticks(2);
        long gives = on(() -> Exchange.creditsFor(ClientUnlocks.rules().rules(), 50));
        press("box:yes");
        step("pigment for credits, as many as typed", !box(), r -> r
                .withBalance(Wallet.PIGMENT, r.balance(Wallet.PIGMENT) - 50)
                .withBalance(Wallet.CREDITS, r.balance(Wallet.CREDITS) + gives));
        drawn("one drawn", 140, 1, () -> press("draw:one"));
        one();
        // ten of a small pool may all be of the one just put on
        press("pool:plain");
        step("a pool of more", true, r -> r);
        drawn("ten drawn", 1000, 10, () -> press("draw:ten"));
        ten();
        key(GLFW.GLFW_KEY_U);
        step("the key closes the screen", closed(), r -> r);
    }

    // --- what a draw gave, with the keys

    /** What was drawn told at once, not waited for; and nothing pressed by the key that does that, nor just after it. */
    private void told(String what) throws Exception {
        checks.check(what + ": what was drawn has a screen of its own", until(() -> mc.screen instanceof UnlockResultScreen,
                100), on(() -> mc.screen));
        ticks(8);
        act(() -> {
            // over by itself by now, it would go on instead
            if (result().state() == null) {
                keys.press(GLFW.GLFW_KEY_SPACE);
            }
        });
        boolean told = until(() -> result().state() != null, 40);
        checks.check(what + ": a key passes the show", told, on(() -> result().state()));
        String at = on(this::pointed);
        checks.check(what + ": the focus is on the button to go on", "result:go_on".equals(at), at);
        act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
        ticks(2);
        step(what + ": Enter straight after it does nothing", on(() -> mc.screen instanceof UnlockResultScreen), r -> r);
        ticks(12);
    }

    private void one() throws Exception {
        told("one drawn");
        String gun = on(() -> result().state().gun());
        String look = on(() -> result().state().shown().look());
        if (!on(this::canPutOn)) {
            log("{}: goes on none of the guns, or is on it: it is not put on any here", look);
            pressResult("result:go_on");
            step("one drawn: gone on from", there(), r -> r);
            return;
        }
        pressResult("result:put_on");
        step("one drawn: put on " + gun + ", and back to the screen it was drawn from", there(),
                r -> r.withGun(gun, new UnlockRecord.Look(look)));
    }

    private void ten() throws Exception {
        told("ten drawn");
        String gun = null;
        String look = null;
        for (int k = 9; k >= 0 && gun == null; k--) {
            pressResult("pull:" + k);
            gun = on(() -> canPutOn() ? result().state().gun() : null);
            look = on(() -> result().state().shown().look());
            log("ten drawn: {} is {}, {}", k, look, gun == null ? "not to be put on" : "to be put on " + gun);
        }
        String chosenGun = gun;
        String chosen = look;
        if (checks.check("ten drawn: one of them can be put on a gun", gun != null, "none")) {
            pressResult("result:put_on");
            step("ten drawn: one of them put on " + chosenGun + ", the others still there",
                    on(() -> mc.screen instanceof UnlockResultScreen), r -> r.withGun(chosenGun, new UnlockRecord.Look(chosen)));
        }
        pressResult("result:go_on");
        step("ten drawn: back to the screen they were drawn from", there(), r -> r);
    }

    /** Whether what is shown can be put on a gun: not where it goes on none, nor where it is on it. Game thread. */
    private boolean canPutOn() {
        Node n = result().state().scene().node("result:put_on");
        return n != null && n.enabled();
    }

    /** What the focus is on in what was drawn. Game thread. */
    private String pointed() {
        Node n = result().state().focused();
        return n == null ? null : n.key();
    }

    private UnlockResultScreen result() {
        if (mc.screen instanceof UnlockResultScreen r) {
            return r;
        }
        throw new IllegalStateException("open is " + mc.screen);
    }

    private void pressResult(String node) throws Exception {
        List<Sweep.Way> way = on(() -> Route.to(result().state(), node));
        if (way == null) {
            throw new IllegalStateException("no way with the keys to " + node + " from " + on(this::pointed));
        }
        go(way);
        String now = on(this::pointed);
        if (!node.equals(now)) {
            throw new IllegalStateException("the keys " + way + " lead to " + now + ", not to " + node);
        }
        act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
        ticks(2);
    }

    // --- in spray mode

    private static final int CHOSEN = 7;

    private void spray() throws Exception {
        String language = on(DevWindow::language);
        act(() -> {
            mc.setScreen(null);
            mc.gui.getChat().clearMessages(true);
            if (!language.equals("zh_cn")) {
                DevWindow.language("zh_cn");
            }
            DevWindow.size(854, 480, 2);
            mouse.move(0, 0);
        });
        ticks(5);
        mouseEvents = 0;
        act(() -> keys.press(GLFW.GLFW_KEY_U));
        ticks(2);
        String why = on(() -> Component.translatable(Texts.SPRAY_WORLD).getString());
        checks.check("the key opens nothing in spray mode, and says why", closed()
                && on(() -> holds(mc.gui, Gui.class, c -> c instanceof Component t && t.getString().equals(why))), why);
        checks.check("who may change the mode is told where", on(() -> holds(mc.gui.getChat(), ChatComponent.class,
                l -> l instanceof List<?> all && all.stream().anyMatch(m -> m instanceof GuiMessage g
                        && g.content().getString().contains("mode.toml")))), "");
        photograph(Path.of(System.getProperty("taczspray.dev.screens.out", "screenshots/taczspray-screens"))
                .resolve("35-zh_cn-427.png"));
        KeyMapping other = on(() -> mc.options.keySocialInteractions);
        InputConstants.Key was = on(other::getKey);
        bind(other, InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_U));
        try {
            act(() -> {
                mc.gui.setOverlayMessage(Component.empty(), false);
                mc.gui.getChat().clearMessages(true);
                keys.press(GLFW.GLFW_KEY_U);
            });
            ticks(2);
            checks.check("the key says nothing in spray mode when something else is on it too",
                    !on(() -> holds(mc.gui, Gui.class, c -> c instanceof Component t && t.getString().equals(why)))
                            && !on(() -> holds(mc.gui.getChat(), ChatComponent.class,
                            l -> l instanceof List<?> all && all.stream().anyMatch(m -> m instanceof GuiMessage g
                                    && g.content().getString().contains("mode.toml")))), "");
        } finally {
            bind(other, was);
            act(() -> mc.setScreen(null));
        }
        String before = SettingsEdit.set("ten_pull", "keep_original", "true");
        try {
            checks.check("[ten_pull] keep_original is read", until(Settings::keepOriginal, 600), "not in time");
            ofTen(false);
            ofTen(true);
        } finally {
            SettingsEdit.set("ten_pull", "keep_original", before);
            act(() -> {
                if (!language.equals("zh_cn")) {
                    DevWindow.language(language);
                }
            });
        }
    }

    /** One of ten chosen with the keys; or the gun left as it was. */
    private void ofTen(boolean original) throws Exception {
        String what = original ? "the gun kept as it was" : "one of ten chosen";
        record Given(Finish had, TenPull ten) {
        }
        Given given = server(p -> {
            p.setGameMode(GameType.SURVIVAL);
            ItemStack gun = DevGuns.make(GUN);
            FinishTag.write(FinishTables.current().roll(GUN, FinishTable.Pool.of("sakura"), () -> 0.5).orElseThrow(), gun);
            p.setItemInHand(InteractionHand.OFF_HAND, gun);
            ItemStack cases = new ItemStack(ModItems.SPRAY_CASE.get());
            p.setItemInHand(InteractionHand.MAIN_HAND, cases);
            cases.getItem().finishUsingItem(cases, p.level(), p);
            return new Given(FinishTag.of(p.getOffhandItem()), TenPull.of(p.getOffhandItem()));
        });
        checks.check(what + ": there are ten", given.ten() != null, given);
        checks.check(what + ": they have their screen", until(() -> mc.screen instanceof PickScreen, 100),
                on(() -> mc.screen));
        checks.check(what + ": it opens with the focus on nothing", on(() -> mc.screen.getFocused() == null),
                on(() -> mc.screen.getFocused()));
        ticks(8);
        act(() -> keys.press(GLFW.GLFW_KEY_SPACE));
        ticks(12);
        // the first of them, two to the right, one down
        go(List.of(Sweep.Way.NEXT, Sweep.Way.RIGHT, Sweep.Way.RIGHT, Sweep.Way.DOWN));
        act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
        ticks(2);
        checks.check(what + ": the keys pick one", on(() -> pick().picked()) == CHOSEN, on(() -> pick().picked()));
        Finish want = original ? given.had() : given.ten().finishes().get(CHOSEN);
        if (original) {
            button(Texts.KEEP);
            act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
            ticks(12);
            checks.check(what + ": the first press only asks", on(() -> pick().asksAgain())
                    && server(p -> TenPull.of(p.getOffhandItem())) != null, on(() -> mc.screen));
            go(List.of(Sweep.Way.PREVIOUS));
            checks.check(what + ": the focus gone elsewhere takes it back", !on(() -> pick().asksAgain()), "");
            button(Texts.KEEP);
            act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
            ticks(12);
        } else {
            button("taczspray.pick.confirm");
        }
        act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
        ticks(10);
        Finish has = server(p -> TenPull.of(p.getOffhandItem()) == null ? FinishTag.of(p.getOffhandItem()) : null);
        checks.check(what + ": and so the server has it", closed() && want.equals(has), has + ", not " + want);
    }

    /** Game thread. */
    private PickScreen pick() {
        if (mc.screen instanceof PickScreen p) {
            return p;
        }
        throw new IllegalStateException("open is " + mc.screen);
    }

    /** On with Tab until the focus is on the button that says this. */
    private void button(String key) throws Exception {
        for (int k = 0; k < 20; k++) {
            if (on(() -> mc.screen.getFocused() instanceof AbstractWidget w
                    && w.getMessage().getString().equals(Component.translatable(key).getString()))) {
                return;
            }
            go(List.of(Sweep.Way.NEXT));
        }
        throw new IllegalStateException("Tab does not come to " + key);
    }

    /** Whether a field of it has what is asked for; they have other names in a game that is started otherwise. */
    static boolean holds(Object of, Class<?> as, Predicate<Object> is) throws IllegalAccessException {
        for (Field f : as.getDeclaredFields()) {
            if (!f.getType().isPrimitive() && !Modifier.isStatic(f.getModifiers())) {
                f.setAccessible(true);
                Object has = f.get(of);
                if (has != null && is.test(has)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A key held down is one press. */
    private void held() throws Exception {
        int before = screens;
        act(opened::clear);
        hold(GLFW.GLFW_KEY_U, HELD);
        checks.check("the key held down changes the screen once", screens == before + 1 && there(),
                screens - before + " changes, open is " + on(() -> mc.screen) + ", opened " + on(opened::toString));
        before = screens;
        act(opened::clear);
        hold(GLFW.GLFW_KEY_U, HELD);
        checks.check("and once again", screens == before + 1 && closed(),
                screens - before + " changes, open is " + on(() -> mc.screen) + ", opened " + on(opened::toString));
        key(GLFW.GLFW_KEY_U);
        press("tab:draw");
        go("draw:one");
        drawn("Enter held down draws once", -1, 1, () -> hold(GLFW.GLFW_KEY_ENTER, HELD));
        backWithEnter();
        go("draw:one");
        ticks(12);
        drawn("Enter pressed twice before the answer comes draws once", -1, 1, () -> act(() -> {
            keys.press(GLFW.GLFW_KEY_ENTER);
            keys.press(GLFW.GLFW_KEY_ENTER);
        }));
        back();
        key(GLFW.GLFW_KEY_U);
    }

    /**
     * Back from what was drawn the focus is where it was left, on what draws: Enter a second time, right after the one
     * that led back, pays for no other draw; a moment later it does.
     */
    private void backWithEnter() throws Exception {
        told("drawn with Enter held down");
        act(() -> {
            keys.press(GLFW.GLFW_KEY_ENTER);
            keys.press(GLFW.GLFW_KEY_ENTER);
        });
        ticks(5);
        settle();
        step("Enter twice on the button to go on leads back, and draws no more", there(), r -> r);
        if (!there()) {
            back();
        }
        String at = on(this::focused);
        checks.check("the focus is where it was left", "draw:one".equals(at), at);
        ticks(12);
        drawn("a moment later Enter draws as ever", -1, 1, () -> key(GLFW.GLFW_KEY_ENTER));
        back();
    }

    /** The key on a button at the side of the mouse, where a player may put it: it opens and closes all the same. */
    private void onTheMouse() throws Exception {
        KeyMapping key = on(() -> Arrays.stream(mc.options.keyMappings)
                .filter(k -> k.getName().equals(JoinHints.FINISHES_KEY)).findFirst().orElseThrow());
        InputConstants.Key was = on(key::getKey);
        bind(key, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_4));
        try {
            for (int k = 0; k < 2; k++) {
                int before = screens;
                act(() -> mouse.press(GLFW.GLFW_MOUSE_BUTTON_4));
                ticks(5);
                checks.check("the key on a mouse button: pressed once it opens the screen", screens == before + 1
                        && there(), screens - before + " changes, open is " + on(() -> mc.screen));
                before = screens;
                act(() -> mouse.press(GLFW.GLFW_MOUSE_BUTTON_4));
                ticks(5);
                checks.check("and once more it closes it, and it stays closed", screens == before + 1 && closed(),
                        screens - before + " changes, open is " + on(() -> mc.screen));
            }
        } finally {
            bind(key, was);
            act(() -> mc.setScreen(null));
        }
    }

    /** The player as the first of the pictures has them, with what the steps spend. */
    private void fresh() throws Exception {
        UUID uuid = on(() -> mc.player.getUUID());
        player(r -> first.before(uuid).withBalance(Wallet.CREDITS, CREDITS).withBalance(Wallet.PIGMENT, PIGMENT),
                first.carried(), Map.of());
        want = record();
    }

    /** A look clicked twice is on the gun; clicked on and on it is put on once. */
    private void twice() throws Exception {
        // the looks drawn so far would have others further down the page, each time elsewhere
        fresh();
        open();
        click("tab:looks");
        for (String look : List.of("waves", "marble")) {
            click("look:!");
            act(() -> {
                Node n = shown().scene().node("look:" + look);
                // the mouse stays where it is, though the first click may bring the page to show all of the cell
                int scrolled = shown().state().scroll();
                if (shown().scene().at(n.x() + n.w() / 2, n.y() + n.h() / 2 - scrolled, scrolled) != n) {
                    throw new IllegalStateException(look + " is not where it can be clicked");
                }
                for (int k = 0; k < 5; k++) {
                    click(n, scrolled);
                }
            });
            // were the third click one of its own, the fourth would put it on again, and the fifth preview it
            step(look + " clicked twice and on is put on the gun, once",
                    on(() -> shown().scene().node("layer:gun").act().kind() != Act.Kind.APPLY),
                    r -> r.withGun(GUN, new UnlockRecord.Look(look)));
            ticks(12);
        }
        act(() -> mc.setScreen(null));
    }

    /** Damage closes the screen, unless the player's settings say it stays. */
    private void hurt() throws Exception {
        for (boolean closes : new boolean[]{true, false, true}) {
            set(closes);
            open();
            harmed("the screen", closes, closes);
        }
        // what was drawn from it does as it does; what a can gave always closes
        for (boolean closes : new boolean[]{true, false}) {
            set(closes);
            open();
            click("tab:draw");
            drawn("one drawn to be hurt over", -1, 1, () -> click("draw:one"));
            checks.check("what was drawn is shown", until(() -> mc.screen instanceof UnlockResultScreen, 100),
                    on(() -> mc.screen));
            harmed("what was drawn from it", closes, closes);
        }
        server(p -> {
            ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
            p.setItemInHand(InteractionHand.MAIN_HAND, can);
            can.getItem().finishUsingItem(can, p.level(), p);
            return null;
        });
        checks.check("what a can gave is shown", until(() -> mc.screen instanceof UnlockResultScreen, 100),
                on(() -> mc.screen));
        harmed("what a can gave", false, true);
        set(true);
    }

    /** Harms the player with a screen open. */
    private void harmed(String what, boolean on, boolean closes) throws Exception {
        ticks(5);
        Screen open = on(() -> mc.screen);
        server(p -> {
            p.setGameMode(GameType.SURVIVAL);
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().generic(), 1);
            p.setGameMode(GameType.CREATIVE);
            p.setHealth(p.getMaxHealth());
            return null;
        });
        boolean felt = until(() -> mc.player.hurtTime > 0, 40);
        ticks(3);
        Screen now = on(() -> mc.screen);
        checks.check("hurt with the setting " + (on ? "on, " : "off, ") + what + (closes ? " closes" : " stays"),
                felt && open != null && now == (closes ? null : open), "hurt " + felt + ", open was " + open + ", is " + now);
        act(() -> mc.setScreen(null));
        // no longer red from this one
        until(() -> mc.player.hurtTime == 0, 40);
    }

    private void set(boolean closeWhenHurt) throws Exception {
        act(() -> {
            SettingsForm form = new SettingsForm(Settings.pageDefaultMode(), Settings.pageCraftCans(),
                    Settings.pageWear(), PlayerSettings.pageGlass(), PlayerSettings.pageDisplayGuns(),
                    PlayerSettings.pageHeldGuns(), PlayerSettings.pageCloseWhenHurt());
            form.closeWhenHurt().set(closeWhenHurt);
            if (!PlayerSettings.write(form) || PlayerSettings.closeWhenHurt() != closeWhenHurt) {
                throw new IllegalStateException("the setting is not taken up");
            }
        });
    }

    private void bind(KeyMapping key, InputConstants.Key to) throws Exception {
        act(() -> {
            key.setKey(to);
            KeyMapping.resetMapping();
        });
    }

    private void sizes() throws Exception {
        key(GLFW.GLFW_KEY_U);
        press("tab:looks");
        focus("look:sakura");
        for (int[] size : new int[][]{{854, 480}, {640, 480}, {960, 540}}) {
            act(() -> DevWindow.size(size[0], size[1], 2));
            ticks(3);
            String now = on(() -> focused());
            checks.check("the focus stays as the window becomes " + size[0] + " wide", "look:sakura".equals(now)
                    && on(() -> shown().getFocused() != null), now);
        }
        key(GLFW.GLFW_KEY_U);
        step("the key closes the screen", closed(), r -> r);
    }

    // --- keys

    /** Pressed and let go, and a moment for what it does. */
    private void key(int key) throws Exception {
        act(() -> keys.press(key));
        ticks(2);
        nothingSpent();
    }

    private void hold(int key, int ticks) throws Exception {
        act(() -> keys.down(key));
        for (int k = 0; k < ticks; k++) {
            act(() -> {
                keys.repeat(key);
                keys.repeat(key);
            });
        }
        act(() -> keys.up(key));
        ticks(2);
    }

    private void go(String node) throws Exception {
        focus(node);
        left = node;
    }

    /** Enter on a node, come to with the keys; longer after the last press than a button that just came takes none. */
    private void press(String node) throws Exception {
        go(node);
        ticks(12);
        act(() -> keys.press(GLFW.GLFW_KEY_ENTER));
        ticks(2);
        nothingSpent();
    }

    private void press(Predicate<Node> which) throws Exception {
        String node = on(() -> shown().scene().nodes().stream().filter(which).map(Node::key).findFirst().orElse(null));
        if (node == null) {
            throw new IllegalStateException("no such button");
        }
        press(node);
    }

    /** After a press that did not go there itself the focus is on nothing that spends, unless it was left there. */
    private void nothingSpent() throws Exception {
        if (on(() -> mc.screen instanceof UnlockResultScreen)) {
            return;
        }
        Node n = on(() -> mc.screen instanceof FinishesScreen f ? f.state().focused() : null);
        if (n != null && n.spends() && !n.key().equals(left)) {
            checks.check("the focus comes to no button that spends by itself", false, n.key());
        }
        left = n == null ? null : n.key();
    }

    private boolean box() throws Exception {
        return on(() -> mc.screen instanceof FinishesScreen f && f.scene().node("box:no") != null);
    }

    private boolean there() throws Exception {
        return on(() -> mc.screen instanceof FinishesScreen);
    }

    private boolean closed() throws Exception {
        return on(() -> mc.screen == null);
    }

    /** With Esc out of what shows what was drawn, to the screen it was drawn from. */
    private void back() throws Exception {
        for (int k = 0; k < 10 && !there(); k++) {
            ticks(12);
            key(GLFW.GLFW_KEY_ESCAPE);
        }
        // the show is not over: Esc leaves it, and what it was is in the chat
        checks.check("Esc leads back from what was drawn", there(), on(() -> mc.screen));
        act(this::shown);
    }

    private static List<String> guns(FinishesScreen f) {
        return f.scene().nodes().stream().map(Node::key).filter(k -> k.startsWith("gun:")).toList();
    }

    // --- the server

    private interface Doing {
        void run() throws Exception;
    }

    /**
     * A step done: the server's record is to be what this makes of what it was, in everything.
     *
     * @param also what is to be so besides
     */
    private void step(String what, boolean also, UnaryOperator<UnlockRecord> change) throws Exception {
        settle();
        want = change.apply(want);
        UnlockRecord now = record();
        checks.check(what, also && now.equals(want), !also ? "not on the screen" : now.equals(want) ? "" : now + ", not "
                + want);
        want = now;
    }

    /**
     * Draws: what comes of it is the server's to say, but not what it costs, nor how many there are. A look is new or
     * pigment comes back for it.
     *
     * @param price less than none for the price of one from the pool shown
     */
    private void drawn(String what, long price, int pulls, Doing draw) throws Exception {
        long cost = price >= 0 ? price : on(() -> ClientUnlocks.rules().rules().price());
        UnlockRecord before = record();
        draw.run();
        settle();
        UnlockRecord now = record();
        int fresh = now.unlocked().size() - before.unlocked().size();
        long back = now.balance(Wallet.PIGMENT) - before.balance(Wallet.PIGMENT);
        checks.check(what, now.balance(Wallet.CREDITS) == before.balance(Wallet.CREDITS) - cost
                        && now.unlocked().containsAll(before.unlocked()) && fresh <= pulls && (fresh == pulls) == (back == 0),
                "credits " + before.balance(Wallet.CREDITS) + " to " + now.balance(Wallet.CREDITS) + ", " + fresh
                        + " new, pigment " + back + " back");
        want = now;
    }

    private boolean affordable(String look) {
        var rules = ClientUnlocks.rules();
        return UnlockRecord.LOOK.matcher(look).matches() && !ClientUnlocks.own().unlocked().contains(look)
                && ClientUnlocks.projection().table().on(look, GUN) && rules.rules().patternExchange()
                && price(look) <= PIGMENT;
    }

    private static long price(String look) {
        return new Rules(ClientUnlocks.rules().rules(), ClientUnlocks.rules().pools()).price(look);
    }
}
