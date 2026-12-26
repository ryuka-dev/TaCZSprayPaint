package io.github.ryukadev.taczspray.client.region;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HexFormat;
import java.util.List;

/**
 * Writes a file of baked regions as {@link BakedRegions} reads it. What it writes is decided by its arguments alone:
 * no time and no order of arrival, so that the same regions are the same file.
 */
final class BakedWriter {
    /**
     * @param key     what it is kept under
     * @param refusal whether it is a refusal and not a region
     * @param length  how many bytes it has
     * @param name    what it is of, for a person
     */
    record Entry(String key, boolean refusal, int length, String name) {
    }

    /** An entry's bytes, as {@link RegionCache} keeps them. Asked for one at a time, in the order of the keys. */
    interface Bodies {
        byte[] of(String key) throws IOException;
    }

    private BakedWriter() {
    }

    /**
     * Writes a new file.
     *
     * @param entries in the order of their keys, none twice
     * @return the file's length
     * @throws IOException when it cannot be written, or a reader would not take it
     */
    static long write(Path file, String versions, String about, List<Entry> entries, Bodies bodies) throws IOException {
        if (entries.size() > BakedRegions.MAX_ENTRIES) {
            throw new IOException(entries.size() + " entries; the file holds " + BakedRegions.MAX_ENTRIES);
        }
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(head);
        out.write(BakedRegions.MAGIC);
        out.writeInt(BakedRegions.FORMAT);
        for (String text : new String[]{versions, about}) {
            byte[] b = line(text, BakedRegions.MAX_TEXT);
            out.writeShort(b.length);
            out.write(b);
        }
        out.writeInt(entries.size());
        long length = 32;
        for (Entry e : entries) {
            out.write(HexFormat.of().parseHex(e.key()));
            out.writeByte(e.refusal() ? BakedRegions.REFUSAL : BakedRegions.REGION);
            out.writeInt(e.length());
            byte[] name = line(e.name(), BakedRegions.MAX_NAME);
            out.writeByte(name.length);
            out.write(name);
            length += e.length();
        }
        length += head.size();
        if (length > BakedRegions.MAX_BYTES) {
            throw new IOException("the file would have " + length + " bytes; at most " + BakedRegions.MAX_BYTES
                    + " are read");
        }
        try (FileChannel disk = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
             OutputStream to = new BufferedOutputStream(Channels.newOutputStream(disk), 1 << 16)) {
            head.writeTo(to);
            to.write(RegionCache.sha256().digest(head.toByteArray()));
            for (Entry e : entries) {
                byte[] body = bodies.of(e.key());
                if (body.length != e.length()) {
                    throw new IOException(e.name() + " changed while the file was written");
                }
                to.write(body);
            }
            to.flush();
            // it takes another file's place next: renamed before its bytes are on the disk, a power cut would leave the
            // name with nothing in it, and the file before gone
            disk.force(true);
        }
        return length;
    }

    /** A text as the file has it: what is not printable ASCII is a question mark, and what is too long is cut. */
    private static byte[] line(String text, int most) {
        String s = text.replaceAll("[^ -~]", "?");
        return (s.length() > most ? s.substring(0, most) : s).getBytes(StandardCharsets.US_ASCII);
    }
}
