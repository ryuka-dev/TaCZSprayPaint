package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.item.IGun;
import io.github.ryukadev.taczspray.net.CatalogMessage;
import io.github.ryukadev.taczspray.net.CustomLookMessage;
import io.github.ryukadev.taczspray.net.Network;
import io.github.ryukadev.taczspray.net.PicturePartMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The server's finish table and what the server owner added to it. The table is read from
 * {@code data/taczspray/finish_table.json} with the other data packs (so a data pack can replace it); the owner's
 * series from {@code config/taczspray/series/*.json}, their own finishes from {@code config/taczspray/finishes/}, their
 * odds and which series a plain can draws from from {@link Settings}. All on start and on {@code /reload}. A table that
 * fails to read keeps the one before it (until one has read, nothing can be sprayed); a series or a finish that fails
 * to read is left out and logged, the others load.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class FinishTables extends SimplePreparableReloadListener<FinishTables.Loaded> {
    private static final ResourceLocation FILE = TaczSpray.id("finish_table.json");
    /** The table as the data pack has it, before the owner's odds and finishes. */
    private static volatile FinishTable read = FinishTable.EMPTY;
    private static volatile FinishOffer offer = FinishOffer.EMPTY;
    /** Whether wear shows, and the least wear of each finish of {@link #offer} when it does not. */
    private static volatile WearDisplay wear = WearDisplay.SHOWN;
    /** The owner's unlock-mode rules, read with the rest (whatever the world's mode: they are cheap to read). */
    private static volatile UnlockRules unlock = UnlockRules.DEFAULT;
    private static volatile UnlockHooks hooks = UnlockHooks.DEFAULT;
    /** The unlock-mode pools, with the rules: worked out at every load, used only in unlock mode. */
    private static volatile UnlockPools pools = UnlockPools.NONE;
    /** The rules and the pools as clients are told them, once for each {@link #pools}. Server thread only. */
    private static byte[] rulesBytes = new byte[0];
    private static UnlockPools rulesOf = UnlockPools.NONE;
    /** What was wrong with them, told when the world is in unlock mode (a spray-mode owner need not hear it). */
    private static volatile List<String> poolProblems = List.of();
    /** The owner's finishes on their way to each player. Server thread only. */
    private static final Outbox<UUID, Object> OUTBOX = new Outbox<>();

    /** What one reload read: the table (empty when it failed), and the series and finishes that read. */
    record Loaded(Optional<FinishTable> table, List<Series> series, List<CustomFinish> custom) {
    }

    public static FinishTable current() {
        return offer.table();
    }

    /** The server owner's series, by id. */
    public static Map<String, Series> series() {
        return offer.series();
    }

    /** The server owner's own finishes, by look ({@code custom_<folder>}). */
    public static Map<String, CustomFinish> custom() {
        return offer.custom();
    }

    public static UnlockRules unlock() {
        return unlock;
    }

    /** Deposits and the commands unlock mode runs. */
    public static UnlockHooks hooks() {
        return hooks;
    }

    public static UnlockPools pools() {
        return pools;
    }

    /** Whether this server shows wear, and what guns are drawn at when it does not. */
    public static WearDisplay wear() {
        return wear;
    }

    /** Logs the unlock-mode settings in effect and what is wrong with the pools (the world is in unlock mode). */
    public static void tellPoolProblems() {
        TaczSpray.LOG.info("settings.toml in effect: {}", unlock.inEffect());
        poolProblems.forEach(p -> TaczSpray.LOG.warn("Unlock mode: {}", p));
    }

    public static FinishOffer.Plain plain() {
        return offer.plain();
    }

    /**
     * A pattern's name for a message to a player: ours by the game's translation, a server owner's in the player's
     * language from its file.
     */
    public static Component lookName(String look, String language) {
        CustomFinish c = offer.custom().get(look);
        if (c != null) {
            return Component.literal(c.look().name(language));
        }
        return CustomLook.isCustom(look) ? Component.literal(look) : Component.translatable("taczspray.pattern." + look);
    }

    /** Where the server owner's files live: {@code config/taczspray}. */
    public static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve(TaczSpray.MOD_ID);
    }

    /** TaCZ's id for this gun, or null when the stack is not a TaCZ gun. */
    @Nullable
    public static String gunId(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return null;
        }
        ResourceLocation id = gun.getGunId(stack);
        return id == null ? null : id.toString();
    }

    @SubscribeEvent
    public static void register(AddReloadListenerEvent event) {
        // before anything of the data packs is read: recipes ask it too
        SettingsFile.readAgain(Settings.FILE, Settings.SPEC);
        event.addListener(new FinishTables());
    }

    /** The table and offer last reported as too large: told once a table is built, not once a player joins. */
    private static Object reportedTable;
    private static Object reportedOffer;

    private static void tooLarge(List<String> problems) {
        if (problems.isEmpty()) {
            // before the table is asked for: asking works it out, which a world in spray mode has no use for
            return;
        }
        Object table = UnlockSync.table();
        if (table == reportedTable && offer == reportedOffer) {
            return;
        }
        reportedTable = table;
        reportedOffer = offer;
        problems.forEach(p -> TaczSpray.LOG.error("Unlock mode: {} (told again after a reload)", p));
    }

    private static byte[] rulesBytes() {
        UnlockPools now = pools;
        if (rulesOf != now) {
            rulesBytes = RulesWire.encode(unlock, now);
            rulesOf = now;
        }
        return rulesBytes;
    }

    /**
     * A player joining, or everyone after {@code /reload}: tell the clients the series' names and which finishes of
     * the owner's there are, then send each of those (its pattern, names, effects) in a message of its own, a
     * painted one's picture after it in parts. The list goes at once; the finishes, which can be megabytes, go a
     * measured amount a tick ({@link Outbox}), in place of whatever of an earlier telling had not gone yet.
     */
    @SubscribeEvent
    public static void sync(OnDatapackSyncEvent event) {
        FinishOffer now = offer;
        if (event.getPlayer() == null) {
            // a reload. Called here, not from a listener of UnlockSync's own: this event comes after every reload
            // listener (TaCZ's gun packs are read again by now), and the facts must be new before the catalog is made
            UnlockSync.reloaded();
            Bank.objectives(event.getPlayerList().getServer());
        }
        double[] bands = now.table().ready() ? now.table().bandUppers() : Finish.defaultBandUppers();
        boolean unlockMode = WorldMode.current() == Mode.UNLOCK;
        List<String> problems = new ArrayList<>();
        if (unlockMode && UnlockSync.tableProblem() != null) {
            problems.add(UnlockSync.tableProblem() + CatalogMessage.NO_TABLE);
        }
        CatalogMessage catalog = CatalogMessage.of(now.series(), now.custom().keySet(), bands, WorldMode.current(),
                unlockMode ? UnlockSync.table() : new byte[0], UnlockSync::tableWithoutPackGuns, wear,
                unlockMode ? rulesBytes() : new byte[0], problems::add);
        tooLarge(problems);
        List<Object> messages = new ArrayList<>();
        for (CustomFinish c : now.custom().values()) {
            messages.add(CustomLookMessage.of(c.look()));
            Picture picture = c.look().picture();
            if (picture != null) {
                List<byte[]> parts = PictureParts.split(c.look());
                for (int i = 0; i < parts.size(); i++) {
                    messages.add(new PicturePartMessage(c.look().look(), i, parts.get(i)));
                }
            }
        }
        List<ServerPlayer> players = event.getPlayer() != null ? List.of(event.getPlayer())
                : List.copyOf(event.getPlayerList().getPlayers());
        for (ServerPlayer player : players) {
            Network.sendTo(player, catalog);
            OUTBOX.put(player.getUUID(), messages, FinishTables::bytes);
        }
    }

    /** About how many bytes a message is on its way. */
    private static int bytes(Object message) {
        if (message instanceof PicturePartMessage part) {
            return part.part().length;
        }
        return message instanceof CustomLookMessage look ? look.look().size() * look.look().size() * 3 + 256 : 64;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        OUTBOX.tick((id, message) -> {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
            if (player != null) {
                Network.sendTo(player, message);
            }
        });
    }

    @SubscribeEvent
    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        OUTBOX.drop(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        OUTBOX.clear();
    }

    @Override
    protected Loaded prepare(ResourceManager manager, ProfilerFiller profiler) {
        return new Loaded(readTable(manager), FinishOffer.readSeries(folder().resolve("series")),
                CustomFinish.readAll(folder().resolve("finishes"), layouts(), FinishTables::isItem));
    }

    /** Whether an id names an item of this game: asked for the item a finish puts inside a gun. */
    private static boolean isItem(String id) {
        ResourceLocation name = ResourceLocation.tryParse(id);
        // an id the registry does not know comes back as air, so it is asked whether it knows it
        return name != null && ForgeRegistries.ITEMS.containsKey(name) && ForgeRegistries.ITEMS.getValue(name) != Items.AIR;
    }

    /** How the installed TaCZ lays out each gun's texture, or null (logged) when the mod's list does not read. */
    @Nullable
    private static Layouts layouts() {
        try {
            return Layouts.load(TaczRelease.version());
        } catch (IOException e) {
            TaczSpray.LOG.error("Painted finishes cannot be checked and are left out: {}", e.getMessage());
            return null;
        }
    }

    private static Optional<FinishTable> readTable(ResourceManager manager) {
        Optional<Resource> resource = manager.getResource(FILE);
        if (resource.isEmpty()) {
            TaczSpray.LOG.error("No {}: nothing can be sprayed", FILE);
            return Optional.empty();
        }
        try (InputStream in = resource.get().open()) {
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            return Optional.of(FinishTable.parse(json));
        } catch (Exception e) {
            TaczSpray.LOG.error("Could not read {}; keeping the table before it", FILE, e);
            return Optional.empty();
        }
    }

    @Override
    protected void apply(Loaded loaded, ResourceManager manager, ProfilerFiller profiler) {
        loaded.table().ifPresent(t -> {
            read = t;
            TaczSpray.LOG.info("{} finishes loaded", t.size());
        });
        offer = FinishOffer.build(read, Settings::grades, Settings::wearBands, Settings.plainSeries(), loaded.custom(),
                loaded.series(), Paintings.shipped());
        wear = Settings.wearShown() ? WearDisplay.SHOWN : WearDisplay.hidden(offer.table(),
                problem -> TaczSpray.LOG.error("settings.toml [wear]: {}", problem));
        // as the odds are said: so that an owner sees an edit was taken up
        TaczSpray.LOG.info("settings.toml in effect: wear {}", wear.shown() ? "shown"
                : "not shown, guns are drawn at the least wear of their finishes");
        unlock = Settings.unlockRules();
        hooks = Settings.unlockHooks();
        List<String> problems = new ArrayList<>();
        pools = UnlockPools.build(offer, unlock, problems::add);
        poolProblems = List.copyOf(problems);
        if (WorldMode.known() == Mode.UNLOCK) {
            tellPoolProblems();
        }
    }
}
