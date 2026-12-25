package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.UnlockSync;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Unlock mode's choices, drawn: after {@link UnlockCheck}'s items and before {@link SyncCheck}, in a single-player
 * game. The player holds an unpainted gun; for each of a look for the gun itself, a look for the gun that is not on it
 * (falling to random favourites for its type), random from everything unlocked for every gun, and (where the table has
 * one) a finish for this gun alone drawn by random favourites for its type, the finish the client draws the gun with
 * in first person is the one the server works out with the same {@link LookPick} from the view it sends and its
 * table; and a gun chosen to be drawn as it is, over favourites for its type, is drawn with none. What first person
 * drew is read as the drawing noted it (the holder the hook entered the gun for, its finish, whether a texture was made
 * for it), not worked out again here. The record and the hand are put back afterwards. Not part of the mod's behaviour.
 */
final class LayerCheck {
    private static final String GUN = "tacz:ak47";
    /** Ticks after a change before the client is asked: the change goes out at the end of the tick. */
    private static final int SETTLE = 10;
    /**
     * Ticks the client may take to hold what was sent and the gun, and to draw it so, before the case is judged anyway.
     */
    private static final int PATIENCE = 300;

    /** @param from the looks it may be drawn with; null for a gun drawn as it is */
    private record Case(String name, UnaryOperator<UnlockRecord> set,
                        @javax.annotation.Nullable Predicate<String> from) {
    }

    /** How first person last drew the gun: for the player themselves, with which finish, with a texture made for it. */
    private record Seen(boolean own, @javax.annotation.Nullable String finish, boolean drawn, String told) {
    }

    private final UUID player;
    private final Checks checks;
    private final Runnable then;
    private final List<Case> cases = new ArrayList<>();
    private UnlockRecord before;
    private ItemStack held = ItemStack.EMPTY;
    private int at = -1;
    private int wait;
    private int waited;
    /** Whether the client has been told to note its drawings afresh for this case. */
    private boolean noted;

    LayerCheck(ServerPlayer player, Checks checks, Runnable then) {
        this.player = player.getUUID();
        this.checks = checks;
        this.then = then;
    }

    /** One server tick, at its end; true once done (the record put back and {@code then} run). */
    boolean tick(MinecraftServer server) {
        try {
            return step(server);
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("[layers] the check threw", e);
            checks.check("[layers] the check ran through", false, e);
            finish(server);
            return true;
        }
    }

    private boolean step(MinecraftServer server) {
        if (wait > 0) {
            wait--;
            return false;
        }
        ServerPlayer p = server.getPlayerList().getPlayer(player);
        if (p == null) {
            checks.check("[layers] the player is on", false, player);
            finish(server);
            return true;
        }
        if (at < 0) {
            if (!plan(p)) {
                finish(server);
                return true;
            }
            start(0);
            return false;
        }
        Case c = cases.get(at);
        if (!clientHolds() && waited < PATIENCE) {
            waited++;
            return false;
        }
        if (!noted) {
            // what was drawn before the client held this case's view does not count
            ClientSide.note(true);
            noted = true;
            return false;
        }
        UnlockRecord r = UnlockStore.get(player);
        LookPick.Pick expect = LookPick.pick(UnlockSync.view(r), UnlockSync.facts().table(), player, GUN);
        Seen seen = ClientSide.seen(player);
        boolean same = seen != null && seen.own() && (c.from() == null
                ? expect == null && seen.finish() == null && !seen.drawn()
                : expect != null && c.from().test(expect.look()) && expect.id().equals(seen.finish()) && seen.drawn());
        if (!same && waited < PATIENCE) {
            waited++;
            return false;
        }
        checks.check("[layers] " + c.name(), same, "server " + expect + ", first person "
                + (seen == null ? "not drawn" : seen.told()) + ", waited " + waited);
        if (at + 1 < cases.size()) {
            start(at + 1);
            return false;
        }
        finish(server);
        return true;
    }

