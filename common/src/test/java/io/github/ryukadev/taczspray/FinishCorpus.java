package io.github.ryukadev.taczspray;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Server owners' finishes made to order, for the tests and for measuring: folders as {@code config/taczspray/finishes/}
 * holds them ({@code <name>/finish.json} and its pictures), which between them give every field a {@code finish.json}
 * may have, every file a finish's folder may hold, and every pair of values of any two of their features.
 *
 * <p>Two tables of features, one for patterns and one for finishes painted for one gun, each feature with the values
 * it is made with; any two values of any two features of a table are in at least one finish together, where they can
 * be at all ({@link Pairwise}). The pictures are stripes, blocks and a patch of noise drawn here; the items and the
 * game's textures are the game's own. A painted finish is for one of a few of the mod's layouts, chosen by rule: the
 * two of the largest textures, the one of the smallest, and three more by the seed.
 *
 * <p>The finishes are put in batches, folders of at most {@value CustomFinish#MAX} finishes whose pictures pack to at
 * most {@link CustomFinish#MAX_PICTURES}, as the mod packs them: each batch is one server's folder. The same seed
 * makes the same files, as far as what they hold goes: the same {@code finish.json} text and pictures that decode to
 * the same pixels (the image files' bytes are the JDK's to write, and may differ between JDKs). A list of what each
 * finish was made with, {@value #MANIFEST}, is written beside the batches.
 *
 * <p>{@code ./gradlew :common:finishCorpus -PfinishOut=<empty folder> -PfinishSeed=<n> -PfinishTacz=<1.2.0>}
 */
final class FinishCorpus {
    static final String MANIFEST = "corpus.tsv";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int[] PALETTE = {0xFF7A1F2B, 0xFF2B5D8A, 0xFF3F7A3A, 0xFFC9A13B, 0xFF5B3A7A, 0xFF8A8A8A};
    /** How a lit picture lights the paint: a colour no stripe has. */
    private static final int LIT = 0xFFFFE080;
    private static final String SHAPES_FILE = ShapeModel.FILE;
    /** A painting wider and taller than this has its pictures of glass and of tiles drawn half as finely. */
    private static final int COARSE = 512;

    private FinishCorpus() {
    }

    /**
     * One finish to make.
     *
     * @param folder its folder's name, which is its name in the game after {@code custom_}
     * @param axes   the value of each feature it is made with, in the order of its table
     */
    record Case(String folder, boolean painted, Map<String, String> axes) {
        String get(String axis) {
            return axes.get(axis);
        }

        boolean is(String axis, String value) {
            return value.equals(axes.get(axis));
        }
    }

    /** One finish made: the batch it is in, and what it was made with. */
    record Made(String batch, Case made) {
    }

    /**
     * What the finishes are to be: the two tables of features and the finishes that cover them.
     *
     * @param layered painted finishes with a second layer, in no table of pairs: added to it, they would have made all
     *                the others anew, and what they are drawn as could not be compared with what it was
     * @param layouts the layouts painted finishes are made for, each with the gun it is the layout of
     */
    record Plan(Pairwise patterns, Pairwise paintings, List<Case> cases, List<Case> layered,
                Map<String, String> layouts) {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException("FinishCorpus <empty folder> <seed> <TaCZ version, 1.2.0>");
        }
        Path out = Path.of(args[0]).toAbsolutePath();
        List<Made> made = write(out, Long.parseLong(args[1]), args[2]);
        long batches = made.stream().map(Made::batch).distinct().count();
        System.out.println(made.size() + " finishes in " + batches + " batches written to " + out);
    }

    /**
     * Makes the finishes for a TaCZ release into a folder, which must be empty or not there yet.
     *
     * @param tacz the TaCZ version the painted finishes are made for ("1.2.0"), as {@link Layouts#load}
     * @return each finish made, in the order made
     */
    static List<Made> write(Path out, long seed, String tacz) throws IOException {
        if (Files.isDirectory(out)) {
            try (Stream<Path> in = Files.list(out)) {
                if (in.findAny().isPresent()) {
                    throw new IOException(out + " is not empty: the finishes are made into an empty folder");
                }
            }
        }
        Files.createDirectories(out);
        Layouts layouts = Layouts.load(tacz);
        Plan plan = plan(seed, layouts);
        List<Made> made = new ArrayList<>();
        int batch = 1;
        int inBatch = 0;
        long packed = 0;
        List<Case> all = new ArrayList<>(plan.cases());
        all.addAll(plan.layered());
        for (Case c : all) {
            Path dir = out.resolve(batchName(batch));
            Path folder = dir.resolve(c.folder());
            make(folder, c, plan.layouts(), layouts, seed);
            long size = packedSize(folder, layouts);
            if (c == plan.layered().get(0) || inBatch == CustomFinish.MAX || packed + size > CustomFinish.MAX_PICTURES) {
                batch++;
                inBatch = 0;
                packed = 0;
                Path next = out.resolve(batchName(batch));
                Files.createDirectories(next);
                Files.move(folder, next.resolve(c.folder()));
            }
            inBatch++;
            packed += size;
            made.add(new Made(batchName(batch), c));
        }
        StringBuilder manifest = new StringBuilder("batch\tfolder\tkind\tfeatures\n");
        for (Made m : made) {
            List<String> axes = new ArrayList<>();
            m.made().axes().forEach((k, v) -> axes.add(k + "=" + v));
            manifest.append(m.batch()).append('\t').append(m.made().folder()).append('\t')
                    .append(m.made().painted() ? "painted" : "pattern").append('\t')
                    .append(String.join(" ", axes)).append('\n');
        }
        Files.writeString(out.resolve(MANIFEST), manifest.toString(), StandardCharsets.UTF_8);
        return made;
    }

    private static String batchName(int batch) {
        return String.format("batch_%02d", batch);
    }

    /** How many bytes a finish's pictures pack to, as the mod reads its folder. */
    private static long packedSize(Path folder, Layouts layouts) throws IOException {
        try {
            return CustomFinish.packed(CustomFinish.readFolder(folder, layouts).look());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("the corpus made a finish that does not read, " + folder + ": "
                    + FinishReport.reason(e, "finish.json"), e);
        }
    }

    // ---- the features ----

    /** The features of a pattern, each with its values; the first is one any finish may have. */
    private static Map<String, List<String>> patternAxes() {
        Map<String, List<String>> axes = new LinkedHashMap<>();
        axes.put("size", List.of("32", "8", "128"));
        axes.put("cover", List.of("absent", "shell", "full"));
        axes.put("projection", List.of("absent", "box", "side"));
        axes.put("pixel", List.of("absent", "least", "default", "most"));
        axes.put("glass", List.of("absent", "solid", "least", "half", "most"));
        axes.put("anim", List.of("none", "flow", "pulse", "hue", "sweep", "all"));
        axes.put("material", List.of("none", "matte", "metal"));
        axes.put("on_inspect", List.of("none", "light"));
        axes.put("plain_cans", List.of("absent", "yes", "no"));
        axes.put("guns", List.of("absent", "one", "several"));
        axes.put("wear", List.of("absent", "low", "high"));
        axes.put("icon", List.of("none", "png", "gif"));
        axes.put("grade", List.of("1", "2", "3", "4", "5"));
        axes.put("name", List.of("absent", "text", "languages"));
        return axes;
    }

    /** The features of a finish painted for one gun. */
    private static Map<String, List<String>> paintedAxes(List<String> layouts) {
        Map<String, List<String>> axes = new LinkedHashMap<>();
        axes.put("layout", layouts);
        axes.put("scale", List.of("1", "2", "4"));
        axes.put("glass", List.of("none", "glass", "omit", "mixed", "only"));
        axes.put("wear_marks", List.of("none", "same", "coarse"));
        axes.put("lit", List.of("none", "picture", "half", "full"));
        axes.put("far", List.of("none", "far", "far_wear"));
        axes.put("tiles", List.of("none", "game", "own", "four"));
        axes.put("inside", List.of("none", "one", "four", "seated"));
        axes.put("shapes", List.of("none", "one", "many"));
        axes.put("on_inspect", List.of("none", "light", "item", "lit", "all"));
        axes.put("material", List.of("none", "matte", "metal"));
        axes.put("anim", List.of("none", "pulse", "hue", "sweep", "three"));
        axes.put("icon", List.of("none", "png", "gif"));
        axes.put("grade", List.of("1", "2", "3", "4", "5"));
        axes.put("wear", List.of("absent", "low", "high"));
        axes.put("name", List.of("absent", "text", "languages"));
        return axes;
    }

    /**
     * What may go together in a painted finish, asked of features some of which have no value yet: only what those
     * that have one rule out is ruled out.
     */
    private static Predicate<Map<String, String>> paintedRule(Map<String, int[]> sizes, Map<String, int[]> farSizes) {
        return m -> {
            String layout = m.get("layout");
            String scale = m.get("scale");
            if (layout != null && scale != null) {
                int[] size = sizes.get(layout);
                int k = Integer.parseInt(scale);
                if (size[0] * k > Picture.MAX_SIDE || size[1] * k > Picture.MAX_SIDE) {
                    return false;
                }
            }
            if (layout != null && farSizes.get(layout) == null && !"none".equals(m.getOrDefault("far", "none"))) {
                return false;
            }
            // only glass.png: nothing painted for a lit picture, wear or tiles to be on
            if ("only".equals(m.get("glass")) && (!"none".equals(m.getOrDefault("lit", "none"))
                    || !"none".equals(m.getOrDefault("tiles", "none"))
                    || !"none".equals(m.getOrDefault("wear_marks", "none")))) {
                return false;
            }
            String inspect = m.get("on_inspect");
            if (("item".equals(inspect) || "all".equals(inspect)) && "none".equals(m.get("inside"))) {
                return false;
            }
            return !("lit".equals(inspect) || "all".equals(inspect)) || !"none".equals(m.get("lit"));
        };
    }

    /** The finishes a seed makes for these layouts, before anything is written. */
    static Plan plan(long seed, Layouts layouts) throws IOException {
        SplittableRandom root = new SplittableRandom(seed);
        SplittableRandom pick = root.split();
        SplittableRandom ties = root.split();
        Map<String, String> gunOf = new LinkedHashMap<>();
        layouts.guns().forEach((gun, layout) -> gunOf.putIfAbsent(layout, gun));
        Map<String, int[]> sizes = new LinkedHashMap<>();
        Map<String, int[]> farSizes = new LinkedHashMap<>();
        for (String layout : gunOf.keySet()) {
            sizes.put(layout, layouts.size(layout));
            farSizes.put(layout, layouts.farSize(layout));
        }
        List<String> bySize = new ArrayList<>(gunOf.keySet());
        bySize.sort(Comparator.comparingLong((String l) -> -(long) sizes.get(l)[0] * sizes.get(l)[1])
                .thenComparing(Comparator.naturalOrder()));
        List<String> chosen = new ArrayList<>(bySize.subList(0, Math.min(2, bySize.size())));
        String smallest = bySize.get(bySize.size() - 1);
        if (!chosen.contains(smallest)) {
            chosen.add(smallest);
        }
        List<String> rest = new ArrayList<>(bySize);
        rest.removeAll(chosen);
        for (int i = 0; i < 3 && !rest.isEmpty(); i++) {
            chosen.add(rest.remove(pick.nextInt(rest.size())));
        }
        Map<String, String> chosenGuns = new LinkedHashMap<>();
        for (String layout : chosen) {
            chosenGuns.put(layout, gunOf.get(layout));
        }
        Pairwise patterns = new Pairwise(patternAxes(), m -> true);
        Pairwise paintings = new Pairwise(paintedAxes(chosen), paintedRule(sizes, farSizes));
        List<Case> cases = new ArrayList<>();
        List<Map<String, String>> rows = patterns.cover(ties);
        for (int i = 0; i < rows.size(); i++) {
            cases.add(new Case(String.format("pattern_%03d", i), false, rows.get(i)));
        }
        rows = paintings.cover(ties);
        for (int i = 0; i < rows.size(); i++) {
            cases.add(new Case(String.format("painted_%03d", i), true, rows.get(i)));
        }
        List<String> roomy = chosen.stream().filter(l -> farSizes.get(l) != null
                && Math.max(sizes.get(l)[0], sizes.get(l)[1]) * 2 <= Picture.MAX_SIDE).toList();
        return new Plan(patterns, paintings, List.copyOf(cases), layered(roomy), chosenGuns);
    }

    /** Where the marks and the second layer of the gun and of its far model come from, each way there is. */
    private static List<Case> layered(List<String> layouts) {
        String[][] made = {
                {"wear_marks=same", "under=near", "glass=mixed", "tiles=own", "lit=full", "material=metal"},
                {"wear_marks=coarse", "under=coarse", "scale=2", "shapes=one", "anim=three"},
                {"wear_marks=same", "under=near", "far=far", "tiles=game", "material=matte"},
                {"wear_marks=same", "under=both", "far=far", "scale=2", "material=metal"},
                {"wear_marks=coarse", "under=both", "far=far_wear", "inside=one"},
                {"wear_marks=same", "under=near", "far=far_wear", "glass=glass"},
                {"wear_marks=same", "under=far", "far=far_wear"},
                {"wear_marks=same", "under=far", "far=far", "wear=high"}};
        List<Case> out = new ArrayList<>();
        for (int i = 0; i < made.length; i++) {
            Map<String, String> axes = new LinkedHashMap<>();
            paintedAxes(layouts).forEach((axis, values) -> axes.put(axis, values.get(0)));
            axes.put("layout", layouts.get(i % layouts.size()));
            for (String one : made[i]) {
                axes.put(one.substring(0, one.indexOf('=')), one.substring(one.indexOf('=') + 1));
            }
            out.add(new Case(String.format("under_%03d", i), true, axes));
        }
        return List.copyOf(out);
    }

    // ---- making a finish's folder ----

    private static void make(Path folder, Case c, Map<String, String> guns, Layouts layouts, long seed)
            throws IOException {
        Files.createDirectories(folder);
        // the noise is the seed's and the finish's, whichever other finishes there are
        SplittableRandom noise = new SplittableRandom(seed * 31 + c.folder().hashCode());
        JsonObject json = new JsonObject();
        json.addProperty("v", 1);
        name(json, c);
        json.addProperty("grade", Integer.parseInt(c.get("grade")));
        if (c.is("wear", "low")) {
            json.add("wear", numbers(0, 0.3));
        } else if (c.is("wear", "high")) {
            json.add("wear", numbers(0.4, 1));
        }
        if (c.painted()) {
            painted(folder, json, c, guns, layouts, noise);
        } else {
            pattern(folder, json, c, guns, noise);
        }
        material(json, c);
        anim(json, c);
        icon(folder, c, noise);
        Files.writeString(folder.resolve("finish.json"), GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
    }

    private static void name(JsonObject json, Case c) {
        String number = c.folder().substring(c.folder().lastIndexOf('_') + 1);
        if (c.is("name", "text")) {
            json.addProperty("name", "Corpus " + number);
        } else if (c.is("name", "languages")) {
            JsonObject names = new JsonObject();
            names.addProperty("en_us", "Corpus " + number);
            names.addProperty("zh_cn", "\u6837\u672c " + number);
            json.add("name", names);
        }
    }

    private static void pattern(Path folder, JsonObject json, Case c, Map<String, String> guns,
                                SplittableRandom noise) throws IOException {
        if (!c.is("cover", "absent")) {
            json.addProperty("cover", c.get("cover"));
        }
        if (!c.is("projection", "absent")) {
            json.addProperty("projection", c.get("projection"));
        }
        switch (c.get("pixel")) {
            case "least" -> json.addProperty("pixel", CustomLook.MIN_PIXEL);
            case "default" -> json.addProperty("pixel", CustomLook.DEFAULT_PIXEL);
            case "most" -> json.addProperty("pixel", CustomLook.MAX_PIXEL);
            default -> {
            }
        }
        switch (c.get("glass")) {
            case "solid" -> json.addProperty("glass", 0);
            case "least" -> json.addProperty("glass", CustomFinish.MIN_GLASS);
            case "half" -> json.addProperty("glass", 0.5);
            case "most" -> json.addProperty("glass", CustomFinish.MAX_GLASS);
            default -> {
            }
        }
        if (c.is("plain_cans", "yes") || c.is("plain_cans", "no")) {
            json.addProperty("plain_cans", c.is("plain_cans", "yes"));
        }
        if (!c.is("guns", "absent")) {
            JsonArray list = new JsonArray();
            guns.values().stream().sorted().limit(c.is("guns", "one") ? 1 : 3).forEach(list::add);
            json.add("guns", list);
        }
        if (c.is("on_inspect", "light")) {
            json.add(Moment.INSPECT.key, lightFrames());
        }
        int size = Integer.parseInt(c.get("size"));
        BufferedImage pattern = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        int[] paint = paint(size, size, noise);
        for (int i = 0; i < paint.length; i++) {
            // a pattern has no bare pixels: where the paint has none, its stripe's colour darker
            paint[i] = paint[i] >>> 24 != 0 ? paint[i] : (PALETTE[(i / size >> 2) % PALETTE.length] >> 1) & 0x7F7F7F;
        }
        pattern.setRGB(0, 0, size, size, paint, 0, size);
        png(pattern, folder.resolve("pattern.png"));
    }

    private static void painted(Path folder, JsonObject json, Case c, Map<String, String> guns, Layouts layouts,
                                SplittableRandom noise) throws IOException {
        String layout = c.get("layout");
        json.addProperty("gun", guns.get(layout));
        json.addProperty("layout", layout);
        // the paper /taczpaint writes, given with the far model's features so that the plan stays as it was: one the
        // layout's default gun pack guns are laid out as, so that the finish is drawn as one without would be
        if (!c.is("far", "none")) {
            JsonObject paper = new JsonObject();
            paper.addProperty("near", first(layouts.nearKeys(layout)));
            if (c.is("far", "far_wear")) {
                paper.addProperty("far", first(layouts.farKeys(layout)));
            }
            json.add("paper", paper);
        }
        int k = Integer.parseInt(c.get("scale"));
        int[] texture = layouts.size(layout);
        int w = texture[0] * k;
        int h = texture[1] * k;
        boolean paints = !c.is("glass", "only");
        int[] paint = paints ? paint(w, h, noise) : null;
        if (paints) {
            argbPng(w, h, paint, folder.resolve(CustomFinish.PAINT));
        }
        // marks beside a large painting are drawn half as finely, as a painter may: a pixel of them is two of the
        // painting's each way, on which the paint's blocks of eight are all painted or all bare
        int f = w > COARSE && h > COARSE ? 2 : 1;
        int mw = w / f;
        int mh = h / f;
        switch (c.get("glass")) {
            case "glass" -> marks(mw, mh, (x, y) -> y < mh / 8 ? 0x80 : 0, folder.resolve(CustomFinish.GLASS));
            case "omit" -> marks(mw, mh, (x, y) -> y < mh / 8 ? 0xFF : 0, folder.resolve(CustomFinish.GLASS));
            case "mixed" -> marks(mw, mh, (x, y) -> y < mh / 8 ? (x < mw / 2 ? 0x80 : 0xFF) : 0,
                    folder.resolve(CustomFinish.GLASS));
            // with nothing painted the marks are the painting: as large as it
            case "only" -> marks(w, h, (x, y) -> y < h / 8 ? (x < w / 2 ? 0x80 : 0xFF) : 0,
                    folder.resolve(CustomFinish.GLASS));
            default -> {
            }
        }
        if (c.is("wear_marks", "same")) {
            marks(w, h, (x, y) -> x * 255 / (w - 1), folder.resolve(CustomFinish.WEAR));
        } else if (c.is("wear_marks", "coarse")) {
            marks(w / 2, h / 2, (x, y) -> 255 - y * 255 / (h / 2 - 1), folder.resolve(CustomFinish.WEAR));
        }
        if (c.is("under", "near") || c.is("under", "both")) {
            argbPng(w, h, under(w, h), folder.resolve(CustomFinish.UNDER));
        } else if (c.is("under", "coarse")) {
            argbPng(w / 2, h / 2, under(w / 2, h / 2), folder.resolve(CustomFinish.UNDER));
        }
        if (!c.is("lit", "none")) {
            int[] lit = new int[w * h];
            for (int y = h / 8; y < h / 4; y++) {
                for (int x = 0; x < w; x++) {
                    lit[y * w + x] = paint[y * w + x] >>> 24 != 0 ? LIT : 0;
                }
            }
            argbPng(w, h, lit, folder.resolve(CustomFinish.LIT));
        }
        double lit = c.is("lit", "half") ? 0.5 : c.is("lit", "full") ? 1 : 0;
        if (c.is("lit", "half") || c.is("lit", "full")) {
            json.addProperty("lit", lit);
        }
        far(folder, c, layout, k, layouts, noise);
        if (!c.is("tiles", "none")) {
            json.add("tiles", tiles(folder, c, w, h, f, paint));
        }
        if (!c.is("inside", "none")) {
            json.add("inside", inside(c));
        }
        if (!c.is("shapes", "none")) {
            json.add("shapes", shapes(folder, c));
        }
        switch (c.get("on_inspect")) {
            case "light" -> json.add(Moment.INSPECT.key, lightFrames());
            case "item" -> json.add(Moment.INSPECT.key, itemFrames());
            case "lit" -> json.add(Moment.INSPECT.key, litFrames(lit));
            case "all" -> json.add(Moment.INSPECT.key, allFrames(lit));
            default -> {
            }
        }
    }

    private static void far(Path folder, Case c, String layout, int k, Layouts layouts, SplittableRandom noise)
            throws IOException {
        if (c.is("far", "none")) {
            return;
        }
        int[] texture = layouts.farSize(layout);
        int kf = texture[0] * k <= Picture.MAX_SIDE && texture[1] * k <= Picture.MAX_SIDE ? k : 1;
        int w = texture[0] * kf;
        int h = texture[1] * kf;
        argbPng(w, h, paint(w, h, noise), folder.resolve(CustomFinish.FAR));
        if (c.is("under", "far") || c.is("under", "both")) {
            argbPng(w, h, under(w, h), folder.resolve(CustomFinish.FAR_UNDER));
        }
        if (c.is("far", "far_wear")) {
            int mw = w / 2 >= Picture.MIN_SIDE && h / 2 >= Picture.MIN_SIDE ? w / 2 : w;
            int mh = mw == w ? h : h / 2;
            marks(mw, mh, (x, y) -> (x + y) * 255 / (mw + mh - 2), folder.resolve(CustomFinish.FAR_WEAR));
        }
    }

    /** {@code "tiles"}, with the pictures they name: each marks a band of the paint of its own. */
    /** @param f how many of the painting's pixels a pixel of the marks is, each way: 1 or 2 */
    private static JsonArray tiles(Path folder, Case c, int w, int h, int f, int[] paint) throws IOException {
        JsonArray tiles = new JsonArray();
        switch (c.get("tiles")) {
            case "game" -> tiles.add(tile("t_lava.png", "minecraft:block/lava_still"));
            case "own" -> {
                JsonObject own = tile("t_flow.png", "t_frames.png");
                own.add("animation", framesAnimation());
                tiles.add(own);
            }
            default -> {
                JsonObject water = tile("t_a.png", "minecraft:block/water_still");
                water.add("colours", colours("#102040", "#4080C0", "#C0E0FF"));
                water.addProperty("scale", 2);
                tiles.add(water);
                JsonObject frames = tile("t_b.png", "t_frames.png");
                frames.add("animation", framesAnimation());
                tiles.add(frames);
                JsonObject across = tile("t_c.png", "t_strip.png");
                JsonObject animation = new JsonObject();
                animation.addProperty("frametime", 5);
                animation.addProperty("width", 16);
                animation.addProperty("height", 16);
                across.add("animation", animation);
                tiles.add(across);
                JsonObject still = tile("t_d.png", "t_still.png");
                still.addProperty("scale", 1);
                tiles.add(still);
            }
        }
        int n = tiles.size();
        int mw = w / f;
        int mh = h / f;
        for (int t = 0; t < n; t++) {
            int band = t;
            marks(mw, mh, (x, y) -> {
                if (y < mh / 4 || x < band * mw / n || x >= (band + 1) * mw / n
                        || paint[y * f * w + x * f] >>> 24 == 0) {
                    return 0;
                }
                // white where the tile shows as it is, a grey where darker
                return x < (2 * band + 1) * mw / (2 * n) ? 0xFF : 0xA0;
            }, folder.resolve(tiles.get(t).getAsJsonObject().get("marks").getAsString()));
        }
        if (c.is("tiles", "own") || c.is("tiles", "four")) {
            strip(16, 4, 0, folder.resolve("t_frames.png"));
        }
        if (c.is("tiles", "four")) {
            stripAcross(folder.resolve("t_strip.png"));
            strip(16, 1, 3, folder.resolve("t_still.png"));
        }
        return tiles;
    }

    private static JsonObject tile(String marks, String texture) {
        JsonObject tile = new JsonObject();
        tile.addProperty("marks", marks);
        tile.addProperty("texture", texture);
        return tile;
    }

    /** An animation with every field a frame of {@code "frames"} may have. */
    private static JsonObject framesAnimation() {
        JsonObject animation = new JsonObject();
        animation.addProperty("frametime", 2);
        animation.addProperty("interpolate", true);
        JsonArray frames = new JsonArray();
        frames.add(0);
        JsonObject timed = new JsonObject();
        timed.addProperty("index", 1);
        timed.addProperty("time", 4);
        frames.add(timed);
        frames.add(2);
        frames.add(3);
        animation.add("frames", frames);
        return animation;
    }

    private static JsonArray colours(String... hex) {
        JsonArray list = new JsonArray();
        for (String h : hex) {
            list.add(h);
        }
        return list;
    }

    private static JsonArray numbers(double... values) {
        JsonArray list = new JsonArray();
        for (double v : values) {
            list.add(v);
        }
        return list;
    }

    private static JsonElement inside(Case c) {
        switch (c.get("inside")) {
            case "one" -> {
                JsonObject item = new JsonObject();
                item.addProperty("item", "minecraft:amethyst_shard");
                item.add("at", numbers(0, 2, -4));
                item.addProperty("size", 2);
                item.addProperty("turn", 90);
                item.addProperty("spin", 4);
                item.addProperty("bone", Inside.ROOT);
                item.addProperty("tilt", 10);
                item.addProperty("roll", 20);
                item.add("bob", numbers(0.5, 2));
                item.add("sway", numbers(3, -2));
                return item;
            }
            case "four" -> {
                JsonArray items = new JsonArray();
                String[] ids = {"minecraft:emerald", "minecraft:diamond", "minecraft:gold_nugget",
                        "minecraft:redstone"};
                for (int i = 0; i < ids.length; i++) {
                    JsonObject item = new JsonObject();
                    item.addProperty("item", ids[i]);
                    item.add("at", numbers(0, 1, -2 * i));
                    items.add(item);
                }
                return items;
            }
            default -> {
                JsonObject item = new JsonObject();
                item.addProperty("item", "minecraft:emerald");
                item.add("at", numbers(0, 1, 2));
                item.addProperty("bone", "bullet");
                JsonObject seated = new JsonObject();
                seated.addProperty("bone", Inside.ROOT);
                seated.addProperty("twist", 90);
                item.add("seated", seated);
                JsonArray items = new JsonArray();
                items.add(item);
                return items;
            }
        }
    }

    /** {@code "shapes"}, with the model of their groups and the pictures they take. */
    private static JsonObject shapes(Path folder, Case c) throws IOException {
        JsonObject shapes = new JsonObject();
        JsonArray bones = new JsonArray();
        if (c.is("shapes", "one")) {
            JsonObject glow = new JsonObject();
            glow.addProperty("texture", "minecraft:block/sea_lantern");
            glow.addProperty("light", Shape.MAX_LIGHT);
            shapes.add("shape_glow", glow);
            bones.add(group("shape_glow", 1, false));
        } else {
            JsonObject core = new JsonObject();
            core.addProperty("texture", "s_frames.png");
            JsonObject animation = new JsonObject();
            animation.addProperty("frametime", 3);
            core.add("animation", animation);
            core.add("colours", colours("#200030", "#C080FF"));
            core.addProperty("scale", 2);
            core.addProperty("light", 8);
            shapes.add("shape_core", core);
            JsonObject ring = new JsonObject();
            ring.addProperty("texture", "minecraft:block/magma");
            shapes.add("shape_ring", ring);
            bones.add(group("shape_core", Shape.MAX_CUBES, false));
            bones.add(group("shape_ring", 2, true));
            strip(16, 2, 5, folder.resolve("s_frames.png"));
        }
        JsonObject description = new JsonObject();
        description.addProperty("identifier", "geometry.shapes");
        JsonObject geometry = new JsonObject();
        geometry.add("description", description);
        geometry.add("bones", bones);
        JsonArray list = new JsonArray();
        list.add(geometry);
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.12.0");
        file.add("minecraft:geometry", list);
        Files.writeString(folder.resolve(SHAPES_FILE), GSON.toJson(file) + "\n", StandardCharsets.UTF_8);
        return shapes;
    }

    /** A group of small cubes in a row under the gun's root; the last of them turned, when {@code turned}. */
    private static JsonObject group(String name, int cubes, boolean turned) {
        JsonObject group = new JsonObject();
        group.addProperty("name", name);
        group.addProperty("parent", Inside.ROOT);
        group.add("pivot", numbers(0, 0, 0));
        JsonArray list = new JsonArray();
        for (int i = 0; i < cubes; i++) {
            JsonObject cube = new JsonObject();
            cube.add("origin", numbers(-0.5, 1, -1 - i));
            cube.add("size", numbers(1, 1, 0.75));
            if (turned && i == cubes - 1) {
                cube.add("pivot", numbers(0, 1.5, -0.5 - i));
                cube.add("rotation", numbers(0, 45, 0));
                cube.addProperty("inflate", 0.1);
            }
            list.add(cube);
        }
        group.add("cubes", list);
        return group;
    }

    /** The least of some keys, so that the same plan writes the same paper. */
    private static String first(java.util.Set<String> keys) {
        return new java.util.TreeSet<>(keys).first();
    }

    private static void material(JsonObject json, Case c) {
        if (c.is("material", "matte")) {
            JsonObject m = new JsonObject();
            m.addProperty("smoothness", 0.2);
            json.add("material", m);
        } else if (c.is("material", "metal")) {
            JsonObject m = new JsonObject();
            m.addProperty("smoothness", 0.9);
            m.addProperty("metal", true);
            json.add("material", m);
        }
    }

    private static void anim(JsonObject json, Case c) {
        List<JsonObject> effects = new ArrayList<>();
        String anim = c.get("anim");
        if (anim.equals("flow") || anim.equals("all")) {
            effects.add(effect("flow", "speed", 2));
        }
        if (anim.equals("pulse") || anim.equals("all") || anim.equals("three")) {
            JsonObject e = effect("pulse", "period", 2);
            e.addProperty("amount", 0.5);
            effects.add(e);
        }
        if (anim.equals("hue") || anim.equals("all") || anim.equals("three")) {
            JsonObject e = effect("hue", "period", 4);
            e.addProperty("degrees", -30);
            effects.add(e);
        }
        if (anim.equals("sweep") || anim.equals("all") || anim.equals("three")) {
            JsonObject e = effect("sweep", "period", 3);
            e.addProperty("width", 4);
            e.addProperty("strength", 0.6);
            effects.add(e);
        }
        if (!effects.isEmpty()) {
            JsonArray list = new JsonArray();
            effects.forEach(list::add);
            json.add("anim", list);
        }
    }

    private static JsonObject effect(String type, String field, double value) {
        JsonObject e = new JsonObject();
        e.addProperty("type", type);
        e.addProperty(field, value);
        return e;
    }

    // ---- time lines ----

    private static JsonObject frame(double t, String ease) {
        JsonObject f = new JsonObject();
        f.addProperty("t", t);
        if (ease != null) {
            f.addProperty("ease", ease);
        }
        return f;
    }

    private static JsonArray lightFrames() {
        JsonObject a = frame(0, null);
        a.addProperty("glow", 0);
        a.addProperty("sweep", -0.2);
        JsonObject b = frame(0.4, Timeline.Ease.IN.key());
        b.addProperty("glow", 1);
        b.addProperty("sweep", 0.5);
        JsonObject c = frame(0.8, Timeline.Ease.OUT.key());
        c.addProperty("glow", 0);
        c.addProperty("sweep", 1.2);
        return list(a, b, c);
    }

    private static JsonArray itemFrames() {
        JsonObject a = frame(0, Timeline.Ease.LINEAR.key());
        item(a, 0, 0, 0, 0, 1);
        JsonObject b = frame(1, Timeline.Ease.IN_OUT.key());
        item(b, 360, 360, 20, 0.5, 1.5);
        JsonObject c = frame(2, Timeline.Ease.OUT.key());
        item(c, 720, 0, 0, 0, 1);
        return list(a, b, c);
    }

    private static void item(JsonObject f, double spin, double roll, double tilt, double lift, double size) {
        f.addProperty("spin", spin);
        f.addProperty("roll", roll);
        f.addProperty("tilt", tilt);
        f.addProperty("lift", lift);
        f.addProperty("size", size);
    }

    /** The lit picture shown otherwise for a while, from and back to the finish's own {@code lit}. */
    private static JsonArray litFrames(double lit) {
        JsonObject a = frame(0, null);
        a.addProperty("lit", lit);
        JsonObject b = frame(0.3, Timeline.Ease.IN_OUT.key());
        b.addProperty("lit", lit == 1 ? 0 : 1);
        JsonObject c = frame(0.6, Timeline.Ease.LINEAR.key());
        c.addProperty("lit", lit);
        return list(a, b, c);
    }

    /** Every channel, each ease. */
    private static JsonArray allFrames(double lit) {
        JsonObject a = frame(0, Timeline.Ease.LINEAR.key());
        item(a, 0, 0, 0, 0, 1);
        a.addProperty("glow", 0);
        a.addProperty("sweep", -0.2);
        a.addProperty("lit", lit);
        JsonObject b = frame(0.5, Timeline.Ease.IN.key());
        item(b, 360, -360, 30, 1, 2);
        b.addProperty("glow", 1);
        b.addProperty("sweep", 0.5);
        b.addProperty("lit", lit == 1 ? 0 : 1);
        JsonObject c = frame(1, Timeline.Ease.OUT.key());
        c.addProperty("tilt", 0);
        c.addProperty("lift", 0);
        c.addProperty("size", 1);
        c.addProperty("glow", 0);
        c.addProperty("sweep", 1.2);
        c.addProperty("lit", lit);
        JsonObject d = frame(1.5, Timeline.Ease.IN_OUT.key());
        d.addProperty("spin", 720);
        d.addProperty("roll", 0);
        return list(a, b, c, d);
    }

    private static JsonArray list(JsonObject... items) {
        JsonArray list = new JsonArray();
        for (JsonObject o : items) {
            list.add(o);
        }
        return list;
    }

    // ---- pictures ----

    /**
     * Paint as stripes of colour on blocks, a quarter of them bare, with a patch of noise in the middle that is all
     * painted: ARGB row by row.
     */
    private static int[] paint(int w, int h, SplittableRandom noise) {
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (((x >> 3) + (y >> 3)) % 4 != 3) {
                    int c = PALETTE[(y >> 4) % PALETTE.length];
                    argb[y * w + x] = ((x >> 2) & 1) == 0 ? c : 0xFF000000 | (c >> 1) & 0x7F7F7F;
                }
            }
        }
        int pw = Math.min(32, w / 4);
        int ph = Math.min(32, h / 4);
        for (int y = h / 2; y < h / 2 + ph; y++) {
            for (int x = w / 2; x < w / 2 + pw; x++) {
                argb[y * w + x] = 0xFF000000 | noise.nextInt(0x1000000);
            }
        }
        return argb;
    }

    /** A picture of marks: greys, black where nothing is marked. */
    /** A second layer: blocks of two colours no paint has, every third left bare. */
    private static int[] under(int w, int h) {
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                argb[y * w + x] = switch ((x / 12 + y / 12) % 3) {
                    case 0 -> 0xFF10D0C0;
                    case 1 -> 0xFFF07010;
                    default -> 0;
                };
            }
        }
        return argb;
    }

    private static void marks(int w, int h, IntBinaryOperator grey, Path file) throws IOException {
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int g = grey.applyAsInt(x, y);
                argb[y * w + x] = 0xFF000000 | g << 16 | g << 8 | g;
            }
        }
        argbPng(w, h, argb, file);
    }

    /**
     * A picture of frames one under another, {@code side} pixels a side: each frame a colour of its own with a line
     * across it where the frame is.
     *
     * @param first which of the palette's colours the first frame takes
     */
    private static void strip(int side, int frames, int first, Path file) throws IOException {
        int[] argb = new int[side * side * frames];
        for (int f = 0; f < frames; f++) {
            int c = PALETTE[(first + f) % PALETTE.length];
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    argb[(f * side + y) * side + x] = (x + y) % side == f * side / frames ? 0xFFFFFFFF : c;
                }
            }
        }
        argbPng(side, side * frames, argb, file);
    }

    /** Two frames of 16 side by side. */
    private static void stripAcross(Path file) throws IOException {
        int[] argb = new int[32 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 32; x++) {
                argb[y * 32 + x] = PALETTE[x < 16 ? 1 : 2] ^ (x == y || x - 16 == y ? 0x00FFFFFF : 0);
            }
        }
        argbPng(32, 16, argb, file);
    }

    private static void icon(Path folder, Case c, SplittableRandom noise) throws IOException {
        if (c.is("icon", "png")) {
            argbPng(32, 32, paintIcon(32, 0, noise), folder.resolve(Icon.PNG));
        } else if (c.is("icon", "gif")) {
            List<BufferedImage> frames = new ArrayList<>();
            for (int f = 0; f < 3; f++) {
                BufferedImage frame = new BufferedImage(24, 24, BufferedImage.TYPE_INT_RGB);
                frame.setRGB(0, 0, 24, 24, paintIcon(24, f, noise), 0, 24);
                frames.add(frame);
            }
            gif(frames, folder.resolve(Icon.GIF));
        }
    }

    /** An icon: four blocks of the palette turned by a frame, and a pixel of noise. */
    private static int[] paintIcon(int side, int turn, SplittableRandom noise) {
        int[] argb = new int[side * side];
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                argb[y * side + x] = PALETTE[((x * 2 / side) + 2 * (y * 2 / side) + turn) % 4];
            }
        }
        argb[side / 2 * side + side / 2] = 0xFF000000 | noise.nextInt(0x1000000);
        return argb;
    }

    private static void argbPng(int w, int h, int[] argb, Path file) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, w, h, argb, 0, w);
        png(image, file);
    }

    private static void png(BufferedImage image, Path file) throws IOException {
        if (!ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("no PNG writer");
        }
    }

    /** A GIF of these frames, each shown for a fifth of a second. */
    private static void gif(List<BufferedImage> frames, Path file) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (OutputStream raw = Files.newOutputStream(file);
             ImageOutputStream out = ImageIO.createImageOutputStream(raw)) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (BufferedImage frame : frames) {
                IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frame),
                        null);
                String format = meta.getNativeMetadataFormatName();
                IIOMetadataNode tree = (IIOMetadataNode) meta.getAsTree(format);
                IIOMetadataNode control = null;
                for (int i = 0; i < tree.getLength(); i++) {
                    if (tree.item(i).getNodeName().equals("GraphicControlExtension")) {
                        control = (IIOMetadataNode) tree.item(i);
                    }
                }
                if (control == null) {
                    control = new IIOMetadataNode("GraphicControlExtension");
                    tree.appendChild(control);
                }
                control.setAttribute("disposalMethod", "none");
                control.setAttribute("userInputFlag", "FALSE");
                control.setAttribute("transparentColorFlag", "FALSE");
                control.setAttribute("delayTime", "20");
                control.setAttribute("transparentColorIndex", "0");
                meta.setFromTree(format, tree);
                writer.writeToSequence(new IIOImage(frame, null, meta), null);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
    }

    // ---- covering every pair ----

    /**
     * A table of features, each with its values, and what may go together: the finishes that between them have
     * every pair of values of any two features that can be in a finish together.
     *
     * <p>Greedy, in the manner of AETG: each finish begins with the first pair not yet had, then takes for each other
     * feature in turn the value that brings the most pairs not yet had, among those with which the finish can still
     * be made whole; a tie is broken by the random numbers given, which is all they are used for.
     */
    static final class Pairwise {
        private final List<String> names;
        private final List<List<String>> values;
        private final Predicate<Map<String, String>> allows;

        /**
         * @param allows whether values may go together, asked of features some of which have none yet: false only
         *               when those that have one rule each other out
         */
        Pairwise(Map<String, List<String>> axes, Predicate<Map<String, String>> allows) {
            this.names = List.copyOf(axes.keySet());
            this.values = names.stream().map(n -> List.copyOf(axes.get(n))).toList();
            this.allows = allows;
        }

        List<String> names() {
            return names;
        }

        List<String> values(String axis) {
            return values.get(names.indexOf(axis));
        }

        /** Whether these values, some features' only, can be made a whole finish. */
        boolean completes(Map<String, String> partial) {
            if (!allows.test(partial)) {
                return false;
            }
            for (int i = 0; i < names.size(); i++) {
                if (partial.containsKey(names.get(i))) {
                    continue;
                }
                for (String v : values.get(i)) {
                    partial.put(names.get(i), v);
                    boolean whole = completes(partial);
                    partial.remove(names.get(i));
                    if (whole) {
                        return true;
                    }
                }
                return false;
            }
            return true;
        }

        /** Whether a finish's values are one value of each feature, and may go together. */
        boolean whole(Map<String, String> row) {
            for (int i = 0; i < names.size(); i++) {
                if (!values.get(i).contains(row.get(names.get(i)))) {
                    return false;
                }
            }
            return row.size() == names.size() && allows.test(row);
        }

        private static String pair(String a, String va, String b, String vb) {
            return a + "=" + va + " & " + b + "=" + vb;
        }

        /** Every pair of values of two features that can be in a finish together, in the order of the table. */
        Set<String> pairs() {
            Set<String> out = new LinkedHashSet<>();
            for (int i = 0; i < names.size(); i++) {
                for (int j = i + 1; j < names.size(); j++) {
                    for (String a : values.get(i)) {
                        for (String b : values.get(j)) {
                            Map<String, String> both = new LinkedHashMap<>();
                            both.put(names.get(i), a);
                            both.put(names.get(j), b);
                            if (completes(both)) {
                                out.add(pair(names.get(i), a, names.get(j), b));
                            }
                        }
                    }
                }
            }
            return out;
        }

        /** The pairs these finishes have. */
        Set<String> had(List<Map<String, String>> rows) {
            Set<String> out = new LinkedHashSet<>();
            for (Map<String, String> row : rows) {
                for (int i = 0; i < names.size(); i++) {
                    for (int j = i + 1; j < names.size(); j++) {
                        out.add(pair(names.get(i), row.get(names.get(i)), names.get(j), row.get(names.get(j))));
                    }
                }
            }
            return out;
        }

        /** Finishes that between them have every pair there can be. */
        List<Map<String, String>> cover(SplittableRandom ties) {
            Set<String> left = pairs();
            List<Map<String, String>> rows = new ArrayList<>();
            while (!left.isEmpty()) {
                String first = left.iterator().next();
                Map<String, String> row = new LinkedHashMap<>();
                for (String part : first.split(" & ")) {
                    int eq = part.indexOf('=');
                    row.put(part.substring(0, eq), part.substring(eq + 1));
                }
                for (int i = 0; i < names.size(); i++) {
                    String axis = names.get(i);
                    if (row.containsKey(axis)) {
                        continue;
                    }
                    List<String> best = new ArrayList<>();
                    int most = -1;
                    for (String v : values.get(i)) {
                        row.put(axis, v);
                        boolean can = completes(row);
                        row.remove(axis);
                        if (!can) {
                            continue;
                        }
                        int gain = 0;
                        for (Map.Entry<String, String> other : row.entrySet()) {
                            int j = names.indexOf(other.getKey());
                            gain += left.contains(j < i ? pair(other.getKey(), other.getValue(), axis, v)
                                    : pair(axis, v, other.getKey(), other.getValue())) ? 1 : 0;
                        }
                        if (gain > most) {
                            most = gain;
                            best.clear();
                        }
                        if (gain == most) {
                            best.add(v);
                        }
                    }
                    row.put(axis, best.get(best.size() == 1 ? 0 : ties.nextInt(best.size())));
                }
                Map<String, String> ordered = new LinkedHashMap<>();
                for (String n : names) {
                    ordered.put(n, row.get(n));
                }
                left.removeAll(had(List.of(ordered)));
                rows.add(Collections.unmodifiableMap(ordered));
            }
            return rows;
        }
    }
}
