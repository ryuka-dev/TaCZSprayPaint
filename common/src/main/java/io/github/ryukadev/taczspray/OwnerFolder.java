package io.github.ryukadev.taczspray;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The first time the mod runs ({@code config/taczspray/} not there yet), writes the two guides with their pictures
 * and an example series and two example finishes into {@code config/taczspray/examples/}, where nothing loads them:
 * an owner copies one a level up to use it.
 *
 * <p>Where an earlier release of the mod wrote a guide and nobody has changed it since, that guide is replaced by
 * this release's; where it was the one guide releases before 1.2.0 wrote, the guide to making finishes is put beside
 * it. Nothing else is ever written over, and a file or folder deleted is not written again.
 */
final class OwnerFolder {
    private static final String FROM = "/taczspray-examples/";
    private static final String MAKING = "making-finishes";
    private static final List<String> FILES = List.of(
            "server-owners.md",
            "server-owners.zh_cn.md",
            MAKING + ".md",
            MAKING + ".zh_cn.md",
            "series/metal.json",
            "finishes/example_stripes/finish.json",
            "finishes/example_stripes/pattern.png",
            "finishes/example_copper/finish.json",
            "finishes/example_copper/pattern.png");
    /** The pictures the guide to making finishes shows, {@code docs/media/guide/} in the mod's own files. */
    static final String PICTURES = "media/guide/";
    static final List<String> PICTURE_FILES = List.of(
            "blockbench-cartridge.png", "blockbench-fill.png", "blockbench-load-images.png", "blockbench-paint.png",
            "blockbench-parts.png", "blockbench-position.png", "blockbench-resize.png", "blockbench-wear.png",
            "first-paint.png", "glass-item.png", "others-see.png", "second-layer.png", "tilt.png", "wear-marks.png");
    /** The picture each guide to configuration shows, in the same place. One whose figures change takes a new name. */
    static final Map<String, String> FIGURES = Map.of(
            "server-owners.md", "performance-1.4.png",
            "server-owners.zh_cn.md", "performance-1.4.zh_cn.png");
    /**
     * The guides as earlier releases wrote them, by the SHA-256 of their text with line ends as line feeds: the one
     * guide of 1.0.0 and 1.1.0, before it was split, and the two of 1.2.0 to 1.3.1. A file that is still one
     * of these is the mod's, unchanged, and out of date. A guide a release left as it was has no entry for it.
     */
    static final Map<String, Set<String>> EARLIER = Map.of(
            "server-owners.md", Set.of(
                    "0c253744656c65345336cf21300618726068a2a6c1cefc64c440ddfcece36abc",
                    "305f220daf948d16efc8876ea3c8fbdcb82696874e4bec22f9e7019e51e3d091",
                    "37f1aeb828886fc241e579228e1596876ec446a6e908fc57dfab641825a8c409",
                    "fa00f05d3e6f6f4d90149e6f930990f83037d54999275ba75c72dd9550d3a3ec",
                    "70c0051a3179d04fcd90f7b3b75e75fec8089f7d4fae115ac668c068b401d0e4"),
            "server-owners.zh_cn.md", Set.of(
                    "2cb82087eb344c509c1d71d051b14ea05290f57c946b7eb55b95b04dcecb6dc4",
                    "19dbe0ddfa6eda26f96ccde48f2956a54497634909461bdcfc97556c77ce438e",
                    "9c26fcab76f730198fe475a02c001f88bd62e71cdbcda996c81358b3331b4a13",
                    "a331879c1cee89893bc4d0bcc81a80995b491e5f6914986b6e67f944fa7643bc",
                    "1ba84544fd3e9f15fe32a922ab2ba2616c8d802914cbf9515cf073cfe6c01414"),
            MAKING + ".md", Set.of(
                    "e10248973294589cac9425ad3d334e2f01c5189a8df8f811459c1de128508c5d",
                    "f724a4efda536f555edbdd93c05b1ff99ece33e111c2ddf23ae4ccc94c55b1d8",
                    "65b12f3e4e129d7aa7338669170256ddcc29dfe0525ec907ba8c99aac4953591"),
            MAKING + ".zh_cn.md", Set.of(
                    "e639c17e808b6cc9365e9ce60b5e95e9f792b47c5ae846710c5d1ecc325f0e32",
                    "7d34ed6c81e4a19f6a3c0a3450b4ce67cfb497591a28c4635e2b8e054cc7bcb3",
                    "0246f1e51066b43cd6d094004b5aa35ecab59c0858657314f87092a83d932982"));
    /** The guide releases before 1.2.0 wrote, in each language: where it is out of date, the other is not there yet. */
    private static final String SPLIT = "server-owners";
    /**
     * Of {@link #EARLIER}'s, the guides to configuration written by releases that also wrote the guide to making
     * finishes: one of these out of date says nothing of the other, which an owner who deleted it does not get back.
     */
    static final Set<String> SPLIT_BY = Set.of(
            "37f1aeb828886fc241e579228e1596876ec446a6e908fc57dfab641825a8c409",
            "9c26fcab76f730198fe475a02c001f88bd62e71cdbcda996c81358b3331b4a13",
            "fa00f05d3e6f6f4d90149e6f930990f83037d54999275ba75c72dd9550d3a3ec",
            "70c0051a3179d04fcd90f7b3b75e75fec8089f7d4fae115ac668c068b401d0e4",
            "a331879c1cee89893bc4d0bcc81a80995b491e5f6914986b6e67f944fa7643bc",
            "1ba84544fd3e9f15fe32a922ab2ba2616c8d802914cbf9515cf073cfe6c01414");
    /** A guide larger than this was not written by the mod: it is not read to find out. */
    private static final long LARGEST_GUIDE = 1 << 20;

