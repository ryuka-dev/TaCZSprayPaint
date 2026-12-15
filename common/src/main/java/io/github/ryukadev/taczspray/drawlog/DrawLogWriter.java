package io.github.ryukadev.taczspray.drawlog;

import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Appends rows to the draw log, on the server thread, as things happen. The file is kept open; each call writes its
 * rows and flushes them to the system (no fsync), so a row is in the file before what it records is shown. There is no
 * thread of its own and nothing waits on it.
 *
 * <p>Writing never stops a draw: when the file cannot be written, the rows are lost, their numbers ({@code seq}) are
 * still used, an ERROR is logged at most once a minute, and writing is tried again at most every few seconds. When it
 * works again a {@link Kind#GAP} row says which numbers are missing. Nothing in the game reads the log to decide
 * anything.
 *
 * <p>A new file each day; files older than {@code keep_days}, then the oldest while all are over
 * {@code max_total_mb}, are deleted as the server starts and as the day changes ({@link Cleanup}).
 */
public final class DrawLogWriter {
    static final long RETRY_NANOS = 5_000_000_000L;
    static final long ERROR_EVERY_NANOS = 60_000_000_000L;

    private final Path dir;
    private final LogClock clock;
    private final Logger log;
    private final Supplier<Cleanup.Limits> limits;

    @Nullable
    private OutputStream out;
    @Nullable
    private DrawLogFormat.LogFile open;
    private long seq;
    private long run = -1;
    private boolean started;
    private boolean stopped;
    /** Writing failed and has not worked since. */
    private boolean failing;
    /** The first number that was not written, while some are missing; -1 when none are. */
    private long lostFrom = -1;
    private long lastTry;
    private long lastError;
    private boolean erred;

    public DrawLogWriter(Path dir, LogClock clock, Logger log, Supplier<Cleanup.Limits> limits) {
        this.dir = dir;
        this.clock = clock;
        this.log = log;
        this.limits = limits;
    }

    public Path dir() {
        return dir;
    }

    /** The run's number (its {@link Kind#START} row's seq); -1 before it started. */
    public long run() {
        return run;
    }

    /** The last number given to a row, written or not. */
    public long lastSeq() {
        return seq;
    }

    /** Whether rows are being lost now. */
    public boolean failing() {
        return failing;
    }

    /** The file being written, if one is open. */
    @Nullable
    public DrawLogFormat.LogFile openFile() {
        return open;
    }

    /**
     * Starts a run: carries on from the last number in the folder; writes {@link Kind#CRASH} when the last run did not
     * end with {@link Kind#STOP}; writes {@code start} (filled in by the caller: the host, the mode); deletes old files.
     */
    public void start(Row start) {
        if (started) {
            throw new IllegalStateException("the draw log was started already");
        }
        started = true;
        Row last = null;
        try {
            last = lastRow();
        } catch (IOException | RuntimeException e) {
            log.error("Could not read the end of the draw log in {} (it carries on from 0): {}", dir, e.toString());
        }
        if (last != null) {
            seq = Math.max(seq, last.seq());
        }
        if (last != null && last.kind() != Kind.STOP) {
            write(List.of(Row.of(Kind.CRASH).set(DrawLogFormat.NOTE, "after " + last.seq())), false);
        }
        write(List.of(start.set(DrawLogFormat.KIND, Kind.START.code())), true);
        cleanup();
    }

    /** Writes {@link Kind#STOP} and closes the file; nothing is written after. */
    public void stop() {
        if (!started || stopped) {
            return;
        }
        if (failing) {
            // one more try now, not after the wait: a run without its stop reads as killed
            lastTry = clock.nanos() - RETRY_NANOS;
        }
        write(List.of(Row.of(Kind.STOP)), false);
        stopped = true;
        close();
    }

    /** Closes the file without a {@code stop} row (the run ends as if killed: only for a log turned off mid-run). */
    public void abandon() {
        stopped = true;
        close();
    }

    /** One row. */
    public void write(Row row) {
        write(List.of(row), false);
    }

    /**
     * The rows of one payment (or one marker), in one write: each gets the next number, the time and the run; a result
     * row without a {@code ref} gets the first row's number, so that the rows of one payment share one.
     */
    public void write(List<Row> rows) {
        write(rows, false);
    }

    private void write(List<Row> rows, boolean isStart) {
        if (!started || stopped || rows.isEmpty()) {
            return;
        }
        Instant now = clock.now();
        LocalDate day = LocalDate.ofInstant(now, clock.zone());
        String time = DrawLogFormat.time(now, clock.zone());
        boolean ready = ready(day);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(256 * rows.size());
        long firstThisTime = seq + 1;
        if (ready && lostFrom >= 0) {
            Row gap = stamp(Row.of(Kind.GAP), time);
            gap.set(DrawLogFormat.NOTE, "missing " + lostFrom + "-" + (gap.seq() - 1));
            bytes.writeBytes(DrawLogFormat.bytes(gap));
        }
        long first = seq + 1;
        if (isStart) {
            run = first;
        }
        for (Row r : rows) {
            stamp(r, time);
            Kind k = r.kind();
            if (k != null && k.result() && !r.has(DrawLogFormat.REF)) {
                r.set(DrawLogFormat.REF, first);
            }
            bytes.writeBytes(DrawLogFormat.bytes(r));
        }
        if (!ready) {
            lost(firstThisTime);
            return;
        }
        try {
            Objects.requireNonNull(out).write(bytes.toByteArray());
            out.flush();
            if (lostFrom >= 0) {
                log.warn("The draw log is written again ({}); rows {} to {} are missing from it", open == null ? dir
                        : dir.resolve(open.name()), lostFrom, firstThisTime - 1);
            }
            lostFrom = -1;
            failing = false;
        } catch (IOException | RuntimeException e) {
            failed(e);
            lost(firstThisTime);
        }
    }

    private Row stamp(Row r, String time) {
        r.set(DrawLogFormat.TIME, time).set(DrawLogFormat.SEQ, ++seq);
        if (run >= 0 || r.kind() == Kind.START) {
            r.set(DrawLogFormat.RUN, run >= 0 ? run : seq);
        }
        return r;
    }

    private void lost(long from) {
        if (lostFrom < 0) {
            lostFrom = from;
        }
    }

    /** Whether the file for {@code day} is open: opened now if not (at most every few seconds after a failure). */
    private boolean ready(LocalDate day) {
        if (out != null && open != null && open.date().equals(day) && !failing) {
            return true;
        }
        if (failing) {
            long n = clock.nanos();
            if (n - lastTry < RETRY_NANOS) {
                return false;
            }
            lastTry = n;
        }
        boolean newDay = open != null && !open.date().equals(day);
        close();
        try {
            openFor(day);
        } catch (IOException | RuntimeException e) {
            failed(e);
            return false;
        }
        if (newDay) {
            cleanup();
        }
        return true;
    }

    private void failed(Exception e) {
        if (!failing) {
            lastTry = clock.nanos();
        }
        failing = true;
        close();
        long n = clock.nanos();
        if (!erred || n - lastError >= ERROR_EVERY_NANOS) {
            erred = true;
            lastError = n;
            log.error("Could not write the draw log in {}: {}. Draws go on; their rows are missing from the log until "
                    + "it can be written again (said at most once a minute)", dir, e.toString());
        }
    }

    /** Opens the day's file for appending: the last of that day's files when it has these columns, else a new one. */
    private void openFor(LocalDate day) throws IOException {
        Files.createDirectories(dir);
        DrawLogFormat.LogFile file = new DrawLogFormat.LogFile(day, 1);
        for (DrawLogFormat.LogFile f : LogFiles.list(dir)) {
            if (f.date().equals(day) && f.part() > file.part()) {
                file = f;
            }
        }
        Path path = dir.resolve(file.name());
        while (Files.exists(path) && Files.size(path) > 0
                && !DrawLogFormat.COLUMNS.equals(LogFiles.columns(path))) {
            // another version's columns (or not a log at all): a file of our own beside it, never written into it
            file = new DrawLogFormat.LogFile(day, file.part() + 1);
            path = dir.resolve(file.name());
        }
        boolean fresh = !Files.exists(path) || Files.size(path) == 0;
        boolean endsLine = fresh || lastByte(path) == '\n';
        OutputStream o = new BufferedOutputStream(Files.newOutputStream(path, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.APPEND), 8192);
        try {
            if (fresh) {
                o.write(DrawLogFormat.header(DrawLogFormat.COLUMNS).getBytes(StandardCharsets.UTF_8));
            } else if (!endsLine) {
                // a line cut short by a crash: the rows after it start on their own line
                o.write('\n');
            }
            o.flush();
        } catch (IOException | RuntimeException e) {
            o.close();
            throw e;
        }
        out = o;
        open = file;
    }

    private static int lastByte(Path path) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(path.toFile(), "r")) {
            long n = f.length();
            if (n == 0) {
                return -1;
            }
            f.seek(n - 1);
            return f.read();
        }
    }

    private void close() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException e) {
                // what it held was flushed with each write, or lost and counted
            }
        }
        out = null;
    }

    /**
     * The row the last run ended with: the last that reads, of the newest file by name and the newest by time written
     * (whichever has the higher number). Null when the folder has none.
     */
    @Nullable
    private Row lastRow() throws IOException {
        List<DrawLogFormat.LogFile> files = LogFiles.list(dir);
        if (files.isEmpty()) {
            return null;
        }
        List<Path> candidates = new ArrayList<>();
        candidates.add(dir.resolve(files.get(files.size() - 1).name()));
        Path newest = null;
        FileTime newestTime = null;
        for (DrawLogFormat.LogFile f : files) {
            Path p = dir.resolve(f.name());
            FileTime t = Files.getLastModifiedTime(p);
            if (newestTime == null || t.compareTo(newestTime) > 0) {
                newestTime = t;
                newest = p;
            }
        }
        if (newest != null && !candidates.contains(newest)) {
            candidates.add(newest);
        }
        Row best = null;
        for (Path p : candidates) {
            Row r = LogFiles.lastRow(p);
            if (r != null && (best == null || r.seq() > best.seq())) {
                best = r;
            }
        }
        return best;
    }

    /** Deletes what {@link Cleanup} says, saying so first; a file it cannot delete is left. */
    private void cleanup() {
        Cleanup.Limits l;
        try {
            l = limits.get();
        } catch (RuntimeException e) {
            log.error("Could not read the draw log's limits; nothing is deleted: {}", e.toString());
            return;
        }
        if (l.keepDays() <= 0 && l.maxBytes() <= 0) {
            return;
        }
        try {
            List<Cleanup.Found> found = new ArrayList<>();
            for (DrawLogFormat.LogFile f : LogFiles.list(dir)) {
                found.add(new Cleanup.Found(f, Files.size(dir.resolve(f.name()))));
            }
            LocalDate today = LocalDate.ofInstant(clock.now(), clock.zone());
            for (Cleanup.Delete d : Cleanup.plan(found, today, l, open)) {
                Path p = dir.resolve(d.file().name());
                if (d.old()) {
                    log.warn("Deleting {}: the draw log keeps {} days (keep_days in settings.toml)", p, l.keepDays());
                } else {
                    log.warn("Deleting {}: the draw log's files are over {} MB together (max_total_mb in "
                            + "settings.toml)", p, l.maxBytes() / (1024 * 1024));
                }
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    log.warn("Could not delete {}: {}", p, e.toString());
                }
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not look for old draw log files in {}: {}", dir, e.toString());
        }
    }

    /** A {@link Kind#SAVED} row: the player's own file ({@code inv}) or unlock record ({@code rec}) was written. */
    public static Row saved(UUID player, String what) {
        return Row.of(Kind.SAVED).set(DrawLogFormat.UUID, player).set(DrawLogFormat.NOTE, what);
    }
}
