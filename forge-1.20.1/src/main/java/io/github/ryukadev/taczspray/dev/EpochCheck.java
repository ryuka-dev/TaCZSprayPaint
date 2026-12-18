package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.region.RegionService;
import net.minecraft.client.Minecraft;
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
    private String what;
    private long resources;
    private long index;
    private long generated;
    private int bad;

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
        if (event.phase != TickEvent.Phase.END || mc.player == null || ++ticks < 200) {
            return;
        }
        if (pending != null && !pending.isDone()) {
            return;
        }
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
                // the server's thread reloads TaCZ's packs while the render thread reloads the resources
                mark("/tacz reload and F3+T at once");
                mc.player.connection.sendCommand("tacz reload");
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
            default -> {
                if (ClientRegions.checking()) {
                    step--;   // the regions asked for still being worked out: waited for
                    wait = 100;
                    return;
                }
                RegionService.Stats s = ClientRegions.stats();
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
    }

    private void report(Minecraft mc) {
        long r = ClientRegions.resources() - resources;
        long i = ClientRegions.index() - index;
        RegionService.Stats s = ClientRegions.stats();
        long g = (s == null ? 0 : s.generated()) - generated;
        boolean resourcesExpected = !what.equals("/reload");
        boolean indexExpected = what.startsWith("/");
        // with regions still being worked out (a cold cache, every region asked for), some are generated meanwhile
        boolean ok = (r > 0) == resourcesExpected && (!indexExpected || i > 0) && (g == 0 || ClientRegions.checking())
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
