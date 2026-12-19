package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hashes the generator is held to ({@code regions-sha.json}, {@link RegionParityTest}): those of the region files
 * the mod once shipped, one set for every directory the frozen layouts name. The jar carries no region files any more;
 * the region export ({@code ./gradlew :common:regionExport}) writes them, and only as frozen.
 */
class RegionsShaTest {
    private static final Path FINISHES = Path.of("src/main/resources/assets/taczspray/finishes");
    private static final Path EXPORT = Path.of(System.getProperty("taczspray.parity.root", "..")).resolve(
            "build/regions-java");

    private static JsonObject json(String resource) throws IOException {
        try (InputStream in = RegionsShaTest.class.getResourceAsStream(resource)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void everyDirectoryHasItsHashesAndTheJarNoFiles() throws IOException {
        JsonObject sha = json("/regions-sha.json");
        JsonObject layouts = json("/assets/taczspray/finishes/layouts.json").getAsJsonObject("layouts");
        assertEquals(layouts.keySet(), sha.keySet());
        sha.entrySet().forEach(d -> assertTrue(d.getValue().getAsJsonObject().has("main.bin"), d.getKey()));
        try (Stream<Path> files = Files.walk(FINISHES)) {
            assertEquals(List.of(), files.filter(p -> p.toString().endsWith(".bin")).toList());
        }
    }

    @Test
    void regionsJsonNamesEveryHashedDirectoryAndEachIsRecorded() throws IOException {
        // written together by ./gradlew :common:regionFreeze -Pwrite (RegionVersionTest holds the records)
        assertEquals(json("/regions-sha.json").keySet(), RegionVersionTest.rulesByDirectory().keySet());
        JsonObject line = json("/region-version.json").getAsJsonObject(String.valueOf(RegionGenerator.VERSION));
        assertEquals(json("/regions-sha.json").keySet(), line.getAsJsonObject("regions").keySet());
    }

    @Test
    void theExportIsTheFrozenHashes() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(EXPORT.resolve("export.json")), "no region export");
        Assumptions.assumeFalse(json(EXPORT.resolve("export.json")).get("partial").getAsBoolean(), "a partial export");
        JsonObject sha = json("/regions-sha.json");
        Set<String> frozen = new TreeSet<>();
        sha.entrySet().forEach(d -> d.getValue().getAsJsonObject().entrySet().forEach(f ->
                frozen.add(d.getKey() + "/" + f.getKey() + " " + f.getValue().getAsString())));
        Set<String> exported = new TreeSet<>();
        try (Stream<Path> files = Files.walk(EXPORT)) {
            for (Path p : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".bin"))::iterator) {
                exported.add(EXPORT.relativize(p).toString().replace('\\', '/') + " "
                        + RegionParityTest.sha256(Files.readAllBytes(p)));
            }
        }
        assertEquals(frozen, exported);
    }

    private static JsonObject json(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
