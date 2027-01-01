package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.UnlockSync;
import io.github.ryukadev.taczspray.UnlockWire;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Unlock mode's requests and views between a single-player client and its server, after {@link UnlockCheck}: the
 * client's copy of every view matches what the server sent; requests from the client, lawful and not, and bytes that
 * are no request, are answered or dropped and never drop the connection; then the player dies as the first change
 * after a save, respawns (a new round) and the world is saved; last the owner changes the price of a draw and reloads,
 * and the client must have the new price, and the old one once it is put back, before the game is ended. Run 2
 * ({@code -Dtaczspray.synccheck=2}, selftest.sh unlock2, the same world) checks the record taken up on joining again
 * is the one saved. Not part of the mod's behaviour.
 */
public final class SyncCheck {
    public static final String PROPERTY = "taczspray.synccheck";
    /** Between requests: the rate limit gives one back each second. */
    private static final int APART = 22;
    private static final int SETTLE = 100;
    /** For the game to read the settings file again, and for a reload, which reads the gun packs again. */
    private static final int PATIENCE = 1200;
    private final Checks checks;
    private final UUID player;
    private final List<Step> steps = new ArrayList<>();
    private int at;
    private int wait;

    /** A request the client sends, and what the answer must be ({@code null}: any answer, as long as there is one). */
    private record Step(String name, Supplier<UnlockWire.Request> request, UnlockWire.Status expect,
                        Runnable after) {
    }

    private SyncCheck(UUID player, Checks checks) {
        this.player = player;
        this.checks = checks;
    }

    /** Run 2 of the check, started with the game. */
    public static boolean secondRun() {
        return Integer.getInteger(PROPERTY, 0) == 2;
    }

    /** Takes over from {@link UnlockCheck} once it is done: ticks on until the game is ended. */
    static void after(ServerPlayer player, Checks checks) {
        SyncCheck check = new SyncCheck(player.getUUID(), checks);
        check.plan(player);
        MinecraftForge.EVENT_BUS.addListener(check::tick);
    }

