package io.github.ryukadev.taczspray;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The finishes {@link FinishCorpus} makes, read back as the mod reads a server owner's folder: each of them reads,
 * nothing in them goes unread, and between them they give every field {@link FinishReport} knows a
 * {@code finish.json} by, every file a finish's folder may hold, every channel and ease of a time line, every
 * {@link Moment} and every type of effect. A field added to a parser and to {@link FinishReport}'s tables, and not to
 * the corpus, fails here; one added to a parser and not to {@link FinishReport} does not, which is why a parser's new
 * field is registered there first.
 */
class FinishCorpusCoverageTest {
    private static final String TACZ = "1.2.0";
    private static final long SEED = 1;

    @TempDir
    static Path dir;
    private static List<FinishCorpus.Made> made;
    /** What reading the corpus back found in it. */
    private static Found found;

    /** What the finishes read back have between them. */
    private record Found(Set<String> fields, Set<String> files, Set<Timeline.Channel> channels,
                         Set<Timeline.Ease> eases, Set<Moment> moments, Set<String> effects, int read) {
    }

    @BeforeAll
    static void makeAndReadBack() throws IOException {
        made = FinishCorpus.write(dir.resolve("corpus"), SEED, TACZ);
        found = readBack(dir.resolve("corpus"), Layouts.load(TACZ));
    }

