package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Small made-up guns of a made-up gun pack, for tests: a model of bars, each its own bone, laid out one by one. */
public final class PackGuns {
    private PackGuns() {
    }

    /** A gun pack's files in memory, by {@code <namespace>:<path>}. */
    public static final class Pack implements GunInputs.Files {
        public final Map<String, byte[]> files = Collections.synchronizedMap(new TreeMap<>());
        final List<String> read = Collections.synchronizedList(new ArrayList<>());
        /** What is thrown for a path instead of its file; null for the file. */
        public volatile Function<String, RuntimeException> fault = path -> null;

        public Pack put(String at, String text) {
            files.put(at, text.getBytes(StandardCharsets.UTF_8));
            return this;
        }

        public Pack put(String at, byte[] bytes) {
            files.put(at, bytes);
            return this;
        }

        @Override
        @Nullable
        public byte[] pack(String path, int maxBytes) {
            return pack(GunInputs.NAMESPACE, path, maxBytes);
        }

        @Override
        @Nullable
        public byte[] pack(String namespace, String path, int maxBytes) {
            RuntimeException wrong = fault.apply(path);
            if (wrong != null) {
                throw wrong;
            }
            read.add(namespace + ":" + path);
            return files.get(namespace + ":" + path);
        }

        @Override
        @Nullable
        public byte[] internalAnimation(String name, int maxBytes) {
            return files.get("internal:" + name);
        }
    }

    /** Bones, each a bar of its own on the texture: {@code name parent length} (no parent as {@code -}, 0 for no cube). */
    public static String model(String... bones) {
        StringBuilder out = new StringBuilder("{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{"
                + "\"description\": {\"texture_width\": 64, \"texture_height\": 64}, \"bones\": [");
        for (int i = 0; i < bones.length; i++) {
            String[] b = bones[i].split(" ");
            int length = Integer.parseInt(b[2]);
            out.append(i == 0 ? "" : ", ").append("{\"name\": \"").append(b[0]).append("\"");
            if (!b[1].equals("-")) {
                out.append(", \"parent\": \"").append(b[1]).append("\"");
            }
            if (length > 0) {
                String side = "{\"uv\": [0, " + i * 4 + "], \"uv_size\": [" + length + ", 4]}";
                out.append(", \"cubes\": [{\"origin\": [0, ").append(i * 6).append(", 0], \"size\": [").append(length)
                        .append(", 4, 1], \"uv\": {\"north\": ").append(side).append(", \"south\": ").append(side)
                        .append("}}]");
            }
            out.append("}");
        }
        return out.append("]}]}").toString();
    }

    /** A gun of {@code pack}'s with this model, and a texture that is opaque all over, four pixels to a unit. */
    public static Pack gun(String name, String model) {
        return new Pack().put("pack:display/guns/" + name + "_display.json", "{\"model\": \"pack:gun/" + name
                        + "_geo\", \"texture\": \"pack:gun/uv/" + name + "\"}")
                .put("pack:geo_models/gun/" + name + "_geo.json", model)
                .put("pack:textures/gun/uv/" + name + ".png", png(256, 0xff808080));
    }

    /** A model's faces as a region is worked out from them. */
    public static List<Face> faces(String model) {
        JsonObject geometry = JsonParser.parseString(model).getAsJsonObject().getAsJsonArray("minecraft:geometry")
                .get(0).getAsJsonObject();
        return ModelFaces.load(BoxUv.perFace(geometry, RegionWork.unpaused()));
    }

    static PackGun read(Pack pack, String name) {
        return PackGun.read("pack:" + name, "pack:" + name + "_display", pack);
    }

    /** A square texture, all of that colour. */
    public static byte[] png(int side, int argb) {
        return png(side, 0, side, argb);
    }

    /** Of that colour from one row up to another, clear elsewhere. */
    static byte[] png(int side, int from, int to, int argb) {
        return png(new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB), from, to, argb);
    }

    static byte[] oblong(int width, int height, int argb) {
        return png(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), 0, height, argb);
    }

    private static byte[] png(BufferedImage im, int from, int to, int argb) {
        for (int y = from; y < to; y++) {
            for (int x = 0; x < im.getWidth(); x++) {
                im.setRGB(x, y, argb);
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
}
