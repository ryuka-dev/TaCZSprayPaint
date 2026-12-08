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
 * {@code wear.png} (where the paint comes off) and {@code glass.png} (where the gun is glass, or not drawn) beside
 * it, and {@code far.png} with {@code far_wear.png} for the gun's low-detail model.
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
        } else if (json.has("gun") || json.has("layout")) {
            throw new IllegalArgumentException("\"gun\" and \"layout\" are for a painted finish, but there is no "
                    + PAINT + " and no " + GLASS);
        } else if (json.has("inside")) {
            throw new IllegalArgumentException("\"inside\" is for a finish painted for one gun (" + PAINT
                    + "), which knows where the inside of that gun is");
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
                    m.has("metal") && m.get("metal").getAsBoolean());
        }
        Reactions reactions = Reactions.parse(json);
        if (picture == null && reactions.usesLit()) {
            throw new IllegalArgumentException("\"lit\" is for a finish painted for one gun (" + PAINT + "), which "
                    + "may have " + LIT + " beside it");
        }
        CustomLook look = new CustomLook(CustomLook.PREFIX + folder, Series.names(json.get("name")),
                cover.equals("full"), projection.equals("side"),
                json.has("pixel") ? json.get("pixel").getAsDouble() : CustomLook.DEFAULT_PIXEL, anim, material, size,
                rgb, picture, far, inside, glass, reactions, icon);
        look.checkLit();
        if (picture != null) {
            guns = Set.of(json.get("gun").getAsString());
        }
        return new CustomFinish(look, json.get("grade").getAsInt(), wearMin, wearMax, guns,
                !json.has("plain_cans") || json.get("plain_cans").getAsBoolean());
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

    /** How many bytes of pictures a finish is to send: its picture's and its far picture's, packed. */
    public static long packed(CustomLook look) {
        return (look.picture() == null ? 0 : look.picture().packed().length)
                + (look.far() == null ? 0 : look.far().packed().length)
                + (look.icon() == null ? 0 : look.icon().bytes());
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
     * with {@code wear.png} and {@code glass.png} beside it, when they are there. A finish may be {@code glass.png}
     * alone: one that paints nothing and only makes the gun see-through.
     *
     * @param png where {@code paint.png} is, or would be
     */
    static Picture readPicture(Path png, JsonObject json, @Nullable Layouts layouts) throws IOException {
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
            return Picture.of(layout, w, h, new int[w * h], null, Picture.see(Images.argb(marks), w, w, h));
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
                    + "not the gun's whole texture (/taczpaint writes it from the texture you paint on)");
        }
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] see = null;
        if (Files.isRegularFile(glass)) {
            BufferedImage marks = readMarks(glass, GLASS,
                    (mw, mh) -> Picture.checkMarks("the glass picture", mw, mh, w, h));
            see = Picture.see(Images.argb(marks), marks.getWidth(), w, h);
        }
        return Picture.of(layout, w, h, Images.argb(image), readWear(png.resolveSibling(WEAR), w, h), see,
                readLit(png.resolveSibling(LIT), w, h));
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
     * {@code far_wear.png} beside it when it is there: the low-detail model's texture's size, or 2 or 4 times it.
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
        return Picture.of(layout, w, h, argb, readiness);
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
     * texture out the same way.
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
        if (!here.equals(layout)) {
            Set<String> made = layouts.familiesOf(gun, layout);
            throw new IllegalArgumentException("paint.png was painted for " + gun + " as "
                    + (made.isEmpty() ? "another TaCZ release" : "TaCZ " + String.join(", ", made)) + " lays its "
                    + "texture out (" + layout + "); TaCZ " + layouts.tacz() + " lays it out differently (" + here
                    + "), so it has to be painted again on this one");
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
        Picture picture = painted ? readPicture(paint, json, layouts) : null;
        Path farPaint = folder.resolve(FAR);
        Picture far = painted && Files.isRegularFile(farPaint) ? readFar(farPaint, json, layouts) : null;
        // a file that looks meant but does nothing is said, not passed over; the finish loads all the same
        if (!painted) {
            for (String file : new String[]{GLASS, FAR, FAR_WEAR, WEAR}) {
                if (Files.exists(folder.resolve(file))) {
                    ModLog.LOG.warn("Custom finish {}: {} is not used, this being a pattern (pattern.png) and "
                            + "not a finish painted for one gun", folder, file);
                }
            }
        } else if (far == null && Files.exists(folder.resolve(FAR_WEAR))) {
            ModLog.LOG.warn("Custom finish {}: {} is not used, there being no {} for it to go with", folder,
                    FAR_WEAR, FAR);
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
        return parse(folder.getFileName().toString(), json, tile[0][0], tile[1], picture, far, Icon.read(folder));
    }
}
