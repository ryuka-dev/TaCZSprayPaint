package io.github.ryukadev.taczspray.client.ui;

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
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The sentences the screens use: all there, all used, and with the arguments the code gives. */
class TextsTest {
    private static final Pattern ARG = Pattern.compile("%(\\d)\\$s|%%");

    @Test
    void everySentenceIsThere() {
        Fixture f = Fixture.read("01");
        for (String language : List.of("zh_cn", "en_us")) {
            Fixture.Named words = new Fixture.Named(language, f.json);
            for (String key : Languages.keys()) {
                String s = words.raw(key);
                assertNotNull(s, language + " " + key);
                // the game leaves a sentence with a percent sign of its own as it is, arguments and all
                assertFalse(ARG.matcher(s).replaceAll("").contains("%"), key + ": " + s);
                if (language.equals("zh_cn") && key.startsWith("taczspray.screen.")) {
                    assertFalse(s.matches(".*[你您请].*"), key + ": " + s);
                }
            }
        }
    }

    @Test
    void everyKeyIsUsed() throws IOException {
        StringBuilder code = new StringBuilder();
        try (Stream<Path> files = Files.list(Path.of("src/main/java/io/github/ryukadev/taczspray/client/ui"))) {
            for (Path file : files.filter(p -> !p.endsWith("Texts.java")).toList()) {
                code.append(Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        Set<String> unused = new TreeSet<>();
        Matcher m = Pattern.compile("public static final String (\\w+) =").matcher(Files.readString(
                Path.of("src/main/java/io/github/ryukadev/taczspray/client/ui/Texts.java"), StandardCharsets.UTF_8));
        while (m.find()) {
            if (!Pattern.compile("Texts\\." + m.group(1) + "\\b").matcher(code).find()) {
                unused.add(m.group(1));
            }
        }
        // these a loader asks for: the action bar in spray mode, one of ten there
        assertEquals(Set.of("KEEP", "KEEP_NONE", "KEEP_SURE", "SPRAY_ADMIN", "SPRAY_WORLD"), unused);
    }
}
