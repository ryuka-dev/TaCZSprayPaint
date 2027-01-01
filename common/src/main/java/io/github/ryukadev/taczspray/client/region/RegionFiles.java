package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.LayoutKey;
import io.github.ryukadev.taczspray.region.OverrideFile;
import io.github.ryukadev.taczspray.region.PackGun;
import io.github.ryukadev.taczspray.region.PackRegions;
import io.github.ryukadev.taczspray.region.RegionGenerator;
import io.github.ryukadev.taczspray.region.RegionWork;

import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * A gun's files as they were read for one of its regions, and all that is ever asked of them: the key the region is
 * kept under, where TaCZ binds the textures, how the textures are laid out, and the region itself. One of the guns the
 * mod has rules for ({@link Known}), or any other ({@link Other}).
 */
sealed interface RegionFiles {
    /** The key of the region in the cache. */
    String key();

    RegionService.Textures textures();

    /**
     * A refusal's reason as this player is told it: it is kept without the names of what is only on their machine, as it
     * is for every gun of these files and rules.
     */
    default String told(String why) {
        return why;
    }

    /**
     * The layout keys alone, for a region kept with those of another version.
     *
     * @param far whether the region has the far model's texels
     */
    LayoutKey.Keys layout(boolean far);

    /** The region. {@code said} takes what the player's log should have of it besides a refusal. */
    RegionGenerator.Bins generate(RegionWork work, Consumer<String> said);

    /** The same files, for another of the gun's regions. */
    RegionFiles as(GunSpec.Cover cover);

    /** The bytes of the model files, the far model's with them: how long the gun's regions take goes with it. */
    long modelBytes();

    /** The files of a region's gun, read now. */
    static RegionFiles read(RegionNames.Target target, RegionService.Settings s) {
        if (target.display() == null) {
            return new Known(GunInputs.read(target.gun(), s.files()), target.cover(), s);
        }
        PackGun gun = PackGun.read(target.gun(), target.display(), s.files());
        return new Other(gun, s.overrides().of(target.gun()), target.cover(), s.release());
    }

    private static long modelBytes(GunInputs in) {
        return in.model().length + (in.farModel() == null ? 0L : in.farModel().length);
    }

    /** A gun the mod has rules for. */
    record Known(GunInputs in, GunSpec.Cover cover, RegionService.Settings s) implements RegionFiles {
        @Override
        public String key() {
            return RegionCache.key(in, s.spec(), cover, s.release());
        }

        @Override
        public RegionService.Textures textures() {
            return RegionService.Textures.of(in.textureName(), in.texture(), in.farTextureName(), in.farTexture());
        }

        @Override
        public LayoutKey.Keys layout(boolean far) {
            return LayoutKey.of(in);
        }

        @Override
        public RegionFiles as(GunSpec.Cover other) {
            return new Known(in, other, s);
        }

        @Override
        public long modelBytes() {
            return RegionFiles.modelBytes(in);
        }

        @Override
        public RegionGenerator.Bins generate(RegionWork work, Consumer<String> said) {
            return s.generator().generate(in, cover, work);
        }
    }

    /** A gun of another gun pack's, or one TaCZ has added since. */
    record Other(PackGun gun, @Nullable OverrideFile.Gun override, GunSpec.Cover cover, String release)
            implements RegionFiles {
        @Override
        public String key() {
            return RegionCache.key(gun.key(), PackRegions.rules(override), cover, release);
        }

        @Override
        public RegionService.Textures textures() {
            return RegionService.Textures.of(gun.texture(), gun.files().texture(), gun.farTexture(),
                    gun.files().farTexture());
        }

        @Override
        public String told(String why) {
            return override == null ? why : why + " (what is said of it is in " + override.file() + ")";
        }

        @Override
        public LayoutKey.Keys layout(boolean far) {
            return PackRegions.layout(gun, far);
        }

        @Override
        public RegionFiles as(GunSpec.Cover other) {
            return new Other(gun, override, other, release);
        }

        @Override
        public long modelBytes() {
            return RegionFiles.modelBytes(gun.files());
        }

        @Override
        public RegionGenerator.Bins generate(RegionWork work, Consumer<String> said) {
            return PackRegions.generate(gun, override, cover, said, work);
        }
    }
}
