package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Whether each row of the draw log stayed: worked out when the log is read, from the markers after the row (the log is
 * never changed afterwards). Rows go in in the order they were written; each is told to the listener as it goes in
 * ({@link Status#PENDING}, or already settled) and again whenever its status changes.
 *
 * <ul>
 * <li>A row is {@link Status#OK} once every save it needs ({@link Needs}, its {@code needs} column) came after it: the
 * player's own file ({@code saved <uuid> inv}), their unlock record ({@code saved <uuid> rec}), a full world save
 * that took it in ({@code save upto=<seq>} with {@code upto} at or after the row). A row whose {@code needs} is empty or
 * unknown is {@link Status#UNCHECKED}.</li>
 * <li>A run that did not stop (the next {@code start}, or {@code crash}) was killed: what it had not saved is
 * {@link Status#VOID}, rolled back with the world; except a row that only waited for a world save that had begun
 * ({@code saving upto=<seq>}) and not finished: level.dat may or may not have been written ({@link Status#UNCHECKED}).
 * </li>
 * <li>{@code stop} confirms nothing itself (the world save on the way down is its own {@code save}): what still waits
 * then was not written, or cannot be told ({@link Status#UNCHECKED}).</li>
 * <li>{@code dropped}: the player's record changed and was not written before the server stopped:
 * {@link Status#DROPPED}.</li>
 * <li>{@code mismatch}: the player's record did not go with their own data after a crash and was kept as it was, so
 * their rows that went void with that crash for the record may have stayed after all: {@link Status#UNCHECKED}.</li>
 * <li>{@code gap} (or, reading every row, a number skipped): saves may be among the rows missing, so a row waiting then
 * that would go void is {@link Status#UNCHECKED} instead.</li>
 * </ul>
 */
public final class DrawLogJudge {
    public enum Status {
        /** Not yet saved (the run is still going). */
        PENDING,
        /** Saved. */
        OK,
        /** Rolled back: the server was killed before it was saved. */
        VOID,
        /** The player's record could not be written before the server stopped. */
        DROPPED,
        /** Cannot be told from the log. */
        UNCHECKED;

        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Told each row as it goes in and each change of its status after. */
    public interface Listener {
        void status(Row row, @Nullable Status before, Status now);
    }

    /** Rows kept for a later {@code mismatch}, at most (the oldest go first). */
    static final int MOST_KEPT_VOID = 100_000;

    private static final class Waiting {
        final Row row;
        final long seq;
        @Nullable
        final UUID uuid;
        boolean inv;
        boolean rec;
        boolean world;
        /** No longer waiting (it may still be in an index, passed over there). */
        boolean settled;
        Status status = Status.PENDING;

        Waiting(Row row, @Nullable UUID uuid, Needs needs) {
            this.row = row;
            this.seq = row.seq();
            this.uuid = uuid;
            this.inv = needs.inv();
            this.rec = needs.rec();
            this.world = needs.world();
        }

        boolean done() {
            return !inv && !rec && !world;
        }
    }

    private final Listener listener;
    private final boolean everyRow;
    /**
     * The rows waiting, and indexes into them, so that each row costs about the same however many wait: by player
     * for their file and their record (a {@code saved} row settles a player's list at once), and in order for the world
     * (a {@code save} takes rows from the front up to its {@code upto}).
     */
    private final Set<Waiting> waiting = new LinkedHashSet<>();
    private final Map<UUID, List<Waiting>> waitingInv = new HashMap<>();
    private final Map<UUID, List<Waiting>> waitingRec = new HashMap<>();
    private final Deque<Waiting> waitingWorld = new ArrayDeque<>();
    /** The highest {@code upto} of a full save that began this run: rows up to it are in a save, maybe unfinished. */
    private long savingUpto = -1;
    /** Rows before this number were waiting when rows went missing this run. */
    private long gapAt = -1;
    /** Rows that went void needing the player's record, kept until the record says whether it went back too. */
    private final Map<UUID, List<Waiting>> voidForRecord = new HashMap<>();
    private final Deque<Waiting> voidOrder = new ArrayDeque<>();
    private long lastSeq = -1;
    private long gaps;
    private long missing;

    /**
     * @param everyRow whether every row is fed (a number skipped then means rows are missing); false when only some
     *                 are (one player's, and the markers)
     */
    public DrawLogJudge(Listener listener, boolean everyRow) {
        this.listener = listener;
        this.everyRow = everyRow;
    }

    /** Gaps seen ({@code gap} rows, and numbers skipped when every row is fed). */
    public long gaps() {
        return gaps;
    }

    /** Rows missing, as far as the gaps say. */
    public long missing() {
        return missing;
    }

    public void feed(Row row) {
        Kind kind = row.kind();
        if (kind == null) {
            return;
        }
        long seq = row.seq();
        // a gap row says itself which numbers are missing
        if (everyRow && kind != Kind.GAP && lastSeq >= 0 && seq > lastSeq + 1) {
            gap(seq - lastSeq - 1, seq);
        }
        // a number lower than the last (the log carried on from nothing after its end could not be read) starts again
        lastSeq = seq;
        UUID uuid = row.uuid();
        switch (kind) {
            // a start with rows still waiting: the run before did not stop, whether or not its crash row is here
            case START, CRASH -> killed();
            case STOP -> stopped();
            case SAVING -> savingUpto = Math.max(savingUpto, upto(row));
            case SAVE -> {
                long upto = upto(row);
                while (!waitingWorld.isEmpty() && waitingWorld.peekFirst().seq <= upto) {
                    Waiting w = waitingWorld.pollFirst();
                    if (!w.settled) {
                        w.world = false;
                        settle(w);
                    }
                }
            }
            case SAVED -> {
                if (uuid != null) {
                    String what = row.get(DrawLogFormat.NOTE);
                    if (what.equals(Needs.INV)) {
                        for (Waiting w : take(waitingInv, uuid)) {
                            w.inv = false;
                            settle(w);
                        }
                    } else if (what.equals(Needs.REC)) {
                        for (Waiting w : take(waitingRec, uuid)) {
                            w.rec = false;
                            settle(w);
                        }
                        // written again this run: its stamps were matched when it was read, before
                        voidForRecord.remove(uuid);
                    }
                }
            }
            case MISMATCH -> {
                if (uuid != null) {
                    for (Waiting w : take(voidForRecord, uuid)) {
                        if (w.status == Status.VOID) {
                            change(w, Status.UNCHECKED);
                        }
                    }
                }
            }
            case DROPPED -> {
                if (uuid != null) {
                    for (Waiting w : take(waitingRec, uuid)) {
                        if (!w.settled && w.rec) {
                            w.settled = true;
                            waiting.remove(w);
                            change(w, Status.DROPPED);
                        }
                    }
                }
            }
            case GAP -> gap(missingIn(row.get(DrawLogFormat.NOTE)), seq);
            default -> {
                Needs needs = Needs.parse(row.get(DrawLogFormat.NEEDS));
                Waiting w = new Waiting(row, uuid, needs);
                if (!needs.known()) {
                    w.status = Status.UNCHECKED;
                    listener.status(row, null, Status.UNCHECKED);
                } else if (w.done()) {
                    w.status = Status.OK;
                    listener.status(row, null, Status.OK);
                } else {
                    waiting.add(w);
                    if (w.inv && uuid != null) {
                        waitingInv.computeIfAbsent(uuid, u -> new ArrayList<>()).add(w);
                    }
                    if (w.rec && uuid != null) {
                        waitingRec.computeIfAbsent(uuid, u -> new ArrayList<>()).add(w);
                    }
                    if (w.world) {
                        waitingWorld.addLast(w);
                    }
                    listener.status(row, null, Status.PENDING);
                }
            }
        }
    }

    private static List<Waiting> take(Map<UUID, List<Waiting>> index, UUID uuid) {
        List<Waiting> l = index.remove(uuid);
        return l == null ? List.of() : l;
    }

    /**
     * No more rows. {@code live}: the last run is still going (rows waiting stay {@link Status#PENDING}); else they
     * cannot be told any more ({@link Status#UNCHECKED}).
     */
    public void finish(boolean live) {
        if (live) {
            return;
        }
        for (Waiting w : waiting) {
            change(w, Status.UNCHECKED);
        }
        clearRun();
    }

    private void killed() {
        for (Waiting w : waiting) {
            boolean onlyTheWorldBegun = !w.inv && !w.rec && w.world && w.seq <= savingUpto;
            if (w.seq < gapAt || onlyTheWorldBegun) {
                change(w, Status.UNCHECKED);
            } else {
                change(w, Status.VOID);
                if (w.rec && w.uuid != null) {
                    voidForRecord.computeIfAbsent(w.uuid, u -> new ArrayList<>()).add(w);
                    voidOrder.add(w);
                }
            }
        }
        clearRun();
        while (voidOrder.size() > MOST_KEPT_VOID) {
            Waiting old = voidOrder.poll();
            List<Waiting> of = voidForRecord.get(old.uuid);
            if (of != null) {
                of.remove(old);
                if (of.isEmpty()) {
                    voidForRecord.remove(old.uuid);
                }
            }
        }
    }

    /** The server stopped: what still waits was not written on the way down, or cannot be told. */
    private void stopped() {
        for (Waiting w : waiting) {
            change(w, Status.UNCHECKED);
        }
        clearRun();
    }

    private void clearRun() {
        for (Waiting w : waiting) {
            w.settled = true;
        }
        waiting.clear();
        waitingInv.clear();
        waitingRec.clear();
        waitingWorld.clear();
        savingUpto = -1;
        gapAt = -1;
    }

    private void settle(Waiting w) {
        if (!w.settled && w.done()) {
            w.settled = true;
            waiting.remove(w);
            change(w, Status.OK);
        }
    }

    /** {@code rows} went missing just before {@code at}: whatever waits then may have had its save among them. */
    private void gap(long rows, long at) {
        gaps++;
        missing += Math.max(0, rows);
        gapAt = Math.max(gapAt, at);
    }

    private void change(Waiting w, Status now) {
        Status before = w.status;
        if (before != now) {
            w.status = now;
            listener.status(w.row, before, now);
        }
    }

    /** The last row a {@code saving} or {@code save} row takes in ({@code upto=<seq>}); -1 when it does not say. */
    static long upto(Row row) {
        String note = row.get(DrawLogFormat.NOTE);
        if (!note.startsWith("upto=")) {
            return -1;
        }
        try {
            return Long.parseLong(note.substring(5));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** How many rows a gap row says are missing ({@code missing <from>-<to>}); 0 when it does not say. */
    static long missingIn(String note) {
        String s = note.startsWith("missing ") ? note.substring(8) : "";
        int dash = s.indexOf('-');
        if (dash <= 0) {
            return 0;
        }
        try {
            long from = Long.parseLong(s.substring(0, dash));
            long to = Long.parseLong(s.substring(dash + 1));
            return to >= from ? to - from + 1 : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** For tests: the status of each row fed, by seq, as it is now. */
    static Map<Long, Status> collect(List<Row> rows, boolean everyRow, boolean live) {
        Map<Long, Status> out = new LinkedHashMap<>();
        DrawLogJudge j = new DrawLogJudge((row, before, now) -> out.put(row.seq(), now), everyRow);
        rows.forEach(j::feed);
        j.finish(live);
        return out;
    }
}
