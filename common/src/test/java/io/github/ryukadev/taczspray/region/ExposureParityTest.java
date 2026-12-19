package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Hull3} and {@link Exposure} (through {@link PaintRegion}) against the generator the shipped regions were made
 * with ({@code exposure_of}, scipy's qhull), on every region of each release's default gun pack: the hull's plane table
 * and every texel's exposure, to the last bit. Runs only as {@code ./gradlew :common:parityTest}, on
 * {@code build/tacz-pack/<release>/}, the marked regions of {@link PaintRegionParityTest}
 * ({@code build/v14/g2/<release>/regions.txt.gz}: which runs, with what) and {@code build/v14/g3/<release>/exposure.txt.gz}
 * ({@code private/tools/v14/g3_export.py}: the planes and exposures the generator gives them).
 */
@Tag("parity")
class ExposureParityTest {
    private static final int SHOWN = 8;

    @ParameterizedTest
    @MethodSource("io.github.ryukadev.taczspray.region.Releases#families")
    void everyRegion(String release) throws IOException {
        Path root = PaintRegionParityTest.root();
        Path marked = root.resolve("build/v14/g2").resolve(release).resolve("regions.txt.gz");
        Path exposed = root.resolve("build/v14/g3").resolve(release).resolve("exposure.txt.gz");
        GunInputs.Files files = PaintRegionParityTest.files(release);
        Map<String, PaintRegionParityTest.Model> models = new HashMap<>();
        List<String> wrong = new ArrayList<>();
        int runs = 0;
        int empty = 0;
        long texels = 0;
        long texelsWrong = 0;
        int runsWrong = 0;
        int exactNormals = 0;
        long nanos = 0;
        double margin = Double.POSITIVE_INFINITY;
        String marginAt = "";
        double fold = Double.POSITIVE_INFINITY;
        String foldAt = "";
        try (BufferedReader g2 = reader(marked); BufferedReader g3 = reader(exposed)) {
            String line = g2.readLine();
            while (line != null) {
                JsonObject head = JsonParser.parseString(line.substring(2)).getAsJsonObject();
                int count = head.has("count") ? head.get("count").getAsInt() : 0;
                for (int i = 0; i < count; i++) {
                    g2.readLine();
                }
                line = g2.readLine();
                if (head.has("error")) {
                    continue;
                }
                String gun = head.get("gun").getAsString();
                String kind = head.get("kind").getAsString();
                String name = gun + " " + head.get("cover").getAsString() + " " + kind;
                String h3 = g3.readLine();
                if (h3 == null || !h3.startsWith("R\t")) {
                    throw new IllegalStateException(name + ": the exposure export has no run here: " + h3);
                }
                JsonObject want = JsonParser.parseString(h3.substring(2)).getAsJsonObject();
                if (!want.get("gun").getAsString().equals(gun) || !want.get("kind").getAsString().equals(kind)
                        || !want.get("cover").equals(head.get("cover"))
                        || !want.get("mag_level").equals(head.get("mag_level"))
                        || want.get("count").getAsInt() != count) {
                    throw new IllegalStateException(name + ": the exposure export is out of step: " + h3);
                }
                double[] e = new double[count];
                for (int i = 0; i < count; i++) {
                    e[i] = Double.parseDouble(g3.readLine());
                }
                boolean far = kind.equals("lod");
                String key = gun + (far ? " far" : "");
                if (!models.containsKey(key)) {
                    models.clear();   // the runs of one gun come together: one model at a time
                }
                PaintRegionParityTest.Model model = models.computeIfAbsent(key, k -> {
                    GunInputs g = GunInputs.read(gun, files);
                    return new PaintRegionParityTest.Model(far ? g.farGeometry() : g.geometry(),
                            TextureAlpha.read(far ? g.farTexture() : g.texture()));
                });
                runs++;
                long start = System.nanoTime();
                PaintRegion.Result got;
                try {
                    got = PaintRegion.mark(model.alpha(), model.geometry(), PaintRegionParityTest.selection(head));
                } catch (BadModelException ex) {
                    wrong.add(name + ": " + ex);
                    runsWrong++;
                    continue;
                }
                nanos += System.nanoTime() - start;
                if (count == 0) {
                    empty++;
                    if (got.hull() != null) {
                        wrong.add(name + ": a hull where nothing is painted");
                    }
                    continue;
                }
                texels += count;
                int before = wrong.size();
                if (got.texels().size() != count) {
                    wrong.add(name + ": " + got.texels().size() + " texels, not " + count);
                    runsWrong++;
                    continue;
                }
                Hull3.Result hull = got.hull();
                if (hull.points() != want.get("vertices").getAsInt()) {
                    wrong.add(name + ": the hull of " + hull.points() + " corners, not "
                            + want.get("vertices").getAsInt() + " (the faces seen are not the generator's)");
                }
                exactNormals += hull.exactNormals();
                String planes = planes(hull.planes());
                String wantPlanes = planes(want.getAsJsonArray("planes"));
                if (!planes.equals(wantPlanes)) {
                    wrong.add(name + ": " + hull.planes().length + " planes, not " + want.getAsJsonArray("planes").size()
                            + " (" + hull.groups() + " merged facets of " + hull.facets() + " triangles; qhull "
                            + want.get("rows").getAsInt() + " rows)" + firstDifference(planes, wantPlanes));
                }
                if (hull.roundMargin() < margin) {
                    margin = hull.roundMargin();
                    marginAt = name;
                }
                if (hull.nearestFold() < fold) {
                    fold = hull.nearestFold();
                    foldAt = name;
                }
                long off = 0;
                for (int i = 0; i < count; i++) {
                    double x = got.texels().get(i).exposure();
                    if (Double.doubleToRawLongBits(x) != Double.doubleToRawLongBits(e[i])) {
                        if (off++ < 3) {
                            wrong.add(name + " texel " + i + ": exposure " + Double.toHexString(x) + ", not "
                                    + Double.toHexString(e[i]));
                        }
                    }
                }
                if (off > 0) {
                    wrong.add(name + ": " + off + " of " + count + " exposures differ");
                }
                texelsWrong += off;
                if (wrong.size() > before) {
                    runsWrong++;
                }
            }
            if (g3.readLine() != null) {
                throw new IllegalStateException("the exposure export has more runs than the marked regions");
            }
        }
        if (runs == 0) {
            wrong.add("no run at all: the exports are empty");
        }
        if (exactNormals != 0) {
            wrong.add(exactNormals + " facets took the exact normal: the default packs have none");
        }
        String what = release + ": " + runs + " runs (" + empty + " with nothing painted), " + texels + " texels; "
                + runsWrong + " runs and " + texelsWrong + " exposures differ; least rounding margin "
                + margin + " (" + marginAt + "), nearest fold " + fold + " (" + foldAt + "); Java " + nanos / 1_000_000
                + " ms";
        System.out.println("[parity] " + what);
        wrong.stream().limit(SHOWN * 4).forEach(w -> System.out.println("[parity]   " + w));
        assertTrue(wrong.isEmpty(), () -> what + ", first " + wrong.get(0));
    }

    private static BufferedReader reader(Path p) throws IOException {
        return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(p), 1 << 16),
                StandardCharsets.UTF_8), 1 << 16);
    }

    private static String planes(double[][] rows) {
        StringBuilder s = new StringBuilder();
        for (double[] r : rows) {
            for (double x : r) {
                s.append(Double.toHexString(x)).append(' ');
            }
            s.append('\n');
        }
        return s.toString();
    }

    private static String planes(JsonArray rows) {
        StringBuilder s = new StringBuilder();
        for (var r : rows) {
            for (var x : r.getAsJsonArray()) {
                // np.unique takes -0.0 and +0.0 for one number and keeps one of the rows; Hull3 gives +0.0
                s.append(Double.toHexString(Double.parseDouble(x.getAsString()) + 0.0)).append(' ');
            }
            s.append('\n');
        }
        return s.toString();
    }

    private static String firstDifference(String got, String want) {
        List<String> g = List.of(got.split("\n"));
        List<String> w = List.of(want.split("\n"));
        List<String> onlyGot = new ArrayList<>(g);
        onlyGot.removeAll(w);
        List<String> onlyWant = new ArrayList<>(w);
        onlyWant.removeAll(g);
        return "; only here " + onlyGot.stream().limit(3).map(ExposureParityTest::decimal).toList() + ", only in qhull's "
                + onlyWant.stream().limit(3).map(ExposureParityTest::decimal).toList();
    }

    private static String decimal(String row) {
        StringBuilder s = new StringBuilder("(");
        for (String x : row.trim().split(" ")) {
            s.append(Double.parseDouble(x)).append(' ');
        }
        return s.toString().trim() + ")";
    }
}
