package io.github.ryukadev.taczspray.region;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Which pixels of a gun's texture are drawn at all (alpha above nought): what the region generator reads of the
 * texture, nothing of its colours.
 *
 * @param opaque row by row, {@code width} to a row
 */
public record TextureAlpha(int width, int height, boolean[] opaque) {
    /** As large a texture as is read: past this the image is refused before it is decoded. */
    public static final int MAX_SIDE = 8192;

    public TextureAlpha {
        if (width <= 0 || height <= 0 || opaque.length != width * height) {
            throw new IllegalArgumentException("a " + width + " by " + height + " mask of " + opaque.length);
        }
    }

    public boolean at(int x, int y) {
        return opaque[y * width + x];
    }

    /**
     * @throws BadModelException when the bytes are no image, or one larger than {@link #MAX_SIDE} either way
     */
    public static TextureAlpha read(byte[] png) {
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new BadModelException("the texture is no image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > MAX_SIDE || h > MAX_SIDE) {
                    throw new BadModelException("the texture is " + w + " by " + h);
                }
                BufferedImage image = reader.read(0);
                boolean[] opaque = new boolean[w * h];
                int[] row = new int[w];
                for (int y = 0; y < h; y++) {
                    image.getRGB(0, y, w, 1, row, 0, w);
                    for (int x = 0; x < w; x++) {
                        opaque[y * w + x] = (row[x] >>> 24) != 0;
                    }
                }
                return new TextureAlpha(w, h, opaque);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof BadModelException b) {
                throw b;
            }
            throw new BadModelException("the texture cannot be read: " + e, e);
        }
    }
}
