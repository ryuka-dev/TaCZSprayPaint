package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Not a check: a census of what generating each region takes, to set {@link RegionLimits} and the weights of
 * {@link RegionWork} from, and for the report of each gun's time, allocation and memory. Every region of the default
 * gun packs ({@code build/tacz-pack}, as {@link RegionParityTest} generates them) and, with
 * {@code -PcensusCorpus=<dir>}, every gun bundle in that directory (third-party packs read ahead of time, one file a
 * gun, the whole gun as a third party's is painted). One line a region in {@code build/reports/region-census/}: the
 * time, the bytes allocated, each kind's count, the units, the longest stretch between two checkpoints.
 *
 * <p>{@code ./gradlew :common:regionCensus [-PcensusCorpus=dir] [-PcensusPasses=2] [-PcensusMemory=true]
 * [-PcensusCopies=k]}. With memory, each region is generated after a full collection and the heap's peak is read after
 * it (slower). Each line ends with the first 16 hex digits of the SHA-256 of the main, far and magazines files made.
 *
 * <p>With copies, each region is also generated from {@code k} copies of its gun made in memory, each with the colour
 * of one opaque pixel of its texture changed (a pack of many guns that share a model, as large packs are): the files
 * made must be the same, and so must the work counted, but for the texture file's bytes (written again, it compresses
 * differently); any that is not fails the run.
 */
@Tag("census")
class RegionCensusTest {
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    /** The time between checkpoints, from the start to the first and from the last to the end included. */
    private static final class Gaps implements RegionCheckpoint {
        private static final StackWalker WALKER = StackWalker.getInstance();
        private static final List<java.lang.management.GarbageCollectorMXBean> GC =
                ManagementFactory.getGarbageCollectorMXBeans();
        long last = System.nanoTime();
        long gcLast = gcMillis();
        long longest;
        /** Of the longest stretch, the collector's time (ms, as the collectors count it). */
        long longestGc;
        /** The longest stretch less the collector's time within it. */
        long longestNet;
        int calls;
        String where = "start";
        String longestBetween = "start";
        /** Where the longest stretch less the collector's time was. */
        String netBetween = "start";
        private boolean netNew;

        @Override
        public void reached() {
            long now = System.nanoTime();
            long gc = gcMillis();
            stretch(now, gc);
            String here = WALKER.walk(f -> f.skip(2).limit(3).map(x -> x.getClassName()
                    .substring(x.getClassName().lastIndexOf('.') + 1) + "." + x.getMethodName() + ":"
                    + x.getLineNumber()).reduce((a, b) -> a + "<" + b).orElse("?"));
            if (longestBetween.isEmpty()) {
                longestBetween = where + " -> " + here;
            }
            if (netNew) {
                netBetween = where + " -> " + here;
                netNew = false;
            }
            where = here;
            last = now;
            gcLast = gc;
            calls++;
        }

        /** Notes a stretch ending now; the place is set by the caller when it is the longest. */
        private void stretch(long now, long gc) {
            if (now - last > longest) {
                longest = now - last;
                longestGc = gc - gcLast;
                longestBetween = "";
            }
            long net = now - last - (gc - gcLast) * 1_000_000;
            if (net > longestNet) {
                longestNet = net;
                netNew = true;
            }
        }

        static long gcMillis() {
            long t = 0;
            for (java.lang.management.GarbageCollectorMXBean b : GC) {
                t += Math.max(0, b.getCollectionTime());
            }
            return t;
        }

        void end() {
            long now = System.nanoTime();
            stretch(now, gcMillis());
            if (longestBetween.isEmpty()) {
                longestBetween = where + " -> end";
            }
            if (netNew) {
                netBetween = where + " -> end";
            }
        }
    }

    private record Job(String set, String name, GunInputs in, GunSpec spec, GunSpec.Cover cover, String release) {
    }

