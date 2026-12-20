package io.github.ryukadev.taczspray.client;

/**
 * When a moving texture is painted again, and how much of it: whole, at most every {@value #FRAME_MS} ms while the
 * finish's effects move it or one of its time lines plays, and once more after they stop; else, when its tiles move,
 * only theirs, once each tick of the game's ({@value #FRAME_MS} ms). A tile that does not move is painted with the rest
 * whenever the whole is.
 */
public final class Repainting {
    public static final long FRAME_MS = 50;

    /** What to paint now. */
    public enum Kind {
        /** Nothing: the texture is as it is to be. */
        NONE,
        /** All of it, each tile at its frame now. */
        WHOLE,
        /** Only the tiles whose frame changed ({@link TilingMotion#due}). */
        TILES
    }

    private final boolean anim;
    private final boolean tilesMove;
    private long paintedAt;
    /** Whether it has been painted again yet: the first time is not held back. */
    private boolean painted;
    private long tick = Long.MIN_VALUE;
    /** Whether it was last painted whole while a time line played: then it is owed one more painting, at rest. */
    private boolean moved;

    /**
     * @param anim      the finish has effects that move all of its paint
     * @param tilesMove one of its tiles has more than one frame
     */
    public Repainting(boolean anim, boolean tilesMove) {
        this.anim = anim;
        this.tilesMove = tilesMove;
    }

    /**
     * It was just painted whole, at {@code now}, as it was made: painted again no sooner than a frame of its clock
     * later.
     */
    public void paintedAt(long now) {
        painted = true;
        paintedAt = now;
        tick = Math.floorDiv(now, FRAME_MS);
    }

    /**
     * What to paint at a time on the wall clock.
     *
     * @param now     milliseconds
     * @param playing one of the finish's time lines plays: the paint glows, a band sweeps it, or it is lit otherwise
     *                than at rest
     */
    public Kind at(long now, boolean playing) {
        if (TilingMotion.whole(anim, playing, moved)) {
            if (painted && now - paintedAt < FRAME_MS) {
                return Kind.NONE;
            }
            painted = true;
            paintedAt = now;
            tick = Math.floorDiv(now, FRAME_MS);
            moved = playing;
            return Kind.WHOLE;
        }
        if (!tilesMove) {
            return Kind.NONE;
        }
        long t = Math.floorDiv(now, FRAME_MS);
        if (t == tick) {
            return Kind.NONE;
        }
        tick = t;
        return Kind.TILES;
    }
}
