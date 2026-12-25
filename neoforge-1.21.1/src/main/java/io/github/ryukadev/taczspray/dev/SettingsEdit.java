package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.FinishTables;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Changes one line of the settings file as an owner does, for development checks. The game reads the file again a while
 * after it changed; what is read only with the data packs needs a {@code /reload} once it has.
 */
final class SettingsEdit {
    /** @param was what stood there before */
    record Edited(String text, String was) {
    }

    private SettingsEdit() {
    }

    /** @return the value that stood there before, as it was written */
    static String set(String section, String key, String value) throws IOException {
        Path file = FinishTables.folder().resolve("settings.toml");
        Edited e = edited(Files.readString(file), section, key, value);
        byte[] bytes = e.text().getBytes(StandardCharsets.UTF_8);
        // over the old text, then cut to length: the game, which reads it when it changes, never finds it empty
        try (FileChannel out = FileChannel.open(file, StandardOpenOption.WRITE)) {
            out.write(ByteBuffer.wrap(bytes), 0);
            out.truncate(bytes.length);
        }
        return e.was();
    }

    /** The key of that section itself: comments name sections too, and sections below it may have the same key. */
    static Edited edited(String text, String section, String key, String value) throws IOException {
        Matcher header = Pattern.compile("(?m)^[ \\t]*\\[" + Pattern.quote(section) + "\\][ \\t]*$").matcher(text);
        if (header.find()) {
            Matcher next = Pattern.compile("(?m)^[ \\t]*\\[").matcher(text);
            int end = next.find(header.end()) ? next.start() : text.length();
            Matcher line = Pattern.compile("(?m)^[ \\t]*" + Pattern.quote(key) + "[ \\t]*=[ \\t]*(\\S.*)$").matcher(text)
                    .region(header.end(), end);
            if (line.find()) {
                return new Edited(text.substring(0, line.start(1)) + value + text.substring(line.end(1)),
                        line.group(1));
            }
        }
        throw new IOException("no [" + section + "] " + key + " in the settings file");
    }
}
