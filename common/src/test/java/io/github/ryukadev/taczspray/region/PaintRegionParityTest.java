package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PaintRegion} against the generator the shipped regions were made with ({@code paint_region}), on every region
 * of each release's default gun pack: the near model, the far model and each longer magazine, every texel in order,
 * its face, owner, shared and hidden marks and its position to the last bit, the texel size and the report. The
 * default packs (CC BY-NC-ND) are not in the repository: this runs only as {@code ./gradlew :common:parityTest}, on
 * {@code build/tacz-pack/<release>/} and {@code build/v14/g2/<release>/regions.txt.gz} (what the generator's own
 * function marks, exported; the exposure is {@link ExposureParityTest}'s) under {@code -PparityRoot}. {@code -Dtaczspray.parity.g2=<file>} reads another export
 * of the same form, such as a few regions.
 */
@Tag("parity")
class PaintRegionParityTest {
    private static final int SHOWN = 8;

    static Path root() {
        return Path.of(System.getProperty("taczspray.parity.root", ".."));
    }

    static GunInputs.Files files(String release) {
        return files(root(), release);
    }

    /** A release's default gun pack as unpacked under {@code root}'s {@code build/tacz-pack/<release>/}. */
    static GunInputs.Files files(Path root, String release) {
        Path pack = root.resolve("build/tacz-pack").resolve(release);
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                return read(pack.resolve("pack").resolve(path), maxBytes);
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                return read(pack.resolve("animations").resolve(name), maxBytes);
            }

            private byte[] read(Path p, int maxBytes) {
                if (!Files.isRegularFile(p)) {
                    return null;
                }
                try (java.io.InputStream in = Files.newInputStream(p)) {
                    return GunInputs.Files.readAtMost(in, maxBytes, p.toString());
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
        };
    }

    record Model(JsonObject geometry, TextureAlpha alpha) {
    }

    @ParameterizedTest
    @MethodSource("io.github.ryukadev.taczspray.region.Releases#families")
    void everyRegion(String release) throws IOException {
        String file = System.getProperty("taczspray.parity.g2", "regions.txt.gz");
        Path data = root().resolve("build/v14/g2").resolve(release).resolve(file);
        GunInputs.Files files = files(release);
        Map<String, Model> models = new HashMap<>();
        List<String> wrong = new ArrayList<>();
        Map<String, int[]> kinds = new java.util.TreeMap<>();   // kind -> runs, texels
        Map<String, Set<String>> guns = new HashMap<>();
        long javaNanos = 0;
        double pythonSeconds = 0;
        String slowest = "";
        long slowestNanos = 0;
        int errors = 0;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(data), 1 << 16), StandardCharsets.UTF_8), 1 << 16)) {
            String line = in.readLine();
            while (line != null) {
                if (!line.startsWith("R\t")) {
                    throw new IllegalStateException("not a run header: " + line);
                }
                JsonObject head = JsonParser.parseString(line.substring(2)).getAsJsonObject();
                String gun = head.get("gun").getAsString();
                String kind = head.get("kind").getAsString();
                String name = gun + " " + head.get("cover").getAsString() + " " + kind;
                boolean far = kind.equals("lod");
                Model model = models.computeIfAbsent(gun + (far ? " far" : ""), k -> {
                    GunInputs g = GunInputs.read(gun, files);
                    return new Model(far ? g.farGeometry() : g.geometry(),
                            TextureAlpha.read(far ? g.farTexture() : g.texture()));
                });
                PaintRegion.Selection sel = selection(head);
                PaintRegion.Result got = null;
                String failure = null;
                long start = System.nanoTime();
                try {
                    got = PaintRegion.mark(model.alpha(), model.geometry(), sel);
                } catch (BadModelException e) {
                    failure = e.toString();
                }
                long took = System.nanoTime() - start;
                List<String> texels = new ArrayList<>();
                int count = head.has("count") ? head.get("count").getAsInt() : 0;
                for (int i = 0; i < count; i++) {
                    texels.add(in.readLine());
                }
                line = in.readLine();
                if (head.has("error")) {
                    errors++;
                    if (got != null) {
                        wrong.add(name + ": marked " + got.texels().size() + " texels where the generator raised "
                                + head.get("error").getAsString());
                    }
                    continue;
                }
                if (got == null) {
                    wrong.add(name + ": " + failure);
                    continue;
                }
                javaNanos += took;
                pythonSeconds += head.get("seconds").getAsDouble();
                if (took > slowestNanos) {
                    slowestNanos = took;
                    slowest = name;
                }
                kinds.computeIfAbsent(kind.startsWith("mag:") ? "mag" : kind, k -> new int[2])[0]++;
                kinds.get(kind.startsWith("mag:") ? "mag" : kind)[1] += count;
                guns.computeIfAbsent(kind.startsWith("mag:") ? "mag" : kind, k -> new TreeSet<>()).add(gun);
                compare(name, head, texels, got, wrong);
            }
        }
        StringBuilder what = new StringBuilder(release);
        kinds.forEach((k, v) -> what.append(", ").append(k).append(' ').append(v[0]).append(" runs (")
                .append(guns.get(k).size()).append(" guns) ").append(v[1]).append(" texels"));
        what.append(", ").append(errors).append(" refused by both; Java ").append(javaNanos / 1_000_000)
                .append(" ms (slowest ").append(slowest).append(' ').append(slowestNanos / 1_000_000)
                .append(" ms), the generator ").append(Math.round(pythonSeconds * 1000)).append(" ms");
        report(what.toString(), wrong);
    }

    static PaintRegion.Selection selection(JsonObject head) {
        Set<Integer> only = null;
        if (!head.get("only").isJsonNull()) {
            only = new HashSet<>();
            for (JsonElement e : head.getAsJsonArray("only")) {
                only.add(e.getAsInt());
            }
        }
        JsonElement level = head.get("mag_level");
        return new PaintRegion.Selection(strings(head.getAsJsonArray("bones")), strings(head.getAsJsonArray("exclude")),
                only, new HashSet<>(strings(head.getAsJsonArray("moving"))),
                level == null || level.isJsonNull() ? null : level.getAsString());
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        a.forEach(e -> out.add(e.getAsString()));
        return out;
    }

    private static void compare(String name, JsonObject head, List<String> want, PaintRegion.Result got,
                                List<String> wrong) {
        int before = wrong.size();
        if (got.texels().size() != want.size()) {
            wrong.add(name + ": " + got.texels().size() + " texels, not " + want.size());
        }
        double size = Double.parseDouble(head.get("texel_size").getAsString());
        if (Double.doubleToRawLongBits(size) != Double.doubleToRawLongBits(got.texelSize())) {
            wrong.add(name + ": texel size " + Double.toHexString(got.texelSize()) + ", not "
                    + head.get("texel_size").getAsString());
        }
        JsonObject r = head.getAsJsonObject("report");
        PaintRegion.Report rep = got.report();
        String gotReport = rep.faces() + " " + rep.decals() + " " + rep.sharedUv() + " " + rep.zFight() + " "
                + rep.shared() + " " + rep.hidden() + " " + rep.painted() + " " + new TreeSet<>(rep.zFightBones());
        String wantReport = r.get("faces").getAsInt() + " " + r.get("decals").getAsInt() + " "
                + r.get("shared_uv").getAsInt() + " " + r.get("z_fight").getAsInt() + " " + r.get("shared").getAsInt()
                + " " + r.get("hidden").getAsInt() + " " + r.get("painted").getAsInt() + " "
                + new TreeSet<>(strings(r.getAsJsonArray("z_fight_faces")));
        if (!gotReport.equals(wantReport)) {
            wrong.add(name + ": report " + gotReport + ", not " + wantReport);
        }
        int n = Math.min(want.size(), got.texels().size());
        for (int i = 0; i < n && wrong.size() < before + SHOWN; i++) {
            PaintRegion.Texel t = got.texels().get(i);
            String line = t.x() + "\t" + t.y() + "\t" + t.face().index() + "\t"
                    + (t.owner() == null ? -1 : t.owner().index()) + "\t" + (t.shared() ? 1 : 0) + "\t"
                    + (t.hidden() ? 1 : 0);
            String[] w = want.get(i).split("\t");
            String wantLine = String.join("\t", w[0], w[1], w[2], w[3], w[4], w[5]);
            boolean same = line.equals(wantLine);
            for (int k = 0; k < 3 && same; k++) {
                same = Double.doubleToRawLongBits(t.p()[k]) == Double.doubleToRawLongBits(Double.parseDouble(w[6 + k]));
            }
            if (!same) {
                wrong.add(name + " texel " + i + ": " + line + "\t" + Double.toHexString(t.p()[0]) + " "
                        + Double.toHexString(t.p()[1]) + " " + Double.toHexString(t.p()[2]) + ", not "
                        + String.join(" ", w));
            }
        }
    }

    private static void report(String what, List<String> wrong) {
        System.out.println("[parity] " + what + ": " + wrong.size() + " differ");
        wrong.stream().limit(SHOWN * 4).forEach(w -> System.out.println("[parity]   " + w));
        assertTrue(wrong.isEmpty(), () -> what + ": " + wrong.size() + " differ, first " + wrong.get(0));
    }
}
