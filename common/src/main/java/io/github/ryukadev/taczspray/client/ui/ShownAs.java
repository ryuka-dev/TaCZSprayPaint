package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One thing taken to have another look than its own while something is done with it, and only then: a screen draws a gun
 * as it would be with a finish it does not have. Told by the very object: another that is equal to it, drawn meanwhile,
 * keeps its own look. One thread's.
 *
 * @param <G> what is shown
 * @param <L> a look
 */
public final class ShownAs<G, L> {
    @Nullable
    private G shown;
    private Optional<L> look = Optional.empty();

    /** @param as the look; empty for none, whatever the thing's own is */
    public <R> R during(G thing, Optional<L> as, Supplier<R> work) {
        G shownBefore = shown;
        Optional<L> lookBefore = look;
        shown = thing;
        look = as;
        try {
            return work.get();
        } finally {
            shown = shownBefore;
            look = lookBefore;
        }
    }

    /** The look the thing is shown with now, empty for none; null when it is not being shown so. */
    @Nullable
    public Optional<L> of(@Nullable G thing) {
        return thing != null && thing == shown ? look : null;
    }
}
