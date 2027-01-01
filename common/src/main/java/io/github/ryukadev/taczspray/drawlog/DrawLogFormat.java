package io.github.ryukadev.taczspray.drawlog;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The draw log's files: {@code <world>/taczspray/drawlog/draws-<date>.tsv}, one a day (a second one the same day,
 * {@code draws-<date>-2.tsv}, only when a file of that day has other columns). Tab-separated, UTF-8, one row a line. A
 * file starts with {@link #HEADER} and a line of column names; rows are read by those names, so a later version may add
 * or reorder columns and older files still read.
 *
 * <p>Every value is cut to {@link #MOST_CHARS} characters, then {@code \ tab newline return} are escaped
 * ({@code \\ \t \n \r}, other control characters and bidirectional controls {@code \}{@code uXXXX}), and a value that would start with
 * {@code = + - @ '} gets a {@code '} in front, so that a spreadsheet does not take it for a formula (reading takes one
 * off). The number columns ({@link #NUMBERS}) are written as they are when they are plain numbers.
 */
public final class DrawLogFormat {
    public static final int VERSION = 1;
    public static final String HEADER = "# taczspray drawlog " + VERSION;
    static final String HEADER_PREFIX = "# taczspray drawlog ";
    public static final int MOST_CHARS = 64;

    public static final String TIME = "time";
    public static final String SEQ = "seq";
    public static final String RUN = "run";
    public static final String KIND = "kind";
    public static final String UUID = "uuid";
    public static final String NAME = "name";
    public static final String MODE = "mode";
    public static final String PAY = "pay";
    public static final String POOL = "pool";
    /** Rows of one payment share it (a ten's ten, the case's and the pick's): the first row's seq, or a ten's nonce. */
    public static final String REF = "ref";
    /** Which of a payment's results (0 first). */
    public static final String SLOT = "slot";
    public static final String LOOK = "look";
    public static final String GRADE = "grade";
    public static final String WEAR = "wear";
    /** Spray mode: where the pattern sits and where the wear falls, {@code <pattern>/<wear>}. */
    public static final String NOS = "nos";
    /** Unlock mode: 1 when the pattern was new to the player. */
    public static final String NEW = "new";
    /** Unlock mode: 1 when the pity forced the grade. */
    public static final String PITY = "pity";
    /** The pigment a duplicate should give (the {@link Kind#REFUND} row says what was added). */
    public static final String OWED = "owed";
    /** Change of paint credits (signed), on a payment's first row, and the balance after. */
    public static final String CREDITS = "credits";
    public static final String CREDITS_AFTER = "credits_after";
    public static final String PIGMENT = "pigment";
    public static final String PIGMENT_AFTER = "pigment_after";
    public static final String GUN = "gun";
    /** Spray mode: the finish the gun had before, {@code <look>:<grade>:<wear>}. */
    public static final String REPLACED = "replaced";
    /** Who started it: {@code player}, a command source's name, {@code template}, {@code api}, {@code machine}. */
    public static final String BY = "by";
    /** 1 when the item was not used up (creative mode). */
    public static final String FREE = "free";
    public static final String NOTE = "note";
    /** Which saves confirm the row ({@link Needs}): {@code inv}, {@code rec}, {@code world}, joined with {@code +}. */
    public static final String NEEDS = "needs";

    /** The columns written, in order. Reading goes by each file's own header, so changing this keeps old files readable. */
    public static final List<String> COLUMNS = List.of(TIME, SEQ, RUN, KIND, UUID, NAME, MODE, PAY, POOL, REF, SLOT,
            LOOK, GRADE, WEAR, NOS, NEW, PITY, OWED, CREDITS, CREDITS_AFTER, PIGMENT, PIGMENT_AFTER, GUN, REPLACED, BY,
            FREE, NEEDS, NOTE);
    static final Set<String> NUMBERS = Set.of(SEQ, RUN, SLOT, GRADE, WEAR, NEW, PITY, OWED, CREDITS, CREDITS_AFTER,
            PIGMENT, PIGMENT_AFTER, FREE);
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]{1,19}(\\.[0-9]{1,12})?");
    private static final Pattern FILE = Pattern.compile("draws-([0-9]{4}-[0-9]{2}-[0-9]{2})(?:-([2-9]|[1-9][0-9]{1,3}))?\\.tsv");

    private DrawLogFormat() {
    }

    /** The two lines a file starts with. */
    public static String header(List<String> columns) {
        return HEADER + "\n" + String.join("\t", columns) + "\n";
    }

    /** A file's columns from its first two lines; null when it is not a draw log a version can read. */
    @Nullable
    public static List<String> columns(String first, String second) {
        if (!first.startsWith(HEADER_PREFIX)) {
            return null;
        }
        List<String> columns = Arrays.asList(second.split("\t", -1));
        return columns.contains(SEQ) && columns.contains(KIND) ? List.copyOf(columns) : null;
    }

    /** A row as a line, newline and all, with {@link #COLUMNS}. */
    public static String format(Row row) {
        return format(row, COLUMNS);
    }

    static String format(Row row, List<String> columns) {
        StringBuilder b = new StringBuilder(160);
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                b.append('\t');
            }
            String c = columns.get(i);
            b.append(escape(row.get(c), NUMBERS.contains(c)));
        }
        return b.append('\n').toString();
    }

    public static byte[] bytes(Row row) {
        return format(row).getBytes(StandardCharsets.UTF_8);
    }

    /** A line (without its newline) read with a file's columns; null when it has another number of values. */
    @Nullable
    public static Row parse(List<String> columns, String line) {
        String[] parts = line.split("\t", -1);
        if (parts.length != columns.size()) {
            return null;
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty()) {
                values.put(columns.get(i), unescape(parts[i]));
            }
        }
        return Row.read(values);
    }

    /** One value as written: cut, escaped, kept from being a formula. */
    public static String escape(String raw, boolean number) {
        if (number && NUMBER.matcher(raw).matches()) {
            return raw;
        }
        String cut = raw.codePointCount(0, raw.length()) > MOST_CHARS
                ? raw.substring(0, raw.offsetByCodePoints(0, MOST_CHARS)) : raw;
        StringBuilder b = new StringBuilder(cut.length() + 2);
        for (int i = 0; i < cut.length(); i++) {
            char c = cut.charAt(i);
            switch (c) {
                case '\\' -> b.append("\\\\");
                case '\t' -> b.append("\\t");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                default -> {
                    if (hidden(c)) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
                }
            }
        }
        if (b.length() > 0 && "=+-@'".indexOf(b.charAt(0)) >= 0) {
            b.insert(0, '\'');
        }
        return b.toString();
    }

    /**
     * Characters written as {@code \}{@code uXXXX}: control characters (C0, DEL, C1), the ones that turn the order
     * text is shown in around (bidirectional marks, embeddings, overrides, isolates), the line and paragraph separators
     * some editors break lines at, and the byte order mark: any of them could make a line in an editor or a console
     * look like another.
     */
    static boolean hidden(char c) {
        return c < 0x20 || c >= 0x7f && c <= 0x9f || c == 0x200e || c == 0x200f || c >= 0x202a && c <= 0x202e
                || c >= 0x2066 && c <= 0x2069 || c == 0x061c || c == 0x2028 || c == 0x2029 || c == 0xfeff;
    }

    /** {@link #escape} undone (an escape it does not know is kept as written). */
    public static String unescape(String field) {
        String s = field.startsWith("'") ? field.substring(1) : field;
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(i + 1);
            switch (n) {
                case '\\' -> {
                    b.append('\\');
                    i++;
                }
                case 't' -> {
                    b.append('\t');
                    i++;
                }
                case 'n' -> {
                    b.append('\n');
                    i++;
                }
                case 'r' -> {
                    b.append('\r');
                    i++;
                }
                case 'u' -> {
                    if (hex(s, i + 2, i + 6)) {
                        b.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                        i += 5;
                    } else {
                        b.append(c);
                    }
                }
                default -> b.append(c);
            }
        }
        return b.toString();
    }

    private static boolean hex(String s, int from, int to) {
        if (to > s.length()) {
            return false;
        }
        for (int i = from; i < to; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** The time column: the moment to the second, with the server's offset. */
    public static String time(Instant at, ZoneId zone) {
        return OffsetDateTime.ofInstant(at, zone).truncatedTo(ChronoUnit.SECONDS)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /** The time column read back; null when it is not one. */
    @Nullable
    public static OffsetDateTime time(String column) {
        try {
            return OffsetDateTime.parse(column, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** One of the log's files: its day, and which of that day's (1 the first). */
    public record LogFile(LocalDate date, int part) implements Comparable<LogFile> {
        public String name() {
            return "draws-" + date + (part > 1 ? "-" + part : "") + ".tsv";
        }

        /** The file a name is, or null when it is not exactly a log file's name (nothing else is ever deleted). */
        @Nullable
        public static LogFile of(String name) {
            Matcher m = FILE.matcher(name);
            if (!m.matches()) {
                return null;
            }
            try {
                LocalDate date = LocalDate.parse(m.group(1));
                LogFile f = new LogFile(date, m.group(2) == null ? 1 : Integer.parseInt(m.group(2)));
                return f.name().equals(name) ? f : null;
            } catch (DateTimeParseException | NumberFormatException e) {
                return null;
            }
        }

        @Override
        public int compareTo(LogFile o) {
            int c = date.compareTo(o.date);
            return c != 0 ? c : Integer.compare(part, o.part);
        }
    }

    /** The names, as log files, oldest first; other names are left out. */
    public static List<LogFile> files(Iterable<String> names) {
        List<LogFile> out = new ArrayList<>();
        for (String n : names) {
            LogFile f = LogFile.of(n);
            if (f != null) {
                out.add(f);
            }
        }
        out.sort(null);
        return out;
    }
}
