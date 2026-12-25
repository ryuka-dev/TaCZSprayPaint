package io.github.ryukadev.taczspray;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A world's {@code taczspray/mode.toml}: one line {@code mode = "spray"} or {@code mode = "unlock"}, with comments. The
 * server reads it when the world starts; a world that has none gets one, from the owner's {@code default_mode}.
 */
public final class ModeFile {
    public static final String NAME = "mode.toml";
    /** A mode file is a few lines; one longer than this is not read. */
    public static final int MAX_BYTES = 64 << 10;
    /** A mode without quotes. */
    private static final Pattern WORD = Pattern.compile("[A-Za-z]+");

    private ModeFile() {
    }

    /**
     * The mode the file sets. Lines that are blank or start with {@code #} are skipped; the one left must be
     * {@code mode = "<mode>"}, with or without the quotes TOML asks for: the mode is one word, and a world that does
     * not start over a missing quote helps nobody.
     *
     * @throws IllegalArgumentException saying what is wrong, when it is not such a file
     */
    public static Mode read(String text) {
        if (text.length() > MAX_BYTES) {
            throw new IllegalArgumentException("longer than a mode file can be");
        }
        Mode found = null;
        int number = 0;
        for (String raw : text.split("\r?\n", -1)) {
            number++;
            String line = raw.strip();
            if (number == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1).strip();
            }
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            String key = eq < 0 ? "" : line.substring(0, eq).strip();
            if (!key.equals("mode") && !key.equals("\"mode\"") && !key.equals("'mode'")) {
                throw new IllegalArgumentException("line " + number + " is not mode = \"spray\" or mode = \"unlock\"");
            }
            if (found != null) {
                throw new IllegalArgumentException("line " + number + " sets the mode a second time");
            }
            String value = line.substring(eq + 1).strip();
            char quote = value.isEmpty() ? ' ' : value.charAt(0);
            int close = quote == '"' || quote == '\'' ? value.indexOf(quote, 1) : -1;
            String after = close < 0 ? "" : value.substring(close + 1).strip();
            String name;
            if (close >= 0 && (after.isEmpty() || after.startsWith("#"))) {
                name = value.substring(1, close);
            } else {
                int comment = value.indexOf('#');
                name = (comment < 0 ? value : value.substring(0, comment)).strip();
                if (!WORD.matcher(name).matches()) {
                    throw new IllegalArgumentException("line " + number + ": the mode is one word in quotes, "
                            + "\"spray\" or \"unlock\"");
                }
            }
            found = Mode.parse(name).orElseThrow(() -> new IllegalArgumentException(
                    "\"" + name + "\" is not a mode; it is \"spray\" or \"unlock\""));
        }
        if (found == null) {
            throw new IllegalArgumentException("no mode = line");
        }
        return found;
    }

    /**
     * What to log when a world starts in spray mode although the owner's settings say worlds start in unlock mode: the
     * world had its file before they were set. Empty when they agree; a world put in unlock mode by its own file in a
     * folder of spray-mode worlds is what someone meant.
     *
     * @param file the world's mode file
     */
    public static Optional<String> defaultNotApplied(Mode world, Mode byDefault, String file) {
        if (world != Mode.SPRAY || byDefault != Mode.UNLOCK) {
            return Optional.empty();
        }
        return Optional.of("This world is in spray mode (" + file + "). default_mode = \"unlock\" in settings.toml "
                + "applies only to a world started for the first time. For this world, set mode = \"unlock\" in that "
                + "file and restart");
    }

    /** The file a world gets. */
    public static String text(Mode mode) {
        return """
                # TaCZ Spray Paint: this world's mode. Read when the world starts: restart after changing it.
                #   "spray"  - spray cans paint the gun in hand (for players in survival)
                #   "unlock" - cans and credits unlock finishes for the player, who picks what their guns show
                #              (for servers and modpacks)
                # Switching deletes nothing: unlocks and balances stay with the players, finishes stay on the guns.
                mode = "%s"
                """.formatted(mode.key());
    }
}
