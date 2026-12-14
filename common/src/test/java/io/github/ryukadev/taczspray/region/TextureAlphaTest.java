package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PNGs written here, each against the mask Pillow's {@code convert("RGBA")} gives it (alpha above nought). */
class TextureAlphaTest {
    private static byte[] chunk(String type, byte[] data) {
        ByteBuffer b = ByteBuffer.allocate(12 + data.length);
        b.putInt(data.length).put(type.getBytes(StandardCharsets.ISO_8859_1)).put(data);
        CRC32 crc = new CRC32();
        crc.update(b.array(), 4, 4 + data.length);
        b.putInt((int) crc.getValue());
        return b.array();
    }

    private static byte[] deflate(byte[] raw) {
        Deflater d = new Deflater();
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) {
            out.write(buf, 0, d.deflate(buf));
        }
        d.end();
        return out.toByteArray();
    }

    private static byte[] header(int w, int h, int depth, int colour, int interlace) {
        return chunk("IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) depth).put((byte) colour)
                .put((byte) 0).put((byte) 0).put((byte) interlace).array());
    }

    /** A PNG of rows already filtered (each with its filter byte), and chunks put before the image data. */
    private static byte[] png(int w, int h, int depth, int colour, int interlace, byte[] rows, byte[]... before) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        out.writeBytes(header(w, h, depth, colour, interlace));
        for (byte[] c : before) {
            out.writeBytes(c);
        }
        out.writeBytes(chunk("IDAT", deflate(rows)));
        out.writeBytes(chunk("IEND", new byte[0]));
        return out.toByteArray();
    }

    private static byte[] u16(int... v) {
        ByteBuffer b = ByteBuffer.allocate(2 * v.length);
        for (int x : v) {
            b.putShort((short) x);
        }
        return b.array();
    }

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) v[i];
        }
        return b;
    }

    private static byte[] row(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    private static String mask(byte[] png) {
        StringBuilder s = new StringBuilder();
        for (boolean o : TextureAlpha.read(png).opaque()) {
            s.append(o ? '1' : '0');
        }
        return s.toString();
    }

    @Test
    void alphaOfEightBits() {
        assertEquals("0111", mask(png(4, 1, 8, 6, 0, bytes(0, 9, 9, 9, 0, 9, 9, 9, 1, 0, 0, 0, 128, 0, 0, 0, 255))));
        assertEquals("01", mask(png(2, 1, 8, 4, 0, bytes(0, 9, 0, 9, 7))));
    }

    /** Of 16 bits, Pillow keeps the high byte: 1 to 255 are transparent. */
    @Test
    void alphaOfSixteenBitsIsItsHighByte() {
        byte[] rows = row(bytes(0), u16(0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 127, 0, 0, 0, 128),
                bytes(0), u16(0, 0, 0, 255, 0, 0, 0, 256, 0, 0, 0, 65535, 0, 0, 0, 200));
        assertEquals("00000110", mask(png(4, 2, 16, 6, 0, rows)));
        assertEquals("0101", mask(png(4, 1, 16, 4, 0, row(bytes(0), u16(0, 0xff, 0, 0x100, 0, 1, 0, 0xff00)))));
    }

    @Test
    void palette() {
        byte[] plte = chunk("PLTE", new byte[6]);
        assertEquals("0111", mask(png(4, 1, 8, 3, 0, bytes(0, 0, 1, 2, 3), plte, chunk("tRNS", bytes(0, 128)))));
        // an entry past the palette counts all the same
        assertEquals("0000", mask(png(4, 1, 8, 3, 0, bytes(0, 0, 1, 2, 3), plte, chunk("tRNS", new byte[5]))));
        assertEquals("11", mask(png(2, 1, 8, 3, 0, bytes(0, 0, 1), plte)));
        // two bits a pixel: indices 0 1 2 3
        assertEquals("1011", mask(png(4, 1, 2, 3, 0, bytes(0, 0b00011011), plte, chunk("tRNS", bytes(255, 0)))));
    }

    /** Grey with tRNS: the pixel as Pillow holds it (scaled to 8 bits, or clipped at 255) against the low byte. */
    @Test
    void greyKey() {
        byte[] eight = bytes(0, 0, 1, 7, 255);
        assertEquals("0111", mask(png(4, 1, 8, 0, 0, eight, chunk("tRNS", u16(0)))));
        assertEquals("1101", mask(png(4, 1, 8, 0, 0, eight, chunk("tRNS", u16(263)))));
        assertEquals("0111", mask(png(4, 1, 8, 0, 0, eight, chunk("tRNS", u16(256)))));
        // the last tRNS counts
        assertEquals("1101", mask(png(4, 1, 8, 0, 0, eight, chunk("tRNS", u16(0)), chunk("tRNS", u16(7)))));
        byte[] four = row(bytes(0), bytes(0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef));
        assertEquals("1011111111111111", mask(png(16, 1, 4, 0, 0, four, chunk("tRNS", u16(17)))));
        assertEquals("1111111111111111", mask(png(16, 1, 4, 0, 0, four, chunk("tRNS", u16(1)))));
        byte[] sixteen = row(bytes(0), u16(0x80, 0x7f, 0x1ff, 0x200, 0xff00, 0x8000));
        assertEquals("110000", mask(png(6, 1, 16, 0, 0, sixteen, chunk("tRNS", u16(255)))));
        assertEquals("011111", mask(png(6, 1, 16, 0, 0, sixteen, chunk("tRNS", u16(128)))));
    }

    /** RGB with tRNS: of 16 bits, the high bytes against the key's low bytes. */
    @Test
    void rgbKey() {
        byte[] eight = bytes(0, 0, 0, 0, 1, 0, 0, 0, 1, 0);
        assertEquals("101", mask(png(3, 1, 8, 2, 0, eight, chunk("tRNS", u16(257, 0, 0)))));
        byte[] sixteen = row(bytes(0), u16(0, 0, 0, 0xff, 0, 0, 0x100, 0, 0));
        assertEquals("001", mask(png(3, 1, 16, 2, 0, sixteen, chunk("tRNS", u16(0, 0, 0)))));
        assertEquals("110", mask(png(3, 1, 16, 2, 0, sixteen, chunk("tRNS", u16(1, 0, 0)))));
        assertEquals("111", mask(png(3, 1, 16, 2, 0, sixteen, chunk("tRNS", u16(0xff, 0, 0)))));
    }

    /** Adam7, against the same image not interlaced; passes without pixels are left out, as the format has it. */
    @Test
    void interlaced() {
        assertEquals("010101010", maskOf(3, 3, (x, y) -> (x * 3 + y) % 2));
        maskOf(1, 1, (x, y) -> 1);
        maskOf(9, 10, (x, y) -> (x * 7 + y * 3) % 5 == 0 ? 0 : 255);
    }

    private interface Alpha {
        int at(int x, int y);
    }

    /** The interlaced PNG of an RGBA image whose alpha is given, unfiltered, against its plain twin. */
    private static String maskOf(int w, int h, Alpha alpha) {
        int[][] passes = {{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4}, {0, 2, 2, 4}, {1, 0, 2, 2},
                {0, 1, 1, 2}};
        ByteArrayOutputStream inter = new ByteArrayOutputStream();
        for (int[] p : passes) {
            for (int y = p[1]; y < h; y += p[3]) {
                if (p[0] >= w) {
                    break;
                }
                inter.write(0);
                for (int x = p[0]; x < w; x += p[2]) {
                    inter.writeBytes(bytes(1, 1, 1, alpha.at(x, y)));
                }
            }
        }
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        for (int y = 0; y < h; y++) {
            plain.write(0);
            for (int x = 0; x < w; x++) {
                plain.writeBytes(bytes(1, 1, 1, alpha.at(x, y)));
            }
        }
        String a = mask(png(w, h, 8, 6, 1, inter.toByteArray()));
        assertEquals(mask(png(w, h, 8, 6, 0, plain.toByteArray())), a);
        return a;
    }

    /** All five filters, each on every row of an image, against the image unfiltered. */
    @Test
    void filters() {
        int w = 5;
        int h = 4;
        byte[][] image = new byte[h][w * 4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w * 4; x++) {
                image[y][x] = (byte) ((x * 37 + y * 101 + x * y * 13) % 256 * ((x % 4 == 3 && (x + y) % 3 == 0) ? 0 : 1));
            }
        }
        String plain = mask(png(w, h, 8, 6, 0, filtered(image, 0)));
        for (int f = 1; f <= 4; f++) {
            assertEquals(plain, mask(png(w, h, 8, 6, 0, filtered(image, f))), "filter " + f);
        }
    }

    /** Every row with filter {@code f}, four bytes a pixel. */
    private static byte[] filtered(byte[][] image, int f) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] prev = new byte[image[0].length];
        for (byte[] r : image) {
            out.write(f);
            for (int i = 0; i < r.length; i++) {
                int a = i >= 4 ? r[i - 4] & 0xff : 0;
                int b = prev[i] & 0xff;
                int c = i >= 4 ? prev[i - 4] & 0xff : 0;
                int p = switch (f) {
                    case 0 -> 0;
                    case 1 -> a;
                    case 2 -> b;
                    case 3 -> (a + b) / 2;
                    default -> {
                        int q = a + b - c;
                        int pa = Math.abs(q - a);
                        int pb = Math.abs(q - b);
                        int pc = Math.abs(q - c);
                        yield pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                    }
                };
                out.write((r[i] - p) & 0xff);
            }
            prev = r;
        }
        return out.toByteArray();
    }

    @Test
    void refused() {
        byte[] ok = png(1, 1, 8, 6, 0, bytes(0, 0, 0, 0, 1));
        assertEquals("1", mask(ok));
        // a checksum wrong
        byte[] bad = ok.clone();
        bad[bad.length - 20] ^= 1;
        assertThrows(BadModelException.class, () -> TextureAlpha.read(bad));
        // rows missing, a filter that is none of the five, no image data, an unknown depth, not a PNG
        assertThrows(BadModelException.class, () -> TextureAlpha.read(png(1, 2, 8, 6, 0, bytes(0, 0, 0, 0, 1))));
        assertThrows(BadModelException.class, () -> TextureAlpha.read(png(1, 1, 8, 6, 0, bytes(7, 0, 0, 0, 1))));
        assertThrows(BadModelException.class, () -> TextureAlpha.read(png(1, 1, 3, 0, 0, bytes(0, 0))));
        assertThrows(BadModelException.class, () -> TextureAlpha.read("not a png at all, not one bit".getBytes(
                StandardCharsets.US_ASCII)));
        // a key too short to be one
        assertThrows(BadModelException.class, () -> TextureAlpha.read(png(1, 1, 8, 0, 0, bytes(0, 0),
                chunk("tRNS", bytes(0)))));
    }

    /** A whole, opaque RGBA image of the size: every row's filter byte and pixels. */
    private static byte[] whole(int w, int h) {
        byte[] row = new byte[1 + 4 * w];
        Arrays.fill(row, 1, row.length, (byte) 255);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int y = 0; y < h; y++) {
            out.writeBytes(row);
        }
        return out.toByteArray();
    }

    /** Images complete in every way but one side's length: that side is the only reason they are refused. */
    @Test
    void sideLimit() {
        int max = TextureAlpha.MAX_SIDE;
        assertEquals(max, TextureAlpha.read(png(max, 1, 8, 6, 0, whole(max, 1))).width());
        assertEquals(max, TextureAlpha.read(png(1, max, 8, 6, 0, whole(1, max))).height());
        BadModelException wide = assertThrows(BadModelException.class,
                () -> TextureAlpha.read(png(max + 1, 1, 8, 6, 0, whole(max + 1, 1))));
        assertTrue(wide.getMessage().contains("a side"), wide.getMessage());
        assertThrows(BadModelException.class, () -> TextureAlpha.read(png(1, max + 1, 8, 6, 0, whole(1, max + 1))));
        // refused on the header: image data that is no data at all is never looked at
        byte[] header = row(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'},
                header(max + 1, 1, 8, 6, 0), chunk("IDAT", bytes(1, 2, 3)), chunk("IEND", new byte[0]));
        BadModelException early = assertThrows(BadModelException.class, () -> TextureAlpha.read(header));
        assertTrue(early.getMessage().contains("a side"), early.getMessage());
    }

    /** A valid image made exactly {@link TextureAlpha#MAX_BYTES} long by a text chunk, and one byte longer. */
    @Test
    void byteLimit() {
        byte[] small = png(1, 1, 8, 6, 0, bytes(0, 0, 0, 0, 1));
        int text = TextureAlpha.MAX_BYTES - small.length - 12;
        byte[] exact = png(1, 1, 8, 6, 0, bytes(0, 0, 0, 0, 1), chunk("tEXt", new byte[text]));
        assertEquals(TextureAlpha.MAX_BYTES, exact.length);
        assertEquals("1", mask(exact));
        byte[] over = png(1, 1, 8, 6, 0, bytes(0, 0, 0, 0, 1), chunk("tEXt", new byte[text + 1]));
        assertThrows(BadModelException.class, () -> TextureAlpha.read(over));
    }

    /** Grey of one, two and four bits, interlaced, with a key: against the same image not interlaced. */
    @Test
    void lowDepthInterlaced() {
        for (int depth : new int[]{1, 2, 4}) {
            int w = 11;
            int h = 9;
            int max = (1 << depth) - 1;
            int[][] v = new int[h][w];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    v[y][x] = (x * 5 + y * 3) % (max + 1);
                }
            }
            byte[] key = chunk("tRNS", u16(255 / max));   // grey 1, scaled to eight bits
            byte[] plain = grey(v, depth, null);
            byte[] inter = grey(v, depth, new int[][]{{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4},
                    {0, 2, 2, 4}, {1, 0, 2, 2}, {0, 1, 1, 2}});
            String a = mask(png(w, h, depth, 0, 0, plain, key));
            assertEquals(a, mask(png(w, h, depth, 0, 1, inter, key)), depth + " bits");
            StringBuilder want = new StringBuilder();
            for (int[] r : v) {
                for (int x : r) {
                    want.append(x == 1 ? '0' : '1');   // the key is grey 1 scaled to eight bits
                }
            }
            assertEquals(want.toString(), a, depth + " bits");
        }
    }

    /** Rows of grey samples packed at {@code depth} bits, unfiltered; with passes, the Adam7 sub-images in order. */
    private static byte[] grey(int[][] v, int depth, int[][] passes) {
        int h = v.length;
        int w = v[0].length;
        int[][] all = passes == null ? new int[][]{{0, 0, 1, 1}} : passes;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int[] p : all) {
            if (p[0] >= w) {
                continue;
            }
            for (int y = p[1]; y < h; y += p[3]) {
                out.write(0);
                int bits = 0;
                int acc = 0;
                for (int x = p[0]; x < w; x += p[2]) {
                    acc = (acc << depth) | v[y][x];
                    bits += depth;
                    if (bits == 8) {
                        out.write(acc);
                        acc = 0;
                        bits = 0;
                    }
                }
                if (bits > 0) {
                    out.write(acc << (8 - bits));
                }
            }
        }
        return out.toByteArray();
    }

    /** Broken in the chunks around the data: a second header, data split by another chunk; empty data chunks are fine. */
    @Test
    void chunkOrder() {
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        byte[] z = deflate(bytes(0, 0, 0, 0, 1));
        byte[] end = chunk("IEND", new byte[0]);
        assertThrows(BadModelException.class, () -> TextureAlpha.read(row(sig, header(1, 1, 8, 6, 0),
                header(1, 1, 8, 6, 0), chunk("IDAT", z), end)));
        byte[] first = Arrays.copyOfRange(z, 0, 3);
        byte[] rest = Arrays.copyOfRange(z, 3, z.length);
        assertEquals("1", mask(row(sig, header(1, 1, 8, 6, 0), chunk("IDAT", first), chunk("IDAT", rest), end)));
        assertThrows(BadModelException.class, () -> TextureAlpha.read(row(sig, header(1, 1, 8, 6, 0),
                chunk("IDAT", first), chunk("tEXt", bytes(1)), chunk("IDAT", rest), end)));
        // many empty data chunks between the two halves
        ByteArrayOutputStream many = new ByteArrayOutputStream();
        many.writeBytes(sig);
        many.writeBytes(header(1, 1, 8, 6, 0));
        many.writeBytes(chunk("IDAT", first));
        byte[] empty = chunk("IDAT", new byte[0]);
        for (int i = 0; i < 100_000; i++) {
            many.writeBytes(empty);
        }
        many.writeBytes(chunk("IDAT", rest));
        many.writeBytes(end);
        assertEquals("1", mask(many.toByteArray()));
        // a key after the data still counts, as Pillow has it
        assertEquals("0", mask(row(sig, header(1, 1, 8, 0, 0), chunk("IDAT", deflate(bytes(0, 0))),
                chunk("tRNS", u16(0)), end)));
    }

    /** Text chunks are passed over unread. */
    @Test
    void textPassedOver() {
        assertEquals("1", mask(png(1, 1, 8, 6, 0, bytes(0, 0, 0, 0, 1), chunk("tEXt", "a\0b".getBytes(
                StandardCharsets.ISO_8859_1)), chunk("zTXt", bytes(1, 2, 3)))));
    }
}
