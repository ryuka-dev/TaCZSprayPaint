package io.github.ryukadev.taczspray.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.ReleaseFamily;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.UnlockSync;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.FinishesScreen;
import io.github.ryukadev.taczspray.client.ui.Approved;
import io.github.ryukadev.taczspray.client.ui.Node;
import io.github.ryukadev.taczspray.client.ui.Route;
import io.github.ryukadev.taczspray.client.ui.Rules;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import io.github.ryukadev.taczspray.client.ui.Sweep;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

/**
 * A check of the screens of unlock mode, in a single-player world of that mode. The player is made on the server: a
 * record in the world's own store and guns in their own pockets, never something told to the screen. The mouse and the
 * keys go in where the game takes them. Not part of the mod's behaviour.
 */
abstract class ScreenScript extends Script {
    public static final String PICTURES = "taczspray.dev.screens.pictures";
    /** Ticks after something was pressed: longer than a button that has just come takes no press. */
    protected static final int AFTER_PRESS = 12;
    /** Ticks the server's answer may take, and what is drawn after it. */
    protected static final int PATIENCE = 400;
    /** Ticks a reel may take to stop and tell what it was. */
    protected static final int REEL = 400;
    /** What the ids of the series made here begin with. */
    private static final String SERIES = "check_";
    protected final DevKeys keys = new DevKeys();
    protected final DevMouse mouse = new DevMouse();

    private final Set<Path> series = new HashSet<>();
    /** Done as the next frame starts, and where that frame is then photographed to; null for nothing. */
    private volatile Runnable beforeFrame;
    private volatile Path frameTo;

    protected ScreenScript(String name, int mostMinutes) {
        super(name, mostMinutes);
    }

    /** What is checked. No real key and no real mouse has a part in it. */
    protected abstract void check() throws Exception;

    @Override
    protected final void run() throws Exception {
        act(() -> {
            mouse.take();
            keys.take();
        });
        try {
            check();
        } finally {
            for (Path file : series) {
                Files.deleteIfExists(file);
            }
            log("kept out: {} of a real mouse, {} of a real keyboard", mouse.keptOut(), keys.keptOut());
        }
    }

    @Override
    protected void frameStarts(long now) {
        Runnable work = beforeFrame;
        beforeFrame = null;
        if (work != null) {
            work.run();
        }
    }

    @Override
    protected void frameDrawn() {
        Path to = frameTo;
        if (to != null && beforeFrame == null) {
            shoot(to);
            frameTo = null;
        }
    }

    // --- the pictures

    /** The release the pictures were made for: an older one has fewer guns, and none of the finishes painted by hand. */
    private static final String PICTURED = "1.2.0";

    protected static boolean asPictured() {
        return ReleaseFamily.compare(TaczRelease.version(), PICTURED) >= 0;
    }

    /** The approved pictures; on an older TaCZ with its own guns and looks in them. Once the client knows the server. */
    protected final Approved.Server approved() throws Exception {
        Approved.Server pictures = new Approved.Server(Path.of(System.getProperty(PICTURES)));
        if (asPictured()) {
            return pictures;
        }
        Approved.Server own = on(() -> {
            RulesWire.Rules rules = ClientUnlocks.rules();
            return pictures.on(ClientUnlocks.projection().table(), new Rules(rules.rules(), rules.pools()));
        });
        log("the pictures are of a later TaCZ: with this one's guns and looks, {}", own.instead());
        return own;
    }

    // --- the player

    /** In unlock mode, as the client knows it; nothing else can be checked where it is not. */
    protected final boolean unlockMode() throws Exception {
        boolean known = until(() -> ClientCatalog.known() && ClientUnlocks.own() != null, PATIENCE);
        Mode mode = on(ClientCatalog::mode);
        return checks.check("the client knows the world is in unlock mode", known && mode == Mode.UNLOCK, mode);
    }

    /**
     * Has the server's player be so and carry these guns, in that order from the first slot on, and nothing else; the
     * first of them in hand. Comes back when the client has it all.
     *
     * @param painted of the guns, those with paint on them, to its look
     */
    protected final void player(UnaryOperator<UnlockRecord> change, List<String> guns, Map<String, String> painted)
            throws Exception {
        act(() -> mc.setScreen(null));
        server(p -> {
            p.setGameMode(GameType.CREATIVE);
            Inventory all = p.getInventory();
            all.clearContent();
            for (int i = 0; i < guns.size(); i++) {
                ItemStack gun = DevGuns.make(guns.get(i));
                String look = painted.get(guns.get(i));
                if (look != null) {
                    FinishTag.write(FinishTables.current().roll(guns.get(i), FinishTable.Pool.of(look), () -> 0.5)
                            .orElseThrow(), gun);
                }
                all.setItem(i, gun);
            }
            p.inventoryMenu.broadcastChanges();
            // known of already: no line in the chat over what is photographed
            if (UnlockStore.change(p.getUUID(), r -> change.apply(r).withName(r.name())
                    .withSeen(UnlockRecord.SEEN_UNLOCK).withSeen(UnlockRecord.SEEN_SPRAY)).isEmpty()) {
                throw new IllegalStateException("the record cannot be changed");
            }
            return null;
        });
        act(() -> mc.player.getInventory().selected = 0);
        if (!until(() -> carried().equals(guns), PATIENCE)) {
            throw new IllegalStateException("the client has " + on(this::carried) + ", not " + guns);
        }
        settle();
    }

