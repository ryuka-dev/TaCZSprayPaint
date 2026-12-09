package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Shape;

import java.util.List;

/**
 * A shape's cubes as the quads that draw them, worked out once: where each corner is in the gun's model as TaCZ draws
 * it, where it is on the texture's frame, and which way each quad faces.
 *
 * <p>Places are those of the model as drawn: x as the model file has it, y downwards from the top of the model
 * ({@value #TOP} model units up), z along the gun, in model units. A cube turned in the file is turned as TaCZ turns
 * one: about its pivot, by its z, then y, then x angle, the turns applied in that order to the cube as drawn. The
 * corners and faces of a cube go round as TaCZ's own cubes' do, so that the same sides of them are seen.
 *
 * <p>The texture is laid on the faces from the model's origin along the axes, a cube turned or not as it would lie
 * unturned: on a face across x, along z and y; across y, along x and z; across z, along x and y. The texture's top is
 * toward the higher y, and x runs as Blockbench shows it. A face is cut where the texture's frame ends, so that each
 * piece takes the frame once: two cubes whose faces meet in one plane take the very same pixels there. A frame one
 * pixel wide, or high, is the same however far it is laid that way, and is not cut that way.
 */
public final class ShapeMesh {
    /** The model's height: its files count y upwards from the ground, the drawn model downwards from here. */
    public static final float TOP = 24f;
    /** At most this many quads to a finish's shapes, together. */
    public static final int MAX_QUADS = 4096;
    /** A piece thinner than this, in pixels of the texture, is left out: it is where a cut fell on an edge. */
    private static final double THINNEST = 1e-6;

    /** x, y, z of each corner, four to a quad, in model units as drawn. */
    public final float[] corners;
    /** u, v of each corner on the frame, 0 to 1. */
    public final float[] uv;
    /** x, y, z of the way each quad faces, as drawn. */
    public final float[] facing;
    public final int quads;

    private ShapeMesh(float[] corners, float[] uv, float[] facing, int quads) {
        this.corners = corners;
        this.uv = uv;
        this.facing = facing;
        this.quads = quads;
    }

    /**
     * The corners of a face of a cube, as TaCZ's cubes have them: by which of the cube's two ends each is at, across
     * x, y and z of the drawn model (0 the low end, 1 the high one), four corners to a face; and which way it faces.
     * DOWN, UP, WEST, NORTH, EAST, SOUTH.
     */
    private static final int[][][] FACES = {
            {{1, 0, 1}, {0, 0, 1}, {0, 0, 0}, {1, 0, 0}},
            {{1, 1, 0}, {0, 1, 0}, {0, 1, 1}, {1, 1, 1}},
            {{0, 0, 0}, {0, 0, 1}, {0, 1, 1}, {0, 1, 0}},
            {{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}},
            {{1, 0, 1}, {1, 0, 0}, {1, 1, 0}, {1, 1, 1}},
            {{0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}}};
    private static final int[][] FACING = {{0, -1, 0}, {0, 1, 0}, {-1, 0, 0}, {0, 0, -1}, {1, 0, 0}, {0, 0, 1}};
    /** The axes across each face along which the texture runs, as {u, v}: 0 x, 1 y, 2 z. */
    private static final int[][] ALONG = {{0, 2}, {0, 2}, {2, 1}, {0, 1}, {2, 1}, {0, 1}};

    /**
     * A shape's cubes as quads.
     *
     * @param unitsPerPixel how many model units one of the texture's pixels spans, each way
     * @param frameWidth    the texture's frame, in pixels
     * @throws IllegalArgumentException when they come to more than {@code room} quads
     */
    public static ShapeMesh of(List<Shape.Cube> cubes, double unitsPerPixel, int frameWidth, int frameHeight, int room) {
        int quads = count(cubes, unitsPerPixel, frameWidth, frameHeight);
        if (quads > room) {
            throw new IllegalArgumentException("cut where the texture's frames end, its faces come to " + quads
                    + " pieces, more than " + room);
        }
        float[] corners = new float[quads * 12];
        float[] uv = new float[quads * 8];
        float[] facing = new float[quads * 3];
        int[] at = new int[1];
        for (Shape.Cube c : cubes) {
            cube(c, unitsPerPixel, frameWidth, frameHeight, corners, uv, facing, at);
        }
        return new ShapeMesh(corners, uv, facing, quads);
    }

