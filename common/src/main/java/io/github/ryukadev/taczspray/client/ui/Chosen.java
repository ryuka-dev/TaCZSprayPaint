package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockRecord;

import javax.annotation.Nullable;

/**
 * A choice as the screens show it and ask for it: a look, one picked at random, or the gun as it is.
 *
 * @param look the look's name for {@link Kind#LOOK}, else empty
 */
public record Chosen(Kind kind, String look) {
    public enum Kind { LOOK, FAVORITES, UNLOCKED, PLAIN }

    public static final Chosen FAVORITES = new Chosen(Kind.FAVORITES, "");
    public static final Chosen UNLOCKED = new Chosen(Kind.UNLOCKED, "");
    /** The gun as TaCZ draws it, whatever the layers after say: for a gun alone. */
    public static final Chosen PLAIN = new Chosen(Kind.PLAIN, "");

    public Chosen {
        if ((kind == Kind.LOOK) == look.isEmpty()) {
            throw new IllegalArgumentException(kind + " " + look);
        }
    }

    public static Chosen look(String look) {
        return new Chosen(Kind.LOOK, look);
    }

    @Nullable
    static Chosen of(@Nullable UnlockRecord.Choice choice) {
        if (choice == null) {
            return null;
        }
        if (choice instanceof UnlockRecord.Look l) {
            return look(l.look());
        }
        if (choice == UnlockRecord.Plain.PLAIN) {
            return PLAIN;
        }
        return switch ((UnlockRecord.Random) choice) {
            case FAVORITES -> FAVORITES;
            case UNLOCKED -> UNLOCKED;
        };
    }

    boolean random() {
        return kind == Kind.FAVORITES || kind == Kind.UNLOCKED;
    }

    /** How a record has it. */
    public UnlockRecord.Choice choice() {
        return switch (kind) {
            case LOOK -> new UnlockRecord.Look(look);
            case FAVORITES -> UnlockRecord.Random.FAVORITES;
            case UNLOCKED -> UnlockRecord.Random.UNLOCKED;
            case PLAIN -> UnlockRecord.Plain.PLAIN;
        };
    }
}
