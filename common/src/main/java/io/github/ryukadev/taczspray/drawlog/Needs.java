package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Which saves confirm a row ({@link DrawLogFormat#NEEDS}), decided as the row is written, when it is known who the
 * player is and what the row changed: {@code inv} the player's own file (vanilla reported writing it:
 * {@code saved <uuid> inv}), {@code rec} their unlock record ({@code saved <uuid> rec}), {@code world} a full world
 * save that took the row in ({@code save upto=<seq>}). Joined with {@code +}.
 *
 * @param known false when the column was empty or had a word this version does not know: such a row cannot be told
 */
public record Needs(boolean inv, boolean rec, boolean world, boolean known) {
    public static final String INV = "inv";
    public static final String REC = "rec";
    public static final String WORLD = "world";
    public static final Needs UNKNOWN = new Needs(false, false, false, false);

    /**
     * What a row needs. A single-player or LAN host is loaded from level.dat, not from their own file, so their rows
     * need the world save (and their record too, when the row changed it: the host's record is written in that same
     * save, before level.dat). Anyone else's: their own file when the row changed their inventory (an item used up, a
     * gun sprayed, cans given), their record when it changed that (a draw, an exchange, a balance, an unlock). A row
     * of no player of their own (a deposit's summary: the scoreboard) or of a machine's player (its items are in the
     * world): the world save. Markers need nothing ({@code null}).
     *
     * @param host whether the row's player is this game's host
     */
    @Nullable
    public static Needs of(Row row, boolean host) {
        Kind kind = row.kind();
        if (kind == null || !kind.result()) {
            return null;
        }
        UUID uuid = row.uuid();
        if (uuid == null || kind == Kind.DEPOSIT || row.get(DrawLogFormat.BY).equals(DrawRows.MACHINE)) {
            return new Needs(false, false, true, true);
        }
        boolean unlock = row.get(DrawLogFormat.MODE).equals(DrawRows.UNLOCK);
        Payment pay = row.pay();
        boolean usedItem = pay != null && pay.item() && !row.flag(DrawLogFormat.FREE);
        boolean inv;
        boolean rec;
        switch (kind) {
            case DRAW -> {
                inv = !unlock || usedItem;
                rec = unlock;
            }
            case PICK, STRIP, GIVE -> {
                inv = true;
                rec = false;
            }
            default -> {
                // EXCHANGE, REFUND, BALANCE, UNLOCK, LOCK
                inv = false;
                rec = true;
            }
        }
        if (host) {
            return new Needs(false, rec, true, true);
        }
        return new Needs(inv, rec, false, true);
    }

    /** The column's value. */
    public String format() {
        List<String> parts = new ArrayList<>(3);
        if (inv) {
            parts.add(INV);
        }
        if (rec) {
            parts.add(REC);
        }
        if (world) {
            parts.add(WORLD);
        }
        return String.join("+", parts);
    }

    /** The column read back; {@link #UNKNOWN} when it is empty or has a word this version does not know. */
    public static Needs parse(String column) {
        if (column.isEmpty()) {
            return UNKNOWN;
        }
        boolean inv = false;
        boolean rec = false;
        boolean world = false;
        for (String part : column.split("\\+", -1)) {
            switch (part) {
                case INV -> inv = true;
                case REC -> rec = true;
                case WORLD -> world = true;
                default -> {
                    return UNKNOWN;
                }
            }
        }
        return new Needs(inv, rec, world, true);
    }
}
