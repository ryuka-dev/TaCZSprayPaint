package io.github.ryukadev.taczspray.client.perf;

import com.mojang.blaze3d.platform.GlUtil;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.ItemData;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.GunTextures;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.region.Fma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Feeds {@link Meter#RENDER} and {@link SwapLog#RENDER} on this loader: the boundary between frames, the gun in the
 * player's hand as each frame starts, and each first-person drawing of a gun while a change waits. A frame in which the
 * hand did not change compares two values and reads nothing else; otherwise only plain reads of values already there:
 * nothing is copied or made.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class PerfWatch {
    private static final String GUN_ID = "GunId";
    /** Reads a stack in the hand: only when the hand changed. */
    private static final SwapLog.Hand HAND = new SwapLog.Hand() {
        @Override
        public String gunId(Object stack) {
            return PerfWatch.gunId((ItemStack) stack);
        }

        @Override
        public long finishKey(Object stack) {
            return PerfWatch.finishKey((ItemStack) stack);
        }
    };

    static {
        String file = System.getProperty("taczspray.dev.swaplog");
        if (file != null) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> dump(Path.of(file)), "taczspray swap log"));
        }
        // development: the meter's whole table when the game ends, to set beside a profile of the same run
        String meter = System.getProperty("taczspray.dev.meter");
        if (meter != null) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    Files.writeString(Path.of(meter), Meter.RENDER.table(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    TaczSpray.LOG.warn("Could not write the meter to {}", meter, e);
                }
            }, "taczspray meter"));
        }
    }

    /** The player the hand was last read from, by identity. */
    private static LocalPlayer lastPlayer;

    private PerfWatch() {
    }

    /** First of all at a frame's start, before anything is drawn. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void frame(RenderFrameEvent.Pre event) {
        Meter.RENDER.frame();
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != lastPlayer) {
            // another world, a rejoin, a respawn: what was in the hand before is not a change
            lastPlayer = player;
            SwapLog.RENDER.forget();
        }
        if (player == null) {
            return;
        }
        // getSelected, not getItem(slot): that one walks the compartments with an iterator, a new one each frame
        SwapLog.RENDER.observe(player.getInventory().selected, player.getInventory().getSelected(), HAND);
    }

    /**
     * A gun's full-detail model was given its texture in first person ({@link GunTextures}): {@code drawn} is what it
     * was given, null when it kept its own.
     */
    public static void drawn(ItemStack gun, @Nullable GunTextures.Drawn drawn) {
        if (!SwapLog.RENDER.waiting()) {
            return;
        }
        boolean unsupported = drawn == null && Meter.RENDER.lastWait() == Meter.Wait.FAILED;
        SwapLog.RENDER.drawn(gunId(gun), finishKey(gun), drawn != null, unsupported);
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private static String gunId(ItemStack stack) {
        // the custom data as it is, not a copy of it; get, not getString: that makes an empty value when there is none
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.getUnsafe().get(GUN_ID) instanceof StringTag id ? id.getAsString() : null;
    }

    private static long finishKey(ItemStack stack) {
        CompoundTag f = ItemData.FINISH.peek(stack);
        if (f == null) {
            return 0;
        }
        return SwapLog.finishKey(f.getString("id"), f.getString("look"), f.getDouble("wear"), f.getInt("pattern_no"),
                f.getInt("wear_no"));
    }

    /** The lines of {@code /taczspray perf}. */
    static List<String> report() {
        List<String> lines = new java.util.ArrayList<>(PerfText.lines(Meter.RENDER, SwapLog.RENDER, header(), machine(),
                graphics(), FinishTextures.instance().textures(), PerfWatch::drawSeconds, System.nanoTime()));
        lines.add(PerfText.regions(io.github.ryukadev.taczspray.client.ClientRegions.stats()));
        return lines;
    }

    private static String header() {
        String tacz = ModList.get().getModContainerById("tacz").map(c -> c.getModInfo().getVersion().toString())
                .orElse("?");
        String self = ModList.get().getModContainerById(TaczSpray.MOD_ID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        return "TaCZ Spray Paint " + self + ", NeoForge 1.21.1, TaCZ " + tacz;
    }

    static String machine() {
        Runtime rt = Runtime.getRuntime();
        // the collector's family: the first word of its first bean ("G1 Young Generation", "ZGC Cycles", "PS Scavenge")
        List<GarbageCollectorMXBean> beans = ManagementFactory.getGarbageCollectorMXBeans();
        String gc = beans.isEmpty() ? "?" : beans.get(0).getName().split(" ")[0];
        return GlUtil.getCpuInfo().trim() + ", " + rt.availableProcessors() + " threads, fma "
                + (Fma.inHardware() ? "yes" : "no") + ", heap " + (rt.maxMemory() >> 20) + " MB, Java "
                + System.getProperty("java.version") + ", " + gc + " GC, flags "
                + PerfText.flags(ManagementFactory.getRuntimeMXBean().getInputArguments());
    }

    private static String graphics() {
        Minecraft mc = Minecraft.getInstance();
        return GlUtil.getRenderer() + ", shaders " + (Shaders.inUse() ? "on" : "off") + ", fps limit "
                + mc.options.framerateLimit().get() + ", vsync " + (mc.options.enableVsync().get() ? "on" : "off");
    }

    /** How long TaCZ takes to draw this gun out, in seconds; NaN when it does not know the gun. */
    private static double drawSeconds(String gunId) {
        ResourceLocation id = gunId == null ? null : ResourceLocation.tryParse(gunId);
        if (id == null) {
            return Double.NaN;
        }
        return TimelessAPI.getCommonGunIndex(id).map(i -> (double) i.getGunData().getDrawTime()).orElse(Double.NaN);
    }

    /** Development: every change kept, as a table, when the game ends. */
    private static void dump(Path file) {
        SwapLog log = SwapLog.RENDER;
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
            out.println("kind\toutcome\tgun\tknown_ns\tshown_ns\tdone_ns\tplain_frames\tdraw_s");
            for (int k = 0; k < log.size(); k++) {
                out.println(log.kind(k) + "\t" + log.outcome(k) + "\t" + log.gun(k) + "\t" + log.knownAt(k) + "\t"
                        + log.shownAt(k) + "\t" + log.doneAt(k) + "\t" + log.plainFrames(k) + "\t"
                        + String.format(Locale.ROOT, "%.3f", safeDrawSeconds(log.gun(k))));
            }
        } catch (IOException | RuntimeException e) {
            TaczSpray.LOG.warn("Could not write the swap log to {}", file, e);
        }
    }

    private static double safeDrawSeconds(String gun) {
        try {
            return drawSeconds(gun);
        } catch (RuntimeException | LinkageError e) {
            return Double.NaN;
        }
    }
}
