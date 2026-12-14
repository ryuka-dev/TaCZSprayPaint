package io.github.ryukadev.taczspray;

import java.security.SecureRandom;
import java.util.SplittableRandom;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;

/**
 * Where every draw that gives something gets its random numbers: each payment (a can, a case, a draw paid with credits,
 * a reroll) gets a stream of its own, from a seed the system's secure generator gives. Nothing a player sees or does
 * tells them the next payment's numbers: the player entity's random numbers, which vanilla shows its clients in many
 * ways, are never used for a draw, and what a draw shows (the reel's stop, a ten-pull's id, the wear) comes from its own
 * stream, so it tells nothing beyond that draw. A stream is used for one payment only, after which the result is
 * committed, then shown.
 *
 * <p>Tests and the development kit may fix the seeds ({@link #fixed}); nothing a server owner sets does.
 */
public final class DrawRandom {
    private static volatile LongSupplier seeds = secure();

    private DrawRandom() {
    }

    /** A stream for one payment. */
    public static Stream next() {
        return new Stream(new SplittableRandom(seeds.getAsLong()));
    }

    /** The seeds the system's secure generator gives (the default, and the only one a server uses). */
    public static LongSupplier secure() {
        SecureRandom random = new SecureRandom();
        return random::nextLong;
    }

    /** Seeds from {@code seed} on, the same every run: for tests and the development kit only. */
    public static LongSupplier fixed(long seed) {
        SplittableRandom from = new SplittableRandom(seed);
        return from::nextLong;
    }

    /** Where seeds come from from now on (tests and the development kit). */
    public static void use(LongSupplier source) {
        seeds = source;
    }

    /** One payment's numbers. Not for sharing between threads, nor between payments. */
    public static final class Stream implements DoubleSupplier {
        private final SplittableRandom random;

        private Stream(SplittableRandom random) {
            this.random = random;
        }

        @Override
        public double getAsDouble() {
            return random.nextDouble();
        }

        public double nextDouble() {
            return random.nextDouble();
        }

        public long nextLong() {
            return random.nextLong();
        }

        public int nextInt(int bound) {
            return random.nextInt(bound);
        }

        public float nextFloat() {
            return (float) (random.nextInt(1 << 24) * 0x1.0p-24);
        }
    }
}
