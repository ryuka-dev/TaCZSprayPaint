package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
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
 */
public record CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                         List<Anim> anim, @Nullable Material material, int size, int[] rgb,
                         @Nullable Picture picture, @Nullable Picture far, List<Inside> inside, int glass,
                         Reactions reactions, @Nullable Icon icon) {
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
    }

    /** A finish that does nothing of its own and is shown by its pattern. */
    public CustomLook(String look, Map<String, String> names, boolean full, boolean side, double pixel,
                      List<Anim> anim, @Nullable Material material, int size, int[] rgb,
                      @Nullable Picture picture, @Nullable Picture far, @Nullable Inside inside, int glass) {
        this(look, names, full, side, pixel, anim, material, size, rgb, picture, far,
                inside == null ? List.of() : List.of(inside), glass, Reactions.NONE, null);
    }

    /**
     * Whether its picture has what its paint being lit needs.
     *
     * @throws IllegalArgumentException when it is lit, or a time line lights it, and no lit picture came with it
     */
    public void checkLit() {
        if (reactions.usesLit() && (picture == null || picture.pixels().lit() == null)) {
            throw new NoLit();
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
        // a look without its picture is only a carrier: the pattern's own rules (a flow effect) are not asked of it
        return new CustomLook(look, names, full, side, pixel, anim, material, size, rgb, other, otherFar, inside,
                glass, reactions, icon);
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
