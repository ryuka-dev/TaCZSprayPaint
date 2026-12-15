package io.github.ryukadev.taczspray.drawlog;

import java.time.Instant;
import java.time.ZoneId;

/** The time the draw log goes by: the moment rows are stamped with, the server's zone, and a clock for intervals. */
public interface LogClock {
    Instant now();

    ZoneId zone();

    /** For intervals only: a monotonic clock, never a source of numbers for a draw. */
    long nanos();

    LogClock SYSTEM = new LogClock() {
        @Override
        public Instant now() {
            return Instant.now();
        }

        @Override
        public ZoneId zone() {
            return ZoneId.systemDefault();
        }

        @Override
        public long nanos() {
            return System.nanoTime();
        }
    };
}
