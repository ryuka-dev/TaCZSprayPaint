package io.github.ryukadev.taczspray.region;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Which pixels of a gun's PNG texture are drawn at all: what the region generator reads of the texture, nothing of its
 * colours. The generator took a pixel as drawn when its alpha after Pillow's {@code convert("RGBA")} was above nought,
 * and this reads the file itself to give the same answer for every PNG Pillow reads alike:
 * <ul>
 *     <li>with an alpha channel, the alpha above nought; of 16 bits, its high byte above nought (Pillow keeps only
 *     the high byte)</li>
 *     <li>with a palette, the index's entry in {@code tRNS} above nought, an index past it being opaque</li>
 *     <li>grey or RGB with {@code tRNS}, transparent where the pixel as Pillow holds it (grey scaled to 8 bits, grey of
 *     16 bits clipped at 255, RGB of 16 bits by its high bytes) equals the {@code tRNS} value's low byte; the last
 *     {@code tRNS} counts, wherever it is</li>
 * </ul>
 * It decodes row by row, so memory is the mask and two rows.
 *
 * <p>Stricter than Pillow, on purpose (each is a broken file, refused the same way every time): rows missing from the
 * image data (Pillow leaves whole missing rows transparent), a wrong checksum on any chunk (Pillow checks those before
 * the image data), a second header, image data split by another chunk. Laxer in one: text and other ancillary chunks
 * are skipped unread, where Pillow refuses a compressed text chunk past its own limit.
 *
 * @param opaque row by row, {@code width} to a row
 */
public record TextureAlpha(int width, int height, boolean[] opaque) {
    /**
     * As large a texture as is read, either way: four times the default gun packs' largest (1024), and above it the
     * mask alone would be past 16 MB. Checked on the file's header, before anything is decoded.
     */
    public static final int MAX_SIDE = 4096;
    /** As large a file as is read: the default packs' largest texture is under 400 KB. */
    public static final int MAX_BYTES = 32 << 20;
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private static final int[][] ADAM7 = {{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4}, {0, 2, 2, 4},
            {1, 0, 2, 2}, {0, 1, 1, 2}};

    public TextureAlpha {
        if (width <= 0 || height <= 0 || opaque.length != width * height) {
            throw new IllegalArgumentException("a " + width + " by " + height + " mask of " + opaque.length);
        }
    }

    public boolean at(int x, int y) {
        return opaque[y * width + x];
    }

    /**
     * @throws BadModelException when the bytes are no PNG, a broken one, or one larger than {@link #MAX_SIDE} either
     *                           way or {@link #MAX_BYTES} long
     */
    public static TextureAlpha read(byte[] png) {
        return read(png, RegionWork.unpaused());
    }

