package io.github.ryukadev.taczspray.drawlog;

import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One server run's draw log: the writer, the queries and what the markers need to know. The loaders make one as the
 * server starts (when the log is on) and drop it as it stops; everything happens on the server thread.
 *
 * <p>A player's {@code saved} rows are written only while a row of theirs is waiting for one (a player who drew
 * nothing since their last save adds nothing to the log at each autosave).
 */
public final class DrawLogSession {
    /** Reading for queries, each tick at most. */
    static final long BUDGET_NANOS = 1_000_000L;
    /** A tick that took longer than this (from the end of one to the end of the next) was late: no reading after it. */
    static final long LATE_NANOS = 55_000_000L;
    /** Ticks in a row reading is put off for being late, at most (a server always late still answers). */
    static final int MOST_PUT_OFF = 20;
    public static final long HISTORY_COOLDOWN_NANOS = 30_000_000_000L;

    private final DrawLogWriter writer;
    private final DrawLogQueries queries;
    private final LogClock clock;
    private final Set<UUID> awaitingInv = new HashSet<>();
    private final Set<UUID> awaitingRec = new HashSet<>();
    private final Map<UUID, Long> lastHistory = new HashMap<>();
    private long lastTick;
    private boolean ticked;
    private int putOff;
    @Nullable
    private UUID host;
    /** A full world save began and its {@code save} row is not written yet. */
    private boolean saving;
    private long savingUpto;

    public DrawLogSession(Path dir, LogClock clock, Logger log, Supplier<Cleanup.Limits> limits) {
        this.clock = clock;
        this.writer = new DrawLogWriter(dir, clock, log, limits);
        this.queries = new DrawLogQueries(dir, clock, log);
    }

    /**
     * Starts the run.
     *
     * @param host a single-player or LAN game's host, written on the {@code start} row; null on a dedicated server
     * @param mode {@link DrawRows#SPRAY} or {@link DrawRows#UNLOCK}
     */
    public void start(@Nullable UUID host, @Nullable String hostName, String mode) {
        this.host = host;
        writer.start(Row.of(Kind.START).player(host, hostName).set(DrawLogFormat.MODE, mode));
        queries.liveRun(writer.run());
    }

    /** Ends the run without a stop row (it reads as killed), and lets go of every file: a run never told it stopped. */
    public void abandon() {
        writer.abandon();
        queries.liveRun(-1);
        queries.clear();
    }

    public void stop() {
        writer.stop();
        queries.liveRun(-1);
        queries.clear();
    }

    /**
     * The rows of one payment (or one row); each result row is told which saves confirm it ({@link Needs#of}). Gives
     * the payment's {@code ref} (null when nothing was written).
     */
    @Nullable
    public String write(List<Row> rows) {
        if (rows.isEmpty()) {
            return null;
        }
        for (Row r : rows) {
            UUID u = r.uuid();
            Kind k = r.kind();
            if (k != null && k.result()) {
                Needs needs = Needs.of(r, u != null && u.equals(host));
                r.set(DrawLogFormat.NEEDS, needs == null ? null : needs.format());
                if (u != null) {
                    awaitingInv.add(u);
                    awaitingRec.add(u);
                }
            }
        }
        return writer.write(rows);
    }

    @Nullable
    public String write(Row row) {
        return write(List.of(row));
    }

    /** Rows written until {@link #release} go out in one flush (an admin's change of many players). */
    public void hold() {
        writer.hold();
    }

    public void release() {
        writer.release();
    }

    /**
     * The server is stopping as asked: a save left begun (the game paused, its save row waiting for a tick that never
     * came) is forgotten, so that the save on the way down takes in every row up to then.
     */
    public void stopping() {
        saving = false;
    }

    /** Minecraft wrote the player's own file. */
    public void playerSaved(UUID player) {
        if (awaitingInv.remove(player)) {
            writer.write(DrawLogWriter.saved(player, "inv"));
        }
    }

    /** The player's unlock record was written. */
    public void recordWritten(UUID player) {
        if (awaitingRec.remove(player)) {
            writer.write(DrawLogWriter.saved(player, "rec"));
        }
    }

    /** The player's unlock record did not go with their own data and no version of it did: kept as it was. */
    public void mismatch(UUID player) {
        writer.write(Row.of(Kind.MISMATCH).set(DrawLogFormat.UUID, player));
    }

    /** The player's unlock record changed and could not be written before the server stopped. */
    public void dropped(UUID player) {
        writer.write(Row.of(Kind.DROPPED).set(DrawLogFormat.UUID, player));
    }

    /**
     * A full world save is going on (the server says it is saving as a player's file or the overworld is written):
     * the first time in a save, a {@link Kind#SAVING} row takes in the rows written so far. Rows written after this
     * (by handlers running during the save) are not in its snapshot of the host.
     */
    public void saveGoingOn() {
        if (!saving) {
            saving = true;
            savingUpto = writer.lastSeq();
            writer.write(Row.of(Kind.SAVING).set(DrawLogFormat.NOTE, "upto=" + savingUpto));
        }
    }

    /** The end of a tick when the server is not saving: a full save that began has returned, level.dat and all. */
    public void saveDone() {
        if (saving) {
            saving = false;
            writer.write(Row.of(Kind.SAVE).set(DrawLogFormat.NOTE, "upto=" + savingUpto));
        }
    }

    /**
     * The overworld is closed as the server stops, which it only does once its last save returned: that save is
     * written. A save not seen begin takes in every row so far.
     */
    public void worldClosed() {
        long upto = saving ? savingUpto : writer.lastSeq();
        saving = false;
        writer.write(Row.of(Kind.SAVE).set(DrawLogFormat.NOTE, "upto=" + upto));
    }

    /** Reads for the queries waiting, unless the server is behind (the last tick was late). Each tick's end. */
    public void tick() {
        long now = clock.nanos();
        boolean late = ticked && now - lastTick > LATE_NANOS;
        lastTick = now;
        ticked = true;
        if (queries.waiting() == 0) {
            putOff = 0;
            return;
        }
        if (late && putOff < MOST_PUT_OFF) {
            putOff++;
            return;
        }
        putOff = 0;
        queries.tick(BUDGET_NANOS);
    }

    /** Whether the player may look at their history now (at most once every 30 seconds). */
    public boolean historyAllowed(UUID player) {
        Long last = lastHistory.get(player);
        return last == null || clock.nanos() - last >= HISTORY_COOLDOWN_NANOS;
    }

    /** The player's look at their history was queued: the 30 seconds start now. */
    public void historyQueued(UUID player) {
        lastHistory.put(player, clock.nanos());
    }

    /** Seconds until the player may look at their history again. */
    public long historyWait(UUID player) {
        Long last = lastHistory.get(player);
        if (last == null) {
            return 0;
        }
        long left = HISTORY_COOLDOWN_NANOS - (clock.nanos() - last);
        return Math.max(1, (left + 999_999_999L) / 1_000_000_000L);
    }

    public DrawLogQueries queries() {
        return queries;
    }

    public DrawLogWriter writer() {
        return writer;
    }
}
