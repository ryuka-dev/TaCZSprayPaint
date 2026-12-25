package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.UnlockProjection;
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
 * is counted in bytes. Then whom a gun is drawn for: the two face each other, the first is given guns (in the hand,
 * on the back, in the off hand) and choices (one look for the AK, a random unlocked one otherwise), the second
 * another look for every gun; each client notes, from a line that tells it to start, every finish it draws each gun
 * on the first with, and logs them when asked, which mp.sh
 * compares with the server's own pick from the same facts; the first drops the AK (on the ground it is nobody's), the
 * second picks it up (now it is the second's). Then the first player is sent away, and the second's views must lose
 * them. Then {@link MultiplayerCheck#DONE}. Not part of the mod's behaviour.
 */
public final class MultiplayerUnlockCheck {
    public static final String PROPERTY = "taczspray.mpunlock";
    /** A line to the first player's client: choose this look for every gun. */
    static final String ASK = "[mpu] ask ";
    /** A line to every client: log the digest of your views, under this number. */
    static final String DIGEST = "[mpu] digest ";
    /** A line to every client: log the finishes you drew on this player (or on the ground), under this number. */
    static final String HOLDERS = "[mpu] holders ";
    /** A line to every client: from now, note every finish each gun is drawn with, for the next {@link #HOLDERS}. */
    static final String RECORD = "[mpu] record";
    /** Who is asked about when it is the ground. */
    static final String GROUND = "ground";
    private static final String AK = "tacz:ak47";
    private static final String[] GUNS = {"tacz:m4a1", AK, "tacz:glock_17"};
    private static final int SETTLE = 200;
    /** When the first player is sent away; the holder steps come before. */
    private static final int AWAY = SETTLE + 400;
    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private int ticks = -1;
    private UUID first;
    private String look;
    private long before;
    private UUID second;
    @javax.annotation.Nullable
    private net.minecraft.world.entity.item.ItemEntity dropped;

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
        if (ticks <= AWAY && players.size() < 2) {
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
            case SETTLE + 160 -> holdersUp(server, players);
            // each step's change has reached the clients by now: from here every drawing must be as the server picks
            case SETTLE + 220, SETTLE + 290, SETTLE + 370 -> server.getPlayerList()
                    .broadcastSystemMessage(Component.literal(RECORD), false);
            case SETTLE + 240 -> holders(server, 1, first);
            case SETTLE + 250 -> drop(server);
            case SETTLE + 310 -> holdersOnGround(server, 2);
            case SETTLE + 320 -> pickUp(server);
            case SETTLE + 390 -> holders(server, 3, second);
            case AWAY -> {
                ServerPlayer a = server.getPlayerList().getPlayer(first);
                if (a != null) {
                    a.connection.disconnect(Component.literal("the check is done with you"));
                }
            }
            case AWAY + 60 -> digest(server, 3);
            case AWAY + 120 -> finish(server);
            default -> { }
        }
    }

    /**
     * The two face each other; the first holds an M4A1 on the back, the AK in the hand and a Glock in the off hand,
     * with the AK chosen a look of its own and every other gun a random unlocked one; the second has another look
     * for every gun.
     */
    private void holdersUp(MinecraftServer server, List<ServerPlayer> players) {
        ServerPlayer a = server.getPlayerList().getPlayer(first);
        ServerPlayer b = players.stream().filter(p -> !p.getUUID().equals(first)).findFirst().orElse(null);
        if (a == null || b == null) {
            checks.check("both players are there for the holder steps", false, players.size());
            return;
        }
        second = b.getUUID();
        UnlockFacts facts = UnlockSync.facts();
        List<String> onAk = facts.gunsOfLook().entrySet().stream()
                .filter(e -> e.getValue().contains(AK) && !facts.bound().containsKey(e.getKey()))
                .map(java.util.Map.Entry::getKey).sorted().limit(6).toList();
        if (onAk.size() < 3) {
            checks.check("enough looks on the AK for the holder steps", false, onAk);
            return;
        }
        UnlockStore.change(first, r -> {
            UnlockRecord out = r;
            for (String l : onAk) {
                out = out.unlock(l);
            }
            return out.withGun(AK, new UnlockRecord.Look(onAk.get(0))).withFallback(UnlockRecord.Random.UNLOCKED);
        });
        UnlockStore.change(second, r -> r.unlock(onAk.get(1)).withFallback(new UnlockRecord.Look(onAk.get(1))));
        a.getInventory().clearContent();
        a.getInventory().setItem(0, DevGuns.make(GUNS[0]));
        a.getInventory().setItem(1, DevGuns.make(GUNS[1]));
        a.getInventory().offhand.set(0, DevGuns.make(GUNS[2]));
        a.getInventory().selected = 1;
        a.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(1));
        b.getInventory().clearContent();
        double x = a.getX();
        double y = a.getY();
        double z = a.getZ();
        // looking down a little: each sees the other's hands, and the ground between them
        a.connection.teleport(x, y, z, 0f, 35f);
        b.connection.teleport(x, y, z + 2.5, 180f, 35f);
        TaczSpray.LOG.info("[mp] server: holders: {} has {} on the AK, random unlocked otherwise, of {}; {} has {}",
                name(a), onAk.get(0), onAk, name(b), onAk.get(1));
    }

    /** The server's pick for each gun on this player, and every client asked to log what it drew on them. */
    private void holders(MinecraftServer server, int n, UUID who) {
        ServerPlayer p = who == null ? null : server.getPlayerList().getPlayer(who);
        if (p == null) {
            checks.check("the player is there for holder step " + n, false, who);
            return;
        }
        UnlockFacts facts = UnlockSync.facts();
        UnlockProjection.View view = UnlockSync.view(UnlockStore.get(who));
        java.util.TreeMap<String, String> want = new java.util.TreeMap<>();
        List<net.minecraft.world.item.ItemStack> stacks = new java.util.ArrayList<>(p.getInventory().items);
        stacks.addAll(p.getInventory().offhand);
        for (net.minecraft.world.item.ItemStack stack : stacks) {
            String gun = stack.isEmpty() ? null : io.github.ryukadev.taczspray.FinishTables.gunId(stack);
            if (gun != null) {
                LookPick.Pick pick = LookPick.pick(view, facts.table(), who, gun);
                want.put(gun, pick == null ? "none" : pick.id() == null ? pick.look() : pick.id());
            }
        }
        String name = name(p);
        TaczSpray.LOG.info("[mp] server: holders {} {} {}", n, name, entries(want));
        server.getPlayerList().broadcastSystemMessage(Component.literal(HOLDERS + n + " " + name), false);
    }

    /** The AK out of the first player's hand, onto the ground between the two, where nobody picks it up. */
    private void drop(MinecraftServer server) {
        ServerPlayer a = server.getPlayerList().getPlayer(first);
        if (a == null) {
            return;
        }
        net.minecraft.world.item.ItemStack ak = a.getInventory().removeItemNoUpdate(1);
        a.inventoryMenu.broadcastChanges();
        dropped = new net.minecraft.world.entity.item.ItemEntity(a.serverLevel(), a.getX(), a.getY() + 0.2,
                a.getZ() + 1.25, ak);
        dropped.setNeverPickUp();
        dropped.setDeltaMovement(0, 0, 0);
        a.serverLevel().addFreshEntity(dropped);
        TaczSpray.LOG.info("[mp] server: holders: {} dropped {}", name(a), ak);
    }

    /** On the ground a gun is nobody's: drawn as it is (it carries no finish). */
    private void holdersOnGround(MinecraftServer server, int n) {
        TaczSpray.LOG.info("[mp] server: holders {} {} {}", n, GROUND, entries(new java.util.TreeMap<>(
                java.util.Map.of(AK, "none"))));
        server.getPlayerList().broadcastSystemMessage(Component.literal(HOLDERS + n + " " + GROUND), false);
    }

    /** The second player picks the AK up, into the hand. */
    private void pickUp(MinecraftServer server) {
        ServerPlayer b = second == null ? null : server.getPlayerList().getPlayer(second);
        if (b == null || dropped == null) {
            checks.check("the AK can be picked up", false, b == null ? "no second player" : "nothing dropped");
            return;
        }
        net.minecraft.world.item.ItemStack ak = dropped.getItem().copy();
        dropped.discard();
        b.getInventory().setItem(b.getInventory().selected, ak);
        b.inventoryMenu.broadcastChanges();
        TaczSpray.LOG.info("[mp] server: holders: {} picked up {}", name(b), ak);
    }

    private static String entries(java.util.Map<String, String> m) {
        return m.isEmpty() ? "-" : m.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .collect(java.util.stream.Collectors.joining(";"));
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
