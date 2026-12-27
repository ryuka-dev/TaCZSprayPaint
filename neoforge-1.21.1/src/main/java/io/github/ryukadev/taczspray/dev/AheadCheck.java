package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.client.gui.GunRefitScreen;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.DrawsGuns;
import io.github.ryukadev.taczspray.client.perf.PerfText;
import io.github.ryukadev.taczspray.client.region.AheadGate;
import io.github.ryukadev.taczspray.client.region.RegionService;
import io.github.ryukadev.taczspray.client.region.RegionService.AheadStats;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.dev.aheadCheck=true} ({@code selftest.sh
 * <version> ahead} with no region kept): when regions are worked out ahead in a world. Nothing is while playing, in the
 * chat, or on a screen that draws guns; on the inventory and the pause menu they are, the guns carried first; closing
 * the screen stops it at once, and a reload of the resources for as long as it takes. The game is then closed with a
 * region half way, which is to keep it from closing no more than from playing. On a computer with few processors ({@code
 * -XX:ActiveProcessorCount=2} makes any one such) nothing is on any screen.
 * Lines start {@code [ahead]}, verdicts {@code [check]}. Not part of the mod's behaviour.
 */
public final class AheadCheck extends Script {
    public static final String PROPERTY = "taczspray.dev.aheadCheck";
    /** Two of the last of the mod's list, which a list worked through from its beginning comes to late. */
    private static final List<String> CARRIED = List.of("vector45", "uzi");
    /** Of each gun: with what is in front of the receiver, and without. */
    private static final int REGIONS = 2;
    /** Ticks nothing may be done in: three times what the gate waits before it opens. */
    private static final int STILL = 60;
    /** Ticks for the gate to open and the work to begin. */
    private static final int BEGINS = 100;
    /** What stopping may take on a fast computer. */
    private static final double MOST_MS = 50;

    /** Draws guns, as far as anyone can tell. */
    private static final class Guns extends Screen implements DrawsGuns {
        private Guns() {
            super(Component.empty());
        }
    }

