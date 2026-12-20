package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Composing's side: reads the finishes ({@link Composer#head}, {@link Composer#describe}), composes their textures,
 * says how large one will be and gives the textures of the game's a finish's shapes take, from what it is handed
 * alone, and owns the {@link ComposeCaches} it keeps between them; nothing else touches those. It touches nothing the
 * rest of the mod or the game owns but the resources, read as {@link ComposeFiles} reads them, and hands back what it
 * has to say.
 *
 * <p>Each answer is of the resources as one epoch holds them ({@link ResourceEpoch}): when they were swapped while it
 * was worked out, it is not given ({@link ComposeFiles.Swapping}: asked again, not counted as a try) and what was
 * kept of the old ones is dropped before the next. A finish read is of the epoch it was read in ({@link
 * Described#epoch}), and a job is composed only in that epoch ({@link Composer.Job#epoch}): otherwise the finish is
 * to be read again. A job of a generation forgotten since is refused ({@link Stale}), not done.
 *
 * <p>One thread at a time, and the same one throughout.
 */
final class ComposeWorker {
    private final ComposeCaches caches = new ComposeCaches();
    /** The one thread that works here, from its first call. */
    @Nullable
    private Thread owner;
    /** The resource epoch the last call read in. */
    private long epoch = -1;

    /**
     * A finish read, whether it lands on the gun as its region is now, and the resource epoch it was read in.
     */
    record Described(Composer.Description description, boolean lands, long epoch) {
    }

    /** What a finish's files say of the region it paints; empty when it cannot be read (said why). */
    Optional<Composer.Head> head(Composer.Source source, Composer.Warnings said) {
        long e = begin(source.generation());
        return sound(e, Composer.head(source, caches, said));
    }

    /**
     * The rest of a finish, and whether it lands on the gun as the region's {@code models} are; empty when it cannot
     * be read (said why). The head given must be as its files say in this epoch: when they say otherwise now (read
     * in another), it is not given.
     */
    Optional<Described> describe(Composer.Head head, RegionSource.Models models, Composer.Warnings said) {
        long e = begin(head.source().generation());
        // read in this epoch as it was given, or the head given is of other packs than these
        Optional<Composer.Head> now = Composer.head(head.source(), caches, said);
        if (now.isEmpty() || !now.get().region().equals(head.region())) {
            throw new ComposeFiles.Swapping(head.source().finish());
        }
        Optional<Described> out = Composer.describe(now.get(), caches, said)
                .map(d -> new Described(d, Composer.lands(d, models, caches, said), e));
        return sound(e, out);
    }

    /**
     * The texture of a job ({@link Composer#compose}); null when it cannot be composed (said why). Not composed in
     * another epoch than its finish was read in ({@link ComposeFiles.Swapping}): the finish is to be read again.
     */
    @Nullable
    Composer.Composed compose(Composer.Job job, Composer.Warnings said, Composer.Laps laps) {
        long e = begin(job.generation());
        if (job.epoch() != e) {
            throw new ComposeFiles.Swapping(job.key().finish());
        }
        return sound(e, Composer.compose(job, caches, said, laps));
    }

    /** About what the texture of a key of this finish will take ({@link Composer#estimate}). */
    long estimate(Composer.Key key, Composer.Description d, RegionSource.Models models, long generation,
                  boolean shaders) {
        long e = begin(generation);
        return sound(e, Composer.estimate(key, d, models, caches, shaders));
    }

    /**
     * The frames of a texture of the game's a finish's shape takes, laid on these colours (null for its own); null
     * when it does not read ({@link TilingTextures#of}).
     *
     * @throws ResourceUnavailable          when it could not be read just now
     * @throws ComposeFiles.Swapping when the resources were being swapped
     */
    @Nullable
    TilingFrames tiling(String texture, @Nullable int[] colours, long generation) {
        long e = begin(generation);
        return sound(e, caches.tilingTextures.of(texture, colours));
    }

    /** The resource epoch the last call read in, for whoever takes what it worked out to check it still holds. */
    long epoch() {
        return epoch;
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
        Thread current = Thread.currentThread();
        if (owner == null) {
            owner = current;
        } else if (owner != current) {
            // its caches and work arrays are one thread's: another here would race them. A fault of this mod's,
            // not of any finish: an error, so that composing stops and says so
            throw new AssertionError("composing's worker is " + owner.getName() + "'s, not "
                    + current.getName() + "'s");
        }
        if (!caches.at(generation)) {
            throw Stale.NOW;
        }
        long e = ComposeFiles.epoch().now();
        caches.readIn(e);
        epoch = e;
        return e;
    }

    /** What was worked out in epoch {@code e}, when the resources were not swapped meanwhile. */
    private static <T> T sound(long e, T out) {
        if (!ComposeFiles.epoch().sound(e)) {
            throw new ComposeFiles.Swapping("what was read");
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
