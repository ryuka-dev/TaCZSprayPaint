package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.UnlockOutcome;

import java.util.List;
import java.util.function.Supplier;

/**
 * What things are called in the player's language. A loader answers from the game's language files, the gun packs and
 * what the server sent; the last two are other people's texts, so the screens only read them {@link #clean}.
 */
public interface Words {
    /** A sentence of the language file with its arguments. */
    String say(String key, Object... args);

    String look(String look);

    /** By TaCZ's gun id. */
    String gun(String gun);

    /** By TaCZ's gun type. */
    String type(String type);

    /** A series, by its pool's key ({@code series.metal}). */
    String series(String pool);

    /** What a refusal says ({@link io.github.ryukadev.taczspray.UnlockWire.Reply}); its arguments are to be worded. */
    String told(String key, List<UnlockOutcome.Arg> args);

    /**
     * What the game has for a key, unless that is nothing: a blank text, or the key itself, which is what the game
     * answers with where no language has one. Then the other text, unless that is nothing too, else the last.
     */
    static String or(String said, String key, Supplier<String> other, String last) {
        if (!said.isBlank() && !said.equals(key)) {
            return said;
        }
        String second = other.get();
        return second != null && !second.isBlank() ? second : last;
    }

    /** The same words, without what would change how the text around a name is drawn. */
    static Words clean(Words from) {
        return new Words() {
            @Override
            public String say(String key, Object... args) {
                return from.say(key, args);
            }

            @Override
            public String told(String key, List<UnlockOutcome.Arg> args) {
                return from.told(key, args);
            }

            @Override
            public String look(String look) {
                return plain(from.look(look));
            }

            @Override
            public String gun(String gun) {
                return plain(from.gun(gun));
            }

            @Override
            public String type(String type) {
                return plain(from.type(type));
            }

            @Override
            public String series(String pool) {
                return plain(from.series(pool));
            }
        };
    }

    /** {@link Series#plain}. */
    static String plain(String name) {
        return Series.plain(name);
    }
}