    /** How many quads the cubes come to, cut where the frames end. */
    public static int count(List<Shape.Cube> cubes, double unitsPerPixel, int frameWidth, int frameHeight) {
        long n = 0;
        for (Shape.Cube c : cubes) {
            double[][] box = box(c);
            for (int f = 0; f < 6; f++) {
                n += pieces(range(box, ALONG[f][0], unitsPerPixel), frameWidth)
                        * pieces(range(box, ALONG[f][1], unitsPerPixel), frameHeight);
                if (n > Integer.MAX_VALUE / 2) {
                    return Integer.MAX_VALUE / 2;
                }
            }
        }
        return (int) n;
    }

    /**
     * How a finish's shapes fit the {@value #MAX_QUADS} quads they have together, laid out as a client lays them: in
     * the order {@code "shapes"} lists them, each drawn when its quads fit in what the ones before it left, and not
     * drawn when they do not.
     *
     * @param frame each shape's texture's frame, {width, height}; null where that is not known here (a texture of the
     *              game's on a server), which counts the fewest quads its cubes can come to, uncut
     * @return each shape's quads, or -1 for one that is not drawn for want of room
     */
    public static int[] fit(List<Shape> shapes, java.util.function.Function<Shape, int[]> frame) {
        int[] out = new int[shapes.size()];
        int room = MAX_QUADS;
        for (int i = 0; i < out.length; i++) {
            Shape shape = shapes.get(i);
            int[] size = frame.apply(shape);
            int quads = size == null ? count(shape.cubes(), shape.unitsPerPixel(), 1, 1)
                    : count(shape.cubes(), shape.unitsPerPixel(), size[0], size[1]);
            if (quads > room) {
                out[i] = -1;
            } else {
                out[i] = quads;
                room -= quads;
            }
        }
        return out;
    }

    /** The cube as the file has it, inflated: {{low x, y, z}, {high x, y, z}}, y upwards. */
    private static double[][] box(Shape.Cube c) {
        double i = c.inflate();
        return new double[][]{{c.ox() - i, c.oy() - i, c.oz() - i},
                {c.ox() + c.sx() + i, c.oy() + c.sy() + i, c.oz() + c.sz() + i}};
    }

    /**
     * Where a face lies along one of its axes on the texture, in pixels, from the model's origin: {from, to}. Along
     * x it runs as Blockbench shows x, the file's turned about; along y the texture's top is toward the higher y.
     */
    private static double[] range(double[][] box, int axis, double unitsPerPixel) {
        double a = texel(box[0][axis], axis, unitsPerPixel);
        double b = texel(box[1][axis], axis, unitsPerPixel);
        return new double[]{Math.min(a, b), Math.max(a, b)};
    }

    /** A place along an axis of the file as a place along the texture, in pixels. */
    private static double texel(double at, int axis, double unitsPerPixel) {
        return (axis == 2 ? at : -at) / unitsPerPixel;
    }

    private static long pieces(double[] range, int frame) {
        if (frame == 1) {
            return 1;
        }
        long n = 0;
        long first = (long) Math.floor(range[0] / frame);
        long last = (long) Math.ceil(range[1] / frame) - 1;
        for (long k = first; k <= last; k++) {
            if (Math.min(range[1], (k + 1) * (double) frame) - Math.max(range[0], k * (double) frame) >= THINNEST) {
                n++;
            }
        }
        return n;
    }

