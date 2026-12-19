package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.ReleaseFamily;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The TaCZ releases the mod supports, as {@code tools/tacz-releases.json} lists them: the one list the development tools
 * and the tests that read default gun packs go by ({@code tools/extract.py}, {@link RegionFreeze},
 * {@link RegionExport}, the parity tests). Not in the jar: the game goes by {@link GunSpec#RELEASES}, which the
 * list's families must equal (ReleasesTest).
 *
 * <p>A release's family is what {@code guns.json} and {@code build/tacz-pack/} call it ("1.2.0"); {@code regions.json}
 * keys it by {@link #regionsKey} ("1.2"), and a region directory of only some families ends in {@link #suffix} ("12").
 */
final class Releases {
    /**
     * One release jar.
     *
     * @param release TaCZ's version ("1.2.0-hotfix")
     * @param loader  "forge" or "neoforge"
     * @param jar     its file name in {@code libs/}
     * @param sha256  the jar's SHA-256, as downloaded from Modrinth and checked there by its SHA-512
     * @param family  the release family whose default gun pack it ships ({@link GunSpec#RELEASES})
     * @param unpack  whether {@code tools/extract.py} unpacks this one for its family (one per family: the release
     *                with every gun any of the family has, which {@link RegionFreeze} checks)
     */
    record Release(String release, String loader, String jar, String sha256, String family, boolean unpack) {
    }

    private static final Set<String> LOADERS = Set.of("forge", "neoforge");

    private Releases() {
    }

    /** The repository's root: {@code -Dtaczspray.repo}, else the parent of the working directory (a subproject's). */
    static Path repo() {
        return Path.of(System.getProperty("taczspray.repo", "..")).toAbsolutePath().normalize();
    }

    /** The list in this repository. */
    static List<Release> all() {
        return read(repo());
    }

    /**
     * The list under {@code root}, checked: every field there, each jar once, each release once per loader, exactly one
     * release to unpack per family.
     *
     * @throws IllegalStateException for a list that is not one
     */
    static List<Release> read(Path root) {
        Path file = root.resolve("tools/tacz-releases.json");
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
        List<Release> out = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(text).getAsJsonArray()) {
            JsonObject o = e.getAsJsonObject();
            if (!o.keySet().equals(Set.of("release", "loader", "jar", "sha256", "family", "unpack"))) {
                throw new IllegalStateException(file + ": want release, loader, jar, sha256, family, unpack: " + o);
            }
            out.add(new Release(o.get("release").getAsString(), o.get("loader").getAsString(),
                    o.get("jar").getAsString(), o.get("sha256").getAsString(), o.get("family").getAsString(),
                    o.get("unpack").getAsBoolean()));
        }
        check(out, file.toString());
        return List.copyOf(out);
    }

    static void check(List<Release> rows, String where) {
        Set<String> jars = new HashSet<>();
        Set<String> labels = new HashSet<>();
        Map<String, Integer> unpacked = new TreeMap<>();
        for (Release r : rows) {
            if (!LOADERS.contains(r.loader())) {
                throw new IllegalStateException(where + ": " + r.release() + ": loader " + r.loader());
            }
            if (!jars.add(r.jar())) {
                throw new IllegalStateException(where + ": " + r.jar() + " twice");
            }
            if (!labels.add(r.release() + " " + r.loader())) {
                throw new IllegalStateException(where + ": " + r.release() + " on " + r.loader() + " twice");
            }
            unpacked.merge(r.family(), r.unpack() ? 1 : 0, Integer::sum);
        }
        unpacked.forEach((family, n) -> {
            if (n != 1) {
                throw new IllegalStateException(where + ": family " + family + " has " + n
                        + " releases to unpack, not one");
            }
        });
    }

    /** Why the release's jar in {@code root}'s {@code libs/} is not the one listed; null when it is. */
    static String verify(Path root, Release r) throws IOException {
        Path jar = root.resolve("libs").resolve(r.jar());
        if (!Files.isRegularFile(jar)) {
            return "missing " + jar + " (the unmodified release, from Modrinth)";
        }
        String got;
        try (java.io.InputStream in = Files.newInputStream(jar)) {
            java.security.MessageDigest d = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) {
                d.update(buf, 0, n);
            }
            got = java.util.HexFormat.of().formatHex(d.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        return got.equals(r.sha256()) ? null : jar + " is not the release tools/tacz-releases.json lists (SHA-256 "
                + got + ", listed " + r.sha256() + "): download it again from Modrinth";
    }

    /** The families, oldest first. */
    static List<String> families(List<Release> rows) {
        return rows.stream().map(Release::family).distinct().sorted(Comparator.comparing(f -> f,
                ReleaseFamily::compare)).toList();
    }

    /** This repository's families, oldest first: what the parity tests run over, one unpacked pack each. */
    static List<String> families() {
        return families(all());
    }

    /**
     * What {@code layouts.json} calls a release: its version, and its loader where the list has that version on more
     * than one ("1.1.6-hotfix", "1.2.0-hotfix neoforge").
     */
    static String label(Release r, List<Release> rows) {
        long loaders = rows.stream().filter(o -> o.release().equals(r.release())).count();
        return loaders > 1 ? r.release() + " " + r.loader() : r.release();
    }

    /** How {@code regions.json} keys a family: without trailing ".0" past the second number ("1.2.0" is "1.2"). */
    static String regionsKey(String family) {
        String k = family;
        while (k.endsWith(".0") && k.chars().filter(c -> c == '.').count() > 1) {
            k = k.substring(0, k.length() - 2);
        }
        return k;
    }

    /** The end of a directory's name that only some families use: the key's numbers ("116", "12"). */
    static String suffix(String family) {
        return regionsKey(family).replace(".", "");
    }
}
