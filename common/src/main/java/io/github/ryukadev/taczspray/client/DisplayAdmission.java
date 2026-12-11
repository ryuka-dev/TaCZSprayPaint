package io.github.ryukadev.taczspray.client;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * Which painted guns on display blocks (TaCZ's pegboards and display cases) are drawn the regular way, with their
 * paint, rather than from TaCZ's cached meshes without it. Drawing a gun the regular way costs ten to fifty times what
 * a cached mesh does, so it goes to the {@code limit} nearest the camera; the rest are drawn as TaCZ draws them.
 *
 * <p>Each frame the distances of the painted guns asked about are noted, and the next frame takes its bounds from
 * them: a gun comes in within the {@code limit}-th nearest distance and goes out only beyond the {@code reach}-th
 * ({@code limit} and a quarter), so that guns near the bound do not change from frame to frame as the player moves.
 * The guns of one block are as far as each other, and come in and go out together. However many guns come into view
 * at once (the player turns round), no more than {@code limit} come in in one frame, nor more than {@code reach} are
 * drawn the regular way.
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
    }

    private final Map<S, State> states = new WeakHashMap<>();
    private double[] distances = new double[64];
    private double[] sorted = new double[64];
    private int count;
    private long frame;
    private int limit;
    private int reach;
    private double inside = Double.POSITIVE_INFINITY;
    private double outside = Double.POSITIVE_INFINITY;
    private int admittedNow;
    private int drawnNow;
    private int drawnLast;

    /** How many more than {@code limit} may stay, and may be drawn the regular way in one frame. */
    public static int reach(int limit) {
        return limit + (limit + 3) / 4;
    }

    /**
     * A new frame: the bounds are taken from the distances noted in the last one.
     *
     * @param limit how many painted guns are drawn the regular way, at least 1
     */
    public void frame(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit " + limit);
        }
        // a new limit applies to the distances of the frame just ended, as the old one would have
        this.limit = limit;
        this.reach = reach(limit);
        inside = bound(limit);
        outside = bound(reach);
        count = 0;
        admittedNow = 0;
        drawnLast = drawnNow;
        drawnNow = 0;
        frame++;
    }

    /** The {@code rank}-th nearest distance noted in the last frame; any distance when fewer were noted. */
    private double bound(int rank) {
        if (count <= rank) {
            return Double.POSITIVE_INFINITY;
        }
        if (sorted.length < count) {
            sorted = new double[distances.length];
        }
        System.arraycopy(distances, 0, sorted, 0, count);
        Arrays.sort(sorted, 0, count);
        return sorted[rank - 1];
    }

    /**
     * Whether this painted gun is drawn the regular way this frame; the same answer for the rest of the frame.
     *
     * @param distanceSq its squared distance from the camera
     * @param ready      whether its texture is ready; asked only of a gun that came in
     */
    public boolean draws(S slot, double distanceSq, BooleanSupplier ready) {
        if (limit < 1) {
            return false;
        }
        State state = states.computeIfAbsent(slot, s -> new State());
        if (state.frame == frame) {
            return state.drawn;
        }
        boolean wasIn = state.frame == frame - 1 && state.admitted;
        state.frame = frame;
        note(distanceSq);
        // one already in may stay to the reach; one new only comes in within the limit, however many came into view
        state.admitted = wasIn ? distanceSq <= outside && admittedNow < reach
                : distanceSq <= inside && admittedNow < limit;
        if (state.admitted) {
            admittedNow++;
        }
        state.drawn = state.admitted && ready.getAsBoolean();
        if (state.drawn) {
            drawnNow++;
        }
        return state.drawn;
    }

    private void note(double distanceSq) {
        if (count == distances.length) {
            distances = Arrays.copyOf(distances, count * 2);
        }
        distances[count++] = distanceSq;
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