    private List<String> carried() {
        List<String> out = new ArrayList<>();
        Inventory all = mc.player.getInventory();
        for (int i = 0; i < all.getContainerSize(); i++) {
            String id = FinishTables.gunId(all.getItem(i));
            if (id != null) {
                out.add(id);
            }
        }
        return out;
    }

    /** The player's record as the server has it now. */
    protected final UnlockRecord record() throws Exception {
        return server(p -> UnlockStore.get(p.getUUID()));
    }

    /** What the server has of the player that its client is told. */
    private record Told(String views, Map<String, Long> balances, Map<String, Integer> pity, TreeSet<String> unlocked) {
    }

    /** Waits until nothing is asked any more and the client has what the server has. @throws when it does not come */
    protected final void settle() throws Exception {
        Told server = null;
        for (int k = 0; k < PATIENCE; k++) {
            Told now = server(p -> {
                UnlockRecord r = UnlockStore.get(p.getUUID());
                return new Told(UnlockSync.digest(), r.balances(), r.pity(), new TreeSet<>(r.unlocked()));
            });
            if (now.equals(server) && on(() -> now.equals(client()) && quiet())) {
                // seen by the screen at its next tick
                ticks(2);
                return;
            }
            server = now;
        }
        throw new IllegalStateException("the client does not come to have what the server has: " + on(ScreenScript::client)
                + ", not " + server);
    }

    private static Told client() {
        UnlockProjection p = ClientUnlocks.projection();
        UnlockWire.Mine mine = p.mine();
        return mine == null ? null : new Told(p.digest(), mine.balances(), mine.pity(), new TreeSet<>(mine.unlocked()));
    }

    /** Nothing under way to the server, and nothing still to be sent. */
    private static boolean quiet() {
        UnlockProjection.View own = ClientUnlocks.own();
        return ClientUnlocks.asking().waiting() == null && own != null
                && ClientUnlocks.wishes().over(own.config()).equals(own.config());
    }

    // --- the screen

    /** The screen of the player's finishes, open now. Game thread. */
    protected final FinishesScreen shown() {
        if (mc.screen instanceof FinishesScreen f) {
            return f;
        }
        throw new IllegalStateException("open is " + mc.screen);
    }

    protected final void open() throws Exception {
        act(FinishesScreen::open);
        act(this::shown);
    }

    /**
     * Goes with the mouse to what the picture shows, from wherever the open screen is.
     *
     * @return why it did not come there; null when it did
     */
    protected final String go(Approved to) throws Exception {
        for (int k = 0; k < 60; k++) {
            settle();
            Approved.Step step = on(() -> to.next(shown().state()));
            if (step == null) {
                return on(() -> to.reached(shown().state()));
            }
            act(() -> {
                if (step instanceof Approved.Step.Press p) {
                    mouse.click(p.x(), p.y());
                } else if (step instanceof Approved.Step.Point p) {
                    mouse.move(p.x(), p.y());
                } else if (step instanceof Approved.Step.Wheel w) {
                    mouse.wheel(w.x(), w.y(), w.notches());
                }
            });
            ticks(step instanceof Approved.Step.Press ? AFTER_PRESS : 2);
        }
        return "it goes on and on, next is " + on(() -> to.next(shown().state()));
    }

    /** Presses a node of the open screen with the mouse. */
    protected final void click(String node) throws Exception {
        settle();
        act(() -> {
            Node n = shown().scene().node(node);
            if (n == null || !n.enabled()) {
                throw new IllegalStateException(n == null ? "no " + node : node + " cannot be pressed: " + n.why());
            }
            click(n, n.moving() ? shown().state().scroll() : 0);
        });
        ticks(AFTER_PRESS);
    }

    /** Game thread. */
    protected final void click(Node n, int scrolled) {
        mouse.click(n.x() + n.w() / 2, n.y() + n.h() / 2 - scrolled);
    }

