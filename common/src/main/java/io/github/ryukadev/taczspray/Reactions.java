package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * All that a finish does of its own: a {@link Timeline} for each {@link Moment} it answers, and how far its paint is
 * lit when nothing plays.
 *
 * <p>A finish may come with a second picture of some of its pixels, how they look lit ({@code lit.png}). {@code lit}
 * says how much of that picture shows, from 0 for the paint as painted to 1 for the lit picture; a time line moves it
 * with {@link Timeline.Channel#LIT}. A lamp that is always on and blinks while its gun is inspected is
 * {@code "lit": 1} and an {@code on_inspect} that takes it to 0 and back.
 *
 * <p>The client plays them; here they are only read and checked, the same way by the server that sends them and the
 * client that gets them.
 */
public final class Reactions {
    private static final Moment[] MOMENTS = Moment.values();
    /** A finish that does nothing of its own. */
    public static final Reactions NONE = new Reactions(0, Map.of());

    /** Which time lines are playing, and since when. */
    public static final class Playing {
        /** Nothing plays. */
        public static final Playing NOTHING = new Playing();

        /** By {@link Moment#ordinal()}: seconds since it began, NaN when its time line is not playing. */
        private final double[] seconds = new double[MOMENTS.length];
        /** By {@link Moment#ordinal()}: when it began, on any clock that runs on. */
        private final long[] began = new long[MOMENTS.length];

        public Playing() {
            Arrays.fill(seconds, Double.NaN);
        }

        public Playing with(Moment moment, double secondsSince, long beganAt) {
            seconds[moment.ordinal()] = secondsSince;
            began[moment.ordinal()] = beganAt;
            return this;
        }

        public double seconds(Moment moment) {
            return seconds[moment.ordinal()];
        }

        public boolean any() {
            for (double s : seconds) {
                if (!Double.isNaN(s)) {
                    return true;
                }
            }
            return false;
        }
    }

    private final double lit;
    private final Timeline[] by = new Timeline[MOMENTS.length];

    /**
     * @param lit       how far the paint is lit when nothing plays, 0 to 1
     * @param timelines the time line of each moment the finish answers
     * @throws IllegalArgumentException when a time line was read for another {@code lit} than this
     */
    public Reactions(double lit, Map<Moment, Timeline> timelines) {
        if (!(lit >= 0 && lit <= 1)) {
            throw new IllegalArgumentException("\"lit\" is 0 (the paint as painted) to 1 (as lit.png has it)");
        }
        this.lit = lit;
        for (Moment m : MOMENTS) {
            Timeline t = timelines.getOrDefault(m, Timeline.NONE);
            if (!t.isEmpty() && t.lit() != lit) {
                throw new IllegalArgumentException("\"" + m.key + "\" was read for another \"lit\"");
            }
            by[m.ordinal()] = t;
        }
    }

    /** A finish that only answers an inspection, and whose paint is never lit. */
    public static Reactions inspecting(Timeline onInspect) {
        return onInspect.isEmpty() ? NONE : new Reactions(0, Map.of(Moment.INSPECT, onInspect));
    }

    /** {@code "lit"} and {@code "on_inspect"} of a {@code finish.json}. */
    public static Reactions parse(JsonObject json) {
        double lit = json.has("lit") ? json.get("lit").getAsDouble() : 0;
        if (!(lit >= 0 && lit <= 1)) {
            throw new IllegalArgumentException("\"lit\" is 0 (the paint as painted) to 1 (as lit.png has it)");
        }
        Map<Moment, Timeline> timelines = new EnumMap<>(Moment.class);
        for (Moment m : MOMENTS) {
            if (json.has(m.key)) {
                timelines.put(m, Timeline.parse(json.get(m.key), m.key, lit));
            }
        }
        return lit == 0 && timelines.isEmpty() ? NONE : new Reactions(lit, timelines);
    }

    /** How far the paint is lit when nothing plays. */
    public double lit() {
        return lit;
    }

    /** What the finish does at a moment; {@link Timeline#NONE} for nothing. */
    public Timeline on(Moment moment) {
        return by[moment.ordinal()];
    }

    /** Whether it has no time line at all. */
    public boolean isEmpty() {
        for (Timeline t : by) {
            if (!t.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** Whether any of its time lines moves the items inside the gun. */
    public boolean movesItem() {
        for (Timeline t : by) {
            if (t.movesItem()) {
                return true;
            }
        }
        return false;
    }

    /** Whether any of its time lines changes the paint, which is then painted again as it plays. */
    public boolean lights() {
        for (Timeline t : by) {
            if (t.lights()) {
                return true;
            }
        }
        return false;
    }

    /** Whether it shows anything of a lit picture, which the finish then has to have. */
    public boolean usesLit() {
        if (lit != 0) {
            return true;
        }
        for (Timeline t : by) {
            if (t.moves(Timeline.Channel.LIT)) {
                return true;
            }
        }
        return false;
    }

    /** Where a channel is when nothing moves it; NaN for one that is simply not there then. */
    public double rest(Timeline.Channel c) {
        return c == Timeline.Channel.LIT ? lit : c.rest;
    }

    /**
     * A channel at a moment. Of the playing time lines that are moving it just then, the one begun last has it;
     * with none it is at rest.
     */
    public double at(Timeline.Channel c, Playing playing) {
        double value = rest(c);
        long latest = Long.MIN_VALUE;
        for (Moment m : MOMENTS) {
            double seconds = playing.seconds[m.ordinal()];
            Timeline t = by[m.ordinal()];
            if (!Double.isNaN(seconds) && t.within(c, seconds) && playing.began[m.ordinal()] >= latest) {
                latest = playing.began[m.ordinal()];
                value = t.at(c, seconds);
            }
        }
        return value;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Reactions other && other.lit == lit && Arrays.equals(other.by, by);
    }

    @Override
    public int hashCode() {
        return 31 * Double.hashCode(lit) + Arrays.hashCode(by);
    }
}
