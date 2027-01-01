package io.github.ryukadev.taczspray.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Unlock mode: a draw paid with credits gave a pattern the player has, and is about to give pigment for it. The draw
 * and its price are already in the player's record; the pigment is added after every handler had its say, to what the
 * record holds then. Set the amount to change it (0: none). Posted on {@code MinecraftForge.EVENT_BUS}, on the server thread, once for each such
 * pull.
 */
public class PigmentRefundEvent extends Event {
    private final UUID player;
    @Nullable
    private final ServerPlayer online;
    private final String look;
    private final int grade;
    private final String pool;
    private final long original;
    private long amount;

    public PigmentRefundEvent(UUID player, @Nullable ServerPlayer online, String look, int grade, String pool,
                              long amount) {
        this.player = player;
        this.online = online;
        this.look = look;
        this.grade = grade;
        this.pool = pool;
        this.original = amount;
        this.amount = amount;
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

    public int getGrade() {
        return grade;
    }

    public String getPool() {
        return pool;
    }

    /** What the server's settings give. */
    public long getOriginalAmount() {
        return original;
    }

    public long getAmount() {
        return amount;
    }

    /** Below 0 counts as the original amount; above the most a balance holds, as that. */
    public void setAmount(long amount) {
        this.amount = amount;
    }
}
