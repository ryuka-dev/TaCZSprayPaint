package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShippedPaintingsTest {
    private static final Path SHIPPED = Path.of("src/main/resources/assets/taczspray/painted");
    /** One TaCZ version of each release family a painting has to be there for. */
    private static final List<String> FROM_1_1_7 = List.of("1.1.7", "1.1.8", "1.2.0");
    private static final String TABLE = """
            {"v": 1, "grades": [79.92, 15.98, 3.20, 0.64, 0.26],
             "bands": [{"upper": 0.07, "weight": 3}, {"upper": 0.15, "weight": 24}, {"upper": 0.38, "weight": 33},
                       {"upper": 0.45, "weight": 24}, {"upper": 1.0, "weight": 16}],
             "finishes": [
               {"id": "ak47_rust", "gun": "tacz:ak47", "look": "rust", "grade": 1, "wear_min": 0, "wear_max": 1},
               {"id": "m4a1_rust", "gun": "tacz:m4a1", "look": "rust", "grade": 1, "wear_min": 0, "wear_max": 1}
             ]}
            """;

    private static FinishTable table() {
        return FinishTable.parse(JsonParser.parseString(TABLE).getAsJsonObject());
    }

    private static List<String> names(Path dir) throws IOException {
        try (Stream<Path> list = Files.list(dir)) {
            return list.filter(Files::isDirectory).map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void everyPaintingThatShipsReadsOnEveryTaczFrom117() throws Exception {
        List<String> looks = names(SHIPPED);
        assertFalse(looks.isEmpty(), "the mod ships painted finishes");
        for (String tacz : FROM_1_1_7) {
            Layouts layouts = Layouts.load(tacz);
            ShippedPaintings shipped = ShippedPaintings.read(SHIPPED, layouts);
            assertEquals(looks, shipped.entries().stream().map(ShippedPaintings.Entry::look).toList(),
                    "every one is painted for TaCZ " + tacz);
            for (ShippedPaintings.Entry entry : shipped.entries()) {
                CustomLook content = shipped.content(entry.look()).orElseThrow();
                assertNotNull(content.picture(), entry.look());
                assertEquals(layouts.of(entry.gun()), content.picture().layout(), entry.look() + " on " + tacz);
                assertNotNull(content.far(), entry.look() + " is painted for the low-detail model too");
                // listed by its icon, with no more of it read
                Icon icon = shipped.icon(entry.look()).orElseThrow(() -> new AssertionError(entry.look() + ": no icon"));
                assertEquals(content.icon().size(), icon.size());
                assertArrayEquals(content.icon().frames().get(0), icon.frames().get(0), entry.look());
                // what a roll is told and what the whole folder says are one thing
                CustomFinish whole = CustomFinish.readFolder(SHIPPED.resolve(entry.look())
                        .resolve(content.picture().layout()), layouts);
                assertEquals(Set.of(entry.gun()), whole.guns());
                assertEquals(entry.grade(), whole.grade());
                assertEquals(entry.wearMin(), whole.wearMin());
                assertEquals(entry.wearMax(), whole.wearMax());
            }
        }
    }

    @Test
    void whoReadsThemIsTold() throws Exception {
        ShippedPaintings shipped = ShippedPaintings.read(SHIPPED, Layouts.load("1.2.0"));
        String look = shipped.entries().iterator().next().look();
        shipped.icon(look);
        assertEquals(Set.of(), shipped.takeReaders(), "an icon is no more than itself");
        assertFalse(shipped.read(look));
        CustomLook first = shipped.content(look).orElseThrow();
        assertTrue(shipped.read(look));
        assertEquals(Set.of(Thread.currentThread().getName()), shipped.takeReaders());
        assertEquals(Set.of(), shipped.takeReaders());
        Thread other = new Thread(() -> shipped.content(look), "other");
        other.start();
        other.join();
        assertEquals(Set.of("other"), shipped.takeReaders(), "asked for counts, read before or not");
        shipped.forget(look);
        assertFalse(shipped.read(look));
        assertNotSame(first, shipped.content(look).orElseThrow());
    }

    @Test
    void thereAreNoneBeforeTheTaczTheyAreFor() throws Exception {
        // some are painted on a layout 1.1.6 has as well: they are for 1.1.7 and later all the same
        assertTrue(ShippedPaintings.read(SHIPPED, Layouts.load("1.1.6")).entries().isEmpty());
        assertFalse(ShippedPaintings.read(SHIPPED, Layouts.load(ShippedPaintings.SINCE)).entries().isEmpty());
    }

    @Test
    void everyFolderIsNamedForItsLayoutAndOneLookIsOneGun() throws Exception {
        for (String look : names(SHIPPED)) {
            Set<String> guns = new TreeSet<>();
            for (String layout : names(SHIPPED.resolve(look))) {
                var json = JsonParser.parseString(Files.readString(SHIPPED.resolve(look).resolve(layout)
                        .resolve("finish.json"), StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals(layout, json.get("layout").getAsString(), look);
                guns.add(json.get("gun").getAsString());
            }
            assertEquals(1, guns.size(), look + " is for one gun: " + guns);
        }
    }

    @Test
    void theyHaveANameInEveryLanguage() throws Exception {
        try (Stream<Path> files = Files.list(Path.of("src/main/resources/assets/taczspray/lang"))) {
            for (Path file : files.toList()) {
                var json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                for (String look : names(SHIPPED)) {
                    assertTrue(json.has("taczspray.pattern." + look), look + " has no name in " + file.getFileName());
                }
            }
        }
    }

    @Test
    void aPaintingForAnotherLayoutIsNotHere(@TempDir Path dir) throws Exception {
        String look = names(SHIPPED).get(0);
        // only the folder TaCZ 1.2.0 does not use
        String here = ShippedPaintings.read(SHIPPED, Layouts.load("1.2.0")).content(look).orElseThrow().picture()
                .layout();
        for (String layout : names(SHIPPED.resolve(look))) {
            if (!layout.equals(here)) {
                copy(SHIPPED.resolve(look).resolve(layout), dir.resolve(look).resolve(layout));
            }
        }
        ShippedPaintings shipped = ShippedPaintings.read(dir, Layouts.load("1.2.0"));
        assertTrue(shipped.entries().isEmpty());
        assertFalse(shipped.has(look));
        assertTrue(shipped.content(look).isEmpty());
        assertTrue(ShippedPaintings.read(dir.resolve("nowhere"), Layouts.load("1.2.0")).entries().isEmpty());
        assertTrue(ShippedPaintings.read(null, null).entries().isEmpty());
    }

    @Test
    void theyReadOutOfAJar(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("mod.jar");
        try (FileSystem zip = FileSystems.newFileSystem(URI.create("jar:" + jar.toUri()), Map.of("create", "true"))) {
            copy(SHIPPED, zip.getPath("assets", "taczspray", "painted"));
        }
        try (FileSystem zip = FileSystems.newFileSystem(jar)) {
            Layouts layouts = Layouts.load("1.2.0");
            ShippedPaintings shipped = ShippedPaintings.read(zip.getPath("assets", "taczspray", "painted"), layouts);
            assertEquals(names(SHIPPED), shipped.entries().stream().map(ShippedPaintings.Entry::look).toList());
            for (ShippedPaintings.Entry entry : shipped.entries()) {
                assertEquals(layouts.of(entry.gun()), shipped.content(entry.look()).orElseThrow().picture().layout());
            }
        }
    }

    @Test
    void aTilesPicturesReadOutOfAJarToo(@TempDir Path dir) throws Exception {
        Layouts layouts = Layouts.load("1.2.0");
        int[] size = layouts.size("ak47_full_12");
        Path folder = dir.resolve("xp");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("finish.json"), "{\"v\": 1, \"grade\": 5, \"gun\": \"tacz:ak47\", "
                + "\"layout\": \"ak47_full_12\", \"tiles\": [{\"marks\": \"xp.png\", \"texture\": \"flow.png\", "
                + "\"animation\": {\"frametime\": 2}}]}");
        java.awt.image.BufferedImage paint = new java.awt.image.BufferedImage(size[0], size[1],
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.image.BufferedImage marks = new java.awt.image.BufferedImage(size[0], size[1],
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int x = 10; x < 20; x++) {
            paint.setRGB(x, 10, 0xFF2060C0);
            marks.setRGB(x, 10, 0xFFFFFFFF);
        }
        javax.imageio.ImageIO.write(paint, "png", folder.resolve("paint.png").toFile());
        javax.imageio.ImageIO.write(marks, "png", folder.resolve("xp.png").toFile());
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 24, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                "png", folder.resolve("flow.png").toFile());
        Path jar = dir.resolve("mod.jar");
        try (FileSystem zip = FileSystems.newFileSystem(URI.create("jar:" + jar.toUri()), Map.of("create", "true"))) {
            copy(folder, zip.getPath("xp"));
        }
        try (FileSystem zip = FileSystems.newFileSystem(jar)) {
            CustomLook look = CustomFinish.readFolder(zip.getPath("xp"), layouts).look();
            Tiling.Strip strip = look.tilings().get(0).strip();
            assertNotNull(strip);
            assertEquals(3, strip.count());
            assertEquals(2, strip.frameTime());
            byte[] tiling = look.picture().pixels().tiling();
            assertEquals(10, java.util.stream.IntStream.range(0, tiling.length).filter(i -> tiling[i] == 1).count());
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path p : walk.toList()) {
                Path out = to.resolve(from.relativize(p).toString().replace('\\', '/'));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(p, out);
                }
            }
        }
    }

    @Test
    void theyJoinTheTableOnTheirOneGun() {
        ShippedPaintings.Entry amethyst = new ShippedPaintings.Entry("amethyst", "tacz:ak47", 5, 0, 0.6);
        Set<String> skipped = new TreeSet<>();
        FinishTable t = table().withShipped(List.of(amethyst), skipped);
        assertTrue(skipped.isEmpty());
        assertEquals(Set.of("ak47_rust", "m4a1_rust", "ak47_amethyst"),
                Set.copyOf(t.entries().stream().map(FinishTable.Entry::id).toList()));
        Random random = new Random(11);
        for (int i = 0; i < 200; i++) {
            Finish f = t.roll("tacz:ak47", FinishTable.Pool.of("amethyst"), random::nextDouble).orElseThrow();
            assertEquals("ak47_amethyst", f.id());
            assertEquals(5, f.grade());
            assertTrue(f.wear() <= 0.6);
        }
        assertTrue(t.roll("tacz:m4a1", FinishTable.Pool.of("amethyst"), random::nextDouble).isEmpty(),
                "another gun has no such finish");
        // a plain can gives it at its grade's odds: about 0.26% of the rolls on its gun
        int got = 0;
        for (int i = 0; i < 100_000; i++) {
            if (t.roll("tacz:ak47", random::nextDouble).orElseThrow().id().equals("ak47_amethyst")) {
                got++;
            }
        }
        assertTrue(got > 150 && got < 700, "rolled " + got + " times in 100000");
    }

    @Test
    void oneThatDoesNotFitTheTableIsLeftOut() {
        Set<String> skipped = new TreeSet<>();
        FinishTable t = table().withShipped(List.of(
                new ShippedPaintings.Entry("ruby", "tacz:glock_17", 5, 0, 1),
                new ShippedPaintings.Entry("rust", "tacz:ak47", 5, 0, 1),
                new ShippedPaintings.Entry("custom_mine", "tacz:ak47", 5, 0, 1)), skipped);
        assertEquals(Set.of("ruby", "rust", "custom_mine"), skipped,
                "a gun without finishes of ours, a pattern's name, a server owner's name");
        assertEquals(2, t.size());
    }

    @Test
    void theOfferHasThemForPlainCansAndSeries() {
        ShippedPaintings shipped = ShippedPaintings.read(SHIPPED, layouts("1.2.0"));
        ShippedPaintings.Entry first = shipped.entries().iterator().next();
        String gun = first.gun();
        String table = TABLE.replace("tacz:m4a1", gun).replace("m4a1_rust", "other_rust");
        Series series = new Series("gems", Map.of(), Set.of(first.look()), null);
        FinishOffer offer = FinishOffer.build(FinishTable.parse(JsonParser.parseString(table).getAsJsonObject()),
                () -> null, () -> null, null, List.of(), List.of(series), shipped);
        assertTrue(offer.table().looks().contains(first.look()));
        assertEquals(FinishTable.Pool.ALL, offer.plain().pool(), "plain cans draw from everything, these too");
        assertTrue(offer.series().containsKey("gems"), "a series may name one");
        assertTrue(offer.custom().isEmpty(), "they are not the owner's and are not sent");
    }

    private static Layouts layouts(String tacz) {
        try {
            return Layouts.load(tacz);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void anOwnersFinishOfTheSameFolderNameIsAnotherFinish(@TempDir Path dir) throws Exception {
        // config/taczspray/finishes/amethyst is custom_amethyst; ours is amethyst
        Layouts layouts = Layouts.load("1.2.0");
        ShippedPaintings shipped = ShippedPaintings.read(SHIPPED, layouts);
        ShippedPaintings.Entry ours = shipped.entries().iterator().next();
        String here = shipped.content(ours.look()).orElseThrow().picture().layout();
        copy(SHIPPED.resolve(ours.look()).resolve(here), dir.resolve(ours.look()));
        List<CustomFinish> own = CustomFinish.readAll(dir, layouts);
        assertEquals(List.of("custom_" + ours.look()), own.stream().map(c -> c.look().look()).toList());
        FinishTable t = FinishTable.parse(JsonParser.parseString(TABLE.replace("tacz:m4a1", ours.gun())
                        .replace("m4a1_rust", "other_rust")).getAsJsonObject())
                .withShipped(shipped.entries().stream().filter(e -> e.gun().equals(ours.gun())).toList(),
                        new TreeSet<>())
                .withCustom(own, new HashMap<>());
        assertTrue(t.looks().containsAll(Set.of(ours.look(), "custom_" + ours.look())));
    }
}
