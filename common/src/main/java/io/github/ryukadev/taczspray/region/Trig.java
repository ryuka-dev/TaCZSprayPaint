package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Sine and cosine of a model's rotation angle, given in degrees, as the regions shipped with the mod were computed:
 * {@link StrictMath} (the same on every machine), except at the angles of the default gun packs where the machine the
 * shipped regions were computed on gave another last bit. Those are in {@code taczspray-region/trig.json}, keyed by
 * the angle's bits, and that table is the one authority for them.
 */
public final class Trig {
    /** Degrees to radians: Python's {@code math.radians} and {@link Math#toRadians} multiply by this same double. */
    private static final double RADIANS = Math.PI / 180.0;
    static final String TABLE = "/taczspray-region/trig.json";
    private static volatile Map<Long, double[]> angles;

    private Trig() {
    }

    /**
     * Reads the table, if it has not been read: call it where the mod starts, so that a missing or damaged table is
     * found there and not at the first model read. Reading it again after a failure tries again.
     *
     * @throws IllegalStateException when the table is not in the mod or cannot be read as one. {@link #sin} and
     *                               {@link #cos} throw it too, and so {@link ModelFaces#load}: a fault of the build,
     *                               not of a model, which a caller is not to cache as the model's failure
     */
    public static void load() {
        angles();
    }

    public static double sin(double degrees) {
        double[] known = angles().get(Double.doubleToRawLongBits(degrees));
        return known != null ? known[0] : StrictMath.sin(degrees * RADIANS);
    }

    public static double cos(double degrees) {
        double[] known = angles().get(Double.doubleToRawLongBits(degrees));
        return known != null ? known[1] : StrictMath.cos(degrees * RADIANS);
    }

    /** The angles the table has, each as {sin, cos}; for tests. */
    static Map<Long, double[]> table() {
        return angles();
    }

    private static Map<Long, double[]> angles() {
        Map<Long, double[]> known = angles;
        if (known == null) {
            synchronized (Trig.class) {
                known = angles;
                if (known == null) {
                    try (InputStream in = Trig.class.getResourceAsStream(TABLE)) {
                        if (in == null) {
                            throw new IllegalStateException(TABLE + " is not in the mod");
                        }
                        known = parse(in);
                    } catch (IOException e) {
                        throw new IllegalStateException(TABLE + " cannot be read", e);
                    }
                    angles = known;
                }
            }
        }
        return known;
    }

    /**
     * The table: {@code {"angles": [["<degrees>", "<sin>", "<cos>"], ...]}}, each a finite double in Java's hex.
     *
     * @throws IllegalStateException when it is not that
     */
    static Map<Long, double[]> parse(InputStream in) {
        try {
            JsonArray rows = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("angles");
            if (rows == null) {
                throw new IllegalStateException("no angles");
            }
            Map<Long, double[]> out = new HashMap<>();
            for (JsonElement row : rows) {
                JsonArray r = row.getAsJsonArray();
                if (r.size() != 3) {
                    throw new IllegalStateException("a row of " + r.size());
                }
                double degrees = finite(r.get(0));
                if (out.put(Double.doubleToRawLongBits(degrees), new double[]{finite(r.get(1)), finite(r.get(2))})
                        != null) {
                    throw new IllegalStateException("the angle " + r.get(0).getAsString() + " twice");
                }
            }
            return Map.copyOf(out);
        } catch (RuntimeException e) {
            throw new IllegalStateException(TABLE + " is damaged: " + e.getMessage(), e);
        }
    }

    private static double finite(JsonElement e) {
        double d = Double.parseDouble(e.getAsString());
        if (!Double.isFinite(d)) {
            throw new IllegalStateException("not finite: " + e.getAsString());
        }
        return d;
    }
}
