package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * How a gun's texture is laid out on its models, as two digests: one of the near model, one of the far model when the
 * gun has one. Each is of the size of its texture (in pixels, and as the model file gives it) and the rectangle on the
 * texture of every face of every cube, in the order of the file. A picture painted on a gun's texture lands where it
 * was painted on any gun whose near digest is the same, whatever the colours of its texture or where its cubes are;
 * on one whose digest differs it may land in the wrong places. The same holds of a picture painted on the far texture
 * and the far digest.
 *
 * <p>The two are kept apart because they are two textures, and two facts: a gun pack or a resource pack may change,
 * add or take away a gun's far model and leave the near one as it was (TaCZ's own releases have), and then only what
 * was painted on the far texture no longer lands where it was painted.
 *
 * <p>Faces are read as {@link ModelFaces} reads them for TaCZ: a face with nothing in its place, or with no width or
 * no height on the texture, is not one. Bone names are not part of the key.
 */
public final class LayoutKey {
    /** Changes whenever what the key covers changes: keys of another version are never equal to these. */
    public static final int VERSION = 2;

    /**
     * A gun's two digests: {@code far} null when the gun has no far model (or no far texture to go with it).
     */
    public record Keys(String near, @Nullable String far) {
        public Keys {
            java.util.Objects.requireNonNull(near, "near");
        }
    }

    private LayoutKey() {
    }

    /**
     * The key of a gun's files: its model and texture, and its far model and texture when it has both.
     *
     * @throws BadModelException when a model or texture does not read
     */
    public static Keys of(GunInputs in) {
        int[] size = TextureAlpha.size(in.texture());
        JsonObject far = in.farGeometry();
        int[] farSize = far == null ? null : TextureAlpha.size(in.farTexture());
        return of(in.geometry(), size[0], size[1], far, farSize == null ? 0 : farSize[0],
                farSize == null ? 0 : farSize[1]);
    }

    /**
     * The key of a model file and the size of its texture, as the files are; the far model's with it, when there is
     * one (null for none).
     *
     * @throws BadModelException when a model does not read
     */
    public static Keys ofFiles(byte[] model, int width, int height, @Nullable byte[] farModel, int farWidth,
                                 int farHeight) {
        RegionWork work = RegionWork.unpaused();
        JsonObject far = farModel == null || GunInputs.passedOverFar(farModel, work) ? null
                : GunInputs.geometry(farModel, "the far model", work);
        return of(GunInputs.geometry(model, "the model", work), width, height, far, farWidth, farHeight);
    }

    /** The key of parsed geometries: {@code far} null when the gun has no far model. */
    static Keys of(JsonObject geometry, int width, int height, @Nullable JsonObject far, int farWidth,
                   int farHeight) {
        return new Keys(digest("near", geometry, width, height),
                far == null ? null : digest("far", far, farWidth, farHeight));
    }

    private static String digest(String which, JsonObject geometry, int width, int height) {
        Text s = new Text();
        s.append("taczspray layout ").append(VERSION).append(' ').append(which).append('\n');
        model(s, which, geometry, width, height);
        return s.digest();
    }

    /** The canonical text, fed to the digest as it goes rather than held whole: a model has up to some 10^5 faces. */
    private static final class Text {
        private final StringBuilder pending = new StringBuilder();
        private final MessageDigest digest;

        Text() {
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        Text append(Object o) {
            pending.append(o);
            return this;
        }

        Text append(char c) {
            pending.append(c);
            if (c == '\n' && pending.length() >= 8192) {
                flush();
            }
            return this;
        }

        private void flush() {
            digest.update(pending.toString().getBytes(StandardCharsets.UTF_8));
            pending.setLength(0);
        }

        String digest() {
            flush();
            return HexFormat.of().formatHex(digest.digest());
        }
    }

    private static void model(Text s, String which, JsonObject geometry, int width, int height) {
        JsonElement d = geometry.get("description");
        if (d == null || !d.isJsonObject()) {
            throw new BadModelException("the model has no description");
        }
        JsonObject description = d.getAsJsonObject();
        s.append(which).append(' ').append(width).append(' ').append(height).append(' ')
                .append(number(description, "texture_width")).append(' ')
                .append(number(description, "texture_height")).append('\n');
        for (JsonObject bone : ModelFaces.bones(geometry)) {
            String name = ModelFaces.name(bone);
            com.google.gson.JsonArray cubes = ModelFaces.array(bone, "cubes");
            if (cubes == null) {
                continue;
            }
            for (JsonElement c : cubes) {
                if (!c.isJsonObject()) {
                    throw new BadModelException(name + "'s cube is not an object");
                }
                JsonElement uvs = c.getAsJsonObject().get("uv");
                if (uvs == null || !uvs.isJsonObject()) {
                    throw new BadModelException(name + " has box UV, which is not supported");
                }
                JsonObject uv = uvs.getAsJsonObject();
                s.append("cube\n");
                for (int p = 0; p < ModelFaces.POLYGON_UV.length; p++) {
                    JsonElement f = uv.get(ModelFaces.POLYGON_UV[p]);
                    if (ModelFaces.falsy(f)) {
                        continue;
                    }
                    if (!f.isJsonObject()) {
                        throw new BadModelException(name + "'s face " + ModelFaces.POLYGON_UV[p] + " is not an object");
                    }
                    JsonObject fuv = f.getAsJsonObject();
                    if (ModelFaces.noWidth(fuv, name)) {
                        continue;
                    }
                    double[] size = ModelFaces.pair(fuv, "uv_size");
                    double[] at = ModelFaces.pair(fuv, "uv");
                    s.append(p).append(' ').append(at[0]).append(' ').append(at[1]).append(' ').append(size[0])
                            .append(' ').append(size[1]).append('\n');
                }
            }
        }
    }

    /**
     * A number of the description as a double prints it, {@code none} when it has none, or else the value as JSON: the
     * generator reads none but the texture width, so whatever TaCZ takes for these is no reason to refuse a gun here.
     */
    private static String number(JsonObject description, String key) {
        JsonElement e = description.get(key);
        if (e == null) {
            return "none";
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
            return Double.toString(e.getAsDouble());
        }
        return "json " + e;
    }
}
