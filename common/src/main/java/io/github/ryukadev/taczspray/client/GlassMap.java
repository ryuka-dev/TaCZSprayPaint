package io.github.ryukadev.taczspray.client;

/**
 * Where on a texture there is glass, to be asked of each face of a model as it is drawn: a face that takes none of
 * the glass texels is left out of the glass pass, which is then only the few faces that are glass and not the whole
 * gun again.
 *
 * <p>Kept as how many glass texels lie above and to the left of each place, so that any rectangle is answered by
 * four look-ups. Counted on the texture before it was drawn up: finer than a face's corners is not needed.
 */
public final class GlassMap {
    private final int width;
    private final int height;
    /** {@code (width + 1) * (height + 1)}: the glass texels in the rectangle from the corner to each place. */
    private final int[] before;

    /**
     * @param glass the glass layer, ARGB row by row, {@code width * times} wide: glass wherever its alpha is not 0
     * @param width the texture's width before it was drawn up
     * @param times how many times it was drawn up
     */
    public GlassMap(int[] glass, int width, int times) {
        if (width < 1 || times < 1 || glass.length % (width * times) != 0
                || (glass.length / (width * times)) % times != 0) {
            throw new IllegalArgumentException("a glass layer of " + glass.length + " texels is not " + width
                    + " wide drawn up " + times + " times");
        }
        this.width = width;
        this.height = glass.length / (width * times) / times;
        this.before = new int[(width + 1) * (height + 1)];
        int drawn = width * times;
        for (int y = 0; y < height; y++) {
            int row = 0;
            for (int x = 0; x < width; x++) {
                boolean any = false;
                for (int j = 0; j < times && !any; j++) {
                    for (int i = 0; i < times && !any; i++) {
                        any = glass[(y * times + j) * drawn + x * times + i] >>> 24 != 0;
                    }
                }
                row += any ? 1 : 0;
                before[(y + 1) * (width + 1) + x + 1] = before[y * (width + 1) + x + 1] + row;
            }
        }
    }

    /**
     * Whether any glass lies in a rectangle of the texture, given by two opposite corners in any order, each as a
     * fraction of the texture's width and height (as a model's faces name places on it). A rectangle with no area
     * is the texel it lies in.
     */
    public boolean any(float u0, float v0, float u1, float v1) {
        if (!(Float.isFinite(u0) && Float.isFinite(v0) && Float.isFinite(u1) && Float.isFinite(v1))) {
            return false;
        }
        // a hair inside its edges: a face that ends on a texel's edge does not take the texel beyond it
        float eps = 1e-4f;
        int x0 = clamp((int) Math.floor(Math.min(u0, u1) * width + eps), width - 1);
        int x1 = clamp((int) Math.ceil(Math.max(u0, u1) * width - eps) - 1, width - 1);
        int y0 = clamp((int) Math.floor(Math.min(v0, v1) * height + eps), height - 1);
        int y1 = clamp((int) Math.ceil(Math.max(v0, v1) * height - eps) - 1, height - 1);
        x1 = Math.max(x0, x1);
        y1 = Math.max(y0, y1);
        int w = width + 1;
        return before[(y1 + 1) * w + x1 + 1] - before[y0 * w + x1 + 1] - before[(y1 + 1) * w + x0]
                + before[y0 * w + x0] > 0;
    }

    private static int clamp(int v, int most) {
        return Math.max(0, Math.min(most, v));
    }
}