    /** Run 2: once the player is on and has been sent everything, the record and the view are checked. */
    public static void startSecond() {
        int[] ticks = {-1};
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (event.phase != TickEvent.Phase.END || server == null || server.getPlayerList().getPlayers().isEmpty()
                    || ++ticks[0] != SETTLE) {
                return;
            }
            ServerPlayer p = server.getPlayerList().getPlayers().get(0);
            Checks checks = new Checks(TaczSpray.LOG::info);
            UnlockRecord r = UnlockStore.get(p.getUUID());
            String saved = read(server);
            checks.check("the record on joining again is the one saved after the respawn", saved != null
                    && saved.equals(r.round() + " " + r.unlocked().size()), "saved " + saved + ", now " + r.round()
                    + " " + r.unlocked().size());
            checks.check("the client was sent every view again", ClientSide.digest().equals(UnlockSync.digest()),
                    ClientSide.digest() + " / " + UnlockSync.digest());
            checks.summary();
            Runtime.getRuntime().halt(0);
        });
    }

    private void plan(ServerPlayer p) {
        UnlockFacts facts = UnlockSync.facts();
        UnlockRecord r = UnlockStore.get(player);
        String gun = "tacz:ak47";
        String on = r.unlocked().stream().filter(l -> facts.on(l, gun) && !facts.bound().containsKey(l))
                .findFirst().orElse(null);
        String notHad = facts.gunsOfLook().keySet().stream().filter(l -> !r.has(l) && facts.on(l, gun)).findFirst()
                .orElse(null);
        String type = facts.typeOf().get(gun);
        checks.check("[sync] what the requests need", on != null && notHad != null && type != null,
                on + " " + notHad + " " + type);
        int round = r.round();
        steps.add(new Step("a finish for one gun", () -> new UnlockWire.Choose(0, UnlockWire.Layer.GUN, gun,
                new UnlockRecord.Look(on)), UnlockWire.Status.DONE, () -> checks.check("[sync] the gun's choice is kept",
                new UnlockRecord.Look(on).equals(UnlockStore.get(player).guns().get(gun)), UnlockStore.get(player).guns())));
        steps.add(new Step("random favourites for a type", () -> new UnlockWire.Choose(0, UnlockWire.Layer.TYPE, type,
                UnlockRecord.Random.FAVORITES), UnlockWire.Status.DONE, () -> { }));
        steps.add(new Step("favourites", () -> new UnlockWire.Favorites(0, List.of(on)), UnlockWire.Status.DONE,
                () -> checks.check("[sync] favourites kept", UnlockStore.get(player).favorites().equals(List.of(on)),
                        UnlockStore.get(player).favorites())));
        steps.add(new Step("every gun's choice taken away", () -> new UnlockWire.Choose(0, UnlockWire.Layer.DEFAULT,
                null, null), UnlockWire.Status.DONE, () -> checks.check("[sync] no choice for every gun",
                UnlockStore.get(player).fallback() == null, UnlockStore.get(player).fallback())));
        steps.add(new Step("a new round", () -> new UnlockWire.Reroll(0), UnlockWire.Status.DONE, () -> { }));
        steps.add(new Step("a gun the server does not have", () -> new UnlockWire.Choose(0, UnlockWire.Layer.GUN,
                "tacz:no_such_gun", new UnlockRecord.Look(on)), UnlockWire.Status.REFUSED, () -> { }));
        steps.add(new Step("a finish not unlocked", () -> new UnlockWire.Choose(0, UnlockWire.Layer.GUN, gun,
                new UnlockRecord.Look(notHad)), UnlockWire.Status.REFUSED, () -> checks.check(
                "[sync] the refused choice changed nothing", new UnlockRecord.Look(on).equals(UnlockStore.get(player)
                        .guns().get(gun)), UnlockStore.get(player).guns())));
        steps.add(new Step("the gun as it is", () -> new UnlockWire.Choose(0, UnlockWire.Layer.GUN, gun,
                UnlockRecord.Plain.PLAIN), UnlockWire.Status.DONE, () -> checks.check("[sync] the gun is kept as it is",
                UnlockRecord.Plain.PLAIN == UnlockStore.get(player).guns().get(gun), UnlockStore.get(player).guns())));
        steps.add(new Step("a type as it is", () -> new UnlockWire.Choose(0, UnlockWire.Layer.TYPE, type,
                UnlockRecord.Plain.PLAIN), UnlockWire.Status.REFUSED, () -> { }));
        steps.add(new Step("a type the server does not have", () -> new UnlockWire.Choose(0, UnlockWire.Layer.TYPE,
                "no_such_type", UnlockRecord.Random.UNLOCKED), UnlockWire.Status.REFUSED, () -> { }));
        steps.add(new Step("bytes that are no request", null, null, () -> checks.check(
                "[sync] the player is still on after bytes that are no request", online(), player)));
        UnlockPools.Entry pool = FinishTables.pools().plain();
        long price = pool == null || pool.prices() == null ? 0 : pool.prices().price();
        steps.add(new Step("a draw", () -> new UnlockWire.Draw(0, false, UnlockPool.PLAIN, price), null, () -> { }));
        steps.add(new Step("pigment to credits", () -> new UnlockWire.ExchangeCredits(0, 1,
                Exchange.creditsFor(FinishTables.unlock(), 1)), null, () -> { }));
        UnlockRecord[] before = new UnlockRecord[1];
        Runnable nothingTaken = () -> checks.check("[sync] nothing is taken at a price that was not shown",
                UnlockStore.get(player).equals(before[0])
                        && "taczspray.unlock.price_changed".equals(ClientSide.replied(nonce).reason()),
                ClientSide.replied(nonce));
        steps.add(new Step("a draw at a price the player was not shown", () -> {
            before[0] = UnlockStore.get(player);
            return new UnlockWire.Draw(0, false, UnlockPool.PLAIN, price + 1);
        }, UnlockWire.Status.REFUSED, nothingTaken));
        steps.add(new Step("an exchange at a rate the player was not shown", () -> {
            before[0] = UnlockStore.get(player);
            return new UnlockWire.ExchangeCredits(0, 1, Exchange.creditsFor(FinishTables.unlock(), 1) + 1);
        }, UnlockWire.Status.REFUSED, nothingTaken));
        steps.add(new Step("the round went up once", null, UnlockWire.Status.DONE, () -> checks.check(
                "[sync] the reroll raised the round", UnlockStore.get(player).round()
                        > round, round + " -> " + UnlockStore.get(player).round())));
    }

    private boolean online() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.getPlayerList().getPlayer(player) != null;
    }

    private int nonce = -1;
    private int stage;
    private int round0;
    /** What a draw is to cost after each of two reloads: another price, then the owner's. Null before and after. */
    private long[] prices;
    private int turn;
    private int patience;
    /** The rules the client had before a reload, and the ones it has, once its thread got to say. */
    private RulesWire.Rules before;
    private CompletableFuture<RulesWire.Rules> now;

    private void tick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (event.phase != TickEvent.Phase.END || server == null || stage < 0) {
            return;
        }
        try {
            step(server);
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("[sync] the check threw", e);
            checks.check("[sync] the check ran through", false, e);
            end();
        }
    }

    private void step(MinecraftServer server) {
        if (wait > 0) {
            wait--;
            return;
        }
        switch (stage) {
            case 0 -> {
                // the views the client holds are what the server sent
                checks.check("[sync] the client holds every view sent", ClientSide.digest().equals(UnlockSync.digest())
                        && UnlockSync.digest().length() == 64, ClientSide.digest() + " / " + UnlockSync.digest());
                UnlockWire.Mine mine = ClientSide.mine();
                UnlockRecord r = UnlockStore.get(player);
                checks.check("[sync] the client has the player's own balances", mine != null
                        && mine.balances().equals(r.balances()) && mine.pity().equals(r.pity()), mine);
                io.github.ryukadev.taczspray.LookTable table = ClientSide.table();
                checks.check("[sync] the client has the server's table of which looks go on which guns",
                        table.equals(UnlockSync.facts().table()), table);
                stage = 1;
                at = 0;
            }
            case 1 -> {
                if (at > 0) {
                    Step was = steps.get(at - 1);
                    if (was.request() != null) {
                        UnlockWire.Reply reply = ClientSide.replied(nonce);
                        checks.check("[sync] " + was.name(), reply != null && (was.expect() == null
                                || reply.status() == was.expect()), reply);
                    }
                    was.after().run();
                }
                if (at == steps.size()) {
                    stage = 2;
                    return;
                }
                Step s = steps.get(at++);
                if (s.request() == null && s.expect() == null) {
                    byte[] junk = new byte[48];
                    new Random(7).nextBytes(junk);
                    ClientSide.send(junk);
                } else if (s.request() != null) {
                    UnlockWire.Request q = s.request().get();
                    nonce = ClientSide.ask(q);
                }
                wait = APART;
            }
            case 2 -> {
                // a burst: the rate limit answers, and does not drop the player
                List<Integer> sent = new ArrayList<>();
                for (int i = 0; i < 14; i++) {
                    sent.add(ClientSide.ask(new UnlockWire.Favorites(0, UnlockStore.get(player).favorites())));
                }
                nonce = sent.get(sent.size() - 1);
                stage = 3;
                wait = 20;
            }
            case 3 -> {
                UnlockWire.Reply last = ClientSide.replied(nonce);
                checks.check("[sync] a burst of requests is held back, and the player stays on", last != null
                        && last.status() == UnlockWire.Status.LIMITED && online(), last);
                checks.check("[sync] after the requests the client still holds every view sent",
                        ClientSide.digest().equals(UnlockSync.digest()), ClientSide.digest() + " / " + UnlockSync.digest());
                // the death is the first change after a save
                server.saveEverything(false, true, true);
                ServerPlayer p = server.getPlayerList().getPlayer(player);
                round0 = UnlockStore.get(player).round();
                p.kill();
                stage = 4;
                wait = 20;
            }
            case 4 -> {
                // the client has seen the death screen by now: it asks to respawn, as the button does
                ClientSide.respawn();
                stage = 5;
                wait = 40;
            }
            case 5 -> {
                ServerPlayer p = server.getPlayerList().getPlayer(player);
                UnlockRecord r = UnlockStore.get(player);
                checks.check("[sync] respawning is a new round", p != null && p.isAlive() && r.round() == round0 + 1,
                        round0 + " -> " + r.round());
                checks.check("[sync] the client has the new round", ClientSide.digest().equals(UnlockSync.digest()),
                        ClientSide.digest() + " / " + UnlockSync.digest());
                server.saveEverything(false, true, true);
                write(server, r.round() + " " + r.unlocked().size());
                TaczSpray.LOG.info("[sync] saved after the respawn: round {}", r.round());
                long price = FinishTables.unlock().price();
                prices = new long[]{price + 23, price};
                now = ClientSide.rules();
                price(prices[0]);
                stage = 6;
            }
            case 6 -> {
                if (Settings.unlockRules().price() != prices[turn] || !now.isDone()) {
                    late("the settings file is read again");
                    return;
                }
                before = now.join();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
                now = ClientSide.rules();
                stage = 7;
            }
            case 7 -> {
                if (!now.isDone() || now.join() == before) {
                    if (now.isDone()) {
                        now = ClientSide.rules();
                    }
                    late("the client has other rules after a reload");
                    return;
                }
                RulesWire.Rules has = now.join();
                checks.check("[sync] after a reload the client has a draw's new price, " + prices[turn],
                        has != null && FinishTables.unlock().price() == prices[turn]
                                && has.rules().price() == prices[turn]
                                && prices(has.pools()).equals(prices(FinishTables.pools())),
                        has == null ? "no rules" : has.rules().price() + " " + prices(has.pools()) + " / "
                                + FinishTables.unlock().price() + " " + prices(FinishTables.pools()));
                if (++turn < prices.length) {
                    price(prices[turn]);
                    stage = 6;
                } else {
                    prices = null;
                    end();
                }
            }
            default -> { }
        }
    }

    /** Not yet: the check stays where it is, but not for ever. */
    private void late(String what) {
        if (++patience > PATIENCE) {
            checks.check("[sync] " + what, false, "not in " + PATIENCE + " ticks, the price to be "
                    + prices[turn]);
            end();
        }
    }

    private void price(long price) {
        patience = 0;
        try {
            SettingsEdit.set("unlock", "price", String.valueOf(price));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What each pool costs; null for one credits do not draw from. */
    private static Map<String, Series.Prices> prices(UnlockPools pools) {
        Map<String, Series.Prices> out = new TreeMap<>();
        pools.all().forEach((key, e) -> out.put(key, e.prices()));
        return out;
    }

    private void end() {
        stage = -1;
        if (prices != null) {
            // the check ended in the middle: the owner's price stays in the file
            try {
                SettingsEdit.set("unlock", "price", String.valueOf(prices[prices.length - 1]));
            } catch (IOException e) {
                TaczSpray.LOG.error("[sync] could not put the price back", e);
            }
        }
        checks.summary();
        Runtime.getRuntime().halt(0);
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("taczspray").resolve("synccheck.txt");
    }

    private static void write(MinecraftServer server, String what) {
        try {
            Files.createDirectories(file(server).getParent());
            Files.writeString(file(server), what, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String read(MinecraftServer server) {
        try {
            return Files.readString(file(server), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    /** Kept apart so a dedicated server never loads the client's classes. The client's own thread does the sending. */
    private static final class ClientSide {
        /** Read on the client's thread, which is the one that changes it. */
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

        /** Not waited for: the client reads the gun packs again on a reload, and answers after that. */
        static CompletableFuture<RulesWire.Rules> rules() {
            return net.minecraft.client.Minecraft.getInstance().submit(
                    io.github.ryukadev.taczspray.client.ClientUnlocks::rules);
        }

        static UnlockWire.Mine mine() {
            return onClient(() -> io.github.ryukadev.taczspray.client.ClientUnlocks.projection().mine());
        }

        static io.github.ryukadev.taczspray.LookTable table() {
            return onClient(() -> io.github.ryukadev.taczspray.client.ClientUnlocks.projection().table());
        }

        static UnlockWire.Reply replied(int nonce) {
            return onClient(() -> io.github.ryukadev.taczspray.client.ClientUnlocks.replied(nonce));
        }

        /** Sends the request (its number given here) from the client's thread; the number. */
        static int ask(UnlockWire.Request q) {
            int n = io.github.ryukadev.taczspray.client.ClientUnlocks.nextNonce();
            UnlockWire.Request numbered = renumber(q, n);
            net.minecraft.client.Minecraft.getInstance().execute(
                    () -> io.github.ryukadev.taczspray.client.ClientUnlocks.ask(numbered));
            return n;
        }

        static void send(byte[] bytes) {
            net.minecraft.client.Minecraft.getInstance().execute(() -> io.github.ryukadev.taczspray.net.Network
                    .sendToServer(new io.github.ryukadev.taczspray.net.UnlockBytes.Request(bytes)));
        }

        static void respawn() {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.player != null) {
                    mc.player.respawn();
                }
            });
        }

        private static UnlockWire.Request renumber(UnlockWire.Request q, int n) {
            if (q instanceof UnlockWire.Choose c) {
                return new UnlockWire.Choose(n, c.layer(), c.key(), c.choice());
            } else if (q instanceof UnlockWire.Favorites f) {
                return new UnlockWire.Favorites(n, f.looks());
            } else if (q instanceof UnlockWire.Reroll) {
                return new UnlockWire.Reroll(n);
            } else if (q instanceof UnlockWire.ExchangeCredits e) {
                return new UnlockWire.ExchangeCredits(n, e.pigment(), e.seen());
            } else if (q instanceof UnlockWire.ExchangePattern e) {
                return new UnlockWire.ExchangePattern(n, e.look(), e.seen());
            }
            UnlockWire.Draw d = (UnlockWire.Draw) q;
            return new UnlockWire.Draw(n, d.ten(), d.pool(), d.seen());
        }
    }
}
