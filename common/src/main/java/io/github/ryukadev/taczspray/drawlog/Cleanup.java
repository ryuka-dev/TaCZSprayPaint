package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Which of the draw log's files go: those older than {@code keep_days}, then the oldest while all of them together are
 * over {@code max_total_mb}. Days are counted back from today, or from the day after the newest other file's when that is earlier.
 * Only files named exactly as the log names them are ever counted or deleted, never the one being written, and only
 * when the server starts or the day changes (the writer's caller).
 */
public final class Cleanup {
    /**
     * @param keepDays days kept, today being one; 0 keeps every day
     * @param maxBytes all the files together at most; 0 for no limit
     */
    public record Limits(int keepDays, long maxBytes) {
        public static final Limits NONE = new Limits(0, 0);
    }

    /** A file as found. */
    public record Found(DrawLogFormat.LogFile file, long bytes) {
    }

    /** A file to delete, and why. */
    public record Delete(DrawLogFormat.LogFile file, boolean old) {
    }

    private Cleanup() {
    }

    /** The files to delete, oldest first. {@code open} (the file being written) is never one. */
    public static List<Delete> plan(List<Found> found, LocalDate today, Limits limits,
                                    @Nullable DrawLogFormat.LogFile open) {
        List<Found> left = new ArrayList<>(found);
        left.sort((a, b) -> a.file().compareTo(b.file()));
        List<Delete> out = new ArrayList<>();
        if (limits.keepDays() > 0) {
            // counted back from the day after the newest file (other than the one being written) when that is
            // earlier than today: a clock run far ahead (a machine started with a wrong date) would otherwise take
            // every file at once; after a long stop, old files go one day change later
            LocalDate newest = null;
            for (Found f : left) {
                if (!f.file().equals(open) && (newest == null || f.file().date().isAfter(newest))) {
                    newest = f.file().date();
                }
            }
            LocalDate from = newest != null && newest.plusDays(1).isBefore(today) ? newest.plusDays(1) : today;
            LocalDate first = from.minusDays(limits.keepDays() - 1L);
            for (java.util.Iterator<Found> it = left.iterator(); it.hasNext(); ) {
                Found f = it.next();
                if (f.file().date().isBefore(first) && !f.file().equals(open)) {
                    out.add(new Delete(f.file(), true));
                    it.remove();
                }
            }
        }
        if (limits.maxBytes() > 0) {
            long total = 0;
            for (Found f : left) {
                total += f.bytes();
            }
            for (Found f : left) {
                if (total <= limits.maxBytes()) {
                    break;
                }
                if (f.file().equals(open)) {
                    continue;
                }
                out.add(new Delete(f.file(), false));
                total -= f.bytes();
            }
        }
        return out;
    }
}