    /** The cases, from the looks the table has on the gun; false (and said why) when it has too few. */
    private boolean plan(ServerPlayer p) {
        LookTable table = UnlockSync.facts().table();
        String type = table.typeOf(GUN);
        List<String> on = table.looksOn(GUN).stream().filter(l -> !table.bound(l)).sorted().limit(3).toList();
        String off = table.looks().keySet().stream().filter(l -> !table.on(l, GUN) && !table.bound(l)).sorted()
                .findFirst().orElse(null);
        if (!checks.check("[layers] what the cases need", type != null && on.size() == 3 && off != null,
                type + " " + on + " " + off)) {
            return false;
        }
        before = UnlockStore.get(player);
        held = p.getMainHandItem().copy();
        p.setItemInHand(InteractionHand.MAIN_HAND, DevGuns.make(GUN));
        // three looks on the gun unlocked and favoured, one not on it unlocked; nothing chosen for the gun, its type or
        // every gun (a look chosen or favoured has to be unlocked first)
        UnaryOperator<UnlockRecord> base = r -> {
            UnlockRecord out = r.unlock(off);
            for (String l : on) {
                out = out.unlock(l);
            }
            return out.withFavorites(on).withGun(GUN, null).withType(type, null).withFallback(null);
        };
        Set<String> favourites = Set.copyOf(on);
        cases.add(new Case("the gun's own look is drawn in first person",
                r -> base.apply(r).withGun(GUN, new UnlockRecord.Look(on.get(1))), on.get(1)::equals));
        cases.add(new Case("a look not on the gun falls to random favourites for its type",
                r -> base.apply(r).withGun(GUN, new UnlockRecord.Look(off)).withType(type,
                        UnlockRecord.Random.FAVORITES), favourites::contains));
        cases.add(new Case("the gun as it is, over random favourites for its type and a look for every gun",
                r -> base.apply(r).withGun(GUN, UnlockRecord.Plain.PLAIN).withType(type,
                        UnlockRecord.Random.FAVORITES).withFallback(new UnlockRecord.Look(on.get(0))), null));
        cases.add(new Case("random from everything unlocked for every gun",
                r -> base.apply(r).withFallback(UnlockRecord.Random.UNLOCKED), l -> table.on(l, GUN)
                && UnlockStore.get(player).has(l)));
        // a finish for this gun alone is a candidate in every layer's random pick: the only favourite, picked for
        // the gun's type; the built-in ones load from TaCZ 1.1.7 on, so an older TaCZ has none to try
        String oneGun = table.looksOn(GUN).stream().filter(table::bound).sorted().findFirst().orElse(null);
        if (oneGun != null) {
            cases.add(new Case("a finish for this gun alone, drawn by random favourites for its type",
                    r -> base.apply(r).unlock(oneGun).withFavorites(List.of(oneGun)).withType(type,
                            UnlockRecord.Random.FAVORITES), oneGun::equals));
        } else {
            TaczSpray.LOG.info("[layers] no finish for {} alone in this table: that case is not run", GUN);
        }
        return true;
    }

    private void start(int i) {
        at = i;
        waited = 0;
        noted = false;
        UnlockStore.change(player, cases.get(i).set());
        wait = SETTLE;
    }

    /** The client holds every view the server sent, and the gun in the player's hand. */
    private boolean clientHolds() {
        return ClientSide.digest().equals(UnlockSync.digest()) && ClientSide.holds(GUN);
    }

    private void finish(MinecraftServer server) {
        try {
            ClientSide.note(false);
        } catch (RuntimeException e) {
            TaczSpray.LOG.warn("[layers] the client did not stop noting its drawings", e);
        }
        if (before != null) {
            UnlockStore.change(player, r -> before);
            ServerPlayer p = server.getPlayerList().getPlayer(player);
            if (p != null) {
                p.setItemInHand(InteractionHand.MAIN_HAND, held);
            }
        }
        then.run();
    }

    /** Kept apart so a dedicated server never loads the client's classes; read on the client's own thread. */
    private static final class ClientSide {
        private static <T> T onClient(Supplier<T> read) {
            try {
                return net.minecraft.client.Minecraft.getInstance().submit(read).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException | ExecutionException | TimeoutException e) {
                throw new IllegalStateException("the client did not answer", e);
            }
        }

        static String digest() {
            return onClient(() -> io.github.ryukadev.taczspray.client.ClientUnlocks.projection().digest());
        }

        static boolean holds(String gun) {
            return onClient(() -> {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                return mc.player != null && gun.equals(io.github.ryukadev.taczspray.FinishTables.gunId(
                        mc.player.getMainHandItem()));
            });
        }

        /** Notes how first person draws the gun from now on, forgetting what was before; or stops noting. */
        static void note(boolean on) {
            onClient(() -> {
                io.github.ryukadev.taczspray.client.GunTextures.note(on);
                return null;
            });
        }

        /**
         * How first person last drew the gun in the hand since {@link #note}, as the drawing noted it; null when it has
         * not drawn it since.
         */
        static Seen seen(UUID player) {
            return onClient(() -> {
                io.github.ryukadev.taczspray.client.GunTextures.Seen s =
                        io.github.ryukadev.taczspray.client.GunTextures.seen();
                return s == null ? null : new Seen(s.holder().equals(
                        io.github.ryukadev.taczspray.client.Holder.own(player)), s.finish(), s.drawn(), s.toString());
            });
        }
    }
}
