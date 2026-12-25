package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * A development check in a single-player world, written as one goes through it. It runs on a thread of its own, and
 * whatever touches the game is handed to the game's thread ({@link #on}), which does one such step at the end of a tick:
 * between two steps the game has gone on, a tick and what frames fell in it. It ends with its verdicts ({@link Checks})
 * and closes the game; one that throws has a verdict that says so, and none goes on for longer than it was given.
 * Not part of the mod's behaviour.
 */
abstract class Script {
    /** Ticks in the world before anything is done: the server's messages of a join have come by then. */
    private static final int SETTLE = 60;
    /** A step not taken in this time never is: the game is stuck or closing. */
    private static final long STUCK_MS = 120_000;

    protected final Minecraft mc = Minecraft.getInstance();
    protected final Checks checks = new Checks(TaczSpray.LOG::info);
    private final String name;
    private final long mostMs;
    private final LinkedBlockingQueue<FutureTask<?>> steps = new LinkedBlockingQueue<>();
    private volatile int ticks;
    private long began;

    /** @param name what its lines in the log begin with, in brackets */
    protected Script(String name, int mostMinutes) {
        this.name = name;
        this.mostMs = mostMinutes * 60_000L;
    }

    /** All of it. An exception ends it with a verdict that failed. */
    protected abstract void run() throws Exception;

    /** Every frame's start, for a check that looks at frames. Game thread. */
    protected void frameStarts(long now) {
    }

    /** Every frame, once it is drawn. Game thread. */
    protected void frameDrawn() {
    }

    final void start() {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) {
                tick();
            }
        });
        MinecraftForge.EVENT_BUS.addListener((TickEvent.RenderTickEvent e) -> {
            if (e.phase == TickEvent.Phase.START) {
                frameStarts(System.nanoTime());
            } else {
                frameDrawn();
            }
        });
    }

    private void tick() {
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
            return;
        }
        if (++ticks == SETTLE) {
            Thread thread = new Thread(this::whole, "taczspray-check-" + name);
            thread.setDaemon(true);
            thread.start();
        }
        FutureTask<?> step = steps.poll();
        if (step != null) {
            step.run();
        }
    }

    private void whole() {
        began = System.nanoTime();
        try {
            run();
            checks.check(name + ": came to its end", true, (System.nanoTime() - began) / 1_000_000_000 + " s");
        } catch (Exception | AssertionError e) {
            TaczSpray.LOG.error("[{}] the check threw", name, e);
            checks.check(name + ": came to its end", false, e);
        }
        checks.summary();
        TaczSpray.LOG.info("[{}] done", name);
        mc.execute(mc::stop);
    }

    protected final void log(String line, Object... with) {
        TaczSpray.LOG.info("[" + name + "] " + line, with);
    }

    /** Done on the game's thread at the end of the next tick; comes back when it is. */
    protected final <T> T on(Callable<T> step) throws Exception {
        if ((System.nanoTime() - began) / 1_000_000 > mostMs) {
            throw new IllegalStateException("not done in " + mostMs / 60_000 + " minutes");
        }
        FutureTask<T> task = new FutureTask<>(step);
        steps.add(task);
        try {
            return task.get(STUCK_MS, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception x ? x : e;
        }
    }

    protected final void act(Runnable step) throws Exception {
        on(() -> {
            step.run();
            return null;
        });
    }

    protected final void ticks(int n) throws Exception {
        for (int k = 0; k < n; k++) {
            act(() -> { });
        }
    }

    /** Waits until it is so, a tick at a time. @return whether it came to be within so many */
    protected final boolean until(BooleanSupplier so, int most) throws Exception {
        for (int k = 0; k <= most; k++) {
            if (on(so::getAsBoolean)) {
                return true;
            }
        }
        return false;
    }

    /** Done on the server's thread with the player; comes back when it is. */
    protected final <T> T server(Function<ServerPlayer, T> work) throws Exception {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            throw new IllegalStateException("no world");
        }
        var uuid = mc.player.getUUID();
        FutureTask<T> task = new FutureTask<>(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) {
                throw new IllegalStateException("the player is not on");
            }
            return work.apply(player);
        });
        server.execute(task);
        return task.get(STUCK_MS, TimeUnit.MILLISECONDS);
    }
}
