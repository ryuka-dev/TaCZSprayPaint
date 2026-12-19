package io.github.ryukadev.taczspray.region;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.ReleaseFamily;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Writes {@code layouts.json}: for every region directory {@code regions.json} names, the size of its texture and far
 * texture and the {@link LayoutKey}s (near and far apart) of every default gun pack's gun laid out that way, from every
 * TaCZ release jar the mod supports (in {@code libs/}, read as they are, so that a release never unpacked is covered
 * too). Run as
 * {@code ./gradlew :common:freezeLayouts}. Fails, writing nothing, when a jar is missing or two releases give a
 * directory different sizes.
 *
 * <p>Arguments: the repository's root and the file to write.
 */
public final class FreezeLayouts {
    /** Every release the mod supports: the jar, and what the table calls it. */
    static final Map<String, String> JARS = new LinkedHashMap<>();

    static {
        JARS.put("1.1.6-hotfix", "tacz-1.20.1-1.1.6-hotfix.jar");
        JARS.put("1.1.7-hotfix", "tacz-1.20.1-1.1.7-hotfix.jar");
        JARS.put("1.1.7-hotfix2", "tacz-1.20.1-1.1.7-hotfix2.jar");
        JARS.put("1.1.8-hotfix", "tacz-1.20.1-1.1.8-hotfix.jar");
        JARS.put("1.1.8-hotfix2", "tacz-1.20.1-1.1.8-hotfix2.jar");
        JARS.put("1.2.0-hotfix forge", "tacz-forge-1.20.1-1.2.0-hotfix.jar");
        JARS.put("1.2.0-hotfix neoforge", "tacz-neoforge-1.21.1-1.2.0-hotfix.jar");
    }

    private static final String PACK = "assets/tacz/custom/tacz_default_gun/assets/tacz/";
    private static final String ANIMATIONS = "assets/tacz/animations/";

    private FreezeLayouts() {
    }

