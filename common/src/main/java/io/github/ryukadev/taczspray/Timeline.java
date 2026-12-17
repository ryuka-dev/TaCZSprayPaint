package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a finish does at a {@link Moment}, as {@code finish.json} lists it under that moment's key
 * ({@code on_inspect}): key frames on a clock that starts when the thing happens.
 *
 * <pre>
 * "on_inspect": [
 *   {"t": 0.9, "roll": 0},
 *   {"t": 1.3, "roll": 360, "ease": "in"},
 *   {"t": 3.2, "roll": 2160, "ease": "out"}
 * ]
 * </pre>
 *
 * <p>A frame names the channels it sets; a channel goes by the frames that name it. Before its first frame and after
 * its last a channel is at rest, and between two frames it moves as the later one's {@code ease} says. A channel's
 * first and last frames have to be its rest, so that nothing ever jumps into its place or out of it: a finish that
 * says otherwise is refused. {@link Channel#SWEEP} has no rest: its light is only there between its frames.
 *
 * <p>The client plays it; here it is only read and checked, the same way by the server that sends it and the client
 * that gets it.
 */
public final class Timeline {
    /** Something a time line moves. */
    public enum Channel {
        /** The item inside the gun turned further about the upright axis, in degrees; at rest after whole turns. */
        SPIN(true, 0, -36000, 36000),
        /**
         * The item turned about the line it lies along, the one that runs the length of the gun through its middle,
         * so that an item laid along the barrel turns as a drill does, both its ends where they were; in degrees,
         * at rest after whole turns.
         */
        ROLL(true, 0, -36000, 36000),
        /** The item leaned further in its own plane, in degrees. */
        TILT(true, 0, -360, 360),
        /** The item lifted, in model units. */
        LIFT(true, 0, -Inside.Drift.MAX_BOB, Inside.Drift.MAX_BOB),
        /** The item's size, times its own. */
        SIZE(true, 1, 0.25, 4),
        /** The whole gun brighter, its bright places the most: 0 for none to 1. */
        GLOW(false, 0, 0, 1),
        /** Where a band of light lies along the gun: 0 at the muzzle, 1 at the other end. */
        SWEEP(false, Double.NaN, -0.2, 1.2),
        /**
         * How much of the finish's lit picture shows in place of its paint, 0 to 1. Its rest is the finish's own
         * {@code lit} ({@link Timeline#lit()}), not the one written here.
         */
        LIT(false, 0, 0, 1);

        /** Whether it moves the item inside the gun, which the finish then has to have. */
        public final boolean item;
        /** Where it is when nothing plays; NaN for one that is simply not there then. */
        public final double rest;
        public final double min;
        public final double max;

        Channel(boolean item, double rest, double min, double max) {
            this.item = item;
            this.rest = rest;
            this.min = min;
            this.max = max;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Whether it counts turns, and so is where it was after every whole one. */
        boolean turns() {
            return this == SPIN || this == ROLL;
        }

        boolean rests(double value) {
            if (turns()) {
                return Math.abs(Math.IEEEremainder(value, 360)) < 1e-6;
            }
            return Double.isNaN(rest) || Math.abs(value - rest) < 1e-9;
        }
    }

    /** How a channel gets from the frame before to this one. */
    public enum Ease {
        LINEAR, IN, OUT, IN_OUT;

        double at(double u) {
            return switch (this) {
                case LINEAR -> u;
                case IN -> u * u;
                case OUT -> 1 - (1 - u) * (1 - u);
                case IN_OUT -> u * u * (3 - 2 * u);
            };
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Ease of(String key, String of) {
            for (Ease e : values()) {
                if (e.key().equals(key)) {
                    return e;
                }
            }
            throw new IllegalArgumentException("\"" + of + "\": \"ease\" is linear, in, out or in_out");
        }
    }

    /**
     * One key frame.
     *
     * @param t      seconds from when the moment came
     * @param ease   how each channel it names gets here from that channel's frame before
     * @param values by {@link Channel#ordinal()}, NaN for a channel this frame does not name
     */
    public record Frame(double t, Ease ease, double[] values) {
        public Frame {
            if (values.length != CHANNELS.length) {
                throw new IllegalArgumentException("a frame has a value or none for each channel");
            }
            values = values.clone();
        }

        public boolean names(Channel c) {
            return !Double.isNaN(values[c.ordinal()]);
        }

        @Override
        public double[] values() {
            return values.clone();
        }
    }

    public static final int MAX_FRAMES = 32;
    public static final double LONGEST = 30;
    private static final Channel[] CHANNELS = Channel.values();
    private static final String TIME = "t";
    private static final String EASE = "ease";
    /**
     * The fields a key frame has in {@code finish.json}: its time, its ease and each channel's key.
     * {@link FinishReport} knows them by this; a field the parser comes to read is added here.
     */
    static final Set<String> FRAME_FIELDS = frameFields();
    /** A finish that does nothing of its own at a moment. */
    public static final Timeline NONE = new Timeline(List.of());

    /** The key of {@code finish.json} it is under, for whoever is told what is wrong with it. */
    private final String key;
    /** Where {@link Channel#LIT} rests: how far the finish's paint is lit when nothing plays. */
    private final double lit;
    private final List<Frame> frames;
    /** For each channel, the indices of the frames that name it. */
    private final int[][] keys;

    /**
     * @throws IllegalArgumentException when the frames are not a time line: out of order, out of range, or with a
     *                                  channel that does not begin and end at rest
     */
    public Timeline(List<Frame> frames) {
        this(frames, Moment.INSPECT.key, 0);
    }

    /**
     * @param key the key of {@code finish.json} the frames are under
     * @param lit how far the finish's paint is lit when nothing plays, which is where {@link Channel#LIT} begins
     *            and ends
     * @throws IllegalArgumentException when the frames are not a time line: out of order, out of range, or with a
     *                                  channel that does not begin and end at rest
     */
    public Timeline(List<Frame> frames, String key, double lit) {
        this.key = key;
        this.lit = lit;
        if (frames.size() > MAX_FRAMES) {
            throw new IllegalArgumentException("\"" + key + "\": at most " + MAX_FRAMES + " frames");
        }
        this.frames = List.copyOf(frames);
        double before = -1;
        for (Frame f : this.frames) {
            if (!(f.t() >= 0 && f.t() <= LONGEST) || f.t() <= before) {
                throw new IllegalArgumentException("\"" + key + "\": each frame's \"t\" is seconds from 0 to "
                        + (int) LONGEST + ", later than the frame before");
            }
            before = f.t();
            boolean any = false;
            for (Channel c : CHANNELS) {
                if (!f.names(c)) {
                    continue;
                }
                any = true;
                double v = f.values[c.ordinal()];
                if (!(v >= c.min && v <= c.max)) {
                    throw new IllegalArgumentException("\"" + key + "\": \"" + c.key() + "\" is " + plain(c.min)
                            + " to " + plain(c.max));
                }
            }
            if (!any) {
                throw new IllegalArgumentException("\"" + key + "\": a frame sets at least one of " + channelKeys());
            }
        }
        keys = new int[CHANNELS.length][];
        for (Channel c : CHANNELS) {
            List<Integer> named = new ArrayList<>();
            for (int i = 0; i < this.frames.size(); i++) {
                if (this.frames.get(i).names(c)) {
                    named.add(i);
                }
            }
            keys[c.ordinal()] = named.stream().mapToInt(Integer::intValue).toArray();
            if (named.isEmpty()) {
                continue;
            }
            if (named.size() < 2) {
                throw new IllegalArgumentException("\"" + key + "\": \"" + c.key() + "\" needs at least two frames, "
                        + "one to begin at and one to end at");
            }
            for (int at : new int[]{named.get(0), named.get(named.size() - 1)}) {
                double v = this.frames.get(at).values[c.ordinal()];
                if (c == Channel.LIT ? Math.abs(v - lit) > 1e-9 : !c.rests(v)) {
                    throw new IllegalArgumentException("\"" + key + "\": \"" + c.key() + "\" begins and ends at "
                            + (c.turns() ? "a whole number of turns (0, 360, 720...)"
                            : c == Channel.LIT ? "the finish's own \"lit\", " + plain(lit) : plain(c.rest))
                            + ", so that nothing jumps");
                }
            }
        }
    }

    /** {@code [{"t": seconds, "<channel>": value..., "ease": "linear|in|out|in_out"}, ...]} */
    public static Timeline parse(JsonElement json) {
        return parse(json, Moment.INSPECT.key, 0);
    }

    /**
     * @param key the key of {@code finish.json} it is under
     * @param lit the finish's own {@code lit}
     */
    public static Timeline parse(JsonElement json, String key, double lit) {
        if (!json.isJsonArray()) {
            throw new IllegalArgumentException("\"" + key + "\" is a list of frames: [{\"t\": 0.5, \"spin\": 0}, ...]");
        }
        JsonArray list = json.getAsJsonArray();
        if (list.size() > MAX_FRAMES) {
            throw new IllegalArgumentException("\"" + key + "\": at most " + MAX_FRAMES + " frames");
        }
        List<Frame> frames = new ArrayList<>();
        for (JsonElement e : list) {
            if (!e.isJsonObject() || !e.getAsJsonObject().has(TIME)) {
                throw new IllegalArgumentException("\"" + key + "\": a frame is {\"t\": seconds, ...}");
            }
            JsonObject o = e.getAsJsonObject();
            double[] values = new double[CHANNELS.length];
            java.util.Arrays.fill(values, Double.NaN);
            Ease ease = Ease.LINEAR;
            for (Map.Entry<String, JsonElement> entry : o.entrySet()) {
                String name = entry.getKey();
                if (name.equals(TIME)) {
                    continue;
                }
                if (name.equals(EASE)) {
                    ease = Ease.of(entry.getValue().getAsString(), key);
                    continue;
                }
                Channel c = channel(name, key);
                double v = entry.getValue().getAsDouble();
                if (Double.isNaN(v)) {
                    throw new IllegalArgumentException("\"" + key + "\": \"" + name + "\" is a number");
                }
                values[c.ordinal()] = v;
            }
            frames.add(new Frame(o.get(TIME).getAsDouble(), ease, values));
        }
        return new Timeline(frames, key, lit);
    }

    private static Set<String> frameFields() {
        Set<String> all = new LinkedHashSet<>(List.of(TIME, EASE));
        for (Channel c : Channel.values()) {
            all.add(c.key());
        }
        return Collections.unmodifiableSet(all);
    }

    private static Channel channel(String name, String key) {
        for (Channel c : CHANNELS) {
            if (c.key().equals(name)) {
                return c;
            }
        }
        throw new IllegalArgumentException("\"" + key + "\": a frame has \"t\", \"ease\" and any of " + channelKeys()
                + "; not \"" + name + "\"");
    }

    private static String channelKeys() {
        StringBuilder s = new StringBuilder();
        for (Channel c : CHANNELS) {
            s.append(s.length() == 0 ? "" : ", ").append(c.key());
        }
        return s.toString();
    }

    private static String plain(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
    }

    public List<Frame> frames() {
        return frames;
    }

    public boolean isEmpty() {
        return frames.isEmpty();
    }

    /** How long it plays: its last frame's time; 0 for none. */
    public double seconds() {
        return frames.isEmpty() ? 0 : frames.get(frames.size() - 1).t();
    }

    public boolean moves(Channel c) {
        return keys[c.ordinal()].length > 0;
    }

    /** Whether it moves the item inside the gun. */
    public boolean movesItem() {
        for (Channel c : CHANNELS) {
            if (c.item && moves(c)) {
                return true;
            }
        }
        return false;
    }

    /** Whether it changes how the gun's paint looks, which has the paint painted again as it plays. */
    public boolean lights() {
        return moves(Channel.GLOW) || moves(Channel.SWEEP) || moves(Channel.LIT);
    }

    /** How far the finish's paint is lit when nothing plays: where {@link Channel#LIT} rests. */
    public double lit() {
        return lit;
    }

    /** Where a channel is when this time line does not move it; NaN for one that is simply not there then. */
    public double rest(Channel c) {
        return c == Channel.LIT ? lit : c.rest;
    }

    /** Whether it is moving a channel at a moment: from that channel's first frame to its last. */
    public boolean within(Channel c, double seconds) {
        int[] named = keys[c.ordinal()];
        return named.length > 0 && seconds >= frames.get(named[0]).t()
                && seconds <= frames.get(named[named.length - 1]).t();
    }

    /**
     * A channel at a moment.
     *
     * @param seconds since the moment came; NaN when it is not playing
     * @return its value, which outside its frames is its rest: NaN for {@link Channel#SWEEP}, whose light is then
     *         not there
     */
    public double at(Channel c, double seconds) {
        int[] named = keys[c.ordinal()];
        if (named.length == 0 || Double.isNaN(seconds) || seconds < frames.get(named[0]).t()
                || seconds > frames.get(named[named.length - 1]).t()) {
            return rest(c);
        }
        for (int k = 1; k < named.length; k++) {
            Frame to = frames.get(named[k]);
            if (seconds <= to.t()) {
                Frame from = frames.get(named[k - 1]);
                double a = from.values[c.ordinal()];
                double b = to.values[c.ordinal()];
                return a + (b - a) * to.ease().at((seconds - from.t()) / (to.t() - from.t()));
            }
        }
        return rest(c);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Timeline other) || other.frames.size() != frames.size() || other.lit != lit) {
            return false;
        }
        for (int i = 0; i < frames.size(); i++) {
            Frame a = frames.get(i);
            Frame b = other.frames.get(i);
            if (a.t() != b.t() || a.ease() != b.ease() || !java.util.Arrays.equals(a.values, b.values)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int h = 1;
        for (Frame f : frames) {
            h = 31 * (31 * h + Double.hashCode(f.t())) + java.util.Arrays.hashCode(f.values);
        }
        return h;
    }
}
