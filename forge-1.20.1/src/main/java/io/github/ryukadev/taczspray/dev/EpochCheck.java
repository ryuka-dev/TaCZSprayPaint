package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.region.RegionService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * G6's epoch check, off unless the game is started with {@code -Dtaczspray.epochcheck=true}: in a world, reloads the
 * resources as F3+T does, switches a resource pack on and off as the resource pack screen does, reloads TaCZ's gun
 * packs ({@code /tacz reload}) and the server's data ({@code /reload}), and logs how each moved the resource epoch and
 * the index epoch, and whether a region was worked out again. Then quits. Not part of the mod's behaviour.
 */
public final class EpochCheck {
    private static final String PACK = "taczspray-epochcheck.zip";
    /** The next swap of the game's packs throws, as a pack that would not open does (the check's last step). */
    private static volatile boolean failSwap;
    private static final int PACK_FORMAT = 15;
    private int ticks;
    private int step;
    private int wait;
    private CompletableFuture<?> pending;
    private int pendingTicks;
    /** Ticks a reload's future may stay open with no reload under way before the check stops waiting on it. */
    private static final int ORPHANED = 600;
    private String what;
    private long resources;
    private long index;
    private long generated;
    /** Regions were still being worked out for the first time when the step began. */
    private boolean firstTime;
    private int bad;
    /** Painted guns composed through every step ({@code -Dtaczspray.epochcheck.compose=true}); null when off. */
    private ComposeLife life;
    private boolean lifeDone;
    private boolean lifeLast;
    private int lifeTicks;
    /** The world to join again once left (the leave-and-join step), until it is asked for. */
    private String rejoin;