    /** One directory's entry as the jars give it. */
    private static final class Entry {
        int[] size;
        int[] far;
        final Map<String, TreeSet<String>> nearKeys = new TreeMap<>();
        final Map<String, TreeSet<String>> farKeys = new TreeMap<>();
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        Path out = Path.of(args[1]).toAbsolutePath().normalize();
        JsonObject regions = resource("/assets/taczspray/finishes/regions.json");
        Map<String, Entry> table = new TreeMap<>();
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, String> jar : JARS.entrySet()) {
            Path file = root.resolve("libs").resolve(jar.getValue());
            if (!Files.isRegularFile(file)) {
                fail("missing " + file + " (the unmodified release, from Modrinth)");
            }
            String release = jar.getKey();
            String numbers = ReleaseFamily.numbers(release.split(" ")[0]);
            try (ZipFile zip = new ZipFile(file.toFile())) {
                GunInputs.Files files = files(zip);
                int guns = 0;
                for (Map.Entry<String, JsonElement> g : regions.entrySet()) {
                    String gun = g.getKey();
                    if (zip.getEntry(PACK + GunInputs.displayPath(gun)) == null) {
                        continue;   // this release has no such gun
                    }
                    GunInputs in = GunInputs.read(gun, files);
                    LayoutKey.Keys key = LayoutKey.of(in);
                    int[] size = TextureAlpha.size(in.texture());
                    int[] far = in.farTexture() == null ? null : TextureAlpha.size(in.farTexture());
                    guns++;
                    for (Map.Entry<String, JsonElement> c : g.getValue().getAsJsonObject().entrySet()) {
                        String dir = directory(c.getValue(), numbers);
                        if (dir == null) {
                            continue;   // regions.json has no region of this cover on this release
                        }
                        Entry e = table.computeIfAbsent(dir, d -> new Entry());
                        if (e.size == null) {
                            e.size = size;
                            e.far = far;
                        } else if (!java.util.Arrays.equals(e.size, size) || !java.util.Arrays.equals(e.far, far)) {
                            wrong.add(dir + ": " + release + "'s " + gun + " has another texture size");
                        }
                        e.nearKeys.computeIfAbsent(key.near(), k -> new TreeSet<>()).add(release);
                        if (key.far() != null) {
                            e.farKeys.computeIfAbsent(key.far(), k -> new TreeSet<>()).add(release);
                        }
                    }
                }
                System.out.printf("freezeLayouts: %s, %d guns%n", release, guns);
            }
        }
        for (Map.Entry<String, JsonElement> g : regions.entrySet()) {
            for (Map.Entry<String, JsonElement> c : g.getValue().getAsJsonObject().entrySet()) {
                List<String> dirs = new ArrayList<>();
                if (c.getValue().isJsonPrimitive()) {
                    dirs.add(c.getValue().getAsString());
                } else {
                    c.getValue().getAsJsonObject().entrySet().forEach(f -> dirs.add(f.getValue().getAsString()));
                }
                for (String d : dirs) {
                    if (!table.containsKey(d)) {
                        wrong.add(d + ": no supported release has " + g.getKey() + " laid out as it");
                    }
                }
            }
        }
        if (!wrong.isEmpty()) {
            wrong.forEach(w -> System.out.println("  " + w));
            fail(wrong.size() + " problems; nothing written");
        }
        JsonObject layouts = new JsonObject();
        int several = 0;
        for (Map.Entry<String, Entry> t : table.entrySet()) {
            Entry e = t.getValue();
            JsonObject o = new JsonObject();
            o.add("size", pair(e.size));
            if (e.far != null) {
                o.add("far", pair(e.far));
            }
            o.add("near_keys", keys(e.nearKeys));
            o.add("far_keys", keys(e.farKeys));
            layouts.add(t.getKey(), o);
            if (e.nearKeys.size() > 1 || e.farKeys.size() > 1) {
                several++;
            }
        }
        JsonObject file = new JsonObject();
        file.addProperty("v", 2);
        file.addProperty("key", LayoutKey.VERSION);
        file.add("layouts", layouts);
        String text = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(file) + "\n";
        Files.writeString(out, text, StandardCharsets.UTF_8);
        System.out.printf("freezeLayouts: %d directories (%d laid out more than one way across releases) to %s%n",
                table.size(), several, out);
    }

    /** The directory a cover's entry in regions.json names for a release, or null when it names none. */
    static String directory(JsonElement cover, String numbers) {
        if (cover.isJsonPrimitive()) {
            return cover.getAsString();
        }
        JsonObject byFamily = cover.getAsJsonObject();
        String family = ReleaseFamily.choose(byFamily.keySet(), numbers);
        return family == null ? null : byFamily.get(family).getAsString();
    }

    /** A release jar's default gun pack and TaCZ's own animations, as the generator reads them. */
    static GunInputs.Files files(ZipFile zip) {
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                return read(PACK + path, maxBytes);
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                return read(ANIMATIONS + name, maxBytes);
            }

            private byte[] read(String name, int maxBytes) {
                ZipEntry e = zip.getEntry(name);
                if (e == null || e.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(e)) {
                    return GunInputs.Files.readAtMost(in, maxBytes, name);
                } catch (IOException x) {
                    throw new java.io.UncheckedIOException(x);
                }
            }
        };
    }

    private static JsonObject keys(Map<String, TreeSet<String>> byKey) {
        JsonObject keys = new JsonObject();
        byKey.forEach((key, releases) -> {
            JsonArray a = new JsonArray();
            releases.forEach(a::add);
            keys.add(key, a);
        });
        return keys;
    }

    private static JsonArray pair(int[] p) {
        JsonArray a = new JsonArray();
        a.add(p[0]);
        a.add(p[1]);
        return a;
    }

    private static JsonObject resource(String name) throws IOException {
        try (InputStream in = FreezeLayouts.class.getResourceAsStream(name)) {
            if (in == null) {
                fail("no " + name + " on the class path");
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void fail(String why) {
        System.out.println("freezeLayouts: " + why);
        System.exit(1);
    }
}
