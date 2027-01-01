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
        f.write(one, 0);
        f.write(two, 1);
        assertEquals(two, f.read(ME).record());
        assertEquals(one, RecordCodec.decode(Files.readAllBytes(dir.resolve("players/" + ME + ".json.old")), ME));
        assertFalse(Files.exists(dir.resolve("players/" + ME + ".json.tmp")));
    }

    @Test
    void aDamagedFileFallsBackToTheVersionBeforeAndIsKeptAside() throws IOException {
        RecordFiles f = files();
        UnlockRecord one = UnlockRecord.empty(ME).withBalance("credits", 1);
        f.write(one, 0);
        f.write(one.withBalance("credits", 2), 1);
        Files.writeString(f.file(ME), "{\"v\": 1, \"broken");
        RecordFiles.Read r = f.read(ME);
        assertEquals(one, r.record());
        assertTrue(r.writable());
        assertEquals(1, bad().size());
        assertEquals("{\"v\": 1, \"broken", Files.readString(bad().get(0)));
        // writing now leaves the damaged file where it was put
        f.write(r.record().withBalance("credits", 3), 0);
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
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 0);
        String later = Files.readString(f.file(ME)).replace("\"v\":" + RecordCodec.VERSION, "\"v\":" + (RecordCodec.VERSION + 1));
        Files.writeString(f.file(ME), later);
        RecordFiles.Read r = f.read(ME);
        assertFalse(r.writable());
        assertEquals(later, Files.readString(f.file(ME)));
        assertEquals(0, bad().size());
    }

    @Test
    void aSaveCutShortBetweenTheRenamesIsReadFromTheTemporaryFile() throws IOException {
        RecordFiles f = files();
        f.write(UnlockRecord.empty(ME).withBalance("credits", 1), 1);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 2), 2);
        // the crash: the current file already moved to the version before, the new one still the temporary file
        Files.move(f.file(ME), dir.resolve("players/" + ME + ".json.old"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.write(dir.resolve("players/" + ME + ".json.tmp"),
                RecordCodec.encode(UnlockRecord.empty(ME).withBalance("credits", 3), 3));
        RecordFiles.Read r = f.read(ME);
        assertEquals(3, r.record().balance("credits"));
        assertEquals(3, r.stamp());
        assertTrue(r.writable());
    }

    @Test
    void theVersionThatGoesWithThePlayersFileIsFoundByItsStamp() throws IOException {
        RecordFiles f = files();
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 4);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 12), 5);
        assertEquals(5, f.read(ME).stamp());
        assertEquals(5, f.withStamp(ME, 4).orElseThrow().record().balance("credits"));
        assertEquals(12, f.withStamp(ME, 5).orElseThrow().record().balance("credits"));
        assertTrue(f.withStamp(ME, 6).isEmpty());
        assertEquals(List.of(), log);
    }

    @Test
    void writingTheSameStampAgainKeepsTheVersionBefore() throws IOException {
        RecordFiles f = files();
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 6);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 12), 7);
        // changes made while the player is away do not change the stamp: the version with 6 must stay findable
        f.write(UnlockRecord.empty(ME).withBalance("credits", 112), 7);
        assertEquals(112, f.read(ME).record().balance("credits"));
        assertEquals(5, f.withStamp(ME, 6).orElseThrow().record().balance("credits"));
        assertFalse(Files.exists(dir.resolve("players/" + ME + ".json.tmp")));
        // going back to 6 and writing it pushes 7 out to the version before, as any other stamp would
        f.write(UnlockRecord.empty(ME).withBalance("credits", 105), 6);
        assertEquals(112, f.withStamp(ME, 7).orElseThrow().record().balance("credits"));
        assertEquals(105, f.withStamp(ME, 6).orElseThrow().record().balance("credits"));
    }

    @Test
    void aRecordOnlyEverWrittenWithOneStampStillKeepsTheVersionBefore() throws IOException {
        RecordFiles f = files();
        // a player who has never been on since: every change is written with the same stamp
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 0);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 8), 0);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 9), 0);
        Files.writeString(f.file(ME), "{\"v\": 1, \"broken");
        assertEquals(8, f.read(ME).record().balance("credits"));
    }

    @Test
    void aCurrentFileDamagedSinceItWasReadIsKeptAsideNotMadeTheVersionBefore() throws IOException {
        RecordFiles f = files();
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 6);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 12), 7);
        Files.writeString(f.file(ME), "{\"v\": 1, \"broken");
        f.write(UnlockRecord.empty(ME).withBalance("credits", 20), 8);
        assertEquals(5, f.withStamp(ME, 6).orElseThrow().record().balance("credits"));
        assertEquals(20, f.read(ME).record().balance("credits"));
        assertEquals(1, bad().size());
    }

    @Test
    void theCeilingIsTheHighestStampOfAnyOfThePlayersFiles() throws IOException {
        RecordFiles f = files();
        assertEquals(0, f.read(ME).ceiling());
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 6);
        f.write(UnlockRecord.empty(ME).withBalance("credits", 12), 7);
        assertEquals(7, f.read(ME).ceiling());
        assertEquals(7, f.withStamp(ME, 6).orElseThrow().ceiling());
        f.write(UnlockRecord.empty(ME).withBalance("credits", 5), 6);
        assertEquals(6, f.read(ME).stamp());
        assertEquals(7, f.read(ME).ceiling());
        Files.write(dir.resolve("players/" + ME + ".json.tmp"),
                RecordCodec.encode(UnlockRecord.empty(ME).withBalance("credits", 1), 9));
        assertEquals(9, f.read(ME).ceiling());
    }

    @Test
    void anEditedFavouriteOfALookNotUnlockedIsLeftOutNotTheRecord() throws IOException {
        RecordFiles f = files();
        UnlockRecord r = UnlockRecord.empty(ME).unlock("tiger").withFavorites(List.of("tiger"))
                .withFallback(new UnlockRecord.Look("tiger"));
        f.write(r, 0);
        Files.writeString(f.file(ME), Files.readString(f.file(ME)).replace("\"unlocked\":[\"tiger\"]",
                "\"unlocked\":[]"));
        RecordFiles.Read read = f.read(ME);
        assertEquals(UnlockRecord.empty(ME), read.record());
        assertEquals(1, log.size(), log.toString());
        assertEquals(0, bad().size());
    }

    private List<Path> bad() throws IOException {
        try (Stream<Path> s = Files.list(dir.resolve("players"))) {
            return s.filter(p -> p.getFileName().toString().contains(".bad-")).toList();
        }
    }
}
