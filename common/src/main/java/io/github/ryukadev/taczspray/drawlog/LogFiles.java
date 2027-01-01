package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Reading the draw log's folder: which files there are, a file's columns, its last row. Bounded reads only. */
final class LogFiles {
    /** The most of a file's start read for its header, and of its end for its last row. */
    static final int HEAD = 64 * 1024;
    static final int TAIL = 64 * 1024;

    private LogFiles() {
    }

    /** The log files in the folder, oldest first (none when there is no folder). */
    static List<DrawLogFormat.LogFile> list(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.forEach(p -> names.add(p.getFileName().toString()));
        }
        return DrawLogFormat.files(names);
    }

    /** A file's columns, from its first two lines; null when it does not start as a draw log does. */
    @Nullable
    static List<String> columns(Path file) throws IOException {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            return columns(ch);
        }
    }

    /** The same from a file open to read (read where it is, the channel's place untouched). */
    @Nullable
    static List<String> columns(FileChannel ch) throws IOException {
        int n = (int) Math.min(ch.size(), HEAD);
        ByteBuffer buf = ByteBuffer.allocate(n);
        while (buf.hasRemaining()) {
            if (ch.read(buf, buf.position()) < 0) {
                break;
            }
        }
        byte[] head = buf.array();
        int first = indexOf(head, 0);
        int second = first < 0 ? -1 : indexOf(head, first + 1);
        if (second < 0) {
            return null;
        }
        return DrawLogFormat.columns(new String(head, 0, first, StandardCharsets.UTF_8),
                new String(head, first + 1, second - first - 1, StandardCharsets.UTF_8));
    }

    private static int indexOf(byte[] b, int from) {
        for (int i = from; i < b.length; i++) {
            if (b[i] == '\n') {
                return i;
            }
        }
        return -1;
    }

    /** The last row of a file that reads as one (a line cut short by a crash is passed over); null when none. */
    @Nullable
    static Row lastRow(Path file) throws IOException {
        List<String> columns = columns(file);
        if (columns == null) {
            return null;
        }
        byte[] tail;
        long from;
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = ch.size();
            from = Math.max(0, size - TAIL);
            ByteBuffer buf = ByteBuffer.allocate((int) (size - from));
            ch.position(from);
            while (buf.hasRemaining() && ch.read(buf) >= 0) {
                // read on
            }
            tail = buf.array();
        }
        // whole lines only: not the piece before the first newline when the read began inside the file, nor a last
        // line without its newline (cut short by a crash)
        List<int[]> lines = new ArrayList<>();
        boolean partial = from > 0;
        int start = 0;
        for (int i = 0; i < tail.length; i++) {
            if (tail[i] == '\n') {
                if (!partial) {
                    lines.add(new int[]{start, i});
                }
                partial = false;
                start = i + 1;
            }
        }
        for (int i = lines.size() - 1; i >= 0; i--) {
            int[] l = lines.get(i);
            String line = new String(tail, l[0], l[1] - l[0], StandardCharsets.UTF_8);
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            Row r = DrawLogFormat.parse(columns, line);
            if (r != null && r.seq() >= 0 && r.kind() != null) {
                return r;
            }
        }
        return null;
    }
}
