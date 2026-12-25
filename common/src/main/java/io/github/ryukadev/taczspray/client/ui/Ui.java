package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.UnlockOutcome;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * Where a player is in the screens, but for how far a page is scrolled and what has the focus: those change nothing of
 * what is laid out. {@link ScreenState} makes another whenever one of these changes.
 *
 * @param gun     the gun shown; null when the server has none that takes a look
 * @param preview what is previewed, or null
 * @param hover   the node pointed at, only while that changes what is laid out: a layer's button while it clears, a
 *                look's cell while nothing is previewed; else null
 * @param pool    the key of the pool to draw from
 * @param search  what the guns are searched for, as typed
 * @param asking  a request that spends is under way: no other can be sent
 * @param slow    and the server has not answered it in a while
 */
record Ui(Tab tab, @Nullable String gun, @Nullable Chosen preview, @Nullable String hover, @Nullable Note note,
          @Nullable Box box, String pool, String search, boolean asking, boolean slow) {
    /** What the box over the page asks. */
    sealed interface Box {
        /** Whether pigment is to be spent on a look. */
        record Unlock(String look) implements Box {
        }

        /** How much pigment is to become credits. */
        record Trade(long pigment) implements Box {
        }
    }

    /** What is said under the gun of what was just done. Kept as what happened, so that it goes when it is no longer so. */
    sealed interface Note {
        /** A choice was put on a layer. */
        record Applied(LookPick.Layer layer, Chosen choice) implements Note {
        }

        /** A look was had for pigment. */
        record Unlocked(String look) implements Note {
        }

        /** Why the server did not do what was asked, or that it is not known whether it did. */
        record Told(String key, List<UnlockOutcome.Arg> args) implements Note {
            public Told {
                args = List.copyOf(args);
            }
        }
    }

    Ui {
        Objects.requireNonNull(tab, "tab");
        Objects.requireNonNull(pool, "pool");
        Objects.requireNonNull(search, "search");
    }

    Ui tab(Tab tab) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui gun(@Nullable String gun) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui preview(@Nullable Chosen preview) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui hover(@Nullable String hover) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui note(@Nullable Note note) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui box(@Nullable Box box) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui pool(String pool) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui search(String search) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }

    Ui asking(boolean asking, boolean slow) {
        return new Ui(tab, gun, preview, hover, note, box, pool, search, asking, slow);
    }
}
