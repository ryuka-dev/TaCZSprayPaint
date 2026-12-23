package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.io.IOException;

/**
 * Where the painted texels of a gun region come from. A region is a directory name under {@code finishes/} (for
 * example {@code ak47_full_12}); every finish on that gun and cover paints it. They are worked out from the gun's
 * model in the player's game ({@code RegionService}), and so may be had only later.
 */
public interface RegionSource {
    /** The texels of one region, or why there are none yet. */
    Result get(String region);

    /**
     * One region's models, as {@code finishes/<region>/} holds them.
     *
     * @param main    the full-detail model's texels; null when the region has none
     * @param lod     the low-detail model's; null when it has none
     * @param painted the full-detail model's with the longer magazines' joined on, which a finish painted by hand
     *                paints; {@code main} itself when the gun has no longer magazines
     * @param layout  how the textures of the gun the region was worked out from are laid out
     *                ({@link io.github.ryukadev.taczspray.region.LayoutKey}): a picture painted by hand is drawn
     *                only where its paper is this one, and its far picture only where the far one is
     * @param nearTexture where TaCZ binds the full-detail model's texture, as the region's files named it ({@code
     *                    tacz:textures/gun/uv/ak47.png}); null where not known
     * @param farTexture  the low-detail model's, as the same files named it; null where the region has none
     */
    record Models(@Nullable SkinTexels main, @Nullable SkinTexels lod, @Nullable SkinTexels painted,
                  io.github.ryukadev.taczspray.region.LayoutKey.Keys layout, @Nullable String nearTexture,
                  @Nullable String farTexture) {
        public Models {
            java.util.Objects.requireNonNull(layout, "layout");
        }

        /** Where TaCZ binds the texture of that model, as the region's files named it; null where not known. */
        @Nullable
        public String texture(boolean lod) {
            return lod ? farTexture : nearTexture;
        }

        /** In the order the textures index them: full detail, low detail, painted by hand. */
        public SkinTexels[] array() {
            return new SkinTexels[]{main, lod, painted};
        }
    }

    sealed interface Result permits Ready, Pending, Failed {
    }

    record Ready(Models models) implements Result {
    }

    /** Not there yet: being worked out. Ask again later. */
    record Pending() implements Result {
    }

    /**
     * Cannot be had: what went wrong, as it was thrown.
     *
     * @param refused whether it is the gun's own files that give no region: so every time, on every machine
     */
    record Failed(IOException cause, boolean refused) implements Result {
        public Failed(IOException cause) {
            this(cause, false);
        }
    }
}
