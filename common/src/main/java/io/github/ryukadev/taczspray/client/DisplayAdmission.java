package io.github.ryukadev.taczspray.client;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * Which painted guns on display blocks (TaCZ's pegboards and display cases) are drawn the regular way, with their
 * paint, rather than from TaCZ's cached meshes without it. Drawing a gun the regular way costs ten to fifty times what
 * a cached mesh does, so it goes to the {@code limit} nearest the camera; the rest are drawn as TaCZ draws them.
 *
 * <p>Each frame the painted guns asked about are put in order of their distance then, ties broken by a key the caller
 * gives (the block's position and the slot), and the next frame goes by that order: the {@code limit} first are drawn
 * the regular way, and one that was drawn so stays until it falls beyond the {@code reach}-th ({@code limit} and a
 * quarter), so that guns near the bound do not change from frame to frame as the player moves. A gun not asked about
 * last frame (it has just come into view) comes in if it is as near as the {@code limit}-th was, into the places the
 * ordered ones leave: no more than {@code limit} so in one frame, and never more than {@code reach} drawn the regular
 * way in all. Which guns come in does not depend on the order they are asked in, after the first frame they are seen.
 *
 * <p>A gun is drawn the regular way only when its texture is ready ({@code ready}), and asking is what has it
 * composed, so the guns that come in are the ones composed first. Each slot is decided once a frame: a shader pack's
 * shadow pass and the main pass draw the same. Slots are held weakly. Render thread only.
 *
 * @param <S> a display slot, by identity
 */
public final class DisplayAdmission<S> {
    private static final class State {
        long frame = Long.MIN_VALUE;
        boolean admitted;
        boolean drawn;
        /** Where it was when last asked about: its distance and the caller's key, then its place in that frame. */
        double distance;
        long order;
        int rank;
    }

    private static final Comparator<State> NEAREST = Comparator.<State>comparingDouble(s -> s.distance)
            .thenComparingLong(s -> s.order);

    private final Map<S, State> states = new WeakHashMap<>();
    private State[] asked = new State[64];
    private int count;
    private long frame;
    private int limit;
    private int reach;
    private double inside = Double.POSITIVE_INFINITY;
    /** How many guns not asked about last frame may still come in this one. */
    private int newcomers;
    private int drawnNow;
    private int drawnLast;

    /** How many more than {@code limit} may stay, and may be drawn the regular way in one frame. */
    public static int reach(int limit) {
        return limit + (limit + 3) / 4;
    }

    /**
     * A new frame, going by the order of the guns asked about in the last one.
     *
     * @param limit how many painted guns are drawn the regular way, at least 1
     */
    public void frame(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit " + limit);
        }
        // a new limit applies to the order of the frame just ended, as the old one would have
        this.limit = limit;
        this.reach = reach(limit);
        Arrays.sort(asked, 0, count, NEAREST);
        int kept = 0;
        for (int i = 0; i < count; i++) {
            State s = asked[i];
            s.rank = i + 1;
            if (stays(s)) {
                kept++;
            }
        }
        inside = count < limit ? Double.POSITIVE_INFINITY : asked[limit - 1].distance;
        newcomers = Math.min(limit, reach - kept);
        Arrays.fill(asked, 0, count, null);
        count = 0;
        drawnLast = drawnNow;
        drawnNow = 0;
        frame++;
    }

    /** Whether a gun asked about last frame, its rank set and {@code admitted} still last frame's, is in this one. */
    private boolean stays(State s) {
        return s.rank <= limit || s.admitted && s.rank <= reach;
    }

    /**
     * Whether this painted gun is drawn the regular way this frame; the same answer for the rest of the frame.
     *
     * @param distanceSq its squared distance from the camera
     * @param order      for guns as far as each other, which comes first: the same for the slot from frame to frame,
     *                   and different from other slots'
     * @param ready      whether its texture is ready; asked only of a gun that came in
     */
    public boolean draws(S slot, double distanceSq, long order, BooleanSupplier ready) {
        if (limit < 1) {
            return false;
        }
        State state = states.computeIfAbsent(slot, s -> new State());
        if (state.frame == frame) {
            return state.drawn;
        }
        if (state.frame == frame - 1) {
            state.admitted = stays(state);
        } else {
            state.admitted = distanceSq <= inside && newcomers > 0;
            if (state.admitted) {
                newcomers--;
            }
        }
        state.frame = frame;
        state.distance = distanceSq;
        state.order = order;
        note(state);
        state.drawn = state.admitted && ready.getAsBoolean();
        if (state.drawn) {
            drawnNow++;
        }
        return state.drawn;
    }

    private void note(State state) {
        if (count == asked.length) {
            asked = Arrays.copyOf(asked, count * 2);
        }
        asked[count++] = state;
    }

    /** How many guns the last frame drew the regular way. For a diagnostic. */
    public int drawnLast() {
        return drawnLast;
    }

    /** How many slots are known: those whose block is still loaded somewhere. For a diagnostic. */
    public int known() {
        return states.size();
    }
}
