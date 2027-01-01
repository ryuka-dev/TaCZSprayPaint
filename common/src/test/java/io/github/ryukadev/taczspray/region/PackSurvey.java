package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * How the guns of other people's gun packs would be painted: every gun the index files of the zips in a folder name, read
 * together with a TaCZ release's default gun pack as the game reads them ({@link PackGun}), its shell settled as in the
 * game ({@link PackRegions#choose}, no override file). One line a gun in a table: its faces, how its shell was settled,
 * what of the gun's surface that paints, the bones left bare, and the same of the whole gun, which leaves its cartridges;
 * or why it is refused. For some of them also the regions,
 * and what they take. Then the same guess for the default guns, against the shells written for them by hand.
 *
 * <p>Run as {@code ./gradlew :common:packSurvey -Ppacks=<folder> [-PregionsOf=<n>th gun]}. The packs and the table stay on
 * this machine, never in the repository. A development tool.
 */
final class PackSurvey {
    private static final Pattern INDEX = Pattern.compile("data/([^/]+)/index/guns/(.+)\\.json");

    private PackSurvey() {
    }

    /** @param args the repository, the folder of packs, the table to write, regions of every how manyeth gun (0: none) */
    public static void main(String[] args) throws IOException {
        Path repo = Path.of(args[0]);
        int every = Integer.parseInt(args[3]);
        List<Path> packs;
        try (Stream<Path> s = Files.list(Path.of(args[1]))) {
            packs = s.filter(p -> p.getFileName().toString().endsWith(".zip")).sorted().toList();
        }
        Releases.Release newest = Releases.read(repo).stream().filter(Releases.Release::unpack)
                .reduce((a, b) -> b).orElseThrow();
        List<String> table = new ArrayList<>();
        table.add("gun\tpack\tfaces\tshell_by\tshell_share\tbare\twhole_share\tcartridges\tread_ms\tsettle_ms\tshell_px\tfull_px\tfar_px"
                + "\tregion_kb\tshell_ms\tfull_ms\trefused");
        Map<String, Integer> ends = new TreeMap<>();
        Map<String, ZipFile> of = new TreeMap<>();
        Map<String, String> guns = new TreeMap<>();
        Map<String, String> packOf = new TreeMap<>();
        List<ZipFile> open = new ArrayList<>();
        try (ZipFile jar = new ZipFile(repo.resolve("libs").resolve(newest.jar()).toFile())) {
            for (Path pack : packs) {
                ZipFile zip = open(pack);
                open.add(zip);
                zip.stream().filter(e -> !e.isDirectory()).forEach(e -> {
                    of.putIfAbsent(e.getName(), zip);
                    Matcher m = INDEX.matcher(e.getName());
                    if (m.matches()) {
                        String gun = m.group(1) + ":" + m.group(2);
                        guns.putIfAbsent(gun, e.getName());
                        packOf.putIfAbsent(gun, pack.getFileName().toString());
                    }
                });
            }
            GunInputs.Files files = files(of, JarPack.files(jar));
            int n = 0;
            for (Map.Entry<String, String> e : guns.entrySet()) {
                String gun = e.getKey();
                boolean regions = every > 0 && n++ % every == 0;
                String line;
                String end;
                try {
                    line = one(gun, display(of.get(e.getValue()), e.getValue()), files, regions, packOf.get(gun));
                    end = "by " + line.split("\t")[3];
                } catch (BadModelException bad) {
                    line = gun + "\t" + packOf.get(gun) + "\t".repeat(15) + bad.getMessage();
                    end = "refused: " + bad.getMessage().replaceAll("\\S+:\\S+", "<name>").replaceAll("\\d+", "N");
                }
                table.add(line);
                ends.merge(end, 1, Integer::sum);
            }
            System.out.println("[survey] " + guns.size() + " guns in " + packs.size() + " packs");
            ends.forEach((k, v) -> System.out.println("[survey] " + v + " " + k));
            defaults(jar, newest.family());
        } finally {
            for (ZipFile z : open) {
                z.close();
            }
        }
        Files.write(Path.of(args[2]), table, StandardCharsets.UTF_8);
        System.out.println("[survey] written to " + args[2]);
    }

    private static String one(String gun, String display, GunInputs.Files files, boolean regions, String pack) {
        long t0 = System.nanoTime();
        PackGun g = PackGun.read(gun, display, files);
        long t1 = System.nanoTime();
        RegionWork work = new RegionWork(RegionCheckpoint.NONE);
        JsonObject geometry = BoxUv.perFace(g.files().geometry(work), work);
        List<Face> faces = ModelFaces.load(geometry, work);
        PackRegions.Chosen shell = PackRegions.choose(geometry, null, GunSpec.Cover.SHELL, said -> { }, work);
        GunSpec.Region full = PackRegions.choose(geometry, null, GunSpec.Cover.FULL, said -> { }, work).region();
        long t2 = System.nanoTime();
        double whole = area(geometry, faces, new GunSpec.Region(GunSpec.roots(geometry), List.of()));
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "%s\t%s\t%d\t%s\t%.2f\t%s\t%.2f\t%s\t%d\t%d", gun,
                pack,
                faces.size(), shell.by(), area(geometry, faces, shell.region()) / whole,
                String.join(" ", shell.region().exclude()), area(geometry, faces, full) / whole,
                String.join(" ", full.exclude()), (t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000));
        if (!regions) {
            return out + "\t".repeat(7);
        }
        RegionGenerator.Bins[] bins = new RegionGenerator.Bins[2];
        long[] ms = new long[2];
        for (int i = 0; i < 2; i++) {
            long from = System.nanoTime();
            bins[i] = PackRegions.generate(g, null, i == 0 ? GunSpec.Cover.SHELL : GunSpec.Cover.FULL,
                    said -> System.out.println("[survey] " + gun + ": " + said), new RegionWork(RegionCheckpoint.NONE));
            ms[i] = (System.nanoTime() - from) / 1_000_000;
        }
        return out + String.format(Locale.ROOT, "\t%d\t%d\t%d\t%d\t%d\t%d\t", texels(bins[0].main()),
                texels(bins[1].main()), bins[1].lod() == null ? 0 : texels(bins[1].lod()),
                (bins[0].main().length + bins[1].main().length) / 1024, ms[0], ms[1]);
    }

    private static int texels(byte[] bin) {
        try {
            return io.github.ryukadev.taczspray.client.SkinTexels.read(new java.io.ByteArrayInputStream(bin)).count;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The guess for the default guns against their own shells: how much of either's surface both have. */
    private static void defaults(ZipFile jar, String release) {
        GunSpec spec = GunSpec.shipped();
        List<String> lines = new ArrayList<>();
        double sum = 0;
        int n = 0;
        for (String gun : spec.guns()) {
            if (!JarPack.has(jar, gun)) {
                continue;
            }
            RegionWork work = new RegionWork(RegionCheckpoint.NONE);
            JsonObject geometry = GunInputs.read(gun, JarPack.files(jar)).geometry(work);
            List<Face> faces = ModelFaces.load(geometry, work);
            GunSpec.Region hand = spec.region(gun, GunSpec.Cover.SHELL, release, geometry);
            ShellGuess.Guess guess = ShellGuess.guess(geometry, faces);
            if (guess == null) {
                lines.add(String.format(Locale.ROOT, "%5.2f  %s: no guess", 0.0, gun));
                n++;
                continue;
            }
            Set<String> a = GunSpec.paintedBones(geometry, hand);
            Set<String> b = GunSpec.paintedBones(geometry, guess.shell());
            Set<String> both = new HashSet<>(a);
            both.retainAll(b);
            double same = area(faces, both);
            double one = area(faces, a);
            double other = area(faces, b);
            double iou = same / (one + other - same);
            Set<String> extra = new HashSet<>(b);
            extra.removeAll(a);
            lines.add(String.format(Locale.ROOT, "%5.2f  %s: guessed %.0f%% of the gun's own shell, %.0f%% beside it",
                    iou, gun, 100 * same / one, 100 * area(faces, extra) / one));
            sum += iou;
            n++;
        }
        lines.sort(null);
        System.out.println(String.format(Locale.ROOT, "[survey] the guess for the %d default guns against their own "
                + "shells: %.2f of the surface of both together on average", n, sum / n));
        lines.forEach(l -> System.out.println("[survey]   " + l));
    }

    private static double area(JsonObject geometry, List<Face> faces, GunSpec.Region region) {
        return area(faces, GunSpec.paintedBones(geometry, region));
    }

    private static double area(List<Face> faces, Set<String> bones) {
        double sum = 0;
        for (Face f : faces) {
            sum += bones.contains(f.bone()) ? f.la() * f.lb() : 0;
        }
        return sum;
    }

    /** The display the index names, as TaCZ reads it: a name without a namespace is of {@code minecraft}. */
    private static String display(ZipFile zip, String index) {
        try (InputStream in = zip.getInputStream(zip.getEntry(index))) {
            JsonElement e = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            JsonElement display = e.isJsonObject() ? e.getAsJsonObject().get("display") : null;
            if (display == null || !display.isJsonPrimitive()) {
                throw new BadModelException("its index names no display");
            }
            String id = display.getAsString();
            return id.indexOf(':') < 0 ? "minecraft:" + id : id;
        } catch (IOException x) {
            throw new UncheckedIOException(x);
        } catch (com.google.gson.JsonParseException x) {
            throw new BadModelException("its index does not read");
        }
    }

    /** All packs' files over the default gun pack's, as the game has them. */
    private static GunInputs.Files files(Map<String, ZipFile> of, GunInputs.Files dflt) {
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                return pack(GunInputs.NAMESPACE, path, maxBytes);
            }

            @Override
            public byte[] pack(String namespace, String path, int maxBytes) {
                String name = "assets/" + namespace + "/" + path;
                ZipFile zip = of.get(name);
                if (zip == null) {
                    return namespace.equals(GunInputs.NAMESPACE) ? dflt.pack(path, maxBytes) : null;
                }
                ZipEntry e = zip.getEntry(name);
                try (InputStream in = zip.getInputStream(e)) {
                    return GunInputs.Files.readAtMost(in, maxBytes, path);
                } catch (IOException x) {
                    throw new UncheckedIOException(x);
                }
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                return dflt.internalAnimation(name, maxBytes);
            }
        };
    }

    /** Zips made on a Chinese Windows name their entries in GBK. */
    private static ZipFile open(Path pack) throws IOException {
        try {
            ZipFile z = new ZipFile(pack.toFile(), StandardCharsets.UTF_8);
            z.stream().count();
            return z;
        } catch (IllegalArgumentException | java.util.zip.ZipException e) {
            return new ZipFile(pack.toFile(), Charset.forName("GBK"));
        }
    }
}
