package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * <p>{@code ./gradlew :common:regionCensus [-PcensusCorpus=dir] [-PcensusPasses=2] [-PcensusMemory=true]}. With memory,
 * each region is generated after a full collection and the heap's peak is read after it (slower).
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
                GunInputs in = bundle(p);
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
            head.append("\tmain_bytes\terror\tlongest_between\tless_gc_between");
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
                gaps.last = t0;
                gaps.gcLast = Gaps.gcMillis();
                try {
                    RegionGenerator.Bins bins = RegionGenerator.generate(j.in, j.spec, j.cover, j.release, work);
                    mainBytes = bins.main().length;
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
                        .append('\t').append(gaps.netBetween);
                lines.add(line.toString());
            }
            Path file = out.resolve("pass" + pass + ".tsv");
            Files.write(file, lines, StandardCharsets.UTF_8);
            System.out.println("pass " + pass + ": " + total / 1_000_000 + " ms, " + file.toAbsolutePath());
        }
    }

    /** A gun read ahead of time: its name and the bytes of each file, as {@link GunInputs} holds them. */
    static GunInputs bundle(Path p) throws IOException {
        try (DataInputStream i = new DataInputStream(new BufferedInputStream(Files.newInputStream(p)))) {
            String gun = i.readUTF();
            byte[] display = bytes(i);
            byte[] model = bytes(i);
            byte[] texture = bytes(i);
            byte[] farModel = bytes(i);
            byte[] farTexture = bytes(i);
            int n = i.readInt();
            Map<String, byte[]> animations = new LinkedHashMap<>();
            for (int k = 0; k < n; k++) {
                String key = i.readUTF();
                animations.put(key, bytes(i));
            }
            return new GunInputs(gun, display, model, texture, farModel, farTexture, animations);
        }
    }

    private static byte[] bytes(DataInputStream i) throws IOException {
        int n = i.readInt();
        if (n < 0) {
            return null;
        }
        byte[] b = new byte[n];
        i.readFully(b);
        return b;
    }

    private static JsonObject json(String resource) throws IOException {
        try (InputStream in = RegionCensusTest.class.getResourceAsStream(resource)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
