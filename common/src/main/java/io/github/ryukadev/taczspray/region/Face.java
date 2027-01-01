package io.github.ryukadev.taczspray.region;

/**
 * One face of a gun's model: its four corners (in the order TaCZ's {@code BedrockPolygon} has them) in the model's
 * space, and its rectangle on the texture. Corner 1 is (u1, v1); from it {@code ea} runs to corner 0 (u towards u2)
 * and {@code eb} to corner 2 (v towards v2). Every number is as the shipped regions' generator computed it.
 *
 * @param index where it is in {@link ModelFaces#load}'s list
 * @param bone  the bone it belongs to
 * @param v     the four corners, x y z each
 * @param n     the unit normal ({@code ea x eb}, divided by its length unless that is 0)
 * @param d     {@code n . v[1]}: the plane is {@code n . p = d}
 * @param la    the length of {@code ea}
 * @param lb    the length of {@code eb}
 */
public record Face(int index, String bone, double[][] v, double[] ea, double[] eb, double[] n, double d, double la,
                   double lb, double u1, double v1, double u2, double v2) {

    static Face of(int index, String bone, double[][] v, double u1, double v1, double u2, double v2) {
        double[] ea = minus(v[0], v[1]);
        double[] eb = minus(v[2], v[1]);
        double[] n = Blas.cross3(ea, eb);
        double length = Blas.norm3(n);
        if (length == 0.0) {
            length = 1;
        }
        n = new double[]{n[0] / length, n[1] / length, n[2] / length};
        return new Face(index, bone, v, ea, eb, n, Blas.dot3(n, v[1]), Blas.norm3(ea), Blas.norm3(eb), u1, v1, u2, v2);
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    /** The point at {@code (a, b)}: {@code v[1] + a ea + b eb}. */
    public double[] point(double a, double b) {
        double[] p = new double[3];
        for (int i = 0; i < 3; i++) {
            p[i] = (v[1][i] + a * ea[i]) + b * eb[i];
        }
        return p;
    }

    /** {@link #point} into {@code out}. */
    public void point(double a, double b, double[] out) {
        for (int i = 0; i < 3; i++) {
            out[i] = (v[1][i] + a * ea[i]) + b * eb[i];
        }
    }

    /**
     * {@link #params} by {@code solver}, which then holds them ({@link Gelsd32#a()}, {@link Gelsd32#b()}): nothing
     * allocated.
     */
    public void params(double[] p, Gelsd32 solver) {
        solver.solve(ea, eb, p[0] - v[1][0], p[1] - v[1][1], p[2] - v[1][2]);
    }

    /**
     * Where {@code p} is on this face, as {a, b} with {@link #point}: least squares, for a point off the plane too.
     *
     * @throws Gelsd32.OutsideCopiedPath (a {@link BadModelException}) for numbers the least squares the shipped regions
     *                                    took would treat otherwise
     */
    public double[] params(double[] p) {
        return Gelsd32.solve(ea, eb, minus(p, v[1]));
    }

    /** {x0, y0, x1, y1}: the texture rectangle, the smaller of each pair first. */
    public double[] uvRect() {
        return new double[]{u2 < u1 ? u2 : u1, v2 < v1 ? v2 : v1, u2 > u1 ? u2 : u1, v2 > v1 ? v2 : v1};
    }
}
