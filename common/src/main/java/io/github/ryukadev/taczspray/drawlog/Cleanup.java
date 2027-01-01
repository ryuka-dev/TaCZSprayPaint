package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Which of the draw log's files go: those older than {@code keep_days}, then the oldest while all of them together are
 * over {@code max_total_mb}. Days are counted back from the day the writer gives (see the writer: not moved by a
 * clock gone wrong). Only files named exactly as the log names them are ever counted or deleted, never the one being
 * written, and only when the server starts or the day changes (the writer's caller).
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

    /**
     * The files to delete, oldest first. {@code open} (the file being written) is never one.
     *
     * @param today the day counted back from: the writer's, which a clock gone wrong cannot move far ahead
     */
    public static List<Delete> plan(List<Found> found, LocalDate today, Limits limits,
                                    @Nullable DrawLogFormat.LogFile open) {
        List<Found> left = new ArrayList<>(found);
        left.sort((a, b) -> a.file().compareTo(b.file()));
        List<Delete> out = new ArrayList<>();
        if (limits.keepDays() > 0) {
            LocalDate first = today.minusDays(limits.keepDays() - 1L);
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
