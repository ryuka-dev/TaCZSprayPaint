package io.github.ryukadev.taczspray;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.region.BoneRules;

import javax.annotation.Nullable;
import java.io.Reader;
import java.io.StringReader;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

/**
 * What the painting studio reads and writes, apart from the game: a gun pack's model made into a file a model
 * editor opens with the gun's texture already on it, the paint taken out of a texture that was painted on, and the
 * {@code finish.json} to go with it.
 *
 * <p>The studio's work folder is laid out as Blockbench looks for a Bedrock model's texture: the model under
 * {@code models/}, named by its identifier, the texture at {@code textures/entity/<that name>.png}. Opening the model
 * then shows the gun textured, and saving the texture writes back to that file.
 */
public final class StudioFiles {
    /** The model in a work folder. */
    public static final String MODEL = "models/gun.geo.json";
    /** The texture to paint on, which the editor finds by the model's identifier. */
    public static final String TEXTURE = "textures/entity/gun.png";
    /**
     * Beside the texture, a second one to mark where the paint comes off a worn gun: a {@link #wearGround dim copy}
     * of the gun to start with, and the painter's to open in the editor.
     */
    public static final String WEAR = "textures/entity/wear.png";
    /**
     * A third, to mark where the gun is glass (a grey, the lighter the clearer) and where it is not drawn at all
     * (white): a {@link #glassGround dim copy} of the gun again, in another colour so that the two are not mixed up.
     */
    public static final String GLASS = "textures/entity/glass.png";
    /**
     * A fourth, for what shows where the paint has come off: the gun's own texture again to start with, painted on as
     * {@link #TEXTURE} is, so that what differs from the gun is the second layer.
     */
    public static final String UNDER = "textures/entity/under.png";
    /**
     * The model TaCZ draws at a distance, which is another model with a texture of its own, and that texture to
     * paint on; a gun that has no such model has neither.
     */
    public static final String FAR_MODEL = "models/far.geo.json";
    public static final String FAR_TEXTURE = "textures/entity/far.png";
    /** Where the paint comes off the far model, marked as on {@link #WEAR}. */
    public static final String FAR_WEAR = "textures/entity/far_wear.png";
    /** What shows where the paint has come off the far model, painted as on {@link #UNDER}. */
    public static final String FAR_UNDER = "textures/entity/far_under.png";
    /** Which of the finish's second layers were written from a work folder, by the digest of each. */
    public static final String WRITTEN = "written.json";
    /** Which gun and layout a work folder is for. */
    public static final String ABOUT = "studio.json";
    private static final String IDENTIFIER = "geometry.gun";
    private static final String FAR_IDENTIFIER = "geometry.far";
    /**
     * Bones that are not part of the gun as it is painted, their children with them: the hands, positioning points,
     * bullets, muzzle flash and shells. TaCZ shows them by animation, and no finish paints them. The gun's longer
     * magazines stay, as its stocks do: they are the gun's own parts, and a finish painted by hand paints them. The
     * names are those of {@link BoneRules#NEVER}, which the finish data is made by. The model
     * written for an editor differs from that data in one thing, {@link #carries}: what is under such a bone is in
     * the editor, and paint on it shows without wearing, the data knowing nothing of it.
     */
    private static final Pattern NOT_THE_GUN = BoneRules.NEVER;

    private StudioFiles() {
    }

    /**
     * A gun pack's JSON as TaCZ reads it: with {@code //} and block comments and commas before a closing bracket,
     * neither of which strict JSON has.
     *
     * @throws IllegalArgumentException when it is not JSON even so
     */
    public static JsonElement loose(String text) {
        return loose(text, read -> {
        });
    }

    /** How many characters {@link #loose(String, IntConsumer)} goes through between telling how far it is. */
    private static final int PROGRESS_EVERY = 1 << 16;

