package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A server owner's own finish, from {@code config/taczspray/finishes/<folder>/}: {@code finish.json} with either
 * {@code pattern.png}, a tile laid over the guns that have our finishes, where ours of the same cover are; or
 * {@code paint.png}, a {@link Picture} painted by hand for one gun.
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
        if (picture != null) {
            for (String key : new String[]{"cover", "projection", "pixel", "guns"}) {
                if (json.has(key)) {
                    throw new IllegalArgumentException("\"" + key + "\" is for a pattern (pattern.png); a painted "
                            + "finish (paint.png) goes on its one \"gun\", where it was painted: take it out");
                }
            }
            if (!json.has("gun") || !json.get("gun").getAsString().matches(GUN_ID)) {
                throw new IllegalArgumentException("a painted finish needs \"gun\", the TaCZ gun it was painted "
                        + "for, like \"tacz:ak47\"");
            }
        } else if (json.has("gun") || json.has("layout")) {
            throw new IllegalArgumentException("\"gun\" and \"layout\" are for a painted finish, but there is no "
                    + "paint.png");
        }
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
        double wearMin = 0;
        double wearMax = 1;
        if (json.has("wear")) {
            JsonArray w = json.getAsJsonArray("wear");
            if (w.size() != 2) {
                throw new IllegalArgumentException("\"wear\" is [least, most]");
            }
            wearMin = w.get(0).getAsDouble();
            wearMax = w.get(1).getAsDouble();
        }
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
        CustomLook look = new CustomLook(CustomLook.PREFIX + folder, Series.names(json.get("name")),
                cover.equals("full"), projection.equals("side"),
                json.has("pixel") ? json.get("pixel").getAsDouble() : CustomLook.DEFAULT_PIXEL, anim, material, size,
                rgb, picture);
        if (picture != null) {
            guns = Set.of(json.get("gun").getAsString());
        }
        return new CustomFinish(look, json.get("grade").getAsInt(), wearMin, wearMax, guns,
                !json.has("plain_cans") || json.get("plain_cans").getAsBoolean());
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
            Picture picture = f.get().look().picture();
            if (picture != null) {
                if (pictures + picture.packed().length > MAX_PICTURES) {
                    ModLog.LOG.error("Custom finish {} left out: with it the painted finishes would be over {} MB "
                            + "to send to every player", folder, MAX_PICTURES >> 20);
                    continue;
                }
                pictures += picture.packed().length;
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

    /** Says whether an image of this width and height may be decoded; throws when it may not. */
    private interface SizeCheck {
        void check(int width, int height);
    }

    /** The image, its size checked from its header before any pixel is decoded (a small file can claim a huge one). */
    private static BufferedImage readImage(Path png, SizeCheck size) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(png.toFile())) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                throw new IllegalArgumentException(png.getFileName() + " is not a PNG image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                size.check(reader.getWidth(0), reader.getHeight(0));
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    /** {@code pattern.png}: {its side, its pixels as {@code 0xRRGGBB} row by row}. */
    private static int[][] readPattern(Path png) throws IOException {
        if (Files.size(png) > MAX_FILE) {
            throw new IllegalArgumentException("pattern.png is over 1 MB");
        }
        BufferedImage image = readImage(png, (w, h) -> {
            if (w != h || w < CustomLook.MIN_SIZE || w > CustomLook.MAX_SIZE) {
                throw new IllegalArgumentException("pattern.png is " + w + "x" + h + "; it must be square, "
                        + CustomLook.MIN_SIZE + " to " + CustomLook.MAX_SIZE + " pixels");
            }
        });
        int size = image.getWidth();
        int[] rgb = image.getRGB(0, 0, size, size, null, 0, size);
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] &= 0xFFFFFF;
        }
        return new int[][]{{size}, rgb};
    }

    /**
     * {@code paint.png} as a picture for the gun and layout {@code finish.json} names, once the installed TaCZ is
     * found to lay that gun's texture out the same way and the image to be that texture's size, or 2 or 4 times it.
     */
    static Picture readPicture(Path png, JsonObject json, @Nullable Layouts layouts) throws IOException {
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
        if (Files.size(png) > MAX_PICTURE_FILE) {
            throw new IllegalArgumentException("paint.png is over " + (MAX_PICTURE_FILE >> 20) + " MB");
        }
        int[] texture = layouts.size(layout);
        BufferedImage image = readImage(png, (w, h) -> {
            Picture.checkSize(w, h);
            Picture.times(w, h, texture[0], texture[1]);
        });
        if (!image.getColorModel().hasAlpha()) {
            throw new IllegalArgumentException("paint.png has no see-through pixels: it is to hold only the paint, "
                    + "not the gun's whole texture (/taczpaint writes it from the texture you paint on)");
        }
        int w = image.getWidth();
        int h = image.getHeight();
        return Picture.of(layout, w, h, image.getRGB(0, 0, w, h, null, 0, w));
    }

    /**
     * A small square of a picture, to show where a pattern's tile is shown: the painted part divided into
     * {@value #SWATCH} cells a side, each the average of its paint, a cell with none the average of all of it.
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
            rgb[i] = s[3] == 0 ? 0 : (int) (s[0] / s[3]) << 16 | (int) (s[1] / s[3]) << 8 | (int) (s[2] / s[3]);
        }
        return rgb;
    }

    private static Optional<CustomFinish> read(Path folder, @Nullable Layouts layouts) {
        try {
            JsonObject json;
            try (Reader in = Files.newBufferedReader(folder.resolve("finish.json"), StandardCharsets.UTF_8)) {
                json = JsonParser.parseReader(in).getAsJsonObject();
            }
            Path paint = folder.resolve("paint.png");
            Path pattern = folder.resolve("pattern.png");
            Picture picture = Files.isRegularFile(paint) ? readPicture(paint, json, layouts) : null;
            int[][] tile;
            if (Files.isRegularFile(pattern)) {
                // beside a painted picture, the pattern is only what the reveal shows for it
                tile = readPattern(pattern);
            } else if (picture != null) {
                tile = new int[][]{{SWATCH}, swatch(picture.argb(), picture.width())};
            } else {
                throw new IllegalArgumentException("no pattern.png (a pattern) and no paint.png (a painted finish)");
            }
            return Optional.of(parse(folder.getFileName().toString(), json, tile[0][0], tile[1], picture));
        } catch (Exception e) {
            ModLog.LOG.error("Custom finish {} left out: {}", folder, e.getMessage() != null ? e.getMessage() : e);
            return Optional.empty();
        }
    }
}
