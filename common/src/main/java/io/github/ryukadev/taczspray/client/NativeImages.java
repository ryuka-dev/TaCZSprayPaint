package io.github.ryukadev.taczspray.client;

import java.util.concurrent.atomic.AtomicLong;

/**
 * How many of the game's images this mod has composed into and not yet closed: one more for each one made to hold a
 * composed texture's pixels (the gun's, its glass alone), one fewer when the texture holding it is closed. Images held
 * off the Java heap are not seen by the garbage collector, so one lost is lost for the game; a development check reads
 * this to see that every way a texture is let go of closes its images (after the textures are all forgotten it is back
 * where it was). Counting only: nothing decides anything by it. Any thread.
 */
public final class NativeImages {
    private static final AtomicLong LIVE = new AtomicLong();

    private NativeImages() {
    }

    /** One more image made. */
    public static void opened() {
        LIVE.incrementAndGet();
    }

    /** One image closed. */
    public static void closed() {
        LIVE.decrementAndGet();
    }

    /** How many are open now. */
    public static long live() {
        return LIVE.get();
    }
}
