package io.github.ryukadev.taczspray.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.PickScreen;
import io.github.ryukadev.taczspray.client.RevealScreen;
import io.github.ryukadev.taczspray.client.SprayRing;
import io.github.ryukadev.taczspray.client.UnlockResultScreen;
import io.github.ryukadev.taczspray.client.UseRing;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.item.PaintingItem;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The ring around the crosshair while something is held in use ({@link SprayRing}), off unless the game is started with
 * {@code -Dtaczspray.dev.ring=true} ({@code selftest.sh <version> ring}). Use is held down where the game takes it from
 * its window, and every frame is looked at; the pixels of some are held to the picture of the ring laid over what was
 * there without it. In a world of unlock mode it is what a can does there without a gun. Not part of the mod's
 * behaviour.
 */
public final class RingCheck extends ScreenScript {
    public static final String PROPERTY = "taczspray.dev.ring";
    private static final String GUN = "tacz:ak47";
    private static final int USE = GLFW.GLFW_MOUSE_BUTTON_RIGHT;
    /** A key nothing else is on, for use. */
    private static final int USE_KEY = GLFW.GLFW_KEY_H;
    private static final int LONG = PaintingItem.USE_TICKS;
    /** Ticks after which nothing of a ring let go early is left. */
    private static final int OVER = 50;
    /** Each way: a server on the other side of the world. */
    private static final int LAG_MS = 250;

    /** One frame: at which tick, the ring in it (null for none), and whether the player was using what is in hand. */
    private record Frame(int tick, SprayRing.Drawn drawn, boolean using) {
    }

    private record Shot(SprayRing.Drawn drawn, NativeImage image) {
    }

    /** The frames since {@link #film}; game thread. */
    private final List<Frame> frames = new ArrayList<>();
    private boolean filming;
    private Predicate<SprayRing.Drawn> want;
    private Shot shot;
    /** What the ring leaves to whatever is drawn after it, in frames without it and with it. */
    private final Set<String> leftWithout = new TreeSet<>();
    private final Set<String> leftWith = new TreeSet<>();
    private DevLag lag;
    private NativeImage picture;
    private Path pictures;

    private RingCheck() {
        super("ring", 15);
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void begin() {
        RingCheck check = new RingCheck();
        MinecraftForge.EVENT_BUS.addListener(check::layer);
        check.start();
    }

    private void layer(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay().id().getPath().equals("spray_ring")) {
            (SprayRing.drawn() == null ? leftWithout : leftWith).add(Arrays.toString(RenderSystem.getShaderColor())
                    + " blending " + GL11.glIsEnabled(GL11.GL_BLEND));
        }
    }

    @Override
    protected void frameDrawn() {
        super.frameDrawn();
        SprayRing.Drawn drawn = SprayRing.drawn();
        if (filming) {
            frames.add(new Frame(now(), drawn, mc.player != null && mc.player.isUsingItem()));
        }
        if (want != null && drawn != null && want.test(drawn)) {
            want = null;
            shot = new Shot(drawn, Screenshot.takeScreenshot(mc.getMainRenderTarget()));
        }
    }

