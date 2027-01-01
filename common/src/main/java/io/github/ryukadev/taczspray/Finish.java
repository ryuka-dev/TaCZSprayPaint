package io.github.ryukadev.taczspray;

import java.util.regex.Pattern;

/**
 * The finish painted on one gun, stored on the gun itself so that it travels with the gun (each loader's
 * {@code FinishTag} reads and writes it there). Everything is rolled
 * once, on the server, when the gun is sprayed; clients only draw and name it.
 *
 * @param id        which finish ({@code finishes/<id>/} in the resources), {@code <gun>_<look>}
 * @param look      the pattern, which names the finish ({@code taczspray.pattern.<look>})
 * @param grade     1 (standard, commonest) to 5 (unique, rarest)
 * @param band      the wear band, 1 (factory new) to 5 (battle-scarred), as the server's odds placed {@code wear}
 * @param wear      0 to 1
 * @param patternNo where the pattern sits on this gun
 * @param wearNo    where the scratches and dirt fall on this gun
 */
public record Finish(String id, String look, int grade, int band, double wear, int patternNo, int wearNo) {
    public static final int GRADES = 5;
    public static final int BANDS = 5;
    /** Where each wear band ends by default (Counter-Strike's), factory new first. */
    private static final double[] BAND_UPPERS = {0.07, 0.15, 0.38, 0.45, 1.0};
    /** The stored form's version: a gun carrying another one reads as unpainted. */
    public static final int VERSION = 1;
    /** The longest a finish id or look name may be. */
    static final int NAME_LENGTH = 64;
    static final Pattern NAME = Pattern.compile("[a-z0-9_]{1," + NAME_LENGTH + "}");

    public Finish {
        if (!NAME.matcher(id).matches() || !NAME.matcher(look).matches()) {
            throw new IllegalArgumentException("bad finish " + id + " / " + look);
        }
        if (!(wear >= 0 && wear <= 1) || grade < 1 || grade > GRADES || band < 1 || band > BANDS) {
            throw new IllegalArgumentException("finish " + id + " out of range");
        }
    }

    /**
     * The wear band (1 to 5) a wear falls in, by where the bands end ({@link #validBandUppers}): the first band whose
     * end lies above it, the last for a wear at its end. As a roll of the finish table places its wear.
     */
    public static int band(double wear, double[] uppers) {
        for (int i = 0; i < uppers.length; i++) {
            if (wear < uppers[i]) {
                return i + 1;
            }
        }
        return uppers.length;
    }

    public static double[] defaultBandUppers() {
        return BAND_UPPERS.clone();
    }

    /** Five band ends rising to 1, as a finish table has. */
    public static boolean validBandUppers(double[] uppers) {
        if (uppers.length != BANDS || uppers[BANDS - 1] != 1.0) {
            return false;
        }
        double last = 0;
        for (double u : uppers) {
            if (!(u > last && u <= 1)) {
                return false;
            }
            last = u;
        }
        return true;
    }
}
