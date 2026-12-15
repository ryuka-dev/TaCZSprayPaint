package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Draws take their numbers from {@link DrawRandom} only: an entity's or a level's random numbers, which vanilla shows
 * its clients, must not decide what a player gets. The shared code and both loaders' server-side code are searched (the
 * client's and the development kit's numbers decide nothing a player keeps); the few lines where a level's numbers
 * only pick a sound's pitch, a particle's place or a mist's colour, or time something, are listed one by one.
 */
class DrawSourcesTest {
    private static final Pattern GAME_RANDOM = Pattern.compile("getRandom\\b|\\.random\\b|\\bnew\\s+(?:[\\w.]+\\.)?Random\\(|RandomSource|"
            + "ThreadLocalRandom|Math\\.random|SplittableRandom\\(|SecureRandom\\(|nanoTime");
    /** File and line text where a level's numbers only dress what is shown. */
    private static final List<String> SHOWN_ONLY = List.of(
            "item/PaintingItem.java|0.35f, 1.4f + level.random.nextFloat() * 0.3f, false);",
            "item/PaintingItem.java|level.addParticle(dust, at.x + (level.random.nextDouble() - 0.5) * 0.25,",
            "item/PaintingItem.java|at.y + (level.random.nextDouble() - 0.5) * 0.15, at.z + (level.random.nextDouble() - 0.5) * 0.25,",
            "item/SprayCanItem.java|return MIST[level.random.nextInt(MIST.length)];",
            // the draw log's clock: how long it reads, and how often it retries a file; never a draw's number
            "drawlog/LogClock.java|return System.nanoTime();");

    @Test
    void serverCodeDrawsOnlyFromDrawRandom() throws IOException {
        List<String> found = new ArrayList<>();
        int files = 0;
        for (String loader : List.of("common", "forge-1.20.1", "neoforge-1.21.1")) {
            Path root = Path.of("..", loader, "src", "main", "java");
            assertTrue(Files.isDirectory(root), root.toAbsolutePath().toString());
            try (Stream<Path> all = Files.walk(root)) {
                for (Path p : all.filter(f -> f.toString().endsWith(".java")).toList()) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    if (rel.contains("/client/") || rel.contains("/dev/") || rel.endsWith("/DrawRandom.java")) {
                        continue;
                    }
                    String file = rel.substring(rel.indexOf("taczspray/") + "taczspray/".length());
                    files++;
                    List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        if (GAME_RANDOM.matcher(lines.get(i)).find()
                                && !SHOWN_ONLY.contains(file + "|" + lines.get(i).strip())) {
                            found.add(loader + "/" + rel + ":" + (i + 1) + ": " + lines.get(i).strip());
                        }
                    }
                }
            }
        }
        assertTrue(files > 20, "searched " + files + " files");
        assertEquals(List.of(), found);
    }

    /** The draw log's clock (let through above) is used by the draw log alone, never to reach a clock elsewhere. */
    @Test
    void theLogsClockStaysInTheLog() throws IOException {
        Pattern clock = Pattern.compile("LogClock|\\.nanos\\(\\)");
        List<String> found = new ArrayList<>();
        for (String loader : List.of("common", "forge-1.20.1", "neoforge-1.21.1")) {
            Path root = Path.of("..", loader, "src", "main", "java");
            try (Stream<Path> all = Files.walk(root)) {
                for (Path p : all.filter(f -> f.toString().endsWith(".java")).toList()) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    if (rel.contains("/taczspray/drawlog/") || rel.endsWith("/taczspray/DrawLog.java")) {
                        continue;
                    }
                    List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        if (clock.matcher(lines.get(i)).find()) {
                            found.add(loader + "/" + rel + ":" + (i + 1) + ": " + lines.get(i).strip());
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void fixedSeedsRepeatAndSecureOnesDoNot() {
        try {
            DrawRandom.use(DrawRandom.fixed(7));
            double a = DrawRandom.next().nextDouble();
            double b = DrawRandom.next().nextDouble();
            DrawRandom.use(DrawRandom.fixed(7));
            assertEquals(a, DrawRandom.next().nextDouble());
            assertEquals(b, DrawRandom.next().nextDouble());
        } finally {
            DrawRandom.use(DrawRandom.secure());
        }
        assertTrue(DrawRandom.next().nextLong() != DrawRandom.next().nextLong());
    }
}
