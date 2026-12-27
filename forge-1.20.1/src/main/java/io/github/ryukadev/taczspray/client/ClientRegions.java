package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.PackPatterns;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.ReleaseFamily;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.client.region.AheadQueue;
import io.github.ryukadev.taczspray.client.region.BakedRegions;
import io.github.ryukadev.taczspray.client.region.HeapWatch;
import io.github.ryukadev.taczspray.client.region.LayeredCache;
import io.github.ryukadev.taczspray.client.region.OverrideFiles;
import io.github.ryukadev.taczspray.client.region.RegionBake;
import io.github.ryukadev.taczspray.client.region.RegionCache;
import io.github.ryukadev.taczspray.client.region.RegionNames;
import io.github.ryukadev.taczspray.client.region.RegionService;
import io.github.ryukadev.taczspray.client.region.RegionStore;
import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The client's regions: the one {@link RegionService}, started once the game's resources have first loaded and
 * stopped when the game shuts down, and what asks it for regions ahead of drawing (the guns in the player's hands and
 * inventory, once a second or so). The resource epoch's hooks ({@code ReloadableResourceManagerMixin}) count only;
 * everything else here runs on the render thread.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class ClientRegions {
    /** The client's resource epoch: the mixin on the resource manager counts reloads into it from the first. */
    public static final ResourceEpoch EPOCH = new ResourceEpoch();
    /** The regions kept on this machine, under the game's directory: deleting it only costs working them out again. */
    static final String CACHE_DIR = "taczspray-cache/regions";
    /** Where a player or a modpack says how guns of other gun packs are painted, under the mod's configuration. */
    static final String OVERRIDES = "guns";
    /** What the kept regions may take on disk: far above the default gun packs' (about 60 MB unpacked). */
    static final long CACHE_BYTES = 512L << 20;
    /** Where a bake keeps what it has worked out, and tells what came of it. */
    private static final String BAKE_DIR = "taczspray-cache/baking";
    private static final String BAKE_REPORT = "taczspray-cache/baked-regions.txt";
    /** Development: checks every region worked out against its frozen hashes, in the log only. */
    static final String CHECK = "taczspray.dev.regionCheck";
    /** The frozen hashes the check compares with: the repository's {@code common/src/test/resources/regions-sha.json}. */
    static final String HASHES = "taczspray.dev.regionCheck.hashes";
    /** Development: makes the service fail as given ({@link #faults}). */
    static final String FAIL = "taczspray.dev.regionFail";
    /** Development: {@code taczspray.dev.predictEvery} ticks, to try reading ahead in every tick. */
    private static final int PREDICT_EVERY = Math.max(1, Integer.getInteger("taczspray.dev.predictEvery", 10));

    private static final AtomicBoolean LOADED = new AtomicBoolean();
    /** How many times TaCZ has read its index of guns afresh: what a world wants is that world's. */
    private static volatile long index;
    @Nullable
    private static RegionService service;
    @Nullable
    private static String unsupported;
    /** The regions a pack ships with; null before the service starts, and with made faults. */
    @Nullable
    private static BakedRegions baked;
    @Nullable
    private static RegionBake baker;
    /** The mod's own guns that have regions in this release of TaCZ, by their short names. */
    private static Set<String> own = Set.of();
    @Nullable
    private static RegionCheck check;
    private static int ticks;

    private ClientRegions() {
    }

    /**
     * The resources' first load is over (from the hook, on any thread): the service starts, while the loading screen
     * still shows (what it reads to start, it reads then).
     */
    public static void firstLoadDone() {
        if (!LOADED.getAndSet(true)) {
            Minecraft.getInstance().execute(ClientRegions::service);
        }
    }

    /**
     * TaCZ read its index afresh (from its hook, on the thread it reads on): the guns predicted for the last world
     * are wanted no more. What was found, and the cache, stay.
     */
    public static void indexReloaded() {
        Minecraft.getInstance().execute(() -> {
            index++;
            PackGuns.indexReloaded();
            RegionService s = service;
            if (s != null) {
                s.forgetWishes();
            }
        });
    }

    /** For checks: the index epoch. */
    public static long index() {
        return index;
    }

    /** For checks: whether {@code -Dtaczspray.dev.regionCheck} still has regions to check. */
    public static boolean checking() {
        return check != null && !check.left.isEmpty();
    }

    /** For checks: whether a bake, or a check of what was baked, is under way. */
    public static boolean baking() {
        return baker != null && baker.running();
    }

    /** For checks: the resource epoch. */
    public static long resources() {
        return EPOCH.now();
    }

    /** A region's texels for drawing, asked for as {@code priority}; render thread. */
    static io.github.ryukadev.taczspray.client.RegionSource.Result get(String region, RegionService.Priority priority) {
        RegionService s = service();
        if (s == null) {
            return unsupported == null ? new io.github.ryukadev.taczspray.client.RegionSource.Pending()
                    : new io.github.ryukadev.taczspray.client.RegionSource.Failed(new IOException(unsupported));
        }
        return s.get(region, priority);
    }

    /** Asks for a region ahead of drawing it; render thread. */
    static void want(String region, RegionService.Priority priority) {
        RegionService s = service();
        if (s != null) {
            s.want(region, priority);
        }
    }

    /** What a region came to so far, without asking for it; null for nothing, asked for by nobody. Render thread. */
    @Nullable
    static io.github.ryukadev.taczspray.client.RegionSource.Result peek(String region) {
        RegionService s = service;
        if (s == null) {
            return unsupported == null ? null
                    : new io.github.ryukadev.taczspray.client.RegionSource.Failed(new IOException(unsupported));
        }
        return s.peek(region);
    }

    /** {@link RegionService#refused}: whether a gun the mod has no rules for takes no finish at all. Render thread. */
    static boolean refused(String gun, String display) {
        return service != null && service.refused(gun, display);
    }

    /** The server left had guns the mod has no rules for: what was found for them is not kept. Render thread. */
    static void forgetOthers() {
        if (service != null) {
            service.forgetOthers().forEach(FinishTextures.instance()::forgetRegion);
        }
    }

    /** {@link System#nanoTime} when a region's texels were found; -1 for one that has none so far. For timing. */
    static long foundAt(String region) {
        RegionService s = service;
        return s == null ? -1 : s.foundAt(region);
    }

    /** For {@code /taczspray perf}: what the service has done; null before it starts. */
    @Nullable
    public static RegionService.Stats stats() {
        return service == null ? null : service.stats();
    }

    /** What works out the file a modpack ships with; null when no regions are worked out in this game. */
    @Nullable
    static RegionBake baker() {
        return service() == null ? null : baker;
    }

    /** For {@code /taczspray perf}: the regions the pack ships with; null for no such file asked after. */
    @Nullable
    public static BakedRegions.State baked() {
        return baked == null ? null : baked.state();
    }

    /** As {@link #stats}, of what was worked out before anything asked for it. */
    @Nullable
    public static RegionService.AheadStats aheadStats() {
        return service == null ? null : service.aheadStats();
    }

    /** The guns to work out regions of before anything asks for them ({@link ClientAhead}); render thread. */
    static void ahead(AheadQueue.Wishes wishes) {
        RegionService s = service();
        if (s != null) {
            s.ahead(wishes);
        }
    }

    static Set<String> own() {
        return own;
    }

    @Nullable
    private static RegionService service() {
        if (service == null && unsupported == null && LOADED.get() && !EPOCH.closed()) {
            start();
        }
        return service;
    }

    private static void start() {
        String release = ReleaseFamily.choose(GunSpec.RELEASES, TaczRelease.version());
        if (release == null) {
            unsupported = "TaCZ " + TaczRelease.version() + " is older than any release the regions are made for";
            TaczSpray.LOG.warn("No regions: {}", unsupported);
            return;
        }
        try {
            GunSpec spec = GunSpec.shipped();
            PackPatterns.shipped();   // read now, not by the first frame that draws one of another pack's guns
            RegionNames names;
            try (InputStream in = ClientRegions.class.getResourceAsStream(
                    "/assets/" + TaczSpray.MOD_ID + "/finishes/regions.json")) {
                if (in == null) {
                    throw new IOException("the jar has no finishes/regions.json");
                }
                names = RegionNames.read(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject(), TaczRelease::choose);
            }
            String faults = System.getProperty(FAIL, "");
            // made faults keep their refusals apart: none is left behind for a game started without them
            Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve(faults.isEmpty() ? CACHE_DIR
                    : CACHE_DIR + "-faults");
            GunInputs.Files files = faulty(new GunFilesReader(EPOCH), faults);
            RegionService.Generator generator = faulty((in, cover, work) ->
                    RegionGenerator.generate(in, spec, cover, release, work), faults);
            if (System.getProperty(CHECK) != null) {
                check = new RegionCheck();
            }
            RegionService.Events events = new RegionService.Events() {
                @Override
                public void changed(String region) {
                    FinishTextures.instance().forgetRegion(region);
                }

                @Override
                public void warn(String message) {
                    TaczSpray.LOG.warn("Region: {}", message);
                }

                @Override
                public void note(String message) {
                    TaczSpray.LOG.info("Region: {}", message);
                }

                @Override
                public void found(String region, String key, RegionGenerator.Bins bins, boolean cached) {
                    if (check != null) {
                        check.found(region, bins, cached);
                    }
                }

                @Override
                public void failed(String region, String why) {
                    if (check != null) {
                        check.failed(region, why);
                    }
                }
            };
            // both are looked through on first use, on the service's thread
            RegionCache disk = new RegionCache(dir, CACHE_BYTES);
            RegionStore cache = disk;
            BakedRegions shipped = new BakedRegions(FinishTables.folder().resolve(BakedRegions.NAME),
                    BakedRegions.versions(release), events::warn);
            if (faults.isEmpty()) {
                baked = shipped;
                cache = new LayeredCache(shipped, disk);
            }
            Minecraft mc = Minecraft.getInstance();
            Set<String> guns = names.guns().keySet();
            OverrideFiles overrides = new OverrideFiles(FinishTables.folder().resolve(OVERRIDES), UnlockFacts::known,
                    EPOCH::now, events::warn);
            RegionService.Settings settings = new RegionService.Settings(files, EPOCH, cache, spec, release, names,
                    generator, overrides::of, RegionService.othersMost(Runtime.getRuntime().maxMemory()),
                    new HeapWatch(), mc::tell, events, Util::getMillis, PlayerSettings::generateRegions);
            service = new RegionService(settings, ClientAhead.settings(mc.gameDirectory.toPath(), guns, CACHE_BYTES));
            own = guns;
            service.start();
            Path game = mc.gameDirectory.toPath();
            baker = new RegionBake(new RegionBake.Settings(settings, service, disk,
                    new RegionCache(game.resolve(BAKE_DIR), Long.MAX_VALUE), new BakeCommand.Resources(),
                    ClientRegions::index, UnlockFacts::known, overrides::stale, FinishTables.folder().resolve(OVERRIDES),
                    shipped, game.resolve(BAKE_REPORT), game,
                    TaczSpray.MOD_ID + " " + version(TaczSpray.MOD_ID) + ", TaCZ " + version("tacz"), BakeCommand::say,
                    line -> TaczSpray.LOG.info("[regions] {}", line)));
            TaczSpray.LOG.info("Regions are worked out for TaCZ {} ({}), kept in {}", TaczRelease.version(),
                    release, dir);
            if (check != null) {
                check.start(names);
                names.names().forEach(r -> service.want(r, RegionService.Priority.PREDICT));
            }
        } catch (IOException | RuntimeException e) {
            unsupported = "the regions cannot be worked out: " + e;
            TaczSpray.LOG.error("No regions", e);
        }
    }

    private static String version(String mod) {
        return ModList.get().getModContainerById(mod).map(c -> c.getModInfo().getVersion().toString()).orElse("?");
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % PREDICT_EVERY != 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || service() == null) {
            return;
        }
        // in the hands, then the hotbar, then the rest: the guns likely to be drawn soon
        Inventory inv = mc.player.getInventory();
        FinishTextures textures = FinishTextures.instance();
        // the player's own guns, as first person draws them: for the player
        Holder own = Holder.own(mc.player.getUUID());
        textures.allowReads(2);
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack stack = inv.items.get(i);
            if (stack.isEmpty() || i == inv.selected) {
                continue;
            }
            textures.want(stack, own, Inventory.isHotbarSlot(i) ? ComposeQueue.Rank.HOTBAR
                    : ComposeQueue.Rank.PACK);
        }
        for (ItemStack stack : new ItemStack[]{mc.player.getMainHandItem(), mc.player.getOffhandItem()}) {
            if (!stack.isEmpty()) {
                textures.want(stack, own, ComposeQueue.Rank.HAND);
            }
        }
        if (mc.level != null) {
            // other players' guns in their hands, for whom they are drawn there (HeldGuns): last, a few at a time
            List<AbstractClientPlayer> players = mc.level.players();
            for (int i = 0; i < players.size(); i++) {
                AbstractClientPlayer other = players.get(i);
                if (other == mc.player) {
                    continue;
                }
                for (ItemStack stack : new ItemStack[]{other.getMainHandItem(), other.getOffhandItem()}) {
                    if (!stack.isEmpty()) {
                        textures.want(stack, HeldGuns.holderOf(other, stack), ComposeQueue.Rank.AHEAD);
                    }
                }
            }
        }
        service.makeRoom(textures::regionsDrawn).forEach(textures::forgetRegion);
        if (check != null) {
            // a world's index read afresh forgets what was wanted: what is left is asked for again
            check.left.forEach(r -> service.want(r, RegionService.Priority.PREDICT));
            check.report();
        }
    }

    @SubscribeEvent
    public static void shuttingDown(GameShuttingDownEvent event) {
        close();
    }

    /** The game shuts down (or its resource manager closes): nothing more is read, generated or written. */
    public static void close() {
        if (!EPOCH.closed()) {
            TaczSpray.LOG.info("Regions stopped: nothing more is read, worked out or kept");
        }
        EPOCH.close();
        RegionService s = service;
        if (s != null) {
            s.stop();
        }
    }

    // ---- development

    /** {@code -Dtaczspray.dev.regionFail=unavailable|refuse:<gun>|oom:<gun>|error:<gun>}. */
    private static GunInputs.Files faulty(GunInputs.Files files, String faults) {
        if (!faults.contains("unavailable")) {
            return files;
        }
        AtomicInteger reads = new AtomicInteger();
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                fault(path);
                return files.pack(path, maxBytes);
            }

            @Override
            public byte[] pack(String namespace, String path, int maxBytes) {
                fault(path);
                return files.pack(namespace, path, maxBytes);
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                fault(name);
                return files.internalAnimation(name, maxBytes);
            }

            private void fault(String path) {
                if (reads.incrementAndGet() % 3 == 0) {
                    throw new ResourceUnavailable(path, new IOException("made to fail (" + FAIL + ")"));
                }
            }
        };
    }

    private static RegionService.Generator faulty(RegionService.Generator generator, String faults) {
        if (faults.isEmpty() || faults.equals("unavailable")) {
            return generator;
        }
        return (in, cover, work) -> {
            for (String f : faults.split(",")) {
                String[] p = f.split(":", 2);
                if (p.length == 2 && p[1].equals(in.gun())) {
                    switch (p[0]) {
                        case "refuse" -> throw new BadModelException("made to fail (" + FAIL + ")");
                        case "oom" -> throw new OutOfMemoryError("made to fail (" + FAIL + ")");
                        case "error" -> throw new IllegalStateException("made to fail (" + FAIL + ")");
                        default -> {
                        }
                    }
                }
            }
            return generator.generate(in, cover, work);
        };
    }

    /**
     * {@code -Dtaczspray.dev.regionCheck}: asks for every region of this release and compares each, as worked out or
     * read from the cache, with the frozen hashes of the files the mod once shipped ({@link #HASHES}). Writes to
     * the log only.
     */
    private static final class RegionCheck {
        private final java.util.Set<String> left = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final AtomicInteger same = new AtomicInteger();
        private final AtomicInteger differ = new AtomicInteger();
        private final AtomicInteger cachedCount = new AtomicInteger();
        private final long started = Util.getMillis();
        private final AtomicInteger failedCount = new AtomicInteger();
        private long reportedAt;
        private boolean done;
        /** {directory: {file: SHA-256}}; null when none was given, and then every region differs. */
        @Nullable
        private final com.google.gson.JsonObject hashes = hashes();

        void start(RegionNames names) {
            left.addAll(names.names());
            TaczSpray.LOG.info("regionCheck: {} regions to check", left.size());
        }

        void found(String region, RegionGenerator.Bins bins, boolean cached) {
            if (!left.remove(region)) {
                return;
            }
            String[] files = {"main.bin", "lod.bin", "mags.bin"};
            byte[][] got = {bins.main(), bins.lod(), bins.mags()};
            StringBuilder diff = new StringBuilder();
            com.google.gson.JsonObject want = hashes == null ? null : hashes.getAsJsonObject(region);
            if (want == null) {
                diff.append(hashes == null ? " (no frozen hashes given)" : " (no frozen hashes for it)");
            } else {
                for (int i = 0; i < files.length; i++) {
                    String frozen = want.has(files[i]) ? want.get(files[i]).getAsString() : null;
                    String made = got[i] == null ? null : sha256(got[i]);
                    if (!java.util.Objects.equals(frozen, made)) {
                        diff.append(' ').append(files[i]).append(frozen == null ? " (none frozen)" : made == null
                                ? " (not made)" : " (" + got[i].length + " bytes, not as frozen)");
                    }
                }
            }
            if (cached) {
                cachedCount.incrementAndGet();
            }
            if (diff.isEmpty()) {
                same.incrementAndGet();
            } else {
                differ.incrementAndGet();
                TaczSpray.LOG.warn("regionCheck: {} differs:{}", region, diff);
            }
        }

        void failed(String region, String why) {
            if (left.remove(region)) {
                failedCount.incrementAndGet();
                TaczSpray.LOG.warn("regionCheck: {} failed: {}", region, why);
            }
        }

        /** Every ten seconds while some are left, and once when none are. */
        void report() {
            int n = left.size();
            long now = Util.getMillis();
            if (done || (n > 0 && now - reportedAt < 10_000)) {
                return;
            }
            reportedAt = now;
            done = n == 0;
            TaczSpray.LOG.info("regionCheck: {} same, {} differ, {} failed, {} from the cache, {} left, {} s{}",
                    same.get(), differ.get(), failedCount.get(), cachedCount.get(), n, (now - started) / 1000,
                    done ? " (done)" : "");
            if (done && "quit".equals(System.getProperty(CHECK))) {
                Minecraft.getInstance().stop();
            }
        }

        @Nullable
        private static com.google.gson.JsonObject hashes() {
            String path = System.getProperty(HASHES);
            if (path == null) {
                TaczSpray.LOG.error("regionCheck: no -D{}=<regions-sha.json>: nothing to compare with", HASHES);
                return null;
            }
            try {
                return JsonParser.parseString(java.nio.file.Files.readString(Path.of(path), StandardCharsets.UTF_8))
                        .getAsJsonObject();
            } catch (IOException | RuntimeException e) {
                TaczSpray.LOG.error("regionCheck: {} does not read: {}", path, e.toString());
                return null;
            }
        }

        private static String sha256(byte[] b) {
            try {
                return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(b));
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
