package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonIOException;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import javax.annotation.Nullable;
import java.nio.charset.CharacterCodingException;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

/**
 * What is said about a finish's or a series' file to whoever wrote it, in the chat of the player painting and in a
 * server's log alike: what was read from it, which of its fields nothing reads, and why it did not read at all.
 * Nothing here decides anything; a file is read the same whether or not any of this is said.
 */
public final class FinishReport {
    // A field a parser comes to read is registered here first (a key frame's and "seated"'s beside their parsers,
    // where these tables take them from): the finishes the tests generate and read back must give every field here
    private static final Set<String> FINISH_FIELDS = fields("v", "name", "grade", "wear", "plain_cans", "cover",
            "projection", "pixel", "guns", "anim", "material", "glass", "gun", "layout", "inside", "lit",
            "tiles", "shapes", "paper");
    private static final Set<String> INSIDE_FIELDS = Set.of("item", "at", "size", "turn", "spin", "bone", "tilt",
            "roll", "bob", "sway", "seated");
    private static final Set<String> MATERIAL_FIELDS = Set.of("smoothness", "metal");
    private static final Set<String> PAPER_FIELDS = Set.of("near", "far");
    private static final Set<String> TILE_FIELDS = Set.of("marks", "texture", "animation", "colours", "scale");
    private static final Set<String> SHAPE_FIELDS = Set.of("texture", "animation", "colours", "scale", "light");
    private static final Set<String> ANIMATION_FIELDS = Set.of("frametime", "interpolate", "frames", "width",
            "height");
    // "animation" within "animation" is refused with its own words where the file is read: not said again here
    private static final Set<String> ANIMATION_PASSED = with(ANIMATION_FIELDS, "animation");
    private static final Set<String> FRAME_FIELDS = Set.of("index", "time");
    private static final Map<String, Set<String>> EFFECT_FIELDS = Map.of(
            "flow", Set.of("type", "speed"),
            "pulse", Set.of("type", "period", "amount"),
            "hue", Set.of("type", "period", "degrees"),
            "sweep", Set.of("type", "period", "width", "strength"));
    private static final Set<String> SERIES_FIELDS = Set.of("v", "name", "looks", "grades", "credits");
    private static final Set<String> CREDITS_FIELDS = Set.of("price", "ten_price");
    /**
     * Each table of a {@code finish.json}'s fields by its name, as {@link #fieldsUsed} says where a field was: the
     * top level, an item of {@code "inside"} and its {@code "seated"}, {@code "material"}, {@code "paper"}, an item of
     * {@code "tiles"} or of {@code "shapes"}, the {@code "animation"} of either and a frame of its {@code "frames"},
     * a key frame of a time line ({@link Moment}), and an effect of {@code "anim"} of each type.
     */
    private static final Map<String, Set<String>> TABLES = tables();
    private static final String NOT_READ = " is not a field this version of the mod reads";

    private FinishReport() {
    }

    private static Set<String> with(Set<String> some, String more) {
        Set<String> all = new LinkedHashSet<>(some);
        all.add(more);
        return Set.copyOf(all);
    }

    private static Map<String, Set<String>> tables() {
        Map<String, Set<String>> all = new LinkedHashMap<>();
        all.put("finish", FINISH_FIELDS);
        all.put("inside", INSIDE_FIELDS);
        all.put("seated", Inside.Seated.FIELDS);
        all.put("material", MATERIAL_FIELDS);
        all.put("paper", PAPER_FIELDS);
        all.put("tile", TILE_FIELDS);
        all.put("shape", SHAPE_FIELDS);
        all.put("animation", ANIMATION_FIELDS);
        all.put("frame", FRAME_FIELDS);
        all.put("keyframe", Timeline.FRAME_FIELDS);
        for (String type : new TreeSet<>(EFFECT_FIELDS.keySet())) {
            all.put("anim." + type, EFFECT_FIELDS.get(type));
        }
        return Collections.unmodifiableMap(all);
    }

