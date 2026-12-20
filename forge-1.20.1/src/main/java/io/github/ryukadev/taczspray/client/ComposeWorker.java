package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Composing's side: reads the finishes ({@link Composer#head}, {@link Composer#describe}), composes their textures
 * and says how large one will be, from what it is handed alone, and owns the {@link ComposeCaches} it keeps between
 * them; nothing else touches those. It touches nothing the rest of the mod or the game owns but the resources, read
 * as {@link ComposeFiles} reads them, and hands back what it has to say.
 *
 * <p>Each answer is of the resources as one epoch holds them ({@link ResourceEpoch}): when they were swapped while
 * it was worked out, it is not given ({@link ResourceUnavailable}, as for a file that could not be read just now)
 * and what was kept of the old ones is dropped before the next.
 *
 * <p>One thread at a time, and the same one throughout.
 */
final class ComposeWorker {
    private final ComposeCaches caches = new ComposeCaches();

    /** A finish read, and whether it lands on the gun as its region is now. */
    record Described(Composer.Description description, boolean lands) {
    }

    /** What a finish's files say of the region it paints; empty when it cannot be read (said why). */
    Optional<Composer.Head> head(Composer.Source source, Composer.Warnings said) {
        long e = begin(source.generation());
        return sound(e, Composer.head(source, caches, said));
    }

    /**
     * The rest of a finish, and whether it lands on the gun as the region's {@code models} are; empty when it cannot
     * be read (said why).
     */
    Optional<Described> describe(Composer.Head head, RegionSource.Models models, Composer.Warnings said) {
        long e = begin(head.source().generation());
        Optional<Described> out = Composer.describe(head, caches, said)
                .map(d -> new Described(d, Composer.lands(d, models, caches, said)));
        return sound(e, out);
    }

    /** The texture of a job ({@link Composer#compose}); null when it cannot be composed (said why). */
    @Nullable
    Composer.Composed compose(Composer.Job job, Composer.Warnings said, Composer.Laps laps) {
        long e = begin(job.generation());
        return sound(e, Composer.compose(job, caches, said, laps));
    }

    /** About what the texture of a key of this finish will take ({@link Composer#estimate}). */
    long estimate(Composer.Key key, Composer.Description d, RegionSource.Models models, long generation,
                  boolean shaders) {
        long e = begin(generation);
        return sound(e, Composer.estimate(key, d, models, caches, shaders));
    }

    /** Everything was forgotten: what is kept goes now rather than with the next job, which may be long in coming. */
    void forgotten(long generation) {
        caches.at(generation);
    }

    /**
     * Before a job: the epoch it reads in, what was kept of another epoch or an earlier generation dropped.
     *
     * @throws Stale for a job of a generation forgotten since
     */
    private long begin(long generation) {
        if (!caches.at(generation)) {
            throw Stale.NOW;
        }
        long e = ComposeFiles.epoch().now();
        caches.readIn(e);
        return e;
    }

    /** What was worked out in epoch {@code e}, when the resources were not swapped meanwhile. */
    private static <T> T sound(long e, T out) {
        if (!ComposeFiles.epoch().sound(e)) {
            throw new ResourceUnavailable("the resources", new IllegalStateException("reloaded while being read"));
        }
        return out;
    }

    /** A job of a generation forgotten since it was made: nothing of it is done, nor kept. */
    static final class Stale extends RuntimeException {
        static final Stale NOW = new Stale();

        private Stale() {
            super("of a generation forgotten since", null, false, false);
        }
    }
}
