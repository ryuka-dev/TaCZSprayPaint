package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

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
 */
public record Inside(String item, double x, double y, double z, double size, double turn, double spin,
                     String bone) {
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
            throw new IllegalArgumentException("\"inside\": \"bone\" is the name of a bone of the gun's model");
        }
    }

    /** {"item", "at": [x, y, z], "size", "turn", "spin", "bone"}; only {@code item} and {@code at} are needed. */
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
                o.has("bone") ? o.get("bone").getAsString() : ROOT);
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
