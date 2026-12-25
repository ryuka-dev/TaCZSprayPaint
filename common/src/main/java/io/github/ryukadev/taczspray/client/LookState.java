package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;

/**
 * What can be said now of a gun's finish on this computer, for where a gun is only described (a tooltip, a screen):
 * asked each frame, it reads no file and asks for nothing to be made. Of the full-detail model alone.
 *
 * <p>It is of one finish on one gun. {@link #UNSUPPORTED} says nothing of the gun: a server owner's picture that does
 * not read gives it too. Whether a gun of another gun pack takes no finish at all is asked of the gun ({@code
 * PackGuns.unsupported}).
 */
public enum LookState {
    /** The gun is drawn as it is: it has no finish for this holder. */
    NONE,
    /**
     * Its painted texture is made. Where it is drawn it may still be plain: on others, and on display blocks, no more
     * than so many guns are painted.
     */
    READY,
    /** Its painted texture is being made: its region worked out, its finish read, or it composed, or it waits its turn. */
    PREPARING,
    /** It cannot be drawn with it, and that is known: the gun stays as it is until its files or the finish change. */
    UNSUPPORTED,
    /**
     * Its painted texture is not made, and nothing is under way for it: it is made once the gun is taken in hand or
     * drawn. (One carried is made ahead where there is room for it, which not every carried gun has.)
     */
    IDLE;

    /** What the finish's own files came to. */
    public enum Read {
        /** Not read, or being read. */
        NOT_YET,
        /** Read, and it paints this gun. */
        LANDS,
        /** Read, and it cannot be drawn. */
        NOTHING
    }

    /** What the painted texture came to. */
    public enum Texture {
        NOT_YET, MADE,
        /** Composed, and it came to nothing. */
        NOTHING
    }

    /**
     * @param region  what the region it paints came to; null where that is not known, or nobody asks for it
     * @param texture its full-detail texture
     * @param wanted  whether its finish is asked for to be read, or its texture to be composed
     */
    public static LookState of(Read read, @Nullable RegionSource.Result region, Texture texture, boolean wanted) {
        if (read == Read.NOTHING || texture == Texture.NOTHING) {
            return UNSUPPORTED;
        }
        if (texture == Texture.MADE) {
            return READY;
        }
        if (read == Read.NOT_YET && region instanceof RegionSource.Failed) {
            return UNSUPPORTED;
        }
        return wanted || read == Read.NOT_YET && region instanceof RegionSource.Pending ? PREPARING : IDLE;
    }
}
