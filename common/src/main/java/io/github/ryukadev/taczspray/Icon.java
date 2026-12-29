package io.github.ryukadev.taczspray;

import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/**
 * The small picture a finish is shown by where finishes are drawn from (the reveal's reel, the case's ten): the
 * {@code icon.png} or {@code icon.gif} of its folder. Square, {@value #MIN_SIZE} to {@value #MAX_SIZE} pixels a side,
 * drawn as the game draws its textures; a GIF plays in a loop.
 *
 * @param size   its side, in pixels
 * @param frames each frame whole, {@code 0xAARRGGBB} row by row; one for a still picture
 * @param millis how long each frame shows
 */
public record Icon(int size, List<int[]> frames, int[] millis) {
    public static final String PNG = "icon.png";
    public static final String GIF = "icon.gif";
    public static final int MIN_SIZE = 16;
    public static final int MAX_SIZE = 64;
    public static final int MAX_FRAMES = 32;
    /** All frames together: 64 by 64 may have 16 of them, 32 by 32 all 32. */
    public static final int MAX_PIXELS = 65536;
    /** No frame is shown for less: quicker is a flicker, and a file may say 0. */
    public static final int MIN_MILLIS = 40;
    public static final int MAX_MILLIS = 60_000;
    /** What a frame that says no time is given, as browsers give it. */
    private static final int DEFAULT_MILLIS = 100;
    /** No icon file is larger than this: 65536 pixels do not need more. */
    private static final long MAX_FILE = 1 << 20;

    public Icon {
        if (size < MIN_SIZE || size > MAX_SIZE) {
            throw new IllegalArgumentException("an icon is square, " + MIN_SIZE + " to " + MAX_SIZE
                    + " pixels a side");
        }
        if (frames.isEmpty() || frames.size() > MAX_FRAMES || frames.size() != millis.length) {
            throw new IllegalArgumentException("an icon has 1 to " + MAX_FRAMES + " frames");
        }
        if ((long) frames.size() * size * size > MAX_PIXELS) {
            throw new IllegalArgumentException("an icon's frames have at most " + MAX_PIXELS + " pixels together: "
                    + MAX_PIXELS / (size * size) + " frames at " + size + " pixels a side");
        }
        List<int[]> copy = new ArrayList<>();
        for (int[] frame : frames) {
            if (frame.length != size * size) {
                throw new IllegalArgumentException("every frame of an icon is as large as the icon");
            }
            copy.add(frame.clone());
        }
        frames = List.copyOf(copy);
        millis = millis.clone();
        for (int m : millis) {
            if (m < MIN_MILLIS || m > MAX_MILLIS) {
                throw new IllegalArgumentException("a frame of an icon shows for " + MIN_MILLIS + " to " + MAX_MILLIS
                        + " milliseconds");
            }
        }
    }