    private OwnerFolder() {
    }

    /** Writes or brings up to date {@code folder/examples}, from the mod's own files. */
    public static void writeExamples(Path folder) {
        writeExamples(folder, file -> OwnerFolder.class.getResourceAsStream(FROM + file));
    }

    /**
     * @param source a file of the examples by its path there, opened; null when the mod has no such file
     */
    static void writeExamples(Path folder, Function<String, InputStream> source) {
        writeExamples(folder, source, EARLIER);
    }

    /**
     * @param earlier for each guide an earlier release wrote, the {@link #textHash hashes} it is known by
     */
    static void writeExamples(Path folder, Function<String, InputStream> source, Map<String, Set<String>> earlier) {
        writeExamples(folder, source, earlier, SPLIT_BY);
    }

    /**
     * @param splitBy of those hashes, the guides to configuration of releases that wrote the guide to making finishes
     *                as well ({@link #SPLIT_BY})
     */
    static void writeExamples(Path folder, Function<String, InputStream> source, Map<String, Set<String>> earlier,
                              Set<String> splitBy) {
        Path to = folder.resolve("examples");
        try {
            if (!Files.exists(folder)) {
                for (String file : FILES) {
                    put(source, file, to.resolve(file));
                }
                for (String picture : PICTURE_FILES) {
                    put(source, PICTURES + picture, to.resolve(PICTURES + picture));
                }
                for (String picture : FIGURES.values()) {
                    put(source, PICTURES + picture, to.resolve(PICTURES + picture));
                }
                ModLog.LOG.info("Wrote the guides and examples to {}", to);
                return;
            }
            if (!Files.isDirectory(to)) {
                return;
            }
            List<String> stale = new ArrayList<>();
            List<String> unsplit = new ArrayList<>();
            Set<String> pictures = new TreeSet<>();
            for (Map.Entry<String, Set<String>> known : earlier.entrySet()) {
                Path guide = to.resolve(known.getKey());
                if (Files.isRegularFile(guide) && Files.size(guide) <= LARGEST_GUIDE) {
                    byte[] text = Files.readAllBytes(guide);
                    String hash = textHash(text);
                    if (known.getValue().contains(hash)) {
                        stale.add(known.getKey());
                        String shows = new String(text, StandardCharsets.UTF_8);
                        if (known.getKey().startsWith(MAKING)) {
                            pictures.addAll(unshown(shows, PICTURE_FILES));
                        } else {
                            pictures.addAll(unshown(shows, List.of(FIGURES.get(known.getKey()))));
                            if (!splitBy.contains(hash)) {
                                unsplit.add(known.getKey());
                            }
                        }
                    }
                }
            }
            if (stale.isEmpty()) {
                return;
            }
            // what is new first and the earlier guides last: they are what says there is anything to do, so a start
            // that fails half way is taken up again by the next. The pictures come with the guide that shows them: a
            // release that wrote that guide wrote those it shows, and one an owner deleted is not written again
            if (!unsplit.isEmpty()) {
                pictures.addAll(PICTURE_FILES);
            }
            for (String picture : pictures) {
                if (!Files.exists(to.resolve(PICTURES + picture))) {
                    put(source, PICTURES + picture, to.resolve(PICTURES + picture));
                }
            }
            for (String guide : unsplit) {
                String making = MAKING + guide.substring(SPLIT.length());
                if (!Files.exists(to.resolve(making))) {
                    put(source, making, to.resolve(making));
                }
            }
            for (String guide : stale) {
                replace(source, guide, to.resolve(guide));
            }
            ModLog.LOG.info("Brought the guides in {} up to date", to);
        } catch (Exception e) {
            // the examples are a convenience: whatever goes wrong with them never stops the mod
            ModLog.LOG.warn("Could not write the examples to {}: {}", to, e.toString());
        }
    }

    /** Those of the pictures an earlier guide does not show: the ones that came after it. */
    private static List<String> unshown(String guide, List<String> pictures) {
        return pictures.stream().filter(p -> !guide.contains(PICTURES + p)).toList();
    }

    /** A file's SHA-256 as text is compared: its line ends as line feeds, whatever wrote it. */
    static String textHash(byte[] content) {
        ByteArrayOutputStream folded = new ByteArrayOutputStream(content.length);
        for (int i = 0; i < content.length; i++) {
            if (content[i] != '\r' || i + 1 == content.length || content[i + 1] != '\n') {
                folded.write(content[i]);
            }
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(folded.toByteArray()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void put(Function<String, InputStream> source, String file, Path out) throws IOException {
        Files.createDirectories(out.getParent());
        try (InputStream in = source.apply(file)) {
            if (in == null) {
                throw new IOException("missing from the jar: " + file);
            }
            Files.copy(in, out);
        }
    }

    /** Written beside the file and moved over it, so that a guide is never left half written. */
    private static void replace(Function<String, InputStream> source, String file, Path out) throws IOException {
        // a file of its own name beside it, made as any file is: a temporary file would keep to its owner alone
        Path part = out.resolveSibling(out.getFileName() + ".part");
        try {
            try (InputStream in = source.apply(file)) {
                if (in == null) {
                    throw new IOException("missing from the jar: " + file);
                }
                Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(part, out, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(part, out, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(part);
        }
    }
}