    /**
     * {@link #loose(String)}, telling {@code progress} how many characters it has gone through as it goes: once over
     * the text to take out what strict JSON lacks, once more to parse it, a few thousand characters at a time. What
     * {@code progress} throws comes out as it is, not as "not JSON".
     */
    public static JsonElement loose(String text, IntConsumer progress) {
        StringBuilder out = new StringBuilder(text.length());
        int n = text.length();
        boolean inString = false;
        int told = 0;
        for (int i = text.startsWith("\uFEFF") ? 1 : 0; i < n; i++) {
            if (i - told >= PROGRESS_EVERY) {
                progress.accept(i - told);
                told = i;
            }
            char c = text.charAt(i);
            if (inString) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(text.charAt(++i));
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
                out.append(c);
            } else if (text.startsWith("//", i)) {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
                out.append('\n');
            } else if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 1;
                // what it stood between stays apart
                out.append(' ');
            } else if (c == ',') {
                // a comma with nothing but space and comments before the closing bracket is dropped
                int j = afterBlank(text, i + 1);
                if (j >= n || (text.charAt(j) != '}' && text.charAt(j) != ']')) {
                    out.append(c);
                }
            } else {
                out.append(c);
            }
        }
        progress.accept(n - told);
        // what JsonParser.parseString does, through a reader that tells how far the parsing is
        Telling reader = new Telling(new StringReader(out.toString()), progress);
        try {
            return JsonParser.parseReader(reader);
        } catch (RuntimeException e) {
            if (reader.thrown != null) {
                throw reader.thrown;
            }
            // Gson turns running out of memory or stack into a parse error: it is the machine's, not the text's
            for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
                if (cause instanceof Error error) {
                    throw error;
                }
            }
            throw new IllegalArgumentException("not JSON: " + e.getMessage());
        }
    }

    /** A reader that tells how many characters have been read; what that throws it keeps, to be thrown as it is. */
    private static final class Telling extends Reader {
        private final Reader in;
        private final IntConsumer progress;
        @Nullable
        RuntimeException thrown;

        Telling(Reader in, IntConsumer progress) {
            this.in = in;
            this.progress = progress;
        }

        @Override
        public int read(char[] buffer, int off, int len) throws java.io.IOException {
            int n = in.read(buffer, off, len);
            if (n > 0) {
                try {
                    progress.accept(n);
                } catch (RuntimeException e) {
                    thrown = e;
                    throw e;
                }
            }
            return n;
        }

        @Override
        public void close() throws java.io.IOException {
            in.close();
        }
    }

    /** Where the next thing that is neither space nor a comment starts, from {@code i} on. */
    private static int afterBlank(String text, int i) {
        int n = text.length();
        while (i < n) {
            if (Character.isWhitespace(text.charAt(i))) {
                i++;
            } else if (text.startsWith("//", i)) {
                int end = text.indexOf('\n', i);
                i = end < 0 ? n : end + 1;
            } else if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else {
                break;
            }
        }
        return i;
    }

    /**
     * A gun's display file: where its model and its texture are, as the file names them
     * ({@code tacz:gun/ak47_geo}, {@code tacz:gun/uv/ak47}).
     *
     * @return {model, texture}
     */
    public static String[] display(String displayJson) {
        JsonElement json = loose(displayJson);
        if (!json.isJsonObject() || !json.getAsJsonObject().has("model") || !json.getAsJsonObject().has("texture")) {
            throw new IllegalArgumentException("the gun's display names no model and texture");
        }
        JsonObject o = json.getAsJsonObject();
        return new String[]{o.get("model").getAsString(), o.get("texture").getAsString()};
    }

    /**
     * Where a gun's display file says the model drawn at a distance and its texture are, as {@link #display} gives
     * the gun's own.
     *
     * @return {model, texture}, or null when the gun has no such model
     */
    @Nullable
    public static String[] displayFar(String displayJson) {
        JsonElement json = loose(displayJson);
        JsonElement lod = json.isJsonObject() ? json.getAsJsonObject().get("lod") : null;
        if (lod == null || !lod.isJsonObject() || !lod.getAsJsonObject().has("model")
                || !lod.getAsJsonObject().has("texture")) {
            return null;
        }
        JsonObject o = lod.getAsJsonObject();
        String model = o.get("model").getAsString();
        String texture = o.get("texture").getAsString();
        // the regions take a far model only from TaCZ's namespace, so a painting does too
        if (!model.startsWith("tacz:") || !texture.startsWith("tacz:")) {
            return null;
        }
        return new String[]{model, texture};
    }

    /**
     * A gun pack's model file as one a model editor opens: strict JSON, only the gun's first geometry (the one TaCZ
     * draws), named so that the editor finds {@link #TEXTURE}, and without the item display part that would make the
     * editor take it for a block. The hands and whatever else is no part of the painted gun are left out, so that
     * what is in the editor is what gets painted.
     */
    public static String model(String geoJson) {
        return model(geoJson, IDENTIFIER);
    }

    /** The same for the model TaCZ draws at a distance, named so that the editor finds {@link #FAR_TEXTURE}. */
    public static String farModel(String geoJson) {
        return model(geoJson, FAR_IDENTIFIER);
    }

    /** The names of a model's bones, as {@link #model} wrote it. */
    public static Set<String> bones(String modelJson) {
        Set<String> names = new TreeSet<>();
        try {
            JsonObject geometry = JsonParser.parseString(modelJson).getAsJsonObject()
                    .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            for (JsonElement e : geometry.getAsJsonArray("bones")) {
                if (e.getAsJsonObject().has("name")) {
                    names.add(e.getAsJsonObject().get("name").getAsString());
                }
            }
        } catch (RuntimeException e) {
            // a model file changed by hand into something else: no bones known
        }
        return names;
    }

    private static String model(String geoJson, String identifier) {
        JsonElement read = loose(geoJson);
        JsonArray all = read.isJsonObject() ? read.getAsJsonObject().getAsJsonArray("minecraft:geometry") : null;
        if (all == null || all.isEmpty() || !all.get(0).isJsonObject()) {
            throw new IllegalArgumentException("the gun's model is not a Bedrock geometry file");
        }
        JsonObject geometry = all.get(0).getAsJsonObject().deepCopy();
        if (!geometry.has("description") || !geometry.has("bones")) {
            throw new IllegalArgumentException("the gun's model has no description or no bones");
        }
        geometry.getAsJsonObject("description").addProperty("identifier", identifier);
        geometry.remove("item_display_transforms");
        geometry.add("bones", gunBones(geometry.getAsJsonArray("bones")));
        JsonObject out = new JsonObject();
        JsonElement version = read.getAsJsonObject().get("format_version");
        out.addProperty("format_version", version != null ? version.getAsString() : "1.12.0");
        JsonArray one = new JsonArray();
        one.add(geometry);
        out.add("minecraft:geometry", one);
        return new Gson().toJson(out);
    }

    /** Whether a bone of this name is left out of the model written for an editor, as no part of the painted gun. */
    static boolean leftOut(String bone) {
        return NOT_THE_GUN.matcher(bone).find();
    }

    /**
     * Whether a bone only holds others, some of which are the gun's: one named for two things at once
     * ({@code bullet_and_bolt}), with no cubes of its own. It is kept as a folder, and what is under it is judged by
     * its own name, so that a bolt a gun pack hung beside a cartridge can be painted.
     */
    private static boolean carries(JsonObject bone, String name) {
        if (bone.has("cubes") && bone.get("cubes").isJsonArray() && !bone.getAsJsonArray("cubes").isEmpty()) {
            return false;
        }
        String[] pieces = name.split("_and_");
        if (pieces.length < 2) {
            return false;
        }
        for (String piece : pieces) {
            if (!leftOut(piece) && !piece.toLowerCase(java.util.Locale.ROOT).endsWith("hand")) {
                return true;
            }
        }
        return false;
    }

    /**
     * The bones without those that are {@link #NOT_THE_GUN} and everything under them; a bone that only
     * {@link #carries} others stays when something under it does.
     */
    private static JsonArray gunBones(JsonArray bones) {
        Set<String> left = new HashSet<>();
        Set<String> carriers = new HashSet<>();
        for (JsonElement e : bones) {
            JsonObject bone = e.getAsJsonObject();
            String name = bone.has("name") ? bone.get("name").getAsString() : "";
            if (leftOut(name) && carries(bone, name)) {
                carriers.add(name);
            }
        }
        // a bone may come before its parent in the file: go round until nothing more is found
        boolean found = true;
        while (found) {
            found = false;
            for (JsonElement e : bones) {
                JsonObject bone = e.getAsJsonObject();
                String name = bone.has("name") ? bone.get("name").getAsString() : "";
                boolean out = (leftOut(name) && !carriers.contains(name))
                        || (bone.has("parent") && left.contains(bone.get("parent").getAsString()));
                if (out && left.add(name)) {
                    found = true;
                }
            }
        }
        // a carrier with nothing of the gun under it is an empty folder nobody needs: out, going round as above
        found = true;
        while (found) {
            found = false;
            for (String carrier : carriers) {
                if (left.contains(carrier)) {
                    continue;
                }
                boolean holds = false;
                for (JsonElement e : bones) {
                    JsonObject bone = e.getAsJsonObject();
                    String name = bone.has("name") ? bone.get("name").getAsString() : "";
                    holds |= !left.contains(name) && bone.has("parent")
                            && bone.get("parent").getAsString().equals(carrier);
                }
                if (!holds) {
                    left.add(carrier);
                    found = true;
                }
            }
        }
        JsonArray kept = new JsonArray();
        for (JsonElement e : bones) {
            JsonObject bone = e.getAsJsonObject();
            if (!left.contains(bone.has("name") ? bone.get("name").getAsString() : "")) {
                kept.add(bone);
            }
        }
        return kept;
    }

    /**
     * The paint on a texture that was painted over: every pixel that is no longer the gun's own, with its new colour;
     * the rest bare. The painted texture is the gun's own size or 2 or 4 times it (an editor can make it finer).
     * A pixel rubbed out to nothing counts as untouched: paint only covers, it cannot take the gun away.
     *
     * @param own     the gun's own texture, ARGB row by row
     * @param painted the texture as saved from the editor
     * @return the picture, as large as {@code painted}: ARGB, alpha 0 where bare
     * @throws IllegalArgumentException when the painted texture's size is none of those
     */
    public static int[] paint(int[] own, int ownWidth, int ownHeight, int[] painted, int width, int height) {
        int[] out = changed(own, ownWidth, ownHeight, painted, width, height);
        for (int i = 0; i < out.length; i++) {
            if (out[i] != 0) {
                out[i] |= 0xFF000000;
            }
        }
        return out;
    }

    /**
     * The second layer on a texture it was painted on: read as {@link #paint} is, but as see-through as it was
     * painted, since it may let the gun show through.
     */
    public static int[] changed(int[] own, int ownWidth, int ownHeight, int[] painted, int width, int height) {
        int times = Picture.times(width, height, ownWidth, ownHeight);
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = painted[y * width + x];
                int o = own[(y / times) * ownWidth + x / times];
                if (p >>> 24 != 0 && !same(o, p)) {
                    out[y * width + x] = p;
                }
            }
        }
        return out;
    }

    /**
     * A texture to paint a second layer on that has one on it already: the gun's own texture under it, enlarged to
     * the layer's size.
     *
     * @param layer the second layer, ARGB row by row, alpha 0 where there is none: the gun's texture's size, or 2 or 4
     *              times it
     * @return the texture; null when the layer would not read back from it as it is ({@link #changed}), which it does
     *         when it differs from the gun wherever it lets the gun show through
     */
    @Nullable
    public static int[] onGun(int[] own, int ownWidth, int ownHeight, int[] layer, int width, int height) {
        int times = Picture.times(width, height, ownWidth, ownHeight);
        int[] out = new int[layer.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int l = layer[y * width + x];
                out[y * width + x] = l >>> 24 != 0 ? l : own[(y / times) * ownWidth + x / times];
            }
        }
        int[] back = changed(own, ownWidth, ownHeight, out, width, height);
        for (int i = 0; i < out.length; i++) {
            // solid and the gun's own colour looks the same whether it is there or not
            if (back[i] != layer[i] && layer[i] >>> 24 != 0 && layer[i] >>> 24 != 255) {
                return null;
            }
        }
        return out;
    }

    /** A dim copy's colours must be this far apart for what is left of it under a mark to be told from the mark. */
    private static final int LEAST_SPAN = 16;

    /**
     * What a painter marked on a dim copy of a texture, as greys: for every pixel that is no longer the copy, how
     * bright the mark on it is. Where a soft brush left some of the copy showing through, the copy is taken back
     * out, so that a mark is worth the same on a light part of the gun as on a dark one. Only the marks are in the
     * result and nothing of the gun's texture, also when one of the gun's textures was saved over the file whole.
     *
     * @param ground  the copy as it was written, ARGB row by row
     * @param saved   the copy as saved from the editor: its size, or 2 or 4 times it
     * @param theGuns textures as large as the ground that are the gun's and no marks, such as its own and the other
     *                dim copies of it: a pixel that is still one of theirs is not marked
     * @return as large as {@code saved}: a solid grey where marked, 0 where not
     * @throws IllegalArgumentException when the saved texture's size is none of those
     */
    public static int[] marks(int[] ground, int groundWidth, int groundHeight, int[] saved, int width, int height,
                              int[]... theGuns) {
        int times = Picture.times(width, height, groundWidth, groundHeight);
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int s = saved[y * width + x];
                int at = (y / times) * groundWidth + x / times;
                if (s >>> 24 == 0 || same(ground[at], s)) {
                    continue;
                }
                boolean guns = false;
                for (int[] texture : theGuns) {
                    guns |= same(texture[at], s);
                }
                int grey = guns ? 0 : mark(ground[at], s);
                if (grey > 0) {
                    out[y * width + x] = 0xFF000000 | grey * 0x010101;
                }
            }
        }
        return out;
    }

    /**
     * How bright the mark on a pixel is, 0 to 255. A mark is a grey, and no dim copy is: what is left of the copy
     * under the mark shows in how far apart the pixel's colours still are, and is taken off.
     */
    private static int mark(int ground, int saved) {
        int alpha = saved >>> 24;
        double grey = brightness(saved);
        if (alpha == 255 && ground >>> 24 == 255) {
            int high = 16;
            int low = 16;
            for (int shift = 0; shift < 24; shift += 8) {
                high = ((ground >> shift) & 0xFF) > ((ground >> high) & 0xFF) ? shift : high;
                low = ((ground >> shift) & 0xFF) < ((ground >> low) & 0xFF) ? shift : low;
            }
            int span = ((ground >> high) & 0xFF) - ((ground >> low) & 0xFF);
            if (span >= LEAST_SPAN) {
                double left = (((saved >> high) & 0xFF) - ((saved >> low) & 0xFF)) / (double) span;
                grey -= Math.max(0, Math.min(1, left)) * brightness(ground);
            }
        }
        return (int) Math.max(0, Math.min(255, Math.round(grey * alpha / 255)));
    }

    private static double brightness(int c) {
        return (299 * ((c >> 16) & 0xFF) + 587 * ((c >> 8) & 0xFF) + 114 * (c & 0xFF)) / 1000.0;
    }

    /**
     * Whether a larger texture was enlarged without being scaled: the gun's own texture sits in its corner as it
     * was, with empty space added, where scaling would have spread it over the whole. (Blockbench's resize does this
     * unless its mode is set to scale, and moves the model's faces along; read as paint it would be nonsense.)
     */
    public static boolean enlargedUnscaled(int[] own, int ownWidth, int ownHeight, int[] painted, int width,
                                          int height) {
        if (width <= ownWidth || height <= ownHeight) {
            return false;
        }
        int times = width / ownWidth;
        int solid = 0;
        int inCorner = 0;
        int scaled = 0;
        for (int y = 0; y < ownHeight; y++) {
            for (int x = 0; x < ownWidth; x++) {
                int o = own[y * ownWidth + x];
                if (o >>> 24 == 255) {
                    solid++;
                    inCorner += painted[y * width + x] == o ? 1 : 0;
                    scaled += painted[(y * times) * width + x * times] == o ? 1 : 0;
                }
            }
        }
        // nearly all of it where it was, and not where scaling puts it (a texture of one flat colour would be both)
        return solid > 0 && inCorner * 10L >= solid * 9L && scaled * 2L < solid;
    }

    /**
     * Whether a saved pixel is still the gun's own. A solid pixel must be exactly it. A see-through one may come back
     * a little off, since editors keep colours multiplied by their alpha: the thinner the pixel, the more room.
     */
    private static boolean same(int own, int saved) {
        int a = own >>> 24;
        if (a != saved >>> 24) {
            return false;
        }
        if (a == 255) {
            return own == saved;
        }
        int slack = a == 0 ? 255 : 255 / a + 1;
        for (int shift = 0; shift < 24; shift += 8) {
            if (Math.abs(((own >> shift) & 0xFF) - ((saved >> shift) & 0xFF)) > slack) {
                return false;
            }
        }
        return true;
    }

    /**
     * What the texture for wear marks starts as: the gun's own texture, dark and blue, so that the painter sees the
     * gun to mark it. No pixel of it is a grey, so that a mark in white or any grey never happens to be the colour
     * that was there already and goes unseen.
     */
    public static int[] wearGround(int[] own) {
        int[] ground = new int[own.length];
        for (int i = 0; i < own.length; i++) {
            int c = own[i];
            int r = ((c >> 16) & 0xFF) * 3 / 10;
            int g = ((c >> 8) & 0xFF) * 3 / 10;
            int b = (c & 0xFF) * 3 / 10 + 48;
            ground[i] = (c & 0xFF000000) | r << 16 | g << 8 | b;
        }
        return ground;
    }

    /**
     * What the texture for glass marks starts as: the gun's own texture, dark and red. Red is the strongest of its
     * three colours in every pixel, so that none is a grey and a mark in white or any grey always differs from what
     * was there.
     */
    public static int[] glassGround(int[] own) {
        int[] ground = new int[own.length];
        for (int i = 0; i < own.length; i++) {
            int c = own[i];
            int r = ((c >> 16) & 0xFF) * 3 / 10;
            int g = ((c >> 8) & 0xFF) * 3 / 10;
            int b = (c & 0xFF) * 3 / 10;
            ground[i] = (c & 0xFF000000) | (Math.max(r, Math.max(g, b)) + 48) << 16 | g << 8 | b;
        }
        return ground;
    }

    /** How many pixels of a picture are painted. */
    public static int painted(int[] picture) {
        int n = 0;
        for (int c : picture) {
            if (c >>> 24 != 0) {
                n++;
            }
        }
        return n;
    }

    /** The {@code finish.json} the studio starts a painted finish with: the rarest grade, named after its folder. */
    public static String finishJson(String folder, String gun, String layout) {
        return finishJson(folder, gun, layout, null, null);
    }

    /**
     * The same, with the paper it is painted on ({@code "paper"}, {@link CustomFinish#paper}): the digests of how
     * the gun's textures are laid out where it is painted, the far one left out when there is no far model to paint.
     */
    public static String finishJson(String folder, String gun, String layout, @Nullable String near,
                                    @Nullable String far) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("v", 1);
        json.put("name", folder);
        json.put("grade", Finish.GRADES);
        json.put("gun", gun);
        json.put("layout", layout);
        if (near != null) {
            Map<String, Object> paper = new LinkedHashMap<>();
            paper.put("near", near);
            if (far != null) {
                paper.put("far", far);
            }
            json.put("paper", paper);
        }
        return new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n";
    }

    /** {@link #ABOUT}: the gun and layout a work folder was made for. */
    public static String aboutJson(String gun, String layout) {
        return aboutJson(gun, layout, null, null);
    }

    /**
     * The same, with the paper it was started on ({@link CustomFinish#paper}), when that is known: kept there too,
     * since {@code finish.json} is written only once something is painted.
     */
    public static String aboutJson(String gun, String layout, @Nullable String near, @Nullable String far) {
        JsonObject json = new JsonObject();
        json.addProperty("gun", gun);
        json.addProperty("layout", layout);
        if (near != null) {
            JsonObject paper = new JsonObject();
            paper.addProperty("near", near);
            if (far != null) {
                paper.addProperty("far", far);
            }
            json.add("paper", paper);
        }
        return new Gson().toJson(json) + "\n";
    }

    /** The paper {@link #ABOUT} says a painting was started on; none when it says none, or it does not read. */
    public static CustomFinish.Paper aboutPaper(String aboutJson) {
        try {
            return CustomFinish.paper(JsonParser.parseString(aboutJson).getAsJsonObject());
        } catch (RuntimeException e) {
            return CustomFinish.Paper.NONE;
        }
    }

    /** {gun, layout} from {@link #ABOUT}. */
    public static String[] about(String aboutJson) {
        try {
            JsonObject json = JsonParser.parseString(aboutJson).getAsJsonObject();
            return new String[]{json.get("gun").getAsString(), json.get("layout").getAsString()};
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(ABOUT + " does not read");
        }
    }
}
