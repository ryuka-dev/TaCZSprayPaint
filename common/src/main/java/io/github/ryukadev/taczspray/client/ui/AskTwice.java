package io.github.ryukadev.taczspray.client.ui;

/**
 * A button that does what cannot be undone: the first press only asks for a second, and says what it would do. The
 * second counts once {@link ScreenState#GUARD} has passed, or a double click would be both. Anything else the player
 * does takes the question back.
 */
public final class AskTwice {
    private boolean asking;
    private long since;

    /** @return whether to do it now */
    public boolean press(long now) {
        if (!asking) {
            asking = true;
            since = now;
            return false;
        }
        return now - since >= ScreenState.GUARD;
    }

    /** Whether it was pressed once: the next press may do it. */
    public boolean asking() {
        return asking;
    }

    public void forget() {
        asking = false;
    }
}
