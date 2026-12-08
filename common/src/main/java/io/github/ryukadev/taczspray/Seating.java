package io.github.ryukadev.taczspray;

/**
 * How far an item that stands in for something round has to be turned about the barrel so that it sits in its place
 * as its finish says ({@link Inside.Seated}), whatever the gun's animations have done to the bones it hangs on.
 *
 * <p>A cartridge is round, so an animation is free to leave its bone turned about its own length by any angle, and
 * gun packs do: a round put back into the chamber a quarter turn from where it rests, then snapped back when the
 * animation ends. On a cartridge nothing shows. A flat item in its place lies down where it stood. So while the
 * bones still point where they rest and have not been carried aside, that turn about the barrel is taken out and the
 * finish's own put in; once they point elsewhere (the round is in a hand, or in the air) the item goes with its bone
 * as it always did. Between the two it is eased, by where the bones are and not by any clock: an animation that is
 * cut short leaves nothing behind.
 *
 * <p>Rotations here are quaternions as {@code {x, y, z, w}}, in the space the model is drawn in, where the barrel
 * runs along z.
 */
public final class Seating {
    /** Pointing this far from where it rests, in degrees, a bone is still in its place. */
    public static final double SEATED_WITHIN = 20;
    /** Pointing this far from it, it is out of its place altogether. A shot rocks a chambered round by 15 at most. */
    public static final double LOOSE_BEYOND = 40;
    /** Carried this far aside of the barrel's line, in model units, it is still in its place. */
    public static final double SEATED_ASIDE = 0.75;
    /** Carried this far aside, it is out of it. */
    public static final double LOOSE_ASIDE = 2;

    private Seating() {
    }

    /**
     * @param axisX the line to turn about, in the frame of the bone the item hangs on
     * @param degrees how far to turn about it, before anything of the item's own
     */
    public record Turn(double axisX, double axisY, double axisZ, double degrees) {
        public static final Turn NONE = new Turn(0, 0, 1, 0);
    }

    /**
     * @param twist  how far the finish turns the item about the barrel while it is in its place, in degrees
     * @param bind   the rotation each bone has in the model, from the one everything hangs on down to the item's
     * @param added  the rotation an animation has given each of them now, in the same order
     * @param aside  how far an animation has carried each of them now, {@code {x, y, z}} in model units, in its
     *               parent's frame
     * @param from   the first of them that counts: the ones before it are the gun itself, whose turning is not the
     *               round's
     */
    public static Turn of(double twist, double[][] bind, double[][] added, double[][] aside, int from) {
        if (bind.length != added.length || bind.length != aside.length || from < 0 || from > bind.length) {
            throw new IllegalArgumentException("a rotation and a shift for each bone, and a place among them");
        }
        double[] above = IDENTITY;
        for (int i = 0; i < from; i++) {
            above = mul(above, bind[i]);
        }
        // the barrel, in the frame the counted bones hang in
        double[] barrel = rotate(conjugate(above), new double[]{0, 0, 1});
        double[] rest = IDENTITY;
        double[] now = IDENTITY;
        double[] carried = new double[3];
        for (int i = from; i < bind.length; i++) {
            double[] shift = rotate(now, aside[i]);
            for (int k = 0; k < 3; k++) {
                carried[k] += shift[k];
            }
            rest = mul(rest, bind[i]);
            now = mul(now, mul(bind[i], normal(added[i])));
        }
        double[] axis = rotate(conjugate(rest), barrel);
        // what the animations have done, as seen from the gun: a lean away from the barrel, and a turn about it
        double[] done = mul(now, conjugate(rest));
        double along = done[0] * barrel[0] + done[1] * barrel[1] + done[2] * barrel[2];
        double[] pointing = rotate(done, barrel);
        double lean = Math.toDegrees(Math.acos(clamp(dot(pointing, barrel))));
        double off = dot(carried, barrel);
        double sideways = Math.sqrt(Math.max(0, dot(carried, carried) - off * off));
        double loose = Math.max(smooth(SEATED_WITHIN, LOOSE_BEYOND, lean), smooth(SEATED_ASIDE, LOOSE_ASIDE, sideways));
        if (loose >= 1) {
            return new Turn(axis[0], axis[1], axis[2], 0);
        }
        // a lean of half a turn has no turn about the barrel to speak of; it is loose long before
        double turned = Math.toDegrees(2 * Math.atan2(along, done[3]));
        return new Turn(axis[0], axis[1], axis[2], (1 - loose) * wrap(twist - turned));
    }

    /** The rotation of a bone that the model turns by these angles, in radians, as TaCZ applies them: z, y, then x. */
    public static double[] bind(double xRot, double yRot, double zRot) {
        return mul(mul(about(0, 0, 1, zRot), about(0, 1, 0, yRot)), about(1, 0, 0, xRot));
    }

    private static final double[] IDENTITY = {0, 0, 0, 1};

    private static double[] about(double x, double y, double z, double radians) {
        double s = Math.sin(radians / 2);
        return new double[]{x * s, y * s, z * s, Math.cos(radians / 2)};
    }

    static double[] mul(double[] a, double[] b) {
        return new double[]{
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    private static double[] conjugate(double[] q) {
        return new double[]{-q[0], -q[1], -q[2], q[3]};
    }

    /** A rotation that is none, when what an animation left is no rotation at all. */
    private static double[] normal(double[] q) {
        double length = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (!(length > 1e-9) || Double.isInfinite(length)) {
            return IDENTITY;
        }
        return new double[]{q[0] / length, q[1] / length, q[2] / length, q[3] / length};
    }

    static double[] rotate(double[] q, double[] v) {
        double[] r = mul(mul(q, new double[]{v[0], v[1], v[2], 0}), conjugate(q));
        return new double[]{r[0], r[1], r[2]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double clamp(double cosine) {
        return Math.max(-1, Math.min(1, cosine));
    }

    private static double smooth(double from, double to, double at) {
        double t = Math.max(0, Math.min(1, (at - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    /** Within half a turn either way. */
    private static double wrap(double degrees) {
        double d = degrees % 360;
        return d > 180 ? d - 360 : d <= -180 ? d + 360 : d;
    }
}
