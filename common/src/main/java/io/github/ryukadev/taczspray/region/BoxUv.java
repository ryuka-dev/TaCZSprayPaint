package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;

/**
 * Box UV written out as a rectangle for each face: a cube whose {@code uv} is one point has its six faces laid out
 * from there by the cube's size, as TaCZ's {@code BedrockCubeBox} lays them, and {@link ModelFaces} reads a rectangle
 * for each face only. The default gun pack has no such cube, so the regions of its guns never come through here.
 */
final class BoxUv {
    private BoxUv() {
    }

    /**
     * The geometry with every cube's {@code uv} an object of faces, written into the geometry given; a cube that has
     * one already is left as it is.
     *
     * @throws BadModelException when a cube with box UV has no corner or size to lay it out by, or they come to more
     *                           faces than a model may have: told as they are written, each being some seven JSON
     *                           values and there being room for 32768 such cubes
     */
    static JsonObject perFace(JsonObject geometry, RegionWork work) {
        int cubes = 0;
        int written = 0;
        for (JsonObject bone : ModelFaces.bones(geometry)) {
            JsonArray all = ModelFaces.array(bone, "cubes");
            if (all == null) {
                continue;
            }
            for (JsonElement c : all) {
                if (++cubes > ModelFaces.MAX_CUBES) {
                    throw new BadModelException("the model has more than " + ModelFaces.MAX_CUBES + " cubes");
                }
                work.add(RegionWork.Kind.CUBE, 1);
                if (!c.isJsonObject()) {
                    throw new BadModelException(ModelFaces.name(bone) + "'s cube is not an object");
                }
                JsonObject cube = c.getAsJsonObject();
                JsonElement uv = cube.get("uv");
                if (uv != null && uv.isJsonArray()) {
                    JsonObject faces = faces(cube, uv.getAsJsonArray(), mirrored(bone, cube), ModelFaces.name(bone));
                    written += faces.size();
                    if (written > ModelFaces.MAX_FACES) {
                        throw new BadModelException("the model has more than " + ModelFaces.MAX_FACES + " faces");
                    }
                    cube.add("uv", faces);
                }
            }
        }
        return geometry;
    }

    /** The cube's own {@code mirror} when it says true or false, else its bone's ({@code GeometryModelNew.deco}). */
    private static boolean mirrored(JsonObject bone, JsonObject cube) {
        Boolean own = bool(cube.get("mirror"));
        if (own != null) {
            return own;
        }
        Boolean bones = bool(bone.get("mirror"));
        return bones != null && bones;
    }

    @Nullable
    private static Boolean bool(@Nullable JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : null;
    }

    private static JsonObject faces(JsonObject cube, JsonArray corner, boolean mirror, String bone) {
        JsonElement size = cube.get("size");
        if (corner.size() < 2 || size == null || !size.isJsonArray() || size.getAsJsonArray().size() < 3) {
            throw new BadModelException(bone + "'s cube has box UV without a corner or a size");
        }
        double u = ModelFaces.number(corner.get(0), "uv");
        double v = ModelFaces.number(corner.get(1), "uv");
        // whole pixels: TaCZ drops the fraction, and a side shorter than one has no width on the texture
        int dx = whole(size.getAsJsonArray().get(0));
        int dy = whole(size.getAsJsonArray().get(1));
        int dz = whole(size.getAsJsonArray().get(2));
        JsonObject out = new JsonObject();
        // mirrored, the cube's x is turned about: each face is the other way round, and the two sides change places
        face(out, "up", u + dz, v, dx, dz, mirror);
        face(out, "down", u + dz + dx, v + dz, dx, -dz, mirror);
        face(out, mirror ? "west" : "east", u, v + dz, dz, dy, mirror);
        face(out, "north", u + dz, v + dz, dx, dy, mirror);
        face(out, mirror ? "east" : "west", u + dz + dx, v + dz, dz, dy, mirror);
        face(out, "south", u + dz + dx + dz, v + dz, dx, dy, mirror);
        return out;
    }

    private static int whole(JsonElement e) {
        return (int) (float) ModelFaces.number(e, "size");
    }

    private static void face(JsonObject out, String key, double u, double v, int width, int height, boolean mirror) {
        if (width == 0 || height == 0) {
            return;
        }
        JsonObject f = new JsonObject();
        f.add("uv", pair(mirror ? u + width : u, v));
        f.add("uv_size", pair(mirror ? -width : width, height));
        out.add(key, f);
    }

    private static JsonArray pair(double a, double b) {
        JsonArray out = new JsonArray(2);
        out.add(a);
        out.add(b);
        return out;
    }
}
