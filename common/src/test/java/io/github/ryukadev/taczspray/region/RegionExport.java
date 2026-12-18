package io.github.ryukadev.taczspray.region;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * Every region of the default gun packs, worked out by {@link RegionGenerator} and written as the files the mod once
 * shipped ({@code <directory>/main.bin}, {@code lod.bin}, {@code mags.bin}), for the tools that paint and preview
 * finishes offline: the jar no longer carries them. Run as {@code ./gradlew :common:regionExport}, on the packs unpacked
 * under {@code build/tacz-pack/<release>/} ({@code tools/extract.py}); writes {@code build/regions-java/}.
 *
 * <p>Which directory holds a gun's region for each release is the shipped {@code regions.json}; a directory named by
 * several releases is worked out from the newest. Every file is held to the hash frozen in {@code regions-sha.json}
 * before anything is written, so a tool never reads a region the mod would not work out. The export is written beside
 * the old one and put in its place whole, with {@code export.json} last; a run that fails leaves the old one as it was.
 *
 * <p>Arguments: the repository's root, the folder to write, and optionally guns to export (comma separated; a partial
 * export, which {@code export.json} says).
 */
public final class RegionExport {
    /** Newest first: a directory several releases name is worked out from the first. */
    private static final String[] RELEASES = {"1.2.0", "1.1.8", "1.1.7", "1.1.6"};
    private static final Map<String, String> FAMILY = Map.of("1.1.6", "1.1.6", "1.1.7", "1.1.7", "1.1.8", "1.1.8",
            "1.2.0", "1.2");
    private static final String[] FILES = {"main.bin", "lod.bin", "mags.bin"};

    private RegionExport() {
    }

    /** One directory to write: the gun, the cover and the release to work it out from. */
    private record Job(String dir, String gun, GunSpec.Cover cover, String release) {
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        Path out = Path.of(args.length > 1 ? args[1] : root.resolve("build/regions-java").toString())
                .toAbsolutePath().normalize();
        List<String> only = args.length > 2 && !args[2].isBlank() ? List.of(args[2].split(",")) : List.of();
        int threads = Integer.getInteger("taczspray.export.threads",
                Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));

        JsonObject dirs = json("/assets/taczspray/finishes/regions.json");
        JsonObject sha = json("/regions-sha.json");
        Map<String, Job> jobs = new TreeMap<>();
        List<String> wrong = new ArrayList<>();
        List<String> unpacked = new ArrayList<>();
        for (String release : RELEASES) {
            Path pack = root.resolve("build/tacz-pack").resolve(release).resolve("pack");
            if (!Files.isDirectory(pack)) {
                continue;
            }
            unpacked.add(release);
            String family = FAMILY.get(release);
            for (Map.Entry<String, JsonElement> g : dirs.entrySet()) {
                String gun = g.getKey();
                if (!only.isEmpty() && !only.contains(gun)) {
                    continue;
                }
                if (!Files.isRegularFile(pack.resolve(GunInputs.displayPath(gun)))) {
                    continue;   // this release has no such gun
                }
                for (Map.Entry<String, JsonElement> c : g.getValue().getAsJsonObject().entrySet()) {
                    String dir = c.getValue().isJsonPrimitive() ? c.getValue().getAsString()
                            : c.getValue().getAsJsonObject().has(family)
                            ? c.getValue().getAsJsonObject().get(family).getAsString() : null;
                    if (dir == null) {
                        wrong.add(gun + "_" + c.getKey() + ": regions.json has no directory for " + family);
                    } else if (!sha.has(dir)) {
                        wrong.add(dir + ": regions-sha.json has no hashes for it");
                    } else {
                        jobs.putIfAbsent(dir, new Job(dir, gun, GunSpec.Cover.of(c.getKey()), release));
                    }
                }
            }
        }
        if (unpacked.isEmpty()) {
            fail("no default gun pack unpacked under " + root.resolve("build/tacz-pack") + " (tools/extract.py)");
        }
        if (only.isEmpty()) {
            for (String dir : sha.keySet()) {
                if (!jobs.containsKey(dir)) {
                    wrong.add(dir + ": no unpacked release names it (unpacked: " + unpacked + ")");
                }
            }
        }
        if (!wrong.isEmpty()) {
            wrong.forEach(w -> System.out.println("  " + w));
            fail(wrong.size() + " directories cannot be exported");
        }

