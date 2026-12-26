package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * How what the player asked for ended, told once a tick to the screen that is open; with none open, what was spent is
 * told in the chat, and how a choice ended is not told: the guns show it. The only one that takes the results of
 * {@link Asking} and {@link Wishes}, so that none is kept for a screen opened much later. The client's game thread's.
 */
public final class Endings {
    /** A screen that shows them, while it is open. What a request changed is in the player's own data by then. */
    public interface Screen {
        void ended(Asking.Result result);

        void ended(Wishes.Outcome outcome);
    }

    private final Asking asking;
    private final Wishes wishes;
    private final Consumer<Asking.Result> chat;
    @Nullable
    private Screen open;

    /** @param chat says what a request that spends came to when no screen is open to show it */
    public Endings(Asking asking, Wishes wishes, Consumer<Asking.Result> chat) {
        this.asking = asking;
        this.wishes = wishes;
        this.chat = chat;
    }

    /** The screen opened, in place of any before it; the same one may say so again. */
    public void opened(Screen screen) {
        open = screen;
    }

    /** The screen closed: nothing more is told to it. One that opened since stays. */
    public void closed(Screen screen) {
        if (open == screen) {
            open = null;
        }
    }

    public void tick() {
        Asking.Result result = asking.take();
        if (result != null) {
            if (open != null) {
                open.ended(result);
            } else {
                chat.accept(result);
            }
        }
        for (Wishes.Outcome o; (o = wishes.take()) != null; ) {
            // asked each time: a screen may close over what it is told
            if (open != null) {
                open.ended(o);
            }
        }
    }
}
