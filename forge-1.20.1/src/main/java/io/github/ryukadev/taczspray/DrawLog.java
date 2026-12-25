package io.github.ryukadev.taczspray;

import com.mojang.authlib.GameProfile;
import io.github.ryukadev.taczspray.drawlog.DrawLogSession;
import io.github.ryukadev.taczspray.drawlog.DrawRows;
import io.github.ryukadev.taczspray.drawlog.LogClock;
import io.github.ryukadev.taczspray.drawlog.Paid;
import io.github.ryukadev.taczspray.drawlog.Payment;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * The draw log ({@code <world>/taczspray/drawlog/}, see {@link DrawLogSession}): what each payment gave, written as it
 * happens by the code that does it, and the markers that say later whether it was saved. A spectator: nothing here
 * changes what a player gets, a failure here is logged and the draw goes on, and with the log off (settings.toml
 * {@code [draw_log] enabled}) every call does nothing. Server thread only.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class DrawLog {
    private static final long ERROR_EVERY_MS = 60_000;

    @Nullable
    private static DrawLogSession session;
    @Nullable
    private static MinecraftServer server;
    private static long lastError;

    private DrawLog() {
    }

    /** This run's log; null when it is off or no world is running. */
    @Nullable
    public static DrawLogSession session() {
        return session;
    }

    /** After the world's mode is read (WorldMode, at about-to-start) and before anyone joins or anything ticks. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void starting(ServerStartingEvent event) {
        if (session != null) {
            // the last server never said it stopped: its run ends as if killed
            DrawLogSession old = session;
            guard(old::abandon);
        }
        session = null;
        server = event.getServer();
        if (!Settings.drawLogOn()) {
            TaczSpray.LOG.info("The draw log is off (settings.toml [draw_log] enabled = false)");
            return;
        }
        MinecraftServer starting = event.getServer();
        Path dir = starting.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("drawlog").normalize();
        GameProfile host = starting.isDedicatedServer() ? null : starting.getSingleplayerProfile();
        guard(() -> {
            DrawLogSession s = new DrawLogSession(dir, LogClock.SYSTEM, TaczSpray.LOG, Settings::drawLogLimits);
            s.start(host == null ? null : host.getId(), host == null ? null : host.getName(), mode());
            session = s;
        });
    }

    /**
     * The server is stopping as asked (not after a tick that threw): a save the game paused in and never finished is
     * forgotten, so the save on the way down takes in every row.
     */
    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        DrawLogSession s = session;
        if (s != null) {
            guard(s::stopping);
        }
    }

    /** Last, after {@link UnlockStore} said which records it could not write. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void stopped(ServerStoppedEvent event) {
        DrawLogSession s = session;
        session = null;
        server = null;
        if (s != null) {
            guard(s::stop);
        }
    }

    /**
     * Vanilla reported writing a player's own file (it says so even when putting the file in place failed, which it
     * only logs). In a full save (an autosave, /save-all, pausing, stopping), that save is going on.
     */
    @SubscribeEvent
    public static void playerSaved(PlayerEvent.SaveToFile event) {
        DrawLogSession s = session;
        MinecraftServer on = server;
        if (s != null && on != null) {
            guard(() -> {
                if (on.isCurrentlySaving()) {
                    s.saveGoingOn();
                }
                s.playerSaved(UUID.fromString(event.getPlayerUUID()));
            });
        }
    }

    /** The overworld is written: in a full save, that save is going on (/reload's save of the players is not one). */
    @SubscribeEvent
    public static void worldSaved(LevelEvent.Save event) {
        DrawLogSession s = session;
        MinecraftServer on = server;
        if (s != null && on != null && overworld(event.getLevel()) && on.isCurrentlySaving()) {
            guard(s::saveGoingOn);
        }
    }

    /**
     * The overworld closes as the server stops, which happens only once the save on the way down returned (level.dat
     * and all): that save is written. The server is still saving then (it stops saving after closing the worlds),
     * whether it stops as asked or after a tick that threw.
     */
    @SubscribeEvent
    public static void worldClosed(LevelEvent.Unload event) {
        DrawLogSession s = session;
        MinecraftServer on = server;
        if (s != null && on != null && overworld(event.getLevel()) && on.isCurrentlySaving()) {
            guard(s::worldClosed);
        }
    }

    /**
     * The end of a tick: queries read a little; a full save that began has returned when the server is no longer
     * saving (an autosave falls between a tick's start and end, and pausing saves and then ticks no more until the
     * game goes on, so its save row comes then).
     */
    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        DrawLogSession s = session;
        if (s != null && event.phase == TickEvent.Phase.END) {
            guard(() -> {
                if (!event.getServer().isCurrentlySaving()) {
                    s.saveDone();
                }
                s.tick();
            });
        }
    }

    private static boolean overworld(net.minecraft.world.level.LevelAccessor level) {
        return level instanceof ServerLevel l && l.dimension() == Level.OVERWORLD;
    }

    // --- facts from the unlock records' owner

    /** A player's unlock record was written. */
    static void recordWritten(UUID player) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.recordWritten(player));
        }
    }

    /** A player's unlock record did not go with their own data and no version of it did. */
    static void mismatch(UUID player) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.mismatch(player));
        }
    }

    /** A player's unlock record changed and could not be written before the server stopped. */
    static void dropped(UUID player) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.dropped(player));
        }
    }

    // --- what players get

    /** Unlock mode: a committed change of a record, as {@link Bank#tell} tells it; the payment's ref, or null. */
    @Nullable
    static String told(UUID player, @Nullable ServerPlayer online, Bank.Change change, Paid paid, String pool,
                       List<UnlockDraw.Pull> pulls) {
        DrawLogSession s = session;
        if (s == null) {
            return null;
        }
        String[] ref = {null};
        guard(() -> {
            String name = online != null ? online.getGameProfile().getName() : change.after().name();
            DrawRows.Who who = new DrawRows.Who(player, name, DrawRows.UNLOCK, paid.by());
            ref[0] = s.write(DrawRows.told(who, paid.pay(), paid.free(), pool, pulls, change.before(),
                    change.after(), Bank::gradeOf, paid.note(), paid.ref()));
        });
        return ref[0];
    }

    /** Runs {@code changes}; the rows they write go out in one flush (an admin's change of many players). */
    public static void batch(Runnable changes) {
        DrawLogSession s = session;
        if (s == null) {
            changes.run();
            return;
        }
        guard(s::hold);
        try {
            changes.run();
        } finally {
            guard(s::release);
        }
    }

    /** Unlock mode: one deposit, summed. */
    public static void deposited(String objective, long batch, int players, long credits, String by) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.write(DrawRows.deposit(objective, batch, players, credits, by)));
        }
    }

    /**
     * Spray mode: a can's finish sprayed on a gun (in place of {@code replaced}), or a case's ten waiting on it under
     * {@code nonce}.
     */
    public static void sprayed(ServerPlayer player, Payment pay, String gun, String pool, List<Finish> finishes,
                               @Nullable Finish replaced, @Nullable Long nonce) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.write(DrawRows.sprayed(who(player), pay, player.getAbilities().instabuild, gun, pool,
                    finishes, replaced, nonce == null ? null : DrawRows.ref(nonce))));
        }
    }

    /** Spray mode: one of a ten picked onto the gun, in place of {@code replaced}. */
    public static void picked(ServerPlayer player, String gun, Finish picked, int index, long nonce,
                              @Nullable Finish replaced) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.write(DrawRows.picked(who(player), gun, picked, index, DrawRows.ref(nonce), replaced)));
        }
    }

    /** Spray mode: none of a ten picked, the gun left as it was. */
    public static void kept(ServerPlayer player, String gun, long nonce, @Nullable Finish kept) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.write(DrawRows.kept(who(player), gun, DrawRows.ref(nonce), kept)));
        }
    }

    /** A finish taken off with paint remover. */
    public static void stripped(ServerPlayer player, String gun, Finish removed) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.write(DrawRows.stripped(who(player), player.getAbilities().instabuild, gun, removed)));
        }
    }

    /** Cans or cases given with {@code /taczspray give}, by the command source named {@code source}. */
    public static void given(ServerPlayer player, String source, String item, String label, int count) {
        DrawLogSession s = session;
        if (s != null) {
            guard(() -> s.write(DrawRows.given(new DrawRows.Who(player.getUUID(), player.getGameProfile().getName(),
                    mode(), by(source)), item, label, count)));
        }
    }

    /** What started a command's change: one of the owner's templates, else the command source by name. */
    public static String by(String source) {
        return Bank.runningTemplates() ? DrawRows.TEMPLATE : DrawRows.command(source);
    }

    private static DrawRows.Who who(ServerPlayer player) {
        boolean machine = player instanceof FakePlayer;
        return new DrawRows.Who(player.getUUID(), player.getGameProfile().getName(), mode(),
                machine ? DrawRows.MACHINE : DrawRows.PLAYER, machine);
    }

    private static String mode() {
        return WorldMode.current() == Mode.UNLOCK ? DrawRows.UNLOCK : DrawRows.SPRAY;
    }

    /** Runs a step of the log; one that throws is logged (at most once a minute) and the game goes on. */
    private static void guard(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            long now = System.currentTimeMillis();
            if (now - lastError >= ERROR_EVERY_MS) {
                lastError = now;
                TaczSpray.LOG.error("The draw log failed; the game goes on without this row (said at most once a "
                        + "minute)", e);
            }
        }
    }
}