    @Test
    void census() throws IOException {
        Path root = PaintRegionParityTest.root();
        List<Job> jobs = new ArrayList<>();
        GunSpec shipped = GunSpec.shipped();
        JsonObject dirs = json("/assets/taczspray/finishes/regions.json");
        for (String release : List.of("1.1.6", "1.1.7", "1.1.8", "1.2.0")) {
            Path pack = root.resolve("build/tacz-pack").resolve(release);
            if (!Files.isDirectory(pack.resolve("pack"))) {
                continue;
            }
            GunInputs.Files files = PaintRegionParityTest.files(release);
            for (Map.Entry<String, JsonElement> g : dirs.entrySet()) {
                String gun = g.getKey();
                if (!Files.isRegularFile(pack.resolve("pack").resolve(GunInputs.displayPath(gun)))) {
                    continue;
                }
                GunInputs in = GunInputs.read(gun, files);
                for (String c : g.getValue().getAsJsonObject().keySet()) {
                    jobs.add(new Job(release, gun + "_" + c, in, shipped, GunSpec.Cover.of(c), release));
                }
            }
        }
        String corpus = System.getProperty("taczspray.census.corpus", "");
        if (!corpus.isEmpty()) {
            List<Path> bundles;
            try (Stream<Path> s = Files.list(Path.of(corpus))) {
                bundles = s.filter(p -> p.toString().endsWith(".bin")).sorted().toList();
            }
            for (Path p : bundles) {
                GunInputs in = GunBundle.read(p);
                String id = p.getFileName().toString().replace(".bin", "");
                GunSpec spec = GunSpec.read(("{\"" + in.gun() + "\": {\"shell\": {\"include\": []}}}")
                        .getBytes(StandardCharsets.UTF_8));
                jobs.add(new Job("corpus", id + "_" + in.gun(), in, spec, GunSpec.Cover.FULL, "1.2.0"));
            }
        }
        Assumptions.assumeFalse(jobs.isEmpty(), "no gun pack here");
        int passes = Integer.getInteger("taczspray.census.passes", 2);
        // -PcensusOnly=<regex>: only the regions whose name matches (to look again at a few)
        String only = System.getProperty("taczspray.census.only", "");
        if (!only.isEmpty()) {
            java.util.regex.Pattern keep = java.util.regex.Pattern.compile(only);
            jobs.removeIf(j -> !keep.matcher(j.name()).find());
        }
        boolean memory = Boolean.getBoolean("taczspray.census.memory");
        int copies = Integer.getInteger("taczspray.census.copies", 0);
        List<String> mismatches = new ArrayList<>();
        List<String> unusable = new ArrayList<>();
        List<MemoryPoolMXBean> heap = ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(m -> m.getType() == MemoryType.HEAP).toList();
        Path out = Path.of("build/reports/region-census");
        Files.createDirectories(out);
        System.out.println("fma: " + (Fma.HARDWARE ? "the processor's" : "software") + "; " + jobs.size()
                + " regions, " + passes + " passes");
        for (int pass = 1; pass <= passes; pass++) {
            List<String> lines = new ArrayList<>();
            StringBuilder head = new StringBuilder("set\tregion\tms\talloc_mb\tpeak_mb\tunits\tlongest_gap_ms\tcheckpoints\tgap_gc_ms\tlongest_net_ms");
            for (RegionWork.Kind k : RegionWork.Kind.values()) {
                head.append('\t').append(k.name().toLowerCase());
            }
            head.append("\tmain_bytes\terror\tlongest_between\tless_gc_between\tmain_sha\tlod_sha\tmags_sha");
            lines.add(head.toString());
            long total = 0;
            for (Job j : jobs) {
                if (memory) {
                    System.gc();
                    heap.forEach(MemoryPoolMXBean::resetPeakUsage);
                }
                Gaps gaps = new Gaps();
                RegionWork work = new RegionWork(gaps, Long.MAX_VALUE / 4);
                long a0 = THREADS.getCurrentThreadAllocatedBytes();
                long t0 = System.nanoTime();
                String error = "";
                int mainBytes = -1;
                String hashes = "\t\t";
                gaps.last = t0;
                gaps.gcLast = Gaps.gcMillis();
                try {
                    RegionGenerator.Bins bins = RegionGenerator.generate(j.in, j.spec, j.cover, j.release, work);
                    mainBytes = bins.main().length;
                    hashes = hashes(bins);
                } catch (RuntimeException e) {
                    error = (e.getClass().getSimpleName() + ": " + e.getMessage()).replace('\t', ' ').replace('\n', ' ');
                }
                gaps.end();
                long took = System.nanoTime() - t0;
                long alloc = THREADS.getCurrentThreadAllocatedBytes() - a0;
                long peak = 0;
                if (memory) {
                    for (MemoryPoolMXBean m : heap) {
                        peak += m.getPeakUsage().getUsed();
                    }
                }
                total += took;
                StringBuilder line = new StringBuilder(j.set).append('\t').append(j.name)
                        .append('\t').append(String.format("%.1f", took / 1e6))
                        .append('\t').append(alloc >> 20)
                        .append('\t').append(memory ? String.valueOf(peak >> 20) : "")
                        .append('\t').append(work.done())
                        .append('\t').append(String.format("%.2f", gaps.longest / 1e6))
                        .append('\t').append(gaps.calls)
                        .append('\t').append(gaps.longestGc)
                        .append('\t').append(String.format("%.2f", gaps.longestNet / 1e6));
                for (RegionWork.Kind k : RegionWork.Kind.values()) {
                    line.append('\t').append(work.count(k));
                }
                line.append('\t').append(mainBytes).append('\t').append(error).append('\t').append(gaps.longestBetween)
                        .append('\t').append(gaps.netBetween).append('\t').append(hashes);
                lines.add(line.toString());
                if (pass == 1 && error.isEmpty()) {
                    for (int c = 0; c < copies; c++) {
                        String wrong = copy(j, c, hashes, work);
                        if (wrong != null && wrong.startsWith(UNUSABLE)) {
                            unusable.add(j.name + " copy " + c + ": " + wrong);
                        } else if (wrong != null) {
                            mismatches.add(j.name + " copy " + c + ": " + wrong);
                        }
                    }
                }
            }
            Path file = out.resolve("pass" + pass + ".tsv");
            Files.write(file, lines, StandardCharsets.UTF_8);
            System.out.println("pass " + pass + ": " + total / 1_000_000 + " ms, " + file.toAbsolutePath());
        }
        if (copies > 0) {
            mismatches.forEach(m -> System.out.println("[census] COPY DIFFERS " + m));
            unusable.forEach(m -> System.out.println("[census] COPY NOT USABLE " + m));
            System.out.println("[census] " + copies + " copies of each region: " + mismatches.size() + " differ, "
                    + unusable.size() + " not usable");
            org.junit.jupiter.api.Assertions.assertTrue(mismatches.isEmpty(), mismatches.size() + " copies differ");
        }
    }

