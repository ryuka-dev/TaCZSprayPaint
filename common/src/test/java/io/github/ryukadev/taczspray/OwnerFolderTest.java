package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerFolderTest {
    /** The examples as the jar has them, for a test: every file holds its own path. */
    private static final Function<String, InputStream> NEW =
            file -> new ByteArrayInputStream(("new " + file).getBytes(StandardCharsets.UTF_8));

    private static String text(Path file) throws Exception {
        return Files.readString(file);
    }

    private static long files(Path dir) throws Exception {
        try (Stream<Path> all = Files.walk(dir)) {
            return all.filter(Files::isRegularFile).count();
        }
    }

    @Test
    void theFirstStartWritesTheGuidesTheirPicturesAndTheExamples(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        OwnerFolder.writeExamples(folder, NEW);
        Path examples = folder.resolve("examples");
        assertEquals("new making-finishes.md", text(examples.resolve("making-finishes.md")));
        assertEquals("new server-owners.zh_cn.md", text(examples.resolve("server-owners.zh_cn.md")));
        assertTrue(Files.isRegularFile(examples.resolve("finishes/example_copper/pattern.png")));
        for (String picture : OwnerFolder.PICTURE_FILES) {
            assertTrue(Files.isRegularFile(examples.resolve("media/guide").resolve(picture)), picture);
        }
        for (String picture : OwnerFolder.FIGURES.values()) {
            assertTrue(Files.isRegularFile(examples.resolve("media/guide").resolve(picture)), picture);
        }
        assertEquals(9 + OwnerFolder.PICTURE_FILES.size() + 2, files(folder));
    }

    @Test
    void theGuidesShowTheirPicturesFromWhereTheyAreWritten() throws Exception {
        // the guide names its pictures by where they are beside it; those are the ones written beside its copy
        for (String guide : new String[]{"making-finishes.md", "making-finishes.zh_cn.md", "server-owners.md",
                "server-owners.zh_cn.md"}) {
            String text = Files.readString(Path.of("../docs").resolve(guide));
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\]\\((media/[^)]+)\\)").matcher(text);
            Set<String> shown = new java.util.TreeSet<>();
            while (m.find()) {
                shown.add(m.group(1));
            }
            Set<String> written = new java.util.TreeSet<>();
            String figures = OwnerFolder.FIGURES.get(guide);
            (figures == null ? OwnerFolder.PICTURE_FILES : java.util.List.of(figures))
                    .forEach(p -> written.add(OwnerFolder.PICTURES + p));
            assertEquals(written, shown, guide);
        }
        for (String picture : java.util.stream.Stream.concat(OwnerFolder.PICTURE_FILES.stream(),
                OwnerFolder.FIGURES.values().stream()).toList()) {
            assertTrue(Files.isRegularFile(Path.of("../docs").resolve(OwnerFolder.PICTURES + picture)), picture);
        }
    }

    @Test
    void aFolderThatIsThereIsLeftAlone(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        Files.createDirectories(folder);
        OwnerFolder.writeExamples(folder, NEW);
        assertEquals(0, files(folder), "no examples folder: an owner deleted it, or never had it");

        Files.createDirectories(folder.resolve("examples"));
        Files.writeString(folder.resolve("examples/server-owners.md"), "my notes");
        OwnerFolder.writeExamples(folder, NEW);
        assertEquals("my notes", text(folder.resolve("examples/server-owners.md")));
        assertEquals(1, files(folder), "a guide that is not ours brings nothing with it");
    }

    @Test
    void theHashesAreThoseOfTheGuidesThatWereReleased() {
        // what every release until now wrote, by `git show v1.x.x:docs/server-owners*.md` with line feeds
        assertEquals(Set.of("0c253744656c65345336cf21300618726068a2a6c1cefc64c440ddfcece36abc",
                        "305f220daf948d16efc8876ea3c8fbdcb82696874e4bec22f9e7019e51e3d091",
                        "37f1aeb828886fc241e579228e1596876ec446a6e908fc57dfab641825a8c409",
                        "fa00f05d3e6f6f4d90149e6f930990f83037d54999275ba75c72dd9550d3a3ec",
                        "70c0051a3179d04fcd90f7b3b75e75fec8089f7d4fae115ac668c068b401d0e4"),
                OwnerFolder.EARLIER.get("server-owners.md"));
        assertEquals(Set.of("2cb82087eb344c509c1d71d051b14ea05290f57c946b7eb55b95b04dcecb6dc4",
                        "19dbe0ddfa6eda26f96ccde48f2956a54497634909461bdcfc97556c77ce438e",
                        "9c26fcab76f730198fe475a02c001f88bd62e71cdbcda996c81358b3331b4a13",
                        "a331879c1cee89893bc4d0bcc81a80995b491e5f6914986b6e67f944fa7643bc",
                        "1ba84544fd3e9f15fe32a922ab2ba2616c8d802914cbf9515cf073cfe6c01414"),
                OwnerFolder.EARLIER.get("server-owners.zh_cn.md"));
        // and of the guide to making finishes, from 1.2.0 on, by `git show v1.x.x:docs/making-finishes*.md`
        assertEquals(Set.of("e10248973294589cac9425ad3d334e2f01c5189a8df8f811459c1de128508c5d",
                        "f724a4efda536f555edbdd93c05b1ff99ece33e111c2ddf23ae4ccc94c55b1d8",
                        "65b12f3e4e129d7aa7338669170256ddcc29dfe0525ec907ba8c99aac4953591"),
                OwnerFolder.EARLIER.get("making-finishes.md"));
        assertEquals(Set.of("e639c17e808b6cc9365e9ce60b5e95e9f792b47c5ae846710c5d1ecc325f0e32",
                        "7d34ed6c81e4a19f6a3c0a3450b4ce67cfb497591a28c4635e2b8e054cc7bcb3",
                        "0246f1e51066b43cd6d094004b5aa35ecab59c0858657314f87092a83d932982"),
                OwnerFolder.EARLIER.get("making-finishes.zh_cn.md"));
        // the hash is the plain SHA-256 of the text, which is how the ones above were taken
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                OwnerFolder.textHash("abc".getBytes(StandardCharsets.UTF_8)));
        assertEquals(OwnerFolder.textHash("a\nb\n".getBytes(StandardCharsets.UTF_8)),
                OwnerFolder.textHash("a\r\nb\r\n".getBytes(StandardCharsets.UTF_8)), "whatever wrote the line ends");
        assertFalse(OwnerFolder.textHash("a\nb\n".getBytes(StandardCharsets.UTF_8))
                .equals(OwnerFolder.textHash("a\nb".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void noGuideThisReleaseWritesIsTakenForAnEarlierOne() throws Exception {
        // were this release's own guide one of the earlier ones, every start would write it again
        for (Map.Entry<String, Set<String>> known : OwnerFolder.EARLIER.entrySet()) {
            Path guide = Path.of("..", "docs", known.getKey());
            assertTrue(Files.isRegularFile(guide), guide.toString());
            assertFalse(known.getValue().contains(OwnerFolder.textHash(Files.readAllBytes(guide))), guide.toString());
        }
    }

    @Test
    void aGuideToMakingFinishesNobodyChangedIsBroughtUpToDate(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        Path examples = folder.resolve("examples");
        Files.createDirectories(examples);
        // it shows two pictures, and the owner deleted one of them
        byte[] earlier = "1.2.0's guide\n![](media/guide/tilt.png)\n![](media/guide/first-paint.png)\n"
                .getBytes(StandardCharsets.UTF_8);
        Files.write(examples.resolve("making-finishes.md"), earlier);
        Files.createDirectories(examples.resolve("media/guide"));
        Files.writeString(examples.resolve("media/guide/tilt.png"), "1.2.0's");
        Files.writeString(examples.resolve("making-finishes.zh_cn.md"), "my own notes");
        Files.writeString(examples.resolve("server-owners.md"), "kept as it is");

        OwnerFolder.writeExamples(folder, NEW, Map.of(
                "making-finishes.md", Set.of(OwnerFolder.textHash(earlier)),
                "making-finishes.zh_cn.md", Set.of("0000")));
        assertEquals("new making-finishes.md", text(examples.resolve("making-finishes.md")));
        assertEquals("my own notes", text(examples.resolve("making-finishes.zh_cn.md")));
        assertEquals("kept as it is", text(examples.resolve("server-owners.md")));
        assertFalse(Files.exists(examples.resolve("server-owners.zh_cn.md")), "nothing is put beside it");
        assertFalse(Files.exists(examples.resolve("media/guide/first-paint.png")), "a picture deleted stays so");
        assertEquals("1.2.0's", text(examples.resolve("media/guide/tilt.png")));
        assertEquals("new media/guide/second-layer.png", text(examples.resolve("media/guide/second-layer.png")),
                "one the guide did not show yet comes with the guide that does");
    }

    @Test
    void anEarlierGuideNobodyChangedIsBroughtUpToDate(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        Path examples = folder.resolve("examples");
        Files.createDirectories(examples.resolve("finishes/example_copper"));
        // stand-ins for what an earlier release wrote: known by their hashes, as the real ones are
        byte[] earlier = "the guide as it was\n".getBytes(StandardCharsets.UTF_8);
        Files.write(examples.resolve("server-owners.md"), earlier);
        Files.writeString(examples.resolve("server-owners.zh_cn.md"), "an owner's own translation");
        Files.writeString(examples.resolve("finishes/example_copper/finish.json"), "{\"mine\": true}");
        Files.writeString(folder.resolve("settings.toml"), "kept");

        OwnerFolder.writeExamples(folder, NEW, java.util.Map.of(
                "server-owners.md", Set.of(OwnerFolder.textHash(earlier)),
                "server-owners.zh_cn.md", Set.of("0000")));
        assertEquals("new server-owners.md", text(examples.resolve("server-owners.md")));
        assertEquals("new making-finishes.md", text(examples.resolve("making-finishes.md")));
        assertEquals("an owner's own translation", text(examples.resolve("server-owners.zh_cn.md")));
        assertFalse(Files.exists(examples.resolve("making-finishes.zh_cn.md")), "only beside the guide replaced");
        assertEquals("{\"mine\": true}", text(examples.resolve("finishes/example_copper/finish.json")));
        assertEquals("kept", text(folder.resolve("settings.toml")));
        assertFalse(Files.exists(examples.resolve("series")), "nothing else is written again");
        assertTrue(Files.isRegularFile(examples.resolve("media/guide/first-paint.png")));
        try (Stream<Path> left = Files.list(examples)) {
            assertTrue(left.noneMatch(p -> p.getFileName().toString().endsWith(".part")));
        }

        // a second start finds nothing of an earlier release, and a picture taken away is not written again
        Files.delete(examples.resolve("media/guide/first-paint.png"));
        Files.writeString(examples.resolve("making-finishes.md"), "my notes on it");
        OwnerFolder.writeExamples(folder, NEW, java.util.Map.of(
                "server-owners.md", Set.of(OwnerFolder.textHash(earlier))));
        assertFalse(Files.exists(examples.resolve("media/guide/first-paint.png")));
        assertEquals("my notes on it", text(examples.resolve("making-finishes.md")));
    }

    @Test
    void aGuideToConfigurationFromAReleaseThatWroteBothIsBroughtUpToDateWithoutTheOther(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        Path examples = folder.resolve("examples");
        Files.createDirectories(examples);
        // 1.2.0 wrote both guides; the owner deleted the one to making finishes
        byte[] earlier = "1.2.0's guide to configuration\n".getBytes(StandardCharsets.UTF_8);
        Files.write(examples.resolve("server-owners.md"), earlier);

        OwnerFolder.writeExamples(folder, NEW, Map.of("server-owners.md", Set.of(OwnerFolder.textHash(earlier))),
                Set.of(OwnerFolder.textHash(earlier)));
        assertEquals("new server-owners.md", text(examples.resolve("server-owners.md")));
        assertFalse(Files.exists(examples.resolve("making-finishes.md")), "a guide deleted is not written again");
        assertFalse(Files.exists(examples.resolve("media/guide/first-paint.png")), "nor the pictures that went with it");
        assertEquals("new media/guide/performance-1.4.png", text(examples.resolve("media/guide/performance-1.4.png")),
                "the picture of its own it did not show yet comes with it");
        assertFalse(Files.exists(examples.resolve("media/guide/performance-1.4.zh_cn.png")),
                "the other language's comes with the other language's guide");
    }

    @Test
    void theFiguresAnOwnerDeletedAreNotWrittenAgain(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        Path examples = folder.resolve("examples");
        Files.createDirectories(examples);
        byte[] earlier = "![](media/guide/performance-1.4.png)\n".getBytes(StandardCharsets.UTF_8);
        Files.write(examples.resolve("server-owners.md"), earlier);
        OwnerFolder.writeExamples(folder, NEW, Map.of("server-owners.md", Set.of(OwnerFolder.textHash(earlier))),
                Set.of(OwnerFolder.textHash(earlier)));
        assertEquals("new server-owners.md", text(examples.resolve("server-owners.md")));
        assertEquals(1, files(folder));
    }

    @Test
    void theOneGuideReleasesHadBeforeTheSplitIsTheOnlyOneNotNamedAsSplit() {
        // left out here, a release's guide brings back the guide to making finishes an owner deleted
        for (String guide : new String[]{"server-owners.md", "server-owners.zh_cn.md"}) {
            Set<String> before = new java.util.HashSet<>(OwnerFolder.EARLIER.get(guide));
            before.removeAll(OwnerFolder.SPLIT_BY);
            assertEquals(2, before.size(), guide + ": 1.0.0's and 1.1.0's");
        }
    }

    @Test
    void theGuidesThatWereSplitAreAmongTheEarlierOnes() {
        for (String hash : OwnerFolder.SPLIT_BY) {
            assertTrue(OwnerFolder.EARLIER.get("server-owners.md").contains(hash)
                    || OwnerFolder.EARLIER.get("server-owners.zh_cn.md").contains(hash), hash);
        }
    }

    @Test
    void whateverGoesWrongNeverStopsTheMod(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("taczspray");
        OwnerFolder.writeExamples(folder, file -> null);
        OwnerFolder.writeExamples(folder, file -> {
            throw new IllegalStateException("no jar");
        });
        Path file = dir.resolve("a-file");
        Files.writeString(file, "x");
        OwnerFolder.writeExamples(file, NEW);
        assertEquals("x", text(file));
    }

    @Test
    void theJarHasEveryFileItWrites() {
        // the pictures come from docs/ at build time; the rest is in this module's resources
        for (String file : new String[]{"series/metal.json", "finishes/example_stripes/finish.json",
                "finishes/example_stripes/pattern.png", "finishes/example_copper/finish.json",
                "finishes/example_copper/pattern.png"}) {
            assertTrue(Files.isRegularFile(Path.of("src/main/resources/taczspray-examples").resolve(file)), file);
        }
    }
}
