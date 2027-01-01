package io.github.ryukadev.taczspray.client.region;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * When regions may be worked out before anything asks for them: while the player is looking at a screen that needs
 * nothing of the computer, never while playing or while something loads. The game says what it is doing ({@link Facts},
 * at the end of each tick); it opens once that has been the same for {@link #STEADY_NANOS}, and shuts at once, on the
 * tick or as soon as any screen opens or closes ({@link #shut}). It is shut as well when no tick has come for {@link
 * #SILENT_NANOS}: the game's thread is at something that no screen tells of, such as a world read in from a button of
 * another mod's.
 *
 * <p>Written on the render thread; asked on any.
 */
public final class AheadGate {
    /** How long the game must have been at rest before it opens: a screen only passed through starts nothing. */
    static final long STEADY_NANOS = 1_000_000_000L;
    /** How long without a tick it stays open: ten ticks. */
    static final long SILENT_NANOS = 500_000_000L;
    /**
     * With this many processors or fewer the thread that works ahead has none of its own: in a world its share is taken
     * from the game's own threads, and is felt. Measured with two of them: up to nine frames over 50 ms in a stretch
     * that has none without it.
     */
    private static final int FEW = 2;

    public static boolean few(int processors) {
        return processors <= FEW;
    }

    /** What the player lets be worked out ahead: {@code prewarm} in {@code client.toml}. */
    public enum Prewarm {
        /** On the title screen the mod's own guns; in a world, on screens, those and what else may be painted there. */
        DEFAULT_GUNS,
        /** On the title screen every gun pack's guns too. */
        ALL_GUNS,
        /** Nothing on the title screen. */
        IN_GAME,
        OFF;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** As {@link #key} writes it; {@code otherwise} for anything else. */
        public static Prewarm of(String key, Prewarm otherwise) {
            for (Prewarm p : values()) {
                if (p.key().equals(key)) {
                    return p;
                }
            }
            return otherwise;
        }
    }

    /** What is on the screen, as far as it matters here. */
    public enum Screen {
        NONE,
        /** The title screen, or the one the game opens before it on its first start. */
        TITLE,
        /** The game is loading, joining or leaving, whatever the screen says of it. */
        LOADING,
        /** One during which the player is busy, or guns are drawn moving: nothing is to compete with it. */
        BUSY,
        OTHER
    }

    /**
     * What the game is doing.
     *
     * @param world      there is a world (which there is not yet while one loads)
     * @param player     and the player in it
     * @param server     this game runs a server of its own
     * @param connection there is a connection to a server
     * @param overlay    the loading picture of a resource reload is over the screen
     * @param catalog    the server has said what it has: it has this mod
     * @param loop       development: worked out in a world with no screen open too, to measure what that costs
     * @param few        the computer has {@link #few} processors: the title screen is the only time for it
     */
    public record Facts(Prewarm prewarm, Screen screen, boolean world, boolean player, boolean server,
                        boolean connection, boolean overlay, boolean catalog, boolean loop, boolean few) {
    }

    public enum State {
        SHUT,
        /** On the title screen, no world anywhere. */
        TITLE,
        /** In a world, on a screen. */
        SCREEN,
        /** Development: {@link Facts#loop}. */
        LOOP
    }

    private final LongSupplier nanos;
    private final long silent;
    private volatile State state = State.SHUT;
    /** When it last shut. */
    private volatile long shutAt;
    /** When the last tick came. */
    private volatile long tickedAt;
    /** A world is being entered: read in or joined, its player not there yet. */
    private volatile boolean entering;
    /** The player wants nothing worked out ahead. */
    private volatile boolean off;
    /** The computer has few processors, and the title screen has been left. */
    private volatile boolean titleOver;
    /** What it would be, and since when: the render thread's. */
    private State next = State.SHUT;
    private long since;

    /** @param nanos {@link System#nanoTime} */
    public AheadGate(LongSupplier nanos) {
        this(nanos, SILENT_NANOS);
    }

    /** @param silent as {@link #SILENT_NANOS} */
    AheadGate(LongSupplier nanos, long silent) {
        this.nanos = nanos;
        this.silent = silent;
    }

    public State state() {
        return nanos.getAsLong() - tickedAt > silent ? State.SHUT : state;
    }

    public boolean open() {
        return state() != State.SHUT;
    }

    /** Does that with the state it is open in, looked at once: it may shut of itself between two looks. */
    public void ifOpen(Consumer<State> then) {
        State now = state();
        if (now != State.SHUT) {
            then.accept(now);
        }
    }

    /**
     * Whether a world is being entered, which takes much memory: what a region stopped half way holds is given up then,
     * unless it is little. As the game last said: a tick that does not come says nothing of it.
     */
    public boolean entering() {
        return entering;
    }

    /**
     * Whether the player has turned working ahead off: it will not open again, and what stands still half way is let
     * go.
     */
    public boolean off() {
        return off;
    }

    /**
     * Whether it opens on the title screen only, for the computer's sake, and that is over: it does not open in this
     * world, so what stands still half way is let go, and begun again on the title screen.
     */
    public boolean titleOver() {
        return titleOver;
    }

    /** {@link System#nanoTime} when it last shut. */
    public long shutAt() {
        long ticked = tickedAt;   // before the state: a tick writes it after
        return state != State.SHUT && nanos.getAsLong() - ticked > silent ? ticked + silent : shutAt;
    }

    /** What it may be with the game doing this, once that has lasted. */
    static State of(Facts f) {
        if (f.overlay() || f.screen() == Screen.LOADING) {
            return State.SHUT;
        }
        if (f.world() && f.player()) {
            if (f.loop()) {
                return State.LOOP;
            }
            return f.catalog() && f.screen() == Screen.OTHER && f.prewarm() != Prewarm.OFF && !f.few() ? State.SCREEN
                    : State.SHUT;
        }
        boolean nowhere = !f.world() && !f.player() && !f.server() && !f.connection();
        return nowhere && f.screen() == Screen.TITLE
                && (f.prewarm() == Prewarm.DEFAULT_GUNS || f.prewarm() == Prewarm.ALL_GUNS) ? State.TITLE : State.SHUT;
    }

    private static boolean entering(Facts f) {
        return !f.player() && (f.world() || f.server() || f.connection() || f.screen() == Screen.LOADING);
    }

    private static boolean titleOver(Facts f) {
        return f.few() && !f.loop() && (f.player() || entering(f));
    }

    /**
     * At the end of a tick: what the game is doing now. Facts that cannot be had (a class or field another mod changed)
     * count as shut.
     */
    public void tick(Supplier<Facts> facts) {
        State now;
        try {
            Facts f = facts.get();
            now = of(f);
            entering = entering(f);
            titleOver = titleOver(f);
            off = f.prewarm() == Prewarm.OFF && !f.loop();
        } catch (RuntimeException | LinkageError e) {
            now = State.SHUT;
        }
        long at = nanos.getAsLong();
        if (at - tickedAt > silent) {
            shut();   // as it has been for a while; the second of rest begins now
        }
        tickedAt = at;
        if (now != next) {
            next = now;
            since = at;
            close();
        } else if (now != State.SHUT && state == State.SHUT && at - since >= STEADY_NANOS) {
            state = now;
        }
    }

    /**
     * A screen closes, or something else is about to happen: shut at once, before whatever comes of it, and open again
     * only as {@link #tick} finds the game at rest.
     */
    public void shut() {
        close();
        next = State.SHUT;
    }

    /**
     * A screen opens: as {@link #shut()}.
     *
     * @param facts with the screen that comes as the one there is
     */
    public void shut(Supplier<Facts> facts) {
        shut();
        try {
            // no tick may come before the world has loaded: the game draws its loading screen without
            Facts f = facts.get();
            entering = entering(f);
            titleOver = titleOver(f);
        } catch (RuntimeException | LinkageError e) {
            // as it was
        }
    }

    private void close() {
        if (state != State.SHUT) {
            long at = nanos.getAsLong();
            shutAt = at - tickedAt > silent ? tickedAt + silent : at;
            state = State.SHUT;
        }
    }
}
