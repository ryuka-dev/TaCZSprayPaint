package io.github.ryukadev.taczspray.drawlog;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawLogFormatTest {
    @Test
    void aRowReadsBackAsWritten() {
        UUID u = UUID.fromString("00000000-0000-0000-0000-000000000001");
        Row r = Row.of(Kind.DRAW).player(u, "Steve").set(DrawLogFormat.SEQ, 12).set(DrawLogFormat.LOOK, "amethyst")
                .set(DrawLogFormat.CREDITS, -100).set(DrawLogFormat.WEAR, "0.0312").flag(DrawLogFormat.NEW, true);
        String line = DrawLogFormat.format(r);
        assertTrue(line.endsWith("\n"));
        assertEquals(DrawLogFormat.COLUMNS.size(), line.split("\t", -1).length);
        Row back = DrawLogFormat.parse(DrawLogFormat.COLUMNS, line.substring(0, line.length() - 1));
        assertNotNull(back);
        assertEquals(Kind.DRAW, back.kind());
        assertEquals(12, back.seq());
        assertEquals(u, back.uuid());
        assertEquals("Steve", back.get(DrawLogFormat.NAME));
        assertEquals(-100, back.number(DrawLogFormat.CREDITS, 0));
        assertEquals("0.0312", back.get(DrawLogFormat.WEAR));
        assertTrue(back.flag(DrawLogFormat.NEW));
    }

    @Test
    void textCannotBreakALineOrAColumn() {
        String cause = "shop\tbuy\nfake\tline\\x\r";
        String escaped = DrawLogFormat.escape(cause, false);
        assertFalse(escaped.contains("\t"));
        assertFalse(escaped.contains("\n"));
        assertFalse(escaped.contains("\r"));
        assertEquals(cause, DrawLogFormat.unescape(escaped));
        assertEquals("\u0001x", DrawLogFormat.unescape(DrawLogFormat.escape("\u0001x", false)));
        assertEquals("a\\u0001x", DrawLogFormat.escape("a\u0001x", false));
        // C1 controls and the ones that turn text around are written so that they show
        for (String c : List.of("\u0085", "\u202e", "\u2066", "\u200f", "\u061c", "\u2028", "\u2029", "\ufeff")) {
            String e = DrawLogFormat.escape("a" + c + "b", false);
            assertFalse(e.contains(c), e);
            assertEquals("a" + c + "b", DrawLogFormat.unescape(e));
        }
    }

    @Test
    void aFormulaIsKeptText() {
        for (String s : List.of("=HYPERLINK(\"x\")", "+1", "-2+3", "@SUM(A1)", "'quoted")) {
            String e = DrawLogFormat.escape(s, false);
            assertTrue(e.startsWith("'"), e);
            assertEquals(s, DrawLogFormat.unescape(e));
        }
        // numbers in number columns are written as they are
        assertEquals("-100", DrawLogFormat.escape("-100", true));
        assertEquals("'-1e5", DrawLogFormat.escape("-1e5", true));
        assertEquals("plain", DrawLogFormat.escape("plain", false));
    }

    @Test
    void valuesAreCutTo64Characters() {
        String longName = "x".repeat(100);
        assertEquals(64, DrawLogFormat.unescape(DrawLogFormat.escape(longName, false)).length());
        // by characters, not halves of one
        String faces = "😀".repeat(70);
        String cut = DrawLogFormat.unescape(DrawLogFormat.escape(faces, false));
        assertEquals(64, cut.codePointCount(0, cut.length()));
    }

    @Test
    void aLineWithAnotherNumberOfValuesDoesNotRead() {
        assertNull(DrawLogFormat.parse(DrawLogFormat.COLUMNS, "a\tb\tc"));
        assertNull(DrawLogFormat.columns("not a header", "time\tseq\tkind"));
        assertEquals(List.of("seq", "kind", "x"), DrawLogFormat.columns(DrawLogFormat.HEADER, "seq\tkind\tx"));
        // a file with other columns is read by name
        Row r = DrawLogFormat.parse(List.of("kind", "x", "seq"), "draw\tq\t7");
        assertNotNull(r);
        assertEquals(7, r.seq());
        assertEquals("q", r.get("x"));
    }

    @Test
    void onlyTheLogsOwnNamesAreItsFiles() {
        assertEquals(new DrawLogFormat.LogFile(LocalDate.of(2026, 12, 15), 1),
                DrawLogFormat.LogFile.of("draws-2026-12-15.tsv"));
        assertEquals(2, DrawLogFormat.LogFile.of("draws-2026-12-15-2.tsv").part());
        for (String no : List.of("draws-2026-13-01.tsv", "draws-2026-12-15.tsv.bak", "draws-2026-12-15-1.tsv",
                "draws-2026-12-15-02.tsv", "Draws-2026-12-15.tsv", "draws-26-12-15.tsv", "notes.txt",
                "draws-2026-02-30.tsv")) {
            assertNull(DrawLogFormat.LogFile.of(no), no);
        }
        assertEquals(List.of("draws-2026-12-14.tsv", "draws-2026-12-15.tsv", "draws-2026-12-15-2.tsv"),
                DrawLogFormat.files(List.of("draws-2026-12-15-2.tsv", "x", "draws-2026-12-15.tsv",
                        "draws-2026-12-14.tsv")).stream().map(DrawLogFormat.LogFile::name).toList());
    }

    @Test
    void theTimeHasTheServersOffset() {
        String t = DrawLogFormat.time(Instant.parse("2026-12-15T10:00:00.700Z"), ZoneOffset.ofHours(8));
        assertEquals("2026-12-15T18:00:00+08:00", t);
        assertEquals(Instant.parse("2026-12-15T10:00:00Z"), DrawLogFormat.time(t).toInstant());
    }
}
