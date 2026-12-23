package io.github.ryukadev.taczspray.region;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Small made-up guns of a made-up gun pack, for tests: a model of bars, each its own bone, laid out one by one. */
final class PackGuns {
    private PackGuns() {
    }

    /** A gun pack's files in memory, by {@code <namespace>:<path>}. */
    static final class Pack implements GunInputs.Files {
        final Map<String, byte[]> files = new TreeMap<>();
        final List<String> read = new ArrayList<>();

        Pack put(String at, String text) {
            files.put(at, text.getBytes(StandardCharsets.UTF_8));
            return this;
        }

        Pack put(String at, byte[] bytes) {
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
    static String model(String... bones) {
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
    static Pack gun(String name, String model) {
        return new Pack().put("pack:display/guns/" + name + "_display.json", "{\"model\": \"pack:gun/" + name
                        + "_geo\", \"texture\": \"pack:gun/uv/" + name + "\"}")
                .put("pack:geo_models/gun/" + name + "_geo.json", model)
                .put("pack:textures/gun/uv/" + name + ".png", png(256, 0xff808080));
    }

    static PackGun read(Pack pack, String name) {
        return PackGun.read("pack:" + name, "pack:" + name + "_display", pack);
    }

    static byte[] png(int side, int argb) {
        return png(side, 0, side, argb);
    }

    /** Of that colour from one row up to another, clear elsewhere. */
    static byte[] png(int side, int from, int to, int argb) {
        BufferedImage im = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        for (int y = from; y < to; y++) {
            for (int x = 0; x < side; x++) {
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
