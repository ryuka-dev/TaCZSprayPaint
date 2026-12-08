package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Node;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The picture a finish is shown by where finishes are drawn from: icon.png or icon.gif of its folder. */
class IconTest {
    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    /** Index 0 see-through, 1 red, 2 blue. */
    private static final IndexColorModel PALETTE = new IndexColorModel(2, 4, new byte[]{0, (byte) 255, 0, 0},
            new byte[]{0, 0, 0, 0}, new byte[]{0, 0, (byte) 255, 0}, 0);

    /** A frame of a GIF: a patch of one palette colour at a place. */
    private record Patch(int left, int top, int width, int height, int colour, int hundredths, String disposal) {
    }

    private static void gif(Path file, int size, List<Patch> patches) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(Files.newOutputStream(file))) {
            writer.setOutput(out);
            IIOMetadata stream = writer.getDefaultStreamMetadata(null);
            IIOMetadataNode root = (IIOMetadataNode) stream.getAsTree(stream.getNativeMetadataFormatName());
            IIOMetadataNode screen = child(root, "LogicalScreenDescriptor");
            screen.setAttribute("logicalScreenWidth", Integer.toString(size));
            screen.setAttribute("logicalScreenHeight", Integer.toString(size));
            stream.setFromTree(stream.getNativeMetadataFormatName(), root);
            writer.prepareWriteSequence(stream);
            for (Patch p : patches) {
                BufferedImage image = new BufferedImage(p.width(), p.height(), BufferedImage.TYPE_BYTE_INDEXED,
                        PALETTE);
                for (int y = 0; y < p.height(); y++) {
                    for (int x = 0; x < p.width(); x++) {
                        image.getRaster().setSample(x, y, 0, p.colour());
                    }
                }
                IIOMetadata meta = writer.getDefaultImageMetadata(new ImageTypeSpecifier(image), null);
                IIOMetadataNode tree = (IIOMetadataNode) meta.getAsTree(meta.getNativeMetadataFormatName());
                IIOMetadataNode descriptor = child(tree, "ImageDescriptor");
                descriptor.setAttribute("imageLeftPosition", Integer.toString(p.left()));
                descriptor.setAttribute("imageTopPosition", Integer.toString(p.top()));
                descriptor.setAttribute("imageWidth", Integer.toString(p.width()));
                descriptor.setAttribute("imageHeight", Integer.toString(p.height()));
                descriptor.setAttribute("interlaceFlag", "FALSE");
                IIOMetadataNode control = child(tree, "GraphicControlExtension");
                control.setAttribute("disposalMethod", p.disposal());
                control.setAttribute("userInputFlag", "FALSE");
                control.setAttribute("transparentColorFlag", "TRUE");
                control.setAttribute("transparentColorIndex", "0");
                control.setAttribute("delayTime", Integer.toString(p.hundredths()));
                meta.setFromTree(meta.getNativeMetadataFormatName(), tree);
                writer.writeToSequence(new IIOImage(image, null, meta), null);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(name)) {
                return (IIOMetadataNode) n;
            }
        }
        IIOMetadataNode made = new IIOMetadataNode(name);
        root.appendChild(made);
        return made;
    }

    private static void png(Path file, int width, int height, int argb) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, x == 0 && y == 0 ? 0 : argb);
            }
        }
        ImageIO.write(image, "png", file.toFile());
    }

    @Test
    void aFolderWithoutAnIconHasNone(@TempDir Path dir) throws IOException {
        assertNull(Icon.read(dir));
    }

    @Test
    void aStillIconIsItsPixelsSeeThroughOnesKept(@TempDir Path dir) throws IOException {
        png(dir.resolve("icon.png"), 32, 32, RED);
        Icon icon = Icon.read(dir);
        assertEquals(32, icon.size());
        assertEquals(1, icon.frames().size());
        assertEquals(0, icon.frames().get(0)[0] >>> 24);
        assertEquals(RED, icon.frames().get(0)[1]);
        assertEquals(0, icon.frameAt(123456));
        assertEquals(4 * 32 * 32, icon.bytes());
    }

    @Test
    void aMovingIconsFramesAreEachTheWholePictureAsItShows(@TempDir Path dir) throws IOException {
        // red all over; then a blue patch laid on it, taken off again after; then a patch that clears its place
        gif(dir.resolve("icon.gif"), 16, List.of(new Patch(0, 0, 16, 16, 1, 10, "doNotDispose"),
                new Patch(4, 4, 8, 8, 2, 20, "restoreToPrevious"),
                new Patch(0, 0, 4, 4, 2, 0, "restoreToBackgroundColor"),
                new Patch(8, 8, 4, 4, 2, 1, "none")));
        Icon icon = Icon.read(dir);
        assertEquals(16, icon.size());
        assertEquals(4, icon.frames().size());
        assertEquals(RED, icon.frames().get(0)[5 * 16 + 5]);
        assertEquals(BLUE, icon.frames().get(1)[5 * 16 + 5]);
        assertEquals(RED, icon.frames().get(1)[0]);
        // the patch of the frame before is gone again, this frame's is there
        assertEquals(RED, icon.frames().get(2)[5 * 16 + 5]);
        assertEquals(BLUE, icon.frames().get(2)[0]);
        // and where that one was is cleared
        assertEquals(0, icon.frames().get(3)[0]);
        assertEquals(BLUE, icon.frames().get(3)[9 * 16 + 9]);
        // a frame that says no time is given a tenth of a second, one that says too little the least there is
        assertEquals(List.of(100, 200, 100, Icon.MIN_MILLIS), java.util.Arrays.stream(icon.millis()).boxed().toList());
        assertEquals(0, icon.frameAt(99));
        assertEquals(1, icon.frameAt(100));
        assertEquals(2, icon.frameAt(300));
        assertEquals(3, icon.frameAt(400));
        assertEquals(0, icon.frameAt(icon.loopMillis()));
    }

    @Test
    void anIconThatIsNotOneIsRefusedInWordsAnOwnerCanActOn(@TempDir Path dir) throws IOException {
        Path a = Files.createDirectory(dir.resolve("a"));
        png(a.resolve("icon.png"), 32, 16, RED);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(a)).getMessage()
                .contains("icon.png: it is 32 by 16; an icon is square, 16 to 64"));
        Path b = Files.createDirectory(dir.resolve("b"));
        png(b.resolve("icon.png"), 128, 128, RED);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(b)).getMessage().contains("square"));
        Path c = Files.createDirectory(dir.resolve("c"));
        png(c.resolve("icon.png"), 16, 16, RED);
        gif(c.resolve("icon.gif"), 16, List.of(new Patch(0, 0, 16, 16, 1, 10, "none")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(c)).getMessage()
                .contains("a finish has one icon"));
        Path d = Files.createDirectory(dir.resolve("d"));
        Files.writeString(d.resolve("icon.gif"), "not a picture at all");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(d)).getMessage()
                .startsWith("icon.gif"));
        // a PNG under the other name
        Path e = Files.createDirectory(dir.resolve("e"));
        png(e.resolve("icon.gif"), 16, 16, RED);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(e)).getMessage()
                .contains("not a GIF image"));
    }

    @Test
    void aMovingIconHasOnlySoManyFramesAndPixels(@TempDir Path dir) throws IOException {
        Path a = Files.createDirectory(dir.resolve("a"));
        gif(a.resolve("icon.gif"), 64, java.util.Collections.nCopies(17, new Patch(0, 0, 64, 64, 1, 10, "none")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(a)).getMessage()
                .contains("17 frames at 64 pixels a side: at most 16"));
        Path b = Files.createDirectory(dir.resolve("b"));
        gif(b.resolve("icon.gif"), 16, java.util.Collections.nCopies(33, new Patch(0, 0, 16, 16, 1, 10, "none")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(b)).getMessage()
                .contains("at most 32"));
        Path c = Files.createDirectory(dir.resolve("c"));
        gif(c.resolve("icon.gif"), 16, List.of(new Patch(0, 0, 16, 16, 1, 10, "none"),
                new Patch(12, 12, 8, 8, 2, 10, "none")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Icon.read(c)).getMessage()
                .contains("frame 2 does not lie within the picture"));
        assertThrows(IllegalArgumentException.class, () -> new Icon(16, List.of(new int[256]), new int[]{10}));
        assertThrows(IllegalArgumentException.class, () -> new Icon(16, List.of(new int[255]), new int[]{100}));
    }
}