    @Override
    protected void check() throws Exception {
        pictures = mc.gameDirectory.toPath().resolve("screenshots");
        checks.check("the client knows the server", until(ClientCatalog::known, 400), "");
        lag = on(() -> DevLag.on(mc.getConnection().getConnection()));
        picture = on(() -> {
            try (InputStream in = mc.getResourceManager().open(SprayRing.PICTURE)) {
                return NativeImage.read(in);
            }
        });
        server(p -> {
            p.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, p.server);
            p.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, p.server);
            p.serverLevel().setDayTime(6000);
            return null;
        });
        act(() -> {
            mc.options.cloudStatus().set(CloudStatus.OFF);
            DevWindow.size(854, 480, 2);
            mc.player.setXRot(-60);
        });
        if (on(ClientCatalog::mode) == Mode.UNLOCK) {
            alone();
        } else {
            firstTime();
            remover();
            known();
            pixels(854, 480);
            pixels(960, 540);
            taps();
            turnedDown();
            takenAway();
            hidden();
            keyboard();
            others();
            faraway();
            death();
            act(() -> mc.player.setXRot(-60));
            languages();
        }
        checks.check("the ring leaves what is drawn after it as it was", leftWith.equals(leftWithout)
                && leftWith.size() == 1, leftWith + ", without it " + leftWithout);
    }

    // --- in a world of spray mode

    private void firstTime() throws Exception {
        // what most do first, and hear it spray
        give(can(16), false, true);
        film();
        int from = at(() -> {
            mouse.down(USE);
            mouse.up(USE);
        });
        ticks(OVER);
        List<Frame> tapped = cut();
        checks.check("only tapped the first time: a ring and the word", word(tapped) == 1 && gaps(tapped) == 0,
                word(tapped) + ", " + gaps(tapped));
        checks.check("... gone in a while", last(tapped).tick() - from <= 48 && left() == 16, last(tapped));

        film();
        from = press();
        ticks(12);
        photograph(pictures.resolve("taczspray-ring-1-held.png"));
        int to = release();
        ticks(14);
        photograph(pictures.resolve("taczspray-ring-2-early.png"));
        ticks(OVER - 14);
        List<Frame> film = cut();
        List<Frame> held = between(film, from, to);
        Frame first = held.stream().filter(f -> f.drawn() != null).findFirst().orElse(null);
        checks.check("held: the ring is there at once", first != null && first.tick() - from <= 2, first);
        checks.check("held: no word", held.stream().allMatch(f -> f.drawn() == null || f.drawn().word() == 0), "");
        int most = most(held);
        int due = (int) Math.round(5 + 51.0 * (to - from) / LONG);
        checks.check("held: as far round as it was held", Math.abs(most - due) <= 3, most + ", not " + due);
        List<Frame> after = between(film, to, Integer.MAX_VALUE);
        checks.check("let go early the first time: the word comes", word(after) == 1, word(after));
        Frame last = last(after);
        checks.check("... the ring runs back", last != null && last.drawn().cell() == 0, last);
        checks.check("... and is gone in a while", last != null && last.tick() - to <= 46, last + ", from " + to);
        checks.check("... with nothing done", painted() == null && left() == 16, painted() + ", " + left());

        film();
        press();
        ticks(8);
        to = release();
        ticks(10);
        int again = press();
        ticks(20);
        List<Frame> second = between(cut(), again + 2, Integer.MAX_VALUE);
        checks.check("held again while it says so: the word is still there, and goes",
                second.get(0).drawn() != null && second.get(0).drawn().word() > 0.9f
                        && second.get(second.size() - 1).drawn().word() == 0, second.get(0));
        boolean done = until(() -> mc.screen instanceof RevealScreen, 60);
        checks.check("held long enough the gun is painted, with one can", done && painted() != null && left() == 15,
                painted() + ", " + left());
        checks.check("... and nothing of the ring is over what it gave", on(SprayRing::drawn) == null, on(SprayRing::drawn));
        release();

        give(new ItemStack(ModItems.SPRAY_CASE.get(), 2), false, true);
        film();
        press();
        done = until(() -> mc.screen instanceof PickScreen, 80);
        ticks(3);
        film = cut();
        checks.check("a case: seen through, and nothing of the ring over the ten", done && left() == 1 && most(film) >= 54
                && film.get(film.size() - 1).drawn() == null, most(film) + ", " + left());
        release();
    }

    /** What says that it worked stays in view here, and use is held on over it. */
    private void remover() throws Exception {
        give(new ItemStack(ModItems.PAINT_REMOVER.get(), 16), true, true);
        film();
        int from = press();
        boolean said = until(() -> says("taczspray.message.removed"), 80);
        int at = on(this::now);
        photograph(pictures.resolve("taczspray-ring-3-done.png"));
        ticks(55);
        List<Frame> film = cut();
        checks.check("the paint is off, and it says so", said && painted() == null && left() == 15, left());
        checks.check("held on: still so", says("taczspray.message.removed") && !says("taczspray.message.no_paint"), "");
        checks.check("... and no other is begun", between(film, at + 1, Integer.MAX_VALUE).stream()
                .noneMatch(Frame::using), "");
        List<Frame> shown = film.stream().filter(f -> f.drawn() != null).toList();
        checks.check("the ring goes all the way round", most(shown) == UseRing.CELLS, most(shown));
        checks.check("... and is open until the server has it", shown.stream().filter(Frame::using)
                .allMatch(f -> f.drawn().cell() <= 56), "");
        checks.check("... never back", falls(shown) == 0, falls(shown));
        checks.check("... without a gap", gaps(film) == 0, gaps(film));
        checks.check("... and is gone right after", last(film).tick() - at <= 10, last(film).tick() - at);
        checks.check("... with no word", word(film) == 0, word(film));
        checks.check("it takes as long as it does", Math.abs(at - from - LONG) <= 4, at - from);
        // both between two ticks
        act(() -> {
            mouse.up(USE);
            mouse.down(USE);
        });
        checks.check("let go and pressed again, it is tried again", until(() -> says("taczspray.message.no_paint"), 6), "");
        release();
    }

    private void known() throws Exception {
        give(can(16), false, true);
        checks.check("let go early once a use was seen through: the ring only goes", early(10) == 0, "");
        checks.check("... and a second time soon says so", early(OVER) == 1, "");
        ticks(310);
        checks.check("... and not after a quarter of a minute", early(OVER) == 0, "");
    }

    /** Held a moment and let go. @return how much of the word was there in this time */
    private float early(int after) throws Exception {
        film();
        press();
        ticks(8);
        release();
        ticks(after);
        return word(cut());
    }

    private void taps() throws Exception {
        give(can(16), false, true);
        film();
        int second = 0;
        for (int k = 0; k < 10; k++) {
            int at = press();
            second = k == 1 ? at : second;
            ticks(1);
            release();
            ticks(3);
        }
        ticks(OVER);
        List<Frame> film = cut();
        List<Frame> on = between(film, second + 1, Integer.MAX_VALUE);
        checks.check("tapped on and on: the word is there, and does not blink", word(on) == 1 && gaps(on) == 0
                && on.get(0).drawn() != null, gaps(on));
        checks.check("tapped, it only begins", most(film) > 0 && most(film) <= 14, most(film));
        checks.check("... and is gone in a while", film.get(film.size() - 1).drawn() == null && left() == 16, left());
    }

    private void turnedDown() throws Exception {
        give(can(16), false, false);
        List<Frame> film = held(20);
        checks.check("with no gun there is no ring", last(film) == null && says("taczspray.message.gun_in_off_hand"),
                last(film));
        // what the client cannot know: it begins, and the server says no
        for (int ms : new int[]{0, LAG_MS}) {
            String far = ms == 0 ? "" : ", far away";
            ItemStack none = can(16);
            CanLabel.ofLook("no_such_look").writeTo(none);
            give(none, false, true);
            lag.set(ms);
            film = held(60);
            Frame last = last(film);
            int most = ms == 0 ? 5 : 18;
            checks.check("turned down by the server: gone at once, and stays so" + far, last == null
                    || last.tick() - film.get(0).tick() <= most, last + ", from " + film.get(0).tick());
            checks.check("... though the client went on" + far, film.stream().filter(Frame::using)
                    .mapToInt(Frame::tick).distinct().count() > 40 && (ms == 0 || last != null), last);
            checks.check("... and nothing done" + far, painted() == null && left() == 16, left());
            quiet();
        }
    }

    /** What is in hand changes while use is held. */
    private void takenAway() throws Exception {
        gone("another slot", () -> keys.press(GLFW.GLFW_KEY_2), 16);
        gone("dropped", () -> keys.press(GLFW.GLFW_KEY_Q), 1);
        gone("the inventory opened", () -> keys.press(GLFW.GLFW_KEY_E), 16);
        checks.check("... which stays open", on(() -> mc.screen != null), "");
        // the use goes on under it until it is closed; what is left of it then is not shown
        give(can(16), false, true);
        press();
        ticks(6);
        act(() -> keys.press(GLFW.GLFW_KEY_E));
        ticks(5);
        film();
        act(() -> keys.press(GLFW.GLFW_KEY_E));
        ticks(30);
        checks.check("the inventory closed again: nothing comes back", last(cut()) == null && painted() == null, painted());
        release();
        // while it says something
        give(can(16), false, true);
        early(1);
        early(1);
        ticks(6);
        checks.check("another slot while the word is there: it was", on(() -> SprayRing.drawn() != null
                && SprayRing.drawn().word() == 1), on(SprayRing::drawn));
        act(() -> keys.press(GLFW.GLFW_KEY_2));
        ticks(2);
        checks.check("... and is gone", on(SprayRing::drawn) == null, on(SprayRing::drawn));
    }

    private void gone(String what, Runnable by, int cans) throws Exception {
        give(can(cans), false, true);
        press();
        ticks(10);
        checks.check(what + ": there was a ring", on(SprayRing::drawn) != null, "");
        act(by);
        ticks(2);
        film();
        ticks(18);
        List<Frame> film = cut();
        checks.check(what + ": it is gone", last(film) == null, last(film));
        release();
    }

    private void hidden() throws Exception {
        give(can(16), false, true);
        act(() -> mc.options.hideGui = true);
        ticks(3);
        NativeImage before = on(() -> Screenshot.takeScreenshot(mc.getMainRenderTarget()));
        press();
        ticks(12);
        NativeImage with = on(() -> Screenshot.takeScreenshot(mc.getMainRenderTarget()));
        checks.check("the ring is not there while what is on the screen is hidden", on(() -> mc.player.isUsingItem())
                && changed(before, with) == 0, changed(before, with) + " pixels");
        release();
        act(() -> mc.options.hideGui = false);
        before.close();
        with.close();
    }

    /** Use on the keyboard, held down over the screen that comes; the game takes keys still down up again after it. */
    private void keyboard() throws Exception {
        KeyMapping use = mc.options.keyUse;
        InputConstants.Key was = on(use::getKey);
        InputConstants.Key key = InputConstants.Type.KEYSYM.getOrCreate(USE_KEY);
        act(() -> {
            use.setKey(key);
            KeyMapping.resetMapping();
        });
        try {
            give(can(16), false, true);
            act(() -> keys.down(USE_KEY));
            boolean done = until(() -> mc.screen instanceof RevealScreen, 80);
            checks.check("held on the keyboard: painted", done && left() == 15, left());
            act(() -> {
                mc.setScreen(null);
                // as KeyMapping.setAll has it with a real keyboard
                KeyMapping.set(key, true);
            });
            film();
            for (int k = 0; k < 45; k++) {
                act(() -> keys.repeat(USE_KEY));
            }
            List<Frame> film = cut();
            checks.check("held on over the screen: no other is begun", film.stream().noneMatch(Frame::using)
                    && last(film) == null && left() == 15 && on(use::isDown), left());
            // both between two ticks
            act(() -> {
                keys.up(USE_KEY);
                keys.down(USE_KEY);
            });
            checks.check("let go and pressed again at once, one is", until(() -> mc.player.isUsingItem(), 6), "");
            act(() -> keys.up(USE_KEY));
        } finally {
            act(() -> {
                keys.releaseAll();
                use.setKey(was);
                KeyMapping.resetMapping();
            });
        }
    }

    /** Another player's use begins and ends beside this one's. */
    private void others() throws Exception {
        give(can(16), false, true);
        RemotePlayer other = on(() -> new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "Other")));
        film();
        press();
        for (int k = 0; k < 5; k++) {
            ticks(3);
            act(() -> {
                ItemStack can = can(1);
                other.setItemInHand(InteractionHand.MAIN_HAND, can);
                other.startUsingItem(InteractionHand.MAIN_HAND);
                can.getItem().onUseTick(mc.level, other, can, LONG);
                other.releaseUsingItem();
                can.getItem().releaseUsing(can, mc.level, other, 5);
                can.getItem().onStopUsing(can, other, 5);
                can.getItem().finishUsingItem(can, mc.level, other);
            });
        }
        List<Frame> film = cut();
        checks.check("another player's does nothing to it", gaps(film) == 0 && falls(film) == 0 && most(film) > 20
                && word(film) == 0, gaps(film) + " gaps, " + falls(film) + " falls, " + most(film));
        boolean done = until(() -> mc.screen instanceof RevealScreen, 60);
        checks.check("... and its own is seen through", done, "");
        release();
    }

    private void faraway() throws Exception {
        // the end of a tap comes when the next use is already on, and ends that too: the game begins it again
        give(can(16), false, true);
        early(12);
        lag.set(LAG_MS);
        film();
        press();
        ticks(2);
        release();
        ticks(2);
        int from = press();
        boolean done = until(() -> mc.screen instanceof RevealScreen, 120);
        List<Frame> film = between(cut(), from + 2, Integer.MAX_VALUE);
        int resets = falls(film);
        checks.check("far away, a tap and then held: begun again once, as thought", resets == 1, resets);
        checks.check("... the ring never blinks", done && gaps(film) == 0, gaps(film));
        boolean even = true;
        for (int k = 1; k < film.size(); k++) {
            SprayRing.Drawn a = film.get(k - 1).drawn();
            SprayRing.Drawn b = film.get(k).drawn();
            if (a != null && b != null) {
                // it goes with time, and as the use is begun again it is as it was
                even &= b.word() <= a.word() && (b.cell() >= a.cell() || a.word() > 0.1f && b.word() > a.word() - 0.2f);
            }
        }
        checks.check("... nor does the word", word(film) > 0.9f && even, word(film));
        release();
        quiet();

        // only tapped: the use itself comes back from the server when it is let go of already
        give(can(16), false, true);
        early(1);
        quiet();
        lag.set(LAG_MS);
        film();
        press();
        ticks(1);
        release();
        ticks(OVER + 20);
        film = cut();
        checks.check("far away, only tapped: the word, and no blink", word(film) == 1 && gaps(film) == 0
                && film.get(film.size() - 1).drawn() == null, gaps(film));
        quiet();

        // ... and when that end comes after it is let go of, before the game's next tick says so
        give(can(16), false, true);
        early(1);
        press();
        ticks(3);
        film();
        act(() -> {
            mouse.up(USE);
            mc.player.stopUsingItem();
        });
        // the client did not tell the server, which would see it through
        server(p -> {
            p.stopUsingItem();
            return null;
        });
        ticks(20);
        film = cut();
        checks.check("ended for the client as it is let go of: the word all the same", word(film) == 1 && gaps(film) == 0
                && film.get(film.size() - 1).drawn() != null, last(film));

        // turned down, and another slot's used by the time that is told
        ItemStack none = can(16);
        CanLabel.ofLook("no_such_look").writeTo(none);
        give(none, false, true);
        server(p -> {
            p.getInventory().setItem(1, can(16));
            p.inventoryMenu.broadcastChanges();
            return null;
        });
        until(() -> mc.player.getInventory().getItem(1).is(ModItems.SPRAY_CAN.get()), 40);
        lag.set(LAG_MS);
        press();
        ticks(3);
        release();
        ticks(1);
        act(() -> keys.press(GLFW.GLFW_KEY_2));
        ticks(1);
        press();
        ticks(1);
        film();
        done = until(() -> mc.screen instanceof RevealScreen, 120);
        film = cut();
        checks.check("far away, what is told of another slot leaves this one's ring", done && gaps(film) == 0
                && most(film) >= 54, done + ", " + gaps(film) + ", " + most(film));
        release();
        quiet();

        // round as far as it goes and let go of, and pressed again before it is known what came of it
        for (boolean paint : new boolean[]{true, false}) {
            give(paint ? can(16) : new ItemStack(ModItems.PAINT_REMOVER.get(), 16), !paint, true);
            lag.set(LAG_MS);
            press();
            ticks(LONG + 2);
            release();
            ticks(2);
            press();
            ticks(80);
            checks.check("far away, pressed again too soon: only the one " + (paint ? "sprayed" : "taken off"), left() == 15
                    && (painted() != null) == paint && (paint || says("taczspray.message.removed")), left());
            release();
            quiet();
        }

        // held again while it was not known, on a key of the keyboard: those still down the game takes up again as the
        // screen closes
        give(can(16), false, true);
        lag.set(LAG_MS);
        press();
        ticks(LONG + 2);
        release();
        ticks(2);
        press();
        done = until(() -> mc.screen instanceof RevealScreen, 80);
        ticks(2);
        act(() -> {
            mc.setScreen(null);
            mc.options.keyUse.setDown(true);
        });
        ticks(LONG + 20);
        checks.check("far away, held again and over the screen: no other is begun", done && left() == 15
                && on(() -> mc.screen == null && !mc.player.isUsingItem()), done + ", " + left());
        act(() -> mc.options.keyUse.setDown(false));
        ticks(2);
        lag.set(0);
        ticks(8);
        press();
        ticks(3);
        checks.check("... let go of, one is", on(() -> mc.player.isUsingItem()), left());
        release();
        quiet();

        // let go of a little early, but that gets there late: it was seen through, and the next was begun before that
        // was known
        give(can(16), false, true);
        press();
        ticks(LONG / 2);
        lag.set(LAG_MS);
        ticks(LONG - LONG / 2 - 2);
        release();
        ticks(1);
        press();
        done = until(() -> mc.screen instanceof RevealScreen, 80);
        ticks(LONG + 20);
        checks.check("far away, begun again before the end was known: only the one sprayed", done && left() == 15,
                done + ", " + left());
        release();
        quiet();

        give(new ItemStack(ModItems.PAINT_REMOVER.get(), 16), true, true);
        lag.loseAnswers(true);
        film();
        from = press();
        ticks(LONG + 40);
        film = cut();
        lag.loseAnswers(false);
        Frame last = last(film);
        checks.check("no answer: the ring waits, whole, and goes", lag.lost() > 0 && most(film) == UseRing.CELLS
                && last != null && Math.abs(last.tick() - from - LONG - 25) <= 4, last + ", from " + from);
        checks.check("... and no other is begun", left() == 15 && says("taczspray.message.removed"), left());
        release();
    }

    /** Another player object: nothing tells that the last one's use is over. */
    private void death() throws Exception {
        server(p -> {
            p.serverLevel().getGameRules().getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, p.server);
            // or it goes for want of what is in hand
            p.serverLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, p.server);
            return null;
        });
        give(can(16), false, true);
        Object before = on(() -> mc.player);
        press();
        ticks(10);
        boolean was = on(SprayRing::drawn) != null;
        server(p -> {
            p.kill();
            return null;
        });
        // held until there is another player, who is told nothing of it
        boolean another = until(() -> {
            boolean is = mc.player != null && mc.player != before;
            if (is) {
                mouse.up(USE);
            }
            return is;
        }, 100);
        release();
        ticks(2);
        checks.check("dead while holding: the ring is gone", was && another && on(SprayRing::drawn) == null,
                on(SprayRing::drawn));
        give(can(16), false, true);
        List<Frame> film = held(10);
        checks.check("... and is there for the next", most(film) > 10, most(film));
    }

    /** The word in every language, at the smallest window. */
    private void languages() throws Exception {
        String was = on(DevWindow::language);
        give(can(16), false, true);
        act(() -> DevWindow.size(640, 480, 2));
        early(OVER);
        for (String code : List.of("zh_cn", "zh_tw", "en_us", "ja_jp", "ko_kr", "de_de", "fr_fr", "es_es", "it_it", "pt_br",
                "ca_es", "eu_es", "da_dk", "pl_pl", "ru_ru", "uk_ua", "tr_tr", "id_id", "vi_vn", "th_th")) {
            act(() -> DevWindow.language(code));
            press();
            ticks(5);
            release();
            ticks(8);
            float word = on(() -> SprayRing.drawn() == null ? 0 : SprayRing.drawn().word());
            int wide = on(() -> mc.font.width(Component.translatable(SprayRing.HOLD)));
            photograph(pictures.resolve("taczspray-ring-word-" + code + ".png"));
            checks.check(code + ": the word is there and has room", word == 1 && wide <= 200, word + ", " + wide + " wide");
        }
        act(() -> DevWindow.language(was));
    }

    // --- in a world of unlock mode

    private void alone() throws Exception {
        give(can(2), false, false);
        film();
        press();
        boolean done = until(() -> mc.screen instanceof UnlockResultScreen, 80);
        ticks(3);
        List<Frame> film = cut();
        checks.check("a can by itself: seen through, and nothing of the ring over what it gave", done && left() == 1
                && most(film) >= 54 && film.get(film.size() - 1).drawn() == null, most(film) + ", " + left());
        release();

        ItemStack one = can(16);
        String look = "waves";
        CanLabel.ofLook(look).writeTo(one);
        give(one, false, false);
        press();
        checks.check("a can of one finish unlocks it", until(() -> mc.screen instanceof UnlockResultScreen, 80)
                && left() == 15, left());
        act(() -> mc.setScreen(null));
        release();
        ticks(3);
        film();
        int from = press();
        ticks(80);
        Frame last = last(cut());
        String had = on(() -> Component.translatable("taczspray.message.had", ClientCatalog.lookName(look)).getString());
        checks.check("had already: nothing is used up, and it says why", left() == 15 && on(() -> shows(had)), had);
        // were it told that it worked, it would stay five ticks more
        checks.check("... the ring goes with it", last != null && Math.abs(last.tick() - from - LONG) <= 2,
                last + ", from " + from);
        release();

        give(new ItemStack(ModItems.SPRAY_CASE.get(), 2), false, false);
        press();
        checks.check("ten at once: seen through", until(() -> mc.screen instanceof UnlockResultScreen, 80) && left() == 1,
                left());
        checks.check("... with no ring over it", on(SprayRing::drawn) == null, "");
        release();
    }

    // --- pixels

    /** The ring laid over what was there: lit in part, and as it goes, clear and faint. */
    private void pixels(int width, int height) throws Exception {
        // what is behind the ring has to stay as it is, and the mist drifts
        ParticleStatus particles = on(() -> mc.options.particles().get());
        act(() -> {
            DevWindow.size(width, height, 2);
            mc.options.particles().set(ParticleStatus.MINIMAL);
        });
        ticks(40);
        // a use seen through, so that letting go early only has it go
        give(new ItemStack(ModItems.PAINT_REMOVER.get(), 16), true, true);
        press();
        until(() -> says("taczspray.message.removed"), 80);
        release();
        give(can(16), false, true);
        ticks(10);
        NativeImage before = on(() -> Screenshot.takeScreenshot(mc.getMainRenderTarget()));
        String at = width + " wide";
        laid(at + ", held", before, d -> d.cell() > 20 && d.strong() == 0 && d.alpha() == 1, 12, 0);
        // the one before was the first let go early: this one says so
        laid(at + ", let go early", before, d -> d.strong() == 1 && d.alpha() == 1 && d.cell() > 5, 12, OVER);
        give(new ItemStack(ModItems.PAINT_REMOVER.get(), 16), true, true);
        press();
        until(() -> says("taczspray.message.removed"), 80);
        release();
        give(can(16), false, true);
        laid(at + ", going", before, d -> d.strong() == 0 && d.alpha() > 0.25 && d.alpha() < 0.75, 12, 10);
        laid(at + ", coming to say so", before, d -> d.strong() > 0.2 && d.strong() < 0.8 && d.word() < 1, 2, OVER);
        before.close();
        act(() -> mc.options.particles().set(particles));
    }

    private void laid(String what, NativeImage before, Predicate<SprayRing.Drawn> when, int hold, int after)
            throws Exception {
        act(() -> want = when);
        press();
        ticks(hold);
        release();
        ticks(Math.max(4, after));
        Shot got = on(() -> {
            Shot s = shot;
            shot = null;
            want = null;
            return s;
        });
        if (!checks.check(what + ": there is such a frame", got != null, "")) {
            return;
        }
        log("{}: {}", what, got.drawn());
        SprayRing.Drawn d = got.drawn();
        int scale = 2;
        // the game's crosshair, 15 wide and high, and the ring round it on the same middle
        int left = (got.image().getWidth() / scale - 15) / 2 - (UseRing.SIDE - 15) / 2;
        int top = (got.image().getHeight() / scale - 15) / 2 - (UseRing.SIDE - 15) / 2;
        int worst = 0;
        int inked = 0;
        StringBuilder off = new StringBuilder();
        // one more all round: nothing is beside it either
        for (int y = -1; y <= UseRing.SIDE; y++) {
            for (int x = -1; x <= UseRing.SIDE; x++) {
                boolean in = x >= 0 && y >= 0 && x < UseRing.SIDE && y < UseRing.SIDE;
                // the ring, and what makes the rest of it clear over that
                int texel = in ? texel(d, false, x, y) : 0;
                int more = in ? texel(d, true, x, y) : 0;
                double a = (texel >>> 24) / 255.0 * d.alpha();
                double b = (more >>> 24) / 255.0 * d.alpha() * d.strong();
                inked += a > 0 ? 1 : 0;
                int was = before.getPixelRGBA((left + x) * scale + 1, (top + y) * scale + 1);
                int is = got.image().getPixelRGBA((left + x) * scale + 1, (top + y) * scale + 1);
                int here = 0;
                for (int c = 0; c < 24; c += 8) {
                    double due = (texel >> c & 0xFF) * a + (was >> c & 0xFF) * (1 - a);
                    due = (more >> c & 0xFF) * b + due * (1 - b);
                    here = Math.max(here, (int) Math.round(Math.abs(due - (is >> c & 0xFF))));
                }
                worst = Math.max(worst, here);
                if (here > 3) {
                    off.append(' ').append(x).append(',').append(y).append(':').append(here);
                }
            }
        }
        int wide = on(() -> mc.font.width(Component.translatable(SprayRing.HOLD)));
        int white = 0;
        for (int y = top + 26; y < top + 40; y++) {
            for (int x = left + 11 - wide / 2 - 4; x < left + 11 + wide / 2 + 4; x++) {
                int is = got.image().getPixelRGBA(x * scale + 1, y * scale + 1);
                // the game's white letters are not quite
                white += Math.min(is & 0xFF, Math.min(is >> 8 & 0xFF, is >> 16 & 0xFF)) >= 240 ? 1 : 0;
            }
        }
        if (d.word() == 0 || d.word() == 1) {
            checks.check(what + ": " + (d.word() == 1 ? "the word is under it" : "nothing is under it"),
                    d.word() == 1 ? white > 60 : white == 0, white + " white pixels");
        }
        checks.check(what + ": as it should look", worst <= 3 && inked > 60, "off by " + worst + " of 255 at most, "
                + inked + " pixels" + off);
        if (!off.isEmpty()) {
            String name = "taczspray-ring-off-" + what.replaceAll("[^a-z0-9]+", "-");
            got.image().writeToFile(pictures.resolve(name + ".png"));
            before.writeToFile(pictures.resolve(name + "-before.png"));
        }
        got.image().close();
    }

    private int texel(SprayRing.Drawn d, boolean strong, int x, int y) {
        return picture.getPixelRGBA(UseRing.across(d.cell(), strong) + x, UseRing.down(d.cell(), strong) + y);
    }

    /** Pixels of the middle that are not the same. */
    private static int changed(NativeImage a, NativeImage b) {
        int out = 0;
        for (int y = a.getHeight() / 2 - 40; y < a.getHeight() / 2 + 60; y++) {
            for (int x = a.getWidth() / 2 - 60; x < a.getWidth() / 2 + 60; x++) {
                out += a.getPixelRGBA(x, y) == b.getPixelRGBA(x, y) ? 0 : 1;
            }
        }
        return out;
    }

    // --- the player

    private static ItemStack can(int of) {
        return new ItemStack(ModItems.SPRAY_CAN.get(), of);
    }

    /** Nothing pressed, nothing used, no ring; this in the first slot and in hand, a gun in the other or nothing. */
    private void give(ItemStack main, boolean painted, boolean gun) throws Exception {
        quiet();
        ItemStack of = main.copy();
        server(p -> {
            p.setGameMode(GameType.SURVIVAL);
            Inventory all = p.getInventory();
            all.clearContent();
            all.setItem(0, of);
            all.setItem(1, new ItemStack(Items.STICK));
            if (gun) {
                ItemStack it = DevGuns.make(GUN);
                if (painted) {
                    FinishTag.write(FinishTables.current().roll(GUN, FinishTable.Pool.of("sakura"), () -> 0.5)
                            .orElseThrow(), it);
                }
                p.setItemInHand(InteractionHand.OFF_HAND, it);
            }
            p.inventoryMenu.broadcastChanges();
            return null;
        });
        act(() -> mc.player.getInventory().selected = 0);
        if (!until(() -> mc.player.getMainHandItem().is(main.getItem()) && mc.player.getMainHandItem().getCount()
                == main.getCount() && (FinishTables.gunId(mc.player.getOffhandItem()) != null) == gun
                && (FinishTag.of(mc.player.getOffhandItem()) != null) == painted, PATIENCE)) {
            throw new IllegalStateException("the client does not have what it was given");
        }
        // what was said before is not what is said now
        act(() -> mc.gui.setOverlayMessage(Component.empty(), false));
        ticks(5);
    }

    private void quiet() throws Exception {
        act(() -> {
            mouse.up(USE);
            keys.releaseAll();
            mc.setScreen(null);
        });
        ticks(1);
        if (!until(() -> !mc.player.isUsingItem() && SprayRing.drawn() == null, 200)) {
            throw new IllegalStateException("the ring does not go: " + on(SprayRing::drawn));
        }
        // whatever is still on its way
        ticks(on(() -> lag != null) ? 14 : 0);
        lag.set(0);
        ticks(8);
    }

    private int press() throws Exception {
        return at(() -> mouse.down(USE));
    }

    private int release() throws Exception {
        return at(() -> mouse.up(USE));
    }

    private int at(Runnable what) throws Exception {
        return on(() -> {
            what.run();
            return now();
        });
    }

    private List<Frame> held(int ticks) throws Exception {
        film();
        press();
        ticks(ticks);
        List<Frame> film = cut();
        release();
        return film;
    }

    /** The finish of the gun in the off hand, as the server has it. */
    private Object painted() throws Exception {
        return server(p -> FinishTag.of(p.getOffhandItem()));
    }

    /** How many of what is in hand are left, as the server has it. */
    private int left() throws Exception {
        return server(p -> p.getMainHandItem().getCount());
    }

    private boolean says(String key) {
        return shows(Component.translatable(key).getString());
    }

    /** Whether this is said over the hotbar. */
    private boolean shows(String text) {
        try {
            return KeysCheck.holds(mc.gui, Gui.class, c -> c instanceof Component t && t.getString().equals(text));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    // --- frames

    private int now() {
        return mc.gui.getGuiTicks();
    }

    private void film() throws Exception {
        act(() -> {
            frames.clear();
            filming = true;
        });
    }

    private List<Frame> cut() throws Exception {
        return on(() -> {
            filming = false;
            return List.copyOf(frames);
        });
    }

    /** From this tick on, before that one. */
    private static List<Frame> between(List<Frame> film, int from, int to) {
        return film.stream().filter(f -> f.tick() > from && f.tick() <= to).toList();
    }

    private static Frame last(List<Frame> film) {
        return film.stream().filter(f -> f.drawn() != null).reduce((a, b) -> b).orElse(null);
    }

    private static int most(List<Frame> film) {
        return film.stream().filter(f -> f.drawn() != null).mapToInt(f -> f.drawn().cell()).max().orElse(0);
    }

    private static float word(List<Frame> film) {
        return (float) film.stream().filter(f -> f.drawn() != null).mapToDouble(f -> f.drawn().word()).max().orElse(0);
    }

    /** How often less is lit than in the frame before. */
    private static int falls(List<Frame> film) {
        int out = 0;
        for (int k = 1; k < film.size(); k++) {
            SprayRing.Drawn a = film.get(k - 1).drawn();
            SprayRing.Drawn b = film.get(k).drawn();
            out += a != null && b != null && b.cell() < a.cell() ? 1 : 0;
        }
        return out;
    }

    /** Frames without the ring between two with it. */
    private static int gaps(List<Frame> film) {
        int out = 0;
        int open = 0;
        boolean begun = false;
        for (Frame f : film) {
            if (f.drawn() != null) {
                out += open;
                open = 0;
                begun = true;
            } else if (begun) {
                open++;
            }
        }
        return out;
    }
}