    /**
     * The width and height a PNG's header gives, without decoding it: what the game sizes the texture by.
     *
     * @throws BadModelException when the bytes do not start as a PNG does, with its header
     */
    public static int[] size(byte[] png) {
        if (png.length < SIGNATURE.length + 25) {
            throw new BadModelException("the texture is no PNG");
        }
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (png[i] != SIGNATURE[i]) {
                throw new BadModelException("the texture is no PNG");
            }
        }
        int at = SIGNATURE.length;
        if (!new String(png, at + 4, 4, StandardCharsets.ISO_8859_1).equals("IHDR")) {
            throw new BadModelException("the texture does not start with its header");
        }
        Header h = Header.of(png, at + 8, (int) Math.min(u32(png, at), Integer.MAX_VALUE));
        return new int[]{h.width(), h.height()};
    }

    /**
     * {@link #read(byte[])}, its pixels counted as work.
     *
     * @throws RegionWork.TooMuch when decoding it would take more than a region may
     */
    public static TextureAlpha read(byte[] png, RegionWork work) {
        if (png.length > MAX_BYTES) {
            throw new BadModelException("the texture is " + png.length + " bytes, past " + MAX_BYTES);
        }
        if (png.length < SIGNATURE.length + 25) {
            throw new BadModelException("the texture is no PNG");
        }
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (png[i] != SIGNATURE[i]) {
                throw new BadModelException("the texture is no PNG");
            }
        }
        Header h = null;
        byte[] trns = null;
        int firstData = -1;
        boolean dataEnded = false;
        CRC32 crc = new CRC32();
        int at = SIGNATURE.length;
        while (at + 12 <= png.length) {
            long length = u32(png, at);
            String type = new String(png, at + 4, 4, StandardCharsets.ISO_8859_1);
            if (length > png.length - at - 12) {
                throw new BadModelException("the texture's " + type + " chunk runs past its end");
            }
            int len = (int) length;
            int body = at + 8;
            work.add(RegionWork.Kind.PNG, RegionWork.Kind.CHUNK + 4L + len);
            crc.reset();
            crc.update(png, at + 4, 4 + len);
            if (crc.getValue() != u32(png, body + len)) {
                throw new BadModelException("the texture's " + type + " chunk is damaged");
            }
            if (h == null) {
                if (!type.equals("IHDR")) {
                    throw new BadModelException("the texture does not start with its header");
                }
                h = Header.of(png, body, len);
            } else if (type.equals("IHDR")) {
                throw new BadModelException("the texture has a second header");
            } else if (type.equals("tRNS")) {
                trns = Arrays.copyOfRange(png, body, body + len);
            } else if (type.equals("IDAT")) {
                if (dataEnded) {
                    throw new BadModelException("the texture's image data is split by another chunk");
                }
                if (firstData < 0) {
                    firstData = at;
                }
            } else if (type.equals("IEND")) {
                break;
            }
            if (firstData >= 0 && !type.equals("IDAT")) {
                dataEnded = true;
            }
            at = body + len + 4;
        }
        if (h == null) {
            throw new BadModelException("the texture has no header");
        }
        if (firstData < 0) {
            throw new BadModelException("the texture has no image data");
        }
        Transparent rule = Transparent.of(h, trns);
        work.expect(RegionWork.Kind.DECODE, (long) h.width * h.height);
        work.add(RegionWork.Kind.CELL, (long) h.width * h.height);
        boolean[] opaque = new boolean[h.width * h.height];
        Inflater inflater = new Inflater();
        try (InputStream in = new InflaterInputStream(new ImageData(png, firstData, work), inflater)) {
            if (h.interlaced) {
                for (int[] p : ADAM7) {
                    int w = (h.width - p[0] + p[2] - 1) / p[2];
                    int rows = (h.height - p[1] + p[3] - 1) / p[3];
                    if (w > 0 && rows > 0) {
                        pass(in, h, rule, opaque, p[0], p[1], p[2], p[3], w, rows, work);
                    }
                }
            } else {
                pass(in, h, rule, opaque, 0, 0, 1, 1, h.width, h.height, work);
            }
        } catch (EOFException e) {
            throw new BadModelException("the texture's image data stops short", e);
        } catch (IOException e) {
            throw new BadModelException("the texture's image data is damaged: " + e.getMessage(), e);
        } finally {
            inflater.end();
        }
        return new TextureAlpha(h.width, h.height, opaque);
    }

    /**
     * The image data: the bodies of the run of {@code IDAT} chunks from {@code at} on, read in place (the chunks were
     * checked already). Each chunk moved to and each byte given out is counted as work: the inflating takes some
     * nanoseconds a byte of it, and a run of empty chunks or of empty blocks is still a run.
     */
    private static final class ImageData extends InputStream {
        /** {@link RegionWork.Kind#PNG}s for a byte inflated. */
        private static final int INFLATE = 4;
        private final byte[] png;
        private final RegionWork work;
        private int next;
        private int pos;
        private int end;

        ImageData(byte[] png, int at, RegionWork work) {
            this.png = png;
            this.next = at;
            this.work = work;
        }

        /** Moves to the next chunk with something in it; false past the run. */
        private boolean advance() {
            while (pos >= end) {
                if (next + 12 > png.length || !"IDAT".equals(new String(png, next + 4, 4, StandardCharsets.ISO_8859_1))) {
                    return false;
                }
                int len = (int) u32(png, next);
                work.add(RegionWork.Kind.PNG, RegionWork.Kind.CHUNK);
                pos = next + 8;
                end = pos + len;
                next = end + 4;
            }
            return true;
        }

        @Override
        public int read() {
            if (!advance()) {
                return -1;
            }
            work.add(RegionWork.Kind.PNG, INFLATE);
            return png[pos++] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (len == 0) {
                return 0;
            }
            if (!advance()) {
                return -1;
            }
            int n = Math.min(len, end - pos);
            work.add(RegionWork.Kind.PNG, (long) INFLATE * n);
            System.arraycopy(png, pos, b, off, n);
            pos += n;
            return n;
        }
    }

    /** One pass of rows, {@code w} pixels each, placed from (x0, y0) every (dx, dy). */
    private static void pass(InputStream in, Header h, Transparent rule, boolean[] opaque, int x0, int y0, int dx,
                             int dy, int w, int rows, RegionWork work) throws IOException {
        int bits = h.channels * h.depth;
        int rowBytes = (int) (((long) w * bits + 7) / 8);
        int step = Math.max(1, bits / 8);
        byte[] prev = new byte[rowBytes];
        byte[] row = new byte[rowBytes];
        for (int r = 0; r < rows; r++) {
            int filter = in.read();
            if (filter < 0) {
                throw new EOFException();
            }
            readFully(in, row);
            unfilter(filter, row, prev, step);
            int y = y0 + r * dy;
            for (int i = 0; i < w; i++) {
                opaque[y * h.width + x0 + i * dx] = rule.opaque(row, i);
            }
            work.add(RegionWork.Kind.DECODE, w);
            byte[] t = prev;
            prev = row;
            row = t;
        }
    }

    private static void unfilter(int filter, byte[] row, byte[] prev, int step) {
        switch (filter) {
            case 0 -> {
            }
            case 1 -> {
                for (int i = step; i < row.length; i++) {
                    row[i] += row[i - step];
                }
            }
            case 2 -> {
                for (int i = 0; i < row.length; i++) {
                    row[i] += prev[i];
                }
            }
            case 3 -> {
                for (int i = 0; i < row.length; i++) {
                    int left = i >= step ? row[i - step] & 0xff : 0;
                    row[i] += (byte) ((left + (prev[i] & 0xff)) >>> 1);
                }
            }
            case 4 -> {
                for (int i = 0; i < row.length; i++) {
                    int a = i >= step ? row[i - step] & 0xff : 0;
                    int b = prev[i] & 0xff;
                    int c = i >= step ? prev[i - step] & 0xff : 0;
                    int p = a + b - c;
                    int pa = Math.abs(p - a);
                    int pb = Math.abs(p - b);
                    int pc = Math.abs(p - c);
                    row[i] += (byte) (pa <= pb && pa <= pc ? a : pb <= pc ? b : c);
                }
            }
            default -> throw new BadModelException("the texture has a row of filter " + filter);
        }
    }

    private static void readFully(InputStream in, byte[] b) throws IOException {
        int n = 0;
        while (n < b.length) {
            int k = in.read(b, n, b.length - n);
            if (k < 0) {
                throw new EOFException();
            }
            n += k;
        }
    }

    private static long u32(byte[] b, int at) {
        return ((b[at] & 0xffL) << 24) | ((b[at + 1] & 0xffL) << 16) | ((b[at + 2] & 0xffL) << 8) | (b[at + 3] & 0xffL);
    }

    private record Header(int width, int height, int depth, int colour, int channels, boolean interlaced) {
        static Header of(byte[] b, int at, int len) {
            if (len != 13) {
                throw new BadModelException("the texture's header is " + len + " bytes");
            }
            long w = u32(b, at);
            long h = u32(b, at + 4);
            if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) {
                throw new BadModelException("the texture is " + w + " by " + h + "; at most " + MAX_SIDE + " a side");
            }
            int depth = b[at + 8] & 0xff;
            int colour = b[at + 9] & 0xff;
            int channels = switch (colour) {
                case 0, 3 -> 1;
                case 2 -> 3;
                case 4 -> 2;
                case 6 -> 4;
                default -> throw new BadModelException("the texture has colour type " + colour);
            };
            boolean depthOk = switch (colour) {
                case 0 -> depth == 1 || depth == 2 || depth == 4 || depth == 8 || depth == 16;
                case 3 -> depth == 1 || depth == 2 || depth == 4 || depth == 8;
                default -> depth == 8 || depth == 16;
            };
            if (!depthOk) {
                throw new BadModelException("the texture has colour type " + colour + " at " + depth + " bits");
            }
            if (b[at + 10] != 0 || b[at + 11] != 0 || (b[at + 12] & 0xff) > 1) {
                throw new BadModelException("the texture's compression, filter or interlace method is unknown");
            }
            return new Header((int) w, (int) h, depth, colour, channels, b[at + 12] == 1);
        }
    }

    /** Whether the i-th pixel of an unfiltered row is drawn, by the colour type's rule. */
    private interface Transparent {
        boolean opaque(byte[] row, int i);

        static Transparent of(Header h, byte[] trns) {
            int d = h.depth;
            switch (h.colour) {
                case 6, 4 -> {
                    int alpha = h.channels - 1;
                    // of 16 bits, the high byte: the first of the two
                    return d == 8 ? (row, i) -> row[i * h.channels + alpha] != 0
                            : (row, i) -> row[(i * h.channels + alpha) * 2] != 0;
                }
                case 3 -> {
                    byte[] t = trns == null ? new byte[0] : trns;
                    return (row, i) -> {
                        int index = sample(row, i, d);
                        return index >= t.length || t[index] != 0;
                    };
                }
                case 0 -> {
                    if (trns == null) {
                        return (row, i) -> true;
                    }
                    if (trns.length < 2) {
                        throw new BadModelException("the texture's tRNS is too short");
                    }
                    int key = trns[1] & 0xff;
                    int max = (1 << d) - 1;
                    return d == 16 ? (row, i) -> Math.min(sample(row, i, 16), 255) != key
                            : (row, i) -> sample(row, i, d) * 255 / max != key;
                }
                case 2 -> {
                    if (trns == null) {
                        return (row, i) -> true;
                    }
                    if (trns.length < 6) {
                        throw new BadModelException("the texture's tRNS is too short");
                    }
                    int r = trns[1] & 0xff;
                    int g = trns[3] & 0xff;
                    int b = trns[5] & 0xff;
                    int size = d / 8;   // of 16 bits, each channel's high byte
                    return (row, i) -> {
                        int at = i * 3 * size;
                        return (row[at] & 0xff) != r || (row[at + size] & 0xff) != g
                                || (row[at + 2 * size] & 0xff) != b;
                    };
                }
                default -> throw new IllegalStateException();
            }
        }

        /** The i-th sample of a single-channel row of {@code depth} bits. */
        private static int sample(byte[] row, int i, int depth) {
            if (depth == 16) {
                return ((row[2 * i] & 0xff) << 8) | (row[2 * i + 1] & 0xff);
            }
            if (depth == 8) {
                return row[i] & 0xff;
            }
            int bit = i * depth;
            int shift = 8 - depth - (bit & 7);
            return (row[bit >> 3] >> shift) & ((1 << depth) - 1);
        }
    }
}