    private static Found readBack(Path corpus, Layouts layouts) throws IOException {
        Set<String> fields = new TreeSet<>();
        Set<String> files = new TreeSet<>();
        Set<Timeline.Channel> channels = EnumSet.noneOf(Timeline.Channel.class);
        Set<Timeline.Ease> eases = EnumSet.noneOf(Timeline.Ease.class);
        Set<Moment> moments = EnumSet.noneOf(Moment.class);
        Set<String> effects = new TreeSet<>();
        int read = 0;
        for (Path batch : list(corpus).stream().filter(Files::isDirectory).toList()) {
            List<Path> folders = list(batch);
            assertTrue(folders.size() <= CustomFinish.MAX, batch.toString());
            List<CustomFinish> finishes = CustomFinish.readAll(batch, layouts, item -> true);
            assertEquals(folders.size(), finishes.size(), batch + ": every finish reads (the log says why not)");
            for (Path folder : folders) {
                JsonObject json = JsonParser.parseString(Files.readString(folder.resolve("finish.json"),
                        StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals(List.of(), FinishReport.unknownFields(json), folder.toString());
                fields.addAll(FinishReport.fieldsUsed(json));
                list(folder).forEach(f -> files.add(f.getFileName().toString()));
            }
            for (CustomFinish finish : finishes) {
                Reactions reactions = finish.look().reactions();
                for (Moment m : Moment.values()) {
                    Timeline t = reactions.on(m);
                    if (t.isEmpty()) {
                        continue;
                    }
                    moments.add(m);
                    for (Timeline.Channel c : Timeline.Channel.values()) {
                        if (t.moves(c)) {
                            channels.add(c);
                        }
                    }
                    // the first frame's ease is how nothing gets to it: only the later ones' are played
                    t.frames().stream().skip(1).forEach(f -> eases.add(f.ease()));
                }
                finish.look().anim().forEach(a -> effects.add(a.type()));
            }
            read += finishes.size();
        }
        return new Found(fields, files, channels, eases, moments, effects, read);
    }

    private static List<Path> list(Path folder) throws IOException {
        try (Stream<Path> in = Files.list(folder)) {
            return in.sorted().toList();
        }
    }

    /** What a table of fields has that the fields seen do not: what the corpus would have to be given. */
    static Set<String> missing(Set<String> schema, Set<String> seen) {
        Set<String> out = new TreeSet<>(schema);
        out.removeAll(seen);
        return out;
    }

    @Test
    void everyFinishMadeReads() {
        assertEquals(made.size(), found.read());
        // more than one server's folder: batches are cut by the mod's own limits
        assertTrue(made.stream().map(FinishCorpus.Made::batch).distinct().count() > 1);
    }

    @Test
    void everyFieldAFinishMayHaveIsGiven() {
        assertEquals(Set.of(), missing(FinishReport.allFields(), found.fields()),
                "give FinishCorpus a value of a feature with these fields");
    }

    @Test
    void aFieldNoFinishGivesIsMissed() {
        // as though a parser had come to read a field, registered it in FinishReport, and given the corpus nothing
        Set<String> schema = new TreeSet<>(FinishReport.allFields());
        schema.add("finish:sparkle");
        schema.add("keyframe:shake");
        assertEquals(Set.of("finish:sparkle", "keyframe:shake"), missing(schema, found.fields()));
        // and the table the check goes by is FinishReport's own: a field it does not know is not counted as seen
        assertEquals(Set.of(), FinishReport.fieldsUsed(JsonParser.parseString("{\"sparkle\": 1}").getAsJsonObject()));
    }

    @Test
    void everyFileAFinishsFolderMayHoldIsThere() {
        Set<String> wanted = new TreeSet<>(CustomFinish.RESERVED);
        wanted.add(Icon.GIF);
        wanted.add(ShapeModel.FILE);
        wanted.add("finish.json");
        assertEquals(Set.of(), missing(wanted, found.files()));
    }

    /** Each way a second layer may be there is, once read: what a check of how it is drawn goes by. */
    @Test
    void theLayeredFinishesHaveTheirSecondLayer() throws IOException {
        Layouts layouts = Layouts.load(TACZ);
        Map<String, FinishCorpus.Case> layered = new TreeMap<>();
        FinishCorpus.plan(SEED, layouts).layered().forEach(c -> layered.put(CustomLook.PREFIX + c.folder(), c));
        Set<String> batches = new TreeSet<>();
        made.stream().filter(m -> layered.containsKey(CustomLook.PREFIX + m.made().folder()))
                .forEach(m -> batches.add(m.batch()));
        assertEquals(1, batches.size(), "in a batch of their own");
        Path batch = dir.resolve("corpus").resolve(batches.iterator().next());
        assertEquals(layered.size(), list(batch).size());
        for (CustomFinish finish : CustomFinish.readAll(batch, layouts, item -> true)) {
            FinishCorpus.Case c = layered.remove(finish.look().look());
            String under = c.get("under");
            assertEquals(!under.equals("far"), finish.look().picture().pixels().under() != null, c.toString());
            Picture far = finish.look().far();
            assertEquals(!c.is("far", "none"), far != null, c.toString());
            if (far != null) {
                assertEquals(under.equals("far") || under.equals("both"), far.pixels().under() != null, c.toString());
            }
        }
        assertEquals(Map.of(), layered);
    }

    @Test
    void everyChannelEaseMomentAndEffectIsPlayed() {
        assertEquals(EnumSet.allOf(Timeline.Channel.class), found.channels());
        assertEquals(EnumSet.allOf(Timeline.Ease.class), found.eases());
        assertEquals(EnumSet.allOf(Moment.class), found.moments());
        Set<String> types = new TreeSet<>();
        for (String field : FinishReport.allFields()) {
            if (field.startsWith("anim.")) {
                types.add(field.substring("anim.".length(), field.indexOf(':')));
            }
        }
        assertEquals(4, types.size(), types.toString());
        assertEquals(types, found.effects());
    }

    @Test
    void everyPairOfValuesIsInSomeFinish() throws IOException {
        for (long seed : new long[]{SEED, 2, 3}) {
            FinishCorpus.Plan plan = FinishCorpus.plan(seed, Layouts.load(TACZ));
            for (boolean painted : new boolean[]{false, true}) {
                FinishCorpus.Pairwise table = painted ? plan.paintings() : plan.patterns();
                List<Map<String, String>> rows = new ArrayList<>();
                for (FinishCorpus.Case c : plan.cases()) {
                    if (c.painted() == painted) {
                        assertTrue(table.whole(c.axes()), c.toString());
                        rows.add(c.axes());
                    }
                }
                Set<String> left = new TreeSet<>(table.pairs());
                left.removeAll(table.had(rows));
                assertEquals(Set.of(), left, "seed " + seed);
                // every value of every feature is in some finish: none of them is ruled out altogether
                for (String axis : table.names()) {
                    for (String value : table.values(axis)) {
                        assertTrue(rows.stream().anyMatch(r -> value.equals(r.get(axis))), axis + "=" + value);
                    }
                }
            }
            assertEquals(6, plan.layouts().size(), plan.layouts().toString());
        }
    }

    @Test
    void theLayoutsAreTheLargestTheSmallestAndThreeBySeed() throws IOException {
        Layouts layouts = Layouts.load(TACZ);
        Map<String, Long> area = new TreeMap<>();
        for (String layout : layouts.guns().values()) {
            int[] size = layouts.size(layout);
            area.put(layout, (long) size[0] * size[1]);
        }
        List<String> chosen = new ArrayList<>(FinishCorpus.plan(SEED, layouts).layouts().keySet());
        long largest = area.values().stream().mapToLong(Long::longValue).max().orElseThrow();
        long smallest = area.values().stream().mapToLong(Long::longValue).min().orElseThrow();
        assertEquals(largest, area.get(chosen.get(0)));
        assertTrue(area.get(chosen.get(1)) >= area.values().stream().filter(a -> a < largest).mapToLong(a -> a)
                .max().orElse(largest), chosen.toString());
        assertEquals(smallest, area.get(chosen.get(2)));
        assertEquals(chosen.size(), Set.copyOf(chosen).size());
    }

    @Test
    void theSameSeedMakesTheSameFinishes() throws IOException {
        Path again = dir.resolve("again");
        List<FinishCorpus.Made> remade = FinishCorpus.write(again, SEED, TACZ);
        assertEquals(made, remade);
        Path first = dir.resolve("corpus");
        List<Path> files;
        try (Stream<Path> all = Files.walk(first)) {
            files = all.filter(Files::isRegularFile).sorted().toList();
        }
        List<Path> otherFiles;
        try (Stream<Path> all = Files.walk(again)) {
            otherFiles = all.filter(Files::isRegularFile).sorted().toList();
        }
        assertEquals(files.stream().map(f -> first.relativize(f).toString()).toList(),
                otherFiles.stream().map(f -> again.relativize(f).toString()).toList());
        for (Path file : files) {
            Path other = again.resolve(first.relativize(file).toString());
            String name = file.getFileName().toString();
            if (java.util.Arrays.equals(Files.readAllBytes(file), Files.readAllBytes(other))) {
                // the same bytes are the same text and decode to the same pixels; only files that differ are
                // decoded, as another JDK may write the same pixels otherwise
                continue;
            }
            if (name.endsWith(".png")) {
                assertArrayEquals(pixels(file), pixels(other), file.toString());
            } else if (name.equals(Icon.GIF)) {
                Icon a = Icon.read(file.getParent());
                Icon b = Icon.read(other.getParent());
                assertEquals(a.frames().size(), b.frames().size(), file.toString());
                for (int i = 0; i < a.frames().size(); i++) {
                    assertArrayEquals(a.frames().get(i), b.frames().get(i), file.toString());
                }
                assertArrayEquals(a.millis(), b.millis(), file.toString());
            } else {
                assertEquals(Files.readString(file, StandardCharsets.UTF_8),
                        Files.readString(other, StandardCharsets.UTF_8), file.toString());
            }
        }
    }

    @Test
    void anotherSeedMakesOtherFinishes() throws IOException {
        Layouts layouts = Layouts.load(TACZ);
        List<FinishCorpus.Case> one = FinishCorpus.plan(SEED, layouts).cases();
        List<FinishCorpus.Case> other = FinishCorpus.plan(SEED + new SplittableRandom(SEED).nextInt(1, 100), layouts)
                .cases();
        assertTrue(!one.equals(other), "the seed chooses something");
    }

    private static int[] pixels(Path png) throws IOException {
        BufferedImage image = ImageIO.read(png.toFile());
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }
}
