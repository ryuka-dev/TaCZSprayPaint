package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.gui.GunPackProgressScreen;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.client.gui.GunSmithTableScreen;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.client.perf.PerfText;
import io.github.ryukadev.taczspray.client.region.AheadGate;
import io.github.ryukadev.taczspray.client.region.AheadGate.Prewarm;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Gun;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Wishes;
import io.github.ryukadev.taczspray.client.region.LastGuns;
import io.github.ryukadev.taczspray.client.region.RegionCache;
import io.github.ryukadev.taczspray.client.region.RegionService;
import io.github.ryukadev.taczspray.region.GunInputs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * When regions are worked out before anything asks for them, and of which guns: tells the {@link AheadGate} what the
 * game is doing, and the {@link RegionService} which guns the player may come to see painted. On the title screen
 * those are the mod's own (and every pack's, where the player says so); in a world the guns carried, those seen on
 * other players, and every gun of the server's that a finish goes on. Render thread.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class ClientAhead {
    /** Development: {@code off} for nothing worked out ahead, whatever the player's settings say, to time the rest. */
    static final String PREWARM = "taczspray.dev.prewarm";
    /**
     * Development: {@code true} works the guns of the world out again and again while it is played, not only on
     * screens, each time as if none were kept and into a folder of its own: to measure what that costs the game.
     */
    static final String LOOP = "taczspray.dev.aheadLoop";
    /**
     * Development: {@code true} begins one region as {@link #LOOP} does and leaves it half way for as long as the game
     * runs: to measure what one that stands still costs.
     */
    static final String PARK = "taczspray.dev.aheadPark";
    /** What is done of a region by then: a good part of a gun of the default packs, and not yet all. */
    private static final long PARK_WORK = 50_000_000;
    static final AheadGate GATE = new AheadGate(System::nanoTime);
    /** Under the game's directory, beside the regions. */
    private static final String LAST_GUNS = "taczspray-cache/last-guns.txt";
    private static final String LOOP_DIR = "taczspray-cache/regions-loop";
    /** The share of what may be kept on disk that the guns of the list may take: they never drive out one another. */
    private static final int ON_DISK_PERCENT = 95;
    private static final boolean OFF = "off".equals(System.getProperty(PREWARM));
    private static final boolean PARKING = Boolean.getBoolean(PARK);
    private static final boolean LOOPING = Boolean.getBoolean(LOOP) || PARKING;
    /** Ticks between two looks at what is carried, while the gate is open. */
    private static final int EVERY = 10;
    /** Ticks between two looks at what others carry, in a world. */
    private static final int SEEN_EVERY = 20;
    private static final int MOST_SEEN = 256;

    /** The guns seen in other players' hands on this server, the first seen first. */
    private static final Set<Gun> SEEN = new LinkedHashSet<>();
    /** The connection they were seen on. */
    @Nullable
    private static Object server;
    @Nullable
    private static Paintable paintable;
    /** Asked once: it may change while the game runs, and is not worth asking for each tick. */
    private static final boolean FEW = AheadGate.few(Runtime.getRuntime().availableProcessors());
    private static int ticks;
    private static boolean parked;

    /** Every gun a finish goes on here, and what that was found from. */
    private record Paintable(long index, LookTable table, boolean unlock, List<Gun> guns) {
    }

    private ClientAhead() {
    }

    /** @param own the mod's own guns, by their short names; @param onDisk what the kept regions may take on disk */
    static RegionService.Ahead settings(Path game, Set<String> own, long onDisk) {
        return new RegionService.Ahead(GATE, new LastGuns(game.resolve(LAST_GUNS), own), GunFilesReader::displays,
                ClientAhead::threads, onDisk / 100 * ON_DISK_PERCENT,
                RegionService.parkedMost(Runtime.getRuntime().maxMemory()),
                LOOPING ? () -> RegionCache.emptied(game.resolve(LOOP_DIR), onDisk) : null);
    }

    private static Prewarm prewarm() {
        return OFF ? Prewarm.OFF : PlayerSettings.prewarm();
    }

    /** At once on the title screen: the mod's own guns take a minute one by one, those of every pack much longer. */
    private static int threads() {
        return prewarm() == Prewarm.ALL_GUNS ? PlayerSettings.titleThreads() : 1;
    }

    private static AheadGate.Facts facts(@Nullable Screen screen) {
        Minecraft mc = Minecraft.getInstance();
        return new AheadGate.Facts(prewarm(), ClientRegions.baking() ? AheadGate.Screen.BUSY : kind(screen),
                mc.level != null, mc.player != null, mc.getSingleplayerServer() != null, mc.getConnection() != null,
                mc.getOverlay() != null, ClientCatalog.known(), LOOPING && !parked, FEW);
    }

    private static AheadGate.Screen kind(@Nullable Screen screen) {
        if (screen == null) {
            return AheadGate.Screen.NONE;
        }
        // the second is what the game shows instead on its very first start
        if (screen instanceof TitleScreen || screen instanceof AccessibilityOnboardingScreen) {
            return AheadGate.Screen.TITLE;
        }
        // the game itself is at work behind these: a world is read in, joined or left, a gun pack fetched
        if (screen instanceof LevelLoadingScreen || screen instanceof ReceivingLevelScreen
                || screen instanceof ProgressScreen || screen instanceof ConnectScreen
                || screen instanceof GenericMessageScreen || screen instanceof ServerReconfigScreen
                || screen instanceof GunPackProgressScreen) {
            return AheadGate.Screen.LOADING;
        }
        // a line typed while the game goes on
        if (screen instanceof ChatScreen) {
            return AheadGate.Screen.BUSY;
        }
        // guns are drawn on these, close up and moving: this mod's, and TaCZ's
        if (screen instanceof DrawsGuns || screen instanceof GunRefitScreen || screen instanceof GunSmithTableScreen) {
            return AheadGate.Screen.BUSY;
        }
        return AheadGate.Screen.OTHER;
    }

    @SubscribeEvent
    public static void opening(ScreenEvent.Opening event) {
        GATE.shut(() -> facts(event.getNewScreen()));
    }

    @SubscribeEvent
    public static void closing(ScreenEvent.Closing event) {
        GATE.shut();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        ticks++;
        Minecraft mc = Minecraft.getInstance();
        if (PARKING && !parked) {
            park();
        }
        GATE.tick(() -> facts(mc.screen));
        look(mc);
        if (ticks % EVERY == 0) {
            GATE.ifOpen(state -> ClientRegions.ahead(wishes(mc, state)));
        }
    }

    /** What was measured beside is as it was meant to be: one still half way, or rounds up to the end. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void shuttingDown(GameShuttingDownEvent event) {
        RegionService.AheadStats s = LOOPING ? ClientRegions.aheadStats() : null;
        if (s != null) {
            TaczSpray.LOG.info("Region: ahead: as the game closes, {} rounds: {}", s.rounds(), PerfText.ahead(s));
        }
    }

    private static void park() {
        RegionService.AheadStats s = ClientRegions.aheadStats();
        if (s != null && s.working() && s.work() >= PARK_WORK) {
            parked = true;
            TaczSpray.LOG.info("Region: ahead: one is left half way: {}", PerfText.ahead(s));
        }
    }

    /** What others carry is seen while playing, and worked out once a screen is open. */
    private static void look(Minecraft mc) {
        Object now = mc.getConnection();
        if (now != server) {
            server = now;
            SEEN.clear();
            paintable = null;
        }
        if (mc.level == null || mc.player == null || ticks % SEEN_EVERY != 0 || prewarm() == Prewarm.OFF) {
            return;
        }
        List<AbstractClientPlayer> players = mc.level.players();
        for (int i = 0; i < players.size() && SEEN.size() < MOST_SEEN; i++) {
            AbstractClientPlayer other = players.get(i);
            if (other != mc.player) {
                add(SEEN, other.getMainHandItem());
                add(SEEN, other.getOffhandItem());
            }
        }
    }

    /** @param state what the gate is open in: in any but the title screen's there is a player */
    private static Wishes wishes(Minecraft mc, AheadGate.State state) {
        if (state == AheadGate.State.TITLE) {
            return new Wishes(List.of(), List.of(), own(), prewarm() == Prewarm.ALL_GUNS);
        }
        Set<Gun> carried = new LinkedHashSet<>();
        Inventory inventory = mc.player.getInventory();
        add(carried, mc.player.getMainHandItem());
        add(carried, mc.player.getOffhandItem());
        // the hotbar comes first
        for (int i = 0; i < inventory.items.size(); i++) {
            add(carried, inventory.items.get(i));
        }
        // one seen before the server's table came may be on it, or not any more
        List<Gun> seen = SEEN.stream().filter(gun -> gun.display() == null || onTable(gun.gun())).toList();
        return new Wishes(List.copyOf(carried), seen, paintable(), false);
    }

    private static List<Gun> own() {
        return ClientRegions.own().stream().map(gun -> new Gun(gun, null)).toList();
    }

    /** A gun that a finish goes on here, whether or not it has one. */
    private static void add(Set<Gun> guns, ItemStack stack) {
        String id = stack.isEmpty() ? null : FinishTables.gunId(stack);
        if (id == null) {
            return;
        }
        if (UnlockFacts.known(id)) {
            guns.add(new Gun(id.substring(GunInputs.NAMESPACE.length() + 1), null));
        } else if (onTable(id)) {
            String display = PackGuns.display(stack, id);
            if (!display.isEmpty()) {
                guns.add(new Gun(id, display));
            }
        }
    }

    /** Whether the server's table has a gun the mod has no rules for: in unlock mode only. */
    private static boolean onTable(String gun) {
        return ClientCatalog.mode() == Mode.UNLOCK && ClientUnlocks.projection().table().packGuns().contains(gun);
    }

    private static List<Gun> paintable() {
        LookTable table = ClientUnlocks.projection().table();
        boolean unlock = ClientCatalog.mode() == Mode.UNLOCK;
        Paintable known = paintable;
        if (known == null || known.index() != ClientRegions.index() || known.table() != table
                || known.unlock() != unlock) {
            List<Gun> guns = new ArrayList<>();
            for (String gun : ClientRegions.own()) {
                if (display(GunInputs.NAMESPACE + ":" + gun) != null) {
                    guns.add(new Gun(gun, null));
                }
            }
            if (unlock) {
                for (String gun : table.packGuns()) {
                    String display = display(gun);
                    if (display != null) {
                        guns.add(new Gun(gun, display));
                    }
                }
            }
            known = new Paintable(ClientRegions.index(), table, unlock, List.copyOf(guns));
            paintable = known;
        }
        return known.guns();
    }

    /** The display file the server's index draws a gun from; null for a gun it does not have, or without one. */
    @Nullable
    private static String display(String gun) {
        ResourceLocation id = ResourceLocation.tryParse(gun);
        return id == null ? null : TimelessAPI.getCommonGunIndex(id).map(i -> i.getPojo().getDisplay())
                .map(ResourceLocation::toString).orElse(null);
    }
}
