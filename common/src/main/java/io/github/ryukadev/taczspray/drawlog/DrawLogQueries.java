package io.github.ryukadev.taczspray.drawlog;

import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Reading the draw log for the commands, on the server thread, a little each tick: every query shares one budget of
 * time a tick ({@link #tick}), admins' queries before players', so no number of queries (players', command blocks')
 * can hold the server up. There is no thread of its own; queries waiting when the server stops are dropped.
 *
 * <p>A query for rows reads the files from the end back, until it has as many as it wants: the player's rows (or
 * anyone's) and the markers after them, which say whether each was saved ({@link DrawLogJudge}). Lines are looked at as
 * bytes first, and only a line that matters is read in full. {@code stats} reads the days asked for from the start,
 * every row.
 */
public final class DrawLogQueries {
    static final int CHUNK = 32 * 1024;
    /** The most a query for rows reads, and the most {@code stats} reads. */
    public static final long MOST_ROW_BYTES = 64L << 20;
    public static final long MOST_STATS_BYTES = 256L << 20;
    /** Lines a query for rows keeps at most (its rows and the markers after them). */
    static final int MOST_KEPT = 200_000;
    public static final int MOST_ADMIN_WAITING = 8;
    public static final int MOST_PLAYER_WAITING = 16;

    /** A row and whether it stayed. */
    public record Found(Row row, DrawLogJudge.Status status) {
    }

    /**
     * @param rows     newest first
     * @param complete false when the read stopped at its limit before it had them all
     * @param bad      lines that could not be read
     * @param gaps     gaps seen after the rows (rows missing from the log)
     * @param error    why the read failed, or null
     * @param who      the player the rows are of (found by name when asked by name); null for anyone's, or a name
     *                 no row of the log has
     */
    public record RowsResult(List<Found> rows, boolean complete, long bad, long gaps, @Nullable String error,
                             @Nullable UUID who) {
    }

    /**
     * @param kept      what stayed or may have (saved, not yet saved, cannot be told)
     * @param back      what went back (rolled back, not written at a stop)
     * @param payments  payments by status
     * @param readUntil the last day read when the read stopped at its limit; null when it read everything
     */
    public record StatsResult(LocalDate from, Tally kept, Tally back, Map<DrawLogJudge.Status, Long> payments,
                              long bad, long gaps, long missing, @Nullable LocalDate readUntil,
                              @Nullable String error) {
    }

    private final Path dir;
    private final LogClock clock;
    private final Logger log;
    private final Deque<Job> admin = new ArrayDeque<>();
    private final Deque<Job> players = new ArrayDeque<>();
    /** The run going now (rows of it not yet saved are pending); -1 when the log is not being written. */
    private long liveRun = -1;

    public DrawLogQueries(Path dir, LogClock clock, Logger log) {
        this.dir = dir;
        this.clock = clock;
        this.log = log;
    }

    public void liveRun(long run) {
        this.liveRun = run;
    }

    /** Rows of one player ({@code who}) or of anyone, newest first, at most {@code most}, none before {@code since}. */
    public boolean rows(@Nullable UUID who, int most, @Nullable Instant since, boolean byAdmin,
                       Consumer<RowsResult> done) {
        return submit(new RowsJob(who, null, most, since, done), byAdmin);
    }

    /**
     * Rows of the player whose newest row has this name (in any case), as {@link #rows}: the log is read back to that
     * row for the player's UUID, then from the end again for their rows. Nothing outside the log is asked.
     */
    public boolean rowsByName(String name, int most, boolean byAdmin, Consumer<RowsResult> done) {
        return submit(new RowsJob(null, name, most, null, done), byAdmin);
    }

    /** The sums of every row from {@code from} on. */
    public boolean stats(LocalDate from, boolean byAdmin, Consumer<StatsResult> done) {
        return submit(new StatsJob(from, done), byAdmin);
    }

    private boolean submit(Job job, boolean byAdmin) {
        Deque<Job> q = byAdmin ? admin : players;
        if (q.size() >= (byAdmin ? MOST_ADMIN_WAITING : MOST_PLAYER_WAITING)) {
            return false;
        }
        q.add(job);
        return true;
    }

    /** Queries waiting or being read. */
    public int waiting() {
        return admin.size() + players.size();
    }

    /** Reads for at most {@code budgetNanos}, admins' queries first; each query is answered as it finishes. */
    public void tick(long budgetNanos) {
        long deadline = clock.nanos() + budgetNanos;
        while (clock.nanos() < deadline) {
            Deque<Job> q = !admin.isEmpty() ? admin : players;
            Job job = q.peek();
            if (job == null) {
                return;
            }
            boolean done;
            try {
                done = job.step(deadline);
            } catch (IOException | RuntimeException e) {
                q.poll();
                job.close();
                log.warn("Could not read the draw log: {}", e.toString());
                answer(() -> job.failed(e.toString()));
                continue;
            }
            if (done) {
                q.poll();
                job.close();
                answer(job::answer);
            }
        }
    }

    private void answer(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            log.error("Answering a draw log query threw", e);
        }
    }

    /** Drops every query (the server stops). */
    public void clear() {
        admin.forEach(Job::close);
        players.forEach(Job::close);
        admin.clear();
        players.clear();
    }

    // --- jobs

    private abstract class Job {
        long bytes;
        long bad;

        /** Reads on until done (true) or the deadline. */
        abstract boolean step(long deadline) throws IOException;

        abstract void answer();

        abstract void failed(String error);

        abstract void close();

        boolean late(long deadline) {
            return clock.nanos() >= deadline;
        }
    }

    /** The log files, newest first, from {@code since} on. */
    private List<DrawLogFormat.LogFile> files(@Nullable LocalDate since, boolean newestFirst) throws IOException {
        List<DrawLogFormat.LogFile> all = new ArrayList<>(LogFiles.list(dir));
        if (since != null) {
            all.removeIf(f -> f.date().isBefore(since));
        }
        if (newestFirst) {
            Collections.reverse(all);
        }
        return all;
    }

    private final class RowsJob extends Job {
        UUID who;
        byte[] whoBytes;
        /** Looked for first, when the player was asked by name; null once found (or when not by name). */
        @Nullable
        String name;
        final int most;
        final Instant since;
        final Consumer<RowsResult> done;
        List<DrawLogFormat.LogFile> files;
        int file;
        Lines reader;
        /** Newest first. */
        final List<Row> kept = new ArrayList<>();
        int found;
        boolean complete = true;
        boolean finished;

        RowsJob(@Nullable UUID who, @Nullable String name, int most, @Nullable Instant since,
                Consumer<RowsResult> done) {
            this.who = who;
            this.name = who == null ? name : null;
            this.whoBytes = who == null ? null : who.toString().getBytes(StandardCharsets.US_ASCII);
            this.most = Math.max(1, most);
            this.since = since;
            this.done = done;
        }

        @Override
        boolean step(long deadline) throws IOException {
            if (files == null) {
                files = files(since == null ? null : LocalDate.ofInstant(since, clock.zone()).minusDays(1), true);
            }
            while (!finished && !late(deadline)) {
                if (reader == null) {
                    if (file >= files.size()) {
                        return true;
                    }
                    reader = Lines.open(dir.resolve(files.get(file++).name()), true);
                    if (reader == null) {
                        continue;
                    }
                }
                List<int[]> lines = reader.next();
                if (lines == null) {
                    reader.close();
                    reader = null;
                    continue;
                }
                bytes += reader.lastRead;
                for (int[] l : lines) {
                    if (name != null) {
                        if (named(reader, l[0], l[1])) {
                            // found: read again from the end, for the player's rows and the markers after them
                            reader.close();
                            reader = null;
                            file = 0;
                            break;
                        }
                        continue;
                    }
                    line(reader, l[0], l[1]);
                    if (finished) {
                        break;
                    }
                }
                if (bytes >= MOST_ROW_BYTES && !finished) {
                    complete = false;
                    finished = true;
                }
            }
            return finished;
        }

        /** Whether this is a result row with the name asked for; takes its player when so. */
        boolean named(Lines r, int from, int to) {
            String kindCode = r.field(from, to, r.kind);
            Kind kind = kindCode == null ? null : Kind.of(kindCode);
            String n = kind != null && kind.result() ? r.field(from, to, r.name) : null;
            if (n == null || !DrawLogFormat.unescape(n).equalsIgnoreCase(name)) {
                return false;
            }
            Row row = r.row(from, to);
            UUID u = row == null ? null : row.uuid();
            if (u == null) {
                return false;
            }
            who = u;
            whoBytes = u.toString().getBytes(StandardCharsets.US_ASCII);
            name = null;
            return true;
        }

        void line(Lines r, int from, int to) {
            String kindCode = r.field(from, to, r.kind);
            Kind kind = kindCode == null ? null : Kind.of(kindCode);
            if (kind == null) {
                // a kind a later version writes is passed over; a line without one does not read
                if (kindCode == null && !r.headerLine(from, to)) {
                    bad++;
                }
                return;
            }
            boolean mine = who == null || r.fieldIs(from, to, r.uuid, whoBytes);
            if (!mine && (kind.result() || kind.playerMarker())) {
                return;
            }
            Row row = r.row(from, to);
            if (row == null) {
                bad++;
                return;
            }
            if (since != null) {
                OffsetDateTime t = DrawLogFormat.time(row.get(DrawLogFormat.TIME));
                if (t != null && t.toInstant().isBefore(since)) {
                    finished = true;
                    return;
                }
            }
            keep(row);
            if (kind.result() && ++found >= most) {
                // what is kept is every marker after its oldest row: enough to tell whether each stayed
                finished = true;
            }
        }

        void keep(Row row) {
            if (kept.size() >= MOST_KEPT) {
                complete = false;
                finished = true;
                return;
            }
            kept.add(row);
        }

        @Override
        void answer() {
            if (name != null) {
                // no row of the log has the name
                done.accept(new RowsResult(List.of(), complete, bad, 0, null, null));
                return;
            }
            Map<Row, DrawLogJudge.Status> status = new IdentityHashMap<>();
            DrawLogJudge judge = new DrawLogJudge((row, before, now) -> status.put(row, now), false);
            for (int i = kept.size() - 1; i >= 0; i--) {
                judge.feed(kept.get(i));
            }
            judge.finish(liveRun >= 0);
            List<Found> out = new ArrayList<>();
            for (Row row : kept) {
                Kind k = row.kind();
                if (k != null && k.result() && out.size() < most) {
                    out.add(new Found(row, status.getOrDefault(row, DrawLogJudge.Status.UNCHECKED)));
                }
            }
            done.accept(new RowsResult(out, complete, bad, judge.gaps(), null, who));
        }

        @Override
        void failed(String error) {
            done.accept(new RowsResult(List.of(), false, bad, 0, error, who));
        }

        @Override
        void close() {
            if (reader != null) {
                reader.close();
                reader = null;
            }
        }
    }

    private final class StatsJob extends Job {
        final LocalDate from;
        final Consumer<StatsResult> done;
        List<DrawLogFormat.LogFile> files;
        int file;
        Lines reader;
        LocalDate reading;
        final Tally kept = new Tally();
        final Tally back = new Tally();
        final Map<DrawLogJudge.Status, Long> payments = new EnumMap<>(DrawLogJudge.Status.class);
        final DrawLogJudge judge;
        LocalDate readUntil;

        StatsJob(LocalDate from, Consumer<StatsResult> done) {
            this.from = from;
            this.done = done;
            this.judge = new DrawLogJudge(this::status, true);
        }

        void status(Row row, @Nullable DrawLogJudge.Status before, DrawLogJudge.Status now) {
            boolean first = Tally.payment(row);
            if (before != null) {
                bucket(before).add(row, -1);
                if (first) {
                    payments.merge(before, -1L, Long::sum);
                }
            }
            bucket(now).add(row, 1);
            if (first) {
                payments.merge(now, 1L, Long::sum);
            }
        }

        Tally bucket(DrawLogJudge.Status s) {
            return s == DrawLogJudge.Status.VOID || s == DrawLogJudge.Status.DROPPED ? back : kept;
        }

        @Override
        boolean step(long deadline) throws IOException {
            if (files == null) {
                files = files(from, false);
            }
            while (!late(deadline)) {
                if (reader == null) {
                    if (file >= files.size()) {
                        return true;
                    }
                    DrawLogFormat.LogFile f = files.get(file++);
                    reader = Lines.open(dir.resolve(f.name()), false);
                    reading = f.date();
                    if (reader == null) {
                        continue;
                    }
                }
                List<int[]> lines = reader.next();
                if (lines == null) {
                    reader.close();
                    reader = null;
                    continue;
                }
                bytes += reader.lastRead;
                for (int[] l : lines) {
                    String kindCode = reader.field(l[0], l[1], reader.kind);
                    if (kindCode == null || Kind.of(kindCode) == null) {
                        if (!reader.headerLine(l[0], l[1]) && kindCode == null) {
                            bad++;
                        }
                        continue;
                    }
                    Row row = reader.row(l[0], l[1]);
                    if (row == null) {
                        bad++;
                    } else {
                        judge.feed(row);
                    }
                }
                if (bytes >= MOST_STATS_BYTES) {
                    readUntil = reading;
                    return true;
                }
            }
            return false;
        }

        @Override
        void answer() {
            judge.finish(liveRun >= 0 && readUntil == null);
            done.accept(new StatsResult(from, kept, back, payments, bad, judge.gaps(), judge.missing(), readUntil,
                    null));
        }

        @Override
        void failed(String error) {
            done.accept(new StatsResult(from, kept, back, payments, bad, 0, 0, readUntil, error));
        }

        @Override
        void close() {
            if (reader != null) {
                reader.close();
                reader = null;
            }
        }
    }

    // --- reading a file in pieces

    /** A file's lines, a piece at a time, forwards or backwards; the line a crash cut short at the end is left out. */
    static final class Lines {
        final FileChannel ch;
        final List<String> columns;
        final byte[] columnsLine;
        final int kind;
        final int uuid;
        final int name;
        final boolean backwards;
        final long size;
        long pos;
        byte[] buf = new byte[0];
        /** Bytes of a line not yet whole, carried to the next piece. */
        byte[] carry = new byte[0];
        long lastRead;
        boolean first = true;

        private Lines(FileChannel ch, List<String> columns, boolean backwards) throws IOException {
            this.ch = ch;
            this.columns = columns;
            this.columnsLine = String.join("\t", columns).getBytes(StandardCharsets.UTF_8);
            this.kind = columns.indexOf(DrawLogFormat.KIND);
            this.uuid = columns.indexOf(DrawLogFormat.UUID);
            this.name = columns.indexOf(DrawLogFormat.NAME);
            this.backwards = backwards;
            this.size = ch.size();
            this.pos = backwards ? size : 0;
        }

        /** Null when the file is gone or is not a draw log. */
        @Nullable
        static Lines open(Path file, boolean backwards) throws IOException {
            List<String> columns;
            try {
                columns = LogFiles.columns(file);
            } catch (NoSuchFileException e) {
                return null;
            }
            if (columns == null) {
                return null;
            }
            FileChannel ch;
            try {
                ch = FileChannel.open(file, StandardOpenOption.READ);
            } catch (NoSuchFileException e) {
                return null;
            }
            return new Lines(ch, columns, backwards);
        }

        /**
         * The next piece's whole lines as {@code [from, to)} in {@link #buf} (newest first when reading backwards);
         * null at the end.
         */
        @Nullable
        List<int[]> next() throws IOException {
            if (backwards ? pos <= 0 && carry.length == 0 : pos >= size && carry.length == 0) {
                return null;
            }
            int n = (int) (backwards ? Math.min(CHUNK, pos) : Math.min(CHUNK, size - pos));
            byte[] piece = new byte[n];
            ByteBuffer bb = ByteBuffer.wrap(piece);
            long at = backwards ? pos - n : pos;
            while (bb.hasRemaining()) {
                int r = ch.read(bb, at + bb.position());
                if (r < 0) {
                    break;
                }
            }
            lastRead = n;
            List<int[]> out = new ArrayList<>();
            if (backwards) {
                pos -= n;
                // the carry is the end of a line that starts in this piece, with its newline
                buf = concat(piece, carry);
                int end = buf.length;
                if (first) {
                    // a last line without its newline is being written, or was cut short: not read
                    first = false;
                    while (end > 0 && buf[end - 1] != '\n') {
                        end--;
                    }
                }
                List<Integer> newlines = new ArrayList<>();
                for (int i = 0; i < end; i++) {
                    if (buf[i] == '\n') {
                        newlines.add(i);
                    }
                }
                for (int k = newlines.size() - 1; k >= 1; k--) {
                    out.add(new int[]{newlines.get(k - 1) + 1, newlines.get(k)});
                }
                if (newlines.isEmpty()) {
                    carry = pos > 0 ? java.util.Arrays.copyOfRange(buf, 0, end) : new byte[0];
                } else if (pos > 0) {
                    // the piece before the first newline starts further back: read with the next piece
                    carry = java.util.Arrays.copyOfRange(buf, 0, newlines.get(0) + 1);
                } else {
                    out.add(new int[]{0, newlines.get(0)});
                    carry = new byte[0];
                }
            } else {
                pos += n;
                buf = concat(carry, piece);
                int start = 0;
                for (int i = 0; i < buf.length; i++) {
                    if (buf[i] == '\n') {
                        out.add(new int[]{start, i});
                        start = i + 1;
                    }
                }
                // at the end, a line without its newline is left out (cut short, or being written)
                carry = pos >= size ? new byte[0] : java.util.Arrays.copyOfRange(buf, start, buf.length);
            }
            return out;
        }

        private static byte[] concat(byte[] a, byte[] b) {
            if (b.length == 0) {
                return a;
            }
            if (a.length == 0) {
                return b;
            }
            byte[] out = new byte[a.length + b.length];
            System.arraycopy(a, 0, out, 0, a.length);
            System.arraycopy(b, 0, out, a.length, b.length);
            return out;
        }

        /** The header's two lines (and empty lines): not rows, not counted as bad. */
        boolean headerLine(int from, int to) {
            if (to <= from) {
                return true;
            }
            if (buf[from] == '#') {
                return true;
            }
            if (to - from != columnsLine.length) {
                return false;
            }
            for (int i = 0; i < columnsLine.length; i++) {
                if (buf[from + i] != columnsLine[i]) {
                    return false;
                }
            }
            return true;
        }

        /** Field {@code index} of the line, as written (not unescaped); null when the line has too few. */
        @Nullable
        String field(int from, int to, int index) {
            int[] r = range(from, to, index);
            return r == null ? null : new String(buf, r[0], r[1] - r[0], StandardCharsets.UTF_8);
        }

        boolean fieldIs(int from, int to, int index, byte[] value) {
            int[] r = range(from, to, index);
            if (r == null || r[1] - r[0] != value.length) {
                return false;
            }
            for (int i = 0; i < value.length; i++) {
                if (buf[r[0] + i] != value[i]) {
                    return false;
                }
            }
            return true;
        }

        @Nullable
        private int[] range(int from, int to, int index) {
            if (index < 0) {
                return null;
            }
            int start = from;
            int field = 0;
            for (int i = from; i <= to; i++) {
                if (i == to || buf[i] == '\t') {
                    if (field == index) {
                        return new int[]{start, i};
                    }
                    field++;
                    start = i + 1;
                }
            }
            return null;
        }

        @Nullable
        Row row(int from, int to) {
            Row r = DrawLogFormat.parse(columns, new String(buf, from, to - from, StandardCharsets.UTF_8));
            return r == null || r.seq() < 0 || r.kind() == null ? null : r;
        }

        void close() {
            try {
                ch.close();
            } catch (IOException e) {
                // only read
            }
        }
    }
}
