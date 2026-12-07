package io.github.ryukadev.taczspray;

/**
 * When a finish does something of its own: each is a key of {@code finish.json} holding a {@link Timeline}, and a
 * clock that starts when the thing happens to the gun in the player's own hand.
 */
public enum Moment {
    /** The gun is inspected. An inspection begun while its time line still plays changes nothing. */
    INSPECT("on_inspect");

    /** The key of {@code finish.json} its time line is under. */
    public final String key;

    Moment(String key) {
        this.key = key;
    }
}