    /**
     * Every field a {@code finish.json} may have, as {@code table:field} ({@link #TABLES}): what {@link #fieldsUsed}
     * gives for a file that has them all. A series' file is not among them.
     */
    static Set<String> allFields() {
        Set<String> all = new TreeSet<>();
        TABLES.forEach((table, fields) -> fields.forEach(field -> all.add(table + ":" + field)));
        return all;
    }

    /**
     * The fields of a {@code finish.json} that are read, as {@code table:field}, found by the same walk through the
     * file {@link #unknownFields} takes; what nothing reads is not among them.
     */
    static Set<String> fieldsUsed(JsonObject json) {
        Set<String> seen = new TreeSet<>();
        walk(json, seen);
        return seen;
    }

    private static Set<String> fields(String... names) {
        Set<String> all = new LinkedHashSet<>(List.of(names));
        for (Moment m : Moment.values()) {
            all.add(m.key);
        }
        return Set.copyOf(all);
    }

    /**
     * The fields of a {@code finish.json} that nothing reads, each as a sentence, with the field that was probably
     * meant when one is close. A field whose name begins with {@code _} or {@code //} is a note of its writer's and
     * is passed over. A file that is not shaped as a finish at all gives none: that is said where it is read.
     */
    public static List<String> unknownFields(JsonObject json) {
        return walk(json, null);
    }

