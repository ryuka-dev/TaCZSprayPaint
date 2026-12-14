package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.UnlockSync;
import io.github.ryukadev.taczspray.WorldMode;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.UUID;

/**
 * Unlock mode on a dedicated server with two clients running {@link MultiplayerWatch}, off unless the server is
 * started with {@code -Dtaczspray.mpunlock=true} ({@code mp.sh <version> unlock}, in a fresh unlock-mode world). The
 * first player is given a few finishes and asked (in chat, which their client acts on) to choose one for every gun;
 * each client then logs the digest of the views it holds, which mp.sh compares with the server's; a reroll of everyone
 * is counted in bytes; the first player is sent away, and the second's views must lose them. Then {@link
 * MultiplayerCheck#DONE}. Not part of the mod's behaviour.
 */
public final class MultiplayerUnlockCheck {
    public static final String PROPERTY = "taczspray.mpunlock";
    /** A line to the first player's client: choose this look for every gun. */
    static final String ASK = "[mpu] ask ";
    /** A line to every client: log the digest of your views, under this number. */
    static final String DIGEST = "[mpu] digest ";
    private static final int SETTLE = 200;
    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private int ticks = -1;
    private UUID first;
    private String look;
    private long before;

    private MultiplayerUnlockCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        MinecraftForge.EVENT_BUS.addListener(new MultiplayerUnlockCheck()::tick);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (event.phase != TickEvent.Phase.END || server == null) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (ticks < 0 && players.size() < 2) {
            return;
        }
        ticks++;
        if (ticks <= SETTLE + 200 && players.size() < 2) {
            checks.check("both players stay", false, "a player left at tick " + ticks);
            finish(server);
            return;
        }
        switch (ticks) {
            case SETTLE -> {
                checks.check("unlock mode", WorldMode.current() == Mode.UNLOCK, WorldMode.current());
                ServerPlayer a = players.get(0);
                first = a.getUUID();
                UnlockFacts facts = UnlockSync.facts();
                List<String> looks = facts.gunsOfLook().keySet().stream()
                        .filter(l -> !facts.bound().containsKey(l)).limit(3).toList();
                look = looks.get(0);
                UnlockStore.change(first, r -> {
                    UnlockRecord out = r;
                    for (String l : looks) {
                        out = out.unlock(l);
                    }
                    return out;
                });
                a.sendSystemMessage(Component.literal(ASK + look));
                TaczSpray.LOG.info("[mp] server: asked {} to choose {} for every gun", name(a), look);
            }
            case SETTLE + 60 -> {
                UnlockRecord r = UnlockStore.get(first);
                checks.check("the first player's request was taken", new UnlockRecord.Look(look).equals(r.fallback()),
                        r.fallback());
                digest(server, 1);
            }
            case SETTLE + 120 -> {
                before = UnlockSync.sentBytes();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "taczspray reroll @a");
            }
            case SETTLE + 140 -> {
                long bytes = UnlockSync.sentBytes() - before;
                TaczSpray.LOG.info("[mp] server: reroll @a with {} players on sent {} bytes", players.size(), bytes);
                checks.check("a reroll of everyone is one small message", bytes > 0 && bytes < 1024, bytes + " bytes");
                digest(server, 2);
            }
            case SETTLE + 200 -> {
                ServerPlayer a = server.getPlayerList().getPlayer(first);
                if (a != null) {
                    a.connection.disconnect(Component.literal("the check is done with you"));
                }
            }
            case SETTLE + 260 -> digest(server, 3);
            case SETTLE + 320 -> finish(server);
            default -> { }
        }
    }

    /** The server's digest in the log, and every client asked to log theirs under the same number. */
    private static void digest(MinecraftServer server, int n) {
        TaczSpray.LOG.info("[mp] server: digest {} {}", n, UnlockSync.digest());
        server.getPlayerList().broadcastSystemMessage(Component.literal(DIGEST + n), false);
    }

    private void finish(MinecraftServer server) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(MultiplayerCheck.DONE), false);
        TaczSpray.LOG.info("[mp] server: done");
        checks.summary();
        ticks = Integer.MIN_VALUE / 2;
        server.halt(false);
    }

    private static String name(ServerPlayer p) {
        return p.getGameProfile().getName();
    }
}