    /** Takes the focus to a node, key by key, and sees that it goes where it is to. */
    protected final void focus(String node) throws Exception {
        List<Sweep.Way> way = on(() -> Route.to(shown().state(), node));
        if (way == null) {
            throw new IllegalStateException("no way with the keys to " + node + " from " + on(this::focused));
        }
        go(way);
        String now = on(this::focused);
        if (!node.equals(now)) {
            throw new IllegalStateException("the keys " + way + " lead to " + now + ", not to " + node);
        }
        // the game's own focus too, which the narrator and a controller go by: on what cannot be pressed as well
        String game = on(() -> {
            if (!(shown().getFocused() instanceof AbstractWidget w)) {
                return "on " + shown().getFocused();
            }
            return !w.isFocused() ? "not told so" : w.isActive() ? null : "out of view: at " + w.getY() + ", "
                    + shown().state().scroll() + " down of " + shown().scene().scroll();
        });
        if (game != null) {
            throw new IllegalStateException("the focus is on " + node + ", the game's is " + game);
        }
    }

    /** Presses the keys that go those ways, one each tick. */
    protected final void go(List<Sweep.Way> way) throws Exception {
        for (Sweep.Way w : way) {
            act(() -> {
                switch (w) {
                    case NEXT -> keys.press(GLFW.GLFW_KEY_TAB);
                    case PREVIOUS -> keys.press(GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_LEFT_SHIFT);
                    case UP -> keys.press(GLFW.GLFW_KEY_UP);
                    case DOWN -> keys.press(GLFW.GLFW_KEY_DOWN);
                    case LEFT -> keys.press(GLFW.GLFW_KEY_LEFT);
                    case RIGHT -> keys.press(GLFW.GLFW_KEY_RIGHT);
                }
            });
        }
    }

    /** The key of the node with the focus. Game thread. */
    protected final String focused() {
        Node n = shown().state().focused();
        return n == null ? null : n.key();
    }

    /** Waits until every picture on the screen is there: no more are made, and none is waited for. */
    protected final boolean pictures() throws Exception {
        long before = -1;
        for (int k = 0, still = 0; k < PATIENCE; k++) {
            long now = on(() -> waited() ? -1 : ScreenCounts.textures());
            still = now >= 0 && now == before ? still + 1 : 0;
            before = now;
            if (still == 10) {
                return true;
            }
        }
        return false;
    }

    private static boolean waited() {
        var textures = FinishTextures.instance().queue();
        var regions = ClientRegions.stats();
        return textures.reads() + textures.textures() + textures.handed() + textures.uploading() > 0
                || regions != null && regions.waiting() > 0;
    }

    /** The last frame drawn, whole, without what the game says in its corner (a recipe unlocked). */
    protected final void photograph(Path to) throws Exception {
        act(() -> mc.getToasts().clear());
        ticks(1);
        act(() -> shoot(to));
    }

    /** The next frame drawn, with something done right before it that does not last. */
    protected final void photograph(Path to, Runnable before) throws Exception {
        act(() -> mc.getToasts().clear());
        ticks(1);
        act(() -> {
            frameTo = to;
            beforeFrame = before;
        });
        if (!until(() -> frameTo == null, PATIENCE)) {
            throw new IllegalStateException("no frame was drawn");
        }
    }

    private void shoot(Path to) {
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            Files.createDirectories(to.getParent());
            image.writeToFile(to);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // --- a series to draw from

    /**
     * The key of a series of these looks, which the server has from now on: a pack's owner writes such a file. A look
     * comes of it by the grades' weights and, in its grade, by chance.
     */
    protected final String series(String id, List<String> looks, int... grades) throws Exception {
        String key = UnlockPool.seriesKey(SERIES + id);
        Path file = FinishTables.folder().resolve("series").resolve(SERIES + id + ".json");
        if (series.add(file)) {
            JsonObject json = new JsonObject();
            json.addProperty("v", 1);
            json.addProperty("name", "Check " + id);
            JsonArray of = new JsonArray();
            looks.forEach(of::add);
            json.add("looks", of);
            JsonArray weights = new JsonArray();
            for (int g : grades) {
                weights.add(g);
            }
            json.add("grades", weights);
            JsonObject price = new JsonObject();
            price.addProperty("price", 140);
            price.addProperty("ten_price", 1400);
            json.add("credits", price);
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        } else if (on(() -> ClientUnlocks.rules().pools().all().containsKey(key))) {
            return key;
        }
        reload();
        if (!until(() -> ClientUnlocks.rules() != null && ClientUnlocks.rules().pools().all().containsKey(key),
                PATIENCE)) {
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
    protected final void forgetSeries() throws Exception {
        if (series.isEmpty()) {
            return;
        }
        for (Path file : series) {
            Files.deleteIfExists(file);
        }
        series.clear();
        reload();
        if (!until(() -> ClientUnlocks.rules().pools().all().keySet().stream().noneMatch(k -> k.contains(SERIES)),
                PATIENCE)) {
            throw new IllegalStateException("the client still has the pools " + on(() -> ClientUnlocks.rules().pools()
                    .all().keySet()));
        }
    }
}
