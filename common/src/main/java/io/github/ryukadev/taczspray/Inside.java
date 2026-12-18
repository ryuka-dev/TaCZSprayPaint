package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An item drawn inside a gun by a finish painted for it, as {@code finish.json} says under {@code inside}: seen
 * through a part the finish makes glass, or where it hides one.
 *
 * <p>Everything here comes from a file or from a server, and is checked the same way both times. Whether there is
 * such an item, and such a bone in the gun's model, only the game knows: that is asked where the game is.
 *
 * @param item the item's id, {@code minecraft:amethyst_shard}
 * @param x    where its middle is in the gun's model, in model units (a sixteenth of a block), as Blockbench
 *             shows the place: it turns a Bedrock model's x about when it opens one, so this is the model file's,
 *             negated ({@link #fileX})
 * @param y    upwards
 * @param z    along the gun
 * @param size the side of the cube it is drawn in, in model units
 * @param turn how far it is turned about the upright axis, in degrees: at 0 a flat item shows its face to whoever
 *             looks at the gun from the side
 * @param spin seconds for one turn about the upright axis, the other way round when negative; 0 for an item that
 *             keeps still
 * @param bone the bone of the gun's model it moves with, so that it follows the gun's animations; it is not drawn
 *             while that bone, or one it hangs on, is hidden
 * @param drift how it leans in its place, and how it floats there
 * @param seated how it sits while its bone is where the model has it, for an item in the place of something round;
 *               null for an item that only ever goes with its bone
 */
public record Inside(String item, double x, double y, double z, double size, double turn, double spin,
                     String bone, Drift drift, @Nullable Seated seated) {
    /**
     * For an item that stands in for something round, a cartridge: how it sits while that is in its place. Gun
     * packs leave a cartridge's bone turned about its own length by whatever an animation happened to end on, which
     * shows on nothing round and lays a flat item down where it stood ({@link Seating}).
     *
     * @param bone  a bone the item's own hangs on, the gun's body: what the bones below it are turned by is the
     *              round's doing, what it and the bones above it are turned by is the gun's
     * @param twist how far the item is turned about the barrel while it is in its place, in degrees from how it
     *              would lie with its bone at rest
     */
    public record Seated(String bone, double twist) {
        public static final double MAX_TWIST = 180;
        /** Its fields in {@code finish.json}, which {@link FinishReport} knows them by as well. */
        static final Set<String> FIELDS = Set.of("bone", "twist");

        public Seated {
            if (!BONE.matcher(bone).matches()) {
                throw new IllegalArgumentException("\"inside\": \"seated\": \"bone\" is the name of the gun's "
                        + "body, a part the item's own part is inside");
            }
            if (!(Math.abs(twist) <= MAX_TWIST)) {
                throw new IllegalArgumentException("\"inside\": \"seated\": \"twist\" is degrees about the "
                        + "barrel, within " + (int) MAX_TWIST + " either way");
            }
        }

        /** {@code {"bone": ..., "twist": ...}}: the bone is needed, the twist is 0 when left out. */
        static Seated parse(JsonElement json) {
            if (!json.isJsonObject() || !json.getAsJsonObject().has("bone")) {
                throw new IllegalArgumentException("\"inside\": \"seated\" is {\"bone\": a part the item's own "
                        + "part is inside, \"twist\": degrees}");
            }
            JsonObject o = json.getAsJsonObject();
            for (String key : o.keySet()) {
                if (!FIELDS.contains(key)) {
                    throw new IllegalArgumentException("\"inside\": \"seated\" has \"bone\" and \"twist\", not \""
                            + key + "\"");
                }
            }
            return new Seated(o.get("bone").getAsString(), o.has("twist") ? o.get("twist").getAsDouble() : 0);
        }
    }

    /**
     * How an item leans in its place and floats there: so that a shard can lie along the barrel, rise and sink a
     * little, and sway as something afloat does.
     *
     * @param tilt        how far the item is turned in its own plane, in degrees: about the line through its face
     * @param roll        how far it is turned about the line it lies along, in degrees: the one across its face
     *                    from side to side, which runs along the gun when the item is not turned. At a quarter
     *                    turn a flat item lies flat
     * @param bob         how far it rises above its place and sinks below it, in model units; 0 for none
     * @param bobSeconds  seconds for one rise and fall
     * @param sway        how far its ends lean away from where they point, in degrees: each goes round a small
     *                    circle; 0 for none
     * @param swaySeconds seconds for one such circle, the other way round when negative
     */
    public record Drift(double tilt, double roll, double bob, double bobSeconds, double sway, double swaySeconds) {
        public static final Drift NONE = new Drift(0, 0, 0, 0, 0, 0);
        public static final double MAX_BOB = 4;
        public static final double MAX_SWAY = 45;

        public Drift {
            if (!(Math.abs(tilt) <= MAX_TURN)) {
                throw new IllegalArgumentException("\"inside\": \"tilt\" is degrees in the item's own plane, within "
                        + (int) MAX_TURN + " either way");
            }
            if (!(Math.abs(roll) <= MAX_TURN)) {
                throw new IllegalArgumentException("\"inside\": \"roll\" is degrees about the line the item lies "
                        + "along, within " + (int) MAX_TURN + " either way");
            }
            if (!(bob >= 0 && bob <= MAX_BOB) || (bob == 0 ? bobSeconds != 0
                    : !(bobSeconds >= MIN_SPIN && bobSeconds <= MAX_SPIN))) {
                throw new IllegalArgumentException("\"inside\": \"bob\" is [how far, seconds]: up to "
                        + (int) MAX_BOB + " model units, and " + MIN_SPIN + " to " + (int) MAX_SPIN + " seconds");
            }
            if (!(sway >= 0 && sway <= MAX_SWAY) || (sway == 0 ? swaySeconds != 0
                    : !(Math.abs(swaySeconds) >= MIN_SPIN && Math.abs(swaySeconds) <= MAX_SPIN))) {
                throw new IllegalArgumentException("\"inside\": \"sway\" is [degrees, seconds]: up to "
                        + (int) MAX_SWAY + " degrees, and " + MIN_SPIN + " to " + (int) MAX_SPIN
                        + " seconds (negative to go round the other way)");
            }
        }

        /**
         * {@code "tilt"}, {@code "roll"}, {@code "bob": [how far, seconds]} and {@code "sway": [degrees, seconds]},
         * each optional.
         */
        static Drift parse(JsonObject o) {
            double[] bob = pair(o, "bob");
            double[] sway = pair(o, "sway");
            return new Drift(o.has("tilt") ? o.get("tilt").getAsDouble() : 0,
                    o.has("roll") ? o.get("roll").getAsDouble() : 0, bob[0], bob[1], sway[0], sway[1]);
        }

        private static double[] pair(JsonObject o, String key) {
            if (!o.has(key)) {
                return new double[2];
            }
            JsonArray a = o.get(key).isJsonArray() ? o.getAsJsonArray(key) : null;
            if (a == null || a.size() != 2) {
                throw new IllegalArgumentException("\"inside\": \"" + key + "\" is two numbers, [how much, seconds]");
            }
            double much = a.get(0).getAsDouble();
            // none of it is none at any pace
            return much == 0 ? new double[2] : new double[]{much, a.get(1).getAsDouble()};
        }

        /** How far above its place the item is at a moment, in model units; below it when negative. */
        public double lifted(long millis) {
            return bob == 0 ? 0 : bob * Math.sin(2 * Math.PI * part(millis, bobSeconds));
        }

        /**
         * How far the item leans at a moment, in degrees: about the gun's side-to-side axis, then about its upright
         * one. Between them its ends go round a circle.
         */
        public float[] swayed(long millis) {
            if (sway == 0) {
                return new float[2];
            }
            double part = part(millis, Math.abs(swaySeconds));
            double angle = 2 * Math.PI * (swaySeconds < 0 ? -part : part);
            return new float[]{(float) (sway * Math.cos(angle)), (float) (sway * Math.sin(angle))};
        }

        private static double part(long millis, double seconds) {
            double period = seconds * 1000;
            return (millis % (long) period) / period;
        }
    }

    /** The bone a gun's model hangs everything on. */
    public static final String ROOT = "root";
    public static final double DEFAULT_SIZE = 1.5;
    public static final double MIN_SIZE = 0.25;
    /** A whole block. */
    public static final double MAX_SIZE = 16;
    /** No coordinate lies further from the model's origin than this: a gun is a few dozen units long. */
    public static final double MAX_AWAY = 128;
    /** The quickest turn, in seconds: quicker is a blur. */
    public static final double MIN_SPIN = 0.5;
    public static final double MAX_SPIN = 3600;
    public static final double MAX_TURN = 360;
    public static final int MAX_ITEM = 128;
    /** The most items one finish has inside its gun. */
    public static final int MAX = 4;
    public static final int MAX_BONE = 64;
    private static final Pattern ITEM = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern BONE = Pattern.compile("[A-Za-z0-9_]{1," + MAX_BONE + "}");

    public Inside {
        if (item.length() > MAX_ITEM || !ITEM.matcher(item).matches()) {
            throw new IllegalArgumentException("\"inside\": \"item\" is an item's id, like minecraft:amethyst_shard");
        }
        for (double at : new double[]{x, y, z}) {
            if (!(Math.abs(at) <= MAX_AWAY)) {
                throw new IllegalArgumentException("\"inside\": \"at\" is [x, y, z] in the gun's model, each within "
                        + (int) MAX_AWAY + " of its origin");
            }
        }
        if (!(size >= MIN_SIZE && size <= MAX_SIZE)) {
            throw new IllegalArgumentException("\"inside\": \"size\" is " + MIN_SIZE + " to " + (int) MAX_SIZE
                    + " model units");
        }
        if (!(Math.abs(turn) <= MAX_TURN)) {
            throw new IllegalArgumentException("\"inside\": \"turn\" is degrees about the upright axis, within "
                    + (int) MAX_TURN + " either way");
        }
        if (spin != 0 && !(Math.abs(spin) >= MIN_SPIN && Math.abs(spin) <= MAX_SPIN)) {
            throw new IllegalArgumentException("\"inside\": \"spin\" is the seconds one turn takes, " + MIN_SPIN
                    + " to " + (int) MAX_SPIN + " (negative to turn the other way), or 0 to keep still");
        }
        if (!BONE.matcher(bone).matches()) {
            throw new IllegalArgumentException("\"inside\": \"bone\" is the name of a part of the gun, as its "
                    + "folder is called in Blockbench's Outliner");
        }
        if (drift == null) {
            throw new IllegalArgumentException("\"inside\": how it leans and floats is missing");
        }
        if (seated != null && seated.bone().equals(bone)) {
            throw new IllegalArgumentException("\"inside\": \"seated\": \"bone\" is a part the item's own part "
                    + "is inside, not " + bone + " itself");
        }
    }

    /** An item that only ever goes with its bone. */
    public Inside(String item, double x, double y, double z, double size, double turn, double spin, String bone,
                  Drift drift) {
        this(item, x, y, z, size, turn, spin, bone, drift, null);
    }

    /** An item that stands in its place and does not float. */
    public Inside(String item, double x, double y, double z, double size, double turn, double spin, String bone) {
        this(item, x, y, z, size, turn, spin, bone, Drift.NONE);
    }

    /**
     * {"item", "at": [x, y, z], "size", "turn", "tilt", "roll", "spin", "bob", "sway", "bone", "seated"}; only
     * {@code item} and {@code at} are needed.
     */
    public static Inside parse(JsonObject o) {
        if (!o.has("item") || !o.has("at")) {
            throw new IllegalArgumentException("\"inside\" needs \"item\" (an item's id) and \"at\" ([x, y, z])");
        }
        JsonArray at = o.get("at").isJsonArray() ? o.getAsJsonArray("at") : null;
        if (at == null || at.size() != 3) {
            throw new IllegalArgumentException("\"inside\": \"at\" is [x, y, z]");
        }
        return new Inside(o.get("item").getAsString(), at.get(0).getAsDouble(), at.get(1).getAsDouble(),
                at.get(2).getAsDouble(), o.has("size") ? o.get("size").getAsDouble() : DEFAULT_SIZE,
                o.has("turn") ? o.get("turn").getAsDouble() : 0, o.has("spin") ? o.get("spin").getAsDouble() : 0,
                o.has("bone") ? o.get("bone").getAsString() : ROOT, Drift.parse(o),
                o.has("seated") ? Seated.parse(o.get("seated")) : null);
    }

    /**
     * {@code "inside"} as a finish has it: one item, or a list of up to {@link #MAX} of them.
     *
     * @return the items, none for an empty list
     */
    public static List<Inside> parseAll(JsonElement json) {
        if (json.isJsonObject()) {
            return List.of(parse(json.getAsJsonObject()));
        }
        if (!json.isJsonArray() || json.getAsJsonArray().size() > MAX) {
            throw new IllegalArgumentException("\"inside\" is {\"item\": ..., \"at\": [x, y, z]}, or a list of up to "
                    + MAX + " of them");
        }
        List<Inside> all = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray()) {
            if (!e.isJsonObject()) {
                throw new IllegalArgumentException("\"inside\": each item is {\"item\": ..., \"at\": [x, y, z]}");
            }
            all.add(parse(e.getAsJsonObject()));
        }
        return List.copyOf(all);
    }

    /** Where its middle is along x as the gun's model file has it. */
    public double fileX() {
        return -x;
    }

    /**
     * How far the item is turned at a moment, in degrees from showing its face to the gun's side: {@link #turn},
     * and for one that spins, how far it has spun.
     *
     * @param millis any clock that runs on
     */
    public float turned(long millis) {
        if (spin == 0) {
            return (float) turn;
        }
        double period = Math.abs(spin) * 1000;
        double part = (millis % (long) period) / period;
        return (float) ((turn + 360 * (spin < 0 && part > 0 ? 1 - part : part)) % 360);
    }
}
