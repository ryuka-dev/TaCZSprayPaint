package io.github.ryukadev.taczspray.region;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** {@link RegionFreeze#swap}: the tables are put in place all together, or none of them. */
class RegionFreezeSwapTest {
    @TempDir
    Path dir;

    private List<String> names() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void everyFileIsPutInPlace() throws IOException {
        Path a = Files.writeString(dir.resolve("a.json"), "old a");
        Path b = Files.writeString(dir.resolve("b.json"), "old b");
        Map<Path, String> out = new LinkedHashMap<>();
        out.put(a, "new a");
        out.put(b, "new b");
        RegionFreeze.swap(out);
        assertEquals("new a", Files.readString(a, StandardCharsets.UTF_8));
        assertEquals("new b", Files.readString(b, StandardCharsets.UTF_8));
        assertEquals(List.of("a.json", "b.json"), names(), "nothing left beside them");
    }

    @Test
    void aFileThatCannotBePutInPlaceTakesTheOthersBack() throws IOException {
        Path a = Files.writeString(dir.resolve("a.json"), "old a");
        // a folder that is not empty cannot be replaced by a file
        Path b = Files.createDirectory(dir.resolve("b.json"));
        Files.writeString(b.resolve("inside"), "x");
        Map<Path, String> out = new LinkedHashMap<>();
        out.put(a, "new a");
        out.put(b, "new b");
        assertThrows(IOException.class, () -> RegionFreeze.swap(out));
        assertEquals("old a", Files.readString(a, StandardCharsets.UTF_8), "the one put in place went back");
        assertEquals(List.of("a.json", "b.json"), names(), "nothing left beside them");
    }
}
