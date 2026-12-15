package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One row of the draw log: its values by column name ({@link DrawLogFormat#COLUMNS}). A row read from a file keeps the
 * columns that file had, so a file written with another set of columns is read by name. Values are plain text; "" is
 * the same as missing.
 */
public final class Row {
    private final Map<String, String> values;
    /** A machine's player's row: known as it is made, never read from what is written ({@link Needs#of}). */
    private boolean machine;

    private Row(Map<String, String> values) {
        this.values = values;
    }

    /** A new row of this kind, to fill in. */
    public static Row of(Kind kind) {
        Row r = new Row(new LinkedHashMap<>());
        r.set(DrawLogFormat.KIND, kind.code());
        return r;
    }

    /** A row as read: the values by column name. */
    static Row read(Map<String, String> values) {
        return new Row(values);
    }

    /** Sets a column; a null value clears it. Returns this row. */
    public Row set(String column, @Nullable Object value) {
        if (value == null) {
            values.remove(column);
        } else {
            values.put(column, value.toString());
        }
        return this;
    }

    /** Marks the row a machine's player's (a fake player: its items are in the world). */
    public Row machine(boolean machine) {
        this.machine = machine;
        return this;
    }

    public boolean machine() {
        return machine;
    }

    public Row player(@Nullable UUID uuid, @Nullable String name) {
        return set(DrawLogFormat.UUID, uuid).set(DrawLogFormat.NAME, name);
    }

    /** {@code "1"} or {@code "0"}. */
    public Row flag(String column, boolean on) {
        return set(column, on ? "1" : "0");
    }

    public String get(String column) {
        return values.getOrDefault(column, "");
    }

    public boolean has(String column) {
        return !get(column).isEmpty();
    }

    public Map<String, String> values() {
        return Collections.unmodifiableMap(values);
    }

    /** The kind, or null for one this version does not know. */
    @Nullable
    public Kind kind() {
        return Kind.of(get(DrawLogFormat.KIND));
    }

    @Nullable
    public Payment pay() {
        return Payment.of(get(DrawLogFormat.PAY));
    }

    /** The sequence number; -1 when missing or not a number. */
    public long seq() {
        return number(DrawLogFormat.SEQ, -1);
    }

    @Nullable
    public UUID uuid() {
        String s = get(DrawLogFormat.UUID);
        if (s.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A whole number column; {@code otherwise} when it is missing or not one. */
    public long number(String column, long otherwise) {
        String s = get(column);
        if (s.isEmpty()) {
            return otherwise;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    public boolean flag(String column) {
        return get(column).equals("1");
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
