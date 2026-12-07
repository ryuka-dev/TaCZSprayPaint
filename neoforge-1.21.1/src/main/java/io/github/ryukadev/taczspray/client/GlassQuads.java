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
    /** x, y, z, u, v, normal x, y, z. */
    private static final int FLOATS = 8;
    /** A corner put together piece by piece is whole once it has all six pieces. */
    private static final int PLACE = 1;
    private static final int COLOUR = 2;
    private static final int UV = 4;
    private static final int OVERLAY = 8;
    private static final int LIGHT = 16;
    private static final int NORMAL = 32;
    private static final int WHOLE = PLACE | COLOUR | UV | OVERLAY | LIGHT | NORMAL;

    private VertexConsumer out;
    private GlassMap map;
    private final float[] corners = new float[CORNERS * FLOATS];
    private final int[] colours = new int[CORNERS];
    private final int[] overlays = new int[CORNERS];
    private final int[] lights = new int[CORNERS];
    private int count;
    // one corner being put together piece by piece (addVertex, setColor, setUv, ...)
    private final float[] one = new float[FLOATS];
    private int oneColour;
    private int oneOverlay;
    private int oneLight;
    private int has;

    /** Starts on a gun: what follows goes to {@code to}, chosen by {@code glass}. */
    GlassQuads into(VertexConsumer to, GlassMap glass) {
        out = to;
        map = glass;
        count = 0;
        has = 0;
        return this;
    }

    @Override
    public void addVertex(float x, float y, float z, int colour, float u, float v, int overlay, int light, float nx,
                          float ny, float nz) {
        int at = count * FLOATS;
        corners[at] = x;
        corners[at + 1] = y;
        corners[at + 2] = z;
        corners[at + 3] = u;
        corners[at + 4] = v;
        corners[at + 5] = nx;
        corners[at + 6] = ny;
        corners[at + 7] = nz;
        colours[count] = colour;
        overlays[count] = overlay;
        lights[count] = light;
        if (++count == CORNERS) {
            count = 0;
            face();
        }
    }

    private void face() {
        float u0 = corners[3];
        float u1 = u0;
        float v0 = corners[4];
        float v1 = v0;
        for (int i = 1; i < CORNERS; i++) {
            float u = corners[i * FLOATS + 3];
            float v = corners[i * FLOATS + 4];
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
            out.addVertex(corners[at], corners[at + 1], corners[at + 2], colours[i], corners[at + 3],
                    corners[at + 4], overlays[i], lights[i], corners[at + 5], corners[at + 6], corners[at + 7]);
        }
    }

    private VertexConsumer piece(int which) {
        has |= which;
        if (has == WHOLE) {
            has = 0;
            addVertex(one[0], one[1], one[2], oneColour, one[3], one[4], oneOverlay, oneLight, one[5], one[6],
                    one[7]);
        }
        return this;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        // a corner begun before the last was whole: the last is dropped, as a buffer would refuse it
        has = 0;
        one[0] = x;
        one[1] = y;
        one[2] = z;
        return piece(PLACE);
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        oneColour = (alpha & 0xFF) << 24 | (red & 0xFF) << 16 | (green & 0xFF) << 8 | (blue & 0xFF);
        return piece(COLOUR);
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        one[3] = u;
        one[4] = v;
        return piece(UV);
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        oneOverlay = u & 0xFFFF | (v & 0xFFFF) << 16;
        return piece(OVERLAY);
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        oneLight = u & 0xFFFF | (v & 0xFFFF) << 16;
        return piece(LIGHT);
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        one[5] = x;
        one[6] = y;
        one[7] = z;
        return piece(NORMAL);
    }
}