    private EpochCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean("taczspray.epochcheck");
    }

    /** For the resource manager's hook: whether to make this swap fail (once, and only while checking). */
    public static boolean swapFault() {
        if (!failSwap) {
            return false;
        }
        failSwap = false;
        return true;
    }

    public static void start() {
        EpochCheck c = new EpochCheck();
        MinecraftForge.EVENT_BUS.addListener(c::tick);
    }

    private static void log(String message, Object... args) {
        TaczSpray.LOG.info("[epochcheck] " + message, args);
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.END && rejoin != null && mc.level == null) {
            String world = rejoin;
            rejoin = null;
            log("joining {} again", world);
            mc.createWorldOpenFlows().loadLevel(new TitleScreen(), world);
            return;
        }
        if (event.phase != TickEvent.Phase.END || mc.player == null || ++ticks < 200) {
            return;
        }
        if (ComposeLife.enabled() && life == null && !lifeDone) {
            life = new ComposeLife();
        }
        if (life != null) {
            // painted guns asked for all along, so that composing is under way through every step
            life.tick();
        }
        if (pending != null && !pending.isDone()) {
            // a reload asked for on two threads at once (step 5): the game puts the second one's
            // loading screen in place of the first's, and the first's future is never completed. Both reloads run
            // to the end, so once no reload is under way and no loading screen is up, the check goes on
            if (++pendingTicks < ORPHANED || ClientRegions.EPOCH.reloading() || mc.getOverlay() != null) {
                return;
            }
            log("{}: the reload's future was not completed {} ticks on, no reload under way (the game replaced its "
                    + "loading screen)", what, pendingTicks);
        }
        pending = null;
        pendingTicks = 0;
        if (wait > 0 && --wait > 0) {
            return;
        }
        if (ClientRegions.EPOCH.reloading() || mc.getOverlay() != null) {
            return;
        }
        if (what != null) {
            report(mc);
        }
        switch (step++) {
            case 0 -> {
                if (life != null && !life.ready()) {
                    step--;   // the painted guns composed once before anything is reloaded
                    return;
                }
                log("in the world: resource epoch {}, index epoch {} (expect the index above 0)",
                        ClientRegions.resources(), ClientRegions.index());
                if (ClientRegions.index() <= 0) {
                    bad++;
                }
                mark("F3+T");
                pending = mc.reloadResourcePacks();
            }
            case 1 -> {
                mark("resource pack screen, a pack on");
                selectPack(mc, true);
                wait = 40;
            }
            case 2 -> {
                mark("resource pack screen, the pack off");
                selectPack(mc, false);
                wait = 40;
            }
            case 3 -> {
                mark("/tacz reload");
                mc.player.connection.sendCommand("tacz reload");
                wait = 100;
            }
            case 4 -> {
                mark("/reload");
                mc.player.connection.sendCommand("reload");
                wait = 100;
            }
            case 5 -> {
                // the resources reloaded on the server's thread and the render thread at once, as /tacz reload and
                // F3+T together do. Not with /tacz reload itself: TaCZ's command waits on the future of the reload it
                // asks for (1.1.x), and when the game puts the other thread's loading screen in place of that
                // reload's, the future is never completed and the server's thread waits for good (the game's and
                // TaCZ's; it hangs without this mod too). Here neither thread waits on its future
                mark("a reload on the server's thread and F3+T at once");
                var server = mc.getSingleplayerServer();
                if (server == null) {
                    log("no integrated server: step left out");
                    bad++;
                    what = null;
                    return;
                }
                CountDownLatch both = new CountDownLatch(1);
                server.execute(() -> {
                    both.countDown();
                    mc.reloadResourcePacks();
                });
                try {
                    if (!both.await(5, TimeUnit.SECONDS)) {
                        log("the server's thread did not take the task in 5 s");
                        bad++;
                    }
                } catch (InterruptedException e) {
                    // not put back: an interrupt on the render thread would close a zipped pack it reads
                }
                pending = mc.reloadResourcePacks();
                wait = 100;
            }
            case 6 -> {
                mark("a swap that throws");
                failSwap = true;
                try {
                    pending = mc.reloadResourcePacks();
                    log("the swap did not throw");
                    bad++;
                } catch (RuntimeException e) {
                    log("the swap threw as made to: {}", e.getMessage());
                }
                wait = 20;
            }
            case 7 -> {
                // the game's packs were closed under it: F3+T puts new ones in place
                mark("F3+T after it");
                pending = mc.reloadResourcePacks();
            }
            case 8 -> {
                // what changing servers does on the client: the connection closed, a new one made, the gun packs'
                // index sent again (the same packet a dedicated server sends). The world is left and joined again
                mark("left the world and joined again");
                rejoin = System.getProperty("taczspray.epochcheck.world", "flat");
                wait = 100;   // set first: leaving runs ticks while the server stops
                mc.level.disconnect();
                mc.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
            }
            default -> {
                if (ClientRegions.checking()) {
                    step--;   // the regions asked for still being worked out: waited for
                    wait = 100;
                    return;
                }
                if (life != null) {
                    if (!lifeLast) {
                        life.startOver();
                        lifeLast = true;
                    }
                    if (!life.allBack() && ++lifeTicks < ComposeLife.PATIENCE) {
                        step--;   // the painted guns composed again after the last step: waited for
                        return;
                    }
                    bad += life.report(!life.allBack());
                    life = null;
                    lifeDone = true;
                }
                RegionService.Stats s = ClientRegions.stats();
                if (s != null && s.generated() > s.known()) {
                    log("{} regions worked out for {} known: some worked out more than once NOT AS EXPECTED",
                            s.generated(), s.known());
                    bad++;
                }
                log("done: {} not as expected; regions {}", bad, s);
                mc.stop();
            }
        }
    }

    private void mark(String step) {
        what = step;
        resources = ClientRegions.resources();
        index = ClientRegions.index();
        RegionService.Stats s = ClientRegions.stats();
        generated = s == null ? 0 : s.generated();
        firstTime = ClientRegions.checking();
    }

    private void report(Minecraft mc) {
        long r = ClientRegions.resources() - resources;
        long i = ClientRegions.index() - index;
        RegionService.Stats s = ClientRegions.stats();
        long g = (s == null ? 0 : s.generated()) - generated;
        boolean joined = what.startsWith("left the world");
        boolean resourcesExpected = !what.equals("/reload") && !joined;
        boolean indexExpected = what.startsWith("/") || joined;
        // with regions still being worked out (a cold cache, every region asked for), some are generated meanwhile
        // for the first time; that none is worked out twice the last line shows (generated against known)
        boolean ok = (r > 0) == resourcesExpected && (!indexExpected || i > 0) && (g == 0 || firstTime)
                && !ClientRegions.EPOCH.swapping() && !ClientRegions.EPOCH.reloading();
        if (!ok) {
            bad++;
        }
        log("{}: resource epoch +{} (expect {}), index epoch +{} (expect {}), regions worked out again {} (expect 0)"
                + ", swapping {}, reloading {} (expect false, false){}", what, r, resourcesExpected ? "more than 0" : "0", i,
                indexExpected ? "more than 0" : "any", g, ClientRegions.EPOCH.swapping(),
                ClientRegions.EPOCH.reloading(), ok ? "" : " NOT AS EXPECTED");
        what = null;
    }

    /** As the resource pack screen does: the selection changed, then the options take it (and reload). */
    private static void selectPack(Minecraft mc, boolean on) {
        Path file = mc.gameDirectory.toPath().resolve("resourcepacks").resolve(PACK);
        try {
            if (on) {
                Files.createDirectories(file.getParent());
                try (OutputStream o = Files.newOutputStream(file); ZipOutputStream z = new ZipOutputStream(o)) {
                    z.putNextEntry(new ZipEntry("pack.mcmeta"));
                    z.write(("{\"pack\":{\"pack_format\":" + PACK_FORMAT + ",\"description\":\"epoch check\"}}")
                            .getBytes(StandardCharsets.UTF_8));
                    z.closeEntry();
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        var repo = mc.getResourcePackRepository();
        repo.reload();
        String id = "file/" + PACK;
        Set<String> ids = new LinkedHashSet<>(repo.getSelectedIds());
        if (on) {
            if (!repo.getAvailableIds().contains(id)) {
                throw new IllegalStateException("the check's resource pack is not available: " + repo.getAvailableIds());
            }
            ids.add(id);
        } else {
            ids.remove(id);
        }
        repo.setSelected(ids);
        mc.options.updateResourcePacks(repo);
    }
}
