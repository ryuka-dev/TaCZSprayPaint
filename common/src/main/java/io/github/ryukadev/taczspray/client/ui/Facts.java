package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Everything of the game the screens are worked out from, as it is at one moment: what the server said of the player
 * and of its rules, what they carry, the window. Nothing in it changes; when something does, the loader makes another
 * and {@link #same} says whether there is anything to work out again.
 *
 * @param language the game's language code
 * @param reloads  goes up whenever names or the font may have changed without the language changing (a reload of the
 *                 resources or of the gun packs)
 * @param width    the window in the screen's own pixels; smaller than {@value #LEAST_WIDTH} by {@value #LEAST_HEIGHT}
 *                 counts as that
 * @param view     the player's own choices, as every client is told of them; null until the server has
 * @param config   the choices the screens show: the view's, with what is on its way to the server done to them
 *                 ({@link Wishes#over}, which gives the same object while neither changes)
 * @param mine     what only the player is told: balances, pity, every look they have; null until the server has
 * @param table    which looks go on which guns
 * @param rules    null when the server sent none that read
 * @param types    TaCZ's gun types in the order their guns are listed in
 * @param carried  the guns in the player's inventory, each once, as they lie
 * @param held     the gun in the main hand, or null
 * @param painted  guns carried that are painted (spray mode's cans), to the look on them
 * @param alone    a single-player world not open to others: nobody is sent the player's choices
 * @param craft    whether spray cans can be crafted in this world
 */
public record Facts(String language, int reloads, int width, int height, UUID player,
                    @Nullable UnlockProjection.View view, UnlockWire.Config config,
                    @Nullable UnlockWire.Mine mine, LookTable table,
                    @Nullable Rules rules, Words words, List<String> types, List<String> carried,
                    @Nullable String held, Map<String, String> painted, boolean alone, boolean craft) {
    public static final int LEAST_WIDTH = 320;
    public static final int LEAST_HEIGHT = 240;

    public Facts {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(table, "table");
        width = Math.max(width, LEAST_WIDTH);
        height = Math.max(height, LEAST_HEIGHT);
        types = List.copyOf(types);
        carried = List.copyOf(carried);
        painted = Map.copyOf(painted);
    }

    /**
     * Whether nothing a screen shows can differ. What the server sent is compared by being the same object: it is
     * replaced whenever something of it changes, and comparing it by value would cost more than drawing it.
     */
    public boolean same(Facts o) {
        return sameLooks(o) && sameNames(o) && rules == o.rules && width == o.width && height == o.height
                && alone == o.alone && craft == o.craft && Objects.equals(held, o.held)
                && carried.equals(o.carried) && painted.equals(o.painted) && types.equals(o.types);
    }

    /** Whether everything is called, and written as wide, as it was. */
    boolean sameNames(Facts o) {
        return language.equals(o.language) && reloads == o.reloads;
    }

    /** Whether every gun shows what it did (the choices, not the paint on a gun). */
    boolean sameLooks(Facts o) {
        return view == o.view && config == o.config && mine == o.mine && table == o.table && player.equals(o.player);
    }

    /** The favourites this server has, in the order they were added. */
    List<String> favorites() {
        return config.favorites().stream().filter(table::inTable).toList();
    }

    /** The looks the player has that this server has, in the order they came. */
    List<String> had() {
        return mine == null ? List.of() : mine.unlocked().stream().filter(table::inTable).toList();
    }

    boolean has(String look) {
        return mine != null && mine.unlocked().contains(look);
    }

    /** The looks the player has, for a page that asks of hundreds: {@link #has} goes through all of them each time. */
    Set<String> unlocked() {
        return mine == null ? Set.of() : new HashSet<>(mine.unlocked());
    }

    long credits() {
        return balance(Wallet.CREDITS);
    }

    long pigment() {
        return balance(Wallet.PIGMENT);
    }

    private long balance(String currency) {
        return mine == null ? 0 : mine.balances().getOrDefault(currency, 0L);
    }

    int pity(String pool) {
        return mine == null ? 0 : mine.pity().getOrDefault(pool, 0);
    }

    String creditsName() {
        String own = rules == null ? null : UnlockRules.nameFor(rules.rules().creditsNames(), language);
        return own != null ? Words.plain(own) : words.say(Texts.CREDITS);
    }

    String pigmentName() {
        String own = rules == null ? null : UnlockRules.nameFor(rules.rules().pigmentNames(), language);
        return own != null ? Words.plain(own) : words.say(Texts.PIGMENT);
    }

    /** The one gun a look is for, or null. */
    @Nullable
    String boundTo(String look) {
        return table.bound().get(look);
    }

    int grade(String look) {
        return table.inTable(look) ? table.grade(look) : 0;
    }

    /** Whether any look goes on the gun. */
    boolean takes(String gun) {
        return !table.looksOn(gun).isEmpty();
    }

    /**
     * The gun to show first: the one in hand, else the first carried that takes looks, else the one shown last, else
     * the first of the table that does. Null when the server has no gun that takes one.
     */
    @Nullable
    public String firstGun(@Nullable String last) {
        return firstGun(null, last);
    }

    /** The same for a look: of the guns it goes on. The one gun a look is for is that one. */
    @Nullable
    public String firstGun(@Nullable String look, @Nullable String last) {
        if (look != null && boundTo(look) != null) {
            return boundTo(look);
        }
        if (held != null && goes(look, held)) {
            return held;
        }
        for (String gun : carried) {
            if (goes(look, gun)) {
                return gun;
            }
        }
        if (last != null && goes(look, last)) {
            return last;
        }
        for (String type : types) {
            for (Map.Entry<String, String> e : table.typeOf().entrySet()) {
                if (e.getValue().equals(type) && goes(look, e.getKey())) {
                    return e.getKey();
                }
            }
        }
        return null;
    }

    private boolean goes(@Nullable String look, String gun) {
        return look == null ? takes(gun) : table.on(look, gun);
    }
}
