package io.github.ryukadev.taczspray.client.region;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LastGunsTest {
    private static final Set<String> OWN = Set.of("ak47", "m4a1", "awp");

    @TempDir
    Path dir;

    private Path file() {
        return dir.resolve("kept").resolve("last-guns.txt");
    }

    private void write(String text) throws IOException {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), text);
    }

    @Test
    void theNextGameHasThemInTheOrderAskedFor() {
        LastGuns a = new LastGuns(file(), OWN);
        assertEquals(List.of(), a.before());
        assertFalse(a.unwritten());
        a.asked("m4a1");
        a.asked("awp");
        assertTrue(a.unwritten());
        assertFalse(Files.exists(file()), "not before it is to be written");
        a.write();
        assertFalse(a.unwritten());
        a.asked("m4a1");
        assertFalse(a.unwritten(), "it is in there");
        assertEquals(List.of(), a.before(), "what this game asks for is for the next");
        LastGuns b = new LastGuns(file(), OWN);
        b.asked("ak47");
        b.write();
        assertEquals(List.of("m4a1", "awp"), b.before(), "asked for before this game's took their place");
        assertEquals(List.of("ak47"), new LastGuns(file(), OWN).before());
    }

    @Test
    void onlyNamesOfTheModsOwnGunsAreTaken() throws IOException {
        write("../../m4a1\nak47\r\nAK47\n\nawp extra\nC:\\ak47\nawp\nak47\n\0\n");
        assertEquals(List.of("ak47", "awp"), new LastGuns(file(), OWN).before());
        LastGuns a = new LastGuns(file(), OWN);
        a.asked("../m4a1");
        a.asked("pack:m4");
        a.write();
        assertEquals(List.of("ak47", "awp"), new LastGuns(file(), OWN).before(), "nor written");
    }

    @Test
    void aFileTooLongIsNotRead() throws IOException {
        write("ak47\n" + "\n".repeat(LastGuns.MAX_BYTES));
        assertEquals(List.of(), new LastGuns(file(), OWN).before());
        Files.delete(file());
        Files.createDirectory(file());
        assertEquals(List.of(), new LastGuns(file(), OWN).before(), "nor one that is none");
    }

    @Test
    void thereAreOnlySoMany() throws IOException {
        List<String> many = IntStream.range(0, 40).mapToObj(i -> "gun" + i).toList();
        LastGuns a = new LastGuns(file(), Set.copyOf(many));
        many.forEach(a::asked);
        a.write();
        many.forEach(a::asked);
        assertFalse(a.unwritten(), "the others are not in it, and not waited for");
        assertEquals(many.subList(0, LastGuns.MOST), new LastGuns(file(), Set.copyOf(many)).before());
        write(many.stream().collect(Collectors.joining("\n")));
        assertEquals(LastGuns.MOST, new LastGuns(file(), Set.copyOf(many)).before().size());
        try (var files = Files.list(file().getParent())) {
            assertEquals(List.of("last-guns.txt"), files.map(f -> f.getFileName().toString()).toList());
        }
    }

    @Test
    void aFolderThatCannotBeWrittenCostsNothing() throws IOException {
        Files.writeString(dir.resolve("kept"), "a file where the folder would be");
        LastGuns a = new LastGuns(file(), OWN);
        a.asked("ak47");
        a.write();
        assertFalse(a.unwritten(), "not tried again until another is asked for");
        assertEquals(List.of(), a.before());
        assertFalse(Files.exists(file()));
        assertTrue(Files.isRegularFile(dir.resolve("kept")));
    }
}
