package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.RequestCheck;
import io.github.ryukadev.taczspray.UnlockDraw;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * A server with one player for the screens to talk to: it answers with the functions the real one uses. Choices are
 * done at once, as they show at once in the game; what spends waits for {@link #answer}.
 */
final class PlayServer implements Host {
    private final Facts from;
    private final LookTable table;
    Rules rules;
    UnlockRecord record;
    final Set<String> plain = new HashSet<>();
    List<String> carried;
    @Nullable
    String held;
    Map<String, String> painted = Map.of();
    int width;
    int height;
    boolean slow;
    boolean alone;
    /** What was asked, in order, in words. */
    final List<String> asked = new ArrayList<>();
    @Nullable
    private UnlockWire.Request waiting;
    @Nullable
    private Runnable work;
    List<UnlockDraw.Pull> pulls = List.of();
    private final Random random = new Random(7);
    private Facts now;
    private UnlockRecord nowOf;
    private int number;

    /** With the player of a picture. */
    PlayServer(Fixture f) {
        from = f.facts;
        table = from.table();
        rules = from.rules();
        carried = from.carried();
        held = from.held();
        width = from.width();
        height = from.height();
        plain.addAll(from.plain());
        painted = from.painted();
        UnlockRecord r = UnlockRecord.empty(from.player());
        for (String look : from.mine().unlocked()) {
            r = r.unlock(look);
        }
        for (Map.Entry<String, Long> b : from.mine().balances().entrySet()) {
            r = r.withBalance(b.getKey(), b.getValue());
        }
        for (Map.Entry<String, Integer> p : from.mine().pity().entrySet()) {
            r = r.withPity(p.getKey(), p.getValue());
        }
        r = r.withFavorites(from.config().favorites()).withFallback(from.config().fallback());
        for (Map.Entry<String, UnlockRecord.Choice> g : from.config().guns().entrySet()) {
            r = r.withGun(g.getKey(), g.getValue());
        }
        for (Map.Entry<String, UnlockRecord.Choice> t : from.config().types().entrySet()) {
            r = r.withType(t.getKey(), t.getValue());
        }
        record = r;
    }

    static PlayServer rich(Fixture f) {
        PlayServer s = new PlayServer(f);
        s.record = s.record.withBalance(Wallet.CREDITS, 50_000).withBalance(Wallet.PIGMENT, 50_000);
        return s;
    }

    @Override
    public Facts facts() {
        if (now == null || nowOf != record || !now.plain().equals(plain) || now.rules() != rules
                || !now.carried().equals(carried) || now.width() != width || now.height() != height
                || !now.painted().equals(painted) || now.alone() != alone) {
            boolean same = now != null && nowOf == record;
            UnlockWire.Config config = same ? now.config() : new UnlockWire.Config(record.favorites(), record.guns(),
                    record.types(), record.fallback());
            List<String> has = List.copyOf(record.unlocked());
            now = new Facts(from.language(), 0, width, height, from.player(),
                    same ? now.view() : new UnlockProjection.View(record.round(), config, has), config,
                    same ? now.mine() : new UnlockWire.Mine(record.balances(), record.pity(), has), table, rules,
                    from.words(), from.types(), carried, held, painted, plain, alone, false);
            nowOf = record;
        }
        return now;
    }

    @Override
    public boolean asking() {
        return waiting != null;
    }

    @Override
    public boolean slow() {
        return slow;
    }

    private void apply(UnlockWire.Request q) {
        Map<String, String> types = table.typeOf();
        RequestCheck.Outcome o = RequestCheck.apply(record, q,
                new UnlockFacts(types, types.keySet(), new HashSet<>(types.values()), table));
        record = assertInstanceOf(RequestCheck.Changed.class, o, () -> "turned down: " + q + " " + o).record();
    }

    @Override
    public void choose(UnlockWire.Layer layer, @Nullable String key, @Nullable Chosen choice) {
        asked.add("choose " + layer + " " + key + " " + (choice == null ? "-" : choice.kind() + " " + choice.look()));
        if (layer == UnlockWire.Layer.GUN) {
            plain.remove(key);
        }
        if (choice == Chosen.PLAIN) {
            assertEquals(UnlockWire.Layer.GUN, layer, "only a gun can be as it is");
            plain.add(key);
            record = record.withGun(key, null);
        } else {
            apply(new UnlockWire.Choose(++number, layer, key, choice == null ? null : choice.choice()));
        }
    }

    @Override
    public void favorite(String look, boolean on) {
        asked.add("favorite " + look + " " + on);
        List<String> looks = new ArrayList<>(record.favorites());
        looks.remove(look);
        if (on) {
            looks.add(look);
        }
        apply(new UnlockWire.Favorites(++number, looks));
    }

    @Override
    public void reroll() {
        asked.add("reroll");
        apply(new UnlockWire.Reroll(++number));
    }

    private void spend(UnlockWire.Request q, String words, Runnable does) {
        assertFalse(asking(), "asked while another was under way: " + words);
        asked.add(words);
        waiting = q;
        work = does;
    }

    @Override
    public void draw(String key, boolean ten, long seen) {
        UnlockPools.Entry pool = rules.pools().all().get(key);
        spend(request(0, key), "draw " + key + " " + (ten ? 10 : 1) + " " + seen, () -> {
            assertEquals(ten ? pool.prices().tenPrice() : pool.prices().price(), seen);
            UnlockDraw.Done d = assertInstanceOf(UnlockDraw.Done.class, UnlockDraw.draw(record, pool.pool(),
                    rules.rules(), pool.prices().price(), pool.prices().tenPrice(), ten ? 10 : 1,
                    UnlockDraw.Payment.CREDITS, pool.refunds(), true, random::nextDouble));
            record = d.record();
            pulls = d.pulls();
        });
    }

    @Override
    public void exchangePattern(String look, long seen) {
        spend(request(1, look), "unlock " + look + " " + seen, () -> {
            assertEquals(rules.price(look), seen);
            UnlockPool pool = rules.pools().plain().pool();
            record = assertInstanceOf(Exchange.Done.class, Exchange.toPattern(record, rules.rules(), pool, look)).record();
            record = UnlockDraw.place(record, look, pool);
        });
    }

    @Override
    public void exchangeCredits(long pigment, long seen) {
        spend(request(2, ""), "trade " + pigment + " " + seen, () -> {
            Exchange.Done d = assertInstanceOf(Exchange.Done.class, Exchange.toCredits(record, rules.rules(), pigment));
            assertEquals(seen, d.credits());
            record = d.record();
        });
    }

    private UnlockWire.Request request(int kind, String on) {
        return switch (kind) {
            case 0 -> new UnlockWire.Draw(++number, false, null);
            case 1 -> new UnlockWire.ExchangePattern(++number, on);
            default -> new UnlockWire.ExchangeCredits(++number, 1);
        };
    }

    /** Does what was asked for and answers. */
    Asking.Result answer() {
        work.run();
        return reply(UnlockWire.Status.DONE, "");
    }

    /** Answers without having done it. */
    Asking.Result reply(@Nullable UnlockWire.Status status, String reason) {
        Asking.Result r = new Asking.Result(waiting, status == null ? null
                : new UnlockWire.Reply(waiting.nonce(), status, reason, List.of(), List.of()));
        waiting = null;
        work = null;
        slow = false;
        return r;
    }

    /** Does it, but the answer does not come. */
    Asking.Result lose() {
        work.run();
        return reply(null, "");
    }
}
