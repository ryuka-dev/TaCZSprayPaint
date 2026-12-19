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

    /**
     * The local region export (build/regions-java, which the offline tools read) still holds the files its export.json
     * says: none changed or lost since. An export made before the tables were last written (or on another branch) is
     * only out of date, not wrong: it is skipped with a line saying so, as the tools that read it refuse it themselves
     * (tools/exported.py) and a build must not hang on a cache on this machine.
     */
    @Test
    void theExportIsTheFrozenHashes() throws IOException {
        Assumptions.assumeTrue(Files.isRegularFile(EXPORT.resolve("export.json")), "no region export");
        JsonObject meta = json(EXPORT.resolve("export.json"));
        Assumptions.assumeFalse(meta.get("partial").getAsBoolean(), "a partial export");
        JsonObject sha = json("/regions-sha.json");
        if (!sha.equals(meta.getAsJsonObject("files"))) {
            System.out.println("RegionsShaTest: " + EXPORT + " is older than the frozen tables (or from another "
                    + "branch), not checked; ./gradlew :common:regionExport brings it up to date");
            Assumptions.abort("the region export is out of date");
        }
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
