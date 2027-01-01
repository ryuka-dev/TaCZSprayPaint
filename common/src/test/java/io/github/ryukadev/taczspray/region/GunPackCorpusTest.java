package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads every gun of other people's gun packs (zips in {@code -PcorpusRoot}) as the region generator would: their
 * files, models, far models, animations and textures. Only how the reading goes: what is refused as a bad model and
 * why, and anything else thrown (a bug), with the time it took. Another namespace's guns are read as if they were the
 * default pack's (the generator reads only {@code tacz}); a file not in the pack is looked for under its {@code tacz}
 * namespace, then in the default gun pack beside {@code -PcorpusAnimations} (its {@code ../pack}). Run only as {@code ./gradlew :common:corpusTest}; the packs
 * are not in the repository.
 *
 * <p>With {@code -PcorpusOut=<empty dir>}, each gun that reads is also written there as a {@link GunBundle}
 * ({@code 000.bin}, ...), with {@code index.tsv} (bundle, pack, namespace, gun, texture size, far texture size, model
 * bytes) and {@code refused.tsv}: the census's {@code -PcensusCorpus}. The list is made afresh from whatever packs are
 * in the folder; neither it nor the bundles go into the repository.
 */
@Tag("corpus")
class GunPackCorpusTest {
    private static final Pattern DISPLAY = Pattern.compile("(.*?)assets/([^/]+)/display/guns/([^/]+)\\.json");

