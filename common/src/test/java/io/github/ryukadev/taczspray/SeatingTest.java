package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The bones are those of a bolt-action rifle's chambered round: the gun's body, the round's own bone that its
 * animations turn, and under it the bone its cubes are on, modelled upright and laid down by a quarter turn. The
 * angles are what such a rifle's inspection writes to the round's bone.
 */
class SeatingTest {
    private static final double[] NONE = {0, 0, 0, 1};
    private static final double[] STILL = {0, 0, 0};
    /** Root, body, the round, its cubes. */
    private static final double[][] BIND = {NONE, NONE, NONE, Seating.bind(Math.PI / 2, 0, 0)};
    /** The round's bone and what hangs on it count; the gun's own turning does not. */
    private static final int ROUND = 2;

    /** A bone's rotation from an animation's degrees, as the gun mod makes it: about z, then y, then x. */
    private static double[] turned(double x, double y, double z) {
        return Seating.bind(Math.toRadians(x), Math.toRadians(y), Math.toRadians(z));
    }

    private static Seating.Turn seat(double twist, double[] round, double[] carried) {
        return Seating.of(twist, BIND, new double[][]{NONE, NONE, round, NONE},
                new double[][]{STILL, STILL, carried, STILL}, ROUND);
    }

    /** Which way the item's face looks, seen from the gun, once the bones and the seat have turned it. */
    private static double[] face(double twist, double[] round) {
        Seating.Turn turn = seat(twist, round, STILL);
        double half = Math.toRadians(turn.degrees()) / 2;
        double[] seatTurn = {turn.axisX() * Math.sin(half), turn.axisY() * Math.sin(half),
                turn.axisZ() * Math.sin(half), Math.cos(half)};
        double[] bones = Seating.mul(round, BIND[3]);
        return Seating.rotate(Seating.mul(bones, seatTurn), new double[]{1, 0, 0});
    }

    @Test
    void atRestItIsTurnedByWhatTheFinishSays() {
        Seating.Turn turn = seat(90, NONE, STILL);
        assertEquals(90, turn.degrees(), 1e-6);
        // the barrel, in the frame of a bone laid down by a quarter turn about x
        assertEquals(0, turn.axisX(), 1e-9);
        assertEquals(1, turn.axisY(), 1e-9);
        assertEquals(0, turn.axisZ(), 1e-9);
        assertEquals(0, seat(0, NONE, STILL).degrees(), 1e-9);
    }

    @Test
    void aRoundLeftTurnedAboutTheBarrelSitsAsAtRest() {
        // put back a quarter turn round, as the inspection ends; and any other angle a pack may end on
        double[] rest = face(90, NONE);
        for (double left : new double[]{90, 63.5, 30, 180, -77.5}) {
            double[] now = face(90, turned(0, left == 90 ? 360 : 0, left));
            for (int k = 0; k < 3; k++) {
                assertEquals(rest[k], now[k], 1e-6, left + " degrees left on the bone");
            }
        }
        assertEquals(0, seat(90, turned(0, 360, 90), STILL).degrees(), 1e-4);
    }

    @Test
    void aRoundInTheHandGoesWithItsBone() {
        assertEquals(0, seat(90, turned(-20.6, 404, -0.6), STILL).degrees(), 1e-9);
        // thrown, end over end
        assertEquals(0, seat(90, turned(1.1, 173.8, -0.5), STILL).degrees(), 1e-9);
    }

    @Test
    void aShotRocksItWithoutUnseatingIt() {
        assertEquals(90, seat(90, turned(15, 0, 0), STILL).degrees(), 1e-6);
        assertEquals(90, seat(90, turned(0, -10, 0), STILL).degrees(), 1e-6);
    }

    @Test
    void carriedAsideItIsLooseButNotWhenPushedAlongTheBarrel() {
        assertEquals(0, seat(90, NONE, new double[]{-3, 0.5, 0}).degrees(), 1e-9);
        assertEquals(90, seat(90, NONE, new double[]{0, 0, 4}).degrees(), 1e-9);
        // spun all the way round in the air it points along the barrel again, a long way from it
        assertEquals(0, seat(90, turned(1.2, 354, -0.5), new double[]{-12.8, 3.7, 3}).degrees(), 1e-9);
        double half = seat(90, NONE, new double[]{(Seating.SEATED_ASIDE + Seating.LOOSE_ASIDE) / 2, 0, 0}).degrees();
        assertEquals(45, half, 1e-6);
    }

    @Test
    void betweenSeatedAndLooseItEases() {
        double before = seat(90, turned(Seating.SEATED_WITHIN, 0, 0), STILL).degrees();
        double middle = seat(90, turned((Seating.SEATED_WITHIN + Seating.LOOSE_BEYOND) / 2, 0, 0), STILL).degrees();
        double after = seat(90, turned(Seating.LOOSE_BEYOND, 0, 0), STILL).degrees();
        assertEquals(90, before, 1e-6);
        assertEquals(45, middle, 1e-6);
        assertEquals(0, after, 1e-6);
    }

    @Test
    void theGunsOwnTurningDoesNotCount() {
        double[][] added = {turned(40, 70, -120), turned(-65, 10, 33), NONE, NONE};
        double[][] aside = {new double[]{5, 5, 5}, new double[]{-9, 2, 0}, STILL, STILL};
        assertEquals(90, Seating.of(90, BIND, added, aside, ROUND).degrees(), 1e-6);
    }

    @Test
    void whatAnAnimationLeftThatIsNoRotationIsNone() {
        assertEquals(90, seat(90, new double[]{0, 0, 0, 0}, STILL).degrees(), 1e-6);
        assertEquals(90, seat(90, new double[]{Double.NaN, 0, 0, 1}, STILL).degrees(), 1e-6);
    }

    @Test
    void wantsABoneForEachRotation() {
        assertThrows(IllegalArgumentException.class,
                () -> Seating.of(90, BIND, new double[][]{NONE}, new double[][]{STILL}, 0));
        assertThrows(IllegalArgumentException.class, () -> Seating.of(90, BIND, BIND, new double[4][3], 5));
    }
}
