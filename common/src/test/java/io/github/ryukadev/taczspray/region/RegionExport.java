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
import java.util.TreeSet;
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
 * before anything is written, so a tool never reads a region the mod would not work out. A guns.json changed and not
 * frozen yet is refused before anything is worked out, saying what to do (freeze, set it back, or export a trial). The export is written beside
 * the old one and put in its place whole, with {@code export.json} last; a run that fails leaves the old one as it was.
 *
 * <p>A trial ({@code -PregionSpec=<guns.json>}) works the regions of the guns that file has out by its rules instead,
 * holds them to nothing and writes {@code build/regions-trial/}, its {@code export.json} saying {@code "trial": true}
 * and the file's hash: to look at a shell before it is frozen ({@code ./gradlew :common:regionFreeze}). Its rules may
 * differ by release where the frozen ones do not, so each unpacked release gets its own {@code <release>/<directory>};
 * a gun the shipped {@code regions.json} does not have yet goes to {@code <release>/<gun>_<cover>}. A directory a
 * trial's shells cannot be worked out for (a bone a release lacks, nothing to paint) does not stop the others: it is
 * left out, and {@code export.json}'s {@code "failed"} says why.
 *
 * <p>Arguments: the repository's root, the folder to write, optionally guns to export (comma separated; a partial
 * export, which {@code export.json} says), and optionally the trial's {@code guns.json}.
 */
public final class RegionExport {
    private static final String[] FILES = {"main.bin", "lod.bin", "mags.bin"};

    private RegionExport() {
    }

    /** One directory to write: the gun, the cover and the release to work it out from. */
    private record Job(String dir, String gun, GunSpec.Cover cover, String release) {
    }

    /**
     * The guns whose rules in spec are not the ones their frozen directory's files were recorded under
     * ({@code region-version.json} at the generator's version): guns.json was changed and not frozen yet.
     */
    private static TreeSet<String> unfrozen(Iterable<Job> jobs, GunSpec spec, JsonObject sha) throws IOException {
        JsonObject records = json("/region-version.json").getAsJsonObject(String.valueOf(RegionGenerator.VERSION));
        JsonObject recorded = records == null ? new JsonObject() : records.getAsJsonObject("regions");
        TreeSet<String> changed = new TreeSet<>();
        for (Job j : jobs) {
            Map<String, String> files = new TreeMap<>();
            sha.getAsJsonObject(j.dir).entrySet().forEach(f -> files.put(f.getKey(), f.getValue().getAsString()));
            JsonElement digest = recorded.has(j.dir)
                    ? recorded.getAsJsonObject(j.dir).get(FreezePlan.rulesHash(spec.rules(j.gun))) : null;
            if (digest == null || !digest.getAsString().equals(FreezePlan.filesDigest(files))) {
                changed.add(j.gun);
            }
        }
        return changed;
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        Path out = Path.of(args.length > 1 ? args[1] : root.resolve("build/regions-java").toString())
                .toAbsolutePath().normalize();
        List<String> only = args.length > 2 && !args[2].isBlank() ? List.of(args[2].split(",")) : List.of();
        Path trialFile = args.length > 3 && !args[3].isBlank() ? Path.of(args[3]) : null;
        GunSpec spec = trialFile == null ? GunSpec.shipped() : GunSpec.read(Files.readAllBytes(trialFile));
        boolean trial = trialFile != null;
        // newest first: a directory several releases name is worked out from the first (a trial has one per release)
        List<String> releases = new ArrayList<>(Releases.families());
        java.util.Collections.reverse(releases);
        int threads = Integer.getInteger("taczspray.export.threads",
                Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));

