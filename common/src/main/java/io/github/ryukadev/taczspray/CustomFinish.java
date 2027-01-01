package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A server owner's own finish, from {@code config/taczspray/finishes/<folder>/}: {@code finish.json} with either
 * {@code pattern.png}, a tile laid over the guns that have our finishes, where ours of the same cover are; or, when
 * it names the one {@code "gun"} it is for, a {@link Picture} painted by hand: {@code paint.png}, with
 * {@code wear.png} (where the paint comes off), {@code under.png} (what shows there then) and {@code glass.png}
 * (where the gun is glass, or not drawn) beside it, and {@code far.png} with {@code far_wear.png} and
 * {@code far_under.png} for the gun's low-detail model.
 *
 * @param look      how it looks, which every client is sent
 * @param grade     1 to 5
 * @param wearMin   the least wear it is rolled with
 * @param wearMax   the most
 * @param guns      TaCZ gun ids, or null for every gun that has finishes
 * @param plainCans whether a plain spray can may give it; when not, only a series or a labelled can does
 */
public record CustomFinish(CustomLook look, int grade, double wearMin, double wearMax, @Nullable Set<String> guns,
                           boolean plainCans) {
    public static final int MAX = 64;
    /** Folders looked at, at most: broken or parked ones do not count against {@link #MAX}, but there is an end. */
    static final int MAX_FOLDERS = 1024;
    static final int MAX_GUNS = 256;
    /** A pattern file larger than this is not read. */
    static final long MAX_FILE = 1 << 20;
    /** Nor a painted picture's file larger than this. */
    static final long MAX_PICTURE_FILE = 4 << 20;
    /** A painted finish's paint. */
    public static final String PAINT = "paint.png";
    /** How some of the paint looks lit: beside {@link #PAINT}, its size, see-through wherever it looks as painted. */
    public static final String LIT = "lit.png";
    /** Beside {@code paint.png}: where the paint comes off a worn gun. */
    public static final String WEAR = "wear.png";
    /** Where the gun is drawn as glass (greys, the brighter the thinner) or not at all (white). */
    public static final String GLASS = "glass.png";
    /** The finish painted again for the gun's low-detail model, on that model's texture. */
    public static final String FAR = "far.png";
    /** Beside {@code far.png}: where its paint comes off. */
    public static final String FAR_WEAR = "far_wear.png";
    /** Beside {@code wear.png}: the second layer, what shows where the paint has come off. */
    public static final String UNDER = "under.png";
    /** Beside {@code far.png}: its second layer. */
    public static final String FAR_UNDER = "far_under.png";
    /** A pattern's paint is at least this see-through when it is glass at all, and at most {@link #MAX_GLASS}. */
    public static final double MIN_GLASS = 0.05;
    /** More see-through than this the game does not draw. */
    public static final double MAX_GLASS = 0.85;
    /** A swatch's colour where a finish paints nothing (one that only makes the gun see-through). */
    static final int NO_PAINT = 0x9AA7AE;
    /** All the painted pictures together, packed as they are sent to every player who joins, are at most this. */
    public static final long MAX_PICTURES = 8 << 20;
    /** The side of the swatch made of a painted picture for the reveal. */
    public static final int SWATCH = 32;
    private static final String GUN_ID = "[a-z0-9_.-]+:[a-z0-9_./-]+";
    /** The pictures a finish's folder has for things of their own, which no tile is. */
    public static final Set<String> RESERVED = Set.of(PAINT, LIT, WEAR, GLASS, FAR, FAR_WEAR, UNDER, FAR_UNDER,
            Icon.PNG, "pattern.png");
    /** A picture of a tile's frames larger than this is not read. */
    static final long MAX_STRIP_FILE = 1 << 20;

    public CustomFinish {
        if (grade < 1 || grade > Finish.GRADES) {
            throw new IllegalArgumentException("\"grade\" is 1 to " + Finish.GRADES);
        }
        if (!(wearMin >= 0 && wearMin <= wearMax && wearMax <= 1)) {
            throw new IllegalArgumentException("\"wear\" is [least, most], both 0 to 1");
        }
        guns = guns == null ? null : Set.copyOf(guns);
    }

    /**
     * {"v": 1, "name", "grade", "cover": "shell" | "full", "wear": [least, most], "guns": [...], "projection":
     * "side", "pixel", "anim": [...], "material": {"smoothness", "metal"}, "plain_cans"}; only {@code v} and
     * {@code grade} are needed. Anything malformed refuses the finish.
     *
     * @param rgb the pattern, square, {@code 0xRRGGBB} row by row
     */
    public static CustomFinish parse(String folder, JsonObject json, int size, int[] rgb) {
        return parse(folder, json, size, rgb, null);
    }

    /**
     * The same for a finish painted by hand when {@code picture} is given: {@code "gun"} names the one gun it is
     * for, and what only a pattern has ({@code cover}, {@code projection}, {@code pixel}, {@code guns}, a
     * {@code flow} effect) is refused. {@code rgb} is then its swatch.
     */
    public static CustomFinish parse(String folder, JsonObject json, int size, int[] rgb, @Nullable Picture picture) {
        return parse(folder, json, size, rgb, picture, null);
    }

    /**
     * The same with the finish painted again for the gun's low-detail model, when {@code far} is given. A painted
     * finish may have {@code "inside"}, an item drawn inside the gun ({@link Inside}); a pattern may have
     * {@code "glass"}, how see-through its paint is, {@value #MIN_GLASS} to {@value #MAX_GLASS} (0 for solid).
     */
    public static CustomFinish parse(String folder, JsonObject json, int size, int[] rgb, @Nullable Picture picture,
                                     @Nullable Picture far) {
        return parse(folder, json, size, rgb, picture, far, null);
    }

    /**
     * The same with the finish's {@link Icon}, when its folder has one. Any finish may say what it does of its own
     * when its gun is inspected, {@code "on_inspect"} ({@link Reactions}). A painted one with a lit picture may say how far it is lit, {@code "lit"}.
     */
    public static CustomFinish parse(String folder, JsonObject json, int size, int[] rgb, @Nullable Picture picture,
                                     @Nullable Picture far, @Nullable Icon icon) {
        return parse(folder, json, size, rgb, picture, far, icon, null);
    }

    /**
     * The same with what the finish's folder holds for its {@code "tiles"} ({@link Tiling}), which only a painted
     * finish may have: the picture's pixels say which of them each takes, the folder holds the frames of those that
     * are pictures of its own.
     *
     * @param tiles what the folder holds for them; null where they were not read, and then the finish may have none
     */
    public static CustomFinish parse(String folder, JsonObject json, int size, int[] rgb, @Nullable Picture picture,
                                     @Nullable Picture far, @Nullable Icon icon, @Nullable Tiling.Folder tiles) {
        return parse(folder, json, size, rgb, picture, far, icon, tiles, null);
    }

    /**
     * The same with what the finish's folder holds for its {@code "shapes"} ({@link Shape}), which only a painted
     * finish may have: the groups of {@code shapes.geo.json}, and the frames of the pictures of its own they take.
     *
     * @param shapes what the folder holds for them; null where they were not read, and then the finish may have none
     */
    public static CustomFinish parse(String folder, JsonObject json, int size, int[] rgb, @Nullable Picture picture,
                                     @Nullable Picture far, @Nullable Icon icon, @Nullable Tiling.Folder tiles,
                                     @Nullable Shape.Folder shapes) {
        if (picture != null) {
            for (String key : new String[]{"cover", "projection", "pixel", "guns"}) {
                if (json.has(key)) {
                    throw new IllegalArgumentException("\"" + key + "\" is for a pattern (pattern.png); a painted "
                            + "finish (paint.png) goes on its one \"gun\", where it was painted: take it out");
                }
            }
            if (json.has("glass")) {
                throw new IllegalArgumentException("\"glass\" makes a pattern's paint see-through; a painted "
                        + "finish marks where it is glass on " + GLASS + ": take it out");
            }
            if (!json.has("gun") || !json.get("gun").getAsString().matches(GUN_ID)) {
                throw new IllegalArgumentException("a painted finish needs \"gun\", the TaCZ gun it was painted "
                        + "for, like \"tacz:ak47\"");
            }
            paper(json);
        } else if (json.has("gun") || json.has("layout") || json.has("paper")) {
            throw new IllegalArgumentException("\"gun\", \"layout\" and \"paper\" are for a painted finish, but "
                    + "there is no " + PAINT + " and no " + GLASS);
        } else if (json.has("inside")) {
            throw new IllegalArgumentException("\"inside\" is for a finish painted for one gun (" + PAINT
                    + "), which knows where the inside of that gun is");
        } else if (json.has("tiles")) {
            throw new IllegalArgumentException("\"tiles\" is for a finish painted for one gun (" + PAINT
                    + "), whose pixels their pictures of marks pick out");
        } else if (json.has("shapes")) {
            throw new IllegalArgumentException("\"shapes\" is for a finish painted for one gun (" + PAINT
                    + "), whose model they are drawn in");
        }
        List<Tiling> tilings = List.of();
        List<Tiling.Written> writtenTiles = List.of();
        if (json.has("tiles")) {
            writtenTiles = Tiling.parseAll(json.get("tiles"), RESERVED);
            if (tiles == null) {
                throw new IllegalArgumentException("\"tiles\" are read with the finish's folder");
            }
            tilings = tiles.read(writtenTiles);
        }
        List<Shape> shapeList = List.of();
        if (json.has("shapes")) {
            List<Shape.Written> written = Shape.parseAll(json.get("shapes"), RESERVED);
            checkShared(writtenTiles, written);
            if (shapes == null) {
                throw new IllegalArgumentException("\"shapes\" are read with the finish's folder");
            }
            shapeList = Shape.read(written, shapes.groups(), shapes.strips(), shapes.others());
        }
        int glass = glass(json);
        List<Inside> inside = json.has("inside") ? Inside.parseAll(json.get("inside")) : List.of();
        if (!CustomLook.FOLDER.matcher(folder).matches()) {
            throw new IllegalArgumentException("the folder's name: lower-case letters, digits and _ only, at most 40");
        }
        if (!json.has("v") || json.get("v").getAsInt() != 1) {
            throw new IllegalArgumentException("\"v\" must be 1");
        }
        if (!json.has("grade")) {
            throw new IllegalArgumentException("no \"grade\" (1 to " + Finish.GRADES + ")");
        }
        String cover = json.has("cover") ? json.get("cover").getAsString() : picture != null ? "full" : "shell";
        if (!cover.equals("shell") && !cover.equals("full")) {
            throw new IllegalArgumentException("\"cover\" is \"shell\" or \"full\"");
        }
        String projection = json.has("projection") ? json.get("projection").getAsString() : "box";
        if (!projection.equals("box") && !projection.equals("side")) {
            throw new IllegalArgumentException("\"projection\" is \"box\" or \"side\"");
        }
        double[] wear = wear(json);
        double wearMin = wear[0];
        double wearMax = wear[1];
        Set<String> guns = null;
        if (json.has("guns")) {
            guns = new LinkedHashSet<>();
            for (JsonElement e : json.getAsJsonArray("guns")) {
                String gun = e.getAsString();
                if (!gun.matches(GUN_ID)) {
                    throw new IllegalArgumentException("gun " + gun + ": a TaCZ gun id, like tacz:ak47");
                }
                guns.add(gun);
            }
            if (guns.isEmpty() || guns.size() > MAX_GUNS) {
                throw new IllegalArgumentException("\"guns\" lists 1 to " + MAX_GUNS + " guns (leave it out for all)");
            }
        }
        List<Anim> anim = new ArrayList<>();
        if (json.has("anim")) {
            for (JsonElement e : json.getAsJsonArray("anim")) {
                anim.add(Anim.parse(e.getAsJsonObject()));
            }
        }
        CustomLook.Material material = null;
        if (json.has("material")) {
            JsonObject m = json.getAsJsonObject("material");
            material = new CustomLook.Material(m.has("smoothness") ? m.get("smoothness").getAsDouble() : 0.35,
                    m.has("metal") && yesNo(m.get("metal"), "\"metal\" in \"material\""));
        }
        Reactions reactions = Reactions.parse(json);
        if (picture == null && reactions.usesLit()) {
            throw new IllegalArgumentException("\"lit\" is for a finish painted for one gun (" + PAINT + "), which "
                    + "may have " + LIT + " beside it");
        }
        CustomLook look = new CustomLook(CustomLook.PREFIX + folder, Series.names(json.get("name")),
                cover.equals("full"), projection.equals("side"),
                json.has("pixel") ? json.get("pixel").getAsDouble() : CustomLook.DEFAULT_PIXEL, anim, material, size,
                rgb, picture, far, inside, glass, reactions, icon, tilings, shapeList);
        Picture.Pixels pixels = picture == null ? null : picture.pixels();
        look.checkLit(pixels);
        look.checkTilings(pixels);
        if (picture != null) {
            guns = Set.of(json.get("gun").getAsString());
        }
        return new CustomFinish(look, json.get("grade").getAsInt(), wearMin, wearMax, guns,
                !json.has("plain_cans") || yesNo(json.get("plain_cans"), "\"plain_cans\""));
    }

    /**
     * An entry that is true or false. The word in quotes was always taken for the word; anything else, such as the name
     * of a metal or {@code "no"}, was taken for false without saying so.
     *
     * @param what the entry as the message names it
     */
    static boolean yesNo(JsonElement e, String what) {
        if (e.isJsonPrimitive()) {
            String said = e.getAsString();
            if (!e.getAsJsonPrimitive().isNumber() && (said.equalsIgnoreCase("true") || said.equalsIgnoreCase("false"))) {
                return e.getAsBoolean();
            }
        }
        throw new IllegalArgumentException(what + " is true or false, not " + e);
    }

    /**
     * The paper a painted finish says it was painted on ({@code "paper": {"near": ..., "far": ...}}, either left out):
     * the {@link io.github.ryukadev.taczspray.region.LayoutKey} digests of the gun its painter painted, as
     * {@code /taczpaint} writes them. A gun laid out as one says takes that picture, whether or not TaCZ's own gun
     * pack lays it out so.
     */
    public record Paper(@Nullable String near, @Nullable String far) {
        static final Paper NONE = new Paper(null, null);
    }

    /**
     * {@code "paper"} as {@code finish.json} has it; {@link Paper#NONE} when it has none.
     *
     * @throws IllegalArgumentException when it is there and not a paper
     */
    public static Paper paper(JsonObject json) {
        JsonElement e = json.get("paper");
        if (e == null) {
            return Paper.NONE;
        }
        if (!e.isJsonObject()) {
            throw new IllegalArgumentException("\"paper\" is {\"near\": ..., \"far\": ...}, as /taczpaint writes it");
        }
        JsonObject o = e.getAsJsonObject();
        return new Paper(digest(o, "near"), digest(o, "far"));
    }

    @Nullable
    private static String digest(JsonObject paper, String which) {
        JsonElement e = paper.get(which);
        if (e == null) {
            return null;
        }
        String d = e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : "";
        if (!Picture.PAPER.matcher(d).matches()) {
            throw new IllegalArgumentException("\"" + which + "\" in \"paper\" is 64 hexadecimal digits, as "
                    + "/taczpaint writes it; take \"paper\" out if it was not written so");
        }
        return d;
    }

    /** {@code "wear"}, the least and the most wear a finish is rolled with: [0, 1] when the file does not say. */
    static double[] wear(JsonObject json) {
        if (!json.has("wear")) {
            return new double[]{0, 1};
        }
        JsonArray w = json.getAsJsonArray("wear");
        if (w.size() != 2) {
            throw new IllegalArgumentException("\"wear\" is [least, most]");
        }
        return new double[]{w.get(0).getAsDouble(), w.get(1).getAsDouble()};
    }

    /**
     * Whether the tiles and the shapes go together: a picture one of them takes as frames is no tile's picture of
     * marks, and a picture both take plays one way.
     *
     * @throws IllegalArgumentException when they do not
     */
    static void checkShared(List<Tiling.Written> tiles, List<Shape.Written> shapes) {
        java.util.Map<String, Tiling.Animation> played = new java.util.HashMap<>();
        Set<String> marks = new java.util.HashSet<>();
        for (Tiling.Written t : tiles) {
            marks.add(t.marks());
            if (!t.game()) {
                played.putIfAbsent(t.texture(), t.animation());
            }
        }
        for (Shape.Written s : shapes) {
            if (s.game()) {
                continue;
            }
            if (marks.contains(s.texture())) {
                throw new IllegalArgumentException("\"shapes\": " + s.name() + " takes " + s.texture() + ", which is "
                        + "a tile's picture of marks; give the two pictures names of their own");
            }
            Tiling.Animation before = played.get(s.texture());
            if (before != null && !before.equals(s.animation())) {
                throw new IllegalArgumentException("\"shapes\": " + s.name() + " takes " + s.texture() + " with "
                        + "another \"animation\" than a tile does; a picture plays one way, so give both the same "
                        + "\"animation\"");
            }
        }
    }

    /** Every pattern finish in the folder that reads; painted ones are left out, there being nothing to check them by. */
    static List<CustomFinish> readAll(Path dir) {
        return readAll(dir, null);
    }

    /**
     * Every finish in the folder that reads, by folder name; one that does not is left out and logged.
     *
     * @param layouts how the installed TaCZ lays out each gun's texture, which a painted finish must fit; null when
     *                that could not be read, and then painted finishes are left out
     */
    public static List<CustomFinish> readAll(Path dir, @Nullable Layouts layouts) {
        return readAll(dir, layouts, item -> true);
    }

    /**
     * The same, knowing which items there are: a finish that puts an item inside a gun which this game does not
     * have is read all the same and the lack logged, since a client that has the item draws it, and one that has
     * not draws the finish without.
     *
     * @param items whether an item's id ({@code minecraft:amethyst_shard}) names an item here
     */
    public static List<CustomFinish> readAll(Path dir, @Nullable Layouts layouts, Predicate<String> items) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> folders;
        try (Stream<Path> list = Files.list(dir)) {
            folders = list.filter(Files::isDirectory).sorted().toList();
        } catch (IOException e) {
            ModLog.LOG.error("Could not list {}; no custom finishes", dir, e);
            return List.of();
        }
        List<CustomFinish> out = new ArrayList<>();
        long pictures = 0;
        for (Path folder : folders.stream().limit(MAX_FOLDERS).toList()) {
            Optional<CustomFinish> f = read(folder, layouts);
            if (f.isEmpty()) {
                continue;
            }
            long packed = packed(f.get().look());
            if (packed > 0) {
                if (pictures + packed > MAX_PICTURES) {
                    ModLog.LOG.error("Custom finish {} left out: with it the painted finishes would be over {} MB "
                            + "to send to every player", folder, MAX_PICTURES >> 20);
                    continue;
                }
                pictures += packed;
            }
            for (Inside inside : f.get().look().inside()) {
                if (!items.test(inside.item())) {
                    ModLog.LOG.warn("Custom finish {}: there is no item {} here; players who have none either see "
                            + "the finish without it", folder, inside.item());
                }
            }
            if (out.size() == MAX) {
                ModLog.LOG.error("More than {} custom finishes in {}; {} and those after it (by name) are left out",
                        MAX, dir, folder.getFileName());
                break;
            }
            out.add(f.get());
        }
        return out;
    }

    /**
     * A pattern's {@code "glass"}, how see-through its paint is, as a {@link Picture}'s pixels say it: 0 when the
     * finish does not say.
     *
     * @throws IllegalArgumentException when it is neither 0 nor {@value #MIN_GLASS} to {@value #MAX_GLASS}
     */
    public static int glass(JsonObject json) {
        if (!json.has("glass")) {
            return Picture.SOLID;
        }
        double g = json.get("glass").getAsDouble();
        if (g != 0 && !(g >= MIN_GLASS && g <= MAX_GLASS)) {
            throw new IllegalArgumentException("\"glass\" is how see-through the paint is: " + MIN_GLASS + " to "
                    + MAX_GLASS + ", or 0 for paint that is not");
        }
        return (int) Math.round(g * 255);
    }

    /**
     * How many bytes of pictures a finish is to send: its picture's, its far picture's and its tiles' frames, packed,
     * and its icon's pixels. Never fewer than a client counts it as ({@link LookInbox}), which leaves the icon out.
     */
    public static long packed(CustomLook look) {
        long strips = 0;
        for (Tiling.Strip strip : look.strips()) {
            strips += strip.size();
        }
        return (look.picture() == null ? 0 : look.picture().packed().length)
                + (look.far() == null ? 0 : look.far().packed().length)
                + (look.icon() == null ? 0 : look.icon().bytes()) + strips;
    }

    /** {@code pattern.png}: {its side, its pixels as {@code 0xRRGGBB} row by row}. */
    private static int[][] readPattern(Path png) throws IOException {
        if (Files.size(png) > MAX_FILE) {
            throw new IllegalArgumentException("pattern.png is over 1 MB");
        }
        BufferedImage image = Images.read(png, (w, h) -> {
            if (w != h || w < CustomLook.MIN_SIZE || w > CustomLook.MAX_SIZE) {
                throw new IllegalArgumentException("pattern.png is " + w + "x" + h + "; it must be square, "
                        + CustomLook.MIN_SIZE + " to " + CustomLook.MAX_SIZE + " pixels");
            }
        });
        int size = image.getWidth();
        int[] rgb = Images.argb(image);
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] &= 0xFFFFFF;
        }
        return new int[][]{{size}, rgb};
    }

    /**
     * {@code paint.png} as a picture for the gun and layout {@code finish.json} names, once the installed TaCZ is
     * found to lay that gun's texture out the same way and the image to be that texture's size, or 2 or 4 times it;
     * with {@code wear.png}, {@code under.png} and {@code glass.png} beside it, when they are there. A finish may be
     * {@code glass.png} alone: one that paints nothing and only makes the gun see-through.
     *
     * @param png   where {@code paint.png} is, or would be
     * @param tiles the finish's tiles, whose pictures of marks beside it say which of its pixels take them
     */
    static Picture readPicture(Path png, JsonObject json, @Nullable Layouts layouts, List<Tiling.Written> tiles)
            throws IOException {
        String layout = layoutHere(json, layouts);
        Path glass = png.resolveSibling(GLASS);
        int[] texture = layouts.size(layout);
        if (!Files.isRegularFile(png)) {
            if (!Files.isRegularFile(glass)) {
                throw new IllegalArgumentException("a finish for one \"gun\" needs " + PAINT + " (what is painted) "
                        + "or " + GLASS + " (where the gun is see-through); /taczpaint writes them");
            }
            // nothing painted: the picture is as large as its marks, which must then be a size a painting may be
            BufferedImage marks = readMarks(glass, GLASS, (w, h) -> Picture.times(w, h, texture[0], texture[1]));
            int w = marks.getWidth();
            int h = marks.getHeight();
            byte[][] planes = readTileMarks(png.getParent(), tiles, w, h);
            return Picture.of(layout, w, h, new int[w * h], null, Picture.see(Images.argb(marks), w, w, h), null,
                    planes == null ? null : planes[0], planes == null ? null : planes[1]).onPaper(paper(json).near());
        }
        if (Files.size(png) > MAX_PICTURE_FILE) {
            throw new IllegalArgumentException("paint.png is over " + (MAX_PICTURE_FILE >> 20) + " MB");
        }
        BufferedImage image = Images.read(png, (w, h) -> {
            Picture.checkSize(w, h);
            Picture.times(w, h, texture[0], texture[1]);
        });
        if (!image.getColorModel().hasAlpha()) {
            throw new IllegalArgumentException("paint.png has no see-through pixels: it is to hold only the paint, "
                    + "not the gun's whole texture (/taczpaint writes it from the texture that is painted on)");
        }
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] see = null;
        if (Files.isRegularFile(glass)) {
            BufferedImage marks = readMarks(glass, GLASS,
                    (mw, mh) -> Picture.checkMarks("the glass picture", mw, mh, w, h));
            see = Picture.see(Images.argb(marks), marks.getWidth(), w, h);
        }
        int[] argb = Images.argb(image);
        byte[][] planes = readTileMarks(png.getParent(), tiles, w, h);
        if (planes != null) {
            int off = offPaint(argb, see, planes[0], 0);
            if (off > 0) {
                ModLog.LOG.warn("Custom finish {}: {} of the pixels its tiles mark {} on no paint, and show nothing",
                        png.getParent(), off, off == 1 ? "is" : "are");
            }
        }
        byte[] readiness = readWear(png.resolveSibling(WEAR), w, h);
        int[] under = readUnder(png.resolveSibling(UNDER), w, h);
        // without marks the paint comes off nowhere, and a second layer shows nowhere
        return Picture.of(layout, w, h, argb, readiness, see, readLit(png.resolveSibling(LIT), w, h),
                planes == null ? null : planes[0], planes == null ? null : planes[1],
                readiness == null ? null : under).onPaper(paper(json).near());
    }

    /**
     * Which of a painting's pixels take which of its tiles, and how bright, from the tiles' pictures of marks in its
     * folder ({@link #readTileMark}).
     *
     * @return {which, how bright} as {@link Picture.Pixels#tiling} and {@link Picture.Pixels#shade}; null when there
     *         are no tiles
     * @throws IllegalArgumentException when a picture of marks is not there or does not read, or two mark one pixel
     */
    @Nullable
    static byte[][] readTileMarks(Path folder, List<Tiling.Written> tiles, int width, int height) throws IOException {
        if (tiles.isEmpty()) {
            return null;
        }
        List<String> names = new ArrayList<>();
        List<TileMark> marks = new ArrayList<>();
        for (Tiling.Written t : tiles) {
            names.add(t.marks());
            marks.add(readTileMark(folder.resolve(t.marks()), width, height));
        }
        return tilePlanes(names, marks, width);
    }

    /**
     * A tile's marks, as read from its picture of marks.
     *
     * @param shade how bright the tile is at each of the painting's pixels, 0 where it does not go
     * @param width how wide the picture of marks itself is, to say where in it something is
     */
    public record TileMark(byte[] shade, int width) {
    }

    /**
     * A tile's picture of marks beside a painting: greys, white where the tile shows as it is, darker where it shows
     * darker, black or see-through where it does not go. The painting's size, or 2 or 4 times larger or smaller.
     *
     * @return its marks; null when it marks nothing
     * @throws IllegalArgumentException when it is not there, or not a picture of marks for that painting
     */
    @Nullable
    public static TileMark readTileMark(Path png, int width, int height) throws IOException {
        String name = png.getFileName().toString();
        if (!Files.isRegularFile(png)) {
            throw new IllegalArgumentException("there is no " + name + " in the finish's folder, which \"tiles\" "
                    + "names as a picture of marks");
        }
        BufferedImage marks = readMarks(png, name, (w, h) -> Picture.checkMarks("it", w, h, width, height));
        byte[] shade = Picture.tileMarks(name, Images.argb(marks), marks.getWidth(), width, height);
        return shade == null ? null : new TileMark(shade, marks.getWidth());
    }

    /**
     * The tiles' marks together: which tile each pixel takes (1 for the first), and how bright.
     *
     * @param names each tile's picture of marks, to say which they are
     * @param marks each tile's marks, as {@link #readTileMark}; null for one that marks nothing
     * @return {which, how bright}; null when none marks anything
     * @throws IllegalArgumentException when two mark the same pixel: a pixel takes one tile. Where is said in the
     *                                  second picture of marks, as large as it is
     */
    @Nullable
    public static byte[][] tilePlanes(List<String> names, List<TileMark> marks, int width) {
        byte[] which = null;
        byte[] shade = null;
        for (int t = 0; t < marks.size(); t++) {
            TileMark mark = marks.get(t);
            if (mark == null) {
                continue;
            }
            byte[] m = mark.shade();
            if (which == null) {
                which = new byte[m.length];
                shade = new byte[m.length];
            }
            int over = 0;
            int first = -1;
            int other = 0;
            for (int i = 0; i < m.length; i++) {
                if (m[i] == 0) {
                    continue;
                }
                if (which[i] != 0) {
                    if (over++ == 0) {
                        first = i;
                        other = which[i];
                    }
                    continue;
                }
                which[i] = (byte) (t + 1);
                shade[i] = m[i];
            }
            if (over > 0) {
                // where in the picture of marks, as the painting's pixel is read from it: at its middle
                int x = (int) ((first % width + 0.5) * mark.width() / width);
                int y = (int) ((first / width + 0.5) * mark.width() / width);
                throw new IllegalArgumentException(names.get(other - 1) + " and " + names.get(t) + " both mark "
                        + over + (over == 1 ? " pixel" : " pixels") + ", the first at x " + x + ", y " + y + " of "
                        + names.get(t) + ": a pixel takes one tile");
            }
        }
        return which == null ? null : new byte[][]{which, shade};
    }

    /**
     * How many pixels a tile marks where nothing of the paint shows: they show nothing of it.
     *
     * @param which as {@link Picture.Pixels#tiling}, before what is not painted is left out
     * @param tile  1 for the first tile; 0 for any
     */
    public static int offPaint(int[] paint, @Nullable byte[] see, @Nullable byte[] which, int tile) {
        int n = 0;
        for (int i = 0; which != null && i < which.length; i++) {
            if (which[i] != 0 && (tile == 0 || which[i] == tile)
                    && (paint[i] >>> 24 == 0 || (see != null && Picture.see(see[i] & 0xFF) == Picture.GONE))) {
                n++;
            }
        }
        return n;
    }

    /**
     * The frames of the picture of its own a tile names, from the finish's folder, as its {@code "animation"} says
     * they play. Refused by its header before any of it is decoded.
     *
     * @throws IllegalArgumentException when it is not there, too large, or its frames are not what may be
     */
    public static Tiling.Strip readStrip(Path png, Tiling.Written tile) throws IOException {
        return readStrip(png, tile.animation(), "\"tiles\"");
    }

    /**
     * The same for whatever names it: {@code "shapes"} as well.
     *
     * @param who what names it, to say so when it is not there
     */
    static Tiling.Strip readStrip(Path png, Tiling.Animation animation, String who) throws IOException {
        String name = png.getFileName().toString();
        if (!Files.isRegularFile(png)) {
            throw new IllegalArgumentException("there is no " + name + " in the finish's folder, which " + who
                    + " names as a picture of frames");
        }
        if (Files.size(png) > MAX_STRIP_FILE) {
            throw new IllegalArgumentException(name + " is over " + (MAX_STRIP_FILE >> 10) + " KiB");
        }
        BufferedImage image = Images.read(png, (w, h) -> {
            if ((long) w * h > Tiling.Strip.MAX_PIXELS) {
                throw new IllegalArgumentException(name + " is " + w + "x" + h + ": its frames have at most "
                        + Tiling.Strip.MAX_PIXELS + " pixels together");
            }
            int[] frame = animation.frameSize(w, h);
            if (frame[0] > Tiling.Strip.MAX_SIDE || frame[1] > Tiling.Strip.MAX_SIDE) {
                throw new IllegalArgumentException(name + ": a frame of it is " + frame[0] + "x" + frame[1]
                        + "; at most " + Tiling.Strip.MAX_SIDE + " pixels a side (frames go one under another)");
            }
        });
        try {
            return animation.strip(Images.argb(image), image.getWidth(), image.getHeight());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + ": " + e.getMessage());
        }
    }

    /**
     * What a painted finish's folder holds for the tiles its {@code finish.json} lists: their frames, read.
     *
     * @param times how many times the gun's texture the painting is
     */
    static Tiling.Folder readTiles(Path folder, List<Tiling.Written> tiles, int times) throws IOException {
        // a picture two tiles take is read once, and they take the same frames
        java.util.Map<String, Tiling.Strip> read = new java.util.HashMap<>();
        List<Tiling.Strip> strips = new ArrayList<>();
        for (Tiling.Written t : tiles) {
            Tiling.Strip strip = null;
            if (!t.game()) {
                strip = read.get(t.texture());
                if (strip == null) {
                    strip = readStrip(folder.resolve(t.texture()), t);
                    read.put(t.texture(), strip);
                }
            }
            strips.add(strip);
        }
        return new Tiling.Folder(times, strips);
    }

    /**
     * What a painted finish's folder holds for the shapes its {@code finish.json} lists: the groups of
     * {@code shapes.geo.json} (none where there is no such file), and the frames of the pictures of its own they
     * take, a picture its tiles take as well being read once.
     *
     * @param tiles what was read for its tiles, as they are listed
     */
    static Shape.Folder readShapes(Path folder, List<Shape.Written> shapes, List<Tiling.Written> written,
                                   @Nullable Tiling.Folder tiles, ShapeModel.Read model) throws IOException {
        java.util.Map<String, Tiling.Strip> strips = new java.util.HashMap<>();
        for (int i = 0; tiles != null && i < written.size() && i < tiles.strips().size(); i++) {
            if (tiles.strips().get(i) != null) {
                strips.put(written.get(i).texture(), tiles.strips().get(i));
            }
        }
        java.util.Map<String, Tiling.Strip> taken = new java.util.HashMap<>();
        for (Shape.Written s : shapes) {
            if (s.game() || taken.containsKey(s.texture())) {
                continue;
            }
            Tiling.Strip strip = strips.get(s.texture());
            if (strip == null) {
                strip = readStrip(folder.resolve(s.texture()), s.animation(), "\"shapes\"");
            }
            taken.put(s.texture(), strip);
        }
        return new Shape.Folder(model.groups(), taken, model.others());
    }

    /**
     * The groups of the {@code shapes.geo.json} in a finish's folder that its {@code "shapes"} lists, read and
     * checked, and the names of the others, which are not drawn; none when there is no such file.
     *
     * @param shapes the shapes {@code finish.json} lists
     * @throws IllegalArgumentException when it is too large or not such a file, or a group listed is not what it may
     *                                  be
     */
    public static ShapeModel.Read readGroups(Path folder, List<Shape.Written> shapes) throws IOException {
        Path file = folder.resolve(ShapeModel.FILE);
        if (!Files.isRegularFile(file)) {
            return ShapeModel.Read.NONE;
        }
        if (Files.size(file) > ShapeModel.MAX_FILE) {
            throw new IllegalArgumentException(ShapeModel.FILE + " is over " + (ShapeModel.MAX_FILE >> 10) + " KiB");
        }
        Set<String> wanted = new java.util.HashSet<>();
        for (Shape.Written s : shapes) {
            wanted.add(s.name());
        }
        return ShapeModel.read(Files.readAllBytes(file), wanted);
    }

    /**
     * The shapes of a finish that are not drawn for want of room: their faces, cut where their textures' frames end,
     * come to more quads together than are drawn. A texture of the game's is not known here, and counts the fewest
     * quads it can.
     *
     * @return what to say of each, in words for the finish's maker; none when all of them fit
     */
    public static List<String> crowded(List<Shape> shapes, java.util.function.Function<Shape, int[]> frame) {
        int[] fit = io.github.ryukadev.taczspray.client.ShapeMesh.fit(shapes, frame);
        List<String> out = new ArrayList<>();
        int sum = 0;
        for (int i = 0; i < fit.length; i++) {
            Shape shape = shapes.get(i);
            if (fit[i] >= 0) {
                sum += fit[i];
                continue;
            }
            int[] size = frame.apply(shape);
            int own = size == null
                    ? io.github.ryukadev.taczspray.client.ShapeMesh.count(shape.cubes(), shape.unitsPerPixel(), 1, 1)
                    : io.github.ryukadev.taczspray.client.ShapeMesh.count(shape.cubes(), shape.unitsPerPixel(),
                    size[0], size[1]);
            out.add(shape.name() + ": cut where the frames of " + shape.texture() + " end, at \"scale\" "
                    + shape.scale() + ", its faces come to " + own + " pieces" + (sum == 0 ? ""
                    : ", and those of the shapes before it to " + sum) + "; the shapes together are drawn in at most "
                    + io.github.ryukadev.taczspray.client.ShapeMesh.MAX_QUADS + " pieces. Make \"scale\" larger, or "
                    + "the cubes smaller");
        }
        return out;
    }

    /**
     * {@code lit.png}, how some of the paint looks lit: the painting's size, see-through wherever the paint looks as
     * painted.
     *
     * @return its pixels, ARGB; null when there is no such file
     */
    @Nullable
    public static int[] readLit(Path png, int width, int height) throws IOException {
        if (!Files.isRegularFile(png)) {
            return null;
        }
        if (Files.size(png) > MAX_PICTURE_FILE) {
            throw new IllegalArgumentException(LIT + " is over " + (MAX_PICTURE_FILE >> 20) + " MB");
        }
        BufferedImage image = Images.read(png, (w, h) -> {
            if (w != width || h != height) {
                throw new IllegalArgumentException(LIT + " is " + w + "x" + h + "; it goes pixel for pixel with "
                        + PAINT + ", which is " + width + "x" + height);
            }
        });
        if (!image.getColorModel().hasAlpha()) {
            throw new IllegalArgumentException(LIT + " has no see-through pixels: it is to hold only the pixels that "
                    + "look otherwise when lit");
        }
        return Images.argb(image);
    }

    /**
     * {@code far.png} as a picture for the low-detail model of the gun {@code finish.json} names, with
     * {@code far_wear.png} and {@code far_under.png} beside it when they are there: the low-detail model's texture's
     * size, or 2 or 4 times it.
     */
    static Picture readFar(Path png, JsonObject json, @Nullable Layouts layouts) throws IOException {
        String layout = layoutHere(json, layouts);
        int[] texture = layouts.farSize(layout);
        if (texture == null) {
            throw new IllegalArgumentException(FAR + ": " + json.get("gun").getAsString() + " has no low-detail "
                    + "model to paint; take the file out");
        }
        if (Files.size(png) > MAX_PICTURE_FILE) {
            throw new IllegalArgumentException(FAR + " is over " + (MAX_PICTURE_FILE >> 20) + " MB");
        }
        BufferedImage image;
        try {
            image = Images.read(png, (w, h) -> {
                Picture.checkSize(w, h);
                Picture.times(w, h, texture[0], texture[1]);
            });
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(FAR + " (the low-detail model's): " + e.getMessage());
        }
        if (!image.getColorModel().hasAlpha()) {
            throw new IllegalArgumentException(FAR + " has no see-through pixels: it is to hold only the paint");
        }
        int w = image.getWidth();
        int h = image.getHeight();
        int[] argb = Images.argb(image);
        byte[] readiness = null;
        Path wear = png.resolveSibling(FAR_WEAR);
        if (Files.isRegularFile(wear)) {
            BufferedImage marks = readMarks(wear, FAR_WEAR,
                    (mw, mh) -> Picture.checkMarks("the far wear picture", mw, mh, w, h));
            readiness = Picture.readiness(Images.argb(marks), marks.getWidth(), w, h);
        }
        boolean any = false;
        for (int i = 0; i < argb.length && !any; i++) {
            any = argb[i] >>> 24 != 0;
        }
        if (!any) {
            throw new IllegalArgumentException(FAR + " has no paint on it; take the file out to have the painting "
                    + "carried over to the low-detail model");
        }
        // without marks of its own it wears by the gun's, which are not known here: all of its second layer is kept
        return Picture.of(layout, w, h, argb, readiness, null, null, null, null,
                readUnder(png.resolveSibling(FAR_UNDER), w, h)).onPaper(paper(json).far());
    }

    /**
     * {@code under.png} beside a painting, or {@code far_under.png} beside a far model's, when there is one: its
     * second layer. It holds only what was painted, and is see-through where the gun is to show as it is. It may be
     * drawn as finely as marks may ({@link Picture#checkMarks}).
     *
     * @return its colour at each of the painting's pixels; null when there is no such file
     */
    @Nullable
    static int[] readUnder(Path png, int width, int height) throws IOException {
        if (!Files.isRegularFile(png)) {
            return null;
        }
        String name = png.getFileName().toString();
        BufferedImage image = readMarks(png, name, (w, h) -> Picture.checkMarks("it", w, h, width, height));
        if (!image.getColorModel().hasAlpha()) {
            throw new IllegalArgumentException(name + " has no see-through pixels: it is to hold only the second "
                    + "layer, not the gun's whole texture (/taczpaint writes it from the texture that is painted on)");
        }
        return Picture.under(name, Images.argb(image), image.getWidth(), width, height);
    }

    /** A picture of marks beside a painting, refused by its header before any of it is decoded. */
    private static BufferedImage readMarks(Path png, String name, Images.SizeCheck fits) throws IOException {
        if (Files.size(png) > MAX_PICTURE_FILE) {
            throw new IllegalArgumentException(name + " is over " + (MAX_PICTURE_FILE >> 20) + " MB");
        }
        return Images.read(png, (w, h) -> {
            try {
                Picture.checkSize(w, h);
                fits.check(w, h);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(name + ": " + e.getMessage());
            }
        });
    }

    /**
     * The layout a painted finish's {@code finish.json} names, once the installed TaCZ is found to lay that gun's
     * texture out the same way ({@link Layouts#offers}): the layout is the one here, or a default gun pack's gun of the
     * layout here is laid out as the picture is drawn on. Only the near model is looked at here, and only as the
     * default gun packs lay it out: each client goes on to judge its own models, and drops the far model's picture
     * where that does not fit.
     */
    private static String layoutHere(JsonObject json, @Nullable Layouts layouts) {
        if (layouts == null) {
            throw new IllegalArgumentException("painted finishes are left out: the mod's list of layouts did not read");
        }
        if (!json.has("gun") || !json.has("layout")) {
            throw new IllegalArgumentException("a painted finish (paint.png) needs \"gun\" and \"layout\" in "
                    + "finish.json; /taczpaint writes both");
        }
        String gun = json.get("gun").getAsString();
        String layout = json.get("layout").getAsString();
        String here = layouts.of(gun);
        if (here == null) {
            throw new IllegalArgumentException("this mod has no finishes for " + gun + " on TaCZ " + layouts.tacz()
                    + ", so nowhere to paint it");
        }
        String near = paper(json).near();
        boolean fits;
        try {
            fits = layouts.offers(layout, near, here);
        } catch (IOException e) {
            throw new IllegalArgumentException("\"layout\": " + e.getMessage());
        }
        if (!fits) {
            Set<String> made = layouts.familiesOf(gun, layout);
            throw new IllegalArgumentException("paint.png was painted for " + gun + " as "
                    + (made.isEmpty() ? "another TaCZ release" : "TaCZ " + String.join(", ", made)) + " lays its "
                    + "texture out (" + layout + "); TaCZ " + layouts.tacz() + " lays it out differently (" + here
                    + ")" + (near == null ? "" : ", and not as the gun its \"paper\" says it was painted on")
                    + ", so it has to be painted again on this one");
        }
        return layout;
    }

    /**
     * {@code wear.png} beside a painting, when there is one: where its painter marked that the paint comes off a worn
     * gun ({@link Picture#readiness}). Without it the paint comes off nowhere.
     */
    @Nullable
    static byte[] readWear(Path png, int width, int height) throws IOException {
        if (!Files.isRegularFile(png)) {
            return null;
        }
        BufferedImage marks = readMarks(png, WEAR, (w, h) -> Picture.checkMarks(w, h, width, height));
        return Picture.readiness(Images.argb(marks), marks.getWidth(), width, height);
    }

    /**
     * A small square of a picture, to show where a pattern's tile is shown: the painted part divided into
     * {@value #SWATCH} cells a side, each the average of its paint, a cell with none the average of all of it. A
     * picture with no paint at all (one that only makes the gun see-through) gives a plain grey.
     *
     * @return {@code 0xRRGGBB} row by row
     */
    public static int[] swatch(int[] argb, int width) {
        int height = argb.length / width;
        int x0 = width;
        int y0 = height;
        int x1 = -1;
        int y1 = -1;
        for (int i = 0; i < argb.length; i++) {
            if (argb[i] >>> 24 != 0) {
                x0 = Math.min(x0, i % width);
                x1 = Math.max(x1, i % width);
                y0 = Math.min(y0, i / width);
                y1 = Math.max(y1, i / width);
            }
        }
        long[][] sum = new long[SWATCH * SWATCH + 1][4];
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                int c = argb[y * width + x];
                if (c >>> 24 == 0) {
                    continue;
                }
                int cell = (int) ((long) (y - y0) * SWATCH / (y1 - y0 + 1)) * SWATCH
                        + (int) ((long) (x - x0) * SWATCH / (x1 - x0 + 1));
                for (long[] s : new long[][]{sum[cell], sum[SWATCH * SWATCH]}) {
                    s[0] += (c >> 16) & 0xFF;
                    s[1] += (c >> 8) & 0xFF;
                    s[2] += c & 0xFF;
                    s[3]++;
                }
            }
        }
        int[] rgb = new int[SWATCH * SWATCH];
        long[] all = sum[SWATCH * SWATCH];
        for (int i = 0; i < rgb.length; i++) {
            long[] s = sum[i][3] > 0 ? sum[i] : all;
            rgb[i] = s[3] == 0 ? NO_PAINT : (int) (s[0] / s[3]) << 16 | (int) (s[1] / s[3]) << 8 | (int) (s[2] / s[3]);
        }
        return rgb;
    }

    private static Optional<CustomFinish> read(Path folder, @Nullable Layouts layouts) {
        try {
            return Optional.of(readFolder(folder, layouts));
        } catch (Exception e) {
            ModLog.LOG.error("Custom finish {} left out: {}", folder, FinishReport.reason(e, "finish.json"));
            return Optional.empty();
        }
    }

    /**
     * The finish in one folder, named {@code custom_<the folder's name>}.
     *
     * @throws Exception when it does not read, saying why in words an owner can act on
     */
    static CustomFinish readFolder(Path folder, @Nullable Layouts layouts) throws Exception {
        JsonObject json;
        try (Reader in = Files.newBufferedReader(folder.resolve("finish.json"), StandardCharsets.UTF_8)) {
            json = FinishReport.top(JsonParser.parseReader(in), "finish.json");
        }
        // said before anything is refused: a field spelt wrongly is often why the rest does not read
        List<String> unread = FinishReport.unknownFields(json);
        if (!unread.isEmpty()) {
            ModLog.LOG.warn("Custom finish {}: finish.json: {}", folder, String.join("; ", unread));
        }
        Path paint = folder.resolve(PAINT);
        Path pattern = folder.resolve("pattern.png");
        // a finish for one gun says so: it is painted by hand, or only makes that gun see-through
        boolean painted = Files.isRegularFile(paint) || json.has("gun");
        List<Tiling.Written> tiles = painted && json.has("tiles") ? Tiling.parseAll(json.get("tiles"), RESERVED)
                : List.of();
        List<Shape.Written> shapes = painted && json.has("shapes") ? Shape.parseAll(json.get("shapes"), RESERVED)
                : List.of();
        Picture picture = painted ? readPicture(paint, json, layouts, tiles) : null;
        Tiling.Folder tileFiles = picture == null ? null
                : readTiles(folder, tiles, picture.width() / layouts.size(picture.layout())[0]);
        // a group made in the model that finish.json does not list is not drawn, nor read: said, never refused
        ShapeModel.Read model = picture == null ? ShapeModel.Read.NONE : readGroups(folder, shapes);
        for (String group : model.others()) {
            ModLog.LOG.warn("Custom finish {}: {} has the group {}, which \"shapes\" in finish.json does not list; it "
                    + "is not drawn", folder, ShapeModel.FILE, group);
        }
        Shape.Folder shapeFiles = picture == null ? null : readShapes(folder, shapes, tiles, tileFiles, model);
        Path farPaint = folder.resolve(FAR);
        Picture far = painted && Files.isRegularFile(farPaint) ? readFar(farPaint, json, layouts) : null;
        // a file that looks meant but does nothing is said, not passed over; the finish loads all the same
        if (!painted) {
            for (String file : new String[]{GLASS, FAR, FAR_WEAR, FAR_UNDER, WEAR, UNDER, ShapeModel.FILE}) {
                if (Files.exists(folder.resolve(file))) {
                    ModLog.LOG.warn("Custom finish {}: {} is not used, this being a pattern (pattern.png) and "
                            + "not a finish painted for one gun", folder, file);
                }
            }
        } else {
            for (String file : far == null ? new String[]{FAR_WEAR, FAR_UNDER} : new String[0]) {
                if (Files.exists(folder.resolve(file))) {
                    ModLog.LOG.warn("Custom finish {}: {} is not used, there being no {} for it to go with", folder,
                            file, FAR);
                }
            }
            if (!picture.under() && Files.exists(folder.resolve(UNDER))) {
                ModLog.LOG.warn("Custom finish {}: {} shows nowhere: it shows only where {} marks that the paint comes "
                        + "off, and not on glass", folder, UNDER, WEAR);
            }
            if (far != null && !far.under() && Files.exists(folder.resolve(FAR_UNDER))) {
                ModLog.LOG.warn("Custom finish {}: {} shows nowhere: it shows only where the paint of {} comes off",
                        folder, FAR_UNDER, FAR);
            }
        }
        int[][] tile;
        if (picture != null) {
            // what stands for it where its gun cannot be drawn; where finishes are drawn from it is shown by its
            // icon, or by the gun itself
            tile = new int[][]{{SWATCH}, swatch(picture.argb(), picture.width())};
            if (Files.exists(pattern)) {
                ModLog.LOG.warn("Custom finish {}: pattern.png is not used, this being a finish painted for one "
                        + "gun; the picture it is shown by is {} or {}", folder, Icon.PNG, Icon.GIF);
            }
        } else if (Files.isRegularFile(pattern)) {
            tile = readPattern(pattern);
        } else {
            throw new IllegalArgumentException("no pattern.png (a pattern) and no paint.png (a painted finish)");
        }
        CustomFinish read = parse(folder.getFileName().toString(), json, tile[0][0], tile[1], picture, far,
                Icon.read(folder), tileFiles, shapeFiles);
        // a shape a client will not draw for want of room is said; the finish loads all the same. Only its own
        // pictures' frames are known here, not the game's textures'
        for (String crowded : crowded(read.look().shapes(),
                s -> s.strip() == null ? null : new int[]{s.strip().width(), s.strip().height()})) {
            ModLog.LOG.warn("Custom finish {}: a shape is not drawn: {}", folder, crowded);
        }
        return read;
    }
}
