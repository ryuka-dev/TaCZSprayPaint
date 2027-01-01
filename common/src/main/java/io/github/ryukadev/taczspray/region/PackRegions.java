package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * A region of a gun the mod has no rules for ({@link PackGun}), made as {@link RegionGenerator} makes the default
 * guns', once it is settled which bones are painted. For the shell that is the first of these there is: what an override
 * file says ({@link OverrideFile}), what the bones' names tell ({@link ShellGuess}), the whole gun. Cartridges are left
 * out of all of these, by more names than the default guns' have; one an override's include names is painted. A gun of which
 * nothing at all can be painted, or whose files do not read, is refused with a {@link BadModelException}: the same on
 * every machine and every time, so that it need be found out once only. What is wrong with its far model costs that
 * alone, past the limits on the work included: it is drawn plain, and the gun near is painted.
 *
 * <p>The longer magazines' own texels are not made: only a finish painted by hand has any use for them, and none is
 * for such a gun.
 */
public final class PackRegions {
    /**
     * A gun showing fewer pixels of its texture than this has its colours from a few swatches, each on parts all over
     * it: no pattern can be painted there. One an override file speaks for is painted as long as anything of it shows.
     */
    static final int LEAST_TEXELS = 256;
    private static final String FAR_PLAIN = "its far model is not painted: ";
    private static final Pattern CARTRIDGES = Pattern.compile(ShellGuess.CARTRIDGES, Pattern.CASE_INSENSITIVE);

    private PackRegions() {
    }

    /**
     * What decides the region besides the gun's files and the cover, for its cache key. The guess is in all of them: a
     * shell an override writes falls back on it when it does not fit the model, and the whole gun leaves out the
     * cartridges by the guess's words for them. So are the limits: a far model past them costs only itself, so a region
     * made under narrower ones is not the one wider ones give.
     */
    public static String rules(@Nullable OverrideFile.Gun override) {
        return "pack" + (override == null ? "" : " " + override.rules()) + " guess " + ShellGuess.VERSION + " under "
                + String.join(" | ", RegionLimits.refusals());
    }

    /** How a gun's painted bones were settled. */
    public enum By {
        OVERRIDE, GUESS, WHOLE
    }

    /** The bones painted, and how they were settled. */
    record Chosen(GunSpec.Region region, By by) {
    }

    /**
     * <p>A refusal names neither the gun nor the override's file: it is kept for every gun of the same files and rules.
     *
     * @param said what the player's log should have: a part of the override that does not fit the model
     * @throws BadModelException        when the gun cannot be painted
     * @throws RegionWork.TooMuch       (a {@link BadModelException}) past {@link RegionLimits}
     * @throws RegionCheckpoint.Stopped when the checkpoint gives the region up
     */
    public static RegionGenerator.Bins generate(PackGun gun, @Nullable OverrideFile.Gun override, GunSpec.Cover cover,
                                                Consumer<String> said, RegionWork work) {
        if (override != null && !override.painted()) {
            throw new BadModelException("an override file says it is not painted");
        }
        GunInputs in = gun.files();
        JsonObject geometry = BoxUv.perFace(in.geometry(work), work);
        TextureAlpha alpha = TextureAlpha.read(in.texture(), work);
        proportioned(geometry, alpha);
        Chosen chosen = choose(geometry, override, cover, said, work);
        JsonObject far = far(in, said, work);
        Set<String> moving = gun.moving(geometry, far, work);
        int least = override != null ? 1 : LEAST_TEXELS;
        PaintRegion.Result near = null;
        if (cover == GunSpec.Cover.SHELL) {
            try {
                near = mark(alpha, geometry, chosen.region(), moving, work);
            } catch (RegionWork.TooMuch e) {
                throw e;
            } catch (BadModelException e) {
                // none of its faces shows on the texture; whatever else it may be is so of the whole gun too
            }
            if (near == null || near.texels().size() < least) {
                near = null;
                chosen = choose(geometry, override, GunSpec.Cover.FULL, said, work);
            }
        }
        if (near == null) {
            near = mark(alpha, geometry, chosen.region(), moving, work);
        }
        if (near.texels().size() < least) {
            throw new BadModelException("nothing of it can be painted: it shows fewer than " + least
                    + " pixels of its texture");
        }
        GunSpec.Region region = chosen.region();
        byte[] main = TexelsWriter.write(near.texels(), alpha.width(), alpha.height(), near.texelSize(),
                alpha.width() / PaintRegion.textureWidth(geometry), work);
        near = null;

        byte[] lod = null;
        int[] farSize = {0, 0};
        if (far != null) {
            try {
                TextureAlpha farAlpha = TextureAlpha.read(in.farTexture(), work);
                proportioned(far, farAlpha);
                Set<Integer> faces = LodMap.map(geometry, far, region,
                        override == null || cover != GunSpec.Cover.SHELL ? null : override.lod(), work);
                PaintRegion.Result r = PaintRegion.mark(farAlpha, far, PaintRegion.Selection.faces(faces, moving),
                        work);
                lod = TexelsWriter.write(r.texels(), farAlpha.width(), farAlpha.height(), r.texelSize(),
                        farAlpha.width() / PaintRegion.textureWidth(far), work);
                farSize = new int[]{farAlpha.width(), farAlpha.height()};
            } catch (BadModelException e) {
                // too much work too: it is counted alike everywhere, so the region is still the same on every machine
                said.accept(FAR_PLAIN + e.getMessage());
                lod = null;
                far = null;
            }
        }
        return new RegionGenerator.Bins(main, lod, null,
                LayoutKey.of(geometry, alpha.width(), alpha.height(), far, farSize[0], farSize[1]));
    }