    private static void cube(Shape.Cube c, double unitsPerPixel, int fw, int fh, float[] corners, float[] uv,
                             float[] facing, int[] at) {
        double[][] box = box(c);
        double[] pivot = drawn(c.px(), c.py(), c.pz());
        double[] turn = {Math.toRadians(c.rx()), Math.toRadians(c.ry()), Math.toRadians(c.rz())};
        for (int f = 0; f < 6; f++) {
            int ua = ALONG[f][0];
            int va = ALONG[f][1];
            double[] us = range(box, ua, unitsPerPixel);
            double[] vs = range(box, va, unitsPerPixel);
            double[] normal = {FACING[f][0], FACING[f][1], FACING[f][2]};
            if (c.turned()) {
                normal = turned(normal, turn);
            }
            for (double[] u : cuts(us, fw)) {
                for (double[] v : cuts(vs, fh)) {
                    int q = at[0]++;
                    for (int k = 0; k < 4; k++) {
                        int[] end = FACES[f][k];
                        // the corner of the whole face this piece's corner stands for, in the file's terms
                        double[] file = new double[3];
                        for (int axis = 0; axis < 3; axis++) {
                            // the drawn model's low end along y is the file's high end
                            int fileEnd = axis == 1 ? 1 - end[axis] : end[axis];
                            file[axis] = box[fileEnd][axis];
                        }
                        // where along each texture axis this corner is: the piece's low or high end, as the face's
                        file[ua] = place(file[ua], box, ua, u, unitsPerPixel);
                        file[va] = place(file[va], box, va, v, unitsPerPixel);
                        double[] d = drawn(file[0], file[1], file[2]);
                        if (c.turned()) {
                            double[] off = turned(new double[]{d[0] - pivot[0], d[1] - pivot[1], d[2] - pivot[2]},
                                    turn);
                            d = new double[]{pivot[0] + off[0], pivot[1] + off[1], pivot[2] + off[2]};
                        }
                        corners[q * 12 + k * 3] = (float) d[0];
                        corners[q * 12 + k * 3 + 1] = (float) d[1];
                        corners[q * 12 + k * 3 + 2] = (float) d[2];
                        uv[q * 8 + k * 2] = (float) frameAt(texel(file[ua], ua, unitsPerPixel), u, fw);
                        uv[q * 8 + k * 2 + 1] = (float) frameAt(texel(file[va], va, unitsPerPixel), v, fh);
                    }
                    facing[q * 3] = (float) normal[0];
                    facing[q * 3 + 1] = (float) normal[1];
                    facing[q * 3 + 2] = (float) normal[2];
                }
            }
        }
    }

    /**
     * A corner of a face moved to the piece's end along one texture axis: the end its texture place is at, the low
     * one where the face's corner is at the face's low end on the texture.
     *
     * @param piece {from, to, frame} on the texture, in pixels
     */
    private static double place(double fileAt, double[][] box, int axis, double[] piece, double unitsPerPixel) {
        double t = texel(fileAt, axis, unitsPerPixel);
        double other = texel(fileAt == box[0][axis] ? box[1][axis] : box[0][axis], axis, unitsPerPixel);
        double to = t <= other ? piece[0] : piece[1];
        return (axis == 2 ? to : -to) * unitsPerPixel;
    }

    /** Where on the frame a place on the texture is, 0 to 1, in the piece that holds it. */
    private static double frameAt(double texel, double[] piece, int frame) {
        if (frame == 1) {
            return 0.5;
        }
        return (texel - piece[2] * frame) / frame;
    }

    /** A range on the texture cut where frames end: {from, to, which frame}, each. */
    private static double[][] cuts(double[] range, int frame) {
        if (frame == 1) {
            return new double[][]{{range[0], range[1], 0}};
        }
        long first = (long) Math.floor(range[0] / frame);
        long last = (long) Math.ceil(range[1] / frame) - 1;
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (long k = first; k <= last; k++) {
            double from = Math.max(range[0], k * (double) frame);
            double to = Math.min(range[1], (k + 1) * (double) frame);
            if (to - from >= THINNEST) {
                out.add(new double[]{from, to, k});
            }
        }
        return out.toArray(new double[0][]);
    }

    /** A place in the file as one in the model as drawn. */
    private static double[] drawn(double x, double y, double z) {
        return new double[]{x, TOP - y, z};
    }

    /** Turned by x, then y, then z: what TaCZ's turns about z, y and x, one after another, do to a corner. */
    private static double[] turned(double[] p, double[] turn) {
        double x = p[0];
        double y = p[1];
        double z = p[2];
        double c = Math.cos(turn[0]);
        double s = Math.sin(turn[0]);
        double y1 = y * c - z * s;
        double z1 = y * s + z * c;
        y = y1;
        z = z1;
        c = Math.cos(turn[1]);
        s = Math.sin(turn[1]);
        double x1 = x * c + z * s;
        z1 = -x * s + z * c;
        x = x1;
        z = z1;
        c = Math.cos(turn[2]);
        s = Math.sin(turn[2]);
        x1 = x * c - y * s;
        y1 = x * s + y * c;
        return new double[]{x1, y1, z};
    }
}