    /** Whether {@code o} is this icon: the same frames, each for as long. */
    boolean sameAs(@Nullable Icon o) {
        if (o == null || size != o.size || !Arrays.equals(millis, o.millis) || frames.size() != o.frames.size()) {
            return false;
        }
        for (int i = 0; i < frames.size(); i++) {
            if (!Arrays.equals(frames.get(i), o.frames.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** A still picture. */
    public Icon(int size, int[] argb) {
        this(size, List.of(argb), new int[]{DEFAULT_MILLIS});
    }

    /** How many bytes its pixels are, as they are sent. */
    public long bytes() {
        return 4L * frames.size() * size * size;
    }

    /** How long one round of it takes. */
    public long loopMillis() {
        long sum = 0;
        for (int m : millis) {
            sum += m;
        }
        return sum;
    }

    /** Which frame shows at a moment of a clock that runs on. */
    public int frameAt(long nowMillis) {
        if (frames.size() == 1) {
            return 0;
        }
        long at = Math.floorMod(nowMillis, loopMillis());
        for (int i = 0; i < millis.length; i++) {
            at -= millis[i];
            if (at < 0) {
                return i;
            }
        }
        return millis.length - 1;
    }

    /**
     * A finish folder's icon; null when it has none.
     *
     * @throws IllegalArgumentException when it has both files, or the one it has is no icon
     */
    @Nullable
    public static Icon read(Path folder) throws IOException {
        Path png = folder.resolve(PNG);
        Path gif = folder.resolve(GIF);
        boolean still = Files.isRegularFile(png);
        boolean moving = Files.isRegularFile(gif);
        if (still && moving) {
            throw new IllegalArgumentException("both " + PNG + " and " + GIF + ": a finish has one icon");
        }
        if (!still && !moving) {
            return null;
        }
        Path file = still ? png : gif;
        if (Files.size(file) > MAX_FILE) {
            throw new IllegalArgumentException(file.getFileName() + " is larger than " + (MAX_FILE >> 10) + " KiB");
        }
        byte[] bytes = Files.readAllBytes(file);
        try {
            return still ? png(bytes) : gif(bytes);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(file.getFileName() + ": " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            // the image library's own complaints about a broken file, of whatever kind
            throw new IllegalArgumentException(file.getFileName() + " could not be read as an image: " + e, e);
        }
    }

    static Icon png(byte[] file) throws IOException {
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            ImageReader reader = reader(in, "png");
            try {
                reader.setInput(in, true, true);
                int size = side(reader.getWidth(0), reader.getHeight(0));
                return new Icon(size, Images.argb(reader.read(0)));
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * A GIF's frames, each as it shows: a GIF's own frames may be patches laid over what was shown before, and are
     * put together here.
     */
    static Icon gif(byte[] file) throws IOException {
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            ImageReader reader = reader(in, "gif");
            try {
                reader.setInput(in, false, false);
                int size = screen(reader);
                int count = reader.getNumImages(true);
                if (count < 1 || count > MAX_FRAMES || (long) count * size * size > MAX_PIXELS) {
                    throw new IllegalArgumentException(count + " frames at " + size + " pixels a side: at most "
                            + Math.min(MAX_FRAMES, MAX_PIXELS / (size * size)));
                }
                int[] canvas = new int[size * size];
                List<int[]> frames = new ArrayList<>();
                int[] millis = new int[count];
                for (int i = 0; i < count; i++) {
                    int w = reader.getWidth(i);
                    int h = reader.getHeight(i);
                    Node tree = reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                    Node descriptor = child(tree, "ImageDescriptor");
                    Node control = child(tree, "GraphicControlExtension");
                    int left = descriptor == null ? 0 : number(descriptor, "imageLeftPosition");
                    int top = descriptor == null ? 0 : number(descriptor, "imageTopPosition");
                    if (w < 1 || h < 1 || left < 0 || top < 0 || left + w > size || top + h > size) {
                        throw new IllegalArgumentException("frame " + (i + 1) + " does not lie within the picture");
                    }
                    String disposal = control == null ? "none" : text(control, "disposalMethod");
                    int delay = control == null ? 0 : number(control, "delayTime") * 10;
                    millis[i] = Math.min(MAX_MILLIS, delay <= 0 ? DEFAULT_MILLIS : Math.max(MIN_MILLIS, delay));
                    int[] before = "restoreToPrevious".equals(disposal) ? canvas.clone() : null;
                    BufferedImage image = reader.read(i);
                    int[] patch = image.getRGB(0, 0, w, h, null, 0, w);
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            int c = patch[y * w + x];
                            if (c >>> 24 != 0) {
                                canvas[(top + y) * size + left + x] = c | 0xFF000000;
                            }
                        }
                    }
                    frames.add(canvas.clone());
                    if (before != null) {
                        canvas = before;
                    } else if ("restoreToBackgroundColor".equals(disposal)) {
                        for (int y = 0; y < h; y++) {
                            java.util.Arrays.fill(canvas, (top + y) * size + left, (top + y) * size + left + w, 0);
                        }
                    }
                }
                return new Icon(size, frames, millis);
            } finally {
                reader.dispose();
            }
        }
    }

    private static ImageReader reader(ImageInputStream in, String format) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
        while (readers.hasNext()) {
            ImageReader reader = readers.next();
            if (reader.getFormatName().equalsIgnoreCase(format)) {
                return reader;
            }
            reader.dispose();
        }
        throw new IllegalArgumentException("not a " + format.toUpperCase(java.util.Locale.ROOT) + " image");
    }

    /** The side of the whole picture a GIF's frames are laid on. */
    private static int screen(ImageReader reader) throws IOException {
        IIOMetadata stream = reader.getStreamMetadata();
        Node descriptor = stream == null ? null
                : child(stream.getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
        if (descriptor == null) {
            throw new IllegalArgumentException("the GIF does not say how large it is");
        }
        return side(number(descriptor, "logicalScreenWidth"), number(descriptor, "logicalScreenHeight"));
    }

    private static int side(int width, int height) {
        if (width != height || width < MIN_SIZE || width > MAX_SIZE) {
            throw new IllegalArgumentException("it is " + width + " by " + height + "; an icon is square, "
                    + MIN_SIZE + " to " + MAX_SIZE + " pixels a side");
        }
        return width;
    }

    @Nullable
    private static Node child(Node tree, String name) {
        for (Node n = tree.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(name)) {
                return n;
            }
        }
        return null;
    }

    private static String text(Node node, String attribute) {
        NamedNodeMap attributes = node.getAttributes();
        Node value = attributes == null ? null : attributes.getNamedItem(attribute);
        return value == null ? "" : value.getNodeValue();
    }

    private static int number(Node node, String attribute) {
        try {
            return Integer.parseInt(text(node, attribute));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** As an input stream reads it: for a file that is not on a disk. */
    static Icon read(InputStream in, boolean gif) throws IOException {
        byte[] bytes = in.readNBytes((int) MAX_FILE + 1);
        if (bytes.length > MAX_FILE) {
            throw new IllegalArgumentException("an icon's file is at most " + (MAX_FILE >> 10) + " KiB");
        }
        return gif ? gif(bytes) : png(bytes);
    }
}
