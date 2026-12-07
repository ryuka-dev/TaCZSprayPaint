package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Passes on only the faces of a model that take glass texels. A gun is drawn into this a second time for its glass;
 * nearly all of its faces have none, and are left out here rather than sent to be drawn as nothing and sorted with
 * the rest.
 *
 * <p>Faces come as four corners one after another, as TaCZ's models send them. Each is kept until its fourth corner
 * is in, then passed on whole or dropped.
 */
final class GlassQuads implements VertexConsumer {
    private static final int CORNERS = 4;
    /** x, y, z, red, green, blue, alpha, u, v, normal x, y, z. */
    private static final int FLOATS = 12;

    private VertexConsumer out;
    private GlassMap map;
    private final float[] corners = new float[CORNERS * FLOATS];
    private final int[] overlays = new int[CORNERS];
    private final int[] lights = new int[CORNERS];
    private int count;
    // one corner being put together the long way (vertex, color, uv, ..., endVertex)
    private final float[] one = new float[FLOATS];
    private int oneOverlay;
    private int oneLight;

    /** Starts on a gun: what follows goes to {@code to}, chosen by {@code glass}. */
    GlassQuads into(VertexConsumer to, GlassMap glass) {
        out = to;
        map = glass;
        count = 0;
        return this;
    }

    @Override
    public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v,
                       int overlay, int light, float nx, float ny, float nz) {
        int at = count * FLOATS;
        corners[at] = x;
        corners[at + 1] = y;
        corners[at + 2] = z;
        corners[at + 3] = red;
        corners[at + 4] = green;
        corners[at + 5] = blue;
        corners[at + 6] = alpha;
        corners[at + 7] = u;
        corners[at + 8] = v;
        corners[at + 9] = nx;
        corners[at + 10] = ny;
        corners[at + 11] = nz;
        overlays[count] = overlay;
        lights[count] = light;
        if (++count == CORNERS) {
            count = 0;
            face();
        }
    }

    private void face() {
        float u0 = corners[7];
        float u1 = u0;
        float v0 = corners[8];
        float v1 = v0;
        for (int i = 1; i < CORNERS; i++) {
            float u = corners[i * FLOATS + 7];
            float v = corners[i * FLOATS + 8];
            u0 = Math.min(u0, u);
            u1 = Math.max(u1, u);
            v0 = Math.min(v0, v);
            v1 = Math.max(v1, v);
        }
        if (!map.any(u0, v0, u1, v1)) {
            return;
        }
        for (int i = 0; i < CORNERS; i++) {
            int at = i * FLOATS;
            out.vertex(corners[at], corners[at + 1], corners[at + 2], corners[at + 3], corners[at + 4],
                    corners[at + 5], corners[at + 6], corners[at + 7], corners[at + 8], overlays[i], lights[i],
                    corners[at + 9], corners[at + 10], corners[at + 11]);
        }
    }

    @Override
    public VertexConsumer vertex(double x, double y, double z) {
        one[0] = (float) x;
        one[1] = (float) y;
        one[2] = (float) z;
        return this;
    }

    @Override
    public VertexConsumer color(int red, int green, int blue, int alpha) {
        one[3] = red / 255f;
        one[4] = green / 255f;
        one[5] = blue / 255f;
        one[6] = alpha / 255f;
        return this;
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        one[7] = u;
        one[8] = v;
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        oneOverlay = u & 0xFFFF | (v & 0xFFFF) << 16;
        return this;
    }

    @Override
    public VertexConsumer uv2(int u, int v) {
        oneLight = u & 0xFFFF | (v & 0xFFFF) << 16;
        return this;
    }

    @Override
    public VertexConsumer normal(float x, float y, float z) {
        one[9] = x;
        one[10] = y;
        one[11] = z;
        return this;
    }

    @Override
    public void endVertex() {
        vertex(one[0], one[1], one[2], one[3], one[4], one[5], one[6], one[7], one[8], oneOverlay, oneLight, one[9],
                one[10], one[11]);
    }

    @Override
    public void defaultColor(int red, int green, int blue, int alpha) {
        // a gun's parts say their colour corner by corner
    }

    @Override
    public void unsetDefaultColor() {
    }
}
