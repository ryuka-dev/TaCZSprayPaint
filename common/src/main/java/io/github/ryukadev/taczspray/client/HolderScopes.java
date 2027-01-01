package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.util.Arrays;

/**
 * The living things being drawn now, innermost last: a gun drawn while one is being drawn is on that one. The game
 * draws one inside another at times (a thing riding or carried by another, a mod's), so this is a stack, entered as a
 * thing begins to be drawn and left as it ends.
 *
 * <p>A drawing that throws, and is caught by someone else, never reaches its end. So leaving goes by identity, not by
 * the top: a thing leaving takes with it whatever was left above it. More than {@value #DEEPEST} deep, what is there
 * was left behind, and is dropped before the next is entered. A drawing around it may cut it back to the depth it
 * began at ({@link #truncate}). Between frames nothing is being drawn, and the caller empties it then ({@link #settle}). Things are compared by identity, never {@code equals}. One thread only.
 *
 * @param <E> a living thing being drawn
 */
public final class HolderScopes<E> {
    /** Deeper than things are ever drawn inside one another: more, and drawings were left without being ended. */
    public static final int DEEPEST = 8;

    private final Object[] scopes = new Object[DEEPEST];
    private int depth;
    private long dropped;

    /**
     * A thing begins to be drawn.
     *
     * @return whether what was there had to be dropped first ({@link #DEEPEST}); the caller may say so, once
     */
    public boolean enter(E thing) {
        boolean full = depth >= DEEPEST;
        if (full) {
            clear();
            dropped++;
        }
        scopes[depth++] = thing;
        return full;
    }

    /**
     * A thing is done being drawn: it is left, with anything left above it. A thing not there (dropped since, or
     * never entered) leaves nothing.
     */
    public void exit(E thing) {
        for (int i = depth - 1; i >= 0; i--) {
            if (scopes[i] == thing) {
                Arrays.fill(scopes, i, depth, null);
                depth = i;
                return;
            }
        }
    }

    /**
     * Back to {@code depth} things being drawn: what was entered since is left. For the end of a drawing that began
     * at that depth, which ends whatever it began even when a thing inside it never reached its own end (someone else
     * cut its drawing short). A depth not below the present one leaves nothing.
     */
    public void truncate(int depth) {
        int to = Math.max(0, depth);
        if (to < this.depth) {
            Arrays.fill(scopes, to, this.depth, null);
            this.depth = to;
        }
    }

    /** The innermost thing being drawn; null when none is. */
    @Nullable
    @SuppressWarnings("unchecked")
    public E top() {
        return depth == 0 ? null : (E) scopes[depth - 1];
    }

    public int depth() {
        return depth;
    }

    /**
     * Between frames: nothing is being drawn, and whatever is left was left by a drawing that never ended.
     *
     * @return whether anything was left
     */
    public boolean settle() {
        boolean left = depth > 0;
        clear();
        return left;
    }

    /** How many times a full stack was dropped. For a diagnostic. */
    public long dropped() {
        return dropped;
    }

    private void clear() {
        Arrays.fill(scopes, 0, depth, null);
        depth = 0;
    }
}
