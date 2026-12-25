package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.Set;

/**
 * How wide the game's default font draws each character, for tests without a game: those the texts use
 * ({@code ui/widths.json}); ideographs, kana, full-width forms and Hangul are all of one width each. One that is not in
 * the table counts as a wide letter and is in {@link #unknown}.
 */
final class Widths implements Metrics {
    static final Path DIR = Path.of("src/test/resources/ui");
    static final Widths FONT = new Widths();
    private static final int WIDE_LETTER = 7;

    private final Map<Integer, Integer> of = new HashMap<>();
    final Set<String> unknown = new TreeSet<>();

    private Widths() {
        read("widths.json").entrySet().forEach(e ->
                e.getValue().getAsString().codePoints().forEach(c -> of.put(c, Integer.parseInt(e.getKey()))));
    }

    static JsonObject read(String file) {
        try {
            return JsonParser.parseString(Files.readString(DIR.resolve(file), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public int width(String text) {
        return text.codePoints().map(this::width).sum();
    }

    private int width(int c) {
        Integer w = of.get(c);
        if (w != null) {
            return w;
        }
        if (c >= 0x3001 && c <= 0x30FF || c >= 0x3200 && c <= 0x9FFF || c >= 0xFF01 && c <= 0xFF5E) {
            return 9;
        }
        if (c >= 0xAC00 && c <= 0xD7AF) {
            return 8;
        }
        unknown.add(Character.toString(c));
        return WIDE_LETTER;
    }
}