    /**
     * What {@link #unknownFields} says of a file; and, when {@code seen} is given, each field read that it passes
     * on the way, which changes nothing it says.
     */
    private static List<String> walk(JsonObject json, @Nullable Set<String> seen) {
        List<String> out = new ArrayList<>();
        try {
            for (String key : json.keySet()) {
                if (!note(key) && !FINISH_FIELDS.contains(key)) {
                    out.add(quoted(key) + (INSIDE_FIELDS.contains(key)
                            ? " is not read at the top level of the file: it is a field of an item in \"inside\""
                            : NOT_READ + meant(key, FINISH_FIELDS)));
                } else if (seen != null && !note(key)) {
                    seen.add("finish:" + key);
                }
            }
            JsonElement inside = json.get("inside");
            if (inside != null && inside.isJsonObject()) {
                insideFields(inside.getAsJsonObject(), "\"inside\"", out, seen);
            } else if (inside != null && inside.isJsonArray()) {
                for (int i = 0; i < inside.getAsJsonArray().size(); i++) {
                    JsonElement item = inside.getAsJsonArray().get(i);
                    if (item.isJsonObject()) {
                        insideFields(item.getAsJsonObject(), "item " + (i + 1) + " of \"inside\"", out, seen);
                    }
                }
            }
            JsonElement material = json.get("material");
            if (material != null && material.isJsonObject()) {
                within(material.getAsJsonObject(), MATERIAL_FIELDS, "material", "\"material\"", out, seen);
            }
            JsonElement paper = json.get("paper");
            if (paper != null && paper.isJsonObject()) {
                within(paper.getAsJsonObject(), PAPER_FIELDS, "paper", "\"paper\"", out, seen);
            }
            JsonElement tiles = json.get("tiles");
            if (tiles != null && tiles.isJsonArray()) {
                for (int i = 0; i < tiles.getAsJsonArray().size(); i++) {
                    JsonElement tile = tiles.getAsJsonArray().get(i);
                    if (tile.isJsonObject()) {
                        tileFields(tile.getAsJsonObject(), "tile " + (i + 1) + " of \"tiles\"", out, seen);
                    }
                }
            }
            JsonElement shapes = json.get("shapes");
            if (shapes != null && shapes.isJsonObject()) {
                for (Map.Entry<String, JsonElement> shape : shapes.getAsJsonObject().entrySet()) {
                    if (shape.getValue().isJsonObject() && !note(shape.getKey())) {
                        laidFields(shape.getValue().getAsJsonObject(), SHAPE_FIELDS, "shape",
                                shape.getKey() + " of \"shapes\"", out, seen);
                    }
                }
            }
            JsonElement anim = json.get("anim");
            if (anim != null && anim.isJsonArray()) {
                for (int i = 0; i < anim.getAsJsonArray().size(); i++) {
                    JsonElement effect = anim.getAsJsonArray().get(i);
                    Set<String> known = effect.isJsonObject() && effect.getAsJsonObject().has("type")
                            && effect.getAsJsonObject().get("type").isJsonPrimitive()
                            ? EFFECT_FIELDS.get(effect.getAsJsonObject().get("type").getAsString()) : null;
                    if (known != null) {
                        String type = effect.getAsJsonObject().get("type").getAsString();
                        within(effect.getAsJsonObject(), known, "anim." + type, "effect " + (i + 1) + " of \"anim\" ("
                                + type + ")", out, seen);
                    }
                }
            }
            // a key frame's fields are checked where it is read, each with words of its own: here only counted
            for (Moment m : Moment.values()) {
                JsonElement frames = json.get(m.key);
                if (seen != null && frames != null && frames.isJsonArray()) {
                    for (JsonElement f : frames.getAsJsonArray()) {
                        if (f.isJsonObject()) {
                            counted(f.getAsJsonObject(), Timeline.FRAME_FIELDS, "keyframe", seen);
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            // whatever shape the file has, this only ever adds remarks: what it found so far is all it says
        }
        return out;
    }

    /** What in an item of {@code "inside"} nothing reads; and what in its {@code "seated"} is read. */
    private static void insideFields(JsonObject item, String where, List<String> out, @Nullable Set<String> seen) {
        within(item, INSIDE_FIELDS, "inside", where, out, seen);
        JsonElement seated = item.get("seated");
        // checked where it is read, each field with words of its own: here only counted
        if (seen != null && seated != null && seated.isJsonObject()) {
            counted(seated.getAsJsonObject(), Inside.Seated.FIELDS, "seated", seen);
        }
    }

    private static void counted(JsonObject o, Set<String> known, String table, Set<String> seen) {
        for (String key : o.keySet()) {
            if (known.contains(key)) {
                seen.add(table + ":" + key);
            }
        }
    }

    /** What in an item of {@code "tiles"} nothing reads, or does nothing where it is. */
    private static void tileFields(JsonObject tile, String where, List<String> out, @Nullable Set<String> seen) {
        laidFields(tile, TILE_FIELDS, "tile", where, out, seen);
    }

    /** The same for anything a texture is laid on: an item of {@code "tiles"}, or of {@code "shapes"}. */
    private static void laidFields(JsonObject tile, Set<String> known, String table, String where, List<String> out,
                                   @Nullable Set<String> seen) {
        within(tile, known, table, where, out, seen);
        JsonElement animation = tile.get("animation");
        JsonElement texture = tile.get("texture");
        if (animation != null && texture != null && texture.isJsonPrimitive()
                && texture.getAsString().indexOf(':') >= 0) {
            out.add("\"animation\" in " + where + " does nothing: " + texture.getAsString() + " is a texture of the "
                    + "game's, and plays as its own .mcmeta says");
            return;
        }
        if (animation != null && animation.isJsonObject()) {
            within(animation.getAsJsonObject(), ANIMATION_PASSED, "animation", "\"animation\" of " + where, out,
                    seen);
            JsonElement frames = animation.getAsJsonObject().get("frames");
            if (frames != null && frames.isJsonArray()) {
                for (JsonElement f : frames.getAsJsonArray()) {
                    if (f.isJsonObject()) {
                        within(f.getAsJsonObject(), FRAME_FIELDS, "frame", "a frame of \"frames\" of " + where, out,
                                seen);
                    }
                }
            }
        }
    }

    /** The same for a series' file. */
    public static List<String> unknownSeriesFields(JsonObject json) {
        List<String> out = new ArrayList<>();
        for (String key : json.keySet()) {
            if (!note(key) && !SERIES_FIELDS.contains(key)) {
                out.add(quoted(key) + NOT_READ + meant(key, SERIES_FIELDS));
            }
        }
        if (json.get("credits") instanceof JsonObject credits) {
            within(credits, CREDITS_FIELDS, "credits", "\"credits\"", out, null);
        }
        return out;
    }

    /**
     * @param table the name of the table {@code known} is ({@link #TABLES}), to say in {@code seen} which fields were
     *              read
     * @param seen  where the fields read are counted; null when they are not
     */
    private static void within(JsonObject o, Set<String> known, String table, String where, List<String> out,
                               @Nullable Set<String> seen) {
        for (String key : o.keySet()) {
            if (note(key)) {
                continue;
            }
            if (known.contains(key)) {
                if (seen != null) {
                    seen.add(table + ":" + key);
                }
                continue;
            }
            out.add(FINISH_FIELDS.contains(key) && !where.startsWith("effect")
                    ? quoted(key) + " is not read inside " + where + ": it goes at the top level of the file"
                    : quoted(key) + " in " + where + NOT_READ + meant(key, known));
        }
    }

    private static boolean note(String key) {
        return key.startsWith("_") || key.startsWith("//");
    }

    private static String quoted(String key) {
        return "\"" + key + "\"";
    }

    private static String meant(String key, Set<String> known) {
        String close = Words.meant(key, known);
        return close == null ? "" : ". The closest name is " + close;
    }

    /**
     * The whole of a file as the object it has to be.
     *
     * @throws IllegalArgumentException when the file is empty or holds something else, in words for its writer
     */
    public static JsonObject top(JsonElement file, String name) {
        if (!file.isJsonObject()) {
            throw new IllegalArgumentException(name + " is empty or does not begin with {");
        }
        return file.getAsJsonObject();
    }

    /**
     * What a finish's files were read as, for whoever wrote them to see that they were: the same things every time,
     * said to be absent where they are.
     *
     * @param paint     a painted finish's paint, ARGB for each pixel; null for a pattern, which has none of the rest
     * @param lit       how the paint looks lit, as {@link Picture.Pixels#lit}; null when there is no lit picture
     * @param readiness how readily each pixel wears, as {@link Picture.Pixels#readiness}; null when none does
     */
    public static String read(CustomFinish finish, @Nullable int[] paint, @Nullable int[] lit,
                              @Nullable byte[] readiness) {
        return read(finish, paint, lit, readiness, null, null, null, null);
    }

    /**
     * The same, with which tile each pixel takes, and what shows where the paint has come off.
     *
     * @param tiling     as {@link Picture.Pixels#tiling}; null when none does
     * @param see        how see-through each pixel is, as {@link Picture.Pixels#see}; null when none is
     * @param under      the second layer at each pixel, painted where it cannot be seen too, alpha 0 where there is
     *                   none; null when there is none at all
     * @param gameFrames how many frames a texture of the game's has, -1 where that is not known; null where nothing
     *                   is known of them (a server has no textures)
     */
    public static String read(CustomFinish finish, @Nullable int[] paint, @Nullable int[] lit,
                              @Nullable byte[] readiness, @Nullable byte[] tiling, @Nullable byte[] see,
                              @Nullable int[] under, @Nullable ToIntFunction<String> gameFrames) {
        CustomLook look = finish.look();
        StringBuilder s = new StringBuilder();
        s.append("grade ").append(finish.grade()).append(", wear ").append(number(finish.wearMin())).append(" to ")
                .append(number(finish.wearMax()));
        List<String> none = new ArrayList<>();
        if (!look.inside().isEmpty()) {
            List<String> items = new ArrayList<>();
            for (Inside inside : look.inside()) {
                items.add(inside.item() + " on " + (inside.bone().equals(Inside.ROOT) ? "the whole gun" : inside.bone())
                        + (inside.seated() == null ? "" : " (seated in " + inside.seated().bone() + ")"));
            }
            s.append(". ").append(items.size() == 1 ? "1 item inside: " : items.size() + " items inside: ")
                    .append(String.join(", ", items));
        } else if (paint != null) {
            none.add("no items inside");
        }
        Reactions reactions = look.reactions();
        if (paint != null && lit != null) {
            int changed = litChanged(paint, lit);
            s.append(". lit.png changes ").append(changed == 0 ? "no" : String.valueOf(changed))
                    .append(changed == 1 ? " pixel" : " pixels");
            if (reactions.lit() != 0) {
                s.append(", \"lit\" is ").append(number(reactions.lit()));
            } else if (reactions.usesLit()) {
                s.append(", shown when a frame says so");
            } else {
                s.append(", but nothing shows it: there is no \"lit\" and no frame with \"lit\"");
            }
        } else if (paint != null) {
            none.add("no lit.png");
        }
        // few finishes have them: that this one has none goes without saying
        if (!look.tilings().isEmpty()) {
            List<String> tiles = new ArrayList<>();
            for (int t = 0; t < look.tilings().size(); t++) {
                Tiling tile = look.tilings().get(t);
                int count = 0;
                for (int i = 0; tiling != null && i < tiling.length; i++) {
                    count += tiling[i] == t + 1 && (paint == null || paint[i] >>> 24 != 0) ? 1 : 0;
                }
                int frames = tile.strip() != null ? tile.strip().count() : gameFrames == null ? -1
                        : gameFrames.applyAsInt(tile.texture());
                tiles.add(tile.marks() + " " + count + " px, " + tile.texture()
                        + (frames < 0 ? "" : frames > 1 ? ", " + frames + " frames" : ", still")
                        + (tile.colours() == null ? "" : ", " + tile.colours().length + " colours")
                        + ", scale " + tile.scale());
            }
            s.append(". tiles: ").append(String.join("; ", tiles));
        }
        if (!look.shapes().isEmpty()) {
            List<String> shapes = new ArrayList<>();
            for (Shape shape : look.shapes()) {
                int frames = shape.strip() != null ? shape.strip().count() : gameFrames == null ? -1
                        : gameFrames.applyAsInt(shape.texture());
                int cubes = shape.cubes().size();
                shapes.add(shape.name() + " " + cubes + (cubes == 1 ? " cube" : " cubes") + " on " + shape.bone()
                        + ", " + shape.texture()
                        + (frames < 0 ? "" : frames > 1 ? ", " + frames + " frames" : ", still")
                        + (shape.colours() == null ? "" : ", " + shape.colours().length + " colours")
                        + ", scale " + shape.scale() + ", light " + shape.light());
            }
            s.append(". shapes: ").append(String.join("; ", shapes));
        }
        for (Moment m : Moment.values()) {
            Timeline t = reactions.on(m);
            if (t.isEmpty()) {
                none.add("no " + m.key);
                continue;
            }
            List<String> moved = new ArrayList<>();
            for (Timeline.Channel c : Timeline.Channel.values()) {
                if (t.moves(c)) {
                    moved.add(c.key());
                }
            }
            s.append(". ").append(m.key).append(": ").append(t.frames().size()).append(" frames from ")
                    .append(number(t.frames().get(0).t())).append(" s to ").append(number(t.seconds()))
                    .append(" s, moving ").append(String.join(", ", moved));
        }
        if (!look.anim().isEmpty()) {
            s.append(". anim: ").append(String.join(", ", look.anim().stream().map(Anim::type).toList()));
        }
        if (look.material() != null) {
            s.append(". material: smoothness ").append(number(look.material().smoothness()))
                    .append(look.material().metal() ? ", metal" : "");
        }
        int wearMarks = paint == null ? 0 : wearMarks(paint, readiness);
        if (wearMarks > 0) {
            s.append(". Wear marks on ").append(wearMarks).append(wearMarks == 1 ? " pixel" : " pixels");
            if (under == null) {
                none.add(look.far() != null && look.far().under() ? "no second layer on the gun" : "no second layer");
            }
        } else if (paint != null) {
            none.add("no wear marks");
        }
        if (paint != null && under != null) {
            int all = 0;
            int solid = 0;
            int shows = 0;
            for (int i = 0; i < paint.length; i++) {
                all += under[i] >>> 24 != 0 ? 1 : 0;
                solid += paint[i] >>> 24 != 0 && readiness != null && readiness[i] != 0
                        && (see == null || see[i] == Picture.SOLID) ? 1 : 0;
                shows += readiness != null && Picture.underSeen(paint, readiness, see, under, i) ? 1 : 0;
            }
            s.append(". Second layer on ").append(all).append(all == 1 ? " pixel" : " pixels").append(", showing on ")
                    .append(shows).append(" of the ").append(solid).append(" marked to wear that are not glass");
        }
        Picture far = paint == null ? null : look.far();
        if (far != null && (under != null || far.under())) {
            Picture.Pixels pixels = far.pixels();
            int own = 0;
            for (int i = 0; pixels.under() != null && i < pixels.under().length; i++) {
                own += pixels.under()[i] >>> 24 != 0 ? 1 : 0;
            }
            s.append(". Far model: ").append(own > 0
                    ? "a second layer of its own on " + own + (own == 1 ? " pixel" : " pixels")
                    // with marks of its own nothing is carried over to it
                    : pixels.readiness() == null && wearMarks > 0 ? "the gun's second layer carried over"
                    : "no second layer");
        }
        if (!none.isEmpty()) {
            String all = String.join(", ", none);
            s.append(". ").append(Character.toUpperCase(all.charAt(0))).append(all.substring(1));
        }
        return s.toString();
    }

    /** The same from what a finish that was loaded holds, its pictures unpacked to count in them. */
    public static String read(CustomFinish finish) {
        Picture picture = finish.look().picture();
        if (picture == null) {
            return read(finish, null, null, null);
        }
        Picture.Pixels pixels = picture.pixels();
        return read(finish, pixels.argb(), pixels.lit(), pixels.readiness(), pixels.tiling(), pixels.see(),
                pixels.under(), null);
    }

    /** How many painted pixels a lit picture gives a colour other than the paint's. */
    public static int litChanged(int[] paint, int[] lit) {
        int n = 0;
        for (int i = 0; lit != null && i < paint.length; i++) {
            n += paint[i] >>> 24 != 0 && lit[i] >>> 24 != 0 && lit[i] != paint[i] ? 1 : 0;
        }
        return n;
    }

    /** How many painted pixels are marked to wear at all. */
    public static int wearMarks(int[] paint, byte[] readiness) {
        int n = 0;
        for (int i = 0; readiness != null && i < paint.length; i++) {
            n += paint[i] >>> 24 != 0 && readiness[i] != 0 ? 1 : 0;
        }
        return n;
    }

    private static String number(double value) {
        String s = String.format(Locale.ROOT, "%.3f", value);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s.equals("-0") ? "0" : s;
    }

    /**
     * Why a file did not read, as a sentence for whoever wrote it: what the reading threw is a programmer's wording
     * more often than not.
     *
     * @param file the file's name, {@code finish.json}
     */
    public static String reason(Throwable thrown, String file) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            if (t instanceof CharacterCodingException) {
                return file + " is not saved as UTF-8: save it again with the encoding UTF-8";
            }
            if (t.getCause() == t) {
                break;
            }
        }
        String said = thrown.getMessage() != null ? thrown.getMessage() : thrown.toString();
        if (thrown instanceof NoSuchFileException missing && String.valueOf(missing.getFile()).endsWith(file)) {
            return "there is no " + file + " in the folder";
        }
        if (thrown instanceof JsonIOException) {
            return file + " could not be read: " + firstLine(said);
        }
        if (thrown instanceof JsonParseException) {
            // the parser's own words are what it was thrown for: the innermost, without the name of its class
            Throwable inner = thrown;
            while (inner.getCause() != null && inner.getCause() != inner) {
                inner = inner.getCause();
            }
            return file + " is not valid JSON: a comma, quote or bracket is missing, extra or typed full-width. "
                    + firstLine(inner.getMessage() != null ? inner.getMessage() : said);
        }
        if (thrown instanceof NumberFormatException || thrown instanceof ClassCastException
                || thrown instanceof IllegalStateException || thrown instanceof UnsupportedOperationException) {
            return "a value in " + file + " is the wrong kind, such as text where a number goes or one value where "
                    + "a list in [ ] goes (" + firstLine(said) + ")";
        }
        return said;
    }

    private static String firstLine(String said) {
        String line = said.lines().findFirst().orElse(said);
        int module = line.indexOf(" (com.google");
        return module > 0 ? line.substring(0, module) : line;
    }
}
