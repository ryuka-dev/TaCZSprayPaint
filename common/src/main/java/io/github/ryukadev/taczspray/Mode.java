package io.github.ryukadev.taczspray;

import java.util.Locale;
import java.util.Optional;

/**
 * A world's mode, read once when the world starts ({@code <world>/taczspray/mode.toml}) and the same until it stops.
 * Switching deletes nothing: what players unlocked stays in their records, and sprayed guns keep their finishes.
 */
public enum Mode {
    /** Spray cans paint the gun in hand (the mod as it always was): for players in survival. */
    SPRAY("spray"),
    /** Cans and credits unlock patterns for the player, who chooses what their guns show: for servers and packs. */
    UNLOCK("unlock");

    private final String key;

    Mode(String key) {
        this.key = key;
    }

    /** As the files write it. */
    public String key() {
        return key;
    }

    /** The mode a file names ("spray", "unlock", any case, spaces around ignored), if it is one. */
    public static Optional<Mode> parse(String text) {
        String k = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        for (Mode m : values()) {
            if (m.key.equals(k)) {
                return Optional.of(m);
            }
        }
        return Optional.empty();
    }
}
