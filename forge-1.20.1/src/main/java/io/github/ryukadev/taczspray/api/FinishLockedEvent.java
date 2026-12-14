package io.github.ryukadev.taczspray.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Unlock mode: an admin's command took an unlocked pattern away from a player, after their record was changed. Posted
 * on {@code MinecraftForge.EVENT_BUS}, on the server thread. Not cancellable.
 */
public class FinishLockedEvent extends Event {
    private final UUID player;
    @Nullable
    private final ServerPlayer online;
    private final String look;

    public FinishLockedEvent(UUID player, @Nullable ServerPlayer online, String look) {
        this.player = player;
        this.online = online;
        this.look = look;
    }

    public UUID getPlayerId() {
        return player;
    }

    @Nullable
    public ServerPlayer getPlayer() {
        return online;
    }

    public String getLook() {
        return look;
    }
}
