package io.github.ryukadev.taczspray;

/**
 * A world's {@code taczspray/mode.toml}: one line {@code mode = "spray"} or {@code mode = "unlock"}, with comments. The
 * server reads it when the world starts; a world that has none gets one, from the owner's {@code default_mode}.
 */
public final class ModeFile {
    public static final String NAME = "mode.toml";
    /** A mode file is a few lines; one longer than this is not read. */
    public static final int MAX_BYTES = 64 << 10;

    private ModeFile() {
    }

    /**
     * The mode the file sets. Lines that are blank or start with {@code #} are skipped; the one left must be
     * {@code mode = "<mode>"}.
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
            if (close < 0 || !(after.isEmpty() || after.startsWith("#"))) {
                throw new IllegalArgumentException("line " + number + ": the mode goes in quotes, \"spray\" or \"unlock\"");
            }
            String name = value.substring(1, close);
            found = Mode.parse(name).orElseThrow(() -> new IllegalArgumentException(
                    "\"" + name + "\" is not a mode; it is \"spray\" or \"unlock\""));
        }
        if (found == null) {
            throw new IllegalArgumentException("no mode = line");
        }
        return found;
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
