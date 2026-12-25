package io.github.ryukadev.taczspray.client.perf;

import com.mojang.blaze3d.platform.GlUtil;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.ItemData;
import io.github.ryukadev.taczspray.LookPicks;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.WearDisplay;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.GunTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.region.Fma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.StringTag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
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
 * player's hand as each frame starts, and each first-person drawing of a gun while a change waits; and, for
 * {@link SwapLog.Kind#W4}, the gun in each other player's main hand and each drawing of a gun on them while one waits.
 * {@link SwapLog.Kind#W4} goes to a log of its own ({@link SwapLog#OTHERS}). A gun's finish is the one it is drawn
 * with: the finish on the gun, read in place, or in unlock mode, for a gun without one, the holder's choice
 * ({@link FinishTextures#finishOf}). A frame in which the hand did not change compares two values and reads nothing
 * else; a change reads the finish on the gun in place, copying nothing, and only a choice worked out (unlock mode, a
 * gun without a finish) makes anything.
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
            long onGun = finishOnGun((ItemStack) stack);
            LocalPlayer player = Minecraft.getInstance().player;
            if (onGun != 0 || player == null || ClientCatalog.mode() != Mode.UNLOCK) {
                return onGun;
            }
            if (ownHolder == null || !ownHolder.chooser().equals(player.getUUID())) {
                ownHolder = Holder.own(player.getUUID());
            }
            return PerfWatch.finishKey(FinishTextures.finishOf((ItemStack) stack, ownHolder));
        }
    };
    /** The player's own holder, made once per player. */
    @Nullable
    private static Holder ownHolder;
    /** Each other player's holder, made once per player. */
    private static final java.util.Map<Player, Holder> OTHER_HOLDERS = new java.util.WeakHashMap<>();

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
            long onGun = finishOnGun((ItemStack) stack);
            Player player = reading;
            if (onGun != 0 || player == null || ClientCatalog.mode() != Mode.UNLOCK) {
                return onGun;
            }
            Holder holder = OTHER_HOLDERS.computeIfAbsent(player,
                    p -> new Holder(Holder.Hands.OTHER, p.getUUID()));
            return PerfWatch.finishKey(FinishTextures.finishOf((ItemStack) stack, holder));
        }
    };
    private static final OtherHands OTHERS = new OtherHands(SwapLog.OTHERS, System::nanoTime);

    /** The player the hand was last read from, by identity. */
    private static LocalPlayer lastPlayer;
    /** What wear was shown as when the hands were last read. */
    private static WearDisplay lastWear = WearDisplay.SHOWN;

    private PerfWatch() {
    }

    /** First of all at a frame's start, before anything is drawn. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void frame(RenderFrameEvent.Pre event) {
        Meter.RENDER.frame();
        LocalPlayer player = Minecraft.getInstance().player;
        WearDisplay wear = ClientCatalog.wear();
        if (player != lastPlayer || wear != lastWear && !wear.equals(lastWear)) {
            // another world, a rejoin, a respawn: what was in the hand before is not a change; nor is it one that the
            // server now has the same finish drawn at another wear
            lastPlayer = player;
            SwapLog.RENDER.forget();
            OTHERS.forget();
        }
        lastWear = wear;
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
        Meter.Wait wait = drawn == null ? Meter.RENDER.lastWait() : null;
        SwapLog.RENDER.drawn(gunId(gun), finishKey(finish), drawn != null, wait == Meter.Wait.FAILED, wait);
    }

    /**
     * A gun with a finish was drawn on another living thing ({@link GunTextures}): {@code painted} whether any of its
     * models was given its paint, {@code beyondLimit} whether it was beyond the player's limit of guns on others.
     */
    public static void drawnOn(Object on, ItemStack gun, boolean painted, boolean beyondLimit) {
        if (OTHERS.waiting()) {
            OTHERS.drawn(on, gun, painted, beyondLimit);
        }
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private static String gunId(ItemStack stack) {
        // the custom data as it is, not a copy of it; get, not getString: that makes an empty value when there is none
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.getUnsafe().get(GUN_ID) instanceof StringTag id ? id.getAsString() : null;
    }

    /** The finish on the gun, read in place, not copied: 0 for none. */
    private static long finishOnGun(ItemStack stack) {
        CompoundTag f = ItemData.FINISH.peek(stack);
        if (f == null) {
            return 0;
        }
        String id = f.getString("id");
        String look = f.getString("look");
        if (LookPicks.isOwn(id)) {
            return 0;   // no gun has one, as LookResolver has it
        }
        // the wear it is drawn at, as LookResolver has it: the key is held against that of the finish drawn
        return SwapLog.finishKey(id, look, ClientCatalog.wear().wear(id, look, f.getDouble("wear")),
                f.getInt("pattern_no"), f.getInt("wear_no"));
    }

    private static long finishKey(@Nullable Finish f) {
        return f == null ? 0 : SwapLog.finishKey(f.id(), f.look(), f.wear(), f.patternNo(), f.wearNo());
    }

    /** The lines of {@code /taczspray perf}. */
    static List<String> report() {
        List<String> lines = new java.util.ArrayList<>(PerfText.lines(Meter.RENDER, SwapLog.RENDER, SwapLog.OTHERS,
                header(), machine(), graphics(), FinishTextures.instance().textures(), PerfWatch::drawSeconds,
                System.nanoTime()));
        lines.add(PerfText.regions(io.github.ryukadev.taczspray.client.ClientRegions.stats()));
        lines.add(PerfText.baked(io.github.ryukadev.taczspray.client.ClientRegions.baked()));
        lines.add(PerfText.ahead(io.github.ryukadev.taczspray.client.ClientRegions.aheadStats()));
        lines.add(PerfText.underWay(FinishTextures.instance().queue(), SwapLog.RENDER));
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

    /** Development: every change kept, as a table, when the game ends: the player's own, then others' (W4). */
    private static void dump(Path file) {
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
            // new columns only ever at the end: scripts read them by place
            out.println("kind\toutcome\tgun\tknown_ns\tshown_ns\tdone_ns\tplain_frames\tdraw_s\tahead\tcould"
                    + "\tmissed\tlate_by\tunmade\tput_off\twaited_for\tcould_ns\tregion_ns\tbegan_ns\twork_ns\tmade_ns"
                    + "\tunits");
            for (SwapLog log : new SwapLog[]{SwapLog.RENDER, SwapLog.OTHERS}) {
                if (log.written() > log.size()) {
                    TaczSpray.LOG.warn("The swap log kept the last {} of {} changes: the first are not in {}",
                            log.size(), log.written(), file);
                }
                for (int k = 0; k < log.size(); k++) {
                    out.println(log.kind(k) + "\t" + log.outcome(k) + "\t" + log.gun(k) + "\t" + log.knownAt(k)
                            + "\t" + log.shownAt(k) + "\t" + log.doneAt(k) + "\t" + log.plainFrames(k) + "\t"
                            + String.format(Locale.ROOT, "%.3f", safeDrawSeconds(log.gun(k))) + "\t" + made(log, k));
                }
            }
        } catch (IOException | RuntimeException e) {
            TaczSpray.LOG.warn("Could not write the swap log to {}", file, e);
        }
    }

    /** The columns of how its paint's texture was made; 0 and -1 where that is not known. */
    private static String made(SwapLog log, int k) {
        Making m = log.making(k);
        return (log.ahead(k) ? 1 : 0) + "\t" + (log.could(k) ? 1 : 0) + "\t" + (log.missed(k) ? 1 : 0) + "\t"
                + log.lateBy(k) + "\t" + (log.unmade(k) ? 1 : 0) + "\t" + (log.putOff(k) ? 1 : 0) + "\t"
                + (log.waitedFor(k) == null ? "-" : log.waitedFor(k)) + "\t"
                + log.couldAt(k) + "\t" + (m == null ? "-1\t-1\t-1\t-1\t-1" : m.regionAt() + "\t"
                + m.began()[Making.COMPOSE] + "\t" + m.work() + "\t" + m.madeAt() + "\t" + m.units());
    }

    private static double safeDrawSeconds(String gun) {
        try {
            return drawSeconds(gun);
        } catch (RuntimeException | LinkageError e) {
            return Double.NaN;
        }
    }
}