        JsonObject dirs = json("/assets/taczspray/finishes/regions.json");
        JsonObject sha = json("/regions-sha.json");
        Map<String, Job> jobs = new TreeMap<>();
        List<String> wrong = new ArrayList<>();
        List<String> unpacked = new ArrayList<>();
        for (String release : releases) {
            Path pack = root.resolve("build/tacz-pack").resolve(release).resolve("pack");
            if (!Files.isDirectory(pack)) {
                continue;
            }
            unpacked.add(release);
            String family = Releases.regionsKey(release);
            for (String gun : trial ? spec.guns() : dirs.keySet()) {
                if (!only.isEmpty() && !only.contains(gun)) {
                    continue;
                }
                if (!Files.isRegularFile(pack.resolve(GunInputs.displayPath(gun)))) {
                    continue;   // this release has no such gun
                }
                for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                    JsonElement c = dirs.has(gun) ? dirs.getAsJsonObject(gun).get(cover.key()) : null;
                    String dir = c == null ? (trial ? gun + "_" + cover.key() : null)
                            : c.isJsonPrimitive() ? c.getAsString()
                            : c.getAsJsonObject().has(family) ? c.getAsJsonObject().get(family).getAsString() : null;
                    if (dir == null) {
                        wrong.add(gun + "_" + cover.key() + ": regions.json has no directory for " + family);
                    } else if (!trial && !sha.has(dir)) {
                        wrong.add(dir + ": regions-sha.json has no hashes for it");
                    } else {
                        String key = trial ? release + "/" + dir : dir;
                        jobs.putIfAbsent(key, new Job(key, gun, cover, release));
                    }
                }
            }
        }
        if (unpacked.isEmpty()) {
            fail("no default gun pack unpacked under " + root.resolve("build/tacz-pack") + " (tools/extract.py)");
        }
        if (only.isEmpty() && !trial) {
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
        if (!trial) {
            TreeSet<String> changed = unfrozen(jobs.values(), spec, sha);
            if (!changed.isEmpty()) {
                String guns = String.join(",", changed);
                fail("guns.json's rules for " + guns + " are not the frozen ones (changed, not yet frozen), so the "
                        + "frozen regions cannot be exported from it. Freeze them (./gradlew :common:regionFreeze "
                        + "-Paccept=" + guns + ", then again with -Pwrite), or set guns.json back (git stash) to export "
                        + "the frozen regions; to look at the change without freezing, export a trial: ./gradlew "
                        + ":common:regionExport -PregionSpec=common/src/main/resources/taczspray-region/guns.json");
            }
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
                results.add(pool.submit(() -> export(j, in, spec, trial ? null : sha.getAsJsonObject(j.dir), temp,
                        written)));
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
        // a trial is someone's shells being tried: one that names a bone a release lacks, or paints nothing, must not
        // hide the others; the export says which did not come out and why, and the tools refuse those directories
        Map<String, String> failed = new TreeMap<>();
        if (!wrong.isEmpty() && trial) {
            for (String w : wrong) {
                String dir = w.indexOf(' ') < 0 ? w : w.substring(0, w.indexOf(' '));
                failed.put(dir.endsWith(":") ? dir.substring(0, dir.length() - 1) : dir, w);
            }
            wrong.forEach(w -> System.out.println("  did not come out: " + w));
        } else if (!wrong.isEmpty()) {
            wrong.forEach(w -> System.out.println("  " + w));
            delete(temp);
            fail(wrong.size() + " of " + jobs.size() + " directories did not come out as frozen; nothing written");
        }

        JsonObject done = new JsonObject();
        done.addProperty("what", trial ? "a trial: regions worked out by another guns.json, held to no hashes"
                : "every region of the default gun packs, worked out by the mod's generator");
        done.addProperty("partial", !only.isEmpty());
        if (trial) {
            done.addProperty("trial", true);
            done.addProperty("spec", trialFile.toString().replace('\\', '/'));
            done.addProperty("spec_sha256", RegionParityTest.sha256(Files.readAllBytes(trialFile)));
        }
        done.addProperty("releases", String.join(",", unpacked));
        done.addProperty("directories", written.size());
        JsonObject files = new JsonObject();
        written.forEach((dir, hashes) -> {
            JsonObject h = new JsonObject();
            hashes.forEach(h::addProperty);
            files.add(dir, h);
        });
        done.add("files", files);
        if (trial) {
            JsonObject why = new JsonObject();
            failed.forEach(why::addProperty);
            done.add("failed", why);
        }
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
        System.out.printf("regionExport: %d directories from %s, %s, in %.0f s, to %s%n", written.size(), unpacked,
                trial ? "a trial of " + trialFile + (failed.isEmpty() ? "" : ", " + failed.size() + " not out (above)")
                        : "every file as frozen", (System.nanoTime() - start) / 1e9, out);
    }

    /**
     * Works one directory out and writes it if every file is as frozen (or, for a trial, {@code want} null, as it
     * comes); otherwise what is wrong.
     */
    private static String export(Job j, GunInputs in, GunSpec spec, JsonObject want, Path temp,
                                 Map<String, Map<String, String>> written) throws IOException {
        RegionGenerator.Bins got;
        try {
            got = RegionGenerator.generate(in, spec, j.cover, j.release);
        } catch (RuntimeException e) {
            return j.dir + " (" + j.gun + " " + j.cover.key() + ", " + j.release + "): " + e;
        }
        byte[][] bins = {got.main(), got.lod(), got.mags()};
        Map<String, String> hashes = new TreeMap<>();
        for (int i = 0; i < FILES.length; i++) {
            if (want == null) {
                if (bins[i] != null) {
                    hashes.put(FILES[i], RegionParityTest.sha256(bins[i]));
                }
                continue;
            }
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
