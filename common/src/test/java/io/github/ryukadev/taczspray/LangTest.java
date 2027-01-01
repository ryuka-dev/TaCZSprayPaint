package io.github.ryukadev.taczspray;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import io.github.ryukadev.taczspray.client.ui.Languages;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The language files: English is the source, and every language matches it: the same keys, the same arguments, nothing
 * empty.
 */
class LangTest {
    private static final Path DIR = Path.of("src/main/resources/assets/taczspray/lang");
    /** The game's own argument syntax (TranslatableContents): %s, %1$s, %%. */
    private static final Pattern ARG = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");
    private static final Pattern FILE = Pattern.compile("[a-z_]+\\.(?:png|json|toml|gif)");
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}_[a-z]{2,3}");
    /** The Java sources that ask for texts, under the repository's root. */
    private static final List<String> SOURCES = List.of("common", "forge-1.20.1", "neoforge-1.21.1");
    /** A string literal that names a text, or (with a dot at its end) what a text's key begins with. */
    private static final Pattern NAMED = Pattern.compile("\"((?:key\\.|item\\.)?taczspray\\.[a-z0-9_.]+)\"");
    private static final Pattern ASKED = Pattern.compile("translatable\\(\\s*\"(taczspray\\.[^\"]+)\"");

    /** Words that speak to the player, or as somebody: the texts state facts. German "Sie" and "Ihr" by their capital. */
    private static final Map<String, Pattern> SPOKEN = new TreeMap<>();

    static {
        spoken("en_us", "\\b(?:you|your|yours|yourself|we|our|us|please)\\b");
        spoken("de_de", "\\b(?:du|dir|dich|dein\\w*|euch|euer|eure\\w*|wir|uns|unser\\w*|bitte|(?-i:Sie|Ihnen"
                + "|Ihr\\w*))\\b");
        spoken("fr_fr", "\\b(?:tu|toi|tes|vous|votre|vos|nous|notre|nos|veuillez)\\b");
        spoken("es_es", "\\b(?:tú|tu|tus|ti|te|usted|ustedes|vosotros|vuestr\\w*|nosotros|nuestr\\w*|por favor)\\b");
        spoken("pt_br", "\\b(?:você|vocês|teu|tua|nós|noss[oa]\\w*|por favor)\\b");
        spoken("it_it", "\\b(?:tu|ti|te|tuo|tua|tuoi|tue|voi|vi|vostr\\w*|noi|nostr\\w*|per favore)\\b");
        spoken("ca_es", "\\b(?:tu|vostè|vosaltres|teu|teva|teus|teves|vostr\\w*|nosaltres|nostr\\w*|si us plau)\\b");
        spoken("eu_es", "\\b(?:zu|zuk|zuri|zure\\w*|zuek|gu|gure\\w*|mesedez)\\b");
        spoken("da_dk", "\\b(?:du|dig|din|dit|dine|jer|jeres|vi|vores|venligst)\\b");
        spoken("pl_pl", "\\b(?:ty|ciebie|cię|tobie|ci|twój|twoj\\w*|twoim|wy|was|wam|wasz\\w*|nasz\\w*|proszę)\\b");
        spoken("ru_ru", "\\b(?:ты|теб[ея]|тобой|тво(?:й|я|ё|е|и|его|ему|ей|ю|их|им|ими|ём)|вы|вам|вас|вами"
                + "|ваш\\w*|мы|нам|нас|нами|наш\\w*|пожалуйста)\\b");
        spoken("uk_ua", "\\b(?:ти|теб[ея]|тобі|тобою|тв(?:ій|оя|оє|ої|ого|оєму|оїй|ою|оїх|оїм|оїми)|ви|вам|вас"
                + "|вами|ваш\\w*|ми|нам|нас|нами|наш\\w*|будь ласка)\\b");
        spoken("tr_tr", "\\b(?:sen|senin|sana|seni|siz|sizin|size|sizi|biz|bizim|lütfen)\\b");
        spoken("vi_vn", "\\b(?:bạn|chúng tôi|chúng ta|vui lòng|hãy|xin)\\b");
        spoken("id_id", "\\b(?:anda|kamu|kami|kita|silakan|mohon|harap|tolong)\\b");
        spoken("th_th", "คุณ(?!ภาพ|สมบัติ)|กรุณา|พวกเรา|(?<!รายการ)โปรด");
        spoken("ja_jp", "あなた|ください|下さい|ましょう|お客様");
        spoken("ko_kr", "당신|귀하|세요|십시오|우리");
        spoken("zh_cn", "[你您请]|我们");
        spoken("zh_tw", "[你您請]|我們");
    }

    private static void spoken(String language, String words) {
        SPOKEN.put(language, Pattern.compile(words, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
                | Pattern.UNICODE_CHARACTER_CLASS));
    }

    /** Texts one of these words is right in: language and key. */
    private static final Set<String> SPOKEN_RIGHTLY = Set.of(
            "de_de taczspray.studio.bad_size");  // Sie: the texture

    @Test
    void everyLanguageMatchesEnglish() throws IOException {
        Map<String, String> english = read(DIR.resolve("en_us.json"));
        List<String> wrong = new ArrayList<>();
        Set<String> languages = new TreeSet<>();
        for (Path file : files()) {
            String language = file.getFileName().toString().replace(".json", "");
            languages.add(language);
            assertTrue(LANGUAGE.matcher(language).matches(), file + ": not a language code the game uses");
            Map<String, String> strings = read(file);
            for (Map.Entry<String, String> e : strings.entrySet()) {
                String source = english.get(e.getKey());
                if (source == null) {
                    wrong.add(language + ": " + e.getKey() + " is not in English");
                } else if (e.getValue().isBlank()) {
                    wrong.add(language + ": " + e.getKey() + " is empty");
                } else if (!args(source).equals(args(e.getValue()))) {
                    wrong.add(language + ": " + e.getKey() + " has arguments " + args(e.getValue())
                            + ", English " + args(source));
                }
            }
            // the game shows what a language lacks in English
            english.keySet().stream().filter(k -> !strings.containsKey(k))
                    .forEach(k -> wrong.add(language + ": lacks " + k));
        }
        assertEquals(SPOKEN.keySet(), languages);
        assertEquals(List.of(), wrong);
    }

    /** A file's name is the same in every language: where English names one, so does each of them. */
    @Test
    void everyLanguageNamesTheSameFiles() throws IOException {
        Map<String, String> english = read(DIR.resolve("en_us.json"));
        List<String> wrong = new ArrayList<>();
        Set<String> named = new TreeSet<>();
        eachText((language, key, text) -> {
            Set<String> here = filesNamed(text);
            named.addAll(here);
            if (!here.equals(filesNamed(english.get(key)))) {
                wrong.add(language + ": " + key + " names " + here + ", English " + filesNamed(english.get(key)));
            }
        });
        assertEquals(List.of(), wrong);
        assertTrue(named.contains("far_under.png"), named.toString());
    }

    private static Set<String> filesNamed(String text) {
        Set<String> out = new TreeSet<>();
        FILE.matcher(text).results().forEach(m -> out.add(m.group()));
        return out;
    }

    /** The game leaves a text with a percent sign of its own as it stands, arguments and all: it has to be {@code %%}. */
    @Test
    void noPercentSignStandsAlone() throws IOException {
        List<String> wrong = new ArrayList<>();
        eachText((language, key, text) -> {
            if (percentAlone(text)) {
                wrong.add(language + ": " + key + ": " + text);
            }
        });
        assertEquals(List.of(), wrong);
        assertTrue(percentAlone("At 50% of %1$s"));
        assertFalse(percentAlone("At 50%% of %1$s: %s"));
    }

    @Test
    void nothingSpeaksToThePlayer() throws IOException {
        List<String> wrong = new ArrayList<>();
        Set<String> needless = new TreeSet<>(SPOKEN_RIGHTLY);
        eachText((language, key, text) -> {
            Pattern spoken = SPOKEN.get(language);
            assertNotNull(spoken, language + ": the words that speak to the player are not listed");
            if (spoken.matcher(text).find()) {
                if (!needless.remove(language + " " + key)) {
                    wrong.add(language + ": " + key + ": " + text);
                }
            }
        });
        assertEquals(List.of(), wrong);
        assertEquals(Set.of(), needless, "listed as right, but without such a word");
    }

    /** A key in the code that English lacks is shown to the player as it is. */
    @Test
    void everyTextTheCodeAsksForIsInEnglish() throws IOException {
        Set<String> english = read(DIR.resolve("en_us.json")).keySet();
        // the parts of the file; other literals of this look are system properties and the like
        Set<String> parts = new TreeSet<>();
        english.stream().filter(k -> k.startsWith("taczspray.")).forEach(k -> parts.add(part(k)));
        Set<String> asked = new TreeSet<>();
        for (String code : sources()) {
            ASKED.matcher(code).results().forEach(m -> asked.add(m.group(1)));
            NAMED.matcher(code).results().map(m -> m.group(1))
                    .filter(k -> !k.startsWith("taczspray.") || parts.contains(part(k))).forEach(asked::add);
        }
        for (var hint : JoinHints.Hint.values()) {
            if (hint != JoinHints.Hint.NONE) {
                asked.add(hint.key());
            }
        }
        for (var reason : RequestCheck.Reason.values()) {
            asked.add(reason.key());
        }
        for (var skip : DepositBatch.Skip.values()) {
            if (skip != DepositBatch.Skip.SEEN) {
                asked.add(skip.key());
            }
        }
        asked.removeIf(k -> k.endsWith(".") ? english.stream().anyMatch(e -> e.startsWith(k)) : english.contains(k));
        assertEquals(Set.of(), asked);
    }

    /** With such a key a language would show its own text in place of the name the owner gave a currency. */
    @Test
    void noLanguageHasAnOwnersName() throws IOException {
        List<String> wrong = new ArrayList<>();
        eachText((language, key, text) -> {
            if (key.endsWith(Mirror.NAMED)) {
                wrong.add(language + ": " + key);
            }
        });
        assertEquals(List.of(), wrong);
    }

    /** What the pages and the settings say is only theirs: a text of theirs no one asks for is left over. */
    @Test
    void everyTextOfTheScreensIsAskedFor() throws IOException {
        Set<String> left = new TreeSet<>();
        for (String key : read(DIR.resolve("en_us.json")).keySet()) {
            if (key.startsWith("taczspray.screen.") || key.startsWith("taczspray.settings.")) {
                left.add(key);
            }
        }
        left.removeAll(Languages.keys());
        for (var mode : Mode.values()) {
            left.remove("taczspray.settings.mode." + mode.key());
        }
        for (String code : sources()) {
            NAMED.matcher(code).results().forEach(m -> left.remove(m.group(1)));
        }
        assertEquals(Set.of(), left);
    }

    @Test
    void theArgumentsAreReadAsTheGameReadsThem() {
        assertEquals(Set.of(1, 2), args("Gave %1$s to %2$s"));
        assertEquals(Set.of(1, 2), args("%2$s : %1$s"));
        assertEquals(Set.of(1, 2), args("%s and %s"));
        assertEquals(Set.of(), args("100%% sure"));
    }

    private static boolean percentAlone(String text) {
        return ARG.matcher(text).replaceAll(m -> m.group(2).isEmpty() ? "%" : "").contains("%");
    }

    /** "screen" of {@code taczspray.screen.use}. */
    private static String part(String key) {
        String rest = key.substring("taczspray.".length());
        return rest.contains(".") ? rest.substring(0, rest.indexOf('.')) : "";
    }

    private static List<String> sources() throws IOException {
        Path repo = Path.of(System.getProperty("taczspray.repo", ".."));
        List<String> out = new ArrayList<>();
        for (String project : SOURCES) {
            try (Stream<Path> s = Files.walk(repo.resolve(project).resolve("src/main/java"))) {
                for (Path file : s.filter(p -> p.toString().endsWith(".java")).toList()) {
                    out.add(Files.readString(file, StandardCharsets.UTF_8));
                }
            }
        }
        return out;
    }

    private interface Text {
        void see(String language, String key, String text);
    }

    private static void eachText(Text to) throws IOException {
        for (Path file : files()) {
            String language = file.getFileName().toString().replace(".json", "");
            read(file).forEach((key, text) -> to.see(language, key, text));
        }
    }

    private static List<Path> files() throws IOException {
        try (Stream<Path> s = Files.list(DIR)) {
            return s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    /** The argument numbers a string uses; fails on one the game would not format. */
    private static Set<Integer> args(String s) {
        Set<Integer> used = new TreeSet<>();
        Matcher m = ARG.matcher(s);
        int next = 0;
        while (m.find()) {
            String kind = m.group(2);
            if (kind.equals("%")) {
                continue;
            }
            if (!kind.equals("s")) {
                fail("\"" + s + "\": only %s formats");
            }
            used.add(m.group(1) != null ? Integer.parseInt(m.group(1)) : ++next);
        }
        return used;
    }

    /** A flat object of strings; a key given twice fails (a plain parse would keep the last one quietly). */
    private static Map<String, String> read(Path file) throws IOException {
        Map<String, String> strings = new LinkedHashMap<>();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8); JsonReader json = new JsonReader(r)) {
            json.beginObject();
            while (json.hasNext()) {
                String key = json.nextName();
                if (json.peek() != JsonToken.STRING) {
                    fail(file + ": " + key + " is not a string");
                }
                if (strings.put(key, json.nextString()) != null) {
                    fail(file + ": " + key + " twice");
                }
            }
            json.endObject();
            assertEquals(JsonToken.END_DOCUMENT, json.peek(), file + ": more after the object");
        }
        return strings;
    }
}
