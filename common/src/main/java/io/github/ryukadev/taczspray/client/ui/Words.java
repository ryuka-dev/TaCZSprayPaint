package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockOutcome;

import java.util.List;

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

    /** The same, without what would change how the text around a name is drawn. */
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

    /** A name on one line, without formatting codes and marks that turn the direction of what follows. */
    static String plain(String name) {
        StringBuilder out = null;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean turns = c == '\u061C' || c == '\u200E' || c == '\u200F' || c >= '\u202A' && c <= '\u202E'
                    || c >= '\u2066' && c <= '\u2069';
            if (c == '\u00A7' || turns || Character.isISOControl(c)) {
                if (out == null) {
                    out = new StringBuilder(name.substring(0, i));
                }
                if (c == '\n' || c == '\t') {
                    out.append(' ');
                } else if (c == '\u00A7') {
                    i++;
                }
            } else if (out != null) {
                out.append(c);
            }
        }
        return out == null ? name : out.toString();
    }
}
