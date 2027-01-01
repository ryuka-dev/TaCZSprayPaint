package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The other half of {@link FinishCorpusCoverageTest}: that one fails for a field {@link FinishReport} knows and no
 * test finish gives, but cannot see a field a parser reads and {@link FinishReport} was never told of. This reads the
 * parsers' own source for the names they ask a {@code finish.json} object for ({@code get("x")}, {@code has("x")},
 * a helper's {@code num(o, "x")}) and asks that each is a field of one of {@link FinishReport}'s tables.
 *
 * <p>It goes by name, not by table, and it sees only names written out where they are read: a parser that builds its
 * names (as {@link Timeline} does from its channels) is covered by the tables it hands {@link FinishReport} itself.
 */
class FinishFieldsReadTest {
    /** The classes that read a {@code finish.json}, or a part of one; each must be found reading something. */
    private static final List<String> PARSERS = List.of("CustomFinish", "Anim", "Inside", "Reactions", "Tiling",
            "Shape");
    private static final List<Pattern> READS = List.of(
            Pattern.compile("\\.(?:get|has|getAsJsonObject|getAsJsonArray|getAsJsonPrimitive|remove)\\(\"([a-z_]+)\"\\)"),
            Pattern.compile("\\b[a-z]\\w*\\(\\s*\\w+\\s*,\\s*\"([a-z_]+)\""));

    @Test
    void everyFieldAParserReadsIsRegistered() throws IOException {
        Set<String> known = FinishReport.allFields().stream().map(f -> f.substring(f.indexOf(':') + 1))
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> missing = new TreeSet<>();
        for (String parser : PARSERS) {
            Path source = Path.of("src/main/java/io/github/ryukadev/taczspray", parser + ".java");
            String text = Files.readString(source, StandardCharsets.UTF_8);
            Set<String> read = new TreeSet<>();
            for (Pattern p : READS) {
                Matcher m = p.matcher(text);
                while (m.find()) {
                    read.add(m.group(1));
                }
            }
            assertTrue(!read.isEmpty(), parser + ": no field found read; the patterns no longer match how it reads");
            for (String field : read) {
                if (!known.contains(field)) {
                    missing.add(parser + " reads \"" + field + "\"");
                }
            }
        }
        assertTrue(missing.isEmpty(), "read but not registered in FinishReport (and so in no test finish): " + missing);
    }
}