    /**
     * Generates the region again from a copy of its gun whose texture has the colour of one opaque pixel changed (the
     * {@code c}-th opaque pixel, its lowest blue bit): null when it makes the same files with the same work counted
     * but for the file's bytes, else what differs.
     */
    /** How a copy that cannot test the generator is reported: counted apart, not failing the run. */
    private static final String UNUSABLE = "copy not usable";

    private static String copy(Job j, int c, String hashes, RegionWork original) {
        GunInputs in = j.in;
        byte[] texture = recoloured(in.texture(), c);
        if (texture == null) {
            return "no opaque pixel " + c;
        }
        // the copy is only a test of the generator when the mask it reads is the same (a 16-bit or grey PNG written
        // again as 8-bit colour could change it)
        if (!java.util.Arrays.equals(TextureAlpha.read(in.texture()).opaque(), TextureAlpha.read(texture).opaque())) {
            return UNUSABLE + ": its opacity differs from the gun's";
        }
        GunInputs changed = new GunInputs(in.gun(), in.display(), in.model(), texture, in.farModel(), in.farTexture(),
                in.animations());
        RegionWork work = new RegionWork(RegionCheckpoint.NONE, Long.MAX_VALUE / 4);
        String got;
        try {
            got = hashes(RegionGenerator.generate(changed, j.spec, j.cover, j.release, work));
        } catch (RuntimeException e) {
            return "thrown " + e;
        }
        if (!got.equals(hashes)) {
            return "files " + got + " against " + hashes;
        }
        for (RegionWork.Kind k : RegionWork.Kind.values()) {
            if (k != RegionWork.Kind.PNG && work.count(k) != original.count(k)) {
                return k + " " + work.count(k) + " against " + original.count(k);
            }
        }
        return null;
    }

    /** The PNG with the lowest blue bit of its {@code c}-th fully opaque pixel flipped, written again; null if none. */
    private static byte[] recoloured(byte[] png, int c) {
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
            java.awt.image.BufferedImage argb = new java.awt.image.BufferedImage(image.getWidth(), image.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            // pixel by pixel, not drawImage: drawing blends over the empty image and clears the colour of clear pixels
            argb.setRGB(0, 0, image.getWidth(), image.getHeight(),
                    image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()), 0,
                    image.getWidth());
            int seen = 0;
            for (int y = 0; y < argb.getHeight(); y++) {
                for (int x = 0; x < argb.getWidth(); x++) {
                    int p = argb.getRGB(x, y);
                    if ((p >>> 24) == 0xFF && seen++ == c) {
                        argb.setRGB(x, y, p ^ 1);
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        javax.imageio.ImageIO.write(argb, "png", out);
                        return out.toByteArray();
                    }
                }
            }
            return null;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The first 16 hex digits of the SHA-256 of each file made, tab between; empty for one not made. */
    private static String hashes(RegionGenerator.Bins bins) {
        return sha(bins.main()) + "\t" + sha(bins.lod()) + "\t" + sha(bins.mags());
    }

    private static String sha(byte[] b) {
        if (b == null) {
            return "";
        }
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(b))
                    .substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject json(String resource) throws IOException {
        try (InputStream in = RegionCensusTest.class.getResourceAsStream(resource)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
