package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.WritableRaster;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Image files are read as the numbers in them, whatever kind of PNG an editor or an optimiser wrote. */
class ImagesTest {
    private static int[] read(Path file) throws IOException {
        return Images.argb(Images.read(file, (w, h) -> {
        }));
    }

    @Test
    void aGreyscaleFileKeepsItsGreys(@TempDir Path dir) throws IOException {
        BufferedImage grey = new BufferedImage(3, 1, BufferedImage.TYPE_BYTE_GRAY);
        grey.getRaster().setSamples(0, 0, 3, 1, 0, new int[]{0, 128, 255});
        Path file = dir.resolve("grey.png");
        ImageIO.write(grey, "png", file.toFile());
        // asked for colours, Java hands back 188 for the 128 in the file
        assertArrayEquals(new int[]{0xFF000000, 0xFF808080, 0xFFFFFFFF}, read(file));

        BufferedImage deep = new BufferedImage(2, 1, BufferedImage.TYPE_USHORT_GRAY);
        deep.getRaster().setSamples(0, 0, 2, 1, 0, new int[]{0x8080, 0xFFFF});
        ImageIO.write(deep, "png", file.toFile());
        assertArrayEquals(new int[]{0xFF808080, 0xFFFFFFFF}, read(file));
    }

    @Test
    void aGreyscaleFileWithSeeThroughPixelsKeepsBoth(@TempDir Path dir) throws IOException {
        ColorModel model = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_GRAY), true, false,
                Transparency.TRANSLUCENT, DataBuffer.TYPE_BYTE);
        WritableRaster raster = model.createCompatibleWritableRaster(2, 1);
        raster.setPixel(0, 0, new int[]{128, 255});
        raster.setPixel(1, 0, new int[]{200, 0});
        Path file = dir.resolve("grey.png");
        ImageIO.write(new BufferedImage(model, raster, false, null), "png", file.toFile());
        assertArrayEquals(new int[]{0xFF808080, 0x00C8C8C8}, read(file));
    }

    @Test
    void colourFilesReadAsBefore(@TempDir Path dir) throws IOException {
        BufferedImage colour = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        colour.setRGB(0, 0, 0xFF2060C0);
        colour.setRGB(1, 0, 0x80808080);
        Path file = dir.resolve("colour.png");
        ImageIO.write(colour, "png", file.toFile());
        assertArrayEquals(new int[]{0xFF2060C0, 0x80808080}, read(file));

        BufferedImage indexed = new BufferedImage(2, 1, BufferedImage.TYPE_BYTE_INDEXED);
        indexed.setRGB(0, 0, 0xFF808080);
        indexed.setRGB(1, 0, 0xFFFF0000);
        ImageIO.write(indexed, "png", file.toFile());
        // whatever colours of its table it took for them
        assertArrayEquals(new int[]{indexed.getRGB(0, 0), indexed.getRGB(1, 0)}, read(file));
    }

    @Test
    void theSizeIsAskedBeforeAnythingIsDecoded(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("large.png");
        ImageIO.write(new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB), "png", file.toFile());
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> Images.read(file,
                (w, h) -> {
                    throw new IllegalArgumentException(w + "x" + h);
                }));
        assertEquals("64x32", refused.getMessage());
        Files.writeString(file, "not an image");
        assertThrows(IllegalArgumentException.class, () -> Images.read(file, (w, h) -> {
        }));
    }
}
