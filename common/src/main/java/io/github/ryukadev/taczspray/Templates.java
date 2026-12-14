package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The owner's command templates ({@code [unlock.commands]}): placeholders such as {@code {player}} filled with values
 * the server itself made (ids, numbers), never with anything a player typed. One pass, left to right: a value is never
 * read again for placeholders, and every character a value could use to break out of its place in a command (spaces,
 * quotes, braces, brackets, slashes) is replaced with {@code _}. A placeholder the template's trigger has no value for
 * is left as written, so a typo shows in the log instead of running as something else.
 */
public final class Templates {
    /** A player name that is safe to put in a command as it is (Minecraft's own rule for names). */
    public static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern SCORE_NAME = Pattern.compile("[A-Za-z0-9_.+\\-]{1,40}");
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_.:+\\-#]");
    /** The longest a value is put in a command; longer is cut. */
    public static final int MOST_VALUE = 96;

    private Templates() {
    }

    /** The player as a template names them: the name when it is a plain one, else the UUID. */
    public static String player(@Nullable String name, UUID uuid) {
        return name != null && PLAYER_NAME.matcher(name).matches() ? name : uuid.toString();
    }

    /**
     * The player as a scoreboard holder: the name when it has only characters a command takes without quotes
     * (Bedrock players' names start with a dot, for one), else the UUID. For scoreboard commands; {@link #player} is for
     * arguments that pick an entity.
     */
    public static String scoreName(@Nullable String name, UUID uuid) {
        return name != null && SCORE_NAME.matcher(name).matches() ? name : uuid.toString();
    }

    /** {@code value} as it may stand in a command: unsafe characters as {@code _}, at most {@link #MOST_VALUE}. */
    public static String safe(String value) {
        StringBuilder out = new StringBuilder(Math.min(value.length(), MOST_VALUE));
        for (int i = 0; i < value.length() && out.length() < MOST_VALUE; i++) {
            char c = value.charAt(i);
            out.append(SAFE.matcher(String.valueOf(c)).matches() ? c : '_');
        }
        return out.toString();
    }

    /** {@code template} with each {@code {key}} that {@code values} has replaced by its value, made {@link #safe}. */
    public static String fill(String template, Map<String, String> values) {
        StringBuilder out = new StringBuilder(template.length() + 32);
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            if (c == '{') {
                int end = template.indexOf('}', i + 1);
                if (end > i) {
                    String value = values.get(template.substring(i + 1, end));
                    if (value != null) {
                        out.append(safe(value));
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
