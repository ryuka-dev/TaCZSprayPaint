package io.github.ryukadev.taczspray;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

/** Reading image files a player or a server owner made: nothing is decoded before its size is known to be wanted. */
final class Images {
    private Images() {
    }

    /** Says whether an image of this width and height may be decoded; throws when it may not. */
    interface SizeCheck {
        void check(int width, int height);
    }

    /**
     * The image, its size checked from its header before any pixel is decoded (a small file can claim a huge one).
     *
     * @throws IllegalArgumentException when the file is no image, or {@code size} refuses it
     */
    static BufferedImage read(Path file, SizeCheck size) throws IOException {
        // through a stream and kept in memory: the file may be one inside the mod's jar, and callers have seen to
        // its size
        try (InputStream bytes = Files.newInputStream(file);
             ImageInputStream in = new MemoryCacheImageInputStream(bytes)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException(file.getFileName() + " is not a PNG image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                size.check(reader.getWidth(0), reader.getHeight(0));
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * The pixels as the file has them, ARGB row by row. A greyscale file is taken by its numbers: asked for colours,
     * Java converts its greys as though they were linear light and hands back brighter ones than the game and an
     * image editor show for the same file.
     */
    static int[] argb(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        ColorModel model = image.getColorModel();
        if (model instanceof IndexColorModel || model.getColorSpace().getType() != ColorSpace.TYPE_GRAY) {
            return image.getRGB(0, 0, w, h, null, 0, w);
        }
        Raster raster = image.getRaster();
        boolean alpha = model.hasAlpha() && raster.getNumBands() > 1;
        int greyMax = (1 << model.getComponentSize(0)) - 1;
        int alphaMax = alpha ? (1 << model.getComponentSize(1)) - 1 : 1;
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int g = (raster.getSample(x, y, 0) * 255 + greyMax / 2) / greyMax;
                int a = alpha ? (raster.getSample(x, y, 1) * 255 + alphaMax / 2) / alphaMax : 255;
                argb[y * w + x] = a << 24 | g << 16 | g << 8 | g;
            }
        }
        return argb;
    }
}
