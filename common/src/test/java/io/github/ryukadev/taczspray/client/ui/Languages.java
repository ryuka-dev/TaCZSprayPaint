package io.github.ryukadev.taczspray.client.ui;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/** The screens' texts in each language: the mod's language file once it has them all, till then the pictures'. */
public final class Languages {
    private static final Path DIR = Path.of("src/main/resources/assets/taczspray/lang");

    private Languages() {
    }

    /** Every key the screens can ask for. */
    public static Set<String> keys() {
        Set<String> out = new TreeSet<>();
        for (Field f : Texts.class.getDeclaredFields()) {
            if (f.getType() == String.class && Modifier.isPublic(f.getModifiers())) {
                try {
                    out.add((String) f.get(null));
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
            }
        }
        for (var layer : io.github.ryukadev.taczspray.LookPick.Layer.values()) {
            out.add(Texts.layer(layer));
            out.add(Texts.where(layer));
        }
        for (var skip : io.github.ryukadev.taczspray.LookPick.Skip.values()) {
            out.add(Texts.skip(skip));
            out.add(Texts.skipShort(skip));
        }
        for (Chosen.Kind kind : new Chosen.Kind[]{Chosen.Kind.FAVORITES, Chosen.Kind.UNLOCKED}) {
            out.add(Texts.random(kind));
            out.add(Texts.randomShort(kind));
        }
        for (int g = 1; g <= 5; g++) {
            out.add(Texts.grade(g));
        }
        return out;
    }

    static Map<String, String> read(String language) {
        Map<String, String> out = new HashMap<>();
        try {
            JsonParser.parseString(Files.readString(DIR.resolve(language + ".json"), StandardCharsets.UTF_8))
                    .getAsJsonObject().entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    static Set<String> all() {
        Set<String> out = new TreeSet<>();
        try (Stream<Path> files = Files.list(DIR)) {
            files.forEach(f -> out.add(f.getFileName().toString().replace(".json", "")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /**
     * By language. Those whose file does not have every key yet are as the pictures have them; if there is no picture in
     * them, their own names of looks and grades in English sentences.
     */
    static Map<String, Words> words(Fixture of, Map<String, Integer> lacking) {
        Map<String, Words> out = new LinkedHashMap<>();
        Set<String> keys = keys();
        for (String language : all()) {
            Map<String, String> file = read(language);
            int lacks = (int) keys.stream().filter(k -> !file.containsKey(k)).count();
            if (lacks == 0) {
                out.put(language, new Told(file, new Fixture.Named("en_us", of.json)));
            } else {
                lacking.put(language, lacks);
                out.put(language, Files.exists(Widths.DIR.resolve("text-" + language + ".json"))
                        ? new Fixture.Named(language, of.json) : new Told(file, new Fixture.Named("en_us", of.json)));
            }
        }
        return out;
    }

    static Map<String, Integer> lacking() {
        return new TreeMap<>();
    }

    /** @param names for the guns, which are the gun packs' to name */
    private record Told(Map<String, String> file, Words names) implements Words {
        @Override
        public String say(String key, Object... args) {
            String own = file.get(key);
            return own == null ? names.say(key, args) : String.format(own, args);
        }

        @Override
        public String told(String key, java.util.List<io.github.ryukadev.taczspray.UnlockOutcome.Arg> args) {
            return key;
        }

        @Override
        public String look(String look) {
            String s = file.get("taczspray.pattern." + look);
            return s == null ? names.look(look) : s;
        }

        @Override
        public String gun(String gun) {
            return names.gun(gun);
        }

        @Override
        public String type(String type) {
            return names.type(type);
        }

        @Override
        public String series(String pool) {
            return names.series(pool);
        }
    }
}
