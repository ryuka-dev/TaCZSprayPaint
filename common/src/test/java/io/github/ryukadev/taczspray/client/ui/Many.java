package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.TestPools;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** A server with as many looks as asked for, and one gun of the pictures' that takes them all. */
final class Many {
    private static final Facts OF = Fixture.read("01").facts;
    private static final String GUN = "tacz:ak47";

    private Many() {
    }

    static String look(int i) {
        return String.format("look%05d", i);
    }

    static Facts facts(int looks, int had, int series) {
        return facts(looks, had, series, new AtomicInteger());
    }

    /**
     * @param had    how many of them the player has
     * @param series how many series there are beside the plain pool, as {@link TestPools#of} makes them
     * @param named  counts how often a look's name was asked for
     */
    static Facts facts(int looks, int had, int series, AtomicInteger named) {
        Map<String, LookTable.Entry> table = new LinkedHashMap<>();
        List<String> has = new ArrayList<>();
        for (int i = 0; i < looks; i++) {
            table.put(look(i), new LookTable.Entry(Set.of(GUN), false, i % 5 + 1, 0, Map.of()));
            if (i < had) {
                has.add(look(i));
            }
        }
        LookTable of = new LookTable(Map.of(GUN, "rifle"), table);
        Words words = new Words() {
            @Override
            public String say(String key, Object... args) {
                return OF.words().say(key, args);
            }

            @Override
            public String modsButton() {
                return OF.words().modsButton();
            }

            @Override
            public String look(String look) {
                named.incrementAndGet();
                return "Pattern " + look.substring(4);
            }

            @Override
            public String gun(String gun) {
                return OF.words().gun(gun);
            }

            @Override
            public String type(String type) {
                return OF.words().type(type);
            }

            @Override
            public String series(String pool) {
                return pool;
            }

            @Override
            public String told(String key, List<UnlockOutcome.Arg> args) {
                return key;
            }
        };
        UnlockWire.Config config = UnlockWire.Config.NONE;
        return new Facts(OF.language(), 0, 427, 240, OF.player(), new UnlockProjection.View(1, config, has), config,
                new UnlockWire.Mine(Map.of(Wallet.CREDITS, 5000L, Wallet.PIGMENT, 500L), Map.of(), has), of,
                new Rules(UnlockRules.DEFAULT, TestPools.of(List.copyOf(table.keySet()), series)), words, OF.types(), List.of(GUN), GUN, Map.of(), false, false);
    }
}