    @Test
    void everyGunOfEveryPack() throws IOException {
        Path root = Path.of(System.getProperty("taczspray.corpus.root"));
        Path internal = Path.of(System.getProperty("taczspray.corpus.animations"));
        List<Path> packs;
        try (Stream<Path> s = Files.list(root)) {
            packs = s.filter(p -> p.getFileName().toString().endsWith(".zip")).sorted().toList();
        }
        String outProperty = System.getProperty("taczspray.corpus.out", "");
        Path out = outProperty.isEmpty() ? null : Path.of(outProperty);
        List<String> index = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        if (out != null) {
            Files.createDirectories(out);
            try (Stream<Path> s = Files.list(out)) {
                if (s.findAny().isPresent()) {
                    throw new IllegalStateException(out + " is not empty: bundles of another run would be mixed in");
                }
            }
        }
        Map<String, Integer> reasons = new TreeMap<>();
        List<String> bugs = new ArrayList<>();
        int guns = 0;
        int read = 0;
        int faces = 0;
        long slowest = 0;
        String slowestGun = "";
        for (Path pack : packs) {
            int packGuns = 0;
            int packRead = 0;
            try (ZipFile zip = open(pack)) {
                Map<String, ZipEntry> entries = new LinkedHashMap<>();
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    ZipEntry z = e.nextElement();
                    entries.put(z.getName(), z);
                }
                for (String name : entries.keySet()) {
                    Matcher m = DISPLAY.matcher(name);
                    if (!m.matches()) {
                        continue;
                    }
                    String prefix = m.group(1) + "assets/" + m.group(2) + "/";
                    String ns = m.group(2);
                    String file = m.group(3);
                    String gun = file.endsWith("_display") ? file.substring(0, file.length() - "_display".length()) : file;
                    guns++;
                    packGuns++;
                    long t0 = System.nanoTime();
                    try {
                        GunInputs.Files files = files(zip, entries, prefix, ns, name, gun, internal);
                        GunInputs in = GunInputs.read(gun, files);
                        int n = ModelFaces.load(in.geometry()).size();
                        if (in.farGeometry() != null) {
                            n += ModelFaces.load(in.farGeometry()).size();
                        }
                        for (Map.Entry<String, byte[]> a : in.animations().entrySet()) {
                            Animations.moving(a.getKey(), JsonParser.parseString(new String(a.getValue(),
                                    StandardCharsets.UTF_8)));
                        }
                        TextureAlpha t = TextureAlpha.read(in.texture());
                        TextureAlpha far = in.farTexture() == null ? null : TextureAlpha.read(in.farTexture());
                        if (out != null) {
                            String id = String.format("%03d", index.size());
                            GunBundle.write(out.resolve(id + ".bin"), in);
                            index.add(id + "\t" + pack.getFileName() + "\t" + ns + "\t" + gun + "\t" + t.width() + "x"
                                    + t.height() + "\t" + (far == null ? "-" : far.width() + "x" + far.height()) + "\t"
                                    + in.model().length);
                        }
                        faces += n;
                        read++;
                        packRead++;
                    } catch (BadModelException e) {
                        String why = e.getMessage() == null ? "(no message)" : e.getMessage()
                                .replaceAll("[a-z0-9_]+:[a-z0-9_/.-]+", "<name>").replaceAll("\\d+", "N");
                        reasons.merge(why.length() > 140 ? why.substring(0, 140) : why, 1, Integer::sum);
                        refused.add(pack.getFileName() + "\t" + ns + "\t" + gun + "\t" + e.getMessage());
                    } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
                        bugs.add(pack.getFileName() + " " + ns + ":" + gun + ": " + e);
                        refused.add(pack.getFileName() + "\t" + ns + "\t" + gun + "\tTHROWN " + e);
                    }
                    long ms = (System.nanoTime() - t0) / 1_000_000;
                    if (ms > slowest) {
                        slowest = ms;
                        slowestGun = pack.getFileName() + " " + ns + ":" + gun;
                    }
                }
            }
            System.out.println("[corpus] " + pack.getFileName() + ": " + packRead + " of " + packGuns + " guns read");
        }
        System.out.println("[corpus] all: " + read + " of " + guns + " guns read, " + faces + " faces; slowest "
                + slowest + " ms (" + slowestGun + ")");
        reasons.forEach((why, n) -> System.out.println("[corpus] refused " + n + ": " + why));
        bugs.forEach(b -> System.out.println("[corpus] THROWN " + b));
        System.out.println("[corpus] thrown other than as a bad model: " + bugs.size());
        if (out != null) {
            Files.write(out.resolve("index.tsv"), index, StandardCharsets.UTF_8);
            Files.write(out.resolve("refused.tsv"), refused, StandardCharsets.UTF_8);
            System.out.println("[corpus] " + index.size() + " bundles written to " + out.toAbsolutePath());
        }
    }

    private static ZipFile open(Path pack) throws IOException {
        try {
            ZipFile z = new ZipFile(pack.toFile(), StandardCharsets.UTF_8);
            z.stream().count();
            return z;
        } catch (IllegalArgumentException | java.util.zip.ZipException e) {
            return new ZipFile(pack.toFile(), Charset.forName("GBK"));
        }
    }

    private static GunInputs.Files files(ZipFile zip, Map<String, ZipEntry> entries, String prefix, String ns,
                                         String displayEntry, String gun, Path internal) {
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                if (path.equals("display/guns/" + gun + "_display.json")) {
                    byte[] raw = read(entries.get(displayEntry), maxBytes, path);
                    if (raw == null || ns.equals(GunInputs.NAMESPACE)) {
                        return raw;
                    }
                    return new String(raw, StandardCharsets.UTF_8).replace("\"" + ns + ":", "\"" + GunInputs.NAMESPACE
                            + ":").getBytes(StandardCharsets.UTF_8);
                }
                // a pack may keep its files under another namespace than its displays' (often tacz's)
                ZipEntry e = entries.get(prefix + path);
                if (e == null) {
                    String top = prefix.substring(0, prefix.length() - (ns.length() + 1));
                    e = entries.get(top + GunInputs.NAMESPACE + "/" + path);
                }
                if (e == null) {
                    // or name the default gun pack's own files (a display copied from it)
                    Path own = internal.getParent().resolve("pack").resolve(path);
                    if (Files.isRegularFile(own)) {
                        try (InputStream in = Files.newInputStream(own)) {
                            return GunInputs.Files.readAtMost(in, maxBytes, path);
                        } catch (IOException x) {
                            throw new java.io.UncheckedIOException(x);
                        }
                    }
                }
                return read(e, maxBytes, path);
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                Path p = internal.resolve(name);
                if (!Files.isRegularFile(p)) {
                    return null;
                }
                try (InputStream in = Files.newInputStream(p)) {
                    return GunInputs.Files.readAtMost(in, maxBytes, name);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }

            private byte[] read(ZipEntry e, int maxBytes, String path) {
                if (e == null || e.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(e)) {
                    return GunInputs.Files.readAtMost(in, maxBytes, path);
                } catch (IOException x) {
                    throw new java.io.UncheckedIOException(x);
                }
            }
        };
    }
}
