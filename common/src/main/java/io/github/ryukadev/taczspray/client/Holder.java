package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * Whom a gun is drawn for, as far as this client can tell: on whom it is ({@link Hands}), and whose choices pick its
 * look ({@code chooser}). The two are apart: a gun can be in someone's hands with nobody's choice known for it (a
 * zombie's, or a player's that cannot be told to be theirs), and is then drawn as it is rather than with the wrong
 * player's look. The renderer hooks work this out before the gun is drawn and hand it down; nothing below them reads
 * it from anywhere else.
 *
 * @param hands   on whom the gun is drawn
 * @param chooser the player whose choices pick the gun's look; null when nobody's are known to apply to it
 */
public record Holder(Hands hands, @Nullable UUID chooser) {
    /** On whom a gun is drawn. */
    public enum Hands {
        /** This client's own player: first person, its own hands and body. */
        OWN,
        /** Another living thing: another player, a mob, an armour stand. */
        OTHER,
        /** Nobody: on the ground, in a frame or on a display block, in a screen, inside another gun. */
        NONE
    }

    /** A gun drawn on nobody, for nobody. */
    public static final Holder NONE = new Holder(Hands.NONE, null);

    public Holder {
        Objects.requireNonNull(hands, "hands");
        if (hands == Hands.NONE && chooser != null) {
            throw new IllegalArgumentException("a gun on nobody has nobody's choices");
        }
    }

    /** This client's own player, whose choices apply. */
    public static Holder own(UUID player) {
        return new Holder(Hands.OWN, Objects.requireNonNull(player, "player"));
    }
}
