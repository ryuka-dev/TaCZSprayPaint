package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java port against the generator the shipped regions were made with, on every gun of each release's default gun
 * pack: every face's every number, the bones each rule takes, the bones the animations move, the textures' alpha, and
 * the least squares cases, all to the last bit. The default packs (CC BY-NC-ND) are not in the repository: this runs
 * only as {@code ./gradlew :common:parityTest}, on {@code build/tacz-pack/<release>/} ({@code tools/extract.py}) and
 * {@code build/v14/g1/<release>/} (the numbers {@code tools/skingen.py}'s own functions give, exported) under
 * {@code -PparityRoot} (default: the repository).
 */
@Tag("parity")
class ModelFacesParityTest {
    private static final int SHOWN = 8;

    private static Path root() {
        return Path.of(System.getProperty("taczspray.parity.root", ".."));
    }

    private static GunInputs.Files files(String release) {
        Path pack = root().resolve("build/tacz-pack").resolve(release);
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

    private static Path data(String release) {
        return root().resolve("build/v14/g1").resolve(release);
    }

    @ParameterizedTest
    @MethodSource("io.github.ryukadev.taczspray.region.Releases#families")
    void everyFace(String release) throws IOException {
        List<String> lines = Files.readAllLines(data(release).resolve("faces.txt"), StandardCharsets.UTF_8);
        GunInputs.Files files = files(release);
        List<String> wrong = new ArrayList<>();
        int faces = 0;
        int numbers = 0;
        int models = 0;
        for (int i = 0; i < lines.size(); ) {
            String[] g = lines.get(i++).split("\t");
            assertEquals("G", g[0]);
            String gun = g[1];
            boolean far = g[2].equals("lod");
            GunInputs in = GunInputs.read(gun, files);
            JsonObject geo = far ? in.farGeometry() : in.geometry();
            if (g[3].equals("NONE")) {
                if (geo != null) {
                    wrong.add(gun + " " + g[2] + ": the port reads a model the generator did not");
                }
                continue;
            }
            models++;
            int count = Integer.parseInt(g[3]);
            List<Face> java = ModelFaces.load(geo);
            if (java.size() != count) {
                wrong.add(gun + " " + g[2] + ": " + java.size() + " faces, not " + count);
            }
            for (int k = 0; k < count; k++) {
                String[] f = lines.get(i++).split("\t");
                if (k >= java.size()) {
                    continue;
                }
                Face face = java.get(k);
                faces++;
                double[] got = fields(face);
                String[] want = f[1].split(" ");
                if (!face.bone().equals(f[0])) {
                    wrong.add(gun + " " + g[2] + " face " + k + ": bone " + face.bone() + ", not " + f[0]);
                }
                for (int j = 0; j < want.length; j++) {
                    numbers++;
                    double w = Double.parseDouble(want[j]);
                    if (Double.doubleToRawLongBits(w) != Double.doubleToRawLongBits(got[j])) {
                        wrong.add(gun + " " + g[2] + " face " + k + " (" + face.bone() + ") " + FIELDS[j] + ": "
                                + Double.toHexString(got[j]) + ", not " + want[j]);
                    }
                }
            }
        }
        report(release + " faces (" + models + " models, " + faces + " faces, " + numbers + " numbers)", wrong);
    }

    private static final String[] FIELDS = {"v0x", "v0y", "v0z", "v1x", "v1y", "v1z", "v2x", "v2y", "v2z", "v3x", "v3y",
            "v3z", "eax", "eay", "eaz", "ebx", "eby", "ebz", "nx", "ny", "nz", "d", "la", "lb", "u1", "v1", "u2", "v2"};

    private static double[] fields(Face f) {
        double[] out = new double[FIELDS.length];
        int i = 0;
        for (double[] v : f.v()) {
            for (double c : v) {
                out[i++] = c;
            }
        }
        for (double[] v : new double[][]{f.ea(), f.eb(), f.n()}) {
            for (double c : v) {
                out[i++] = c;
            }
        }
        for (double c : new double[]{f.d(), f.la(), f.lb(), f.u1(), f.v1(), f.u2(), f.v2()}) {
            out[i++] = c;
        }
        return out;
    }

    @ParameterizedTest
    @MethodSource("io.github.ryukadev.taczspray.region.Releases#families")
    void bonesAndAnimationsAndAlpha(String release) throws IOException {
        GunInputs.Files files = files(release);
        Map<String, GunInputs> guns = new HashMap<>();
        List<String> wrong = new ArrayList<>();
        int rules = 0;
        for (String line : Files.readAllLines(data(release).resolve("bones.txt"), StandardCharsets.UTF_8)) {
            String[] p = line.split("\t", -1);
            GunInputs in = guns.computeIfAbsent(p[0], g -> GunInputs.read(g, files));
            JsonObject geo = p[1].equals("lod") ? in.farGeometry() : in.geometry();
            TreeSet<String> want = new TreeSet<>(List.of(p).subList(3, p.length));
            want.remove("");
            TreeSet<String> got = new TreeSet<>(BoneRules.hidden(geo, rule(p[2])));
            rules++;
            if (!got.equals(want)) {
                wrong.add(p[0] + " " + p[1] + " " + p[2] + ": " + got + ", not " + want);
            }
        }
        int moving = 0;
        for (String line : Files.readAllLines(data(release).resolve("moving.txt"), StandardCharsets.UTF_8)) {
            String[] p = line.split("\t", -1);
            GunInputs in = guns.computeIfAbsent(p[0], g -> GunInputs.read(g, files));
            moving++;
            if (p.length > 1 && p[1].equals("ERROR")) {
                try {
                    wrong.add(p[0] + ": the port reads animations the generator could not: " + in.moving());
                } catch (BadModelException expected) {
                    // as the generator
                }
                continue;
            }
            TreeSet<String> want = new TreeSet<>(List.of(p).subList(1, p.length));
            want.remove("");
            TreeSet<String> got = new TreeSet<>(in.moving());
            if (!got.equals(want)) {
                wrong.add(p[0] + " moving: " + got + ", not " + want);
            }
        }
        int textures = 0;
        for (String line : Files.readAllLines(data(release).resolve("alpha.txt"), StandardCharsets.UTF_8)) {
            String[] p = line.split("\t");
            GunInputs in = guns.computeIfAbsent(p[0], g -> GunInputs.read(g, files));
            TextureAlpha a = TextureAlpha.read(p[1].equals("lod") ? in.farTexture() : in.texture());
            byte[] mask = new byte[a.opaque().length];
            for (int i = 0; i < mask.length; i++) {
                mask[i] = (byte) (a.opaque()[i] ? 1 : 0);
            }
            textures++;
            String got = a.width() + "\t" + a.height() + "\t" + sha256(mask);
            String want = p[2] + "\t" + p[3] + "\t" + p[4];
            if (!got.equals(want)) {
                wrong.add(p[0] + " " + p[1] + " alpha: " + got + ", not " + want);
            }
        }
        report(release + " bones (" + rules + " rules), moving bones (" + moving + " guns), alpha (" + textures
                + " textures)", wrong);
    }

    @ParameterizedTest
    @MethodSource("io.github.ryukadev.taczspray.region.Releases#families")
    void leastSquares(String release) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(data(release).resolve("gelsd.bin")))
                .order(ByteOrder.LITTLE_ENDIAN);
        byte[] header = new byte[b.getInt()];
        b.get(header);
        List<String> wrong = new ArrayList<>();
        int cases = 0;
        int outside = 0;
        while (b.remaining() >= 88) {
            double[] ea = {b.getDouble(), b.getDouble(), b.getDouble()};
            double[] eb = {b.getDouble(), b.getDouble(), b.getDouble()};
            double[] rhs = {b.getDouble(), b.getDouble(), b.getDouble()};
            double[] want = {b.getDouble(), b.getDouble()};
            cases++;
            double[] got;
            try {
                got = Gelsd32.solve(ea, eb, rhs);
            } catch (Gelsd32.OutsideCopiedPath e) {
                outside++;
                continue;
            }
            for (int j = 0; j < 2; j++) {
                if (Double.doubleToRawLongBits(got[j]) != Double.doubleToRawLongBits(want[j])) {
                    wrong.add("case " + cases + " ea " + hex(ea) + " eb " + hex(eb) + " rhs " + hex(rhs) + ": "
                            + hex(got) + ", not " + hex(want));
                    break;
                }
            }
        }
        if (outside > 0) {
            wrong.add(outside + " cases outside the copied path: the default packs' must all be on it");
        }
        report(release + " least squares (" + new String(header, StandardCharsets.UTF_8) + "; " + cases
                + " cases, " + outside + " outside the copied path)", wrong);
    }

    /** Every angle any release's models turn by, against Python's sine and cosine ({@code build/v14/angles.txt}). */
    @org.junit.jupiter.api.Test
    void everyAngle() throws IOException {
        List<String> wrong = new ArrayList<>();
        List<String> lines = Files.readAllLines(root().resolve("build/v14/angles.txt"), StandardCharsets.UTF_8);
        for (String line : lines) {
            String[] p = line.trim().split("\\s+");
            double deg = Double.parseDouble(p[0]);
            if (Double.doubleToRawLongBits(Trig.sin(deg)) != Double.doubleToRawLongBits(Double.parseDouble(p[1]))
                    || Double.doubleToRawLongBits(Trig.cos(deg)) != Double.doubleToRawLongBits(Double.parseDouble(p[2]))) {
                wrong.add(p[0] + ": " + Double.toHexString(Trig.sin(deg)) + " " + Double.toHexString(Trig.cos(deg))
                        + ", not " + p[1] + " " + p[2]);
            }
        }
        report("angles (" + lines.size() + ")", wrong);
    }

    private static java.util.regex.Pattern rule(String name) {
        return switch (name) {
            case "HIDDEN" -> BoneRules.HIDDEN;
            case "NEVER" -> BoneRules.NEVER;
            case "WITH_ATTACHMENT" -> BoneRules.WITH_ATTACHMENT;
            case "UNPAINTED" -> BoneRules.UNPAINTED;
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static void report(String what, List<String> wrong) {
        System.out.println("[parity] " + what + ": " + wrong.size() + " differ");
        wrong.stream().limit(SHOWN).forEach(w -> System.out.println("[parity]   " + w));
        assertTrue(wrong.isEmpty(), () -> what + ": " + wrong.size() + " differ, first " + wrong.get(0));
    }

    private static String hex(double[] v) {
        StringBuilder s = new StringBuilder("[");
        for (double d : v) {
            s.append(s.length() > 1 ? " " : "").append(Double.toHexString(d));
        }
        return s.append("]").toString();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