    /**
     * TaCZ lays a texture out by the model's width across and by its height down; a region is marked by one measure for
     * both. A texture of other proportions than its model says would be painted in the wrong rows: refused.
     */
    private static void proportioned(JsonObject geometry, TextureAlpha alpha) {
        double wide = PaintRegion.textureWidth(geometry);
        JsonElement tall = geometry.getAsJsonObject("description").get("texture_height");
        double high = tall == null ? 0 : ModelFaces.number(tall, "texture_height");
        if (!(high > 0) || alpha.width() * high != alpha.height() * wide) {
            throw new BadModelException("its texture is " + alpha.width() + "x" + alpha.height()
                    + ", which is not of the proportions its model is laid out for (" + shown(wide) + "x" + shown(high)
                    + ")");
        }
    }

    private static String shown(double size) {
        return size == Math.rint(size) && Math.abs(size) < 1e9 ? Long.toString((long) size) : Double.toString(size);
    }

    private static PaintRegion.Result mark(TextureAlpha alpha, JsonObject geometry, GunSpec.Region region,
                                           Set<String> moving, RegionWork work) {
        return PaintRegion.mark(alpha, geometry,
                PaintRegion.Selection.bones(region.include(), region.exclude(), moving), work);
    }

    /**
     * The layout keys of a gun's files alone, as {@link #generate} works them out with the region.
     *
     * @param painted whether the region has the far model's texels
     * @throws BadModelException when a model or texture does not read
     */
    public static LayoutKey.Keys layout(PackGun gun, boolean painted) {
        RegionWork work = RegionWork.unpaused();
        GunInputs in = gun.files();
        int[] size = TextureAlpha.size(in.texture());
        JsonObject far = painted ? far(in, said -> { }, work) : null;
        int[] farSize = far == null ? new int[2] : TextureAlpha.size(in.farTexture());
        return LayoutKey.of(BoxUv.perFace(in.geometry(work), work), size[0], size[1], far, farSize[0], farSize[1]);
    }

    /** The far model's geometry; null when there is none, or not one that reads. */
    @Nullable
    private static JsonObject far(GunInputs in, Consumer<String> said, RegionWork work) {
        try {
            JsonObject far = in.farGeometry(work);
            return far == null ? null : BoxUv.perFace(far, work);
        } catch (BadModelException e) {
            said.accept(FAR_PLAIN + e.getMessage());
            return null;
        }
    }

    static Chosen choose(JsonObject geometry, @Nullable OverrideFile.Gun override, GunSpec.Cover cover,
                         Consumer<String> said, RegionWork work) {
        List<Face> faces = ModelFaces.load(geometry, work);
        if (cover == GunSpec.Cover.SHELL) {
            if (override != null && override.shell() != null) {
                try {
                    return new Chosen(fitted(geometry, faces, override.shell(),
                            Set.copyOf(override.shell().include())), By.OVERRIDE);
                } catch (BadModelException e) {
                    said.accept("\"shell\" of the override file " + override.file() + " is not used: "
                            + e.getMessage());
                }
            }
            ShellGuess.Guess guess = ShellGuess.guess(geometry, faces);
            if (guess != null) {
                return new Chosen(guess.shell(), By.GUESS);
            }
        }
        List<String> roots = GunSpec.roots(geometry);
        if (override != null && override.bare() != null) {
            try {
                return new Chosen(fitted(geometry, faces, new GunSpec.Region(roots, override.bare()), Set.of()),
                        By.OVERRIDE);
            } catch (BadModelException e) {
                said.accept("\"full\" of the override file " + override.file() + " is not used: " + e.getMessage());
            }
        }
        try {
            return new Chosen(fitted(geometry, faces, new GunSpec.Region(roots, List.of()), Set.of()), By.WHOLE);
        } catch (BadModelException e) {
            throw new BadModelException("nothing of it can be painted: " + e.getMessage(), e);
        }
    }

    /**
     * The region without the cartridges in it.
     *
     * @param kept bones painted whatever they are called
     * @throws BadModelException when it cannot be a region of this model
     */
    private static GunSpec.Region fitted(JsonObject geometry, List<Face> faces, GunSpec.Region region,
                                         Set<String> kept) {
        Set<String> names = new java.util.HashSet<>();
        ModelFaces.bones(geometry).forEach(b -> names.add(ModelFaces.name(b)));
        Set<String> missing = new TreeSet<>(region.include());
        missing.addAll(region.exclude());
        missing.removeAll(names);
        if (!missing.isEmpty()) {
            String some = missing.size() > 5 ? List.copyOf(missing).subList(0, 5) + " and " + (missing.size() - 5)
                    + " more" : missing.toString();
            throw new BadModelException("the model has no bones " + some);
        }
        ShellGuess.Named rounds = ShellGuess.named(CARTRIDGES, geometry, faces, region, kept);
        if (rounds == null || !(rounds.left() > 0)) {
            throw new BadModelException("none of its bones has a face");
        }
        if (rounds.bones().isEmpty()) {
            return region;
        }
        List<String> bare = new ArrayList<>(region.exclude());
        bare.addAll(rounds.bones());
        return new GunSpec.Region(region.include(), List.copyOf(bare));
    }
}
