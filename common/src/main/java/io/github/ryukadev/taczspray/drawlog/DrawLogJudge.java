package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Whether each row of the draw log stayed: worked out when the log is read, from the markers after the row (the log is
 * never changed afterwards). Rows go in in the order they were written; each is told to the listener as it goes in
 * ({@link Status#PENDING} or already settled) and again whenever its status changes.
 *
 * <ul>
 * <li>A row is {@link Status#OK} once the saves it needs came after it ({@link #needs}): the player's own file
 * ({@code saved inv}), their unlock record ({@code saved rec}), world saves ({@code save}). A {@code stop} is every
 * world save; a row still waiting then for its player's file or record was not written: {@link Status#UNCHECKED}.</li>
 * <li>A run that did not stop (the next {@code start}, or {@code crash}) was killed: what it had not saved is
 * {@link Status#VOID}, rolled back with the world.</li>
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

    /**
     * The saves that confirm a row.
     *
     * @param inv   the player's own file ({@code saved <uuid> inv})
     * @param rec   the player's unlock record ({@code saved <uuid> rec})
     * @param saves how many world saves ({@code save}) after it
     */
    public record Needs(boolean inv, boolean rec, int saves) {
        public static final Needs NONE = new Needs(false, false, 0);

        public boolean none() {
            return !inv && !rec && saves <= 0;
        }
    }

    /** Rows kept for a later {@code mismatch}, at most (the oldest go first). */
    static final int MOST_KEPT_VOID = 100_000;

    private static final class Waiting {
        final Row row;
        @Nullable
        final UUID uuid;
        boolean inv;
        boolean rec;
        int saves;
        /** Rows may be missing after it: not voided, but unchecked, when its run was killed. */
        boolean afterGap;
        Status status = Status.PENDING;

        Waiting(Row row, @Nullable UUID uuid, Needs needs) {
            this.row = row;
            this.uuid = uuid;
            this.inv = needs.inv();
            this.rec = needs.rec();
            this.saves = needs.saves();
        }
    }

    private final Listener listener;
    private final boolean everyRow;
    private final List<Waiting> waiting = new ArrayList<>();
    /** Rows that went void needing the player's record, kept until the record says whether it went back too. */
    private final Map<UUID, List<Waiting>> voidForRecord = new HashMap<>();
    private final Deque<Waiting> voidOrder = new ArrayDeque<>();
    @Nullable
    private UUID host;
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
            gap(seq - lastSeq - 1);
        }
        // a number lower than the last (the log carried on from nothing after its end could not be read) starts again
        lastSeq = seq;
        UUID uuid = row.uuid();
        switch (kind) {
            case START -> {
                // a start with rows still waiting: the run before did not stop, whether or not its crash row is here
                killed();
                host = uuid;
            }
            case CRASH -> killed();
            case STOP -> stopped();
            case SAVE -> {
                for (Waiting w : waiting) {
                    if (w.saves > 0) {
                        w.saves--;
                    }
                }
                settle();
            }
            case SAVED -> {
                if (uuid != null) {
                    boolean rec = row.get(DrawLogFormat.NOTE).equals("rec");
                    boolean inv = row.get(DrawLogFormat.NOTE).equals("inv");
                    for (Waiting w : waiting) {
                        if (uuid.equals(w.uuid)) {
                            w.inv &= !inv;
                            w.rec &= !rec;
                        }
                    }
                    if (rec) {
                        // written again this run: its stamps were matched when it was read, before
                        voidForRecord.remove(uuid);
                    }
                    settle();
                }
            }
            case MISMATCH -> {
                if (uuid != null) {
                    List<Waiting> back = voidForRecord.remove(uuid);
                    if (back != null) {
                        for (Waiting w : back) {
                            if (w.status == Status.VOID) {
                                change(w, Status.UNCHECKED);
                            }
                        }
                    }
                }
            }
            case DROPPED -> {
                if (uuid != null) {
                    for (Iterator<Waiting> it = waiting.iterator(); it.hasNext(); ) {
                        Waiting w = it.next();
                        if (uuid.equals(w.uuid) && w.rec) {
                            it.remove();
                            change(w, Status.DROPPED);
                        }
                    }
                }
            }
            case GAP -> gap(missingIn(row.get(DrawLogFormat.NOTE)));
            default -> {
                Needs needs = needs(row, host);
                Waiting w = new Waiting(row, uuid, needs);
                if (needs.none()) {
                    w.status = Status.OK;
                    listener.status(row, null, Status.OK);
                } else {
                    waiting.add(w);
                    listener.status(row, null, Status.PENDING);
                }
            }
        }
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
        waiting.clear();
    }

    private void killed() {
        for (Waiting w : waiting) {
            if (w.afterGap) {
                change(w, Status.UNCHECKED);
            } else {
                change(w, Status.VOID);
                if (w.rec && w.uuid != null) {
                    voidForRecord.computeIfAbsent(w.uuid, u -> new ArrayList<>()).add(w);
                    voidOrder.add(w);
                }
            }
        }
        waiting.clear();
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

    /** The server stopped and saved everything: what still waits for a player's file or record was not written. */
    private void stopped() {
        for (Waiting w : waiting) {
            change(w, w.inv || w.rec ? Status.UNCHECKED : Status.OK);
        }
        waiting.clear();
    }

    private void settle() {
        for (Iterator<Waiting> it = waiting.iterator(); it.hasNext(); ) {
            Waiting w = it.next();
            if (!w.inv && !w.rec && w.saves <= 0) {
                it.remove();
                change(w, Status.OK);
            }
        }
    }

    private void gap(long rows) {
        gaps++;
        missing += Math.max(0, rows);
        for (Waiting w : waiting) {
            w.afterGap = true;
        }
    }

    private void change(Waiting w, Status now) {
        Status before = w.status;
        if (before != now) {
            w.status = now;
            listener.status(w.row, before, now);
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

    // --- which saves a row needs

    /**
     * Which saves confirm a row: what the row says ({@link DrawLogFormat#NEEDS}, when its file has the column), else
     * worked out here.
     *
     * <p>TODO(decision A, decision B): this is the one place the open decisions land. B: whether rows say it themselves
     * (then {@link #needs(Row, UUID)} only reads the column, and {@link #byKind} moves to where rows are written). A:
     * when a single-player or LAN host's rows count as saved; for now as the design has it (only the second world save
     * after the row, or a stop: the save after one shows that one's level.dat was written), see {@link #HOST_SAVES}.
     */
    static Needs needs(Row row, @Nullable UUID host) {
        String said = row.get(DrawLogFormat.NEEDS);
        if (!said.isEmpty()) {
            return parse(said);
        }
        UUID uuid = row.uuid();
        if (uuid != null && uuid.equals(host)) {
            // TODO(decision A): the host's own file is not what the host is loaded from (level.dat is)
            return new Needs(false, false, HOST_SAVES);
        }
        return byKind(row);
    }

    /** TODO(decision A): how many world saves after a row confirm a host's row. */
    static final int HOST_SAVES = 2;

    /** The {@code needs} column read: {@code inv}, {@code rec}, {@code world}, comma-separated. */
    static Needs parse(String said) {
        boolean inv = false;
        boolean rec = false;
        int saves = 0;
        for (String part : said.split(",")) {
            switch (part.trim()) {
                case "inv" -> inv = true;
                case "rec" -> rec = true;
                case "world" -> saves = HOST_SAVES;
                default -> {
                }
            }
        }
        return new Needs(inv, rec, saves);
    }

    /**
     * What a row of a player who is not the host needs, by what it changed: their own file when it changed their
     * inventory (an item used up, a gun sprayed, cans given), their unlock record when it changed that (a draw,
     * an exchange, a balance, an unlock), a world save when it changed neither of a player's (a deposit's summary, the
     * scoreboard; a machine's player, whose items are in the world).
     */
    static Needs byKind(Row row) {
        Kind kind = row.kind();
        UUID uuid = row.uuid();
        if (kind == null || !kind.result()) {
            return Needs.NONE;
        }
        if (uuid == null || kind == Kind.DEPOSIT || row.get(DrawLogFormat.BY).equals("machine")) {
            return new Needs(false, false, 1);
        }
        boolean unlock = row.get(DrawLogFormat.MODE).equals("unlock");
        Payment pay = row.pay();
        boolean usedItem = pay != null && pay.item() && !row.flag(DrawLogFormat.FREE);
        return switch (kind) {
            case DRAW -> unlock ? new Needs(usedItem, true, 0) : new Needs(true, false, 0);
            case PICK, STRIP, GIVE -> new Needs(true, false, 0);
            case EXCHANGE, REFUND, BALANCE, UNLOCK, LOCK -> new Needs(false, true, 0);
            default -> new Needs(false, false, 1);
        };
    }

    /** The rows waiting now, for a reader that stops early. */
    List<Row> waiting() {
        List<Row> out = new ArrayList<>();
        for (Waiting w : waiting) {
            out.add(w.row);
        }
        return out;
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
