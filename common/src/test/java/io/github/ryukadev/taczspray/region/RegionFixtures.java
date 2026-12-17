package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Made-up guns for tests that need the whole generator without a gun pack: from a seed, a model of some dozen cubes
 * (some rotated, at angles that are and are not on the trigonometry table), their faces laid on the texture where they
 * overlap one another now and then, a moving bolt, a standard and two longer magazines, a far model, and textures with
 * transparent patches. The same seed gives the same gun.
 */
final class RegionFixtures {
    static final String GUN = "fixture";
    private static final String[] FACES = {"up", "down", "east", "north", "west", "south"};
    private static final double[] ANGLES = {0, 0, 0, 22.5, -45, 90, 30, 17.25, -67.5};

    private RegionFixtures() {
    }

    /** The made-up gun of this seed. */
    static GunInputs gun(long seed) {
        SplittableRandom r = new SplittableRandom(seed);
        int tw = 64;
        JsonObject near = model(r, tw, new String[][]{{"root", null}, {"body", "root"}, {"bolt", "body"},
                {"mag_standard", "root"}, {"mag_extended_1", "root"}, {"mag_extended_2", "root"},
                {"sight_folded", "body"}}, 3 + r.nextInt(6));
        if (r.nextBoolean()) {
            // a hand (never painted) whose texture rectangle starts left of the texture: an empty slice, as in Python
            JsonObject hand = new JsonObject();
            hand.addProperty("name", "lefthand");
            hand.addProperty("parent", "root");
            hand.add("pivot", vec(0, 0, 0));
            JsonObject cube = cube(r, tw);
            JsonObject north = cube.getAsJsonObject("uv").getAsJsonObject("north");
            JsonArray at = new JsonArray();
            at.add(-2);
            at.add(0);
            north.add("uv", at);
            JsonArray cubes = new JsonArray();
            cubes.add(cube);
            hand.add("cubes", cubes);
            near.getAsJsonArray("bones").add(hand);
        }
        JsonObject far = model(r, 32, new String[][]{{"root", null}, {"lod", "root"}}, 2 + r.nextInt(4));
        String animation = "{\"animations\": {\"shoot\": {\"bones\": {\"bolt\": {}}}}}";
        return new GunInputs(GUN, "{}".getBytes(StandardCharsets.UTF_8), wrap(near), png(r, tw, tw), wrap(far),
                png(r, 32, 32), Map.of("animations/fixture.animation.json", animation.getBytes(StandardCharsets.UTF_8)));
    }

    /** The rules of the made-up gun: its shell is the body without the bolt. */
    static GunSpec spec() {
        return GunSpec.read(("{\"" + GUN + "\": {\"shell\": {\"include\": [\"body\"], \"exclude\": [\"bolt\"]}}}")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject model(SplittableRandom r, int tw, String[][] bones, int cubesPerBone) {
        JsonObject geometry = new JsonObject();
        JsonObject description = new JsonObject();
        description.addProperty("identifier", "geometry.fixture");
        description.addProperty("texture_width", tw);
        description.addProperty("texture_height", tw);
        geometry.add("description", description);
        JsonArray list = new JsonArray();
        for (String[] b : bones) {
            JsonObject bone = new JsonObject();
            bone.addProperty("name", b[0]);
            if (b[1] != null) {
                bone.addProperty("parent", b[1]);
            }
            bone.add("pivot", vec(r.nextInt(-4, 5), r.nextInt(-4, 5), r.nextInt(-4, 5)));
            if (r.nextInt(3) == 0) {
                bone.add("rotation", vec(angle(r), angle(r), angle(r)));
            }
            JsonArray cubes = new JsonArray();
            int n = b[0].equals("root") ? 1 : cubesPerBone;
            for (int i = 0; i < n; i++) {
                cubes.add(cube(r, tw));
            }
            bone.add("cubes", cubes);
            list.add(bone);
        }
        geometry.add("bones", list);
        return geometry;
    }

    private static JsonObject cube(SplittableRandom r, int tw) {
        JsonObject c = new JsonObject();
        int[] size = {1 + r.nextInt(6), 1 + r.nextInt(4), 1 + r.nextInt(8)};
        c.add("origin", vec(r.nextInt(-10, 10), r.nextInt(-6, 6), r.nextInt(-12, 12)));
        c.add("size", vec(size[0], size[1], size[2]));
        if (r.nextInt(4) == 0) {
            c.add("rotation", vec(angle(r), angle(r), angle(r)));
            c.add("pivot", vec(r.nextInt(-6, 6), r.nextInt(-6, 6), r.nextInt(-6, 6)));
        }
        if (r.nextInt(6) == 0) {
            c.addProperty("inflate", 0.25);
        }
        JsonObject uv = new JsonObject();
        for (String f : FACES) {
            JsonObject face = new JsonObject();
            int w = f.equals("east") || f.equals("west") ? size[2] : size[0];
            int h = f.equals("up") || f.equals("down") ? size[2] : size[1];
            // inside the texture either way round: a mirrored face starts at its rectangle's right edge
            boolean mirrored = r.nextBoolean();
            int x = r.nextInt(0, tw - w + 1);
            JsonArray at = new JsonArray();
            at.add(mirrored ? x + w : x);
            at.add(r.nextInt(0, tw - h + 1));
            JsonArray s = new JsonArray();
            s.add(mirrored ? -w : w);
            s.add(h);
            face.add("uv", at);
            face.add("uv_size", s);
            uv.add(f, face);
        }
        c.add("uv", uv);
        return c;
    }

    private static double angle(SplittableRandom r) {
        return ANGLES[r.nextInt(ANGLES.length)];
    }

    private static JsonArray vec(double x, double y, double z) {
        JsonArray a = new JsonArray();
        a.add(x);
        a.add(y);
        a.add(z);
        return a;
    }

    private static byte[] wrap(JsonObject geometry) {
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.12.0");
        JsonArray g = new JsonArray();
        g.add(geometry);
        file.add("minecraft:geometry", g);
        return file.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Opaque, with a few transparent rectangles. */
    private static byte[] png(SplittableRandom r, int w, int h) {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                im.setRGB(x, y, 0xff808080);
            }
        }
        for (int k = 0; k < 6; k++) {
            int x0 = r.nextInt(w);
            int y0 = r.nextInt(h);
            int x1 = Math.min(w, x0 + 1 + r.nextInt(12));
            int y1 = Math.min(h, y0 + 1 + r.nextInt(12));
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    im.setRGB(x, y, 0);
                }
            }
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(im, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Each seed's regions (shell and whole gun): the files' SHA-256 and the work counted, or the kind of refusal (its
     * message is not kept: messages print numbers, which Java prints differently from one release to another).
     */
    static List<String> outcomes(int seeds) {
        GunSpec spec = spec();
        List<String> out = new ArrayList<>();
        for (int seed = 1; seed <= seeds; seed++) {
            GunInputs in = gun(seed);
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                String line;
                RegionWork work = RegionWork.unpaused();
                try {
                    RegionGenerator.Bins b = RegionGenerator.generate(in, spec, cover, "1.2.0", work);
                    line = RegionParityTest.sha256(b.main()) + " " + (b.lod() == null ? "-" : RegionParityTest.sha256(
                            b.lod())) + " " + (b.mags() == null ? "-" : RegionParityTest.sha256(b.mags()));
                } catch (BadModelException e) {
                    line = "refused: " + e.getClass().getSimpleName();
                }
                line += " work " + work.done();
                out.add(seed + " " + cover.key() + " " + line);
            }
        }
        return out;
    }
}
