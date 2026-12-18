package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;

/**
 * One region of one gun, worked out in the game as the files the mod once shipped: {@code main.bin} (the near model),
 * {@code lod.bin} (the far model, where the gun has one) and, for the whole gun, {@code mags.bin} (the longer magazines'
 * own texels, where it has any). It gives the bytes the Python generator gave from the same files, which are held to
 * their frozen hashes ({@code regions-sha.json}, {@code ./gradlew :common:regionParity}).
 */
public final class RegionGenerator {
    /**
     * Raised whenever what is generated from the same inputs changes, so that regions kept from an earlier one are not
     * taken for this one's.
     */
    public static final int VERSION = 1;

    private RegionGenerator() {
    }

    /**
     * @param main the near model's texels
     * @param lod  the far model's, or null when the gun has no far model
     * @param mags   the longer magazines' own, or null for the shell or a gun without
     * @param layout how the gun's texture is laid out on its models ({@link LayoutKey}). The generator always gives
     *               it; it is null only for a region read back from a cache that kept it with keys of another
     *               {@link LayoutKey#VERSION}, which are worked out afresh from the gun's files before it is used
     */
    public record Bins(byte[] main, @Nullable byte[] lod, @Nullable byte[] mags, @Nullable LayoutKey.Keys layout) {
        /** The same region with its layout's keys. */
        public Bins with(LayoutKey.Keys keys) {
            return new Bins(main, lod, mags, java.util.Objects.requireNonNull(keys, "keys"));
        }
    }

    /**
     * @param release the release whose shell the file writes ({@link GunSpec#RELEASES})
     * @throws BadModelException     when the gun's files cannot be made into a region
     * @throws IllegalArgumentException when the spec has no such gun
     */
    public static Bins generate(GunInputs in, GunSpec spec, GunSpec.Cover cover, String release) {
        return generate(in, spec, cover, release, RegionWork.unpaused());
    }

    /**
     * {@link #generate(GunInputs, GunSpec, GunSpec.Cover, String)}, its work counted by {@code work} (which calls its
     * checkpoint as it goes; one meter per region).
     *
     * @throws RegionWork.TooMuch          (a {@link BadModelException}) past {@link RegionLimits}
     * @throws RegionCheckpoint.Stopped    when the checkpoint gives the region up
     */
    public static Bins generate(GunInputs in, GunSpec spec, GunSpec.Cover cover, String release, RegionWork work) {
        in.checkValues();
        JsonObject geometry = in.geometry(work);
        TextureAlpha alpha = TextureAlpha.read(in.texture(), work);
        GunSpec.Region region = spec.region(in.gun(), cover, release, geometry);
        Set<String> moving = in.moving(work);
        double scale = alpha.width() / PaintRegion.textureWidth(geometry);
        PaintRegion.Result near = PaintRegion.mark(alpha, geometry,
                PaintRegion.Selection.bones(region.include(), region.exclude(), moving), work);
        byte[] main = TexelsWriter.write(near.texels(), alpha.width(), alpha.height(), near.texelSize(), scale, work);
        // only the near model's texel size is wanted from here on: its texels go now, not at the end of the region
        double nearTexelSize = near.texelSize();
        near = null;

        byte[] lod = null;
        JsonObject far = in.farGeometry(work);
        int[] farSize = {0, 0};
        if (far != null) {
            TextureAlpha farAlpha = TextureAlpha.read(in.farTexture(), work);
            farSize = new int[]{farAlpha.width(), farAlpha.height()};
            Set<Integer> faces = LodMap.map(geometry, far, region, spec.lodFit(in.gun(), cover, release), work);
            PaintRegion.Result r = PaintRegion.mark(farAlpha, far, PaintRegion.Selection.faces(faces, moving), work);
            lod = TexelsWriter.write(r.texels(), farAlpha.width(), farAlpha.height(), r.texelSize(),
                    farAlpha.width() / PaintRegion.textureWidth(far), work);
        }

        byte[] mags = null;
        if (cover == GunSpec.Cover.FULL) {
            List<PaintRegion.Texel> texels = MagRegion.mark(alpha, geometry, GunSpec.roots(geometry), moving, work);
            if (!texels.isEmpty()) {
                mags = TexelsWriter.write(texels, alpha.width(), alpha.height(), TexelsWriter.f32(nearTexelSize),
                        TexelsWriter.magnification(nearTexelSize, alpha.width(), alpha.height()), scale, work);
            }
        }
        return new Bins(main, lod, mags,
                LayoutKey.of(geometry, alpha.width(), alpha.height(), far, farSize[0], farSize[1]));
    }
}
