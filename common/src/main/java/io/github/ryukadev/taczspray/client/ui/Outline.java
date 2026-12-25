package io.github.ryukadev.taczspray.client.ui;

/**
 * A gun as a light shape, made of the picture its pack has for an inventory slot: the empty edges cut off, the colours
 * gone, a little of the light and dark kept.
 *
 * @param pixels alpha in the highest byte, the three others alike
 */
public record Outline(int width, int height, int[] pixels) {
    private static final int DARKEST = 190;
    private static final int RANGE = 50;

    /**
     * @param pixels alpha in the highest byte, then blue, green and red, as the game keeps a picture
     * @param most   the widest and highest it may be: a larger one is made half as large until it is not
     * @throws IllegalArgumentException for a picture with nothing in it
     */
    public static Outline of(int[] pixels, int width, int height, int most) {
        int x0 = width;
        int y0 = height;
        int x1 = 0;
        int y1 = 0;
        double brightest = 1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = pixels[y * width + x];
                if (p >>> 24 != 0) {
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x + 1);
                    y1 = Math.max(y1, y + 1);
                    brightest = Math.max(brightest, light(p));
                }
            }
        }
        if (x1 <= x0) {
            throw new IllegalArgumentException("nothing in it");
        }
        int w = x1 - x0;
        int h = y1 - y0;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = pixels[(y0 + y) * width + x0 + x];
                int grey = (int) (DARKEST + RANGE * light(p) / brightest);
                out[y * w + x] = p & 0xFF000000 | grey << 16 | grey << 8 | grey;
            }
        }
        Outline made = new Outline(w, h, out);
        while (Math.max(made.width, made.height) > most) {
            made = made.half();
        }
        return made;
    }

    private static double light(int p) {
        return 0.3 * (p & 0xFF) + 0.59 * (p >> 8 & 0xFF) + 0.11 * (p >> 16 & 0xFF);
    }

    /** Each pixel of four, by how much of them there is. */
    private Outline half() {
        int w = (width + 1) / 2;
        int h = (height + 1) / 2;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int alpha = 0;
                int grey = 0;
                for (int i = 0; i < 4; i++) {
                    int px = x * 2 + i % 2;
                    int py = y * 2 + i / 2;
                    if (px < width && py < height) {
                        int p = pixels[py * width + px];
                        alpha += p >>> 24;
                        grey += (p >>> 24) * (p & 0xFF);
                    }
                }
                int g = alpha == 0 ? 0 : grey / alpha;
                out[y * w + x] = alpha / 4 << 24 | g << 16 | g << 8 | g;
            }
        }
        return new Outline(w, h, out);
    }
}
