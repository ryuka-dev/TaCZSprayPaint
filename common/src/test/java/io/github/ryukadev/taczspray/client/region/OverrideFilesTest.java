package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.region.OverrideFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The folder of override files: when it is read, and what of it is taken. */
class OverrideFilesTest {
    @TempDir
    Path dir;
    private final List<String> said = new ArrayList<>();
    private final AtomicLong epoch = new AtomicLong();

    private OverrideFiles files() {
        return new OverrideFiles(dir, UnlockFacts::known, epoch::get, said::add);
    }

    private void write(String name, String json) throws IOException {
        Files.writeString(dir.resolve(name), json);
    }

    @Test
    void itIsReadAgainWithTheResourcesAndNotBetween() throws IOException {
        write("a.json", "{\"pack:m4\": false}");
        OverrideFiles f = files();
        assertFalse(f.of("pack:m4").painted());
        assertNull(f.of("pack:ak"));
        write("a.json", "{\"pack:m4\": {\"full\": {\"exclude\": [\"a\"]}}, \"pack:ak\": false}");
        assertFalse(f.of("pack:m4").painted(), "as it was until the resources are loaded again");
        assertNull(f.of("pack:ak"));
        epoch.incrementAndGet();
        assertTrue(f.of("pack:m4").painted());
        assertNotNull(f.of("pack:ak"));
        Files.delete(dir.resolve("a.json"));
        epoch.incrementAndGet();
        assertNull(f.of("pack:m4"));
        assertEquals(List.of(), said);
    }

    @Test
    void withNoFolderThereIsNothingAndNothingToSay() {
        assertNull(new OverrideFiles(dir.resolve("nowhere"), UnlockFacts::known, epoch::get, said::add).of("pack:m4"));
        assertEquals(List.of(), said);
    }

    @Test
    void aBadFileCostsItselfAndIsSaidOnceForEachReading() throws IOException {
        write("a.json", "{\"pack:m4\"");
        write("b.json", "{\"pack:m4\": false, \"pack:odd\": 3}");
        write("c.txt", "{\"pack:ak\": false}");
        Files.createDirectory(dir.resolve("d.json"));
        write("e.json", " ".repeat(OverrideFile.MAX_BYTES + 1));
        OverrideFiles f = files();
        for (int i = 0; i < 5; i++) {
            assertNotNull(f.of("pack:m4"));
            assertNull(f.of("pack:ak"));
            assertNull(f.of("pack:odd"));
        }
        assertEquals(3, said.size(), said.toString());
        assertTrue(said.get(0).contains("a.json") && said.get(1).contains("b.json") && said.get(1).contains("pack:odd")
                && said.get(2).contains("e.json"), said.toString());
        epoch.incrementAndGet();
        f.of("pack:m4");
        assertEquals(6, said.size());
    }

    /** What the mod's own guns are painted by is not a player's to change: their pictures are made for it. */
    @Test
    void aGunTheModKnowsIsLeftAsItIs() throws IOException {
        write("a.json", "{\"tacz:ak47\": false, \"tacz:brand_new\": false, \"pack:ak47\": false}");
        OverrideFiles f = files();
        assertNull(f.of("tacz:ak47"));
        assertNotNull(f.of("tacz:brand_new"));
        assertNotNull(f.of("pack:ak47"));
        assertEquals(1, said.size());
        assertTrue(said.get(0).contains("tacz:ak47"));
    }

    @Test
    void theFirstFileByNameHasAGunAndSoManyAreRead() throws IOException {
        write("b.json", "{\"pack:m4\": false}");
        write("a.json", "{\"pack:m4\": {\"full\": {\"exclude\": [\"a\"]}}}");
        assertTrue(files().of("pack:m4").painted());
        assertEquals(1, said.size());
        said.clear();
        for (int i = 0; i < OverrideFiles.MAX_FILES; i++) {
            write(String.format("c%03d.json", i), "{\"pack:g" + i + "\": false}");
        }
        OverrideFiles f = files();
        assertNotNull(f.of("pack:g" + (OverrideFiles.MAX_FILES - 3)));
        assertNull(f.of("pack:g" + (OverrideFiles.MAX_FILES - 2)));
        assertEquals(2, said.size(), said.toString());
        said.clear();
        for (int file = 0; file < 2; file++) {
            StringBuilder many = new StringBuilder("{\"pack:x" + file + "\": false");
            for (int i = 0; i < 3000; i++) {
                many.append(", \"pack:y").append(file).append('_').append(i).append("\": false");
            }
            write("0" + file + ".json", many.append("}").toString());
        }
        f = files();
        assertNotNull(f.of("pack:y1_1000"));
        assertNull(f.of("pack:y1_2999"));
        assertEquals(1, said.size(), said.toString());
    }
}
