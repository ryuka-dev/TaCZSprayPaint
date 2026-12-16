package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The hashes the generator's port is held to ({@code regions-sha.json}, {@link RegionParityTest}) are those of the region
 * files the jar carries, every one of them, while it still carries them.
 */
class RegionsShaTest {
    private static final Path FINISHES = Path.of("src/main/resources/assets/taczspray/finishes");

    @Test
    void theFrozenHashesAreTheShippedFiles() throws IOException {
        JsonObject sha;
        try (InputStream in = RegionsShaTest.class.getResourceAsStream("/regions-sha.json")) {
            sha = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        Set<String> frozen = new TreeSet<>();
        sha.entrySet().forEach(d -> d.getValue().getAsJsonObject().entrySet().forEach(f ->
                frozen.add(d.getKey() + "/" + f.getKey() + " " + f.getValue().getAsString())));
        Set<String> shipped = new TreeSet<>();
        try (Stream<Path> files = Files.walk(FINISHES)) {
            for (Path p : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".bin"))::iterator) {
                shipped.add(FINISHES.relativize(p).toString().replace('\\', '/') + " "
                        + RegionParityTest.sha256(Files.readAllBytes(p)));
            }
        }
        assertEquals(frozen, shipped);
    }
}
