package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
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

    private Trig() {
    }

    public static double sin(double degrees) {
        double[] known = Table.ANGLES.get(Double.doubleToRawLongBits(degrees));
        return known != null ? known[0] : StrictMath.sin(degrees * RADIANS);
    }

    public static double cos(double degrees) {
        double[] known = Table.ANGLES.get(Double.doubleToRawLongBits(degrees));
        return known != null ? known[1] : StrictMath.cos(degrees * RADIANS);
    }

    /** The angles the table has, each as {sin, cos}; for tests. */
    static Map<Long, double[]> table() {
        return Table.ANGLES;
    }

    private static final class Table {
        static final Map<Long, double[]> ANGLES = read();

        private static Map<Long, double[]> read() {
            try (InputStream in = Trig.class.getResourceAsStream(TABLE)) {
                if (in == null) {
                    throw new IllegalStateException(TABLE + " is not in the mod");
                }
                JsonArray rows = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonArray("angles");
                Map<Long, double[]> out = new HashMap<>();
                for (JsonElement row : rows) {
                    JsonArray r = row.getAsJsonArray();
                    double degrees = Double.parseDouble(r.get(0).getAsString());
                    out.put(Double.doubleToRawLongBits(degrees), new double[]{
                            Double.parseDouble(r.get(1).getAsString()), Double.parseDouble(r.get(2).getAsString())});
                }
                return Map.copyOf(out);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
