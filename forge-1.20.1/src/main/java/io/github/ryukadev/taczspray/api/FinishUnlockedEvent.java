package io.github.ryukadev.taczspray.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Unlock mode: a player unlocked a pattern (from a can, a draw paid with credits, an exchange or an admin's command),
 * after their record was changed. Posted on {@code MinecraftForge.EVENT_BUS}, on the server thread. Not cancellable.
 */
public class FinishUnlockedEvent extends Event {
    private final UUID player;
    @Nullable
    private final ServerPlayer online;
    private final String look;
    private final int grade;
    private final String pool;
    private final String how;

    /**
     * @param grade 1 (standard) to 5 (unique)
     * @param pool  the pool it was drawn from ({@code plain}, {@code series.<id>}), or {@code ""} when not drawn
     * @param how   {@code can}, {@code draw}, {@code exchange} or {@code command}
     */
    public FinishUnlockedEvent(UUID player, @Nullable ServerPlayer online, String look, int grade, String pool,
                               String how) {
        this.player = player;
        this.online = online;
        this.look = look;
        this.grade = grade;
        this.pool = pool;
        this.how = how;
    }

    public UUID getPlayerId() {
        return player;
    }

    /** The player, when they are on. */
    @Nullable
    public ServerPlayer getPlayer() {
        return online;
    }

    public String getLook() {
        return look;
    }

    public int getGrade() {
        return grade;
    }

    public String getPool() {
        return pool;
    }

    public String getHow() {
        return how;
    }
}
