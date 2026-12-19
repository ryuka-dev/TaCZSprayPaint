package io.github.ryukadev.taczspray.client.perf;

import com.mojang.blaze3d.platform.GlUtil;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.GunTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.region.Fma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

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
 * player's hand as each frame starts, and each first-person drawing of a gun while a change waits; and, for
 * {@link SwapLog.Kind#W4}, the gun in each other player's main hand and each drawing of a gun on them while one waits.
 * A gun's finish is the one it is drawn with ({@link FinishTextures#finishOf}): in unlock mode a holder's choice too. A frame in which the
 * hand did not change compares two values and reads nothing else; otherwise only plain reads of values already there:
 * nothing is copied or made.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class PerfWatch {
    private static final String GUN_ID = "GunId";
    /** Reads a stack in the hand: only when the hand changed. */
    private static final SwapLog.Hand HAND = new SwapLog.Hand() {
        @Override
        public String gunId(Object stack) {
            return PerfWatch.gunId(((ItemStack) stack).getTag());
        }

        @Override
        public long finishKey(Object stack) {
            LocalPlayer player = Minecraft.getInstance().player;
            return player == null ? 0 : PerfWatch.finishKey(FinishTextures.finishOf((ItemStack) stack,
                    Holder.own(player.getUUID())));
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

    /** The other player whose main hand is being read ({@link #OTHER_HAND}). */
    private static Player reading;
    /** Reads a stack in another player's main hand, for them: only when their hand changed. */
    private static final SwapLog.Hand OTHER_HAND = new SwapLog.Hand() {
        @Override
        public String gunId(Object stack) {
            return HAND.gunId(stack);
        }

        @Override
        public long finishKey(Object stack) {
            Player player = reading;
            return player == null ? 0 : PerfWatch.finishKey(FinishTextures.finishOf((ItemStack) stack,
                    new Holder(Holder.Hands.OTHER, player.getUUID())));
        }
    };
    private static final OtherHands OTHERS = new OtherHands(SwapLog.RENDER, System::nanoTime);

    /** The player the hand was last read from, by identity. */
    private static LocalPlayer lastPlayer;

    private PerfWatch() {
    }

    /** First of all at a frame's start, before anything is drawn. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Meter.RENDER.frame();
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != lastPlayer) {
            // another world, a rejoin, a respawn: what was in the hand before is not a change
            lastPlayer = player;
            SwapLog.RENDER.forget();
            OTHERS.forget();
        }
        if (player == null) {
            return;
        }
        // getSelected, not getItem(slot): that one walks the compartments with an iterator, a new one each frame
        SwapLog.RENDER.observe(player.getInventory().selected, player.getInventory().getSelected(), HAND);
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        OTHERS.frame();
        List<AbstractClientPlayer> players = level.players();
        for (int i = 0; i < players.size(); i++) {
            AbstractClientPlayer other = players.get(i);
            if (other != player) {
                reading = other;
                OTHERS.observe(other, other.getMainHandItem(), OTHER_HAND);
            }
        }
        reading = null;
    }

    /**
     * A gun's full-detail model was given its texture in first person ({@link GunTextures}): {@code finish} is the one
     * it is drawn with, {@code drawn} what it was given, null when it kept its own.
     */
    public static void drawn(ItemStack gun, Finish finish, @Nullable GunTextures.Drawn drawn) {
        if (!SwapLog.RENDER.waiting()) {
            return;
        }
        boolean unsupported = drawn == null && Meter.RENDER.lastWait() == Meter.Wait.FAILED;
        SwapLog.RENDER.drawn(gunId(gun), finishKey(finish), drawn != null, unsupported);
    }

    /**
     * A gun with a finish was drawn on another living thing ({@link GunTextures}): {@code painted} whether any of its
     * models was given its paint.
     */
    public static void drawnOn(Object on, ItemStack gun, boolean painted) {
        if (OTHERS.waiting()) {
            OTHERS.drawn(on, gun, painted);
        }
    }

    @Nullable
    private static String gunId(ItemStack gun) {
        return gunId(gun.getTag());
    }

    @Nullable
    private static String gunId(@Nullable CompoundTag tag) {
        // get, not getString or getCompound: those make an empty value when there is none
        return tag != null && tag.get(GUN_ID) instanceof StringTag id ? id.getAsString() : null;
    }

    private static long finishKey(@Nullable Finish f) {
        return f == null ? 0 : SwapLog.finishKey(f.id(), f.look(), f.wear(), f.patternNo(), f.wearNo());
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
        return "TaCZ Spray Paint " + self + ", Forge 1.20.1, TaCZ " + tacz;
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
