package io.github.ryukadev.taczspray.client.ui;

/**
 * What the screens cost, counted: a screen nobody touches works nothing out again, and no frame draws more than one gun
 * in the round or makes more than {@value #TEXTURES} textures of the game's. The counts only go up; whoever checks
 * them compares two moments. Render thread.
 */
public final class ScreenCounts {
    /**
     * New textures a frame, of all kinds together: a page has some forty pictures, and each is read and handed to the
     * graphics card on the render thread. The rest come over the next frames.
     */
    public static final int TEXTURES = 2;

    private static long explained;
    private static long laidOut;
    private static long guns;
    private static long textures;
    private static int left = TEXTURES;

    private ScreenCounts() {
    }

    /** A frame of a screen begins: it may make {@value #TEXTURES} textures. */
    public static void frame() {
        left = TEXTURES;
    }

    /** Asks for one of the frame's textures; to be asked only by who then makes it. False: it waits for a later frame. */
    public static boolean take() {
        if (left <= 0) {
            return false;
        }
        left--;
        textures++;
        return true;
    }

    /** A gun was drawn in the round. */
    public static void gun() {
        guns++;
    }

    static void explain() {
        explained++;
    }

    static void layOut() {
        laidOut++;
    }

    /** How often what a gun shows was worked out from the player's choices. */
    public static long explained() {
        return explained;
    }

    /** How often a page was laid out. */
    public static long laidOut() {
        return laidOut;
    }

    public static long guns() {
        return guns;
    }

    public static long textures() {
        return textures;
    }
}
