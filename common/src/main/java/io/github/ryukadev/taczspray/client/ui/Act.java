package io.github.ryukadev.taczspray.client.ui;

/**
 * What pressing a {@link Node} does; {@link ScreenState} carries it out.
 *
 * @param on what it is done to: a look, a gun, a pool's key, a tab's or a layer's name; empty when the kind says it
 * @param n  a number: which pull of ten, how many draws
 */
public record Act(Kind kind, String on, int n) {
    public enum Kind {
        /** Nothing: it is there to be read. */
        READ,
        TAB,
        /** Put the look being previewed on a layer. */
        APPLY,
        /** Take a layer's choice away. */
        CLEAR,
        /** Preview a look, the gun as it is, or a random pick. */
        PREVIEW,
        LEAVE_PREVIEW,
        STAR,
        REROLL,
        /** Show another gun, to choose its look; the preview ends. */
        GUN,
        /** Show a gun the previewed look is on; the preview stays. */
        OTHER_GUN,
        SEARCH,
        POOL,
        DRAW,
        /** Open the box that asks before pigment is spent on a look. */
        ASK_LOOK,
        /** Open the box that turns pigment into credits. */
        ASK_CREDITS,
        LESS,
        MORE,
        MOST,
        /** What the open box asks about. */
        YES,
        NO,
        /** Put what was drawn on the gun shown. */
        PUT_ON,
        /** Put what was drawn on every gun. */
        PUT_ON_ALL,
        /** Put back what every gun had before {@link #PUT_ON_ALL}. */
        TAKE_BACK,
        /** Show one of the ten drawn on the gun. */
        PULL,
        CLOSE
    }

    static final Act READ = new Act(Kind.READ, "", 0);

    static Act of(Kind kind) {
        return new Act(kind, "", 0);
    }

    static Act of(Kind kind, String on) {
        return new Act(kind, on, 0);
    }
}
