package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordFilesTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    @TempDir
    Path dir;
    private final List<String> log = new ArrayList<>();

    private RecordFiles files() {
        return new RecordFiles(dir.resolve("players"), log::add);
    }

    @Test
    void nothingYetIsAnEmptyWritableRecordQuietly() {
        RecordFiles.Read r = files().read(ME);
        assertEquals(UnlockRecord.empty(ME), r.record());
        assertTrue(r.writable());
        assertEquals(List.of(), log);
    }

    @Test
    void writesAndReadsBackKeepingTheVersionBefore() throws IOException {
        RecordFiles f = files();
        UnlockRecord one = UnlockRecord.empty(ME).withBalance("credits", 1);
        UnlockRecord two = one.withBalance("credits", 2);
        f.write(one);
        f.write(two);
        assertEquals(two, f.read(ME).record());
        assertEquals(one, RecordCodec.decode(Files.readAllBytes(dir.resolve("players/" + ME + ".json.old")), ME));
        assertFalse(Files.exists(dir.resolve("players/" + ME + ".json.tmp")));
    }

    @Test
    void aDamagedFileFallsBackToTheVersionBeforeAndIsKeptAside() throws IOException {
        RecordFiles f = files();
        UnlockRecord one = UnlockRecord.empty(ME).withBalance("credits", 1);
        f.write(one);
        f.write(one.withBalance("credits", 2));
        Files.writeString(f.file(ME), "{\"v\": 1, \"broken");
        RecordFiles.Read r = f.read(ME);
        assertEquals(one, r.record());
        assertTrue(r.writable());
        assertEquals(1, bad().size());
        assertEquals("{\"v\": 1, \"broken", Files.readString(bad().get(0)));
        // writing now leaves the damaged file where it was put
        f.write(r.record().withBalance("credits", 3));
        assertEquals(1, bad().size());
    }

    @Test
    void bothDamagedStartsANewRecordAndKeepsBoth() throws IOException {
        Files.createDirectories(dir.resolve("players"));
        Files.writeString(dir.resolve("players/" + ME + ".json"), "nope");
        Files.writeString(dir.resolve("players/" + ME + ".json.old"), "nope either");
        RecordFiles.Read r = files().read(ME);
        assertEquals(UnlockRecord.empty(ME), r.record());
        assertTrue(r.writable());
        assertEquals(2, bad().size());
    }

    @Test
    void aLaterVersionsFileIsLeftAloneAndNotWritten() throws IOException {
        RecordFiles f = files();
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5));
        String later = Files.readString(f.file(ME)).replace("\"v\":" + RecordCodec.VERSION, "\"v\":" + (RecordCodec.VERSION + 1));
        Files.writeString(f.file(ME), later);
        RecordFiles.Read r = f.read(ME);
        assertFalse(r.writable());
        assertEquals(later, Files.readString(f.file(ME)));
        assertEquals(0, bad().size());
    }

    private List<Path> bad() throws IOException {
        try (Stream<Path> s = Files.list(dir.resolve("players"))) {
            return s.filter(p -> p.getFileName().toString().contains(".bad-")).toList();
        }
    }
}
