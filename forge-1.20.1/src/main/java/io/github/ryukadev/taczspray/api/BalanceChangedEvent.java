package io.github.ryukadev.taczspray.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Unlock mode: a player's paint credits or pigment changed, after their record was changed. Posted on {@code MinecraftForge.EVENT_BUS}, on the
 * server thread. Not cancellable.
 */
public class BalanceChangedEvent extends Event {
    private final UUID player;
    @Nullable
    private final ServerPlayer online;
    private final String currency;
    private final long before;
    private final long after;
    private final String cause;
    private final String detail;

    /**
     * @param currency {@code credits} or {@code pigment}
     * @param cause    {@code draw}, {@code refund}, {@code exchange}, {@code deposit} or {@code command}
     * @param detail   for a deposit, the objective; for a draw or refund, the pool; else {@code ""}
     */
    public BalanceChangedEvent(UUID player, @Nullable ServerPlayer online, String currency, long before, long after,
                               String cause, String detail) {
        this.player = player;
        this.online = online;
        this.currency = currency;
        this.before = before;
        this.after = after;
        this.cause = cause;
        this.detail = detail;
    }

    public UUID getPlayerId() {
        return player;
    }

    @Nullable
    public ServerPlayer getPlayer() {
        return online;
    }

    public String getCurrency() {
        return currency;
    }

    public long getBefore() {
        return before;
    }

    public long getAfter() {
        return after;
    }

    public String getCause() {
        return cause;
    }

    public String getDetail() {
        return detail;
    }
}