    private AheadCheck() {
        super("ahead", 10);
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void begin() {
        new AheadCheck().start();
    }

    @Override
    protected void run() throws Exception {
        server(player -> {
            player.getInventory().clearContent();
            player.getInventory().setItem(0, DevGuns.make("tacz:" + CARRIED.get(0)));
            player.getInventory().setItem(20, DevGuns.make("tacz:" + CARRIED.get(1)));
            return null;
        });
        act(() -> {
            // the game would open its menu by itself in a window without the focus
            mc.options.pauseOnLostFocus = false;
            mc.setScreen(null);
        });
        ticks(20);
        checks.check("the guns are carried", on(() -> !mc.player.getMainHandItem().isEmpty()), CARRIED);
        int processors = Runtime.getRuntime().availableProcessors();
        checks.check("it knows whether there are processors to spare", stats().titleOnly() == AheadGate.few(processors),
                processors + " processors, " + PerfText.ahead(stats()));
        if (AheadGate.few(processors)) {
            still("while playing", null);
            still("on the inventory", () -> new InventoryScreen(mc.player));
            still("on the pause menu", () -> new PauseScreen(true));
            AheadStats s = stats();
            checks.check("nothing is half way, and nothing went wrong", s.threads() == 0 && s.halted() == null
                    && s.skipped() == 0, PerfText.ahead(s));
            return;
        }
        still("while playing", null);
        works("on the inventory", () -> new InventoryScreen(mc.player), true);
        carriedFirst();
        still("in the chat", () -> new ChatScreen(""));
        still("on TaCZ's attachments screen", GunRefitScreen::new);
        still("on a screen that draws guns", Guns::new);
        works("on the pause menu", () -> new PauseScreen(true), false);
        still("while playing again", null);
        reload();
        // the world keeps what is carried: painted, they would be asked for as the next run joins
        server(player -> {
            player.getInventory().clearContent();
            return null;
        });
        AheadStats s = stats();
        checks.check("standing still took at most " + (int) MOST_MS + " ms", s.stops() > 0 && s.stopMost() / 1e6 <= MOST_MS,
                String.format(Locale.ROOT, "%d times, median %.1f ms, longest %.1f ms", s.stops(), s.stopMid() / 1e6,
                        s.stopMost() / 1e6));
        until(() -> ClientRegions.aheadStats().working(), 200);
        checks.check("nothing went wrong", s.halted() == null && s.refused() == 0 && s.skipped() == 0, PerfText.ahead(s));
    }

    private AheadStats stats() throws Exception {
        AheadStats s = on(ClientRegions::aheadStats);
        if (s == null) {
            throw new IllegalStateException("nothing is worked out ahead in this game");
        }
        return s;
    }

    /** Opens that, null for no screen, and has nothing done for a while. */
    private void still(String where, @Nullable Supplier<Screen> screen) throws Exception {
        act(() -> mc.setScreen(screen == null ? null : screen.get()));
        ticks(2);
        Screen there = on(() -> mc.screen);
        AheadStats before = stats();
        boolean open = false;
        for (int k = 0; k < STILL; k++) {
            AheadStats s = stats();
            open |= s.gate() != AheadGate.State.SHUT || s.working();
        }
        AheadStats after = stats();
        checks.check(where + ": nothing is worked out", !open && after.work() == before.work()
                        && on(() -> mc.screen) == there && there == null == (screen == null),
                after.work() - before.work() + " units, " + PerfText.ahead(after));
    }

    /** Opens that and has something done, then closes it and has nothing more done. */
    private void works(String where, Supplier<Screen> screen, boolean finish) throws Exception {
        AheadStats before = stats();
        act(() -> mc.setScreen(screen.get()));
        boolean began = begins(before.work());
        long made = before.made() + (long) CARRIED.size() * REGIONS;
        if (finish) {
            until(() -> ClientRegions.aheadStats().made() >= made, 1200);
        }
        // in the middle of one, so that closing has something to stop
        boolean midway = until(() -> ClientRegions.aheadStats().working(), 200);
        AheadStats then = stats();
        checks.check(where + ": regions are worked out", began && then.gate() == AheadGate.State.SCREEN,
                then.work() - before.work() + " units, " + PerfText.ahead(then));
        act(() -> mc.setScreen(null));
        ticks(2);
        AheadStats left = stats();
        ticks(STILL);
        AheadStats after = stats();
        checks.check(where + ": closing it stops that", midway && !left.working() && after.work() == left.work()
                && after.stops() > then.stops(), after.work() - left.work() + " units after, " + PerfText.ahead(after));
    }

    private boolean begins(long work) throws Exception {
        return until(() -> {
            AheadStats s = ClientRegions.aheadStats();
            return s.gate() == AheadGate.State.SCREEN && s.work() > work;
        }, BEGINS);
    }

    /**
     * Their regions are there when they are painted: of the whole list only so many had been worked out, and these two
     * are the last on it.
     */
    private void carriedFirst() throws Exception {
        RegionService.Stats before = on(ClientRegions::stats);
        server(player -> {
            for (int k = 0; k < CARRIED.size(); k++) {
                String id = "tacz:" + CARRIED.get(k);
                ItemStack gun = DevGuns.make(id);
                FinishTag.write(FinishTables.current().roll(id, () -> 0.5).orElseThrow(), gun);
                player.getInventory().setItem(k, gun);
            }
            return null;
        });
        boolean came = until(() -> ClientRegions.stats().cached() >= before.cached() + CARRIED.size(), 200);
        ticks(20);
        RegionService.Stats after = on(ClientRegions::stats);
        checks.check("the guns carried came first: their regions are there once they are painted",
                came && after.generated() == before.generated(), before + " then " + after);
    }

    private void reload() throws Exception {
        act(() -> mc.setScreen(new InventoryScreen(mc.player)));
        checks.check("before the reload: regions are worked out", begins(stats().work()), PerfText.ahead(stats()));
        act(() -> mc.reloadResourcePacks());
        ticks(2);
        AheadStats before = stats();
        int seen = 0;
        boolean open = false;
        while (seen < 2400 && on(() -> mc.getOverlay() != null)) {
            AheadStats s = stats();
            open |= s.gate() != AheadGate.State.SHUT || s.working();
            seen++;
        }
        AheadStats after = stats();
        checks.check("during a reload: nothing is worked out", seen > 0 && !open && after.work() == before.work(),
                seen + " ticks, " + (after.work() - before.work()) + " units");
        checks.check("after it: regions are worked out again", begins(after.work()), PerfText.ahead(stats()));
    }
}
