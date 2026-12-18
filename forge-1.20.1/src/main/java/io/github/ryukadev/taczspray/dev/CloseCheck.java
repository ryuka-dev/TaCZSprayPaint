package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.region.RegionService;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

/**
 * G6's closing check, off unless the game is started with {@code -Dtaczspray.closecheck=generating|overlay|taczreload}
 * (with every region asked for and none kept, so regions are being worked out): in a world, closes the game as its
 * window's close button does ({@link Minecraft#stop}) while regions are being generated, or with F3+T's loading
 * screen up, or while {@code /tacz reload} is under way on the server's thread. Logs the moment it closes and when the
 * game's shutdown event comes; a JVM shutdown hook writes what the region threads were doing to
 * {@code closecheck.txt} in the game folder. Not part of the mod's behaviour.
 */
public final class CloseCheck {
    private final String when;
    private int ticks;
    private boolean asked;
    private boolean closed;

    private CloseCheck(String when) {
        this.when = when;
    }

    public static boolean enabled() {
        return System.getProperty("taczspray.closecheck") != null;
    }

    public static void start() {
        CloseCheck c = new CloseCheck(System.getProperty("taczspray.closecheck"));
        MinecraftForge.EVENT_BUS.addListener(c::tick);
        MinecraftForge.EVENT_BUS.addListener((GameShuttingDownEvent e) -> log("the game's shutdown event"));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> threads(
                Minecraft.getInstance().gameDirectory.toPath().resolve("closecheck.txt")), "taczspray-closecheck"));
    }

    private static void log(String message, Object... args) {
        TaczSpray.LOG.info("[closecheck] " + message, args);
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || ++ticks < 200) {
            return;
        }
        RegionService.Stats s = ClientRegions.stats();
        switch (when) {
            case "generating" -> {
                if (s != null && s.generated() >= 3 && s.waiting() > 0) {
                    close(mc, s);
                }
            }
            case "overlay" -> {
                if (!asked) {
                    asked = true;
                    log("F3+T");
                    mc.reloadResourcePacks();
                } else if (mc.getOverlay() != null) {
                    close(mc, s);
                }
            }
            case "taczreload" -> {
                if (!asked) {
                    asked = true;
                    log("/tacz reload");
                    mc.player.connection.sendCommand("tacz reload");
                } else if (ClientRegions.EPOCH.reloading()) {
                    close(mc, s);
                }
            }
            default -> throw new IllegalArgumentException("taczspray.closecheck=" + when);
        }
    }

    private void close(Minecraft mc, RegionService.Stats s) {
        if (closed) {
            return;
        }
        closed = true;
        log("closing ({}): overlay {}, reloading {}, swapping {}, regions {}", when, mc.getOverlay() != null,
                ClientRegions.EPOCH.reloading(), ClientRegions.EPOCH.swapping(), s);
        mc.stop();
    }

    private static void threads(Path out) {
        StringBuilder b = new StringBuilder("JVM shutdown hook at " + Instant.now() + "\n");
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            Thread t = e.getKey();
            if (!t.getName().startsWith("taczspray-region")) {
                continue;
            }
            b.append(t.getName()).append(' ').append(t.getState()).append('\n');
            StackTraceElement[] st = e.getValue();
            for (int i = 0; i < Math.min(8, st.length); i++) {
                b.append("    at ").append(st[i]).append('\n');
            }
        }
        try {
            Files.writeString(out, b.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // the check's own note: nothing to do about it at shutdown
        }
    }
}
