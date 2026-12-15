package io.github.ryukadev.taczspray.drawlog;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A clock the test moves. */
final class TestClock implements LogClock {
    Instant now = Instant.parse("2026-12-15T10:00:00Z");
    long nanos = 1_000_000_000L;
    /** Added to {@link #nanos} each time it is read (a clock that runs on its own). */
    long step;
    ZoneId zone = ZoneOffset.ofHours(8);

    @Override
    public Instant now() {
        return now;
    }

    @Override
    public ZoneId zone() {
        return zone;
    }

    @Override
    public long nanos() {
        nanos += step;
        return nanos;
    }

    void seconds(long s) {
        now = now.plusSeconds(s);
        nanos += s * 1_000_000_000L;
    }
}
