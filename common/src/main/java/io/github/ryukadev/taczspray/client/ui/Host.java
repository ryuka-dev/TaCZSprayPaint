package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;

/**
 * The game around the screens: what they are worked out from, and what they ask of the server. What is asked for shows
 * in {@link #facts} at once ({@link Wishes#over}), or once the server answered ({@link Asking}).
 */
public interface Host {
    /** As of now. The parts the server sent, the choices too, are the same objects while they have not changed. */
    Facts facts();

    /** Whether a request that spends is under way ({@link Asking#waiting}). */
    boolean asking();

    /** Whether it has been for so long that the player should be told. */
    boolean slow();

    /** @param key the gun or the type; null for the default layer. @param choice null to clear the layer */
    void choose(UnlockWire.Layer layer, @Nullable String key, @Nullable Chosen choice);

    void favorite(String look, boolean on);

    /** Has the random picks drawn anew. */
    void reroll();

    /**
     * @param pool the pool's key
     * @param seen the price shown: the server takes no other
     */
    void draw(String pool, boolean ten, long seen);

    /** Unlocks a look for pigment. */
    void exchangePattern(String look, long seen);

    /** Turns pigment into credits. @param seen the credits shown for it */
    void exchangeCredits(long pigment, long seen);
}
