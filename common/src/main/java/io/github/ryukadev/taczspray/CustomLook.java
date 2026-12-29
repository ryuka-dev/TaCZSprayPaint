package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * How a server owner's own finish looks, everything a client needs to draw and name it: the server sends it to every
 * client (players install nothing). Which guns get it and how often is {@link CustomFinish}, the server's.
 *
 * @param look       {@code custom_<folder>}
 * @param names      by language, as a series' ({@link Series#name})
 * @param full       the whole gun painted, else only its shell
 * @param side       the pattern projected from the gun's side (for patterns with a direction)
 * @param pixel      one pattern pixel's size on the gun, in model units
 * @param anim       the moving effects, none for a still finish
 * @param material   how the paint looks under a LabPBR shader pack; null for plain paint
 * @param size       the pattern's side, in pixels
 * @param rgb        the pattern, {@code 0xRRGGBB} row by row; for a painted finish, a swatch of it, which is what
 *                   the reveal shows
 * @param picture    a finish painted by hand for one gun, in place of a pattern laid over any gun; null for a pattern
 * @param far        with a picture, the same finish painted again for the gun's low-detail model, which has a
 *                   texture of its own; null to have the picture carried over to that model by place
 * @param inside     with a picture, the items drawn inside the gun; none for a finish without
 * @param glass      for a pattern, how see-through its paint is, as a {@link Picture}'s pixels say it: 0 for
 *                   solid, up to {@link Picture#THINNEST}. A picture says it pixel by pixel instead
 * @param reactions  what it does of its own when its gun is inspected, and how far its paint is lit
 *                   when nothing plays; {@link Reactions#NONE} for nothing
 * @param icon       the picture it is shown by where finishes are drawn from, in place of its pattern; or null
 * @param tilings    with a picture, the textures laid over the pixels it marks for them ({@code "tiles"}); none for
 *                   a finish without
 * @param shapes     with a picture, the shapes it adds to the gun ({@code "shapes"}); none for a finish without
 */
public record CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                         List<Anim> anim, @Nullable Material material, int size, int[] rgb,
                         @Nullable Picture picture, @Nullable Picture far, List<Inside> inside, int glass,
                         Reactions reactions, @Nullable Icon icon, List<Tiling> tilings, List<Shape> shapes) {
    public static final String PREFIX = "custom_";
    /** A folder name: what follows the prefix. */
    public static final Pattern FOLDER = Pattern.compile("[a-z0-9_]{1,40}");
    public static final int MIN_SIZE = 8;
    public static final int MAX_SIZE = 128;
    public static final double MIN_PIXEL = 0.05;
    public static final double MAX_PIXEL = 2;
    public static final double DEFAULT_PIXEL = 0.25;

    /** LabPBR: smoothness 0 to 1, and whether it is a metal. */
    public record Material(double smoothness, boolean metal) {
        public Material {
            if (!(smoothness >= 0 && smoothness <= 1)) {
                throw new IllegalArgumentException("smoothness is 0 to 1");
            }
        }
    }

    public CustomLook {
        if (!isValid(look)) {
            throw new IllegalArgumentException("bad custom finish " + look);
        }
        if (names.size() > Series.MAX_LANGUAGES) {
            throw new IllegalArgumentException("at most " + Series.MAX_LANGUAGES + " languages");
        }
        names.forEach((language, name) -> {
            if (language.length() > 8 || name.isEmpty() || name.length() > Series.MAX_NAME) {
                throw new IllegalArgumentException("a name is 1 to " + Series.MAX_NAME + " characters");
            }
        });
        names = Map.copyOf(names);
        if (!(pixel >= MIN_PIXEL && pixel <= MAX_PIXEL)) {
            throw new IllegalArgumentException("\"pixel\" is " + MIN_PIXEL + " to " + MAX_PIXEL);
        }
        if (anim.size() > Anim.MAX) {
            throw new IllegalArgumentException("at most " + Anim.MAX + " effects");
        }
        anim = List.copyOf(anim);
        if (size < MIN_SIZE || size > MAX_SIZE || rgb.length != size * size) {
            throw new IllegalArgumentException("the pattern must be square, " + MIN_SIZE + " to " + MAX_SIZE
                    + " pixels a side");
        }
        rgb = rgb.clone();
        if (glass != Picture.SOLID && (glass < Math.round(CustomFinish.MIN_GLASS * 255)
                || glass > Math.round(CustomFinish.MAX_GLASS * 255))) {
            throw new IllegalArgumentException("a pattern's glass is 0, or " + Math.round(CustomFinish.MIN_GLASS * 255)
                    + " to " + Math.round(CustomFinish.MAX_GLASS * 255));
        }
        if (picture != null) {
            checkPaintable(full, side, anim);
            if (glass != Picture.SOLID) {
                throw new IllegalArgumentException("a painted finish says pixel by pixel where it is glass");
            }
        }
        if (far != null && (picture == null || !far.layout().equals(picture.layout()))) {
            throw new IllegalArgumentException("a picture for the far model goes with one for the gun's own layout");
        }
        if (reactions == null) {
            throw new IllegalArgumentException("what it does of its own is missing");
        }
        if (inside.size() > Inside.MAX) {
            throw new IllegalArgumentException("at most " + Inside.MAX + " items inside a gun");
        }
        inside = List.copyOf(inside);
        if (reactions.movesItem() && inside.isEmpty()) {
            throw new IllegalArgumentException("a time line moves the item inside the gun (roll, spin, tilt, lift, "
                    + "size), and this finish has no \"inside\"");
        }
        if (tilings.size() > Tiling.MAX) {
            throw new IllegalArgumentException("at most " + Tiling.MAX + " tiles");
        }
        tilings = List.copyOf(tilings);
        Shape.checkAll(shapes);
        shapes = List.copyOf(shapes);
        long frames = 0;
        for (Tiling.Strip strip : strips(tilings, shapes).values()) {
            frames += strip.pixels();
        }
        if (frames > Tiling.Strip.MAX_PIXELS) {
            throw new IllegalArgumentException("\"tiles\" and \"shapes\": the pictures of frames have " + frames
                    + " pixels together; at most " + Tiling.Strip.MAX_PIXELS);
        }
    }

    /** A finish without shapes. */
    public CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                      List<Anim> anim, @Nullable Material material, int size, int[] rgb,
                      @Nullable Picture picture, @Nullable Picture far, List<Inside> inside, int glass,
                      Reactions reactions, @Nullable Icon icon, List<Tiling> tilings) {
        this(look, names, full, side, pixel, anim, material, size, rgb, picture, far, inside, glass, reactions, icon,
                tilings, List.of());
    }

    /** A finish that does nothing of its own and is shown by its pattern. */
    public CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                      List<Anim> anim, @Nullable Material material, int size, int[] rgb,
                      @Nullable Picture picture, @Nullable Picture far, @Nullable Inside inside, int glass) {
        this(look, names, full, side, pixel, anim, material, size, rgb, picture, far,
                inside == null ? List.of() : List.of(inside), glass, Reactions.NONE, null, List.of());
    }

    /** A finish without tiles. */
    public CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                      List<Anim> anim, @Nullable Material material, int size, int[] rgb,
                      @Nullable Picture picture, @Nullable Picture far, List<Inside> inside, int glass,
                      Reactions reactions, @Nullable Icon icon) {
        this(look, names, full, side, pixel, anim, material, size, rgb, picture, far, inside, glass, reactions, icon,
                List.of());
    }

    /**
     * Whether {@code o} is this finish to the last pixel and entry. A server sends every finish of its own again after
     * a reload, changed or not; what was made of one that did not change need not be made again.
     */
    public boolean sameAs(@Nullable CustomLook o) {
        return o != null && look.equals(o.look) && names.equals(o.names) && full == o.full && side == o.side
                && pixel == o.pixel && anim.equals(o.anim) && Objects.equals(material, o.material) && size == o.size
                && Arrays.equals(rgb, o.rgb) && same(picture, o.picture) && same(far, o.far)
                && inside.equals(o.inside) && glass == o.glass && reactions.equals(o.reactions)
                && (icon == null ? o.icon == null : icon.sameAs(o.icon)) && tilings.equals(o.tilings)
                && shapes.equals(o.shapes);
    }

    private static boolean same(@Nullable Picture a, @Nullable Picture b) {
        return a == null ? b == null : a.sameAs(b);
    }

    /**
     * Whether its picture has what its paint being lit needs.
     *
     * @throws IllegalArgumentException when it is lit, or a time line lights it, and no lit picture came with it
     */
    public void checkLit() {
        checkLit(picture == null ? null : picture.pixels());
    }

    /** The same, its picture unpacked already ({@code pixels}, null for none). */
    public void checkLit(@Nullable Picture.Pixels pixels) {
        if (reactions.usesLit() && (pixels == null || pixels.lit() == null)) {
            throw new NoLit();
        }
    }

    /**
     * Whether its picture and its tiles go together: each tile has pixels of the paint to show on, no pixel takes a
     * tile the finish does not list, and the frames of each tile's own picture are here.
     *
     * @param pixels its picture unpacked; null when it has none
     * @throws Tiling.Unread           when a tile marks none of the paint
     * @throws IllegalArgumentException when they do not go together otherwise
     */
    public void checkTilings(@Nullable Picture.Pixels pixels) {
        byte[] which = pixels == null ? null : pixels.tiling();
        int[] count = new int[Tiling.MAX + 1];
        for (int i = 0; which != null && i < which.length; i++) {
            count[which[i] & 0xFF]++;
        }
        for (int t = tilings.size() + 1; t <= Tiling.MAX; t++) {
            if (count[t] > 0) {
                throw new IllegalArgumentException("the picture marks " + count[t] + " pixels for tile " + t
                        + ", and the finish lists " + tilings.size());
            }
        }
        for (int t = 0; t < tilings.size(); t++) {
            Tiling tiling = tilings.get(t);
            if (count[t + 1] == 0) {
                throw new Tiling.Unread(tiling.marks() + " marks none of the paint. Mark in white, on pixels "
                        + CustomFinish.PAINT + " paints, where " + tiling.texture() + " goes (greys where it is "
                        + "darker)");
            }
            if (tiling.strip() != null && tiling.strip().packed() == null) {
                throw new IllegalArgumentException("the frames of " + tiling.texture() + " have not come");
            }
        }
        for (Shape shape : shapes) {
            if (shape.strip() != null && shape.strip().packed() == null) {
                throw new IllegalArgumentException("the frames of " + shape.texture() + " have not come");
            }
        }
    }

    /** A finish is lit, or a time line lights it, and it has no lit picture to show. */
    public static final class NoLit extends IllegalArgumentException {
        NoLit() {
            super("\"lit\" needs the picture " + CustomFinish.LIT + ", and this finish has none, or none with a "
                    + "pixel on the paint. Copy " + CustomFinish.PAINT + " to " + CustomFinish.LIT + " in the finish's "
                    + "folder, erase what does not light up and repaint what does");
        }
    }

    /**
     * The finish someone who named {@code look} probably meant: their own of that folder, which is called
     * {@value #PREFIX} and then the folder's name. Null when there is no such finish either.
     */
    @Nullable
    public static String meant(String look, java.util.Collection<String> looks) {
        String own = PREFIX + look;
        return !looks.contains(look) && looks.contains(own) ? own : null;
    }

    /** @throws IllegalArgumentException when this finish could not be a painted one, whatever its picture */
    public void checkPaintable() {
        checkPaintable(full, side, anim);
    }

    private static void checkPaintable(boolean full, boolean side, List<Anim> anim) {
        if (!full || side) {
            throw new IllegalArgumentException("a painted finish is the whole gun, as it was painted");
        }
        if (anim.stream().anyMatch(a -> a.type().equals("flow"))) {
            throw new IllegalArgumentException("\"flow\" moves a pattern; a painted finish has none");
        }
    }

    /** A pattern, laid over any gun. */
    public CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                      List<Anim> anim, @Nullable Material material, int size, int[] rgb) {
        this(look, names, full, side, pixel, anim, material, size, rgb, null, null, null, Picture.SOLID);
    }

    /** A finish painted by hand, with nothing but its picture. */
    public CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                      List<Anim> anim, @Nullable Material material, int size, int[] rgb, @Nullable Picture picture) {
        this(look, names, full, side, pixel, anim, material, size, rgb, picture, null, null, Picture.SOLID);
    }

    /** This look with another picture, or with none: a painted finish's picture travels apart from the rest of it. */
    public CustomLook withPicture(@Nullable Picture other) {
        return withPictures(other, null);
    }

    /** This look with other pictures, or with none: a painted finish's pictures travel apart from the rest of it. */
    public CustomLook withPictures(@Nullable Picture other, @Nullable Picture otherFar) {
        return withPictures(other, otherFar, tilings);
    }

    /** The same with its tiles' frames, which travel with its pictures: {@code others} as its tiles are. */
    public CustomLook withPictures(@Nullable Picture other, @Nullable Picture otherFar, List<Tiling> others) {
        return withPictures(other, otherFar, others, shapes);
    }

    /** The same with its shapes' frames as well: {@code otherShapes} as its shapes are. */
    public CustomLook withPictures(@Nullable Picture other, @Nullable Picture otherFar, List<Tiling> others,
                                   List<Shape> otherShapes) {
        // a look without its picture is only a carrier: the pattern's own rules (a flow effect) are not asked of it
        return new CustomLook(look, names, full, side, pixel, anim, material, size, rgb, other, otherFar, inside,
                glass, reactions, icon, others, otherShapes);
    }

    /**
     * The same with these frames for its tiles' and shapes' pictures of its own, by the picture's name: as they came
     * after it.
     *
     * @throws IllegalArgumentException when one of them is not among them
     */
    public CustomLook withFrames(@Nullable Picture other, @Nullable Picture otherFar,
                                 java.util.Map<String, Tiling.Strip> frames) {
        List<Tiling> tiles = tilings.stream().map(t -> t.strip() == null ? t : t.withStrip(came(frames, t.texture())))
                .toList();
        List<Shape> made = shapes.stream().map(s -> s.strip() == null ? s : s.withStrip(came(frames, s.texture())))
                .toList();
        return withPictures(other, otherFar, tiles, made);
    }

    private static Tiling.Strip came(java.util.Map<String, Tiling.Strip> frames, String picture) {
        Tiling.Strip strip = frames.get(picture);
        if (strip == null) {
            throw new IllegalArgumentException("the frames of " + picture + " did not come");
        }
        return strip;
    }

    /**
     * The frames of its tiles and shapes that are pictures of its own, each picture once however many take it, in
     * the order they are first taken, the tiles' before the shapes': as they are counted, and sent.
     */
    public List<Tiling.Strip> strips() {
        return List.copyOf(strips(tilings, shapes).values());
    }

    /** The same by the picture's name. */
    public java.util.Map<String, Tiling.Strip> stripsByPicture() {
        return java.util.Collections.unmodifiableMap(strips(tilings, shapes));
    }

    /**
     * @throws IllegalArgumentException when two take the same picture and say it is other frames
     */
    private static java.util.LinkedHashMap<String, Tiling.Strip> strips(List<Tiling> tilings, List<Shape> shapes) {
        java.util.LinkedHashMap<String, Tiling.Strip> by = new java.util.LinkedHashMap<>();
        for (Tiling t : tilings) {
            add(by, t.texture(), t.strip());
        }
        for (Shape s : shapes) {
            add(by, s.texture(), s.strip());
        }
        return by;
    }

    private static void add(java.util.Map<String, Tiling.Strip> by, String picture, @Nullable Tiling.Strip strip) {
        if (strip == null) {
            return;
        }
        Tiling.Strip before = by.putIfAbsent(picture, strip);
        if (before != null && !before.equals(strip)) {
            throw new IllegalArgumentException("two tiles or shapes take " + picture + " as other frames");
        }
    }

    /** This look as it travels: without its pictures, and its tiles and shapes without their frames. */
    public CustomLook carrier() {
        return withPictures(null, null, tilings.stream()
                .map(t -> t.strip() == null ? t : t.withStrip(t.strip().withPacked(null))).toList(),
                shapes.stream().map(s -> s.strip() == null ? s : s.withStrip(s.strip().withPacked(null))).toList());
    }

    /** Whether any of its pictures, or its tiles' or shapes' frames, are with it. */
    public boolean carriesPictures() {
        return picture != null || far != null
                || tilings.stream().anyMatch(t -> t.strip() != null && t.strip().packed() != null)
                || shapes.stream().anyMatch(s -> s.strip() != null && s.strip().packed() != null);
    }

    /**
     * What a carrier, a look whose pictures are still to come or that has none, must not say: a pattern has no item
     * inside it, a painted finish no glass of a pattern's kind.
     *
     * @param painted whether pictures follow
     * @throws IllegalArgumentException when it does
     */
    public void checkCarrier(boolean painted) {
        if (painted) {
            checkPaintable(full, side, anim);
            if (glass != Picture.SOLID) {
                throw new IllegalArgumentException("a painted finish says pixel by pixel where it is glass");
            }
        } else if (!inside.isEmpty()) {
            throw new IllegalArgumentException("only a finish painted for one gun has an item inside it");
        } else if (reactions.usesLit()) {
            throw new IllegalArgumentException("only a finish painted for one gun has a lit picture");
        } else if (!tilings.isEmpty()) {
            throw new IllegalArgumentException("only a finish painted for one gun has tiles");
        } else if (!shapes.isEmpty()) {
            throw new IllegalArgumentException("only a finish painted for one gun has shapes");
        }
    }

    public static boolean isCustom(String look) {
        return look.startsWith(PREFIX);
    }

    /** {@code custom_<folder>} with a folder name the server would read. */
    public static boolean isValid(String look) {
        return isCustom(look) && FOLDER.matcher(look.substring(PREFIX.length())).matches();
    }

    public String name(String language) {
        return Series.name(names, language, look.substring(PREFIX.length()));
    }

    /** The pattern pixel at (x, y), {@code 0xRRGGBB}. */
    public int at(int x, int y) {
        return rgb[y * size + x] & 0xFFFFFF;
    }
}