        Path temp = out.resolveSibling(out.getFileName() + ".tmp");
        delete(temp);
        Files.createDirectories(temp);
        long start = System.nanoTime();
        Map<String, Map<String, String>> written = new TreeMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            Map<String, GunInputs> inputs = new LinkedHashMap<>();
            List<Future<String>> results = new ArrayList<>();
            for (Job j : jobs.values()) {
                GunInputs in = inputs.computeIfAbsent(j.release + "/" + j.gun,
                        k -> GunInputs.read(j.gun, PaintRegionParityTest.files(root, j.release)));
                results.add(pool.submit(() -> export(j, in, sha.getAsJsonObject(j.dir), temp, written)));
            }
            for (Future<String> f : results) {
                String problem = f.get();
                if (problem != null) {
                    wrong.add(problem);
                }
            }
        } finally {
            pool.shutdown();
        }
        if (!wrong.isEmpty()) {
            wrong.forEach(w -> System.out.println("  " + w));
            delete(temp);
            fail(wrong.size() + " of " + jobs.size() + " directories did not come out as frozen; nothing written");
        }

        JsonObject done = new JsonObject();
        done.addProperty("what", "every region of the default gun packs, worked out by the mod's generator");
        done.addProperty("partial", !only.isEmpty());
        done.addProperty("releases", String.join(",", unpacked));
        done.addProperty("directories", written.size());
        JsonObject files = new JsonObject();
        written.forEach((dir, hashes) -> {
            JsonObject h = new JsonObject();
            hashes.forEach(h::addProperty);
            files.add(dir, h);
        });
        done.add("files", files);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        // put in place whole: the old export goes only once the new one is complete, export.json last
        Path old = out.resolveSibling(out.getFileName() + ".old");
        delete(old);
        if (Files.exists(out)) {
            Files.move(out, old, StandardCopyOption.ATOMIC_MOVE);
        }
        Files.move(temp, out, StandardCopyOption.ATOMIC_MOVE);
        Files.writeString(out.resolve("export.json"), gson.toJson(done), StandardCharsets.UTF_8);
        delete(old);
        System.out.printf("regionExport: %d directories from %s, every file as frozen, in %.0f s, to %s%n",
                written.size(), unpacked, (System.nanoTime() - start) / 1e9, out);
    }

    /** Works one directory out and writes it if every file is as frozen; otherwise what is wrong. */
    private static String export(Job j, GunInputs in, JsonObject want, Path temp,
                                 Map<String, Map<String, String>> written) throws IOException {
        RegionGenerator.Bins got;
        try {
            got = RegionGenerator.generate(in, GunSpec.shipped(), j.cover, j.release);
        } catch (RuntimeException e) {
            return j.dir + " (" + j.gun + " " + j.cover.key() + ", " + j.release + "): " + e;
        }
        byte[][] bins = {got.main(), got.lod(), got.mags()};
        Map<String, String> hashes = new TreeMap<>();
        for (int i = 0; i < FILES.length; i++) {
            JsonElement w = want.get(FILES[i]);
            if (w == null && bins[i] == null) {
                continue;
            }
            if (w == null || bins[i] == null) {
                return j.dir + ": " + FILES[i] + (w == null ? " generated, none frozen" : " frozen, none generated");
            }
            String h = RegionParityTest.sha256(bins[i]);
            if (!h.equals(w.getAsString())) {
                return j.dir + ": " + FILES[i] + " differs from the frozen hash";
            }
            hashes.put(FILES[i], h);
        }
        Path dir = temp.resolve(j.dir);
        Files.createDirectories(dir);
        for (int i = 0; i < FILES.length; i++) {
            if (bins[i] != null) {
                Files.write(dir.resolve(FILES[i]), bins[i]);
            }
        }
        synchronized (written) {
            written.put(j.dir, hashes);
        }
        return null;
    }

    private static JsonObject json(String resource) throws IOException {
        try (InputStream in = RegionExport.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("no " + resource);
            }
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void delete(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (Stream<Path> all = Files.walk(p)) {
            for (Path f : all.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(f);
            }
        }
    }

    private static void fail(String why) {
        System.err.println("regionExport: " + why);
        System.exit(1);
    }
}
